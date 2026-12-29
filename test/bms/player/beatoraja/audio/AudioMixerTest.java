package bms.player.beatoraja.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * AudioMixer のバス分離前の挙動(旧 PortAudioDriver / GdxAudioDeviceDriver の内蔵ミキサー)との一致を確認する。
 * オーディオデバイス不要。
 */
public final class AudioMixerTest {

	public static void main(String[] args) {
		singleBusMatchesLegacyStereo();
		singleBusMatchesLegacyMono();
		busesSumToMaster();
		formatLoopsMatchPerSampleLoop();
		leftoverFractionKeepsRounding();
		lifecycle();
		System.out.println("AudioMixerTest: OK");
	}

	/** 1つのバスだけを使う場合、旧ステレオミキサーとビット単位で一致する。 */
	private static void singleBusMatchesLegacyStereo() {
		for (long seed = 1; seed <= 20; seed++) {
			for (AudioBus bus : AudioBus.values()) {
				Random random = new Random(seed);
				Scenario scenario = Scenario.random(random, 2, 12);
				AudioMixer mixer = new AudioMixer(scenario.sources.length, 2);
				LegacyInput[] legacy = scenario.legacyInputs();
				for (Source s : scenario.sources) {
					mixer.put(s.pcm, s.channel, s.volume, s.pitch, s.loop, bus);
				}
				for (int block = 0; block < 12; block++) {
					int frames = 64 + random.nextInt(300);
					float gpitch = random.nextBoolean() ? 1f : 0.5f + random.nextFloat() * 1.5f;
					float[] expected = new float[frames * 2];
					legacyStereoMix(legacy, expected, gpitch);
					float[] actual = new float[frames * 2];
					mixer.mix(actual, frames, gpitch);
					assertBitExact(expected, actual, "stereo seed=" + seed + " bus=" + bus + " block=" + block);
				}
			}
		}
	}

	/** モノラル出力でも旧 GdxAudioDeviceDriver の (L+R)*0.5 ダウンミックスと一致する。 */
	private static void singleBusMatchesLegacyMono() {
		for (long seed = 1; seed <= 20; seed++) {
			Random random = new Random(seed);
			Scenario scenario = Scenario.random(random, 1, 8);
			AudioMixer mixer = new AudioMixer(scenario.sources.length, 1);
			LegacyInput[] legacy = scenario.legacyInputs();
			for (Source s : scenario.sources) {
				mixer.put(s.pcm, s.channel, s.volume, s.pitch, s.loop, AudioBus.KEY);
			}
			for (int block = 0; block < 8; block++) {
				int frames = 64 + random.nextInt(300);
				float gpitch = 0.5f + random.nextFloat() * 1.5f;
				float[] expected = new float[frames];
				legacyMonoMix(legacy, expected, gpitch);
				float[] actual = new float[frames];
				mixer.mix(actual, frames, gpitch);
				assertBitExact(expected, actual, "mono seed=" + seed + " block=" + block);
			}
		}
	}

	/** バスを分けても、合算結果は旧ミキサーと丸め誤差の範囲で一致する。 */
	private static void busesSumToMaster() {
		Random random = new Random(42);
		Scenario scenario = Scenario.random(random, 2, 16);
		AudioMixer mixer = new AudioMixer(scenario.sources.length, 2);
		LegacyInput[] legacy = scenario.legacyInputs();
		for (int i = 0; i < scenario.sources.length; i++) {
			Source s = scenario.sources[i];
			mixer.put(s.pcm, s.channel, s.volume, s.pitch, s.loop, AudioBus.values()[i % 3]);
		}
		for (int block = 0; block < 10; block++) {
			float[] expected = new float[512];
			legacyStereoMix(legacy, expected, 1f);
			float[] actual = new float[512];
			mixer.mix(actual, 256, 1f);
			for (int i = 0; i < expected.length; i++) {
				check(Math.abs(expected[i] - actual[i]) <= 1e-5f, "multi-bus sum differs at " + i);
			}
		}
	}

	private static void lifecycle() {
		float[] samples = {0.5f, 0.5f, 0.5f, 0.5f};
		PCM pcm = new FloatPCM(2, 44100, 0, samples.length, samples);
		AudioMixer mixer = new AudioMixer(2, 2);
		check(mixer.put(null, 0, 1, 1, false, AudioBus.KEY) == -1, "null PCM is rejected");
		long a = mixer.put(pcm, 1, 1, 1, false, AudioBus.KEY);
		long b = mixer.put(pcm, 2, 1, 1, false, AudioBus.BG);
		check(a >= 0 && b > a, "ids are allocated");
		check(mixer.put(pcm, 3, 1, 1, false, AudioBus.SYSTEM) == -1, "no free source");
		check(mixer.isPlaying(pcm), "playing");
		mixer.setVolume(b, 0f);
		float[] out = new float[2];
		mixer.mix(out, 1, 1f);
		check(out[0] == 0.5f && out[1] == 0.5f, "volume by id applies to that input only");
		mixer.stop(pcm, 1);
		mixer.mix(out, 1, 1f);
		check(out[0] == 0f, "stop by channel");
		mixer.stop(pcm);
		check(!mixer.isPlaying(pcm), "stop all");
		mixer.close();
		check(mixer.put(pcm, 1, 1, 1, false, AudioBus.KEY) == -1, "closed mixer rejects input");
	}

	/**
	 * 等速用の形式別ループが、1サンプルずつ計算する以前のループとビット単位で一致する。音源と出力のチャンネル数の違い、
	 * フレームに満たない長さ、短いループ、再生途中のピッチ変更(端数が残った状態で等速に戻る場合を含む)を通す。
	 */
	private static void formatLoopsMatchPerSampleLoop() {
		int unpitchedBlocks = 0, leftoverBlocks = 0;
		for (int channels = 1; channels <= 2; channels++) {
			for (int srcChannels = 1; srcChannels <= 3; srcChannels++) {
				for (int type = 0; type < 5; type++) {
					for (long seed = 1; seed <= 40; seed++) {
						Random random = new Random(seed * 31 + type);
						int len = seed % 4 == 0 ? 1 + random.nextInt(8) : 1 + random.nextInt(3000);
						PCM pcm = paddedPCM(random, srcChannels, len, type);
						LegacyInput input = new LegacyInput();
						input.pcm = pcm;
						input.volume = random.nextFloat();
						input.pitch = 1f;
						input.loop = random.nextBoolean();
						AudioMixer mixer = new AudioMixer(1, channels);
						mixer.put(pcm, 0, input.volume, input.pitch, input.loop, AudioBus.KEY);
						for (int block = 0; block < 16; block++) {
							int frames = 1 + random.nextInt(200);
							float gpitch = random.nextInt(4) == 0 ? 0.5f + random.nextFloat() : 1f;
							if (input.pos != -1 && gpitch == 1f) {
								if (input.posf == 0f) unpitchedBlocks++; else leftoverBlocks++;
							}
							float[] expected = new float[frames * channels];
							perSampleMix(input, expected, channels, gpitch);
							float[] actual = new float[frames * channels];
							mixer.mix(actual, frames, gpitch);
							assertBitExact(expected, actual, "out=" + channels + " src=" + srcChannels + " type=" + type
									+ " len=" + len + " loop=" + input.loop + " seed=" + seed + " block=" + block);
							check(mixer.isPlaying(pcm) == (input.pos != -1), "playback ends at the same block");
						}
					}
				}
			}
		}
		check(unpitchedBlocks > 1000 && leftoverBlocks > 100, "both paths are exercised: " + unpitchedBlocks + ", " + leftoverBlocks);
	}

	/** 1 のすぐ下の端数が残ると、等速でも加算の丸めで 2 フレーム進む。形式別ループに入らず、以前と同じ位置を読む。 */
	private static void leftoverFractionKeepsRounding() {
		PCM pcm = paddedPCM(new Random(7), 2, 400, 0);
		LegacyInput input = new LegacyInput();
		input.pcm = pcm;
		input.volume = 0.7f;
		input.pitch = 1f;
		AudioMixer mixer = new AudioMixer(1, 2);
		mixer.put(pcm, 0, input.volume, input.pitch, false, AudioBus.KEY);
		float[] gpitches = { Math.nextDown(1f), 1f, 1f };
		int[] frames = { 1, 32, 32 };
		for (int block = 0; block < frames.length; block++) {
			float[] expected = new float[frames[block] * 2];
			perSampleMix(input, expected, 2, gpitches[block]);
			float[] actual = new float[frames[block] * 2];
			mixer.mix(actual, frames[block], gpitches[block]);
			assertBitExact(expected, actual, "leftover fraction block=" + block);
		}
	}

	/** 形式別ループを入れる前の AudioMixer.mixInput(変更せずに残した基準) */
	private static void perSampleMix(LegacyInput input, float[] dst, int channels, float globalPitch) {
		final PCM pcm = input.pcm;
		final int srcChannels = pcm.channels;
		final float step = globalPitch * input.pitch;
		final float volume = input.volume;
		int pos = input.pos;
		float posf = input.posf;

		for (int i = 0; i < dst.length && pos != -1; i += channels) {
			final float l;
			final float r;
			if (pcm instanceof FloatPCM floatPCM) {
				final float[] sample = floatPCM.sample;
				l = sample[pos + floatPCM.start] * volume;
				r = srcChannels > 1 ? sample[pos + 1 + floatPCM.start] * volume : l;
			} else if (pcm instanceof ShortDirectPCM shortPCM) {
				final ByteBuffer sample = shortPCM.sample;
				l = ((float) sample.getShort((pos + shortPCM.start) * 2)) * volume / Short.MAX_VALUE;
				r = srcChannels > 1 ? ((float) sample.getShort((pos + 1 + shortPCM.start) * 2)) * volume / Short.MAX_VALUE : l;
			} else if (pcm instanceof ShortPCM shortPCM) {
				final short[] sample = shortPCM.sample;
				l = ((float) sample[pos + shortPCM.start]) * volume / Short.MAX_VALUE;
				r = srcChannels > 1 ? ((float) sample[pos + 1 + shortPCM.start]) * volume / Short.MAX_VALUE : l;
			} else if (pcm instanceof BytePCM bytePCM) {
				final byte[] sample = bytePCM.sample;
				l = ((float) sample[pos + bytePCM.start]) * volume / 128f;
				r = srcChannels > 1 ? ((float) sample[pos + 1 + bytePCM.start]) * volume / 128f : l;
			} else {
				l = 0;
				r = 0;
			}
			dst[i] += l;
			if (channels == 2) {
				dst[i + 1] += r;
			}

			posf += step;
			final int inc = (int) posf;
			if (inc > 0) {
				pos += srcChannels * inc;
				posf -= (float) inc;
			}
			if (pos + srcChannels - 1 >= pcm.len) {
				pos = input.loop ? 0 : -1;
			}
		}
		input.pos = pos;
		input.posf = posf;
	}

	/** 開始位置をずらし、len がフレームの途中で終わってもよいように後ろに余白を付けた音源。type 4 はビッグエンディアン */
	private static PCM paddedPCM(Random random, int channels, int len, int type) {
		int offset = random.nextInt(8) * channels;
		int size = offset + len + channels;
		switch (type) {
		case 0: {
			float[] s = new float[size];
			for (int i = 0; i < size; i++) s[i] = random.nextFloat() * 2 - 1;
			return new FloatPCM(channels, 44100, offset, len, s);
		}
		case 1: {
			short[] s = new short[size];
			for (int i = 0; i < size; i++) s[i] = (short) random.nextInt();
			return new ShortPCM(channels, 44100, offset, len, s);
		}
		case 2: {
			byte[] s = new byte[size];
			random.nextBytes(s);
			return new BytePCM(channels, 44100, offset, len, s);
		}
		default: {
			ByteBuffer s = ByteBuffer.allocateDirect(size * 2).order(type == 4 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
			// loadPCM と同じく、書き込み後の position が末尾にあるバッファを渡す
			for (int i = 0; i < size; i++) s.putShort((short) random.nextInt());
			return new ShortDirectPCM(channels, 44100, offset, len, s);
		}
		}
	}

	// ---- legacy reference implementations (copied from the pre-AudioMixer drivers) ----

	/** 旧 PortAudioDriver.runMixer の内側ループ */
	private static void legacyStereoMix(LegacyInput[] inputs, float[] buffer, float gpitch) {
		for (int i = 0; i < buffer.length; i += 2) {
			float wav_l = 0;
			float wav_r = 0;
			for (LegacyInput input : inputs) {
				if (input.pos != -1) {
					if (input.pcm instanceof FloatPCM floatPCM) {
						final float[] sample = floatPCM.sample;
						wav_l += sample[input.pos + floatPCM.start] * input.volume;
						wav_r += sample[input.pos + 1 + floatPCM.start] * input.volume;
					} else if (input.pcm instanceof ShortDirectPCM shortPCM) {
						final ByteBuffer sample = shortPCM.sample;
						wav_l += ((float) sample.getShort((input.pos + shortPCM.start) * 2)) * input.volume / Short.MAX_VALUE;
						wav_r += ((float) sample.getShort((input.pos + 1 + shortPCM.start) * 2)) * input.volume / Short.MAX_VALUE;
					} else if (input.pcm instanceof ShortPCM shortPCM) {
						final short[] sample = shortPCM.sample;
						wav_l += ((float) sample[input.pos + shortPCM.start]) * input.volume / Short.MAX_VALUE;
						wav_r += ((float) sample[input.pos + 1 + shortPCM.start]) * input.volume / Short.MAX_VALUE;
					} else if (input.pcm instanceof BytePCM bytePCM) {
						final byte[] sample = bytePCM.sample;
						wav_l += ((float) sample[input.pos + bytePCM.start]) * input.volume / 128f;
						wav_r += ((float) sample[input.pos + 1 + bytePCM.start]) * input.volume / 128f;
					}
					input.posf += gpitch * input.pitch;
					int inc = (int) input.posf;
					if (inc > 0) {
						input.pos += 2 * inc;
						input.posf -= (float) inc;
					}
					if (input.pos + 1 >= input.pcm.len) {
						input.pos = input.loop ? 0 : -1;
					}
				}
			}
			buffer[i] = wav_l;
			buffer[i + 1] = wav_r;
		}
	}

	/** 旧 GdxAudioDeviceDriver.mix のモノラル経路(サンプル正規化の順序は PortAudio 側に統一) */
	private static void legacyMonoMix(LegacyInput[] inputs, float[] buffer, float gpitch) {
		for (int i = 0; i < buffer.length; i++) {
			float wav_l = 0;
			float wav_r = 0;
			for (LegacyInput input : inputs) {
				if (input.pos != -1) {
					float s = monoSample(input) ;
					wav_l += s;
					wav_r += s;
					input.posf += gpitch * input.pitch;
					int inc = (int) input.posf;
					if (inc > 0) {
						input.pos += input.pcm.channels * inc;
						input.posf -= (float) inc;
					}
					if (input.pos + input.pcm.channels - 1 >= input.pcm.len) {
						input.pos = input.loop ? 0 : -1;
					}
				}
			}
			buffer[i] = (wav_l + wav_r) * 0.5f;
		}
	}

	private static float monoSample(LegacyInput input) {
		if (input.pcm instanceof FloatPCM p) return p.sample[input.pos + p.start] * input.volume;
		if (input.pcm instanceof ShortDirectPCM p) return ((float) p.sample.getShort((input.pos + p.start) * 2)) * input.volume / Short.MAX_VALUE;
		if (input.pcm instanceof ShortPCM p) return ((float) p.sample[input.pos + p.start]) * input.volume / Short.MAX_VALUE;
		if (input.pcm instanceof BytePCM p) return ((float) p.sample[input.pos + p.start]) * input.volume / 128f;
		return 0;
	}

	// ---- fixtures ----

	private record Source(PCM pcm, int channel, float volume, float pitch, boolean loop) {}

	private static final class LegacyInput {
		PCM pcm;
		float volume;
		float pitch;
		int pos;
		float posf;
		boolean loop;
	}

	private record Scenario(Source[] sources) {
		static Scenario random(Random random, int channels, int count) {
			Source[] sources = new Source[count];
			for (int i = 0; i < count; i++) {
				int frames = 50 + random.nextInt(2000);
				PCM pcm = randomPCM(random, channels, frames, i % 4);
				float pitch = random.nextInt(3) == 0 ? 1f : (float) Math.pow(2.0, (random.nextInt(25) - 12) / 12.0);
				sources[i] = new Source(pcm, i, random.nextFloat(), pitch, random.nextInt(4) == 0);
			}
			return new Scenario(sources);
		}

		LegacyInput[] legacyInputs() {
			LegacyInput[] inputs = new LegacyInput[sources.length];
			for (int i = 0; i < sources.length; i++) {
				LegacyInput input = new LegacyInput();
				input.pcm = sources[i].pcm;
				input.volume = sources[i].volume;
				input.pitch = sources[i].pitch;
				input.loop = sources[i].loop;
				inputs[i] = input;
			}
			return inputs;
		}
	}

	private static PCM randomPCM(Random random, int channels, int frames, int type) {
		int offset = random.nextInt(8) * channels;
		int len = frames * channels;
		switch (type) {
		case 0: {
			float[] s = new float[offset + len];
			for (int i = 0; i < s.length; i++) s[i] = random.nextFloat() * 2 - 1;
			return new FloatPCM(channels, 44100, offset, len, s);
		}
		case 1: {
			short[] s = new short[offset + len];
			for (int i = 0; i < s.length; i++) s[i] = (short) random.nextInt();
			return new ShortPCM(channels, 44100, offset, len, s);
		}
		case 2: {
			ByteBuffer s = ByteBuffer.allocateDirect((offset + len) * 2).order(ByteOrder.LITTLE_ENDIAN);
			for (int i = 0; i < offset + len; i++) s.putShort(i * 2, (short) random.nextInt());
			return new ShortDirectPCM(channels, 44100, offset, len, s);
		}
		default: {
			byte[] s = new byte[offset + len];
			random.nextBytes(s);
			return new BytePCM(channels, 44100, offset, len, s);
		}
		}
	}

	private static void assertBitExact(float[] expected, float[] actual, String label) {
		for (int i = 0; i < expected.length; i++) {
			if (Float.floatToRawIntBits(expected[i]) != Float.floatToRawIntBits(actual[i])) {
				throw new AssertionError(label + ": sample " + i + " expected " + expected[i] + " but was " + actual[i]);
			}
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

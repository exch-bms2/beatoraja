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

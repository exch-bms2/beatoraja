package bms.player.beatoraja.audio;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;

/**
 * PortAudioDriver / GdxAudioDeviceDriver 共通のソフトウェアミキサー。
 * <p>
 * 各入力は {@link AudioBus} ごとのバッファに足し込まれ、最後に全バスを合算して出力する。
 * 処理順: KEY/BG 対象のFX → 全バス合算 → MASTER 対象のFX → MASTERイコライザー → リミッター。
 * FX・EQがすべて無効なら出力はバス合算そのまま(リミッターも通らない)。
 * <p>
 * 入力の管理メソッドは任意のスレッドから呼べる。{@link #mix} はミキサースレッドからのみ呼ぶこと。
 */
final class AudioMixer {

	private final Input[] inputs;
	/** 出力チャンネル数(1 or 2) */
	private final int channels;
	private final float[][] busBuffers = new float[AudioBus.VALUES.length][];
	private final Equalizer masterEqualizer;
	private final EffectSlot[] effectSlots = new EffectSlot[EffectSettings.SLOTS];
	private final OutputLimiter limiter;
	private volatile EffectSettings effects = EffectSettings.NONE;
	private long idcount;
	private boolean closed;

	AudioMixer(int sources, int channels) {
		if (channels != 1 && channels != 2) {
			throw new IllegalArgumentException("Unsupported channel count: " + channels);
		}
		this.channels = channels;
		masterEqualizer = new Equalizer(channels);
		for (int i = 0; i < effectSlots.length; i++) {
			effectSlots[i] = new EffectSlot(channels);
		}
		limiter = new OutputLimiter(channels);
		inputs = new Input[Math.max(sources, 0)];
		for (int i = 0; i < inputs.length; i++) {
			inputs[i] = new Input();
		}
	}

	int getChannels() {
		return channels;
	}

	int getSources() {
		return inputs.length;
	}

	/**
	 * MASTERイコライザーの設定を差し替える。任意のスレッドから呼べる。
	 */
	void setMasterEqualizer(EqualizerSettings settings) {
		masterEqualizer.setSettings(settings);
	}

	EqualizerSettings getMasterEqualizer() {
		return masterEqualizer.getSettings();
	}

	/**
	 * FXスロットの設定を差し替える。任意のスレッドから呼べる。
	 */
	void setEffects(EffectSettings settings) {
		effects = settings != null ? settings : EffectSettings.NONE;
	}

	EffectSettings getEffects() {
		return effects;
	}

	/** テスト用 */
	EffectSlot getEffectSlot(int slot) {
		return effectSlots[slot];
	}

	/** テスト用 */
	OutputLimiter getLimiter() {
		return limiter;
	}

	/**
	 * 空いている入力に音源を割り当てる。
	 *
	 * @return 入力ID。空きがない場合、音源がnullの場合、クローズ済みの場合は-1
	 */
	long put(PCM pcm, int channel, float volume, float pitch, boolean loop, AudioBus bus) {
		if (pcm == null) {
			return -1;
		}
		synchronized (inputs) {
			if (closed) return -1;
			for (Input input : inputs) {
				if (input.pos == -1) {
					input.pcm = pcm;
					input.volume = volume;
					input.pitch = pitch;
					input.loop = loop;
					input.id = idcount++;
					input.channel = channel;
					input.bus = bus != null ? bus : AudioBus.KEY;
					input.pos = 0;
					input.posf = 0;
					return input.id;
				}
			}
		}
		return -1;
	}

	void setVolume(long id, float volume) {
		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.id == id) {
					input.volume = volume;
					break;
				}
			}
		}
	}

	void setVolume(PCM pcm, int channel, float volume) {
		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.pcm == pcm && input.channel == channel) {
					input.volume = volume;
				}
			}
		}
	}

	boolean isPlaying(PCM pcm) {
		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.pcm == pcm) {
					return input.pos != -1;
				}
			}
		}
		return false;
	}

	void stop(PCM pcm) {
		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.pcm == pcm) {
					input.pos = -1;
				}
			}
		}
	}

	void stop(PCM pcm, int channel) {
		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.pcm == pcm && input.channel == channel) {
					input.pos = -1;
				}
			}
		}
	}

	/**
	 * 全入力を解放し、以後の {@link #put} を拒否する。
	 */
	void close() {
		synchronized (inputs) {
			closed = true;
			for (Input input : inputs) {
				input.pcm = null;
				input.pos = -1;
			}
		}
	}

	/**
	 * 1バッファ分をミックスする。
	 *
	 * @param out インターリーブ出力。frames * channels 以上の長さ
	 * @param frames フレーム数
	 * @param globalPitch 全体ピッチ
	 */
	void mix(float[] out, int frames, float globalPitch) {
		mix(out, frames, globalPitch, 0);
	}

	/**
	 * 1バッファ分をミックスし、MASTERエフェクトをかける。
	 *
	 * @param sampleRate 出力サンプルレート。0以下ならエフェクトをかけない
	 */
	void mix(float[] out, int frames, float globalPitch, int sampleRate) {
		final int length = frames * channels;
		for (int b = 0; b < busBuffers.length; b++) {
			float[] buf = busBuffers[b];
			if (buf == null || buf.length < length) {
				busBuffers[b] = new float[length];
			} else {
				java.util.Arrays.fill(buf, 0, length, 0f);
			}
		}

		synchronized (inputs) {
			for (Input input : inputs) {
				if (input.pos != -1) {
					mixInput(input, busBuffers[input.bus.ordinal()], length, globalPitch);
				}
			}
		}

		boolean processed = false;
		if (sampleRate > 0) {
			final EffectSettings fx = effects;
			for (int i = 0; i < effectSlots.length; i++) {
				effectSlots[i].update(fx, i, sampleRate);
			}
			for (EffectSlot slot : effectSlots) {
				if (slot.isRunning() && slot.getTarget() != EffectTarget.MASTER) {
					slot.process(busBuffers[busOf(slot.getTarget()).ordinal()], frames);
					processed = true;
				}
			}
		}

		final float[] system = busBuffers[AudioBus.SYSTEM.ordinal()];
		final float[] key = busBuffers[AudioBus.KEY.ordinal()];
		final float[] bg = busBuffers[AudioBus.BG.ordinal()];
		for (int i = 0; i < length; i++) {
			out[i] = system[i] + key[i] + bg[i];
		}
		if (sampleRate <= 0) {
			return;
		}
		for (EffectSlot slot : effectSlots) {
			if (slot.isRunning() && slot.getTarget() == EffectTarget.MASTER) {
				slot.process(out, frames);
				processed = true;
			}
		}
		processed |= masterEqualizer.process(out, frames, sampleRate);
		if (processed || !limiter.isIdle()) {
			limiter.process(out, frames, sampleRate);
		}
	}

	private static AudioBus busOf(EffectTarget target) {
		return target == EffectTarget.BGM ? AudioBus.BG : AudioBus.KEY;
	}

	/**
	 * 1入力をバスバッファに足し込む。等速(ピッチ1)なら音源形式ごとの専用ループで、それ以外はサンプル位置を計算しながら足し込む。
	 * どちらも結果はビット単位で同じ。
	 *
	 * Adds one input to a bus buffer. At normal speed a loop specialized for the sample format is used, otherwise the
	 * source position is computed for every frame. Both give bit-identical results.
	 */
	private void mixInput(Input input, float[] dst, int length, float globalPitch) {
		final float step = globalPitch * input.pitch;
		// 端数が残っている間は丸めが変わり得るので、専用ループは使わない。 / A leftover fraction could round differently, so it stays on the general path.
		if (step == 1f && input.posf == 0f) {
			mixUnpitched(input, dst, length);
		} else {
			mixPitched(input, dst, length, step);
		}
	}

	/**
	 * 等速の足し込み。音源の終わりまでの連続した区間ごとに、形式別のループへ渡す。
	 */
	private void mixUnpitched(Input input, float[] dst, int length) {
		final PCM pcm = input.pcm;
		final int srcChannels = pcm.channels;
		final float volume = input.volume;
		int pos = input.pos;
		int i = 0;
		while (i < length && pos != -1) {
			// 残りが1フレームに満たなくても、mixPitched と同じく1フレームは読む。 / At least one frame is read, as in mixPitched.
			final int frames = Math.min((length - i) / channels, Math.max(1, (pcm.len - pos) / srcChannels));
			final int src = pos + pcm.start;
			if (pcm instanceof FloatPCM floatPCM) {
				addFloat(floatPCM.sample, src, srcChannels, dst, i, channels, frames, volume);
			} else if (pcm instanceof ShortDirectPCM shortPCM) {
				addShortBuffer(shortPCM.shorts, src, srcChannels, dst, i, channels, frames, volume);
			} else if (pcm instanceof ShortPCM shortPCM) {
				addShort(shortPCM.sample, src, srcChannels, dst, i, channels, frames, volume);
			} else if (pcm instanceof BytePCM bytePCM) {
				addByte(bytePCM.sample, src, srcChannels, dst, i, channels, frames, volume);
			}
			i += frames * channels;
			pos += frames * srcChannels;
			if (pos + srcChannels - 1 >= pcm.len) {
				pos = input.loop ? 0 : -1;
			}
		}
		input.pos = pos;
	}

	// 形式別のループ。JIT がベクトル化できるように、形式とチャンネル数の判定をループの外に置いている。
	// Per-format loops, with the format and channel checks outside so that the JIT can vectorize them.

	private static void addFloat(float[] sample, int src, int srcChannels, float[] dst, int offset, int channels, int frames,
			float volume) {
		if (srcChannels == channels) {
			for (int i = 0, n = frames * channels; i < n; i++) {
				dst[offset + i] += sample[src + i] * volume;
			}
			return;
		}
		final int second = srcChannels > 1 ? 1 : 0;
		for (int f = 0; f < frames; f++) {
			final int s = src + f * srcChannels;
			final int d = offset + f * channels;
			dst[d] += sample[s] * volume;
			if (channels == 2) {
				dst[d + 1] += sample[s + second] * volume;
			}
		}
	}

	private static void addShortBuffer(ShortBuffer sample, int src, int srcChannels, float[] dst, int offset, int channels,
			int frames, float volume) {
		if (srcChannels == channels) {
			for (int i = 0, n = frames * channels; i < n; i++) {
				dst[offset + i] += ((float) sample.get(src + i)) * volume / Short.MAX_VALUE;
			}
			return;
		}
		final int second = srcChannels > 1 ? 1 : 0;
		for (int f = 0; f < frames; f++) {
			final int s = src + f * srcChannels;
			final int d = offset + f * channels;
			dst[d] += ((float) sample.get(s)) * volume / Short.MAX_VALUE;
			if (channels == 2) {
				dst[d + 1] += ((float) sample.get(s + second)) * volume / Short.MAX_VALUE;
			}
		}
	}

	private static void addShort(short[] sample, int src, int srcChannels, float[] dst, int offset, int channels, int frames,
			float volume) {
		if (srcChannels == channels) {
			for (int i = 0, n = frames * channels; i < n; i++) {
				dst[offset + i] += ((float) sample[src + i]) * volume / Short.MAX_VALUE;
			}
			return;
		}
		final int second = srcChannels > 1 ? 1 : 0;
		for (int f = 0; f < frames; f++) {
			final int s = src + f * srcChannels;
			final int d = offset + f * channels;
			dst[d] += ((float) sample[s]) * volume / Short.MAX_VALUE;
			if (channels == 2) {
				dst[d + 1] += ((float) sample[s + second]) * volume / Short.MAX_VALUE;
			}
		}
	}

	private static void addByte(byte[] sample, int src, int srcChannels, float[] dst, int offset, int channels, int frames,
			float volume) {
		final int second = srcChannels > 1 ? 1 : 0;
		for (int f = 0; f < frames; f++) {
			final int s = src + f * srcChannels;
			final int d = offset + f * channels;
			dst[d] += ((float) sample[s]) * volume / 128f;
			if (channels == 2) {
				dst[d + 1] += ((float) sample[s + second]) * volume / 128f;
			}
		}
	}

	/**
	 * ピッチを変えた足し込み。フレームごとに読み取り位置を進める。
	 */
	private void mixPitched(Input input, float[] dst, int length, float step) {
		final PCM pcm = input.pcm;
		final int srcChannels = pcm.channels;
		final float volume = input.volume;
		int pos = input.pos;
		float posf = input.posf;

		for (int i = 0; i < length && pos != -1; i += channels) {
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

	private static final class Input {
		PCM pcm;
		float volume;
		float pitch;
		int pos = -1;
		float posf;
		boolean loop;
		long id = Long.MIN_VALUE;
		int channel = -1;
		AudioBus bus = AudioBus.KEY;
	}
}

package bms.player.beatoraja.audio;

/**
 * FXスロットで使うエフェクト本体。ミキサースレッドからのみ使う。
 * <p>
 * バッファはインターリーブ(チャンネル数 1 or 2)。{@link #process} はドライ成分を含めた出力でバッファを書き換える。
 * パラメータ p0, p1 は 0.0 - 1.0 に正規化した値で、{@link #process} の前に毎回(小さなブロックごとに)渡される。
 */
abstract class AudioEffect {

	/** これ以下の状態値は0とみなす(非正規化数対策) */
	static final float DENORMAL = 1e-25f;

	protected int channels;
	protected int sampleRate;

	/**
	 * サンプルレート・チャンネル数に合わせて内部バッファを確保し、状態をクリアする。
	 */
	void prepare(int sampleRate, int channels) {
		this.sampleRate = sampleRate;
		this.channels = channels;
		allocate();
		reset();
	}

	protected void allocate() {
	}

	abstract void setParams(double p0, double p1);

	abstract void process(float[] buf, int offsetFrames, int frames);

	/** 内部状態(ディレイライン・フィルタ状態)をクリアする */
	abstract void reset();

	static AudioEffect create(EffectType type) {
		return switch (type) {
		case REVERB -> new Reverb();
		case DELAY -> new Delay();
		case LOWPASS -> new Filter(false);
		case HIGHPASS -> new Filter(true);
		case FLANGER -> new ModulatedDelay(EffectType.FLANGER, 0.5, EffectParameters.FLANGER_DEPTH_MS, 0.5, 0.7, 0.7);
		case CHORUS -> new ModulatedDelay(EffectType.CHORUS, 12.0, EffectParameters.CHORUS_DEPTH_MS, 0.0, 0.8, 0.6);
		case DISTORTION -> new Distortion();
		case NONE -> null;
		};
	}

	private static float flush(float v) {
		return Math.abs(v) < DENORMAL ? 0f : v;
	}

	/** 線形補間付きの読み出し。delay はサンプル数(1以上) */
	private static float readDelay(float[] line, int write, double delay) {
		final int len = line.length;
		double pos = write - delay;
		while (pos < 0) pos += len;
		final int i0 = (int) pos;
		final float frac = (float) (pos - i0);
		final int i1 = i0 + 1 == len ? 0 : i0 + 1;
		return line[i0] + (line[i1] - line[i0]) * frac;
	}

	/**
	 * LPF / HPF。p0 = カットオフ周波数(LPF 100Hz - 20kHz, HPF 20Hz - 10kHz, 対数), p1 = レゾナンス(Q 0.7 - 7)
	 */
	static final class Filter extends AudioEffect {
		private final boolean highpass;
		private double b0 = 1, b1, b2, a1, a2;
		private double[] z = new double[4];
		private double lastP0 = Double.NaN, lastP1 = Double.NaN;

		Filter(boolean highpass) {
			this.highpass = highpass;
		}

		@Override
		protected void allocate() {
			z = new double[channels * 2];
			lastP0 = Double.NaN;
		}

		double getCutoff(double p0) {
			return EffectParameters.cutoffHz(highpass ? EffectType.HIGHPASS : EffectType.LOWPASS, p0);
		}

		@Override
		void setParams(double p0, double p1) {
			if (p0 == lastP0 && p1 == lastP1) {
				return;
			}
			lastP0 = p0;
			lastP1 = p1;
			final double freq = Math.min(getCutoff(p0), sampleRate * 0.45);
			final double w0 = 2.0 * Math.PI * freq / sampleRate;
			final double cos = Math.cos(w0);
			final double alpha = Math.sin(w0) / (2.0 * EffectParameters.resonanceQ(p1));
			final double a0 = 1.0 + alpha;
			if (highpass) {
				b0 = (1.0 + cos) / 2.0 / a0;
				b1 = -(1.0 + cos) / a0;
			} else {
				b0 = (1.0 - cos) / 2.0 / a0;
				b1 = (1.0 - cos) / a0;
			}
			b2 = b0;
			a1 = -2.0 * cos / a0;
			a2 = (1.0 - alpha) / a0;
		}

		@Override
		void process(float[] buf, int offsetFrames, int frames) {
			for (int ch = 0; ch < channels; ch++) {
				double z1 = z[ch * 2];
				double z2 = z[ch * 2 + 1];
				int i = offsetFrames * channels + ch;
				for (int n = 0; n < frames; n++, i += channels) {
					final double x = buf[i];
					final double y = b0 * x + z1;
					z1 = b1 * x - a1 * y + z2;
					z2 = b2 * x - a2 * y;
					buf[i] = (float) y;
				}
				z[ch * 2] = Math.abs(z1) < 1e-15 ? 0 : z1;
				z[ch * 2 + 1] = Math.abs(z2) < 1e-15 ? 0 : z2;
			}
		}

		@Override
		void reset() {
			java.util.Arrays.fill(z, 0.0);
		}
	}

	/**
	 * ディレイ(エコー)。p0 = ディレイ時間(10 - 1000ms), p1 = フィードバック(0 - 90%)。ウェットは -6dB 固定
	 */
	static final class Delay extends AudioEffect {
		static final float WET = 0.5f;

		private float[][] lines = new float[0][];
		private int write;
		/** 現在のディレイ(サンプル)。時間の変更はブロック内で直線的に追従させる */
		private double delay = -1;
		private double targetDelay;
		private float feedback;

		@Override
		protected void allocate() {
			final int len = (int) Math.ceil(EffectParameters.DELAY_MAX_MS / 1000.0 * sampleRate) + 4;
			lines = new float[channels][len];
		}

		@Override
		void setParams(double p0, double p1) {
			targetDelay = Math.max(1.0, EffectParameters.delayMs(p0) / 1000.0 * sampleRate);
			if (delay < 0) delay = targetDelay;
			feedback = (float) EffectParameters.delayFeedback(p1);
		}

		@Override
		void process(float[] buf, int offsetFrames, int frames) {
			final double step = (targetDelay - delay) / frames;
			final int len = lines[0].length;
			int w = write;
			double d = delay;
			for (int n = 0, i = offsetFrames * channels; n < frames; n++, i += channels) {
				d += step;
				for (int ch = 0; ch < channels; ch++) {
					final float[] line = lines[ch];
					final float x = buf[i + ch];
					final float echo = readDelay(line, w, d);
					line[w] = flush(x + echo * feedback);
					buf[i + ch] = x + echo * WET;
				}
				w = w + 1 == len ? 0 : w + 1;
			}
			write = w;
			delay = targetDelay;
		}

		@Override
		void reset() {
			for (float[] line : lines) java.util.Arrays.fill(line, 0f);
			write = 0;
			delay = -1;
		}
	}

	/**
	 * フランジャー / コーラス(LFOで揺らすディレイ)。p0 = 深さ, p1 = 速さ(対数)
	 */
	static final class ModulatedDelay extends AudioEffect {
		private final EffectType type;
		private final double baseMs;
		private final double depthMs;
		private final float feedback;
		private final float dry;
		private final float wet;

		private float[][] lines = new float[0][];
		private int write;
		private double phase;
		private double depth;
		private double rate;

		ModulatedDelay(EffectType type, double baseMs, double depthMs, double feedback, double dry, double wet) {
			this.type = type;
			this.baseMs = baseMs;
			this.depthMs = depthMs;
			this.feedback = (float) feedback;
			this.dry = (float) dry;
			this.wet = (float) wet;
		}

		@Override
		protected void allocate() {
			final int len = (int) Math.ceil((baseMs + depthMs) / 1000.0 * sampleRate) + 4;
			lines = new float[channels][len];
		}

		@Override
		void setParams(double p0, double p1) {
			depth = depthMs * p0 / 1000.0 * sampleRate;
			rate = EffectParameters.modulationRateHz(type, p1);
		}

		@Override
		void process(float[] buf, int offsetFrames, int frames) {
			final double base = Math.max(1.0, baseMs / 1000.0 * sampleRate);
			final double inc = 2.0 * Math.PI * rate / sampleRate;
			final int len = lines[0].length;
			int w = write;
			double ph = phase;
			for (int n = 0, i = offsetFrames * channels; n < frames; n++, i += channels) {
				for (int ch = 0; ch < channels; ch++) {
					// 右チャンネルは位相を90度ずらして広がりを出す
					final double lfo = 0.5 + 0.5 * Math.sin(ph + ch * (Math.PI / 2));
					final float[] line = lines[ch];
					final float x = buf[i + ch];
					final float delayed = readDelay(line, w, base + depth * lfo);
					line[w] = flush(x + delayed * feedback);
					buf[i + ch] = x * dry + delayed * wet;
				}
				w = w + 1 == len ? 0 : w + 1;
				ph += inc;
			}
			write = w;
			phase = ph % (2.0 * Math.PI);
		}

		@Override
		void reset() {
			for (float[] line : lines) java.util.Arrays.fill(line, 0f);
			write = 0;
			phase = 0;
		}
	}

	/**
	 * ディストーション(tanhソフトクリップ)。p0 = ドライブ(0 - 30dB), p1 = ミックス(0 - 100%)
	 */
	static final class Distortion extends AudioEffect {
		private double drive = 1;
		private double norm = 1;
		private float mix;

		@Override
		void setParams(double p0, double p1) {
			drive = Math.pow(10.0, EffectParameters.driveDb(p0) / 20.0);
			norm = 1.0 / Math.tanh(drive);
			mix = (float) p1;
		}

		@Override
		void process(float[] buf, int offsetFrames, int frames) {
			final int end = (offsetFrames + frames) * channels;
			for (int i = offsetFrames * channels; i < end; i++) {
				final float x = buf[i];
				final float shaped = (float) (Math.tanh(drive * x) * norm);
				buf[i] = x + (shaped - x) * mix;
			}
		}

		@Override
		void reset() {
		}
	}

	/**
	 * リバーブ(Freeverb: 8コム + 4オールパス)。p0 = 残響の長さ(ルームサイズ), p1 = ウェット(0 - 100%)
	 */
	static final class Reverb extends AudioEffect {
		private static final int[] COMB_TUNING = { 1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617 };
		private static final int[] ALLPASS_TUNING = { 556, 441, 341, 225 };
		private static final int STEREO_SPREAD = 23;
		private static final float FIXED_GAIN = 0.015f;
		private static final float DAMP = 0.2f;
		private static final float ALLPASS_FEEDBACK = 0.5f;

		private float[][][] combs = new float[0][][];
		private int[][] combIndex = new int[0][];
		private float[][] combStore = new float[0][];
		private float[][][] allpasses = new float[0][][];
		private int[][] allpassIndex = new int[0][];
		private float roomSize;
		private float wet;

		@Override
		protected void allocate() {
			final double scale = sampleRate / 44100.0;
			combs = new float[channels][COMB_TUNING.length][];
			allpasses = new float[channels][ALLPASS_TUNING.length][];
			combIndex = new int[channels][COMB_TUNING.length];
			combStore = new float[channels][COMB_TUNING.length];
			allpassIndex = new int[channels][ALLPASS_TUNING.length];
			for (int ch = 0; ch < channels; ch++) {
				final int spread = ch * STEREO_SPREAD;
				for (int c = 0; c < COMB_TUNING.length; c++) {
					combs[ch][c] = new float[Math.max(1, (int) Math.round((COMB_TUNING[c] + spread) * scale))];
				}
				for (int a = 0; a < ALLPASS_TUNING.length; a++) {
					allpasses[ch][a] = new float[Math.max(1, (int) Math.round((ALLPASS_TUNING[a] + spread) * scale))];
				}
			}
		}

		@Override
		void setParams(double p0, double p1) {
			roomSize = (float) EffectParameters.reverbRoomSize(p0);
			wet = (float) p1;
		}

		@Override
		void process(float[] buf, int offsetFrames, int frames) {
			final float damp1 = DAMP;
			final float damp2 = 1f - DAMP;
			for (int n = 0, i = offsetFrames * channels; n < frames; n++, i += channels) {
				final float input = (channels == 2 ? buf[i] + buf[i + 1] : buf[i] * 2f) * FIXED_GAIN;
				for (int ch = 0; ch < channels; ch++) {
					float out = 0f;
					final float[][] chCombs = combs[ch];
					final int[] cIdx = combIndex[ch];
					final float[] store = combStore[ch];
					for (int c = 0; c < chCombs.length; c++) {
						final float[] line = chCombs[c];
						final int idx = cIdx[c];
						final float output = line[idx];
						final float filtered = flush(output * damp2 + store[c] * damp1);
						store[c] = filtered;
						line[idx] = input + filtered * roomSize;
						cIdx[c] = idx + 1 == line.length ? 0 : idx + 1;
						out += output;
					}
					final float[][] chAllpasses = allpasses[ch];
					final int[] aIdx = allpassIndex[ch];
					for (int a = 0; a < chAllpasses.length; a++) {
						final float[] line = chAllpasses[a];
						final int idx = aIdx[a];
						final float bufout = line[idx];
						line[idx] = flush(out + bufout * ALLPASS_FEEDBACK);
						out = bufout - out;
						aIdx[a] = idx + 1 == line.length ? 0 : idx + 1;
					}
					buf[i + ch] += out * wet;
				}
			}
		}

		@Override
		void reset() {
			for (int ch = 0; ch < combs.length; ch++) {
				for (float[] line : combs[ch]) java.util.Arrays.fill(line, 0f);
				for (float[] line : allpasses[ch]) java.util.Arrays.fill(line, 0f);
				java.util.Arrays.fill(combIndex[ch], 0);
				java.util.Arrays.fill(allpassIndex[ch], 0);
				java.util.Arrays.fill(combStore[ch], 0f);
			}
		}
	}
}

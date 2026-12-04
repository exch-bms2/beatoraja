package bms.player.beatoraja.audio;

/**
 * 7バンドのグラフィックイコライザー(ピーキングbiquadの直列)。
 * <p>
 * {@link #setSettings} は任意のスレッドから呼べる。{@link #process} はミキサースレッドからのみ呼ぶこと。
 * <ul>
 * <li>全バンドが0dBで内部状態も空のときは何もしない(出力はビット単位で入力と同じ)</li>
 * <li>ゲイン変更は {@link #SLEW_DB_PER_SECOND} の速さで追従させ、ジッパーノイズを防ぐ</li>
 * <li>フィルタ係数と状態は double で持つ(低域バンドの量子化誤差対策)</li>
 * </ul>
 */
final class Equalizer {

	/** バンド幅約1.3オクターブ(隣接バンドの周波数比 約2.5)に相当するQ */
	static final double Q = 1.05;
	/** ゲイン追従速度(dB/秒) */
	static final double SLEW_DB_PER_SECOND = 240.0;
	/** ゲイン追従中に係数を再計算する間隔(フレーム) */
	static final int RAMP_CHUNK_FRAMES = 32;
	/** これ以下の状態値は0とみなす(非正規化数対策・バイパス復帰判定) */
	private static final double STATE_EPSILON = 1e-15;

	private static final int BANDS = EqualizerSettings.BANDS;

	private final int channels;
	private volatile EqualizerSettings settings = EqualizerSettings.FLAT;

	private int sampleRate;
	/** 現在適用中のゲイン(dB) */
	private final double[] current = new double[BANDS];
	/** 帯域ごとの正規化係数 b0, b1, b2, a1, a2 */
	private final double[][] coef = new double[BANDS][5];
	/** 帯域ごとの係数が恒等(0dB または ナイキスト超え)か */
	private final boolean[] identity = new boolean[BANDS];
	/** 転置直接形IIの状態 [band][channel * 2 + {0,1}] */
	private final double[][] state;

	Equalizer(int channels) {
		this.channels = channels;
		state = new double[BANDS][channels * 2];
		java.util.Arrays.fill(identity, true);
	}

	void setSettings(EqualizerSettings settings) {
		this.settings = settings != null ? settings : EqualizerSettings.FLAT;
	}

	EqualizerSettings getSettings() {
		return settings;
	}

	/**
	 * インターリーブされたバッファにEQをかける。
	 *
	 * @return バッファを書き換えた場合 true
	 */
	boolean process(float[] buf, int frames, int sampleRate) {
		if (sampleRate <= 0 || frames <= 0) {
			return false;
		}
		final EqualizerSettings target = settings;
		if (sampleRate != this.sampleRate) {
			this.sampleRate = sampleRate;
			clearState();
			for (int b = 0; b < BANDS; b++) {
				// レート変更時は追従させず即座に反映する(ストリーム再オープン時のみ発生)
				current[b] = target.getEffectiveGain(b);
				updateCoefficients(b);
			}
		}
		if (isIdle(target)) {
			return false;
		}

		final double maxStep = SLEW_DB_PER_SECOND * RAMP_CHUNK_FRAMES / sampleRate;
		for (int offset = 0; offset < frames; offset += RAMP_CHUNK_FRAMES) {
			final int chunk = Math.min(RAMP_CHUNK_FRAMES, frames - offset);
			for (int b = 0; b < BANDS; b++) {
				final double goal = target.getEffectiveGain(b);
				if (current[b] != goal) {
					final double diff = goal - current[b];
					current[b] = Math.abs(diff) <= maxStep ? goal : current[b] + Math.copySign(maxStep, diff);
					updateCoefficients(b);
				}
			}
			for (int b = 0; b < BANDS; b++) {
				if (!identity[b] || hasState(b)) {
					processBand(b, buf, offset, chunk);
				}
			}
		}
		flushDenormals();
		return true;
	}

	/** 全バンドが目標0dBかつ現在0dB、状態も空なら処理不要 */
	private boolean isIdle(EqualizerSettings target) {
		for (int b = 0; b < BANDS; b++) {
			if (target.getEffectiveGain(b) != 0f || current[b] != 0.0 || hasState(b)) {
				return false;
			}
		}
		return true;
	}

	private boolean hasState(int band) {
		for (double z : state[band]) {
			if (z != 0.0) return true;
		}
		return false;
	}

	private void processBand(int band, float[] buf, int offsetFrames, int frames) {
		final double[] c = coef[band];
		final double b0 = c[0], b1 = c[1], b2 = c[2], a1 = c[3], a2 = c[4];
		final double[] z = state[band];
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
			z[ch * 2] = z1;
			z[ch * 2 + 1] = z2;
		}
	}

	/** RBJ Audio EQ Cookbook のピーキングEQ */
	private void updateCoefficients(int band) {
		final double freq = EqualizerSettings.getBandFrequency(band);
		final double[] c = coef[band];
		if (current[band] == 0.0 || freq >= sampleRate * 0.45) {
			c[0] = 1; c[1] = 0; c[2] = 0; c[3] = 0; c[4] = 0;
			identity[band] = true;
			return;
		}
		final double a = Math.pow(10.0, current[band] / 40.0);
		final double w0 = 2.0 * Math.PI * freq / sampleRate;
		final double alpha = Math.sin(w0) / (2.0 * Q);
		final double cos = Math.cos(w0);
		final double a0 = 1.0 + alpha / a;
		c[0] = (1.0 + alpha * a) / a0;
		c[1] = (-2.0 * cos) / a0;
		c[2] = (1.0 - alpha * a) / a0;
		c[3] = (-2.0 * cos) / a0;
		c[4] = (1.0 - alpha / a) / a0;
		identity[band] = false;
	}

	private void flushDenormals() {
		for (double[] z : state) {
			for (int i = 0; i < z.length; i++) {
				if (Math.abs(z[i]) < STATE_EPSILON) z[i] = 0.0;
			}
		}
	}

	private void clearState() {
		for (double[] z : state) {
			java.util.Arrays.fill(z, 0.0);
		}
	}

	/** テスト用: 現在適用中のゲイン */
	double getCurrentGain(int band) {
		return current[band];
	}
}

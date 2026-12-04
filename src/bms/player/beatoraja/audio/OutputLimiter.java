package bms.player.beatoraja.audio;

/**
 * 出力段のピークリミッター(ステレオリンク、即時アタック)。ミキサースレッドからのみ使う。
 * <p>
 * EQ・FXでブーストした信号が {@link #CEILING} を超えないようにゲインを下げ、{@link #RELEASE_SECONDS} で戻す。
 * ゲインが1のときは超えないサンプルに一切手を加えない(ビット単位でそのまま)。
 */
final class OutputLimiter {

	static final float CEILING = 0.98f;
	static final double RELEASE_SECONDS = 0.15;

	private final int channels;
	private double gain = 1.0;

	OutputLimiter(int channels) {
		this.channels = channels;
	}

	/** ゲインが1(何もしていない状態)か */
	boolean isIdle() {
		return gain == 1.0;
	}

	double getGain() {
		return gain;
	}

	void process(float[] buf, int frames, int sampleRate) {
		if (sampleRate <= 0) {
			return;
		}
		final double release = 1.0 - Math.exp(-1.0 / (RELEASE_SECONDS * sampleRate));
		double g = gain;
		for (int n = 0, i = 0; n < frames; n++, i += channels) {
			float peak = Math.abs(buf[i]);
			if (channels == 2) {
				peak = Math.max(peak, Math.abs(buf[i + 1]));
			}
			if (!(peak == peak)) {
				// NaNは扱わない
				continue;
			}
			if (peak * g > CEILING) {
				g = CEILING / peak;
			}
			if (g < 1.0) {
				final float fg = (float) g;
				buf[i] *= fg;
				if (channels == 2) {
					buf[i + 1] *= fg;
				}
				g += (1.0 - g) * release;
				if (1.0 - g < 1e-6) {
					g = 1.0;
				}
			}
		}
		gain = g;
	}
}

package bms.player.beatoraja.audio;

/**
 * FXスロット1つ分の実行状態。ミキサースレッドからのみ使う。
 * <ul>
 * <li>ON/OFF・種類・対象の切り替えは {@link #FADE_SECONDS} のクロスフェードで行う。
 * 種類や対象を変えるときは一度フェードアウトしてから切り替え、フェードインする</li>
 * <li>パラメータは {@link #PARAM_SMOOTH_SECONDS} の時定数で追従させる</li>
 * <li>停止中(フェード0)は何もしないので、バッファはビット単位でそのまま</li>
 * <li>エフェクト本体とそのバッファは、その種類が最初に選ばれたとき・サンプルレートが変わったときに確保する</li>
 * </ul>
 */
final class EffectSlot {

	static final double FADE_SECONDS = 0.02;
	static final double PARAM_SMOOTH_SECONDS = 0.05;
	static final int CHUNK_FRAMES = 32;

	private final int channels;
	private final AudioEffect[] effects = new AudioEffect[EffectType.VALUES.length];
	private final float[] dry;

	private int sampleRate;
	private EffectType type = EffectType.NONE;
	private EffectTarget target = EffectTarget.MASTER;
	private AudioEffect effect;
	private double fade;
	private double fadeTarget;
	private final double[] param = new double[EffectSettings.PARAMS];
	private final double[] paramTarget = new double[EffectSettings.PARAMS];

	EffectSlot(int channels) {
		this.channels = channels;
		dry = new float[CHUNK_FRAMES * channels];
	}

	/**
	 * ブロックの先頭で呼び、設定を取り込む。種類・対象の切り替えはフェードが0のときだけ行う。
	 */
	void update(EffectSettings settings, int slot, int sampleRate) {
		final boolean active = settings.isActive(slot);
		final EffectType wantType = settings.getType(slot);
		final EffectTarget wantTarget = settings.getTarget(slot);
		for (int p = 0; p < EffectSettings.PARAMS; p++) {
			paramTarget[p] = settings.getParam(slot, p) / (double) EffectSettings.PARAM_MAX;
		}

		if (sampleRate != this.sampleRate) {
			// ストリーム再オープン時: バッファを作り直し、新しいレートでフェードインし直す
			this.sampleRate = sampleRate;
			java.util.Arrays.fill(effects, null);
			effect = null;
			type = EffectType.NONE;
			fade = 0;
		}
		if (fade == 0 && (wantType != type || wantTarget != target)) {
			type = active ? wantType : EffectType.NONE;
			target = wantTarget;
			effect = active ? obtain(wantType) : null;
			if (effect != null) {
				effect.reset();
				System.arraycopy(paramTarget, 0, param, 0, param.length);
			}
		}
		fadeTarget = active && effect != null && wantType == type && wantTarget == target ? 1 : 0;
	}

	private AudioEffect obtain(EffectType t) {
		AudioEffect e = effects[t.ordinal()];
		if (e == null) {
			e = AudioEffect.create(t);
			if (e != null) {
				e.prepare(sampleRate, channels);
				effects[t.ordinal()] = e;
			}
		}
		return e;
	}

	/** 処理が必要か(鳴っている、またはフェード中) */
	boolean isRunning() {
		return effect != null && (fade > 0 || fadeTarget > 0);
	}

	EffectTarget getTarget() {
		return target;
	}

	/** テスト用 */
	double getFade() {
		return fade;
	}

	/** テスト用 */
	EffectType getType() {
		return type;
	}

	void process(float[] buf, int frames) {
		if (!isRunning()) {
			return;
		}
		final AudioEffect fx = effect;
		final double fadeStep = CHUNK_FRAMES / (FADE_SECONDS * sampleRate);
		final double smooth = 1.0 - Math.exp(-CHUNK_FRAMES / (PARAM_SMOOTH_SECONDS * sampleRate));
		for (int offset = 0; offset < frames; offset += CHUNK_FRAMES) {
			final int chunk = Math.min(CHUNK_FRAMES, frames - offset);
			for (int p = 0; p < param.length; p++) {
				final double diff = paramTarget[p] - param[p];
				param[p] = Math.abs(diff) < 1e-4 ? paramTarget[p] : param[p] + diff * smooth;
			}
			fx.setParams(param[0], param[1]);

			final double f0 = fade;
			final double f1 = fadeTarget > f0 ? Math.min(fadeTarget, f0 + fadeStep) : Math.max(fadeTarget, f0 - fadeStep);
			final int base = offset * channels;
			final int length = chunk * channels;
			if (f0 == 1.0 && f1 == 1.0) {
				fx.process(buf, offset, chunk);
			} else {
				System.arraycopy(buf, base, dry, 0, length);
				fx.process(buf, offset, chunk);
				for (int n = 0; n < chunk; n++) {
					final float f = (float) (f0 + (f1 - f0) * (n + 1) / chunk);
					for (int c = 0; c < channels; c++) {
						final int i = n * channels + c;
						buf[base + i] = dry[i] + (buf[base + i] - dry[i]) * f;
					}
				}
			}
			fade = f1;
			if (fade == 0.0) {
				// フェードアウト完了。残りはドライのまま
				fx.reset();
				break;
			}
		}
	}
}

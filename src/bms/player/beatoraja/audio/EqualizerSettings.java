package bms.player.beatoraja.audio;

import java.util.Arrays;

/**
 * グラフィックイコライザーの設定値(不変)。
 * <p>
 * UIスレッドで作成し、ミキサースレッドへ参照ごと受け渡す。
 */
public final class EqualizerSettings {

	/** 各バンドの中心周波数(Hz)。LR2 の7バンドEQと同じ並び */
	private static final float[] BAND_FREQUENCIES = { 62f, 160f, 400f, 1000f, 2500f, 6250f, 16000f };
	public static final int BANDS = BAND_FREQUENCIES.length;
	public static final float MIN_GAIN_DB = -12f;
	public static final float MAX_GAIN_DB = 12f;

	/** EQ無効(全バンド0dB) */
	public static final EqualizerSettings FLAT = new EqualizerSettings(false, new float[BANDS]);

	private final boolean enabled;
	private final float[] gains;

	private EqualizerSettings(boolean enabled, float[] gains) {
		this.enabled = enabled;
		this.gains = gains;
	}

	/**
	 * @param enabled EQを有効にするか
	 * @param gains 各バンドのゲイン(dB)。null・長さ不足・非有限値は0dB、範囲外は丸める
	 */
	public static EqualizerSettings of(boolean enabled, float[] gains) {
		return new EqualizerSettings(enabled, sanitize(gains));
	}

	/**
	 * 保存値を正規化したコピーを返す。長さは常に {@link #BANDS}。
	 */
	public static float[] sanitize(float[] gains) {
		float[] result = new float[BANDS];
		if (gains != null) {
			for (int i = 0; i < BANDS && i < gains.length; i++) {
				float g = gains[i];
				result[i] = Float.isFinite(g) ? Math.max(MIN_GAIN_DB, Math.min(MAX_GAIN_DB, g)) : 0f;
			}
		}
		return result;
	}

	public static float getBandFrequency(int band) {
		return BAND_FREQUENCIES[band];
	}

	public boolean isEnabled() {
		return enabled;
	}

	/** 指定バンドの設定ゲイン(dB)。無効時も設定値をそのまま返す */
	public float getGain(int band) {
		return gains[band];
	}

	/** 実際に適用されるゲイン(dB)。無効時は0 */
	public float getEffectiveGain(int band) {
		return enabled ? gains[band] : 0f;
	}

	public float[] getGains() {
		return gains.clone();
	}

	/** 適用しても音が変わらないか */
	public boolean isFlat() {
		if (!enabled) return true;
		for (float g : gains) {
			if (g != 0f) return false;
		}
		return true;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof EqualizerSettings other && enabled == other.enabled && Arrays.equals(gains, other.gains);
	}

	@Override
	public int hashCode() {
		return Boolean.hashCode(enabled) * 31 + Arrays.hashCode(gains);
	}

	@Override
	public String toString() {
		return "EqualizerSettings[enabled=" + enabled + ", gains=" + Arrays.toString(gains) + "]";
	}
}

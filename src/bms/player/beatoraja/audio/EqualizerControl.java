package bms.player.beatoraja.audio;

import bms.player.beatoraja.AudioConfig;

/**
 * ゲーム内(スキンのスライダー・ボタン、Lua)からのイコライザー操作。
 * <p>
 * 設定値({@link AudioConfig})を更新し、動作中のオーディオドライバへ即座に反映する。
 * LR2 と同じく1dB刻みで扱う。
 */
public final class EqualizerControl {

	/** ゲインの刻み(dB) */
	public static final float STEP_DB = 1f;

	private EqualizerControl() {
	}

	/**
	 * スライダー位置(0.0 - 1.0)をゲイン(dB)に変換する。
	 */
	public static float rateToGain(float rate) {
		if (!Float.isFinite(rate)) {
			return 0f;
		}
		float r = Math.max(0f, Math.min(1f, rate));
		float db = EqualizerSettings.MIN_GAIN_DB + r * (EqualizerSettings.MAX_GAIN_DB - EqualizerSettings.MIN_GAIN_DB);
		return roundGain(db);
	}

	/**
	 * ゲイン(dB)をスライダー位置(0.0 - 1.0)に変換する。
	 */
	public static float gainToRate(float gain) {
		float g = Math.max(EqualizerSettings.MIN_GAIN_DB, Math.min(EqualizerSettings.MAX_GAIN_DB, gain));
		return (g - EqualizerSettings.MIN_GAIN_DB) / (EqualizerSettings.MAX_GAIN_DB - EqualizerSettings.MIN_GAIN_DB);
	}

	/** 刻みに丸める。-0 は 0 にする */
	public static float roundGain(float gain) {
		if (!Float.isFinite(gain)) {
			return 0f;
		}
		float rounded = Math.round(gain / STEP_DB) * STEP_DB;
		return rounded == 0f ? 0f : rounded;
	}

	/**
	 * バンドのゲインを設定し、ドライバへ反映する。
	 *
	 * @param driver 動作中のドライバ。nullなら設定のみ更新する
	 */
	public static void setGain(AudioConfig config, AudioDriver driver, int band, float gain) {
		if (config == null || band < 0 || band >= EqualizerSettings.BANDS) {
			return;
		}
		float rounded = roundGain(gain);
		if (config.getEqualizerGain(band) == rounded) {
			return;
		}
		config.setEqualizerGain(band, rounded);
		apply(config, driver);
	}

	public static void setEnabled(AudioConfig config, AudioDriver driver, boolean enabled) {
		if (config == null || config.isEqualizerEnabled() == enabled) {
			return;
		}
		config.setEqualizerEnabled(enabled);
		apply(config, driver);
	}

	public static void toggle(AudioConfig config, AudioDriver driver) {
		if (config != null) {
			setEnabled(config, driver, !config.isEqualizerEnabled());
		}
	}

	/** 全バンドを0dBに戻す(有効/無効は変えない) */
	public static void reset(AudioConfig config, AudioDriver driver) {
		if (config == null) {
			return;
		}
		config.setEqualizer(null);
		apply(config, driver);
	}

	/** 設定値をドライバへ反映する */
	public static void apply(AudioConfig config, AudioDriver driver) {
		if (config != null && driver != null) {
			driver.setEqualizer(config.getEqualizerSettings());
		}
	}
}

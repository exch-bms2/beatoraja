package bms.player.beatoraja.audio;

import bms.player.beatoraja.AudioConfig;

/**
 * ゲーム内(スキンのスライダー・ボタン、Lua)からのFX操作。
 * <p>
 * 設定値({@link AudioConfig})を更新し、動作中のオーディオドライバへ即座に反映する。
 * 範囲外のスロットは無視する。
 */
public final class EffectControl {

	private EffectControl() {
	}

	/** スライダー位置(0.0 - 1.0)をパラメータ(0 - 100)に変換する */
	public static int rateToParam(float rate) {
		if (!Float.isFinite(rate)) {
			return EffectSettings.DEFAULT_PARAM;
		}
		return Math.round(Math.max(0f, Math.min(1f, rate)) * EffectSettings.PARAM_MAX);
	}

	/** パラメータ(0 - 100)をスライダー位置(0.0 - 1.0)に変換する */
	public static float paramToRate(int param) {
		return Math.max(0, Math.min(EffectSettings.PARAM_MAX, param)) / (float) EffectSettings.PARAM_MAX;
	}

	private static boolean valid(AudioConfig config, int slot) {
		return config != null && slot >= 0 && slot < EffectSettings.SLOTS;
	}

	public static void setEnabled(AudioConfig config, AudioDriver driver, int slot, boolean enabled) {
		if (!valid(config, slot) || config.isEffectEnabled(slot) == enabled) {
			return;
		}
		config.setEffectEnabled(slot, enabled);
		apply(config, driver);
	}

	public static void toggle(AudioConfig config, AudioDriver driver, int slot) {
		if (valid(config, slot)) {
			setEnabled(config, driver, slot, !config.isEffectEnabled(slot));
		}
	}

	public static void setType(AudioConfig config, AudioDriver driver, int slot, int type) {
		if (!valid(config, slot) || type < 0 || type >= EffectType.VALUES.length || config.getEffectType(slot) == type) {
			return;
		}
		config.setEffectType(slot, type);
		apply(config, driver);
	}

	/** 種類を順に切り替える(direction が負なら逆順) */
	public static void cycleType(AudioConfig config, AudioDriver driver, int slot, int direction) {
		if (valid(config, slot)) {
			setType(config, driver, slot, cycle(config.getEffectType(slot), EffectType.VALUES.length, direction));
		}
	}

	public static void setTarget(AudioConfig config, AudioDriver driver, int slot, int target) {
		if (!valid(config, slot) || target < 0 || target >= EffectTarget.VALUES.length
				|| config.getEffectTarget(slot) == target) {
			return;
		}
		config.setEffectTarget(slot, target);
		apply(config, driver);
	}

	/** 対象を順に切り替える(direction が負なら逆順) */
	public static void cycleTarget(AudioConfig config, AudioDriver driver, int slot, int direction) {
		if (valid(config, slot)) {
			setTarget(config, driver, slot, cycle(config.getEffectTarget(slot), EffectTarget.VALUES.length, direction));
		}
	}

	/**
	 * @param value 0 - 100。範囲外は丸める
	 */
	public static void setParam(AudioConfig config, AudioDriver driver, int slot, int param, int value) {
		if (!valid(config, slot) || param < 0 || param >= EffectSettings.PARAMS) {
			return;
		}
		int clamped = Math.max(0, Math.min(EffectSettings.PARAM_MAX, value));
		if (config.getEffectParam(slot, param) == clamped) {
			return;
		}
		config.setEffectParam(slot, param, clamped);
		apply(config, driver);
	}

	/** 設定値をドライバへ反映する */
	public static void apply(AudioConfig config, AudioDriver driver) {
		if (config != null && driver != null) {
			driver.setEffects(config.getEffectSettings());
		}
	}

	private static int cycle(int current, int size, int direction) {
		return (current + (direction >= 0 ? 1 : size - 1)) % size;
	}
}

package bms.player.beatoraja.audio;

import java.util.Arrays;

/**
 * FXスロット(LR2 の FX#0 - FX#2)の設定値(不変)。
 * <p>
 * UIスレッドで作成し、ミキサースレッドへ参照ごと受け渡す。
 * パラメータは各スロット2つ(p0, p1)で、0 - {@link #PARAM_MAX} の整数。意味は種類ごとに異なる(docs/effects.md)。
 */
public final class EffectSettings {

	public static final int SLOTS = 3;
	public static final int PARAMS = 2;
	public static final int PARAM_MAX = 100;
	public static final int DEFAULT_PARAM = 50;

	/** 全スロット無効 */
	public static final EffectSettings NONE = of(null, null, null, null);

	private final boolean[] enabled;
	private final EffectType[] types;
	private final EffectTarget[] targets;
	private final int[] params;

	private EffectSettings(boolean[] enabled, EffectType[] types, EffectTarget[] targets, int[] params) {
		this.enabled = enabled;
		this.types = types;
		this.targets = targets;
		this.params = params;
	}

	/**
	 * 保存値から作る。null・長さ不足・範囲外の値は正規化する。
	 *
	 * @param enabled スロットごとのON/OFF
	 * @param types スロットごとの種類({@link EffectType} の序数)
	 * @param targets スロットごとの対象({@link EffectTarget} の序数)
	 * @param params slot * {@link #PARAMS} + p の並び
	 */
	public static EffectSettings of(boolean[] enabled, int[] types, int[] targets, int[] params) {
		boolean[] e = sanitizeEnabled(enabled);
		int[] t = sanitizeTypes(types);
		int[] g = sanitizeTargets(targets);
		EffectType[] ty = new EffectType[SLOTS];
		EffectTarget[] tg = new EffectTarget[SLOTS];
		for (int i = 0; i < SLOTS; i++) {
			ty[i] = EffectType.of(t[i]);
			tg[i] = EffectTarget.of(g[i]);
		}
		return new EffectSettings(e, ty, tg, sanitizeParams(params));
	}

	public static boolean[] sanitizeEnabled(boolean[] values) {
		boolean[] result = new boolean[SLOTS];
		if (values != null) {
			System.arraycopy(values, 0, result, 0, Math.min(SLOTS, values.length));
		}
		return result;
	}

	public static int[] sanitizeTypes(int[] values) {
		return sanitizeIndices(values, EffectType.VALUES.length, 0);
	}

	public static int[] sanitizeTargets(int[] values) {
		return sanitizeIndices(values, EffectTarget.VALUES.length, 0);
	}

	public static int[] sanitizeParams(int[] values) {
		int[] result = new int[SLOTS * PARAMS];
		Arrays.fill(result, DEFAULT_PARAM);
		if (values != null) {
			for (int i = 0; i < result.length && i < values.length; i++) {
				result[i] = Math.max(0, Math.min(PARAM_MAX, values[i]));
			}
		}
		return result;
	}

	private static int[] sanitizeIndices(int[] values, int size, int fallback) {
		int[] result = new int[SLOTS];
		Arrays.fill(result, fallback);
		if (values != null) {
			for (int i = 0; i < SLOTS && i < values.length; i++) {
				result[i] = values[i] >= 0 && values[i] < size ? values[i] : fallback;
			}
		}
		return result;
	}

	public boolean isEnabled(int slot) {
		return enabled[slot];
	}

	public EffectType getType(int slot) {
		return types[slot];
	}

	public EffectTarget getTarget(int slot) {
		return targets[slot];
	}

	/** @return 0 - {@link #PARAM_MAX} */
	public int getParam(int slot, int param) {
		return params[slot * PARAMS + param];
	}

	/** スロットが音を変えるか(ON かつ種類が NONE でない) */
	public boolean isActive(int slot) {
		return enabled[slot] && types[slot] != EffectType.NONE;
	}

	/** いずれかのスロットが音を変えるか */
	public boolean isAnyActive() {
		for (int i = 0; i < SLOTS; i++) {
			if (isActive(i)) return true;
		}
		return false;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof EffectSettings other && Arrays.equals(enabled, other.enabled)
				&& Arrays.equals(types, other.types) && Arrays.equals(targets, other.targets)
				&& Arrays.equals(params, other.params);
	}

	@Override
	public int hashCode() {
		return ((Arrays.hashCode(enabled) * 31 + Arrays.hashCode(types)) * 31 + Arrays.hashCode(targets)) * 31
				+ Arrays.hashCode(params);
	}

	@Override
	public String toString() {
		StringBuilder sb = new StringBuilder("EffectSettings[");
		for (int i = 0; i < SLOTS; i++) {
			if (i > 0) sb.append(", ");
			sb.append(i).append('=').append(enabled[i] ? "on " : "off ").append(types[i]).append('/').append(targets[i])
					.append('(').append(getParam(i, 0)).append(',').append(getParam(i, 1)).append(')');
		}
		return sb.append(']').toString();
	}
}

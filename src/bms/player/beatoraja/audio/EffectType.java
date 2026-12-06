package bms.player.beatoraja.audio;

/**
 * FXの種類。並びは LR2 の FXTYPE ボタン(none/reverb/delay/lpf/hpf/flanger/chorus/dist)と同じ。
 */
public enum EffectType {
	NONE,
	REVERB,
	DELAY,
	LOWPASS,
	HIGHPASS,
	FLANGER,
	CHORUS,
	DISTORTION;

	static final EffectType[] VALUES = values();

	/** 範囲外は {@link #NONE} */
	public static EffectType of(int index) {
		return index >= 0 && index < VALUES.length ? VALUES[index] : NONE;
	}
}

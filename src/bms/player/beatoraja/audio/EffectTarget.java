package bms.player.beatoraja.audio;

/**
 * FXをかける対象。並びは LR2 の FXTARGET ボタン(master/key/bgm)と同じ。
 */
public enum EffectTarget {
	/** 全バス合算後(システム音を含む) */
	MASTER,
	/** 鍵盤音・判定音({@link AudioBus#KEY}) */
	KEY,
	/** BGレーン({@link AudioBus#BG}) */
	BGM;

	static final EffectTarget[] VALUES = values();

	/** 範囲外は {@link #MASTER} */
	public static EffectTarget of(int index) {
		return index >= 0 && index < VALUES.length ? VALUES[index] : MASTER;
	}
}

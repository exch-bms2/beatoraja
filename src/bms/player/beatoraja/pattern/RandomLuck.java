package bms.player.beatoraja.pattern;

import java.util.Arrays;
import java.util.ResourceBundle;

/**
 * RANDOM で引く配置の運。全配置を当たりの順に並べたときの、引く範囲を表す。{@link LaneLuck} が順位を付ける
 */
public enum RandomLuck {
	GREAT_WIN(0, 0.05),
	WIN(0, 0.25),
	/** 通常の RANDOM。範囲を絞らない */
	NORMAL(0, 1),
	LOSE(0.75, 1),
	GREAT_LOSE(0.95, 1);

	private final double from;
	private final double to;

	RandomLuck(double from, double to) {
		this.from = from;
		this.to = to;
	}

	/** 保存とスキンに使う番号。2 が通常 */
	public int id() {
		return ordinal();
	}

	/** 表示名。ランチャーとスキンで同じ言語リソースを使う */
	public String label() {
		return Labels.VALUES[ordinal()];
	}

	/** 上位何%か(1〜100)を付けた表示名 */
	public String label(int percent) {
		final String[] ranked = Labels.RANKED[ordinal()];
		if (ranked[percent] == null) {
			ranked[percent] = String.format(Labels.RANK, label(), percent);
		}
		return ranked[percent];
	}

	double from() {
		return from;
	}

	double to() {
		return to;
	}

	/** 範囲外の番号は通常とみなす */
	public static RandomLuck get(int id) {
		return id >= 0 && id < values().length ? values()[id] : NORMAL;
	}

	/** 毎フレーム描画から呼ばれるので、作った文字列を使い回す */
	private static final class Labels {
		private static final ResourceBundle BUNDLE = ResourceBundle.getBundle("resources.UIResources");
		private static final String RANK = BUNDLE.getString("RANDOM_LUCK_RANK");
		private static final String[] VALUES = Arrays.stream(values())
				.map(luck -> BUNDLE.getString("RANDOM_LUCK_" + luck.name())).toArray(String[]::new);
		private static final String[][] RANKED = new String[values().length][101];
	}
}

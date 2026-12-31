package bms.player.beatoraja.select;

/**
 * バーのソートの種類。並び順は {@link BarComparators} にある
 *
 * @author exch
 */
public enum BarSorter {

	/** 楽曲/タイトル名ソート */
	TITLE,
	/** アーティスト名ソート */
	ARTIST,
	/** 楽曲のBPMソート */
	BPM,
	/** 楽曲の長さソート */
	LENGTH,
	/** レベルソート */
	LEVEL,
	/** クリアランプソート */
	CLEAR,
	/** スコアレートソート */
	SCORE,
	/** ミスカウントソート */
	MISSCOUNT,
	/** Durationソート */
	DURATION,
	/** 最終更新日時ソート */
	LASTUPDATE,
	RIVALCOMPARE_CLEAR,
	RIVALCOMPARE_SCORE,
	/** 次に狙うランプに近い順 */
	NEXTCLEAR;

	public static final BarSorter[] defaultSorter = {TITLE, ARTIST, BPM, LENGTH, LEVEL, CLEAR, SCORE, MISSCOUNT};

	public static final BarSorter[] allSorter = BarSorter.values();
}

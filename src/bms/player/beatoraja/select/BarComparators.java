package bms.player.beatoraja.select;

import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.FolderBar;
import bms.player.beatoraja.select.bar.SongBar;

import java.util.Comparator;

/**
 * {@link BarSorter} ごとのバーの並び順
 *
 * @author exch
 */
final class BarComparators {


	/**
	 * 楽曲/タイトル名ソート
	 */
	private static final Comparator<Bar> TITLE = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar || o1 instanceof FolderBar) && !(o2 instanceof SongBar || o2 instanceof FolderBar)) {
			return 0;
		}
		if (!(o1 instanceof SongBar || o1 instanceof FolderBar)) {
			return 1;
		}
		if (!(o2 instanceof SongBar || o2 instanceof FolderBar)) {
			return -1;
		}

		if((o1 instanceof SongBar && o2 instanceof SongBar)){
			//タイトルの比較値を変数で保持
			int title_compare;
			title_compare = ((SongBar)o1).getSongData().getTitle().compareToIgnoreCase(((SongBar)o2).getSongData().getTitle());

			if(title_compare == 0){ //タイトルが一致
				return Integer.compare(((SongBar)o1).getSongData().getDifficulty(), ((SongBar)o2).getSongData().getDifficulty());
			}else{ //タイトルが不一致
				return title_compare;
			}
		}else{
			return o1.getTitle().compareToIgnoreCase(o2.getTitle()) ;
		}
	});
	/**
	 * アーティスト名ソート
	 */
	private static final Comparator<Bar> ARTIST = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (!((SongBar)o1).existsSong() && !((SongBar)o2).existsSong()) {
			return 0;
		}
		if (!((SongBar)o1).existsSong()) {
			return 1;
		}
		if (!((SongBar)o2).existsSong()) {
			return -1;
		}
		return ((SongBar)o1).getSongData().getArtist().compareToIgnoreCase(((SongBar)o2).getSongData().getArtist());
	});
	/**
	 * 楽曲のBPMソート
	 */
	private static final Comparator<Bar> BPM = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (!((SongBar)o1).existsSong() && !((SongBar)o2).existsSong()) {
			return 0;
		}
		if (!((SongBar)o1).existsSong()) {
			return 1;
		}
		if (!((SongBar)o2).existsSong()) {
			return -1;
		}
		return Integer.compare(((SongBar) o1).getSongData().getMaxbpm(), ((SongBar) o2).getSongData().getMaxbpm());
	});
	/**
	 * 楽曲の長さソート
	 */
	private static final Comparator<Bar> LENGTH = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (!((SongBar)o1).existsSong() && !((SongBar)o2).existsSong()) {
			return 0;
		}
		if (!((SongBar)o1).existsSong()) {
			return 1;
		}
		if (!((SongBar)o2).existsSong()) {
			return -1;
		}
		return Integer.compare(((SongBar) o1).getSongData().getLength(), ((SongBar) o2).getSongData().getLength());
	});
	/**
	 * レベルソート
	 */
	private static final Comparator<Bar> LEVEL = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (!((SongBar)o1).existsSong() && !((SongBar)o2).existsSong()) {
			return 0;
		}
		if (!((SongBar)o1).existsSong()) {
			return 1;
		}
		if (!((SongBar)o2).existsSong()) {
			return -1;
		}

		//levelが同じ場合はDifficultyでソート
		final int levelSort = Integer.compare(((SongBar) o1).getSongData().getLevel(), ((SongBar) o2).getSongData().getLevel());
		if(levelSort == 0){
			return Integer.compare(((SongBar)o1).getSongData().getDifficulty(), ((SongBar)o2).getSongData().getDifficulty());
		}else{
			return levelSort;
		}
	});
	/**
	 * クリアランプソート
	 */
	private static final Comparator<Bar> CLEAR = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (o1.getScore() == null && o2.getScore() == null) {
			return 0;
		}
		if (o1.getScore() == null) {
			return 1;
		}
		if (o2.getScore() == null) {
			return -1;
		}
		return o1.getScore().getClear() - o2.getScore().getClear();
	});
	/**
	 * スコアレートソート
	 */
	private static final Comparator<Bar> SCORE = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		final int n1 = o1.getScore() != null ? o1.getScore().getNotes() : 0;
		final int n2 = o2.getScore() != null ? o2.getScore().getNotes() : 0;
		if (n1 == 0 && n2 == 0) {
			return 0;
		}
		if (n1 == 0) {
			return 1;
		}
		if (n2 == 0) {
			return -1;
		}
		return Float.compare(
				o1.getScore().getRuleMaxScore() > 0 ? (float) o1.getScore().getRuleScore() / o1.getScore().getRuleMaxScore() : 0,
				o2.getScore().getRuleMaxScore() > 0 ? (float) o2.getScore().getRuleScore() / o2.getScore().getRuleMaxScore() : 0
		);
	});
	/**
	 * ミスカウントソート
	 */
	private static final Comparator<Bar> MISSCOUNT = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (o1.getScore() == null && o2.getScore() == null) {
			return 0;
		}
		if (o1.getScore() == null) {
			return 1;
		}
		if (o2.getScore() == null) {
			return -1;
		}
		return Integer.compare(o1.getScore().getMinbp(), o2.getScore().getMinbp());
	});
	/**
	 * Durationソート
	 */
	private static final Comparator<Bar> DURATION = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		
		final boolean existsDuration1 = (o1.getScore() != null && o1.getScore().getAvgjudge() != Long.MAX_VALUE);
		final boolean existsDuration2 = (o2.getScore() != null && o2.getScore().getAvgjudge() != Long.MAX_VALUE);
		if (!existsDuration1 && !existsDuration2) {
			return 0;
		}
		if (!existsDuration1) {
			return 1;
		}
		if (!existsDuration2) {
			return -1;
		}
		return Long.compare(o1.getScore().getAvgjudge(), o2.getScore().getAvgjudge());
	});
	/**
	 * 最終更新日時ソート
	 */
	private static final Comparator<Bar> LASTUPDATE = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if (o1.getScore() == null && o2.getScore() == null) {
			return 0;
		}
		if (o1.getScore() == null) {
			return 1;
		}
		if (o2.getScore() == null) {
			return -1;
		}
		return Long.compare(o1.getScore().getDate(), o2.getScore().getDate());
	});
	private static final Comparator<Bar> RIVALCOMPARE_CLEAR = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		if ((o1.getScore() == null || o1.getRivalScore() == null) && (o2.getScore() == null || o2.getRivalScore() == null)) {
			return 0;
		}
		if (o1.getScore() == null || o1.getRivalScore() == null) {
			return 1;
		}
		if (o2.getScore() == null || o2.getRivalScore() == null) {
			return -1;
		}
		return (o1.getScore().getClear() - o1.getRivalScore().getClear()) - (o2.getScore().getClear() - o2.getRivalScore().getClear());
	});
	private static final Comparator<Bar> RIVALCOMPARE_SCORE = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		final int n1 = o1.getScore() != null ? o1.getScore().getNotes() : 0;
		final int n2 = o2.getScore() != null ? o2.getScore().getNotes() : 0;
		final int r1 = o1.getRivalScore() != null ? o1.getRivalScore().getNotes() : 0;
		final int r2 = o2.getRivalScore() != null ? o2.getRivalScore().getNotes() : 0;
		if ((n1 == 0 || r1 == 0) && (n2 == 0 || r2 == 0)) {
			return 0;
		}
		if (n1 == 0 || r1 == 0) {
			return 1;
		}
		if (n2 == 0 || r2 == 0) {
			return -1;
		}
		return Float.compare(
				(float) o1.getScore().getExscore() / n1 - (float) o1.getRivalScore().getExscore() / r1,
				(float) o2.getScore().getExscore() / n2 - (float) o2.getRivalScore().getExscore() / r2
		);
	});

	/**
	 * 次に狙うランプに近い順。記録がない譜面は、記録がある譜面の後に置く
	 */
	private static final Comparator<Bar> NEXTCLEAR = missingChartsLast((o1, o2) -> {
		if (!(o1 instanceof SongBar) || !(o2 instanceof SongBar)) {
			return TITLE.compare(o1, o2);
		}
		return Double.compare(nextClearRate(o2), nextClearRate(o1));
	});

	private static double nextClearRate(Bar bar) {
		final NextClear next = bar.getScore() != null ? bar.getScore().getNextClear() : null;
		return next == null ? -2 : next.rate() == null ? -1 : next.rate();
	}

	private BarComparators() {
	}

	static Comparator<Bar> of(BarSorter sorter) {
		return switch (sorter) {
			case TITLE -> TITLE;
			case ARTIST -> ARTIST;
			case BPM -> BPM;
			case LENGTH -> LENGTH;
			case LEVEL -> LEVEL;
			case CLEAR -> CLEAR;
			case SCORE -> SCORE;
			case MISSCOUNT -> MISSCOUNT;
			case DURATION -> DURATION;
			case LASTUPDATE -> LASTUPDATE;
			case RIVALCOMPARE_CLEAR -> RIVALCOMPARE_CLEAR;
			case RIVALCOMPARE_SCORE -> RIVALCOMPARE_SCORE;
			case NEXTCLEAR -> NEXTCLEAR;
		};
	}

	private static Comparator<Bar> missingChartsLast(Comparator<Bar> sorter) {
		return (first, second) -> {
			boolean firstMissing = first instanceof SongBar song && !song.existsSong();
			boolean secondMissing = second instanceof SongBar song && !song.existsSong();
			if (firstMissing && secondMissing) {
				return first.getTitle().compareToIgnoreCase(second.getTitle());
			}
			if (firstMissing != secondMissing) {
				return firstMissing ? 1 : -1;
			}
			return sorter.compare(first, second);
		};
	}
}

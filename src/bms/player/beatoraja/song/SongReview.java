package bms.player.beatoraja.song;

import java.math.BigDecimal;

/**
 * ユーザーの楽曲評価情報
 * 
 * @author exch
 */
public class SongReview {

	/**
	 * 譜面のハッシュ値
	 */
	private String sha256;

	private String tag = "";

	private int favorite;
	private int hidden;

	/** Local visibility only: bit 1 hides the song, bit 2 hides the chart. */
	public int getHidden() { return hidden; }
	public void setHidden(int hidden) { this.hidden = hidden & 3; }


	private double levelreview;
	private String levelreviewText = "";
	
	private String comment = "";

	public static final int FAVORITE_SONG = 1;
	public static final int FAVORITE_CHART = 2;
	public static final int INVISIBLE_SONG = 4;
	public static final int INVISIBLE_CHART = 8;

	public String getSha256() {
		return sha256;
	}

	public void setSha256(String sha256) {
		this.sha256 = sha256;
	}

	public String getTag() {
		return tag;
	}

	public void setTag(String tag) {
		this.tag = tag;
	}

	public int getFavorite() {
		// Legacy skins still consume bookmarks/visibility as a single four-bit value.
		return (favorite & 3) | ((hidden & 3) << 2);
	}

	public void setFavorite(int favorite) {
		this.favorite = favorite & 3;
		this.hidden = (favorite >>> 2) & 3;
	}

	public double getLevelreview() {
		return levelreview;
	}

	public void setLevelreview(double levelreview) {
		this.levelreview = levelreview;
		levelreviewText = Double.isFinite(levelreview) && levelreview > 0
				? BigDecimal.valueOf(levelreview).stripTrailingZeros().toPlainString() : "";
	}

	public String getLevelreviewText() {
		return levelreviewText;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}
}

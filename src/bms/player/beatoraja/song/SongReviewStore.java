package bms.player.beatoraja.song;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

import bms.player.beatoraja.ir.IRReviewState;
import bms.player.beatoraja.util.Validatable;

/**
 * 楽曲のタグ、お気に入り、レビュー。songreview.db を使わない設定では、値は song テーブルに残る。
 *
 * Tags, favorites and reviews of songs. Without a songreview.db the values stay in the song table.
 */
final class SongReviewStore {

	/** 保存先。使わないときは null / null when reviews are kept in the song table */
	private final SongReviewAccessor reviewdb;

	private final String reviewpath;

	private Map<String, SongReview> cache = Collections.emptyMap();

	private boolean cacheLoaded;

	SongReviewStore(String reviewpath) throws ClassNotFoundException {
		this.reviewpath = reviewpath;
		reviewdb = reviewpath != null && reviewpath.length() > 0 ? new SongReviewAccessor(reviewpath) : null;
	}

	/** false なら、タグとお気に入りは song テーブルにある。 / When false, tags and favorites are in the song table. */
	boolean isEnabled() {
		return reviewdb != null;
	}

	String path() {
		return reviewpath;
	}

	/** song テーブルにあったタグとお気に入りを、レビュー用のデータベースへ移す。 / Moves tags and favorites from the song table. */
	void migrateFrom(QueryRunner qr, ResultSetHandler<List<SongData>> songhandler) {
		if (reviewdb == null) {
			return;
		}
		try {
			List<SongData> legacyReviews = qr.query(
					"SELECT sha256, tag, favorite FROM song WHERE (tag IS NOT NULL AND tag != '') OR favorite > 0",
					songhandler);
			Map<String, SongReview> existingReviews = reviewdb.getSongReviews();
			List<SongData> migrationTargets = new ArrayList<>();
			for (SongData legacyReview : legacyReviews) {
				SongReview existingReview = existingReviews.get(legacyReview.getSha256());
				SongReview review = existingReview != null ? existingReview : new SongReview();
				review.setSha256(legacyReview.getSha256());
				boolean migrate = false;
				if ((review.getTag() == null || review.getTag().length() == 0)
						&& legacyReview.getTag() != null && legacyReview.getTag().length() > 0) {
					review.setTag(legacyReview.getTag());
					migrate = true;
				}
				if (review.getFavorite() == 0 && legacyReview.getFavorite() > 0) {
					review.setFavorite(legacyReview.getFavorite());
					migrate = true;
				}
				if (migrate) {
					legacyReview.setSongReview(review);
					migrationTargets.add(legacyReview);
				}
			}
			reviewdb.setSongReviews(migrationTargets.toArray(new SongData[0]));
			qr.update("UPDATE song SET favorite = 0 WHERE favorite > 0");
			cacheLoaded = false;
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データ移行中の例外:" + e.getMessage());
		}
	}

	/** 不正な行を除き、レビューを付ける。 / Drops invalid rows and attaches the reviews. */
	SongData[] toSongDatas(List<SongData> songs) {
		List<SongData> validSongs = Validatable.removeInvalidElements(songs);
		apply(validSongs);
		return validSongs.toArray(new SongData[validSongs.size()]);
	}

	private void apply(List<SongData> songs) {
		if (songs == null || songs.size() == 0) {
			return;
		}
		Map<String, SongReview> reviews = reviewdb != null ? getAll() : Collections.emptyMap();
		for (SongData song : songs) {
			SongReview review = reviews.get(song.getSha256());
			if (review == null) {
				review = new SongReview();
				review.setSha256(song.getSha256());
			}
			song.setSongReview(review);
		}
	}

	Map<String, SongReview> getAll() {
		if (reviewdb == null) {
			return Collections.emptyMap();
		}
		if (!cacheLoaded) {
			cache = reviewdb.getSongReviews();
			cacheLoaded = true;
		}
		return cache;
	}

	void set(SongData[] songs) {
		reviewdb.setSongReviews(songs);
		cacheLoaded = false;
	}

	/** レビューを結合した song。reviewdb として接続してあること。 / The song table joined with the attached "reviewdb". */
	String songSource() {
		if (reviewpath == null || reviewpath.length() == 0) {
			return "song";
		}
		return "(SELECT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,"
				+ "COALESCE(review.tag, '') AS tag, path, folder, stagefile, banner, backbmp, preview, parent,"
				+ "level, difficulty, maxbpm, minbpm, length, mode, judge, feature, content, song.date AS date,"
				+ "((COALESCE(review.favorite, 0) & 3) | ((COALESCE(review.hidden, 0) & 3) << 2)) AS favorite, adddate, notes, charthash"
				+ " FROM song LEFT OUTER JOIN reviewdb.review AS review ON song.sha256 = review.sha256)";
	}

	IRReviewState getIRReview(String account, String sha256, int lnmode) {
		return reviewdb != null ? reviewdb.getIRReview(account, sha256, lnmode) : null;
	}

	void setIRReview(String account, IRReviewState state) {
		if (reviewdb != null) reviewdb.setIRReview(account, state);
	}

	SongReview get(String sha256) {
		return reviewdb != null ? reviewdb.getSongReview(sha256) : null;
	}

	boolean setLevel(SongData song, double level) {
		if (reviewdb == null || song == null || !reviewdb.setLevelReview(song.getSha256(), level)) {
			return false;
		}
		SongReview review = song.getSongReview();
		review.setLevelreview(level);
		SongReview cached = cache.get(song.getSha256());
		if (cached == null) {
			cacheLoaded = false;
		} else if (cached != review) {
			cached.setLevelreview(level);
		}
		return true;
	}
}

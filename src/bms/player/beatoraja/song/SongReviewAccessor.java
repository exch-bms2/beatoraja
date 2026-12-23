package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import bms.player.beatoraja.util.PooledSQLiteDataSource;
import org.sqlite.SQLiteConfig.SynchronousMode;

import bms.player.beatoraja.util.SQLiteDatabaseAccessor;

/**
 * ユーザーの楽曲評価データベースへのアクセスクラス
 *
 *
 * @author exch
 */
public class SongReviewAccessor extends SQLiteDatabaseAccessor {

	private final javax.sql.DataSource ds;

	private final ResultSetHandler<List<SongReview>> songhandler = new BeanListHandler<SongReview>(
			SongReview.class);

	private final QueryRunner qr;

	public SongReviewAccessor(String filepath) throws ClassNotFoundException {
		super(new Table("review", 
				new Column("sha256", "TEXT",1,1),
				new Column("tag", "TEXT"),
				new Column("favorite", "INTEGER"),
				new Column("hidden", "INTEGER", 0, 0, "0"),
				new Column("levelreview", "REAL"),
				new Column("comment", "TEXT")
				));
		Class.forName("org.sqlite.JDBC");
		try {
			Path parent = Paths.get(filepath).toAbsolutePath().getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
		} catch (IOException e) {
			Logger.getGlobal().severe("楽曲評価データベースディレクトリ作成中の例外:" + e.getMessage());
		}
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		SQLiteDataSource source = new SQLiteDataSource(conf);
		source.setUrl("jdbc:sqlite:" + filepath);
		ds = new PooledSQLiteDataSource(source);
		qr = new QueryRunner(ds);
		try {
			Path file = Paths.get(filepath);
			Path backup = Paths.get(filepath + ".pre-reactions.bak");
			if (Files.isRegularFile(file) && !Files.exists(backup)) Files.copy(file, backup);
			validate(qr);
			migrateVisibility();
		} catch (SQLException | IOException e) {
			Logger.getGlobal().severe("楽曲データベース初期化中の例外:" + e.getMessage());
		}
	}

	private void migrateVisibility() throws SQLException {
		try (Connection connection = ds.getConnection()) {
			connection.setAutoCommit(false);
			try {
				qr.update(connection, "CREATE TABLE IF NOT EXISTS review_migration (id TEXT PRIMARY KEY)");
				int migrate = qr.update(connection, "INSERT OR IGNORE INTO review_migration (id) VALUES ('separate_visibility_v1')");
				if (migrate == 1) {
					qr.update(connection, "UPDATE review SET hidden = (COALESCE(hidden, 0) | ((COALESCE(favorite, 0) >> 2) & 3)), favorite = COALESCE(favorite, 0) & 3");
				}
				qr.update(connection, """
						CREATE TABLE IF NOT EXISTS ir_review (
							account TEXT NOT NULL, sha256 TEXT NOT NULL, lnmode INTEGER NOT NULL,
							favorite INTEGER NOT NULL, fetched_at INTEGER NOT NULL,
							PRIMARY KEY (account, sha256, lnmode))
						""");
				connection.commit();
			} catch (SQLException error) {
				connection.rollback();
				throw error;
			}
		}
	}

	private void saveReview(Connection connection, SongReview review) throws SQLException {
		String sql = """
				INSERT INTO review (sha256, tag, favorite, hidden, levelreview, comment) VALUES (?, ?, ?, ?, ?, ?)
				ON CONFLICT (sha256) DO UPDATE SET tag=excluded.tag, favorite=excluded.favorite,
					hidden=excluded.hidden, levelreview=excluded.levelreview, comment=excluded.comment
				""";
		Object[] values = {review.getSha256(), review.getTag(), review.getFavorite() & 3,
				review.getHidden(), review.getLevelreview(), review.getComment()};
		if (connection != null) qr.update(connection, sql, values);
		else qr.update(sql, values);
	}

	public bms.player.beatoraja.ir.IRReviewState getIRReview(String account, String sha256, int lnmode) {
		try {
			return qr.query("SELECT favorite FROM ir_review WHERE account=? AND sha256=? AND lnmode=?", result ->
					result.next() ? new bms.player.beatoraja.ir.IRReviewState(sha256, lnmode, result.getInt(1)) : null,
					account, sha256, lnmode);
		} catch (SQLException error) {
			Logger.getGlobal().warning("IR review cache read failed: " + error.getMessage());
			return null;
		}
	}

	public void setIRReview(String account, bms.player.beatoraja.ir.IRReviewState state) {
		try {
			qr.update("""
					INSERT INTO ir_review (account, sha256, lnmode, favorite, fetched_at) VALUES (?, ?, ?, ?, ?)
					ON CONFLICT (account, sha256, lnmode) DO UPDATE SET favorite=excluded.favorite, fetched_at=excluded.fetched_at
					""", account, state.sha256(), state.lnmode(), state.favorite(), System.currentTimeMillis());
		} catch (SQLException error) {
			Logger.getGlobal().warning("IR review cache write failed: " + error.getMessage());
		}
	}

	public Map<String, SongReview> getSongReviews() {
		Map<String, SongReview> reviews = new HashMap<>();
		try {
			for (SongReview review : qr.query("SELECT * FROM review", songhandler)) {
				if (review.getSha256() != null && review.getSha256().length() > 0) {
					reviews.put(review.getSha256(), review);
				}
			}
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データベース取得中の例外:" + e.getMessage());
		}
		return reviews;
	}

	public SongReview getSongReview(String sha256) {
		if (sha256 == null || sha256.length() == 0) {
			return null;
		}
		try {
			List<SongReview> reviews = qr.query("SELECT * FROM review WHERE sha256 = ?", songhandler, sha256);
			return reviews.size() > 0 ? reviews.get(0) : null;
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データベース取得中の例外:" + e.getMessage());
		}
		return null;
	}

	public void setSongReview(SongReview review) {
		if (review == null || review.getSha256() == null || review.getSha256().length() == 0) {
			return;
		}
		try {
			saveReview(null, review);
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データベース更新中の例外:" + e.getMessage());
		}
	}

	boolean setLevelReview(String sha256, double level) {
		if (sha256 == null || sha256.isEmpty() || !Double.isFinite(level) || level < 0) {
			return false;
		}
		try {
			return qr.update("""
					INSERT INTO review (sha256, tag, favorite, levelreview, comment) VALUES (?, '', 0, ?, '')
					ON CONFLICT (sha256) DO UPDATE SET levelreview = excluded.levelreview
					""", sha256, level) == 1;
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データベースのレベル更新中の例外:" + e.getMessage());
			return false;
		}
	}

	public void setSongReviews(SongData[] songs) {
		if (songs == null || songs.length == 0) {
			return;
		}
		Map<String, SongReview> existingReviews = getSongReviews();
		try (Connection conn = qr.getDataSource().getConnection()) {
			conn.setAutoCommit(false);
			for (SongData song : songs) {
				if (song == null || song.getSha256() == null || song.getSha256().length() == 0) {
					continue;
				}
				SongReview review = existingReviews.get(song.getSha256());
				if (review == null) {
					review = new SongReview();
					review.setSha256(song.getSha256());
				}
				SongReview songReview = song.getSongReview();
				review.setTag(songReview.getTag() != null ? songReview.getTag() : "");
				review.setFavorite(songReview.getFavorite());
				review.setHidden(songReview.getHidden());
				saveReview(conn, review);
			}
			conn.commit();
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データベース更新中の例外:" + e.getMessage());
		}
	}

}

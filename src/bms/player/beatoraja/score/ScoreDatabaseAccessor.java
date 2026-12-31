package bms.player.beatoraja.score;

import bms.player.beatoraja.ScoreData;
import java.sql.*;
import java.util.*;
import java.util.logging.Logger;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.ScalarHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.util.PooledSQLiteDataSource;
import bms.player.beatoraja.util.SQLiteDatabaseAccessor;
import bms.player.beatoraja.util.Validatable;

import org.sqlite.SQLiteConfig.SynchronousMode;

/**
 * スコアデータベースアクセサ
 * 
 * @author exch
 */
public class ScoreDatabaseAccessor extends SQLiteDatabaseAccessor {

	private final QueryRunner qr;
	
	private final ResultSetHandler<List<PlayerInformation>> infoHandler = new BeanListHandler<PlayerInformation>(PlayerInformation.class);
	private final ResultSetHandler<List<ScoreData>> scoreHandler = new BeanListHandler<ScoreData>(ScoreData.class);
	private final ResultSetHandler<List<PlayerData>> playerHandler = new BeanListHandler<PlayerData>(PlayerData.class);

	public ScoreDatabaseAccessor(String path) throws ClassNotFoundException {
		super(new Table("info", 
				new Column("id", "TEXT",1,1),
				new Column("name", "TEXT",1,0),
				new Column("rank", "TEXT"),
				new Column("syncRevision", "INTEGER", 0, 0, "-1"),
				new Column("irname", "TEXT", 0, 0, "''")
				),
				new Table("player", 
						new Column("date", "INTEGER",0,1),
						new Column("playcount", "INTEGER"),
						new Column("clear", "INTEGER"),
						new Column("epg", "INTEGER"),
						new Column("lpg", "INTEGER"),
						new Column("egr", "INTEGER"),
						new Column("lgr", "INTEGER"),
						new Column("egd", "INTEGER"),
						new Column("lgd", "INTEGER"),
						new Column("ebd", "INTEGER"),
						new Column("lbd", "INTEGER"),
						new Column("epr", "INTEGER"),
						new Column("lpr", "INTEGER"),
						new Column("ems", "INTEGER"),
						new Column("lms", "INTEGER"),
						new Column("playtime", "INTEGER"),
						new Column("maxcombo", "INTEGER")
						),
				// 日毎・レーン毎の打鍵数。side は 1P/2P 側、skin_offset は KEYON タイマーと同じ番号
				// Presses per day and lane: side is the 1P/2P side, skin_offset numbers lanes as the KEYON timers do
				new Table("keypress",
						new Column("date", "INTEGER", 1, 1),
						new Column("side", "INTEGER", 1, 1),
						new Column("skin_offset", "INTEGER", 1, 1),
						new Column("count", "INTEGER", 1, 0, "0")
						),
				new Table("score",
						new Column("sha256", "TEXT", 1, 1),
						new Column("mode", "INTEGER",0,1),
						new Column("clear", "INTEGER"),
						new Column("epg", "INTEGER"),
						new Column("lpg", "INTEGER"),
						new Column("egr", "INTEGER"),
						new Column("lgr", "INTEGER"),
						new Column("egd", "INTEGER"),
						new Column("lgd", "INTEGER"),
						new Column("ebd", "INTEGER"),
						new Column("lbd", "INTEGER"),
						new Column("epr", "INTEGER"),
						new Column("lpr", "INTEGER"),
						new Column("ems", "INTEGER"),
						new Column("lms", "INTEGER"),
						new Column("notes", "INTEGER"),
						new Column("combo", "INTEGER"),
						new Column("minbp", "INTEGER"),
						new Column("avgjudge", "INTEGER", 1, 0, String.valueOf(Integer.MAX_VALUE)),
						new Column("playcount", "INTEGER"),
						new Column("clearcount", "INTEGER"),
						new Column("trophy", "TEXT"),
						new Column("ghost", "TEXT"),
						new Column("option", "INTEGER"),
						new Column("seed", "INTEGER"),
						new Column("random", "INTEGER"),
						new Column("date", "INTEGER"),
						new Column("state", "INTEGER"),
						new Column("scorehash", "TEXT")
						),
				GaugeProgressStore.TABLE);
		Class.forName("org.sqlite.JDBC");
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		SQLiteDataSource ds = new SQLiteDataSource(conf);
		ds.setUrl("jdbc:sqlite:" + path);
		qr = new QueryRunner(new PooledSQLiteDataSource(ds));
	}

	public void createTable() {
		try {
			validate(qr);
			if(this.getPlayerDatas(1).length == 0) {
				this.insert(qr, "player", new PlayerData());
			}
		} catch (SQLException e) {
			Logger.getGlobal().severe("スコアデータベース初期化中の例外:" + e.getMessage());
		}
	}
	
	public PlayerInformation getInformation() {
		try {
			List<PlayerInformation> info =  qr.query("SELECT * FROM info", infoHandler);
			if (info.size() > 0) {
				return info.get(0);
			}
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア取得時の例外:" + e.getMessage());
		}
		return null;
	}
	
	public void setInformation(PlayerInformation info) {
		try {
			qr.update("DELETE FROM info");
			insert(qr, "info", info);
//			qr.update("insert into info " + "(id, name, rank) " + "values(?,?,?);", info.getId(), info.getName(), info.getRank());
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア取得時の例外:" + e.getMessage());
		}
	}

	public ScoreData getScoreData(String hash, int mode) {
		try {
			return findScoreData(hash, mode);
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア取得時の例外:" + e.getMessage());
		}
		return null;
	}

	/**
	 * スコアを取得する。読めなかったときは「スコアなし」と区別できるよう例外を投げる。
	 * 読んだ値をもとに書き戻す処理は、必ずこちらを使う(getScoreData だとロック中に自己ベストを空で上書きしてしまう)。
	 *
	 * Reads a score, throwing when it cannot be read so that this is not mistaken for "no score". Anything that writes
	 * back what it read must use this: with getScoreData a locked database replaced the best score with an empty one.
	 */
	public ScoreData findScoreData(String hash, int mode) throws SQLException {
		ScoreData result = null;
		for (ScoreData score : Validatable.removeInvalidElements(
				qr.query("SELECT * FROM score WHERE sha256 = ? AND mode = ?", scoreHandler, hash, mode))) {
			if (result == null || score.getClear() > result.getClear()) {
				result = score;
			}
		}
		return result;
	}

	int getLastPlayedLnMode(String sha256, int fallback) {
		try {
			Number mode = qr.query("""
					SELECT mode FROM score
					WHERE sha256 = ? AND mode BETWEEN 0 AND 2 AND playcount > 0 AND date > 0
					ORDER BY date DESC, (mode = ?) DESC, mode LIMIT 1
					""", new ScalarHandler<>(), sha256, fallback);
			return mode != null ? mode.intValue() : fallback;
		} catch (SQLException e) {
			Logger.getGlobal().warning("Failed to read the last played LN mode: " + e.getMessage());
			return fallback;
		}
	}

	/**
	 * プレイヤースコアデータを取得する
	 */
	public void getScoreDatas(ScoreDataCollector collector, SongData[] songs, int mode) {
		getScoreDatas(collector, songs, mode, true, false);
		getScoreDatas(collector, songs, 0, false, false);
	}

	/** {@link #getScoreDatas(ScoreDataCollector, SongData[], int)} に、ゲージの進み具合も付ける。 / Also attaches the gauge progress. */
	void getScoreDatasWithProgress(ScoreDataCollector collector, SongData[] songs, int mode) {
		getScoreDatas(collector, songs, mode, true, true);
		getScoreDatas(collector, songs, 0, false, true);
	}
	
	private void getScoreDatas(ScoreDataCollector collector, SongData[] songs, int mode, boolean hasln, boolean withProgress) {
		try {
			final List<String> hashes = new ArrayList<>(songs.length);
			for (SongData song : songs) {
				if((hasln && song.hasUndefinedLongNote()) || (!hasln && !song.hasUndefinedLongNote())) {
					if (!bms.player.beatoraja.song.SQLiteSongDatabaseAccessor.isHexHash(song.getSha256())) {
						// 16 進以外は一致し得ない。SQL に入れずに「スコアなし」で返す。 / Cannot match; reported below as no score.
						continue;
					}
					hashes.add(song.getSha256());
				}
			}

			List<ScoreData> scores = Validatable.removeInvalidElements(queryByHashes(qr, hashes,
					group -> "SELECT * FROM score WHERE sha256 IN (" + quoteHashes(group) + ") AND mode = " + mode, scoreHandler));
			// 以前は曲ごとにスコア一覧を先頭から探していた(曲数 × スコア数)。最初に見つかったものを使う規則は同じ。
			// Each song used to scan the whole score list (songs x scores); the first match still wins.
			final java.util.Map<String, ScoreData> bySha256 = new java.util.HashMap<>(scores.size() * 2);
			for (ScoreData score : scores) {
				bySha256.putIfAbsent(score.getSha256(), score);
			}
			if (withProgress) attachGaugeProgress(bySha256, mode);
			for(SongData song : songs) {
				if((hasln && song.hasUndefinedLongNote()) || (!hasln && !song.hasUndefinedLongNote())) {
					collector.collect(song, bySha256.get(song.getSha256()));
				}
			}
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア取得時の例外:" + e.getMessage());
		}		
	}

	public List<ScoreData> getScoreDatas(String sql) {
		List<ScoreData> score = null;
		try {
			score = Validatable.removeInvalidElements(qr.query("SELECT * FROM score WHERE " + sql, scoreHandler));
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア取得時の例外:" + e.getMessage());
		}
		return score;

	}

	/** @return 保存できたら true / true if saved */
	public boolean setScoreData(ScoreData score) {
		return setScoreData(new ScoreData[] { score });
	}

	/** @return 保存できたら true / true if saved */
	public boolean setScoreData(ScoreData[] scores) {
		try (Connection con = qr.getDataSource().getConnection()) {
			con.setAutoCommit(false);
			for (ScoreData score : scores) {
				setScoreData(con, score);
			}
			con.commit();
			return true;
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア更新時の例外:" + e.getMessage());
			return false;
		}
	}

	/**
	 * スコアと一緒に、各ゲージの進み具合の自己最高も更新する。
	 * Saves the score and updates the best gauge progress with it.
	 *
	 * @param progress 今回のプレイの進み具合。記録しないなら null / progress of this play, or null to record nothing
	 * @return スコアを保存できたら true / true if the score was saved
	 */
	boolean setScoreData(ScoreData score, GaugeProgress progress) {
		try (Connection con = qr.getDataSource().getConnection()) {
			con.setAutoCommit(false);
			setScoreData(con, score);
			updateGaugeProgress(con, score.getSha256(), score.getMode(), progress, score.getDate());
			con.commit();
			return true;
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア更新時の例外:" + e.getMessage());
			return false;
		}
	}

	/** 書けなくても、スコアの保存は続ける。 / A failure here must not lose the score saved in the same transaction. */
	void updateGaugeProgress(Connection connection, String sha256, int mode, GaugeProgress progress, long date) {
		if (progress == null) return;
		try {
			GaugeProgressStore.save(qr, connection, sha256, mode, progress, date);
		} catch (SQLException e) {
			Logger.getGlobal().warning("ゲージの進み具合を保存できません:" + e.getMessage());
		}
	}

	/** 記録を読めなくても、スコアはそのまま使う。 / The scores remain usable when the records cannot be read. */
	private void attachGaugeProgress(java.util.Map<String, ScoreData> scores, int mode) {
		final java.util.Map<String, GaugeProgress> progress = new java.util.HashMap<>();
		try {
			queryByHashes(qr, new ArrayList<>(scores.keySet()), group -> "SELECT * FROM gauge_progress WHERE sha256 IN ("
					+ quoteHashes(group) + ") AND mode = " + mode, GaugeProgressStore.collectInto(progress));
		} catch (SQLException e) {
			Logger.getGlobal().warning("ゲージの進み具合を読み込めません:" + e.getMessage());
		}
		progress.forEach((sha256, record) -> scores.get(sha256).setGaugeProgress(record));
	}

	/** @return 記録がないか、読めなければ null / null without a record or if unreadable */
	public GaugeProgress getGaugeProgress(String sha256, int mode) {
		try {
			return GaugeProgressStore.read(qr, sha256, mode);
		} catch (SQLException e) {
			Logger.getGlobal().warning("ゲージの進み具合を読み込めません:" + e.getMessage());
			return null;
		}
	}

	void setScoreData(Connection connection, ScoreData score) throws SQLException {
		insert(qr, connection, "score", score);
	}

	ScoreData getScoreData(Connection connection, String hash, int mode) throws SQLException {
		return qr.query(connection, "SELECT * FROM main.score WHERE sha256 = ? AND mode = ?",
				new BeanHandler<>(ScoreData.class), hash, mode);
	}

	public void setScoreData(Map<String, Map<String, Object>> map) {
		try (Connection con = qr.getDataSource().getConnection()) {
			con.setAutoCommit(false);
			for (String hash : map.keySet()) {
				Map<String, Object> values = map.get(hash);
				String vs = "";
				for (String key : values.keySet()) {
					vs += key + " = " + values.get(key) + ",";
				}
				if (vs.length() > 0) {
					vs = vs.substring(0, vs.length() - 1) + " ";
					qr.update(con, "UPDATE score SET " + vs + "WHERE sha256 = '" + hash + "'");
				}
			}
			con.commit();
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア更新時の例外:" + e.getMessage());
		}
	}

	public void deleteScoreData(String sha256, int mode) {
		try {
			qr.update("DELETE FROM score WHERE sha256 = ? and mode = ?", sha256, mode);
			qr.update("DELETE FROM gauge_progress WHERE sha256 = ? and mode = ?", sha256, mode);
		} catch (SQLException e) {
			e.printStackTrace();
		}

	}

	/**
	 * プレイヤーデータを取得する
	 * 
	 * @return プレイヤーデータ
	 */
	public PlayerData getPlayerData() {
		PlayerData[] pd = getPlayerDatas(1);
		if (pd.length > 0) {
			return pd[0];
		}
		return null;
	}

	public PlayerData[] getPlayerDatas(int count) {
		PlayerData[] result = null;
		try {
			List<PlayerData> pd = qr
					.query("SELECT * FROM player ORDER BY date DESC" + (count > 0 ? " limit " + count : ""), playerHandler);
			result = pd.toArray(new PlayerData[0]);
		} catch (Exception e) {
			Logger.getGlobal().severe("プレイヤーデータ取得時の例外:" + e.getMessage());
		}
		return result != null ? result : new PlayerData[0];
	}

	/** 打鍵数の1件。 One key press count: a lane (side, skin offset) and its presses. */
	public record KeyPressCount(int side, int offset, long count) {}

	/**
	 * 今日の日付(ローカル時刻の0時、unix秒)。player テーブルと同じ区切り。
	 * Today's date (local midnight in unix seconds), the same boundary the player table uses.
	 */
	public static long today() {
		Calendar cal = Calendar.getInstance(TimeZone.getDefault());
		cal.set(Calendar.HOUR_OF_DAY, 0);
		cal.set(Calendar.MINUTE, 0);
		cal.set(Calendar.SECOND, 0);
		cal.set(Calendar.MILLISECOND, 0);
		return cal.getTimeInMillis() / 1000L;
	}

	/**
	 * レーン毎の打鍵数を返す。 Returns the presses per lane.
	 *
	 * @param date この日だけを数える日付(unix秒)。負なら全期間 / The only day to count (unix seconds), or negative for all time
	 */
	public List<KeyPressCount> getKeyPressCounts(long date) {
		try {
			final String where = date >= 0 ? " WHERE date = ?" : "";
			final Object[] params = date >= 0 ? new Object[]{date} : new Object[0];
			return qr.query("SELECT side, skin_offset, SUM([count]) FROM keypress" + where + " GROUP BY side, skin_offset",
					rs -> {
						List<KeyPressCount> result = new ArrayList<>();
						while (rs.next()) {
							result.add(new KeyPressCount(rs.getInt(1), rs.getInt(2), rs.getLong(3)));
						}
						return result;
					}, params);
		} catch (Exception e) {
			Logger.getGlobal().severe("打鍵数取得時の例外:" + e.getMessage());
			return List.of();
		}
	}

	/**
	 * 指定日の打鍵数に加算する。 Adds presses to the given day's counts.
	 *
	 * @param date 日付(unix秒) / date (unix seconds)
	 */
	public void addKeyPressCounts(long date, List<KeyPressCount> counts) {
		if (counts.isEmpty()) {
			return;
		}
		try (Connection con = qr.getDataSource().getConnection()) {
			con.setAutoCommit(false);
			final Object[][] params = new Object[counts.size()][];
			for (int i = 0; i < params.length; i++) {
				final KeyPressCount c = counts.get(i);
				params[i] = new Object[]{date, c.side(), c.offset(), c.count()};
			}
			qr.batch(con, "INSERT INTO keypress (date, side, skin_offset, [count]) VALUES (?, ?, ?, ?)"
					+ " ON CONFLICT(date, side, skin_offset) DO UPDATE SET [count] = [count] + excluded.[count]", params);
			con.commit();
		} catch (Exception e) {
			Logger.getGlobal().severe("打鍵数更新時の例外:" + e.getMessage());
		}
	}

	/**
	 * プレイヤーデータを設定する
	 * 
	 * @param pd プレイヤーデータ
	 */
	public void setPlayerData(PlayerData pd) {
		try (Connection con = qr.getDataSource().getConnection()) {
			con.setAutoCommit(false);
			Calendar cal = Calendar.getInstance(TimeZone.getDefault());
			cal.set(Calendar.HOUR_OF_DAY, 0);
			cal.set(Calendar.MINUTE, 0);
			cal.set(Calendar.SECOND, 0);
			cal.set(Calendar.MILLISECOND, 0);
			long unixtime = cal.getTimeInMillis() / 1000L;
			pd.setDate(unixtime);
			this.insert(qr, con, "player", pd);
			con.commit();
		} catch (Exception e) {
			Logger.getGlobal().severe("スコア更新時の例外:" + e.getMessage());
		}
	}
	
	public interface ScoreDataCollector {
		
		public void collect(SongData hash, ScoreData score);
	}
}

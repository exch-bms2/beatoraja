package bms.player.beatoraja.score;

import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.util.PooledSQLiteDataSource;
import bms.player.beatoraja.util.SQLiteDatabaseAccessor;
import bms.player.beatoraja.util.Validatable;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.StringJoiner;
import java.util.logging.Logger;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.MapListHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import org.sqlite.SQLiteConfig.SynchronousMode;

/**
 * スコアログデータベースアクセサ
 * 
 * @author exch
 */
public final class ScoreLogDatabaseAccessor extends SQLiteDatabaseAccessor {

	private static final String TABLE_NAME = "scorelog";
	private static final Column[] SCORE_LOG_COLUMNS = {
			new Column("sha256", "TEXT", 1, 0),
			new Column("mode", "INTEGER"),
			new Column("clear", "INTEGER"),
			new Column("oldclear", "INTEGER"),
			new Column("score", "INTEGER"),
			new Column("oldscore", "INTEGER"),
			new Column("combo", "INTEGER"),
			new Column("oldcombo", "INTEGER"),
			new Column("minbp", "INTEGER"),
			new Column("oldminbp", "INTEGER"),
			new Column("avgjudge", "INTEGER", 1, 0, String.valueOf(Long.MAX_VALUE)),
			new Column("oldavgjudge", "INTEGER", 1, 0, String.valueOf(Long.MAX_VALUE)),
			new Column("date", "INTEGER")
	};

	private final ResultSetHandler<List<Column>> columnHandler = new BeanListHandler<>(Column.class);

	private final QueryRunner qr;

	public ScoreLogDatabaseAccessor(String path) throws ClassNotFoundException {
		super(new Table(TABLE_NAME, SCORE_LOG_COLUMNS));

		Class.forName("org.sqlite.JDBC");
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		var ds = new SQLiteDataSource(conf);
		ds.setUrl("jdbc:sqlite:" + path);
		qr = new QueryRunner(new PooledSQLiteDataSource(ds));
		
		try {
			migrateLegacyPrimaryKey();
			this.validate(qr);
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	public void setScoreLog(ScoreLog log) {
		try {
			this.insert(qr, TABLE_NAME, log);
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	void setScoreLog(Connection connection, ScoreLog log) throws SQLException {
		insert(qr, connection, "bestlog", TABLE_NAME, log);
	}

	private void migrateLegacyPrimaryKey() throws SQLException {
		if (!existsTable(TABLE_NAME)) {
			return;
		}

		var columns = qr.query("PRAGMA table_info('" + TABLE_NAME + "');", columnHandler);
		if (columns.stream().noneMatch(column -> column.getPk() == 1)) {
			return;
		}

		var legacyTableName = TABLE_NAME + "_legacy_pk_" + System.currentTimeMillis();
		Logger.getGlobal().info("scorelog.dbの旧PRIMARY KEYを解除します : " + legacyTableName);

		qr.update("ALTER TABLE " + TABLE_NAME + " RENAME TO " + legacyTableName);
		this.validate(qr);

		var legacyColumnNames = new HashSet<String>();
		for (var column : qr.query("PRAGMA table_info('" + legacyTableName + "');", columnHandler)) {
			legacyColumnNames.add(column.getName());
		}

		var columnNames = new StringJoiner(",");
		for (var column : SCORE_LOG_COLUMNS) {
			if (legacyColumnNames.contains(column.getName())) {
				columnNames.add(column.getName());
			}
		}

		if (columnNames.length() > 0) {
			var columnsSql = columnNames.toString();
			qr.update("INSERT INTO " + TABLE_NAME + " (" + columnsSql + ") SELECT " + columnsSql + " FROM " + legacyTableName);
		}
		qr.update("DROP TABLE " + legacyTableName);
	}

	private boolean existsTable(String tableName) throws SQLException {
		return qr.query("SELECT * FROM sqlite_master WHERE name = ? and type='table';",
				new MapListHandler(), tableName).size() > 0;
	}
	
	/**
	 * スコアログ
	 * 
	 * @author exch
	 */
	public static final class ScoreLog implements Validatable {

		/**
		 * 譜面ハッシュ(SHA256)
		 */
		private String sha256;
		/**
		 * LNモード
		 */
		private int mode;
		/**
		 * 新クリアランプ
		 */
		private int clear;
		/**
		 * 旧クリアランプ
		 */
		private int oldclear;
		/**
		 * 新スコア
		 */
		private int score;		
		/**
		 * 旧スコア
		 */
		private int oldscore;		
		/**
		 * 新コンボ
		 */
		private int combo;		
		/**
		 * 旧コンボ
		 */
		private int oldcombo;		
		/**
		 * 新ミスカウント
		 */
		private int minbp;		
		/**
		 * 旧ミスカウント
		 */
		private int oldminbp;
		/**
		 * 平均判定時間
		 */
		private long avgjudge = Long.MAX_VALUE;
		/**
		 * 旧平均判定時間
		 */
		private long oldavgjudge = Long.MAX_VALUE;
		/**
		 * スコア最終更新日時(unixtime, 秒単位)
		 */
		private long date;
		
		public String getSha256() {
			return sha256;
		}
		
		public void setSha256(String sha256) {
			this.sha256 = sha256;
		}
		
		public int getMode() {
			return mode;
		}
		
		public void setMode(int mode) {
			this.mode = mode;
		}
		
		public int getClear() {
			return clear;
		}
		
		public void setClear(int clear) {
			this.clear = clear;
		}
		
		public int getOldclear() {
			return oldclear;
		}
		
		public void setOldclear(int oldclear) {
			this.oldclear = oldclear;
		}
		
		public int getScore() {
			return score;
		}
		
		public void setScore(int score) {
			this.score = score;
		}
		
		public int getOldscore() {
			return oldscore;
		}
		
		public void setOldscore(int oldscore) {
			this.oldscore = oldscore;
		}
		
		public int getCombo() {
			return combo;
		}
		
		public void setCombo(int combo) {
			this.combo = combo;
		}
		
		public int getOldcombo() {
			return oldcombo;
		}
		
		public void setOldcombo(int oldcombo) {
			this.oldcombo = oldcombo;
		}
		
		public int getMinbp() {
			return minbp;
		}
		
		public void setMinbp(int minbp) {
			this.minbp = minbp;
		}
		
		public int getOldminbp() {
			return oldminbp;
		}
		
		public void setOldminbp(int oldminbp) {
			this.oldminbp = oldminbp;
		}

		public long getAvgjudge() {
			return avgjudge;
		}

		public void setAvgjudge(long avgjudge) {
			this.avgjudge = avgjudge;
		}

		public long getOldavgjudge() {
			return oldavgjudge;
		}

		public void setOldavgjudge(long oldavgjudge) {
			this.oldavgjudge = oldavgjudge;
		}
		
		public long getDate() {
			return date;
		}
		
		public void setDate(long date) {
			this.date = date;
		}

		@Override
		public boolean validate() {
			return mode >= 0 && clear >= 0 && clear <= ClearType.Max.id && oldclear >= 0 && oldclear<= clear &&
					score >= 0 && oldscore <= score && combo >= 0 && oldcombo <= combo && minbp >= 0 && oldminbp >= minbp &&
					avgjudge >= 0 && oldavgjudge >= avgjudge && date >= 0;
		}
	}
}

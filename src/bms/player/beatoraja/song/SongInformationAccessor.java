package bms.player.beatoraja.song;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

import bms.player.beatoraja.util.Validatable;
import bms.player.beatoraja.util.SQLiteDatabaseAccessor;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import bms.player.beatoraja.util.PooledSQLiteDataSource;

import bms.model.BMSModel;

import org.sqlite.SQLiteConfig.SynchronousMode;

/**
 * 楽曲情報データベースへのアクセスクラス
 * 
 * @author exch
 */
public class SongInformationAccessor extends SQLiteDatabaseAccessor {

	private final javax.sql.DataSource ds;

	private final ResultSetHandler<List<SongInformation>> songhandler = new BeanListHandler<SongInformation>(
			SongInformation.class);

	private final QueryRunner qr;

	private Connection conn;
	/** 1回の更新の間使い回す。1行ごとに作り直すと、書き込みの時間の半分以上がそれに使われる。 / Reused within one update; preparing it per row took most of the time. */
	private PreparedStatement insert;

	public SongInformationAccessor(String filepath) throws ClassNotFoundException {
		super(new Table("information", 
				new Column("sha256", "TEXT",1,1),
				new Column("n", "INTEGER"),
				new Column("ln", "INTEGER"),
				new Column("s", "INTEGER"),
				new Column("ls", "INTEGER"),
				new Column("total", "REAL"),
				new Column("density", "REAL"),
				new Column("peakdensity", "REAL"),
				new Column("enddensity", "REAL"),
				new Column("mainbpm", "REAL"),
				new Column("distribution", "TEXT"),
				new Column("speedchange", "TEXT"),
				new Column("lanenotes", "TEXT")
				));
		Class.forName("org.sqlite.JDBC");
		SQLiteConfig conf = new SQLiteConfig();
		conf.setSharedCache(true);
		conf.setSynchronous(SynchronousMode.OFF);
		// conf.setJournalMode(JournalMode.MEMORY);
		SQLiteDataSource source = new SQLiteDataSource(conf);
		source.setUrl("jdbc:sqlite:" + filepath);
		ds = new PooledSQLiteDataSource(source);
		qr = new QueryRunner(ds);
		try {
			validate(qr);
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲データベース初期化中の例外:" + e.getMessage());
		}
	}

	public SongInformation[] getInformations(String sql) {
		try {
			List<SongInformation> m = Validatable.removeInvalidElements(qr.query("SELECT * FROM information WHERE " + sql, songhandler));
			return m.toArray(new SongInformation[m.size()]);
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報データベース読み込み失敗 : " + e.getMessage());
		}
		return new SongInformation[0];		
	}

	public SongInformation getInformation(String sha256) {
		try {
			List<SongInformation> m = Validatable.removeInvalidElements(qr.query("SELECT * FROM information WHERE sha256 = ?", songhandler, sha256));
			if(m.size() > 0) {
				return m.get(0);
			}
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報データベース読み込み失敗 : " + e.getMessage());
		}
		return null;
	}

	public void getInformation(SongData[] songs) {
		try {
			final List<String> hashes = new ArrayList<>(songs.length);
			for (SongData song : songs) {
				if(song.getSha256() != null) {
					hashes.add(song.getSha256());
				}
			}

			List<SongInformation> infos = Validatable.removeInvalidElements(queryByHashes(qr, hashes,
					group -> "SELECT * FROM information WHERE sha256 IN (" + quoteHashes(group) + ")", songhandler));
			// 曲ごとに一覧を先頭から探すと、数万曲では曲数の二乗の比較になる。
			// Scanning the list for every song would take songs x songs comparisons for large lists.
			final Map<String, SongInformation> bySha256 = new HashMap<>(infos.size() * 2);
			for(SongInformation info : infos) {
				bySha256.putIfAbsent(info.getSha256(), info);
			}
			for(SongData song : songs) {
				final SongInformation info = bySha256.get(song.getSha256());
				if(info != null) {
					song.setInformation(info);
				}
			}
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報データベース読み込み失敗 : " + e.getMessage());
		}
	}

	public boolean startUpdate() {
		try {
			conn = ds.getConnection();
			conn.setAutoCommit(false);
			return true;
		} catch (SQLException e) {
			if (conn != null) {
				try {
					conn.close();
				} catch (SQLException e1) {
					e1.printStackTrace();
				}
			}
			conn = null;
			Logger.getGlobal().warning("楽曲情報データベース更新を開始できません : " + e.getMessage());
			return false;
		}
	}

	public void update(SongInformation info) {
		if (conn == null) {
			return;
		}
		try {
			write(info);
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報の更新をスキップしました : " + info.getSha256() + " : " + e.getMessage());
		}
	}

	public void update(BMSModel model) {
		if (conn == null) {
			return;
		}
		try {
			write(new SongInformation(model));
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報の更新をスキップしました : " + model.getPath() + " : " + e.getMessage());
		}
	}

	private void write(SongInformation info) throws SQLException {
		if (insert == null) {
			insert = conn.prepareStatement("INSERT OR REPLACE INTO information "
					+ "(sha256,n,ln,s,ls,total,density,peakdensity,enddensity,mainbpm,distribution,speedchange,lanenotes) "
					+ "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)");
		}
		final Object[] row = { info.getSha256(), info.getN(), info.getLn(), info.getS(), info.getLs(), info.getTotal(),
				info.getDensity(), info.getPeakdensity(), info.getEnddensity(), info.getMainbpm(), info.getDistribution(),
				info.getSpeedchange(), info.getLanenotes() };
		for (int i = 0; i < row.length; i++) {
			insert.setObject(i + 1, row[i]);
		}
		insert.executeUpdate();
	}

	public void endUpdate() {
		Connection current = conn;
		conn = null;
		// 接続を返す時に閉じられる。 / Closed when the connection is returned.
		insert = null;
		if (current != null) {
			try {
				current.commit();
			} catch (SQLException e) {
				Logger.getGlobal().warning("楽曲情報データベース更新の確定に失敗しました : " + e.getMessage());
			} finally {
				try {
					current.close();
				} catch (SQLException e) {
					Logger.getGlobal().warning("楽曲情報データベースを閉じられません : " + e.getMessage());
				}
			}
		}
	}

}

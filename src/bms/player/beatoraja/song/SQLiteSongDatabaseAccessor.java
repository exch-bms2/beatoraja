package bms.player.beatoraja.song;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.MapListHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteConfig.SynchronousMode;
import org.sqlite.SQLiteDataSource;

import bms.model.BMSModel;
import bms.player.beatoraja.Config.SongArchiveExtractMode;
import bms.player.beatoraja.ir.IRReviewState;
import bms.player.beatoraja.util.PooledSQLiteDataSource;
import bms.player.beatoraja.util.SQLiteDatabaseAccessor;

/**
 * 楽曲データベースへのアクセスクラス
 * 
 * @author exch
 */
public class SQLiteSongDatabaseAccessor extends SQLiteDatabaseAccessor implements SongDatabaseAccessor {

	private javax.sql.DataSource ds;

	private final ResultSetHandler<List<SongData>> songhandler = new BeanListHandler<SongData>(SongData.class);
	private final ResultSetHandler<List<FolderData>> folderhandler = new BeanListHandler<FolderData>(FolderData.class);

	private final QueryRunner qr;

	private final SongReviewStore reviews;

	private final ResourceCheckStore resources;

	private final SongScoreQuery scoreQuery;

	private final boolean scanSongArchives;

	private final SongArchiveExtractMode songArchiveExtractMode;

	private List<SongDatabaseAccessorPlugin> plugins = new ArrayList();
	
	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot) throws ClassNotFoundException {
		this(filepath, bmsroot, null, false);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath) throws ClassNotFoundException {
		this(filepath, bmsroot, reviewpath, false);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath,
			boolean scanSongArchives) throws ClassNotFoundException {
		this(filepath, bmsroot, reviewpath, scanSongArchives,
				SongArchiveExtractMode.NO_TEMPORARY_FILES);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath,
			boolean scanSongArchives, SongArchiveExtractMode songArchiveExtractMode)
			throws ClassNotFoundException {
		super(new Table("folder", 
				new Column("title", "TEXT"),
				new Column("subtitle", "TEXT"),
				new Column("command", "TEXT"),
				new Column("path", "TEXT", 0, 1),
				new Column("banner", "TEXT"),
				new Column("parent", "TEXT"),
				new Column("type", "INTEGER"),
				new Column("date", "INTEGER"),
				new Column("adddate", "INTEGER"),
				new Column("max", "INTEGER"),
				// SongScanner が中を調べ終えた時の印。古い版が行を書き直すと NULL に戻る。
				// Set by SongScanner after a complete listing; older versions reset it to NULL when they rewrite the row.
				new Column("listed", "INTEGER")
				),
				new Table("song",
						new Column("md5", "TEXT", 1, 0),
						new Column("sha256", "TEXT", 1, 0),
						new Column("title", "TEXT"),
						new Column("subtitle", "TEXT"),
						new Column("genre", "TEXT"),
						new Column("artist", "TEXT"),
						new Column("subartist", "TEXT"),
						new Column("tag", "TEXT"),
						new Column("path", "TEXT", 0, 1),
						new Column("folder", "TEXT"),
						new Column("stagefile", "TEXT"),
						new Column("banner", "TEXT"),
						new Column("backbmp", "TEXT"),
						new Column("preview", "TEXT"),
						new Column("parent", "TEXT"),
						new Column("level", "INTEGER"),
						new Column("difficulty", "INTEGER"),
						new Column("maxbpm", "INTEGER"),
						new Column("minbpm", "INTEGER"),
						new Column("length", "INTEGER"),
						new Column("mode", "INTEGER"),
						new Column("judge", "INTEGER"),
						new Column("feature", "INTEGER"),
						new Column("content", "INTEGER"),
						new Column("date", "INTEGER"),
						new Column("favorite", "INTEGER"),
						new Column("adddate", "INTEGER"),
						new Column("notes", "INTEGER"),
						new Column("charthash", "TEXT")
						),
				new Table("song_resource",
						new Column("path", "TEXT", 1, 1),
						new Column("version", "INTEGER"),
						new Column("checkdate", "INTEGER"),
						new Column("sound_events", "INTEGER"),
						new Column("sound_missing_events", "INTEGER"),
						new Column("bga_refs", "INTEGER"),
						new Column("bga_missing", "INTEGER"),
						new Column("files", "TEXT")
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
		this.scanSongArchives = scanSongArchives;
		this.songArchiveExtractMode = Objects.requireNonNullElse(songArchiveExtractMode,
				SongArchiveExtractMode.NO_TEMPORARY_FILES);
		reviews = new SongReviewStore(reviewpath);
		resources = new ResourceCheckStore(ds, qr);
		scoreQuery = new SongScoreQuery(qr, songhandler, reviews);
		createTable();
		reviews.migrateFrom(qr, songhandler);
	}

	@Override
	public ResourceCheck getResourceCheck(String path) {
		return resources.get(path);
	}

	@Override
	public void setResourceCheck(String path, ResourceCheck check) {
		resources.set(path, check);
	}

	@Override
	public List<String> getResourceUncheckedPaths(int limit) {
		return resources.getUncheckedPaths(limit);
	}

	@Override
	public int checkUncheckedResources(int limit) {
		return checkUncheckedResources(limit, () -> false);
	}

	@Override
	public int checkUncheckedResources(int limit, BooleanSupplier held) {
		return resources.checkUnchecked(limit, held);
	}

	@Override
	public int countUncheckedResourceSongs() {
		return resources.countUnchecked();
	}

	@Override
	public int countMissingResourceSongs() {
		return resources.countMissing();
	}

	public void addPlugin(SongDatabaseAccessorPlugin plugin) {
		plugins.add(plugin);
	}
	
	/**
	 * 楽曲データベースを初期テーブルを作成する。 すでに初期テーブルを作成している場合は何もしない。
	 */
	private void createTable() {
		try {
			// songテーブル作成(存在しない場合)
			validate(qr);
			
			if(qr.query("PRAGMA TABLE_INFO(song)", new MapListHandler()).stream().anyMatch(m -> m.get("name").equals("sha256") && (int)(m.get("pk")) == 1)) {
				qr.update("ALTER TABLE [song] RENAME TO [old_song]");
				validate(qr);
				qr.update("INSERT INTO song SELECT "
						+ "md5, sha256, title, subtitle, genre, artist, subartist, tag, path,"
						+ "folder, stagefile, banner, backbmp, preview, parent, level, difficulty,"
						+ "maxbpm, minbpm, length, mode, judge, feature, content,"
						+ "date, favorite, notes, adddate, charthash "
						+ "FROM old_song GROUP BY path HAVING MAX(adddate)");
				qr.update("DROP TABLE old_song");
			}
			createIndexes();
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲データベース初期化中の例外:" + e.getMessage());
		}
	}

	private void createIndexes() throws SQLException {
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_folder ON song(folder)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_song_sha256 ON song(sha256)");
		qr.update("CREATE INDEX IF NOT EXISTS idx_folder_parent ON folder(parent)");
	}

	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public SongData[] getSongDatas(String key, String value) {
		try {
			final List<SongData> m = qr.query("SELECT * FROM song WHERE " + key + " = ?", songhandler, value);
			return reviews.toSongDatas(m);
		} catch (Exception e) {
			e.printStackTrace();
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}
		return SongData.EMPTY;
	}

	/**
	 * MD5/SHA256で指定した楽曲をまとめて取得する
	 * 
	 * @param hashes
	 *            楽曲のMD5/SHA256
	 * @return 取得した楽曲
	 */
	public SongData[] getSongDatas(String[] hashes) {
		try {
			// 16 進以外は保存済みのハッシュと一致し得ないので、SQL に入れない(難易度表など外部の値をそのまま埋め込まない)。
			// Non-hex strings can never match a stored hash; keep them (e.g. from external tables) out of the SQL.
			final List<String> valid = Stream.of(hashes).filter(SQLiteSongDatabaseAccessor::isHexHash).toList();
			List<SongData> m = queryByHashes(qr, valid, group -> {
				var bySha256 = group.stream().collect(Collectors.partitioningBy(hash -> hash.length() > 32));
				return "SELECT * FROM song WHERE md5 IN (" + quoteHashes(bySha256.get(false)) + ") OR sha256 IN ("
						+ quoteHashes(bySha256.get(true)) + ")";
			}, songhandler);
			// MD5 と SHA-256 の両方で指定された曲は、分けた検索の両方から返り得る。
			// A song asked for by both its MD5 and its SHA-256 can come from two groups.
			final Set<String> paths = new HashSet<>();
			m.removeIf(song -> song.getPath() != null && !paths.add(song.getPath()));

			// 検索並び順保持。以前は比較のたびに hashes 全体を走査していた(曲数の二乗 × log)。位置の表を一度だけ作る。
			// 規則は従来どおり: 重複したハッシュは最後の位置、SHA-256 と MD5 の位置の小さい方、安定な降順。
			// Keep the search order. Comparisons used to scan all hashes (n^2 log n); build the position table once.
			// Same rules as before: a repeated hash counts at its last position, the smaller of the SHA-256 and MD5
			// positions is used, and the sort is stable and descending.
			List<SongData> sorted = sortByHashPosition(m, hashes);

			return reviews.toSongDatas(sorted);
		} catch (Exception e) {
			e.printStackTrace();
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}

		return SongData.EMPTY;
	}

	public static boolean isHexHash(String hash) {
		if (hash == null || hash.isEmpty() || hash.length() > 64) {
			return false;
		}
		for (int i = 0; i < hash.length(); i++) {
			char c = hash.charAt(i);
			if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) {
				return false;
			}
		}
		return true;
	}

	static List<SongData> sortByHashPosition(List<SongData> songs, String[] hashes) {
		final Map<String, Integer> lastPosition = new HashMap<>(hashes.length * 2);
		for (int i = 0; i < hashes.length; i++) {
			lastPosition.put(hashes[i], i);
		}
		final Map<SongData, Integer> rank = new IdentityHashMap<>(songs.size() * 2);
		for (SongData song : songs) {
			Integer sha256 = lastPosition.get(song.getSha256());
			Integer md5 = lastPosition.get(song.getMd5());
			rank.put(song, Math.min(sha256 != null ? sha256 : Integer.MAX_VALUE, md5 != null ? md5 : Integer.MAX_VALUE));
		}
		final List<SongData> sorted = new ArrayList<>(songs);
		sorted.sort((a, b) -> Integer.compare(rank.get(b), rank.get(a)));
		return sorted;
	}

	public SongData[] getSongDatas(String sql, String score, String scorelog, String info) {
		return scoreQuery.query(sql, score, scorelog, info, null, null, null, null, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, String score, String scorelog, String info, int lnmode) {
		return scoreQuery.query(sql, score, scorelog, info, Math.max(0, Math.min(2, lnmode)), null, null, null, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, List<ScoringSource> sources, Map<String, String> rules, String info, int lnmode) {
		if (sources.isEmpty()) return SongData.EMPTY;
		return scoreQuery.query(sql, sources.get(0).score(), sources.get(0).scorelog(), info,
				Math.max(0, Math.min(2, lnmode)), sources, rules, null, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, List<ScoringSource> sources,
			ScoringTargetResolver resolver, String info, int lnmode) {
		if (sources.isEmpty()) return SongData.EMPTY;
		return scoreQuery.query(sql, sources.get(0).score(), sources.get(0).scorelog(), info,
				Math.max(0, Math.min(2, lnmode)), sources, null, null, resolver);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, List<ScoringSource> sources, Map<String, String> rules,
			Map<String, Integer> modes, String info, int lnmode) {
		if (sources.isEmpty()) return SongData.EMPTY;
		return scoreQuery.query(sql, sources.get(0).score(), sources.get(0).scorelog(), info,
				Math.max(0, Math.min(2, lnmode)), sources, rules, modes, null);
	}

	public SongData[] getSongDatasByText(String text) {
		try {
			List<SongData> m = qr.query(
					"SELECT * FROM song WHERE rtrim(title||' '||subtitle||' '||artist||' '||subartist||' '||genre) LIKE ?"
							+ " GROUP BY sha256",songhandler, "%" + text + "%");
			return reviews.toSongDatas(m);
		} catch (Exception e) {
			bms.player.beatoraja.input.text.TextInputDiagnostics.failure("search-db-failure", 0, e);
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}

		return SongData.EMPTY;
	}

	@Override public SongData[] getAllSongDatas() {
		try { return reviews.toSongDatas(qr.query("SELECT * FROM song GROUP BY sha256", songhandler)); }
		catch (SQLException e) { throw new IllegalStateException("Could not read scoring query chart metadata", e); }
	}
	
	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public FolderData[] getFolderDatas(String key, String value) {
		try {
			final List<FolderData> m = qr.query("SELECT * FROM folder WHERE " + key + " = ?", folderhandler, value);
			return m.toArray(new FolderData[m.size()]);
		} catch (Exception e) {
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}

		return FolderData.EMPTY;
	}

	/**
	 * 楽曲を更新する
	 * 
	 * @param songs 更新する楽曲
	 */
	public void setSongDatas(SongData[] songs) {
		if (reviews.isEnabled()) {
			reviews.set(songs);
		}
		try (Connection conn = qr.getDataSource().getConnection()){
			conn.setAutoCommit(false);

			for (SongData sd : songs) {
				this.insert(qr, conn, "song", sd);
			}
			conn.commit();
			conn.close();
		} catch (Exception e) {
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}
	}

	public void setSongReviews(SongData[] songs) {
		if (reviews.isEnabled()) {
			reviews.set(songs);
		} else {
			for (SongData song : songs) {
				if (song != null) {
					song.setFavorite(song.getSongReview().getFavorite());
				}
			}
			setSongDatas(songs);
		}
	}

	@Override
	public IRReviewState getIRReview(String account, String sha256, int lnmode) {
		return reviews.getIRReview(account, sha256, lnmode);
	}

	@Override
	public void setIRReview(String account, IRReviewState state) {
		reviews.setIRReview(account, state);
	}

	@Override
	public SongReview getSongReview(String sha256) {
		return reviews.get(sha256);
	}

	@Override
	public boolean setSongReviewLevel(SongData song, double level) {
		return reviews.setLevel(song, level);
	}

	/**
	 * データベースを更新する
	 * 
	 * @param path
	 *            LR2のルートパス
	 */
	public void updateSongDatas(String path, String[] bmsroot, boolean updateAll, SongInformationAccessor info) {
		updateSongDatas(new SongUpdateTask(path, bmsroot,
				updateAll ? SongUpdateTask.newRebuildTime() : SongUpdateTask.DIFFERENTIAL, () -> false), info);
	}

	@Override
	public boolean updateSongDatas(SongUpdateTask task, SongInformationAccessor info) {
		try {
			if (task.bmsroot().length == 0) {
				Logger.getGlobal().warning("楽曲ルートフォルダが登録されていません");
				return false;
			}
			return new SongDatabaseUpdater(ds, reviews, plugins, scanSongArchives, songArchiveExtractMode,
					task, info).update();
		} finally {
			task.phase(SongUpdateTask.Phase.ENDED);
		}
	}

	public static interface SongDatabaseAccessorPlugin {
		
		public void update(BMSModel model, SongData song);
	}
}

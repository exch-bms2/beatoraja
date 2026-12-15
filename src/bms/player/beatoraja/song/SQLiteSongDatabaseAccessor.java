package bms.player.beatoraja.song;

import java.beans.IntrospectionException;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.FileVisitResult;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import bms.player.beatoraja.SQLiteDatabaseAccessor;
import bms.player.beatoraja.Validatable;
import bms.player.beatoraja.Config.SongArchiveExtractMode;
import bms.player.beatoraja.song.archive.SongArchives;
import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.ColumnListHandler;
import org.apache.commons.dbutils.handlers.MapListHandler;
import org.apache.commons.dbutils.handlers.ScalarHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteConfig.SynchronousMode;
import org.sqlite.SQLiteDataSource;
import bms.player.beatoraja.PooledSQLiteDataSource;

import bms.model.*;

/**
 * 楽曲データベースへのアクセスクラス
 * 
 * @author exch
 */
public class SQLiteSongDatabaseAccessor extends SQLiteDatabaseAccessor implements SongDatabaseAccessor {

	public enum SongUpdaterType {
		BATCHED,
		LEGACY
	}

	private javax.sql.DataSource ds;

	private final Path root;

	private final ResultSetHandler<List<SongData>> songhandler = new BeanListHandler<SongData>(SongData.class);
	private final ResultSetHandler<List<FolderData>> folderhandler = new BeanListHandler<FolderData>(FolderData.class);

	private final QueryRunner qr;

	private final SongReviewAccessor reviewdb;

	private final String reviewpath;

	private final SongUpdaterType songUpdaterType;

	private final boolean scanSongArchives;

	private final SongArchiveExtractMode songArchiveExtractMode;

	private Map<String, SongReview> songReviewCache = Collections.emptyMap();

	private boolean songReviewCacheLoaded;
	
	private List<SongDatabaseAccessorPlugin> plugins = new ArrayList();
	
	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot) throws ClassNotFoundException {
		this(filepath, bmsroot, null, SongUpdaterType.BATCHED, false);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath) throws ClassNotFoundException {
		this(filepath, bmsroot, reviewpath, SongUpdaterType.BATCHED, false);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath,
			SongUpdaterType songUpdaterType) throws ClassNotFoundException {
		this(filepath, bmsroot, reviewpath, songUpdaterType, false);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath,
			SongUpdaterType songUpdaterType, boolean scanSongArchives) throws ClassNotFoundException {
		this(filepath, bmsroot, reviewpath, songUpdaterType, scanSongArchives,
				SongArchiveExtractMode.NO_TEMPORARY_FILES);
	}

	public SQLiteSongDatabaseAccessor(String filepath, String[] bmsroot, String reviewpath,
			SongUpdaterType songUpdaterType, boolean scanSongArchives, SongArchiveExtractMode songArchiveExtractMode)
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
				new Column("max", "INTEGER")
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
		this.reviewpath = reviewpath;
		this.songUpdaterType = Objects.requireNonNullElse(songUpdaterType, SongUpdaterType.BATCHED);
		this.scanSongArchives = scanSongArchives;
		this.songArchiveExtractMode = Objects.requireNonNullElse(songArchiveExtractMode,
				SongArchiveExtractMode.NO_TEMPORARY_FILES);
		reviewdb = reviewpath != null && reviewpath.length() > 0 ? new SongReviewAccessor(reviewpath) : null;
		root = Paths.get(".");
		createTable();
		migrateLegacySongReviews();
	}
		
	/** A chart to (re)process; previousContent is -1 for a chart new to the database. */
	private record UpdateTarget(Path path, String pathname, long lastModifiedTime, int previousContent) {
	}

	/** song.content bits owned by the resource check. */
	static final int RESOURCE_CONTENT_MASK = SongData.CONTENT_MISSING_SOUND | SongData.CONTENT_MISSING_BGA
			| SongData.CONTENT_MISSING_IMAGE | SongData.CONTENT_RESOURCE_CHECKED;

	private static final String RESOURCE_COLUMNS = "sound_events, sound_missing_events, bga_refs, bga_missing, files";

	private static final ResultSetHandler<ResourceCheck> resourcehandler = rs -> {
		if (!rs.next()) {
			return null;
		}
		return new ResourceCheck(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4),
				ResourceCheck.parseMissing(rs.getString(5)));
	};

	@Override
	public ResourceCheck getResourceCheck(String path) {
		try {
			return qr.query("SELECT " + RESOURCE_COLUMNS + " FROM song_resource WHERE path = ?", resourcehandler, path);
		} catch (SQLException e) {
			Logger.getGlobal().warning("リソースチェック結果の読み込み失敗 : " + e.getMessage());
			return null;
		}
	}

	private static ResourceCheck getResourceCheck(QueryRunner qr, Connection conn, String path) throws SQLException {
		return qr.query(conn, "SELECT " + RESOURCE_COLUMNS + " FROM song_resource WHERE path = ?", resourcehandler, path);
	}

	@Override
	public void setResourceCheck(String path, ResourceCheck check) {
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			writeResourceCheck(qr, conn, path, check, Calendar.getInstance().getTimeInMillis() / 1000);
			qr.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?", ~RESOURCE_CONTENT_MASK,
					check.applyContent(0), path);
			conn.commit();
		} catch (SQLException e) {
			Logger.getGlobal().warning("リソースチェック結果の書き込み失敗 : " + e.getMessage());
		}
	}

	private static void writeResourceCheck(QueryRunner qr, Connection conn, String path, ResourceCheck check, long time)
			throws SQLException {
		if (check.isComplete()) {
			qr.update(conn, "DELETE FROM song_resource WHERE path = ?", path);
		} else {
			qr.update(conn, "INSERT OR REPLACE INTO song_resource "
					+ "(path, version, checkdate, sound_events, sound_missing_events, bga_refs, bga_missing, files) "
					+ "VALUES(?,?,?,?,?,?,?,?)", path, ResourceCheck.VERSION, time, check.getSoundEvents(),
					check.getSoundMissingEvents(), check.getBgaRefs(), check.getBgaMissing(), check.toJson());
		}
	}

	/** Drops details of charts no longer in the song table and logs a summary. */
	private void finishResourceUpdate(Connection conn) throws SQLException {
		qr.update(conn, "DELETE FROM song_resource WHERE path NOT IN (SELECT path FROM song)");
		final Number missing = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) != 0",
				new ScalarHandler<Number>(), SongData.CONTENT_MISSING_RESOURCE);
		final Number unchecked = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) = 0",
				new ScalarHandler<Number>(), SongData.CONTENT_RESOURCE_CHECKED);
		Logger.getGlobal().info("リソース不足の譜面 : " + (missing != null ? missing.intValue() : 0)
				+ " / 未チェック : " + (unchecked != null ? unchecked.intValue() : 0));
	}

	@Override
	public List<String> getResourceUncheckedPaths(int limit) {
		try {
			return qr.query("SELECT path FROM song WHERE (content & ?) = 0 LIMIT ?", new ColumnListHandler<String>(1),
					SongData.CONTENT_RESOURCE_CHECKED, limit);
		} catch (SQLException e) {
			Logger.getGlobal().warning("未チェック楽曲の取得失敗 : " + e.getMessage());
			return Collections.emptyList();
		}
	}

	@Override
	public int checkUncheckedResources(int limit) {
		final List<String> paths = getResourceUncheckedPaths(limit);
		if (paths.isEmpty()) {
			return 0;
		}
		final long now = Calendar.getInstance().getTimeInMillis() / 1000;
		Map<String, ResourceCheck> results = new LinkedHashMap<>();
		for (String pathname : paths) {
			final Path chartPath = Paths.get(pathname);
			final BMSModel model = decodeChart(chartPath, pathname);
			ResourceCheck check = model != null ? checkResources(model, chartPath, new FolderLookup[1], pathname) : null;
			if (check == null) {
				// Unreadable charts are marked checked so that they are not retried forever.
				check = new ResourceCheck(0, 0, 0, 0, List.of());
			}
			results.put(pathname, check);
		}
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			for (Map.Entry<String, ResourceCheck> entry : results.entrySet()) {
				writeResourceCheck(qr, conn, entry.getKey(), entry.getValue(), now);
				qr.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?", ~RESOURCE_CONTENT_MASK,
						entry.getValue().applyContent(0), entry.getKey());
			}
			conn.commit();
		} catch (SQLException e) {
			Logger.getGlobal().warning("リソースチェック結果の書き込み失敗 : " + e.getMessage());
			return 0;
		}
		return results.size();
	}

	@Override
	public int countMissingResourceSongs() {
		try {
			final Number count = qr.query("SELECT COUNT(*) FROM song WHERE (content & ?) != 0",
					new ScalarHandler<Number>(), SongData.CONTENT_MISSING_RESOURCE);
			return count != null ? count.intValue() : 0;
		} catch (SQLException e) {
			return 0;
		}
	}

	/**
	 * Lookup for the charts of one folder while updating. Plain folders share one
	 * listing; archive charts resolve through their song resource.
	 */
	private static ResourceResolver.Lookup resourceLookup(Path chartPath, FolderLookup[] shared) {
		if (SongArchives.isVirtualPath(chartPath)) {
			return ResourceResolver.Lookup.of(SongResources.fromPath(chartPath).parent());
		}
		synchronized (shared) {
			if (shared[0] == null) {
				shared[0] = new FolderLookup(chartPath.getParent());
			}
			return shared[0];
		}
	}

	private static ResourceCheck checkResources(BMSModel model, Path chartPath, FolderLookup[] shared, String pathname) {
		try {
			return ResourceChecker.check(model, resourceLookup(chartPath, shared));
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().warning("リソースチェック失敗 : " + pathname + " : " + e.getMessage());
			return null;
		}
	}

	static BMSModel decodeChart(Path path, String pathname) {
		try {
			if (pathname.toLowerCase(Locale.ROOT).endsWith(".bmson")) {
				SongResource resource = SongResources.fromPath(path);
				ChartSource source = new ChartSource() {
					@Override
					public String location() {
						return resource.displayPath();
					}

					@Override
					public java.io.InputStream openStream() throws IOException {
						return resource.openStream();
					}
				};
				return new BMSONDecoder(BMSModel.LNTYPE_LONGNOTE)
						.decode(new ChartInformation(source, BMSModel.LNTYPE_LONGNOTE, null));
			}
			if (SongArchives.isVirtualPath(path)) {
				return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(SongArchives.readEntry(path), false, null);
			}
			return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(path);
		} catch (Exception | LinkageError e) {
			Logger.getGlobal().severe("Error while decoding chart at path: " + pathname + e.getMessage());
			return null;
		}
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

	private void migrateLegacySongReviews() {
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
			songReviewCacheLoaded = false;
		} catch (SQLException e) {
			Logger.getGlobal().severe("楽曲評価データ移行中の例外:" + e.getMessage());
		}
	}

	private SongData[] toSongDataArray(List<SongData> songs) {
		List<SongData> validSongs = Validatable.removeInvalidElements(songs);
		applySongReviews(validSongs);
		return validSongs.toArray(new SongData[validSongs.size()]);
	}

	private void applySongReviews(List<SongData> songs) {
		if (songs == null || songs.size() == 0) {
			return;
		}
		Map<String, SongReview> reviews = reviewdb != null ? getSongReviews() : Collections.emptyMap();
		for (SongData song : songs) {
			SongReview review = reviews.get(song.getSha256());
			if (review == null) {
				review = new SongReview();
				review.setSha256(song.getSha256());
			}
			song.setSongReview(review);
		}
	}

	private Map<String, SongReview> getSongReviews() {
		if (reviewdb == null) {
			return Collections.emptyMap();
		}
		if (!songReviewCacheLoaded) {
			songReviewCache = reviewdb.getSongReviews();
			songReviewCacheLoaded = true;
		}
		return songReviewCache;
	}

	private String getReviewedSongSource() {
		if (reviewpath == null || reviewpath.length() == 0) {
			return "song";
		}
		return "(SELECT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,"
				+ "COALESCE(review.tag, '') AS tag, path, folder, stagefile, banner, backbmp, preview, parent,"
				+ "level, difficulty, maxbpm, minbpm, length, mode, judge, feature, content, song.date AS date,"
				+ "((COALESCE(review.favorite, 0) & 3) | ((COALESCE(review.hidden, 0) & 3) << 2)) AS favorite, adddate, notes, charthash"
				+ " FROM song LEFT OUTER JOIN reviewdb.review AS review ON song.sha256 = review.sha256)";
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
			return toSongDataArray(m);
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

			return toSongDataArray(sorted);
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
		return querySongDatas(sql, score, scorelog, info, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, String score, String scorelog, String info, int lnmode) {
		return querySongDatas(sql, score, scorelog, info, Math.max(0, Math.min(2, lnmode)));
	}

	private SongData[] querySongDatas(String sql, String score, String scorelog, String info, Integer lnmode) {
		return querySongDatas(sql, score, scorelog, info, lnmode, null, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, List<ScoringSource> sources, Map<String, String> rules, String info, int lnmode) {
		if (sources.isEmpty()) return SongData.EMPTY;
		return querySongDatas(sql, sources.get(0).score(), sources.get(0).scorelog(), info, Math.max(0, Math.min(2, lnmode)), sources, rules);
	}

	private SongData[] querySongDatas(String sql, String score, String scorelog, String info, Integer lnmode,
			List<ScoringSource> sources, Map<String, String> rules) {
		return querySongDatas(sql, score, scorelog, info, lnmode, sources, rules, null);
	}

	@Override public SongData[] getSongDatasForScoring(String sql, List<ScoringSource> sources, Map<String, String> rules,
			Map<String, Integer> modes, String info, int lnmode) {
		if (sources.isEmpty()) return SongData.EMPTY;
		return querySongDatas(sql, sources.get(0).score(), sources.get(0).scorelog(), info,
				Math.max(0, Math.min(2, lnmode)), sources, rules, modes);
	}

	private SongData[] querySongDatas(String sql, String score, String scorelog, String info, Integer lnmode,
			List<ScoringSource> sources, Map<String, String> rules, Map<String, Integer> modes) {
		try (Connection connection = qr.getDataSource().getConnection(); Statement stmt = connection.createStatement()) {
			stmt.execute("ATTACH DATABASE '" + score.replace("'", "''") + "' as scoredb");
			stmt.execute("ATTACH DATABASE '" + scorelog.replace("'", "''") + "' as scorelogdb");
			if (sources != null) {
				stmt.execute("CREATE TEMP TABLE primary_rules (sha256 TEXT PRIMARY KEY, rule TEXT NOT NULL, mode INTEGER)");
				try (var insert = connection.prepareStatement("INSERT INTO primary_rules VALUES (?, ?, ?)")) {
					for (var entry : rules.entrySet()) {
						insert.setString(1, entry.getKey()); insert.setString(2, entry.getValue());
						insert.setObject(3, modes != null ? modes.get(entry.getKey()) : null); insert.addBatch();
					}
					insert.executeBatch();
				}
				var scores = new ArrayList<String>();
				var logs = new ArrayList<String>();
				for (int i = 0; i < sources.size(); i++) {
					var source = sources.get(i);
					String scoreSchema = i == 0 ? "scoredb" : "rule_score" + i;
					String logSchema = i == 0 ? "scorelogdb" : "rule_log" + i;
					if (i > 0) {
						stmt.execute("ATTACH DATABASE '" + source.score().replace("'", "''") + "' AS " + scoreSchema);
						stmt.execute("ATTACH DATABASE '" + source.scorelog().replace("'", "''") + "' AS " + logSchema);
					}
					String filter = " JOIN primary_rules r ON r.sha256 = s.sha256 AND r.rule = '" + source.rule().replace("'", "''")
							+ "' WHERE s.mode = COALESCE(r.mode, CASE WHEN EXISTS (SELECT 1 FROM main.song c WHERE c.sha256 = s.sha256 AND (c.feature & "
							+ SongData.FEATURE_UNDEFINEDLN + ") != 0) THEN " + lnmode + " ELSE 0 END)";
					String ex = "(s.epg * 2 + s.lpg * 2 + s.egr + s.lgr)";
					String nativeJoin = source.rule().equals("beatoraja") ? "" : " LEFT JOIN " + scoreSchema + ".native_score n ON n.sha256 = s.sha256 AND n.mode = s.mode";
					String points = source.rule().equals("beatoraja") ? ex : "COALESCE(n.native_score, " + ex + ")";
					String maximum = source.rule().equals("beatoraja") ? "s.notes * 2" : "COALESCE(n.native_max_score, s.notes * 2)";
					scores.add("SELECT s.*, " + points + " AS rule_score, " + maximum + " AS rule_max_score FROM " + scoreSchema + ".score s" + nativeJoin + filter);
					logs.add("SELECT s.* FROM " + logSchema + ".scorelog s" + filter);
				}
				stmt.execute("CREATE TEMP VIEW score AS " + String.join(" UNION ALL ", scores));
				stmt.execute("CREATE TEMP VIEW scorelog AS " + String.join(" UNION ALL ", logs));
			} else if (lnmode != null) {
				for (String table : new String[]{"score", "scorelog"}) {
					String schema = table.equals("score") ? "scoredb" : "scorelogdb";
					stmt.execute("CREATE TEMP VIEW " + table + " AS SELECT s.* FROM " + schema + "." + table
							+ " s WHERE s.mode = CASE WHEN EXISTS (SELECT 1 FROM main.song c WHERE c.sha256 = s.sha256 AND (c.feature & "
							+ SongData.FEATURE_UNDEFINEDLN + ") != 0) THEN " + lnmode + " ELSE 0 END");
				}
			}
			if (reviewpath != null && reviewpath.length() > 0) {
				stmt.execute("ATTACH DATABASE '" + reviewpath + "' as reviewdb");
			}
			List<SongData> m;
			String songSource = getReviewedSongSource();

			if(info != null) {
				stmt.execute("ATTACH DATABASE '" + info + "' as infodb");
				String s = "SELECT DISTINCT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
						+ "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
						+ " FROM " + songSource + " AS song INNER JOIN (information LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON information.sha256 = score.sha256) "
						+ "ON song.sha256 = information.sha256 WHERE " + sql;
				ResultSet rs = stmt.executeQuery(s);
				m = songhandler.handle(rs);
//				System.out.println(s + " -> result : " + m.size());
			} else {
				String s = "SELECT DISTINCT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
						+ "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
						+ " FROM " + songSource + " AS song LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON song.sha256 = score.sha256 WHERE " + sql;
				ResultSet rs = stmt.executeQuery(s);
				m = songhandler.handle(rs);
			}
			return toSongDataArray(m);
		} catch(Throwable e) {
			e.printStackTrace();			
		}

		return SongData.EMPTY;

	}

	public SongData[] getSongDatasByText(String text) {
		try {
			List<SongData> m = qr.query(
					"SELECT * FROM song WHERE rtrim(title||' '||subtitle||' '||artist||' '||subartist||' '||genre) LIKE ?"
							+ " GROUP BY sha256",songhandler, "%" + text + "%");
			return toSongDataArray(m);
		} catch (Exception e) {
			bms.player.beatoraja.input.text.TextInputDiagnostics.failure("search-db-failure", 0, e);
			Logger.getGlobal().severe("song.db更新時の例外:" + e.getMessage());
		}

		return SongData.EMPTY;
	}

	@Override public SongData[] getAllSongDatas() {
		try { return toSongDataArray(qr.query("SELECT * FROM song GROUP BY sha256", songhandler)); }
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
		if (reviewdb != null) {
			reviewdb.setSongReviews(songs);
			songReviewCacheLoaded = false;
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
		if (reviewdb != null) {
			reviewdb.setSongReviews(songs);
			songReviewCacheLoaded = false;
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
	public bms.player.beatoraja.ir.IRReviewState getIRReview(String account, String sha256, int lnmode) {
		return reviewdb != null ? reviewdb.getIRReview(account, sha256, lnmode) : null;
	}

	@Override
	public void setIRReview(String account, bms.player.beatoraja.ir.IRReviewState state) {
		if (reviewdb != null) reviewdb.setIRReview(account, state);
	}

	@Override
	public SongReview getSongReview(String sha256) {
		return reviewdb != null ? reviewdb.getSongReview(sha256) : null;
	}

	@Override
	public boolean setSongReviewLevel(SongData song, double level) {
		if (reviewdb == null || song == null || !reviewdb.setLevelReview(song.getSha256(), level)) {
			return false;
		}
		SongReview review = song.getSongReview();
		review.setLevelreview(level);
		SongReview cached = songReviewCache.get(song.getSha256());
		if (cached == null) {
			songReviewCacheLoaded = false;
		} else if (cached != review) {
			cached.setLevelreview(level);
		}
		return true;
	}

	private static boolean isHidden(Path path) {
		Path name = path.getFileName();
		return name != null && name.toString().startsWith(".");
	}

	private static boolean isHiddenEntry(String entry) {
		for (String name : entry.split("[/\\\\]")) {
			if (!name.isEmpty() && !name.equals(".") && !name.equals("..") && name.startsWith(".")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * データベースを更新する
	 * 
	 * @param path
	 *            LR2のルートパス
	 */
	public void updateSongDatas(String path, String[] bmsroot, boolean updateAll, SongInformationAccessor info) {
		if(bmsroot == null || bmsroot.length == 0) {
			Logger.getGlobal().warning("楽曲ルートフォルダが登録されていません");
			return;
		}
		Logger.getGlobal().info("songdata.db updater : " + songUpdaterType);
		SongUpdater updater = switch (songUpdaterType) {
			case BATCHED -> new BatchedSongDatabaseUpdater(updateAll, bmsroot, info);
			case LEGACY -> scanSongArchives
					? new BatchedSongDatabaseUpdater(updateAll, bmsroot, info)
					: new LegacySongDatabaseUpdater(updateAll, bmsroot, info);
		};
		updater.updateSongDatas(path == null ? Stream.of(bmsroot).map(p -> Paths.get(p)) : Stream.of(Paths.get(path)));
	}

	private interface SongUpdater {
		void updateSongDatas(Stream<Path> paths);
	}
	
	/**
	 * song database更新用クラス
	 * 
	 * @author exch
	 */
	class BatchedSongDatabaseUpdater implements SongUpdater {

		private final boolean updateAll;
		private final String[] bmsroot;

		private SongInformationAccessor info;

		public BatchedSongDatabaseUpdater(boolean updateAll, String[] bmsroot, SongInformationAccessor info) {
			this.updateAll = updateAll;
			this.bmsroot = bmsroot;
			this.info = info;
		}

		/**
		 * データベースを更新する
		 * 
		 * @param paths
		 *            更新するディレクトリ(ルートディレクトリでなくても可)
		 */
		public void updateSongDatas(Stream<Path> paths) {
			long time = System.currentTimeMillis();
			SongDatabaseUpdaterProperty property = new SongDatabaseUpdaterProperty(Calendar.getInstance().getTimeInMillis() / 1000, info);
			property.count.set(0);
			if(info != null) {
				info.startUpdate();
			}
			try (Connection conn = ds.getConnection(); property) {
				property.conn = conn;
				conn.setAutoCommit(false);
				property.prepareStatements();
				// 楽曲のタグ,FAVORITEの保持
				if (reviewdb != null) {
					for (Map.Entry<String, SongReview> entry : getSongReviews().entrySet()) {
						SongReview review = entry.getValue();
						if (review.getTag() != null && review.getTag().length() > 0) {
							property.tags.put(entry.getKey(), review.getTag());
						}
					}
				} else {
					for (SongData record : qr.query(conn, "SELECT sha256, tag, favorite FROM song", songhandler)) {
						if (record.getTag() != null && record.getTag().length() > 0) {
							property.tags.put(record.getSha256(), record.getTag());
						}
						if (record.getFavorite() > 0) {
							property.favorites.put(record.getSha256(), record.getFavorite());
						}
					}
				}
				if(updateAll) {
					qr.update(conn, "DELETE FROM folder");					
					qr.update(conn, "DELETE FROM song");
					qr.update(conn, "DELETE FROM song_resource");
				} else {
					// ルートディレクトリに含まれないフォルダの削除
					StringBuilder dsql = new StringBuilder();
					Object[] param = new String[bmsroot.length];
					for (int i = 0; i < bmsroot.length; i++) {
						dsql.append("path NOT LIKE ?");
						param[i] = bmsroot[i] + "%";
						if (i < bmsroot.length - 1) {
							dsql.append(" AND ");
						}
					}
					
					qr.update(conn,
							"DELETE FROM folder WHERE path NOT LIKE 'LR2files%' AND path NOT LIKE '%.lr2folder' AND "
									+ dsql.toString(), param);
					qr.update(conn, "DELETE FROM song WHERE " + dsql.toString(), param);					
				}

				paths.forEach((p) -> {
					try {
						if (scanSongArchives && songArchiveExtractMode == SongArchiveExtractMode.SONG_DIRECTORY) {
							migrateSongArchives(p, property.conn);
						}
						BMSFolder folder = scanDirectory(p);
						folder.processDirectory(property);
					} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
						Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
					}
				});
				property.flush();
				finishResourceUpdate(conn);
				conn.commit();
			} catch (Exception e) {
				Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
				e.printStackTrace();
			} finally {
				if (info != null) {
					info.endUpdate();
				}
			}

			long nowtime = System.currentTimeMillis();
			Logger.getGlobal().info("楽曲更新完了 : Time - " + (nowtime - time) + " 1曲あたりの時間 - "
					+ (property.count.get() > 0 ? (nowtime - time) / property.count.get() : "不明"));
		}

		private BMSFolder scanDirectory(Path start) throws IOException {
			Map<Path, BMSFolder> folders = new LinkedHashMap<>();
			Files.walkFileTree(start, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
					if (!dir.equals(start) && isHidden(dir)) {
						return FileVisitResult.SKIP_SUBTREE;
					}
					if (SongArchives.isArchiveStorageDirectory(dir)) {
						return FileVisitResult.SKIP_SUBTREE;
					}
					BMSFolder folder = new BMSFolder(dir, bmsroot, attrs.lastModifiedTime().toMillis() / 1000);
					folders.put(dir, folder);

					Path parent = dir.getParent();
					BMSFolder parentFolder = parent != null ? folders.get(parent) : null;
					if (parentFolder != null) {
						parentFolder.dirs.add(folder);
					}
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
					if (isHidden(file)) {
						return FileVisitResult.CONTINUE;
					}
					BMSFolder parent = folders.get(file.getParent());
					if (parent != null) {
						if (scanSongArchives && SongArchives.isSupportedArchive(file)) {
							try {
								SongArchives.ArchiveContents contents = SongArchives.readContents(file);
								BMSFolder archive = createArchiveFolder(file, bmsroot, attrs.lastModifiedTime().toMillis() / 1000,
										contents.rootDirectory());
								archive.addArchiveFiles(file, contents);
								if (archive.containsChartFiles()) {
									parent.dirs.add(archive);
								}
							} catch (IOException e) {
								Logger.getGlobal().warning("楽曲アーカイブ読み込み失敗:" + file + " : " + e.getMessage());
							}
						} else {
							parent.addFile(file, attrs.lastModifiedTime().toMillis() / 1000);
						}
					}
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFileFailed(Path file, IOException e) {
					Logger.getGlobal().warning("楽曲ファイル探索中の例外:" + file + " : " + e.getMessage());
					return FileVisitResult.CONTINUE;
				}
			});

			BMSFolder rootFolder = folders.get(start);
			if (rootFolder == null) {
				throw new IOException("楽曲フォルダを読み込めません : " + start);
			}
			return rootFolder;
		}

		private void migrateSongArchives(Path start, Connection conn) throws IOException, SQLException {
			List<Path> archives = new ArrayList<>();
			Files.walkFileTree(start, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
					if (!directory.equals(start) && isHidden(directory)) {
						return FileVisitResult.SKIP_SUBTREE;
					}
					return SongArchives.isArchiveStorageDirectory(directory) ? FileVisitResult.SKIP_SUBTREE
							: FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
					if (isHidden(file)) {
						return FileVisitResult.CONTINUE;
					}
					if (SongArchives.isSupportedArchive(file)) {
						archives.add(file);
					}
					return FileVisitResult.CONTINUE;
				}
			});

			for (Path archive : archives) {
				try {
					Path normalizedArchive = archive.toAbsolutePath().normalize();
					Path destination = SongArchives.expandToSongDirectory(normalizedArchive);
					deleteArchiveRecords(conn, normalizedArchive);
					Logger.getGlobal().info("楽曲アーカイブを展開しました : " + archive + " -> " + destination);
				} catch (IOException e) {
					Logger.getGlobal().warning("楽曲アーカイブ展開失敗:" + archive + " : " + e.getMessage());
				}
			}
		}

		private void deleteArchiveRecords(Connection conn, Path archive) throws SQLException {
			String pathPrefix = escapeLike(archive.toString()) + "!%";
			qr.update(conn, "DELETE FROM song WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
			qr.update(conn, "DELETE FROM folder WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
		}

		private String escapeLike(String value) {
			return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
		}

		private BMSFolder createArchiveFolder(Path archive, String[] bmsroot, long lastModifiedTime, String rootDirectory) {
			return new BMSFolder(SongArchives.virtualRoot(archive, rootDirectory), bmsroot, lastModifiedTime,
					archive.getFileName().toString());
		}

	}
	
	/**
	 * Pre-batch updater retained for performance comparison. It intentionally preserves
	 * the former directory traversal and parallel execution model.
	 */
	class LegacySongDatabaseUpdater implements SongUpdater {

		private final boolean updateAll;
		private final String[] bmsroot;
		private final SongInformationAccessor info;

		LegacySongDatabaseUpdater(boolean updateAll, String[] bmsroot, SongInformationAccessor info) {
			this.updateAll = updateAll;
			this.bmsroot = bmsroot;
			this.info = info;
		}

		@Override
		public void updateSongDatas(Stream<Path> paths) {
			long time = System.currentTimeMillis();
			SongDatabaseUpdaterProperty property = new SongDatabaseUpdaterProperty(
					Calendar.getInstance().getTimeInMillis() / 1000, info);
			if (info != null) {
				info.startUpdate();
			}
			try (Connection conn = ds.getConnection()) {
				property.conn = conn;
				conn.setAutoCommit(false);
				loadReviews(property);
				deleteOutdatedRecords(conn, updateAll, bmsroot);

				paths.parallel().forEach(path -> {
					try {
						new LegacyBMSFolder(path).processDirectory(property);
					} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
						Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
					}
				});
				finishResourceUpdate(conn);
				conn.commit();
			} catch (Exception e) {
				Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
				e.printStackTrace();
			} finally {
				if (info != null) {
					info.endUpdate();
				}
			}

			long nowtime = System.currentTimeMillis();
			Logger.getGlobal().info("楽曲更新完了(legacy) : Time - " + (nowtime - time) + " 1曲あたりの時間 - "
					+ (property.count.get() > 0 ? (nowtime - time) / property.count.get() : "不明"));
		}

		private final class LegacyBMSFolder {
			private final Path path;
			private boolean updateFolder = true;
			private boolean txt;
			private final List<Path> bmsfiles = new ArrayList<>();
			private final FolderLookup[] sharedLookup = new FolderLookup[1];
			private final List<LegacyBMSFolder> dirs = new ArrayList<>();
			private String previewpath;

			private LegacyBMSFolder(Path path) {
				this.path = path;
			}

			private void processDirectory(SongDatabaseUpdaterProperty property)
					throws IOException, SQLException, ReflectiveOperationException, IntrospectionException {
				List<SongData> records = qr.query(property.conn, "SELECT path, date, preview, content FROM song WHERE folder = ?",
						songhandler, SongUtils.crc32(path.toString(), bmsroot, root.toString()));
				List<FolderData> folders = qr.query(property.conn, "SELECT path,date FROM folder WHERE parent = ?",
						folderhandler, SongUtils.crc32(path.toString(), bmsroot, root.toString()));
				try (DirectoryStream<Path> paths = Files.newDirectoryStream(path)) {
					for (Path child : paths) {
						if (isHidden(child)) {
							continue;
						}
						if (Files.isDirectory(child)) {
							if (!SongArchives.isArchiveStorageDirectory(child)) {
								dirs.add(new LegacyBMSFolder(child));
							}
							continue;
						}
						String filename = child.getFileName().toString().toLowerCase();
						if (!txt && filename.endsWith(".txt")) {
							txt = true;
						}
						if (previewpath == null && (filename.startsWith("preview") || filename.startsWith("_preview")) && (filename.endsWith(".wav")
								|| filename.endsWith(".ogg") || filename.endsWith(".mp3") || filename.endsWith(".flac"))) {
							previewpath = child.getFileName().toString();
						}
						if (filename.endsWith(".bms") || filename.endsWith(".bme") || filename.endsWith(".bml")
								|| filename.endsWith(".pms") || filename.endsWith(".bmson")) {
							bmsfiles.add(child);
						}
					}
				}

				boolean containsBMS = !bmsfiles.isEmpty();
				property.count.addAndGet(processBMSFolder(records, property));
				updateChildFolders(folders);

				if (!containsBMS) {
					dirs.parallelStream().forEach(folder -> {
						try {
							folder.processDirectory(property);
						} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
							Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
						}
					});
				}

				if (updateFolder) {
					Path parentPath = path.getParent() != null ? path.getParent() : path.toAbsolutePath().getParent();
					FolderData folder = new FolderData();
					folder.setTitle(path.getFileName().toString());
					folder.setPath(relativePath(path) + File.separatorChar);
					folder.setParent(SongUtils.crc32(parentPath.toString(), bmsroot, root.toString()));
					folder.setDate((int) (Files.getLastModifiedTime(path).toMillis() / 1000));
					folder.setAdddate((int) property.updatetime);
					SQLiteSongDatabaseAccessor.this.insert(qr, property.conn, "folder", folder);
				}
				folders.parallelStream().filter(Objects::nonNull).forEach(folder -> {
					try {
						qr.update(property.conn, "DELETE FROM folder WHERE path LIKE ?", folder.getPath() + "%");
						qr.update(property.conn, "DELETE FROM song WHERE path LIKE ?", folder.getPath() + "%");
					} catch (SQLException e) {
						Logger.getGlobal().severe("ディレクトリ内に存在しないフォルダレコード削除の例外:" + e.getMessage());
					}
				});
			}

			private void updateChildFolders(List<FolderData> folders) {
				for (LegacyBMSFolder child : dirs) {
					String childPath = relativePath(child.path) + File.separatorChar;
					for (int index = 0; index < folders.size(); index++) {
						FolderData record = folders.get(index);
						if (record == null || !record.getPath().equals(childPath)) {
							continue;
						}
						folders.set(index, null);
						try {
							child.updateFolder = record.getDate() != Files.getLastModifiedTime(child.path).toMillis() / 1000;
						} catch (IOException e) {
							throw new IllegalStateException(e);
						}
						break;
					}
				}
			}

			private int processBMSFolder(List<SongData> records, SongDatabaseUpdaterProperty property) {
				int count = 0;
				BMSDecoder bmsdecoder = null;
				BMSONDecoder bmsondecoder = null;
				for (Path chartPath : bmsfiles) {
					long lastModifiedTime = getLastModifiedTime(chartPath);
					String pathname = relativePath(chartPath);
					SongData record = removeRecord(records, pathname);
					if (record != null && record.getDate() == lastModifiedTime) {
						updatePreview(record, chartPath, pathname, property);
						continue;
					}

					BMSModel model;
					try {
						if (pathname.toLowerCase().endsWith(".bmson")) {
							if (bmsondecoder == null) {
								bmsondecoder = new BMSONDecoder(BMSModel.LNTYPE_LONGNOTE);
							}
							model = bmsondecoder.decode(chartPath);
						} else {
							if (bmsdecoder == null) {
								bmsdecoder = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE);
							}
							model = bmsdecoder.decode(chartPath);
						}
					} catch (Exception | LinkageError e) {
						Logger.getGlobal().severe("Error while decoding chart at path: " + pathname + e.getMessage());
						continue;
					}
					if (model == null) {
						continue;
					}

					SongData song;
					try {
						song = new SongData(model, txt, false);
					} catch (RuntimeException e) {
						Logger.getGlobal().warning("Error while reading chart metadata at " + pathname + ": " + e.getMessage());
						continue;
					}
					if (song.getNotes() == 0 && model.getWavList().length == 0) {
						deleteSong(pathname, property);
						continue;
					}
					updateSong(song, model, chartPath, pathname, lastModifiedTime,
							record != null ? record.getContent() : -1, property);
					count++;
				}
				for (SongData record : records) {
					if (record != null) {
						deleteSong(record.getPath(), property);
					}
				}
				return count;
			}

			private SongData removeRecord(List<SongData> records, String pathname) {
				for (int index = 0; index < records.size(); index++) {
					SongData record = records.get(index);
					if (record != null && record.getPath().equals(pathname)) {
						records.set(index, null);
						return record;
					}
				}
				return null;
			}

			private void updatePreview(SongData record, Path chartPath, String pathname, SongDatabaseUpdaterProperty property) {
				String oldPreview = record.getPreview() == null ? "" : record.getPreview();
				String newPreview = resolvePreview(chartPath, oldPreview);
				if (!oldPreview.equals(newPreview)) {
					try {
						qr.update(property.conn, "UPDATE song SET preview=? WHERE path=?", newPreview, pathname);
					} catch (SQLException e) {
						Logger.getGlobal().warning("Error while updating preview at " + pathname + ": " + e.getMessage());
					}
				}
			}

			private void updateSong(SongData song, BMSModel model, Path chartPath, String pathname, long lastModifiedTime,
					int previousContent, SongDatabaseUpdaterProperty property) {
				assignDifficulty(song);
				song.setPreview(resolvePreview(chartPath, song.getPreview()));
				for (SongDatabaseAccessorPlugin plugin : plugins) {
					plugin.update(model, song);
				}
				song.setTag(property.tags.getOrDefault(song.getSha256(), ""));
				song.setPath(pathname);
				song.setFolder(SongUtils.crc32(chartPath.getParent().toString(), bmsroot, root.toString()));
				song.setParent(SongUtils.crc32(chartPath.getParent().getParent().toString(), bmsroot, root.toString()));
				song.setDate((int) lastModifiedTime);
				song.setFavorite(property.favorites.getOrDefault(song.getSha256(), 0));
				song.setAdddate((int) property.updatetime);
				final ResourceCheck check = checkResources(model, chartPath, sharedLookup, pathname);
				if (check != null) {
					song.setContent(check.applyContent(song.getContent()));
					try {
						property.writeResource(pathname, check, previousContent);
					} catch (SQLException e) {
						Logger.getGlobal().warning("リソースチェック結果の書き込み失敗 : " + pathname + " : " + e.getMessage());
					}
				}
				try {
					SQLiteSongDatabaseAccessor.this.insert(qr, property.conn, "song", song);
				} catch (SQLException e) {
					e.printStackTrace();
				}
				if (property.info != null) {
					property.info.update(model);
				}
			}

			private void assignDifficulty(SongData song) {
				if (song.getDifficulty() != 0) {
					return;
				}
				String fullTitle = (song.getTitle() + song.getSubtitle()).toLowerCase();
				String diffName = song.getSubtitle().toLowerCase();
				if (diffName.contains("beginner")) song.setDifficulty(1);
				else if (diffName.contains("normal")) song.setDifficulty(2);
				else if (diffName.contains("hyper")) song.setDifficulty(3);
				else if (diffName.contains("another")) song.setDifficulty(4);
				else if (diffName.contains("insane") || diffName.contains("leggendaria")) song.setDifficulty(5);
				else if (fullTitle.contains("beginner")) song.setDifficulty(1);
				else if (fullTitle.contains("normal")) song.setDifficulty(2);
				else if (fullTitle.contains("hyper")) song.setDifficulty(3);
				else if (fullTitle.contains("another")) song.setDifficulty(4);
				else if (fullTitle.contains("insane") || fullTitle.contains("leggendaria")) song.setDifficulty(5);
				else if (song.getNotes() < 250) song.setDifficulty(1);
				else if (song.getNotes() < 600) song.setDifficulty(2);
				else if (song.getNotes() < 1000) song.setDifficulty(3);
				else if (song.getNotes() < 2000) song.setDifficulty(4);
				else song.setDifficulty(5);
			}

			private void deleteSong(String pathname, SongDatabaseUpdaterProperty property) {
				try {
					qr.update(property.conn, "DELETE FROM song WHERE path = ?", pathname);
				} catch (SQLException e) {
					e.printStackTrace();
				}
			}

			private long getLastModifiedTime(Path path) {
				try {
					return Files.getLastModifiedTime(path).toMillis() / 1000;
				} catch (IOException e) {
					return -1;
				}
			}

			private String resolvePreview(Path chartPath, String preview) {
				if (preview == null || preview.isEmpty()) {
					return previewpath != null ? previewpath : "";
				}
				if (Files.isRegularFile(chartPath.getParent().resolve(preview))) {
					return preview;
				}
				int separator = Math.max(preview.lastIndexOf('/'), preview.lastIndexOf('\\'));
				int extension = preview.lastIndexOf('.');
				if (extension <= separator) {
					return preview;
				}
				String baseName = preview.substring(0, extension);
				for (String fallbackExtension : List.of(".ogg", ".mp3", ".flac")) {
					String fallback = baseName + fallbackExtension;
					if (Files.isRegularFile(chartPath.getParent().resolve(fallback))) {
						return fallback;
					}
				}
				return preview;
			}

			private String relativePath(Path path) {
				return path.startsWith(root) ? root.relativize(path).toString() : path.toString();
			}
		}

		private void loadReviews(SongDatabaseUpdaterProperty property) throws SQLException {
			if (reviewdb != null) {
				for (Map.Entry<String, SongReview> entry : getSongReviews().entrySet()) {
					SongReview review = entry.getValue();
					if (review.getTag() != null && !review.getTag().isEmpty()) {
						property.tags.put(entry.getKey(), review.getTag());
					}
				}
				return;
			}
			for (SongData record : qr.query(property.conn, "SELECT sha256, tag, favorite FROM song", songhandler)) {
				if (record.getTag() != null && !record.getTag().isEmpty()) {
					property.tags.put(record.getSha256(), record.getTag());
				}
				if (record.getFavorite() > 0) {
					property.favorites.put(record.getSha256(), record.getFavorite());
				}
			}
		}

		private void deleteOutdatedRecords(Connection conn, boolean updateAll, String[] roots) throws SQLException {
			if (updateAll) {
				qr.update(conn, "DELETE FROM folder");
				qr.update(conn, "DELETE FROM song");
				qr.update(conn, "DELETE FROM song_resource");
				return;
			}
			StringBuilder sql = new StringBuilder();
			Object[] params = new Object[roots.length];
			for (int index = 0; index < roots.length; index++) {
				sql.append("path NOT LIKE ?");
				params[index] = roots[index] + "%";
				if (index < roots.length - 1) {
					sql.append(" AND ");
				}
			}
			qr.update(conn, "DELETE FROM folder WHERE path NOT LIKE 'LR2files%' AND path NOT LIKE '%.lr2folder' AND " + sql, params);
			qr.update(conn, "DELETE FROM song WHERE " + sql, params);
		}
	}

	private class BMSFolder {
		
		public final Path path;
		public boolean updateFolder = true;
		private boolean txt = false;
		private final List<ChartFile> bmsfiles = new ArrayList<ChartFile>();
		private final List<BMSFolder> dirs = new ArrayList<BMSFolder>();
		private final Set<String> archiveEntries = new HashSet<>();
		private String previewpath = null;
		private final String[] bmsroot;
		private final long lastModifiedTime;
		private final String title;

		public BMSFolder(Path path, String[] bmsroot) {
			this(path, bmsroot, -1);
		}

		public BMSFolder(Path path, String[] bmsroot, long lastModifiedTime) {
			this(path, bmsroot, lastModifiedTime, path.getFileName().toString());
		}

		private BMSFolder(Path path, String[] bmsroot, long lastModifiedTime, String title) {
			this.path = path;
			this.bmsroot = bmsroot;
			this.lastModifiedTime = lastModifiedTime;
			this.title = title;
		}

		private void addFile(Path file, long lastModifiedTime) {
			if (isHidden(file)) {
				return;
			}
			final String s = file.getFileName().toString().toLowerCase(Locale.ROOT);
			if (!txt && s.endsWith(".txt")) {
				txt = true;
			}
			if (previewpath == null && isPreviewFile(s)) {
				previewpath = file.getFileName().toString();
			}
			if (isChartFile(s)) {
				bmsfiles.add(new ChartFile(file, lastModifiedTime));
			}
		}

		private void addArchiveFiles(Path archive, SongArchives.ArchiveContents contents) {
			for (String entry : contents.entries()) {
				if (isHiddenEntry(entry)) {
					continue;
				}
				if (contents.rootDirectory() != null && !entry.startsWith(contents.rootDirectory() + "/")) {
					continue;
				}
				String filename = Path.of(entry).getFileName().toString().toLowerCase(Locale.ROOT);
				if (!txt && filename.endsWith(".txt")) {
					txt = true;
				}
				archiveEntries.add(entry.toLowerCase(Locale.ROOT));
				if (previewpath == null && isPreviewFile(filename)) {
					previewpath = Path.of(entry).getFileName().toString();
				}
				if (SongArchives.isChartEntry(entry)) {
					bmsfiles.add(new ChartFile(SongArchives.virtualPath(archive, entry, contents.rootDirectory()), lastModifiedTime));
				}
			}
		}

		private boolean containsChartFiles() {
			return !bmsfiles.isEmpty();
		}
		
		private void processDirectory(SongDatabaseUpdaterProperty property)
				throws IOException, SQLException, ReflectiveOperationException, IllegalArgumentException, InvocationTargetException, IntrospectionException {
			Path archive = SongArchives.archivePath(path);
			final List<SongData> records;
			if (archive != null) {
				String archiveName = archive.startsWith(root) ? root.relativize(archive).toString() : archive.toString();
				// Include old nested records using an indexed, case-sensitive prefix range.
				// '"' immediately follows the virtual-path marker '!' in binary order.
				records = qr.query(property.conn, "SELECT path, date, preview, content FROM song WHERE path >= ? AND path < ?", songhandler,
						archiveName + "!", archiveName + "\"");
			} else {
				records = qr.query(property.conn, "SELECT path, date, preview, content FROM song WHERE folder = ?", songhandler,
						SongUtils.crc32(path.toString(), bmsroot, root.toString()));
			}
			final List<FolderData> folders = qr.query(property.conn, "SELECT path,date FROM folder WHERE parent = ?",
					folderhandler, SongUtils.crc32(path.toString(), bmsroot, root.toString()));

			final boolean containsBMS = bmsfiles.size() > 0;
			property.count.addAndGet(this.processBMSFolder(records, property));

			final int len = folders.size();
			dirs.forEach(bf -> {
				final String s = (bf.path.startsWith(root) ? root.relativize(bf.path).toString() : bf.path.toString())
						+ File.separatorChar;
				for (int i = 0; i < len;i++) {
					final FolderData record = folders.get(i);
					if (record != null && record.getPath().equals(s)) {
//						long t = System.nanoTime();
						folders.set(i, null);
//						System.out.println(System.nanoTime() - t);
						if (record.getDate() == bf.getLastModifiedTime()) {
							bf.updateFolder = false;
						}
						break;
					}
				}
			});

			if(!containsBMS) {
				dirs.forEach(bf -> {
					try {
						bf.processDirectory(property);
					} catch (IOException | SQLException | IllegalArgumentException | ReflectiveOperationException | IntrospectionException e) {
						Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
					}					
				});
			}

			// folderテーブルの更新
			if (updateFolder) {
				final String s = (path.startsWith(root) ? root.relativize(path).toString() : path.toString())
						+ File.separatorChar;
				// System.out.println("folder更新 : " + s);
				Path parentpath = path.getParent();
				if(parentpath == null) {
					parentpath = path.toAbsolutePath().getParent();
				}
				FolderData folder = new FolderData();
				folder.setTitle(title);
				folder.setPath(s);
				folder.setParent(SongUtils.crc32(parentpath.toString() , bmsroot, root.toString()));
				folder.setDate((int) getLastModifiedTime());
				folder.setAdddate((int) property.updatetime);
				
				property.addFolder(folder);
			}
			// ディレクトリ内に存在しないフォルダレコードを削除
			for (FolderData folder : folders) {
				if (folder == null) {
					continue;
				}
				try {
					// System.out.println("Song Database : folder deleted - " +
					// record.getPath());
					qr.update(property.conn, "DELETE FROM folder WHERE path LIKE ?", folder.getPath() + "%");
					qr.update(property.conn, "DELETE FROM song WHERE path LIKE ?", folder.getPath() + "%");
				} catch (SQLException e) {
					Logger.getGlobal().severe("ディレクトリ内に存在しないフォルダレコード削除の例外:" + e.getMessage());
				}
			}
		}
		
		private int processBMSFolder(List<SongData> records, SongDatabaseUpdaterProperty property) {
			record DecodedSong(UpdateTarget target, BMSModel model, SongData song, ResourceCheck check) {}

			final FolderLookup[] sharedLookup = new FolderLookup[1];
			List<UpdateTarget> targets = new ArrayList<>();
			// Unchanged charts whose resources must be checked again.
			List<UpdateTarget> fullRechecks = new ArrayList<>();
			List<UpdateTarget> storedRechecks = new ArrayList<>();
			final int len = records.size();
			for (ChartFile chart : bmsfiles) {
				Path chartPath = chart.path();
				long lastModifiedTime = chart.lastModifiedTime();
				boolean update = true;
				int previousContent = -1;
				final String pathname = (chartPath.startsWith(root) ? root.relativize(chartPath).toString() : chartPath.toString());
				for (int i = 0;i < len;i++) {
					final SongData record = records.get(i);
					if (record != null && record.getPath().equals(pathname)) {
						records.set(i, null);
						previousContent = record.getContent();
						if (record.getDate() == lastModifiedTime) {
							update = false;
							final UpdateTarget unchanged = new UpdateTarget(chartPath, pathname, lastModifiedTime, previousContent);
							if (updateFolder) {
								// Files were added, removed or renamed in this folder.
								fullRechecks.add(unchanged);
							} else if ((record.getContent() & (SongData.CONTENT_MISSING_RESOURCE
									| SongData.CONTENT_MISSING_IMAGE)) != 0) {
								// Missing files may have been added to a subfolder.
								storedRechecks.add(unchanged);
							}

							String oldpp = record.getPreview() == null ? "" : record.getPreview();
							String newpp = resolvePreview(chartPath, oldpp);
							if (!oldpp.equals(newpp)) {
								try {
									qr.update(property.conn, "UPDATE song SET preview=? WHERE path=?", newpp, pathname);
								} catch (SQLException e) {
									Logger.getGlobal().warning("Error while updating preview at " + pathname + ": " + e.getMessage());
								}
							}
						}
						break;
					}
				}
				if (!update) {
					continue;
				}
				targets.add(new UpdateTarget(chartPath, pathname, lastModifiedTime, previousContent));
			}

			List<DecodedSong> decodedSongs = targets.parallelStream().map(target -> {
				BMSModel model = decode(target.path(), target.pathname());
				if (model == null) {
					return new DecodedSong(target, null, null, null);
				}
				try {
					return new DecodedSong(target, model, new SongData(model, txt, false),
							checkResources(model, target.path(), sharedLookup, target.pathname()));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Error while reading chart metadata at " + target.pathname() + ": " + e.getMessage());
					return new DecodedSong(target, model, null, null);
				}
			}).collect(Collectors.toList());

			int count = 0;
			for (DecodedSong decoded : decodedSongs) {
				BMSModel model = decoded.model();
				if (model == null || decoded.song() == null) {
					continue;
				}
				final SongData sd = decoded.song();
				if (sd.getNotes() != 0 || model.getWavList().length != 0) {
					if (sd.getDifficulty() == 0) {
						final String fulltitle = (sd.getTitle() + sd.getSubtitle()).toLowerCase();
						final String diffname = (sd.getSubtitle()).toLowerCase();
						if (diffname.contains("beginner")) {
							sd.setDifficulty(1);
						} else if (diffname.contains("normal")) {
							sd.setDifficulty(2);
						} else if (diffname.contains("hyper")) {
							sd.setDifficulty(3);
						} else if (diffname.contains("another")) {
							sd.setDifficulty(4);
						} else if (diffname.contains("insane") || diffname.contains("leggendaria")) {
							sd.setDifficulty(5);
						} else {
							if (fulltitle.contains("beginner")) {
								sd.setDifficulty(1);
							} else if (fulltitle.contains("normal")) {
								sd.setDifficulty(2);
							} else if (fulltitle.contains("hyper")) {
								sd.setDifficulty(3);
							} else if (fulltitle.contains("another")) {
								sd.setDifficulty(4);
							} else if (fulltitle.contains("insane") || fulltitle.contains("leggendaria")) {
								sd.setDifficulty(5);
							} else {
								if (sd.getNotes() < 250) {
									sd.setDifficulty(1);
								} else if (sd.getNotes() < 600) {
									sd.setDifficulty(2);
								} else if (sd.getNotes() < 1000) {
									sd.setDifficulty(3);
								} else if (sd.getNotes() < 2000) {
									sd.setDifficulty(4);
								} else {
									sd.setDifficulty(5);
								}
							}
						}
					}
					sd.setPreview(resolvePreview(decoded.target().path(), sd.getPreview()));
					final String tag = property.tags.get(sd.getSha256());
					final Integer favorite = property.favorites.get(sd.getSha256());
					
					for(SongDatabaseAccessorPlugin plugin : plugins) {
						plugin.update(model, sd);
					}

					sd.setTag(tag != null ? tag : "");
					sd.setPath(decoded.target().pathname());
					sd.setFolder(SongUtils.crc32(decoded.target().path().getParent().toString(), bmsroot, root.toString()));
					sd.setParent(SongUtils.crc32(decoded.target().path().getParent().getParent().toString(), bmsroot, root.toString()));
					sd.setDate((int) decoded.target().lastModifiedTime());
					sd.setFavorite(favorite != null ? favorite.intValue() : 0);
					sd.setAdddate((int) property.updatetime);
					final ResourceCheck check = decoded.check();
					if (check != null) {
						sd.setContent(check.applyContent(sd.getContent()));
						try {
							property.writeResource(decoded.target().pathname(), check,
									decoded.target().previousContent());
						} catch (SQLException e) {
							Logger.getGlobal().warning("リソースチェック結果の書き込み失敗 : " + decoded.target().pathname()
									+ " : " + e.getMessage());
						}
					}
					try {
						property.addSong(sd);
					} catch (SQLException e) {
						e.printStackTrace();
					}
					if(property.info != null) {
						property.info.update(model);
					}
					count++;
				} else {
					try {
						qr.update(property.conn, "DELETE FROM song WHERE path = ?", decoded.target().pathname());
					} catch (SQLException e) {
						e.printStackTrace();
					}
				}
			}
			// ディレクトリ内のファイルに存在しないレコードを削除
			for (SongData record : records) {
				if (record == null) {
					continue;
				}
				try {
					qr.update(property.conn, "DELETE FROM song WHERE path = ?", record.getPath());
				} catch (SQLException e) {
					e.printStackTrace();
				}
			}

			recheckResources(fullRechecks, storedRechecks, sharedLookup, property);
			return count;
		}

		/**
		 * Rechecks unchanged charts without rewriting their song rows (which would
		 * reset adddate). Charts recorded as missing files are re-resolved from the
		 * stored names; charts in a changed folder are decoded again.
		 */
		private void recheckResources(List<UpdateTarget> fullTargets, List<UpdateTarget> storedTargets,
				FolderLookup[] sharedLookup, SongDatabaseUpdaterProperty property) {
			record Recheck(UpdateTarget target, ResourceCheck check) {}
			List<UpdateTarget> full = new ArrayList<>(fullTargets);
			for (UpdateTarget target : storedTargets) {
				try {
					final ResourceCheck stored = getResourceCheck(qr, property.conn, target.pathname());
					if (stored == null) {
						full.add(target);
						continue;
					}
					final ResourceCheck check = stored.recheck(resourceLookup(target.path(), sharedLookup));
					property.updateResource(target.pathname(), check, target.previousContent());
				} catch (SQLException | IOException | RuntimeException e) {
					Logger.getGlobal().warning("リソース再チェック失敗 : " + target.pathname() + " : " + e.getMessage());
				}
			}
			List<Recheck> results = full.parallelStream().map(target -> {
				final BMSModel model = decode(target.path(), target.pathname());
				return model == null ? null
						: new Recheck(target, checkResources(model, target.path(), sharedLookup, target.pathname()));
			}).filter(r -> r != null && r.check() != null).collect(Collectors.toList());
			for (Recheck result : results) {
				final String pathname = result.target().pathname();
				try {
					property.updateResource(pathname, result.check(), result.target().previousContent());
				} catch (SQLException e) {
					Logger.getGlobal().warning("リソース再チェック結果の書き込み失敗 : " + pathname + " : " + e.getMessage());
				}
			}
		}

		private BMSModel decode(Path path, String pathname) {
			return decodeChart(path, pathname);
		}

		private long getLastModifiedTime() {
			if (lastModifiedTime >= 0) {
				return lastModifiedTime;
			}
			try {
				return Files.getLastModifiedTime(path).toMillis() / 1000;
			} catch (IOException e) {
				return -1;
			}
		}

		private String resolvePreview(Path chartPath, String preview) {
			if (preview == null || preview.isEmpty()) {
				return previewpath != null ? previewpath : "";
			}
			if (previewExists(chartPath, preview)) {
				return preview;
			}

			int separator = Math.max(preview.lastIndexOf('/'), preview.lastIndexOf('\\'));
			int extension = preview.lastIndexOf('.');
			if (extension <= separator) {
				return preview;
			}
			String baseName = preview.substring(0, extension);
			for (String fallbackExtension : List.of(".ogg", ".mp3", ".flac")) {
				String fallback = baseName + fallbackExtension;
				if (previewExists(chartPath, fallback)) {
					return fallback;
				}
			}
			return preview;
		}

		private boolean previewExists(Path chartPath, String preview) {
			try {
				Path candidate = chartPath.getParent().resolve(preview).normalize();
				String archiveEntry = SongArchives.entryName(candidate);
				return archiveEntry != null ? archiveEntries.contains(archiveEntry.toLowerCase(Locale.ROOT))
						: Files.isRegularFile(candidate);
			} catch (InvalidPathException e) {
				return false;
			}
		}

		private boolean isPreviewFile(String filename) {
			return (filename.startsWith("preview") || filename.startsWith("_preview")) && (filename.endsWith(".wav")
					|| filename.endsWith(".ogg")
					|| filename.endsWith(".mp3")
					|| filename.endsWith(".flac"));
		}

		private boolean isChartFile(String filename) {
			return filename.endsWith(".bms")
					|| filename.endsWith(".bme")
					|| filename.endsWith(".bml")
					|| filename.endsWith(".pms")
					|| filename.endsWith(".bmson");
		}
	}

	private record ChartFile(Path path, long lastModifiedTime) {}
	
	private static class SongDatabaseUpdaterProperty implements AutoCloseable {
		private static final int BATCH_SIZE = 500;

		private final Map<String, String> tags = new HashMap<String, String>();
		private final Map<String, Integer> favorites = new HashMap<String, Integer>();
		private final SongInformationAccessor info;
		private final long updatetime;
		private final AtomicInteger count = new AtomicInteger();
		private final QueryRunner resourceRunner = new QueryRunner();
		private Connection conn;
		private PreparedStatement folderInsertStatement;
		private PreparedStatement songInsertStatement;
		private int folderBatchCount;
		private int songBatchCount;
		
		public SongDatabaseUpdaterProperty(long updatetime, SongInformationAccessor info) {
			this.updatetime = updatetime;
			this.info = info;
		}

		private void prepareStatements() throws SQLException {
			folderInsertStatement = conn.prepareStatement("INSERT OR REPLACE INTO folder "
					+ "(title,subtitle,command,path,banner,parent,type,date,adddate,max) "
					+ "VALUES(?,?,?,?,?,?,?,?,?,?)");
			songInsertStatement = conn.prepareStatement("INSERT OR REPLACE INTO song "
					+ "(md5,sha256,title,subtitle,genre,artist,subartist,tag,path,folder,stagefile,banner,backbmp,preview,parent,"
					+ "level,difficulty,maxbpm,minbpm,length,mode,judge,feature,content,date,favorite,adddate,notes,charthash) "
					+ "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)");
		}

		private void addFolder(FolderData folder) throws SQLException {
			folderInsertStatement.setString(1, folder.getTitle());
			folderInsertStatement.setString(2, folder.getSubtitle());
			folderInsertStatement.setString(3, folder.getCommand());
			folderInsertStatement.setString(4, folder.getPath());
			folderInsertStatement.setString(5, folder.getBanner());
			folderInsertStatement.setString(6, folder.getParent());
			folderInsertStatement.setInt(7, folder.getType());
			folderInsertStatement.setInt(8, folder.getDate());
			folderInsertStatement.setInt(9, folder.getAdddate());
			folderInsertStatement.setInt(10, folder.getMax());
			folderInsertStatement.addBatch();
			if (++folderBatchCount >= BATCH_SIZE) {
				flushFolders();
			}
		}

		private void addSong(SongData song) throws SQLException {
			songInsertStatement.setString(1, song.getMd5());
			songInsertStatement.setString(2, song.getSha256());
			songInsertStatement.setString(3, song.getTitle());
			songInsertStatement.setString(4, song.getSubtitle());
			songInsertStatement.setString(5, song.getGenre());
			songInsertStatement.setString(6, song.getArtist());
			songInsertStatement.setString(7, song.getSubartist());
			songInsertStatement.setString(8, song.getTag());
			songInsertStatement.setString(9, song.getPath());
			songInsertStatement.setString(10, song.getFolder());
			songInsertStatement.setString(11, song.getStagefile());
			songInsertStatement.setString(12, song.getBanner());
			songInsertStatement.setString(13, song.getBackbmp());
			songInsertStatement.setString(14, song.getPreview());
			songInsertStatement.setString(15, song.getParent());
			songInsertStatement.setInt(16, song.getLevel());
			songInsertStatement.setInt(17, song.getDifficulty());
			songInsertStatement.setInt(18, song.getMaxbpm());
			songInsertStatement.setInt(19, song.getMinbpm());
			songInsertStatement.setInt(20, song.getLength());
			songInsertStatement.setInt(21, song.getMode());
			songInsertStatement.setInt(22, song.getJudge());
			songInsertStatement.setInt(23, song.getFeature());
			songInsertStatement.setInt(24, song.getContent());
			songInsertStatement.setInt(25, song.getDate());
			songInsertStatement.setInt(26, song.getFavorite());
			songInsertStatement.setInt(27, song.getAdddate());
			songInsertStatement.setInt(28, song.getNotes());
			songInsertStatement.setString(29, song.getCharthash());
			songInsertStatement.addBatch();
			if (++songBatchCount >= BATCH_SIZE) {
				flushSongs();
			}
		}

		/**
		 * Writes the details row of a freshly checked chart. Rows of charts that
		 * had no missing files before are absent, so complete results only delete
		 * when something was recorded.
		 */
		private void writeResource(String path, ResourceCheck check, int previousContent) throws SQLException {
			final boolean hadRow = previousContent >= 0 && (previousContent
					& (SongData.CONTENT_MISSING_RESOURCE | SongData.CONTENT_MISSING_IMAGE)) != 0;
			if (!check.isComplete() || hadRow) {
				writeResourceCheck(resourceRunner, conn, path, check, updatetime);
			}
		}

		/** Stores a recheck of an unchanged chart: details row and content flags. */
		private void updateResource(String path, ResourceCheck check, int previousContent) throws SQLException {
			writeResource(path, check, previousContent);
			final int bits = check.applyContent(0);
			if (previousContent < 0 || (previousContent & RESOURCE_CONTENT_MASK) != bits) {
				resourceRunner.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?",
						~RESOURCE_CONTENT_MASK, bits, path);
			}
		}

		private void flush() throws SQLException {
			flushFolders();
			flushSongs();
		}

		private void flushFolders() throws SQLException {
			if (folderBatchCount > 0) {
				folderInsertStatement.executeBatch();
				folderBatchCount = 0;
			}
		}

		private void flushSongs() throws SQLException {
			if (songBatchCount > 0) {
				songInsertStatement.executeBatch();
				songBatchCount = 0;
			}
		}

		@Override
		public void close() throws SQLException {
			SQLException failure = null;
			try {
				if (folderInsertStatement != null) {
					folderInsertStatement.close();
				}
			} catch (SQLException e) {
				failure = e;
			}
			try {
				if (songInsertStatement != null) {
					songInsertStatement.close();
				}
			} catch (SQLException e) {
				if (failure != null) {
					failure.addSuppressed(e);
				} else {
					failure = e;
				}
			}
			if (failure != null) {
				throw failure;
			}
		}
	}
	
	public static interface SongDatabaseAccessorPlugin {
		
		public void update(BMSModel model, SongData song);
	}
}

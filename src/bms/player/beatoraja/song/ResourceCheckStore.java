package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

import javax.sql.DataSource;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.ColumnListHandler;
import org.apache.commons.dbutils.handlers.ScalarHandler;

import bms.model.*;
import bms.player.beatoraja.song.archive.SongArchives;

/**
 * 譜面の音源と画像がそろっているかの確認と、その結果の読み書き。
 *
 * Checks whether the sound and image files of charts exist, and reads and writes the results.
 */
final class ResourceCheckStore {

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

	private final DataSource ds;

	private final QueryRunner qr;

	ResourceCheckStore(DataSource ds, QueryRunner qr) {
		this.ds = ds;
		this.qr = qr;
	}

	ResourceCheck get(String path) {
		try {
			return qr.query("SELECT " + RESOURCE_COLUMNS + " FROM song_resource WHERE path = ?", resourcehandler, path);
		} catch (SQLException e) {
			Logger.getGlobal().warning("リソースチェック結果の読み込み失敗 : " + e.getMessage());
			return null;
		}
	}

	static ResourceCheck get(QueryRunner qr, Connection conn, String path) throws SQLException {
		return qr.query(conn, "SELECT " + RESOURCE_COLUMNS + " FROM song_resource WHERE path = ?", resourcehandler, path);
	}

	void set(String path, ResourceCheck check) {
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			write(qr, conn, path, check, Calendar.getInstance().getTimeInMillis() / 1000);
			qr.update(conn, "UPDATE song SET content = (content & ?) | ? WHERE path = ?", ~RESOURCE_CONTENT_MASK,
					check.applyContent(0), path);
			conn.commit();
		} catch (SQLException e) {
			Logger.getGlobal().warning("リソースチェック結果の書き込み失敗 : " + e.getMessage());
		}
	}

	static void write(QueryRunner qr, Connection conn, String path, ResourceCheck check, long time)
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
	static void finishUpdate(QueryRunner qr, Connection conn) throws SQLException {
		qr.update(conn, "DELETE FROM song_resource WHERE path NOT IN (SELECT path FROM song)");
		final Number missing = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) != 0",
				new ScalarHandler<Number>(), SongData.CONTENT_MISSING_RESOURCE);
		final Number unchecked = qr.query(conn, "SELECT COUNT(*) FROM song WHERE (content & ?) = 0",
				new ScalarHandler<Number>(), SongData.CONTENT_RESOURCE_CHECKED);
		Logger.getGlobal().info("リソース不足の譜面 : " + (missing != null ? missing.intValue() : 0)
				+ " / 未チェック : " + (unchecked != null ? unchecked.intValue() : 0));
	}

	List<String> getUncheckedPaths(int limit) {
		try {
			return qr.query("SELECT path FROM song WHERE (content & ?) = 0 LIMIT ?", new ColumnListHandler<String>(1),
					SongData.CONTENT_RESOURCE_CHECKED, limit);
		} catch (SQLException e) {
			Logger.getGlobal().warning("未チェック楽曲の取得失敗 : " + e.getMessage());
			return Collections.emptyList();
		}
	}

	/** Returns false when interrupted. */
	private static boolean waitWhile(BooleanSupplier held) {
		try {
			while (held.getAsBoolean()) {
				Thread.sleep(200);
			}
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	int checkUnchecked(int limit, BooleanSupplier held) {
		final List<String> paths = getUncheckedPaths(limit);
		if (paths.isEmpty()) {
			return 0;
		}
		final long now = Calendar.getInstance().getTimeInMillis() / 1000;
		Map<String, ResourceCheck> results = new LinkedHashMap<>();
		for (String pathname : paths) {
			if (!waitWhile(held)) {
				return 0;
			}
			final Path chartPath = Paths.get(pathname);
			final BMSModel model = decodeChart(chartPath, pathname);
			ResourceCheck check = model != null ? check(model, chartPath, new FolderLookup[1], pathname) : null;
			if (check == null) {
				// Unreadable charts are marked checked so that they are not retried forever.
				check = new ResourceCheck(0, 0, 0, 0, List.of());
			}
			results.put(pathname, check);
		}
		if (!waitWhile(held)) {
			return 0;
		}
		try (Connection conn = ds.getConnection()) {
			conn.setAutoCommit(false);
			for (Map.Entry<String, ResourceCheck> entry : results.entrySet()) {
				write(qr, conn, entry.getKey(), entry.getValue(), now);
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

	int countUnchecked() {
		return countSongs("(content & ?) = 0", SongData.CONTENT_RESOURCE_CHECKED);
	}

	int countMissing() {
		return countSongs("(content & ?) != 0", SongData.CONTENT_MISSING_RESOURCE);
	}

	private int countSongs(String condition, int flags) {
		try {
			final Number count = qr.query("SELECT COUNT(*) FROM song WHERE " + condition,
					new ScalarHandler<Number>(), flags);
			return count != null ? count.intValue() : 0;
		} catch (SQLException e) {
			return 0;
		}
	}

	/**
	 * Lookup for the charts of one folder while updating. Plain folders share one
	 * listing; archive charts resolve through their song resource.
	 */
	static ResourceResolver.Lookup lookup(Path chartPath, FolderLookup[] shared) {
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

	static ResourceCheck check(BMSModel model, Path chartPath, FolderLookup[] shared, String pathname) {
		try {
			return ResourceChecker.check(model, lookup(chartPath, shared));
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().warning("リソースチェック失敗 : " + pathname + " : " + e.getMessage());
			return null;
		}
	}

	/**
	 * 同時に読む譜面ファイルの数。解析は並列に行うが、ハードディスクでは多くを同時に読むほど遅くなる。
	 *
	 * Chart files read at the same time. Decoding runs on more threads, but reading many files at once is slow on hard disks.
	 */
	private static final Semaphore READS = new Semaphore(4);

	static BMSModel decodeChart(Path path, String pathname) {
		try {
			final SongResource resource = SongResources.fromPath(path);
			final ChartInformation chart = new ChartInformation(new ChartSource() {
				@Override
				public String location() {
					return resource.displayPath();
				}

				@Override
				public java.io.InputStream openStream() throws IOException {
					READS.acquireUninterruptibly();
					try (java.io.InputStream stream = resource.openStream()) {
						return new java.io.ByteArrayInputStream(stream.readAllBytes());
					} finally {
						READS.release();
					}
				}
			}, BMSModel.LNTYPE_LONGNOTE, null);
			if (pathname.toLowerCase(Locale.ROOT).endsWith(".bmson")) {
				return new BMSONDecoder(BMSModel.LNTYPE_LONGNOTE).decode(chart);
			}
			if (SongArchives.isVirtualPath(path)) {
				return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(SongArchives.readEntry(path), false, null);
			}
			return new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(chart);
		} catch (Exception | LinkageError e) {
			Logger.getGlobal().severe("Error while decoding chart at path: " + pathname + e.getMessage());
			return null;
		}
	}
}

package bms.player.beatoraja.song;

import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import bms.player.beatoraja.song.archive.SongArchives;

/**
 * 更新の開始時に登録されていた行。フォルダごとに検索せず、更新の最初にまとめて読む。更新スレッドだけが使う。
 *
 * The rows registered when an update starts, read once instead of queried for every folder. Used by the updating
 * thread only.
 */
final class RegisteredRows {

	/** 譜面の行のうち、更新に使う列 / the columns of a chart's row an update uses */
	record Chart(String path, String folder, String parent, int date, int adddate, String preview, int content) {
	}

	/** @param listed 中を調べ終えたときの {@link SongScanner#stamp}。なければ 0 / the stamp of its last complete listing, or 0 */
	record Folder(String path, String parent, int date, int adddate, long listed) {
	}

	/** フォルダの登録パスか、アーカイブの登録パスに "!" を付けたもので引く。 / By stored folder path, or stored archive path followed by "!". */
	private final Map<String, List<Chart>> charts = new HashMap<>();
	/** 1つ上のフォルダの登録パスで引く。 / By the stored path of the containing folder. */
	private final Map<String, List<Folder>> children = new HashMap<>();
	private final Map<String, Folder> folders = new HashMap<>();
	/** アーカイブの登録パスに "!" を付けたもので引く。行が複数あれば、印のない行 / By stored archive path followed by "!"; a row without a stamp when there are several. */
	private final Map<String, Folder> archives = new HashMap<>();

	private RegisteredRows() {
	}

	/** @param prefix この文字列で始まるパスの行だけを読む。すべてなら null / reads only rows whose path starts with it, or all for null */
	static RegisteredRows load(Connection conn, String prefix) throws SQLException {
		final RegisteredRows rows = new RegisteredRows();
		// 親とフォルダの CRC は同じ値が何度も出る。 / The CRC columns repeat the same few values.
		final Map<String, String> shared = new HashMap<>();
		try (PreparedStatement statement = select(conn, "SELECT path, folder, parent, date, adddate, preview, content FROM song", prefix);
				ResultSet result = statement.executeQuery()) {
			while (result.next()) {
				final Chart chart = new Chart(result.getString(1), share(shared, result.getString(2)),
						share(shared, result.getString(3)), result.getInt(4), result.getInt(5), result.getString(6), result.getInt(7));
				if (chart.path != null) {
					final String archive = archiveKey(chart.path);
					rows.charts.computeIfAbsent(archive != null ? archive : containingFolder(chart.path), key -> new ArrayList<>(6)).add(chart);
				}
			}
		}
		try (PreparedStatement statement = select(conn, "SELECT path, parent, date, adddate, listed FROM folder", prefix);
				ResultSet result = statement.executeQuery()) {
			while (result.next()) {
				final Folder folder = new Folder(result.getString(1), share(shared, result.getString(2)), result.getInt(3),
						result.getInt(4), result.getLong(5));
				if (folder.path != null) {
					rows.folders.put(folder.path, folder);
					rows.children.computeIfAbsent(containingFolder(folder.path), key -> new ArrayList<>()).add(folder);
					final String archive = archiveKey(folder.path);
					if (archive != null) {
						rows.archives.merge(archive, folder, (a, b) -> new Folder(null, null, 0, 0, 0));
					}
				}
			}
		}
		return rows;
	}

	private static PreparedStatement select(Connection conn, String sql, String prefix) throws SQLException {
		if (prefix == null) {
			return conn.prepareStatement(sql);
		}
		final PreparedStatement statement = conn.prepareStatement(sql + " WHERE path >= ? AND path < ?");
		statement.setString(1, prefix);
		statement.setString(2, SongPaths.afterPrefix(prefix));
		return statement;
	}

	private static String share(Map<String, String> shared, String value) {
		if (value == null) {
			return null;
		}
		final String known = shared.putIfAbsent(value, value);
		return known != null ? known : value;
	}

	/** 登録パスのあるフォルダ。区切り文字で終わる。 / The folder a stored path is in, ending with a separator. */
	private static String containingFolder(String path) {
		final int end = path.endsWith(File.separator) ? path.length() - 2 : path.length() - 1;
		return path.substring(0, path.lastIndexOf(File.separatorChar, end) + 1);
	}

	/** アーカイブ内を指す登録パスなら、アーカイブの登録パスに "!" を付けたもの。 / For a stored path inside an archive, the archive's key. */
	private static String archiveKey(String path) {
		if (path.indexOf('!') < 0) {
			return null;
		}
		final Path archive = SongArchives.archivePath(Path.of(path));
		return archive != null ? archive + "!" : null;
	}

	Folder folder(String path) {
		return folders.get(path);
	}

	Folder archive(String key) {
		return archives.get(key);
	}

	List<Chart> charts(String key) {
		return charts.getOrDefault(key, List.of());
	}

	List<Folder> children(String path) {
		return children.getOrDefault(path, List.of());
	}

	/** 返した行は手放す。 / Returned rows are no longer kept. */
	List<Chart> takeCharts(String key) {
		final List<Chart> taken = charts.remove(key);
		return taken != null ? taken : List.of();
	}

	/** 返した行は手放す。 / Returned rows are no longer kept. */
	List<Folder> takeChildren(String path) {
		final List<Folder> taken = children.remove(path);
		return taken != null ? taken : List.of();
	}
}

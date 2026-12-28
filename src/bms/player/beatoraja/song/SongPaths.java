package bms.player.beatoraja.song;

import java.io.File;
import java.nio.file.FileVisitOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.EnumSet;
import java.util.Set;

/**
 * 楽曲フォルダのパスと、データベースに登録する表記。
 *
 * Paths of song folders and how they are written in the database.
 */
final class SongPaths {

	/** 登録パスの基準 / stored paths are relative to this */
	static final Path ROOT = Paths.get(".");

	/** リンク先のフォルダも読む。 / Linked folders are read too. */
	static final Set<FileVisitOption> FOLLOW_LINKS = EnumSet.of(FileVisitOption.FOLLOW_LINKS);

	private SongPaths() {
	}

	/** データベースに登録するパス / The path as stored in the database. */
	static String storedPath(Path path) {
		return (path.startsWith(ROOT) ? ROOT.relativize(path) : path).toString();
	}

	/** フォルダの登録パス。区切り文字で終わる。 / A folder's path as stored, ending with a separator. */
	static String storedFolder(Path path) {
		final String stored = storedPath(path);
		return stored.endsWith(File.separator) ? stored : stored + File.separatorChar;
	}

	/** 親フォルダのCRC。ドライブ直下など、親がないフォルダは最上位に置く。 / CRC of the parent; a folder without one, such as a drive, is at the top. */
	static String parentCrc(Path path, String[] bmsroot) {
		final Path parent = path.getParent() != null ? path.getParent() : path.toAbsolutePath().getParent();
		return parent != null ? crc(parent, bmsroot) : SongUtils.ROOT_CRC;
	}

	/** フォルダのCRC / CRC of a folder. */
	static String crc(Path path, String[] bmsroot) {
		return SongUtils.crc32(path.toString(), bmsroot, ROOT.toString());
	}

	/**
	 * prefix のフォルダの直下かどうか。CRC32 は別のフォルダと一致することがあり、複数のルートの親は同じ値になるので、パスでも確かめる。
	 *
	 * Whether a stored path is directly in a folder. Different folders can share a CRC32, and the parents of all roots do.
	 */
	static boolean isDirectChild(String path, String prefix) {
		if (path == null || !path.startsWith(prefix)) {
			return false;
		}
		final int separator = path.indexOf(File.separatorChar, prefix.length());
		return separator < 0 || separator == path.length() - 1;
	}

	/** prefix で始まるどの文字列よりも後になる、最初の文字列。索引を使う範囲検索の終わり。 / The first string after every string starting with prefix; the end of an indexed range. */
	static String afterPrefix(String prefix) {
		final int last = prefix.length() - 1;
		return prefix.substring(0, last) + (char) (prefix.charAt(last) + 1);
	}

	static boolean isHidden(Path path) {
		Path name = path.getFileName();
		return name != null && name.toString().startsWith(".");
	}

	static boolean isHiddenEntry(String entry) {
		for (String name : entry.split("[/\\\\]")) {
			if (!name.isEmpty() && !name.equals(".") && !name.equals("..") && name.startsWith(".")) {
				return true;
			}
		}
		return false;
	}
}

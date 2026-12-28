package bms.player.beatoraja.song;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

import bms.player.beatoraja.song.archive.SongArchives;

/**
 * 楽曲フォルダの探索。中のファイルをすべて調べ終えたフォルダは、その時の更新日時を覚えておき、次の差分更新では、
 * 日時が同じなら中を列挙せずに、登録済みの行から同じ結果を作る。フォルダの日時は直下の追加、削除、名前の変更で変わる。
 * 譜面とアーカイブの上書きでは変わらないので、それらの日時は毎回調べる。
 *
 * Finds song folders. The modification time of a completely listed folder is remembered; while it stays the same,
 * differential updates rebuild the folder from its rows instead of listing its files, which are mostly sounds. Adding,
 * removing or renaming something directly in a folder changes that time. Overwriting a chart or an archive does not,
 * so their own times are read every time.
 */
final class SongScanner {
	/**
	 * 調べる直前に変わったフォルダは、日時の細かさによっては次の変更を区別できないので覚えない。FAT は2秒単位。
	 *
	 * A folder changed just before it is listed is not remembered: with coarse timestamps (2 s on FAT) a change right
	 * after the listing could leave the same time.
	 */
	private static final long RECENT_MILLIS = 2500;

	private final SongUpdateTask task;
	private final String[] bmsroot;
	private final boolean archives;
	private final RegisteredRows rows;
	private boolean useRows;

	/**
	 * @param archives アーカイブ内の譜面も探すか / also look for charts in archives
	 * @param rows     登録済みの行 / the registered rows
	 */
	SongScanner(SongUpdateTask task, String[] bmsroot, boolean archives, RegisteredRows rows) {
		this.task = task;
		this.bmsroot = bmsroot;
		this.archives = archives;
		this.rows = rows;
	}

	/** 日時に、アーカイブも探したかどうかを加えた値。覚えられない日時なら 0。 / The time and whether archives were read, or 0 for no usable time. */
	private long stamp(long modifiedMillis) {
		return modifiedMillis > 0 ? modifiedMillis * 2 + (archives ? 1 : 0) : 0;
	}

	private long newStamp(long modifiedMillis, long listedMillis) {
		return listedMillis - modifiedMillis >= RECENT_MILLIS ? stamp(modifiedMillis) : 0;
	}

	/** フォルダか、アーカイブ内を指すパスを探索する。 / Scans a folder, or the archive a virtual path points into. */
	SongFolder scan(Path start) throws IOException {
		// 全更新と、フォルダを指定した更新では、すべて調べる。 / Rebuilds and updates of one chosen folder list everything.
		useRows = !task.isRebuild() && task.path() == null && !task.listsUnchangedFolders() && !losesFolderTimes(start);
		final Path archive = archives ? SongArchives.archivePath(start) : null;
		if (archive != null && Files.isRegularFile(archive)) {
			final SongFolder folder = scanArchive(archive, Files.getLastModifiedTime(archive).toMillis());
			if (!folder.containsChartFiles()) {
				throw new IOException("楽曲アーカイブに譜面がありません : " + archive);
			}
			task.addFound(folder.bmsfiles.size());
			return folder;
		}
		final BasicFileAttributes attributes = Files.readAttributes(start, BasicFileAttributes.class);
		if (!attributes.isDirectory() || SongArchives.isArchiveStorageDirectory(start)) {
			throw new IOException("楽曲フォルダを読み込めません : " + start);
		}
		return scanFolder(start, attributes, new ArrayDeque<>());
	}

	/** Windows は、FAT と exFAT のフォルダの日時を中の変更に合わせて更新しない。 / Windows does not update folder times on FAT and exFAT. */
	private static boolean losesFolderTimes(Path path) {
		if (File.separatorChar != '\\') {
			return false;
		}
		try {
			return Files.getFileStore(path).type().toUpperCase(Locale.ROOT).contains("FAT");
		} catch (IOException | RuntimeException e) {
			return true;
		}
	}

	private record Ancestor(Path path, Object key) {
	}

	private record Child(Path path, BasicFileAttributes attributes) {
	}

	private SongFolder scanFolder(Path dir, BasicFileAttributes attributes, Deque<Ancestor> ancestors) throws IOException {
		task.checkCancelled();
		final List<Child> children = new ArrayList<>();
		SongFolder folder = useRows ? fromRows(dir, attributes.lastModifiedTime().toMillis(), children) : null;
		if (folder == null) {
			checkLoop(dir, attributes, ancestors);
			children.clear();
			folder = list(dir, children);
		}
		ancestors.push(new Ancestor(dir, attributes.fileKey()));
		try {
			for (Child child : children) {
				try {
					folder.dirs.add(scanFolder(child.path, child.attributes, ancestors));
				} catch (IOException e) {
					failed(folder, child.path, e);
				}
			}
		} finally {
			ancestors.pop();
		}
		return folder;
	}

	/** リンクで上のフォルダに戻っていないか。 / Whether a link leads back to a folder above. */
	private static void checkLoop(Path dir, BasicFileAttributes attributes, Deque<Ancestor> ancestors) throws IOException {
		for (Ancestor ancestor : ancestors) {
			final Object key = attributes.fileKey();
			if (key != null && ancestor.key != null ? key.equals(ancestor.key) : Files.isSameFile(dir, ancestor.path)) {
				throw new FileSystemLoopException(dir.toString());
			}
		}
	}

	private static void failed(SongFolder parent, Path path, IOException e) {
		Logger.getGlobal().warning("楽曲ファイル探索中の例外:" + path + " : " + e);
		if (!(e instanceof NoSuchFileException) && !(e instanceof FileSystemLoopException)) {
			parent.unreadable.add(SongPaths.storedPath(path));
			parent.unreadable.add(SongPaths.storedFolder(path));
		}
		parent.incomplete = true;
	}

	/** フォルダの中を列挙する。フォルダは children に入れる。 / Lists a folder; folders in it go to children. */
	private SongFolder list(Path dir, List<Child> children) throws IOException {
		final long listed = System.currentTimeMillis();
		final SongFolder[] result = new SongFolder[1];
		final IOException[] unreadable = new IOException[1];
		// 1階層だけでも walkFileTree を使う。Windows では、列挙で得たファイルの情報を使い回せる。
		// walkFileTree even for one level: on Windows it reuses the attributes the listing returns.
		Files.walkFileTree(dir, SongPaths.FOLLOW_LINKS, 1, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
				final long modified = attributes.lastModifiedTime().toMillis();
				result[0] = new SongFolder(dir, bmsroot, modified / 1000);
				result[0].stamp = newStamp(modified, listed);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
				if (SongPaths.isHidden(file)) {
					return FileVisitResult.CONTINUE;
				}
				final SongFolder folder = result[0];
				if (attributes.isDirectory()) {
					if (!SongArchives.isArchiveStorageDirectory(file)) {
						children.add(new Child(file, attributes));
					}
				} else if (archives && SongArchives.isSupportedArchive(file)) {
					addArchive(folder, file, attributes);
				} else {
					final int charts = folder.bmsfiles.size();
					folder.addFile(file, attributes.lastModifiedTime().toMillis() / 1000);
					task.addFound(folder.bmsfiles.size() - charts);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException e) {
				if (result[0] == null) {
					unreadable[0] = e;
				} else {
					failed(result[0], file, e);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path directory, IOException e) {
				if (e != null) {
					Logger.getGlobal().warning("楽曲フォルダ探索中の例外:" + directory + " : " + e);
					result[0].partlyListed = true;
				}
				return FileVisitResult.CONTINUE;
			}
		});
		if (unreadable[0] != null) {
			throw unreadable[0];
		}
		if (result[0] == null) {
			// 調べる間にフォルダでなくなった。 / No longer a folder.
			throw new NoSuchFileException(dir.toString());
		}
		return result[0];
	}

	private void addArchive(SongFolder parent, Path file, BasicFileAttributes attributes) {
		try {
			final SongFolder archive = scanArchive(file, attributes.lastModifiedTime().toMillis());
			if (archive.containsChartFiles()) {
				parent.dirs.add(archive);
				task.addFound(archive.bmsfiles.size());
				return;
			}
		} catch (IOException e) {
			Logger.getGlobal().warning("楽曲アーカイブ読み込み失敗:" + file + " : " + e.getMessage());
		}
		// 登録されないので、上書きされたことを行からは調べられない。 / Not registered, so its rows cannot tell when it is replaced.
		parent.incomplete = true;
	}

	private SongFolder scanArchive(Path file, long modified) throws IOException {
		if (useRows) {
			final SongFolder registered = archiveFromRows(file, modified);
			if (registered != null) {
				return registered;
			}
		}
		final long listed = System.currentTimeMillis();
		final SongArchives.ArchiveContents contents = SongArchives.readContents(file);
		final SongFolder archive = new SongFolder(SongArchives.virtualRoot(file, contents.rootDirectory()), bmsroot,
				modified / 1000, file.getFileName().toString());
		archive.addArchiveFiles(file, contents);
		archive.stamp = newStamp(modified, listed);
		return archive;
	}

	/** 前に調べ終えたときから変わっていなければ、登録済みの行から作る。変わっていれば null。 / Built from the rows when unchanged since listed completely; otherwise null. */
	private SongFolder fromRows(Path dir, long modified, List<Child> children) {
		final String prefix = SongPaths.storedFolder(dir);
		final RegisteredRows.Folder row = rows.folder(prefix);
		if (row == null || row.listed() == 0 || row.listed() != stamp(modified)) {
			return null;
		}
		final SongFolder folder = new SongFolder(dir, bmsroot, modified / 1000);
		folder.fromRows = true;
		folder.stamp = row.listed();
		// ルートの追加や削除で CRC が変わったら、登録し直す。 / Adding or removing roots can change the CRC; register it again.
		final String crc = SongPaths.crc(dir, bmsroot);
		final List<BasicFileAttributes> archiveAttributes = new ArrayList<>();
		final List<Path> archiveFiles = new ArrayList<>();
		try {
			for (RegisteredRows.Chart chart : rows.charts(prefix)) {
				final Path file = dir.resolve(chart.path().substring(prefix.length()));
				final long time = Files.getLastModifiedTime(file).toMillis() / 1000;
				if (time != chart.date() || !crc.equals(chart.folder())) {
					return null;
				}
				folder.bmsfiles.add(new SongFolder.ChartFile(file, time));
			}
			// 譜面のあるフォルダより下は、そこを指定して更新した時だけ登録される。まだあるかどうかは列挙して確かめる。
			// Below a folder with charts, only updates of a chosen folder register anything; list it to see what still exists.
			if (folder.containsChartFiles()) {
				if (!rows.children(prefix).isEmpty()) {
					return null;
				}
			} else {
				for (RegisteredRows.Folder child : rows.children(prefix)) {
					final Path path = dir.resolve(child.path().substring(prefix.length()));
					final Path archive = archives ? SongArchives.archivePath(path) : null;
					final Path file = archive != null ? archive : path;
					final BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
					if (attributes.isDirectory() == (archive != null) || !crc.equals(child.parent())) {
						return null;
					}
					if (archive != null) {
						archiveFiles.add(file);
						archiveAttributes.add(attributes);
					} else {
						children.add(new Child(path, attributes));
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			// 列挙し直して確かめる。 / Listing it tells what happened.
			return null;
		}
		task.addFound(folder.bmsfiles.size());
		for (int i = 0; i < archiveFiles.size(); i++) {
			addArchive(folder, archiveFiles.get(i), archiveAttributes.get(i));
		}
		return folder;
	}

	private SongFolder archiveFromRows(Path file, long modified) {
		final String key = SongPaths.storedPath(file) + "!";
		final RegisteredRows.Folder row = rows.archive(key);
		if (row == null || row.listed() == 0 || row.listed() != stamp(modified)) {
			return null;
		}
		final SongFolder archive = new SongFolder(inArchive(file, key, row.path()), bmsroot, modified / 1000,
				file.getFileName().toString());
		archive.fromRows = true;
		archive.stamp = row.listed();
		for (RegisteredRows.Chart chart : rows.charts(key)) {
			if (chart.date() != modified / 1000) {
				return null;
			}
			archive.bmsfiles.add(new SongFolder.ChartFile(inArchive(file, key, chart.path()), chart.date()));
		}
		return archive.containsChartFiles() ? archive : null;
	}

	private static Path inArchive(Path archive, String key, String storedPath) {
		return Path.of(archive + storedPath.substring(key.length() - 1));
	}
}

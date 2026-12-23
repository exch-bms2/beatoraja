package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.logging.Logger;
import java.util.stream.Stream;

import javax.sql.DataSource;

import bms.player.beatoraja.Config.SongArchiveExtractMode;
import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor.SongDatabaseAccessorPlugin;
import bms.player.beatoraja.song.archive.SongArchives;

/**
 * song database更新用クラス。
 *
 * 読み取りと譜面の解析は書き込みトランザクションの外で行い、結果を {@link SongUpdateSession} に溜めて、
 * 短いトランザクションに分けて書く。更新中も選曲側は読み書きでき、プレイ中は書き込みだけを後回しにできる。
 * フォルダの行は中の譜面より後に書くので、どこで中断しても次の差分更新で続きが行われる。
 *
 * Reads and decodes outside any write transaction, queues the results and writes them in short transactions, so
 * the select screen stays usable and writes can be held during play. A folder row is written after its charts, so
 * an update interrupted anywhere is completed by the next differential update.
 * 
 * @author exch
 */
final class SongDatabaseUpdater {

	private final DataSource ds;
	private final SongReviewStore reviews;
	private final List<SongDatabaseAccessorPlugin> plugins;
	private final boolean scanSongArchives;
	private final SongArchiveExtractMode songArchiveExtractMode;
	private final SongUpdateTask task;
	private final String[] bmsroot;

	private final SongInformationAccessor info;

	SongDatabaseUpdater(DataSource ds, SongReviewStore reviews, List<SongDatabaseAccessorPlugin> plugins,
			boolean scanSongArchives, SongArchiveExtractMode songArchiveExtractMode, SongUpdateTask task,
			SongInformationAccessor info) {
		this.ds = ds;
		this.reviews = reviews;
		this.plugins = plugins;
		this.scanSongArchives = scanSongArchives;
		this.songArchiveExtractMode = songArchiveExtractMode;
		this.task = task;
		this.bmsroot = Stream.of(task.bmsroot()).map(root -> normalize(Paths.get(root)).toString())
				.distinct().toArray(String[]::new);
		this.info = info;
	}

	/** データベースに登録する表記に揃える。"." は絶対パスにする。 / The spelling stored in the database; "." becomes absolute. */
	private static Path normalize(Path path) {
		final Path normalized = path.normalize();
		return normalized.toString().isEmpty() ? normalized.toAbsolutePath() : normalized;
	}

	/**
	 * データベースを更新する
	 * 
	 * @return 最後まで更新したかどうか
	 */
	boolean update() {
		final List<Path> paths = task.path() == null ? Stream.of(bmsroot).map(p -> Paths.get(p)).toList()
				: List.of(normalize(Paths.get(task.path())));
		long time = System.currentTimeMillis();
		boolean completed = false;
		try (Connection conn = ds.getConnection();
				SongUpdateSession session = new SongUpdateSession(task, ds, conn, info, plugins)) {
			// 楽曲のタグ,FAVORITEの保持
			if (reviews.isEnabled()) {
				for (Map.Entry<String, SongReview> entry : reviews.getAll().entrySet()) {
					SongReview review = entry.getValue();
					if (review.getTag() != null && review.getTag().length() > 0) {
						session.tags.put(entry.getKey(), review.getTag());
					}
				}
			} else {
				for (SongData record : session.querySongs("SELECT sha256, tag, favorite FROM song")) {
					if (record.getTag() != null && record.getTag().length() > 0) {
						session.tags.put(record.getSha256(), record.getTag());
					}
					if (record.getFavorite() > 0) {
						session.favorites.put(record.getSha256(), record.getFavorite());
					}
				}
			}
			// 全更新でも先に消さない。更新中も選曲でき、登録し直さなかった行は最後に消す。
			// A rebuild does not empty the tables first: songs stay selectable, and rows not rewritten are removed at the end.
			if (!task.isRebuild()) {
				deleteOutsideRoots(session);
			}

			try {
				task.phase(SongUpdateTask.Phase.SCANNING);
				final List<SongFolder> folders = new ArrayList<>();
				int total = 0;
				for (Path p : paths) {
					try {
						if (scanSongArchives && songArchiveExtractMode == SongArchiveExtractMode.SONG_DIRECTORY) {
							migrateSongArchives(p, session);
						}
						SongFolder folder = scan(p);
						if (task.path() == null) {
							folder.updateFolder = !isRegisteredRoot(folder, session);
						}
						total += folder.countCharts();
						folders.add(folder);
					} catch (IOException e) {
						// 外付けドライブが外れている場合など。登録済みの行は残す。 / E.g. a disconnected drive; its rows are kept.
						Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
						session.keepPrefix(SongPaths.storedFolder(p));
					}
				}
				task.total(total);
				task.phase(SongUpdateTask.Phase.UPDATING);
				for (int i = 0; i < folders.size(); i++) {
					// 処理済みのツリーは手放す。 / Let go of processed trees.
					folders.set(i, null).process(session);
				}
				if (task.path() != null && !folders.isEmpty()) {
					addMissingParents(paths.get(0), session);
				}
				session.flush();
				task.phase(SongUpdateTask.Phase.FINISHING);
				if (task.isRebuild()) {
					// 読めなかったフォルダの行は、なくなったとは限らないので残す。 / Rows of unreadable folders may still be valid.
					final String outdated = " WHERE adddate IS NOT ?" + notUnder(session.keptPrefixes);
					final List<Object> param = new ArrayList<>(List.of((int) session.updatetime));
					session.keptPrefixes.forEach(prefix -> param.addAll(List.of(prefix, prefix)));
					session.add(batch -> {
						batch.update("DELETE FROM folder" + outdated, param.toArray());
						batch.update("DELETE FROM song" + outdated, param.toArray());
					});
				}
				session.add(batch -> ResourceCheckStore.finishUpdate(batch.runner, batch.conn));
				session.flush();
				completed = !session.failed;
			} catch (CancellationException e) {
				Logger.getGlobal().info("楽曲更新を中断しました");
				session.flushCancelled();
			}
		} catch (Exception e) {
			completed = false;
			Logger.getGlobal().severe("楽曲データベース更新時の例外:" + e.getMessage());
			e.printStackTrace();
		}

		long nowtime = System.currentTimeMillis();
		final int count = task.progress().updated();
		Logger.getGlobal().info((completed ? "楽曲更新完了" : "楽曲更新終了(未完了)") + " : Time - " + (nowtime - time)
				+ " 更新譜面数 - " + count + " 1曲あたりの時間 - " + (count > 0 ? (nowtime - time) / count : "不明"));
		return completed;
	}

	/**
	 * ルートディレクトリに含まれないフォルダの削除。登録時と同じ表記の、区切り文字までを含むルートで比べる。
	 * LIKE では "bms" が "bms2" にも一致し、表記が違うと登録済みの曲がすべて消える。
	 *
	 * Compares with the roots as stored, including the separator: with LIKE, "bms" also matches "bms2", and a root
	 * spelled differently from the stored paths would delete every song below it.
	 */
	private void deleteOutsideRoots(SongUpdateSession session) {
		final List<String> prefixes = Stream.of(bmsroot).map(root -> SongPaths.storedFolder(Paths.get(root))).toList();
		final Object[] param = prefixes.stream().flatMap(prefix -> Stream.of(prefix, prefix)).toArray();
		final String outside = notUnder(prefixes);
		session.add(batch -> {
			batch.update("DELETE FROM folder WHERE path NOT LIKE 'LR2files%' AND path NOT LIKE '%.lr2folder'" + outside,
					param);
			batch.update("DELETE FROM song WHERE path IS NOT NULL" + outside, param);
		});
	}

	/** どの接頭辞でも始まらないという条件。1つにつき同じ値を2つ渡す。 / Matches paths under none of the prefixes; takes each prefix twice. */
	private static String notUnder(Collection<String> prefixes) {
		return " AND substr(path, 1, length(?)) <> ?".repeat(prefixes.size());
	}

	/** 全更新で、変更のないルート直下の譜面を毎回解析し直さないための確認。 / Avoids decoding charts directly in an unchanged root on every update. */
	private boolean isRegisteredRoot(SongFolder folder, SongUpdateSession session) {
		try {
			return session.queryFolders("SELECT date, adddate, parent FROM folder WHERE path = ?",
					SongPaths.storedFolder(folder.path)).stream().anyMatch(record -> record.getDate() == folder.getLastModifiedTime()
							&& session.isCurrent(record.getAdddate())
							&& SongPaths.parentCrc(folder.path, bmsroot).equals(record.getParent()));
		} catch (SQLException e) {
			return false;
		}
	}

	/**
	 * 1フォルダだけの更新で、ルートまでの未登録の親フォルダを足す。ないと、選曲画面でルートからたどれない。
	 * 日付は入れず、次の全体の更新で登録し直す。
	 *
	 * Adds missing folders between an updated folder and its root; without them the select screen cannot reach it.
	 * They carry no date, so the next full update registers them properly.
	 */
	private void addMissingParents(Path path, SongUpdateSession session) throws SQLException {
		for (Path parent = path.getParent(); parent != null; parent = parent.getParent()) {
			final Path folderPath = parent;
			if (Stream.of(bmsroot).noneMatch(folderPath::startsWith)) {
				return;
			}
			if (session.queryFolders("SELECT path FROM folder WHERE path = ?", SongPaths.storedFolder(folderPath)).isEmpty()) {
				final FolderData folder = new FolderData();
				folder.setTitle((folderPath.getFileName() != null ? folderPath.getFileName() : folderPath).toString());
				folder.setPath(SongPaths.storedFolder(folderPath));
				folder.setParent(SongPaths.parentCrc(folderPath, bmsroot));
				folder.setDate(-1);
				folder.setAdddate((int) session.updatetime);
				session.addFolder(folder);
			}
		}
	}

	/** フォルダか、アーカイブ内を指すパスを探索する。 / Scans a folder, or the archive a virtual path points into. */
	private SongFolder scan(Path start) throws IOException {
		final Path archive = scanSongArchives ? SongArchives.archivePath(start) : null;
		if (archive == null || !Files.isRegularFile(archive)) {
			return scanDirectory(start);
		}
		final SongFolder folder = scanArchive(archive, Files.getLastModifiedTime(archive).toMillis() / 1000);
		if (!folder.containsChartFiles()) {
			throw new IOException("楽曲アーカイブに譜面がありません : " + archive);
		}
		task.addFound(folder.bmsfiles.size());
		return folder;
	}

	private SongFolder scanArchive(Path file, long lastModifiedTime) throws IOException {
		SongArchives.ArchiveContents contents = SongArchives.readContents(file);
		SongFolder archive = createArchiveFolder(file, bmsroot, lastModifiedTime, contents.rootDirectory());
		archive.addArchiveFiles(file, contents);
		return archive;
	}

	private SongFolder scanDirectory(Path start) throws IOException {
		Map<Path, SongFolder> folders = new LinkedHashMap<>();
		Files.walkFileTree(start, SongPaths.FOLLOW_LINKS, Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
				task.checkCancelled();
				if (!dir.equals(start) && SongPaths.isHidden(dir)) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				if (SongArchives.isArchiveStorageDirectory(dir)) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				SongFolder folder = new SongFolder(dir, bmsroot, attrs.lastModifiedTime().toMillis() / 1000);
				folders.put(dir, folder);

				Path parent = dir.getParent();
				SongFolder parentFolder = parent != null ? folders.get(parent) : null;
				if (parentFolder != null) {
					parentFolder.dirs.add(folder);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				if (SongPaths.isHidden(file)) {
					return FileVisitResult.CONTINUE;
				}
				SongFolder parent = folders.get(file.getParent());
				if (parent != null) {
					final int charts = parent.bmsfiles.size();
					if (scanSongArchives && SongArchives.isSupportedArchive(file)) {
						try {
							SongFolder archive = scanArchive(file, attrs.lastModifiedTime().toMillis() / 1000);
							if (archive.containsChartFiles()) {
								parent.dirs.add(archive);
								task.addFound(archive.bmsfiles.size());
							}
						} catch (IOException e) {
							Logger.getGlobal().warning("楽曲アーカイブ読み込み失敗:" + file + " : " + e.getMessage());
						}
					} else {
						parent.addFile(file, attrs.lastModifiedTime().toMillis() / 1000);
					}
					task.addFound(parent.bmsfiles.size() - charts);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException e) {
				Logger.getGlobal().warning("楽曲ファイル探索中の例外:" + file + " : " + e);
				final SongFolder parent = folders.get(file.getParent());
				if (parent != null && !(e instanceof NoSuchFileException) && !(e instanceof FileSystemLoopException)) {
					parent.unreadable.add(SongPaths.storedPath(file));
					parent.unreadable.add(SongPaths.storedFolder(file));
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException e) {
				if (e != null) {
					Logger.getGlobal().warning("楽曲フォルダ探索中の例外:" + dir + " : " + e);
					folders.get(dir).partlyListed = true;
				}
				return FileVisitResult.CONTINUE;
			}
		});

		SongFolder rootFolder = folders.get(start);
		if (rootFolder == null) {
			throw new IOException("楽曲フォルダを読み込めません : " + start);
		}
		return rootFolder;
	}

	private void migrateSongArchives(Path start, SongUpdateSession session) throws IOException {
		List<Path> archives = new ArrayList<>();
		Files.walkFileTree(start, SongPaths.FOLLOW_LINKS, Integer.MAX_VALUE, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
				task.checkCancelled();
				if (!directory.equals(start) && SongPaths.isHidden(directory)) {
					return FileVisitResult.SKIP_SUBTREE;
				}
				return SongArchives.isArchiveStorageDirectory(directory) ? FileVisitResult.SKIP_SUBTREE
						: FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
				if (SongPaths.isHidden(file)) {
					return FileVisitResult.CONTINUE;
				}
				if (SongArchives.isSupportedArchive(file)) {
					archives.add(file);
				}
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFileFailed(Path file, IOException e) {
				// 続く探索で記録する。 / Logged by the scan that follows.
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException e) {
				return FileVisitResult.CONTINUE;
			}
		});

		for (Path archive : archives) {
			// 展開は大量のファイルを書くので、プレイ中は行わない。 / Extraction writes many files; not during play.
			task.awaitWritable();
			try {
				Path normalizedArchive = archive.toAbsolutePath().normalize();
				Path destination = SongArchives.expandToSongDirectory(normalizedArchive);
				deleteArchiveRecords(session, normalizedArchive);
				Logger.getGlobal().info("楽曲アーカイブを展開しました : " + archive + " -> " + destination);
			} catch (IOException e) {
				Logger.getGlobal().warning("楽曲アーカイブ展開失敗:" + archive + " : " + e.getMessage());
			}
		}
	}

	private void deleteArchiveRecords(SongUpdateSession session, Path archive) {
		String pathPrefix = escapeLike(archive.toString()) + "!%";
		session.add(batch -> {
			batch.update("DELETE FROM song WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
			batch.update("DELETE FROM folder WHERE path LIKE ? ESCAPE '\\'", pathPrefix);
		});
	}

	private String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}

	private SongFolder createArchiveFolder(Path archive, String[] bmsroot, long lastModifiedTime, String rootDirectory) {
		return new SongFolder(SongArchives.virtualRoot(archive, rootDirectory), bmsroot, lastModifiedTime,
				archive.getFileName().toString());
	}
}

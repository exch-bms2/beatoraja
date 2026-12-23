package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.logging.Logger;

import bms.model.BMSModel;
import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor.SongDatabaseAccessorPlugin;
import bms.player.beatoraja.song.archive.SongArchives;

/**
 * 楽曲フォルダ1つ(アーカイブを含む)。中のファイルの一覧と、データベースの行への反映。
 *
 * One song folder or archive: the files found in it, and bringing its database rows up to date.
 */
final class SongFolder {
	
	record ChartFile(Path path, long lastModifiedTime) {}

	/** A chart to (re)process; previousContent is -1 for a chart new to the database. */
	private record UpdateTarget(Path path, String pathname, long lastModifiedTime, int previousContent) {
	}

	final Path path;
	boolean updateFolder = true;
	/** 読めなかった直下のファイルとフォルダの登録パス。なくなったとは限らないので行を消さない。 / Stored paths of unreadable children; their rows are kept. */
	final Set<String> unreadable = new HashSet<>();
	/** 一覧の途中で失敗した。何がなくなったか分からないので行を消さない。 / Listing failed midway, so nothing is known to be gone. */
	boolean partlyListed;
	private boolean txt = false;
	final List<ChartFile> bmsfiles = new ArrayList<ChartFile>();
	final List<SongFolder> dirs = new ArrayList<SongFolder>();
	private final Set<String> archiveEntries = new HashSet<>();
	private String previewpath = null;
	private final String[] bmsroot;
	private final long lastModifiedTime;
	private final String title;

	SongFolder(Path path, String[] bmsroot, long lastModifiedTime) {
		this(path, bmsroot, lastModifiedTime, (path.getFileName() != null ? path.getFileName() : path).toString());
	}

	SongFolder(Path path, String[] bmsroot, long lastModifiedTime, String title) {
		this.path = path;
		this.bmsroot = bmsroot;
		this.lastModifiedTime = lastModifiedTime;
		this.title = title;
	}

	void addFile(Path file, long lastModifiedTime) {
		if (SongPaths.isHidden(file)) {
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

	void addArchiveFiles(Path archive, SongArchives.ArchiveContents contents) {
		for (String entry : contents.entries()) {
			if (SongPaths.isHiddenEntry(entry)) {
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

	boolean containsChartFiles() {
		return !bmsfiles.isEmpty();
	}
	
	/** 確認の対象になる譜面数。譜面のあるフォルダより下は対象外。 / Charts to check; nothing below a folder with charts is. */
	int countCharts() {
		return containsChartFiles() ? bmsfiles.size() : dirs.stream().mapToInt(SongFolder::countCharts).sum();
	}

	/** 1つのフォルダの失敗で更新全体を止めない。 / A failure in one folder does not stop the update. */
	void process(SongUpdateSession session) {
		if (!session.processed.add(path)) {
			// 別のルートの中にあるルート。 / A root inside another root.
			session.task.addProcessed(countCharts());
			return;
		}
		try {
			processDirectory(session);
		} catch (CancellationException e) {
			throw e;
		} catch (SQLException | RuntimeException e) {
			Logger.getGlobal().log(java.util.logging.Level.SEVERE, "楽曲データベース更新時の例外:" + path, e);
			session.failed = true;
			session.keepPrefix(SongPaths.storedFolder(path));
		}
	}

	private void processDirectory(SongUpdateSession session) throws SQLException {
		session.task.checkCancelled();
		final String prefix = SongPaths.storedFolder(path);
		unreadable.forEach(session::keepPrefix);
		if (partlyListed) {
			session.keepPrefix(prefix);
		}
		Path archive = SongArchives.archivePath(path);
		final List<SongData> records;
		if (archive != null) {
			String archiveName = archive.startsWith(SongPaths.ROOT) ? SongPaths.ROOT.relativize(archive).toString() : archive.toString();
			// Include old nested records using an indexed, case-sensitive prefix range.
			// '"' immediately follows the virtual-path marker '!' in binary order.
			records = session.querySongs("SELECT path, parent, date, adddate, preview, content FROM song WHERE path >= ? AND path < ?",
					archiveName + "!", archiveName + "\"");
		} else {
			records = session.querySongs("SELECT path, parent, date, adddate, preview, content FROM song WHERE folder = ?",
					SongPaths.crc(path, bmsroot));
			records.removeIf(record -> !SongPaths.isDirectChild(record.getPath(), prefix));
		}
		final List<FolderData> folders = session.queryFolders("SELECT path,date,adddate FROM folder WHERE parent = ?", SongPaths.crc(path, bmsroot));
		folders.removeIf(folder -> !SongPaths.isDirectChild(folder.getPath(), prefix));

		final boolean containsBMS = bmsfiles.size() > 0;
		session.task.addUpdated(this.processBMSFolder(records, session));
		session.task.addProcessed(bmsfiles.size());

		final int len = folders.size();
		dirs.forEach(bf -> {
			final String s = SongPaths.storedFolder(bf.path);
			for (int i = 0; i < len;i++) {
				final FolderData record = folders.get(i);
				if (record != null && record.getPath().equals(s)) {
//						long t = System.nanoTime();
					folders.set(i, null);
//						System.out.println(System.nanoTime() - t);
					if (record.getDate() == bf.getLastModifiedTime() && session.isCurrent(record.getAdddate())) {
						bf.updateFolder = false;
					}
					break;
				}
			}
		});

		if(!containsBMS) {
			dirs.forEach(bf -> bf.process(session));
		}

		// folderテーブルの更新
		if (updateFolder) {
			FolderData folder = new FolderData();
			folder.setTitle(title);
			folder.setPath(prefix);
			folder.setParent(SongPaths.parentCrc(path, bmsroot));
			folder.setDate((int) getLastModifiedTime());
			folder.setAdddate((int) session.updatetime);
			
			session.addFolder(folder);
		}
		// ディレクトリ内に存在しないフォルダレコードを削除
		for (FolderData folder : folders) {
			if (folder == null || partlyListed || unreadable.contains(folder.getPath())) {
				continue;
			}
			session.add(batch -> {
				batch.deletePrefix("folder", folder.getPath());
				batch.deletePrefix("song", folder.getPath());
			});
		}
		try {
			session.flushIfFull();
		} catch (SQLException e) {
			// 溜めたまま次の機会に書く。最後まで書けなければ更新の失敗になる。 / Stays queued for the next flush; the last one reports failure.
			Logger.getGlobal().warning("楽曲データベースの書き込みを後で再試行します : " + e.getMessage());
		}
	}
	
	private int processBMSFolder(List<SongData> records, SongUpdateSession session) {
		record DecodedSong(UpdateTarget target, BMSModel model, SongData song, ResourceCheck check,
				SongInformation information) {}

		final FolderLookup[] sharedLookup = new FolderLookup[1];
		List<UpdateTarget> targets = new ArrayList<>();
		// Unchanged charts whose resources must be checked again.
		List<UpdateTarget> fullRechecks = new ArrayList<>();
		List<UpdateTarget> storedRechecks = new ArrayList<>();
		final int len = records.size();
		final Map<Path, String> parents = new HashMap<>();
		for (ChartFile chart : bmsfiles) {
			Path chartPath = chart.path();
			long lastModifiedTime = chart.lastModifiedTime();
			boolean update = true;
			int previousContent = -1;
			final String pathname = SongPaths.storedPath(chartPath);
			for (int i = 0;i < len;i++) {
				final SongData record = records.get(i);
				if (record != null && record.getPath().equals(pathname)) {
					records.set(i, null);
					previousContent = record.getContent();
					if (record.getDate() == lastModifiedTime && session.isCurrent(record.getAdddate())) {
						update = false;
						final UpdateTarget unchanged = new UpdateTarget(chartPath, pathname, lastModifiedTime, previousContent);
						if (session.task.isRebuild()) {
							// Already rewritten before this rebuild was interrupted.
						} else if (updateFolder) {
							// Files were added, removed or renamed in this folder.
							fullRechecks.add(unchanged);
						} else if ((record.getContent() & (SongData.CONTENT_MISSING_RESOURCE
								| SongData.CONTENT_MISSING_IMAGE)) != 0) {
							// Missing files may have been added to a subfolder.
							storedRechecks.add(unchanged);
						}

						// ルートの追加や削除で、最上位に表示するフォルダが変わる。 / Adding or removing roots changes what is at the top level.
						final String parent = parents.computeIfAbsent(chartPath.getParent(), folder -> SongPaths.parentCrc(folder, bmsroot));
						if (!parent.equals(record.getParent())) {
							session.add(batch -> batch.update("UPDATE song SET parent=? WHERE path=?", parent, pathname));
						}

						String oldpp = record.getPreview() == null ? "" : record.getPreview();
						String newpp = resolvePreview(chartPath, oldpp);
						if (!oldpp.equals(newpp)) {
							session.add(batch -> batch.update("UPDATE song SET preview=? WHERE path=?", newpp, pathname));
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

		List<DecodedSong> decodedSongs = session.mapCharts(targets, target -> {
			BMSModel model = decode(target.path(), target.pathname());
			if (model == null) {
				return new DecodedSong(target, null, null, null, null);
			}
			try {
				return new DecodedSong(target, model, new SongData(model, txt, false),
						ResourceCheckStore.check(model, target.path(), sharedLookup, target.pathname()),
						session.createInformation(model));
			} catch (RuntimeException e) {
				Logger.getGlobal().warning("Error while reading chart metadata at " + target.pathname() + ": " + e.getMessage());
				return new DecodedSong(target, model, null, null, null);
			}
		});

		int count = 0;
		for (DecodedSong decoded : decodedSongs) {
			BMSModel model = decoded.model();
			if (model == null || decoded.song() == null) {
				continue;
			}
			final SongData sd = decoded.song();
			if (sd.getNotes() != 0 || model.getWavList().length != 0) {
				if (sd.getDifficulty() == 0) {
					final String fulltitle = (sd.getTitle() + sd.getSubtitle()).toLowerCase(Locale.ROOT);
					final String diffname = (sd.getSubtitle()).toLowerCase(Locale.ROOT);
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
				final String tag = session.tags.get(sd.getSha256());
				final Integer favorite = session.favorites.get(sd.getSha256());
				
				for(SongDatabaseAccessorPlugin plugin : session.plugins) {
					plugin.update(model, sd);
				}

				sd.setTag(tag != null ? tag : "");
				sd.setPath(decoded.target().pathname());
				sd.setFolder(SongPaths.crc(decoded.target().path().getParent(), bmsroot));
				sd.setParent(SongPaths.parentCrc(decoded.target().path().getParent(), bmsroot));
				sd.setDate((int) decoded.target().lastModifiedTime());
				sd.setFavorite(favorite != null ? favorite.intValue() : 0);
				sd.setAdddate((int) session.updatetime);
				final ResourceCheck check = decoded.check();
				if (check != null) {
					sd.setContent(check.applyContent(sd.getContent()));
					session.writeResource(decoded.target().pathname(), check, decoded.target().previousContent());
				}
				session.addSong(sd, decoded.information());
				count++;
			} else {
				session.deleteSong(decoded.target().pathname());
			}
		}
		// ディレクトリ内のファイルに存在しないレコードを削除
		for (SongData record : records) {
			if (record == null || partlyListed || unreadable.contains(record.getPath())) {
				continue;
			}
			session.deleteSong(record.getPath());
		}

		recheckResources(fullRechecks, storedRechecks, sharedLookup, session);
		return count;
	}

	/**
	 * Rechecks unchanged charts without rewriting their song rows (which would
	 * reset adddate). Charts recorded as missing files are re-resolved from the
	 * stored names; charts in a changed folder are decoded again.
	 */
	private void recheckResources(List<UpdateTarget> fullTargets, List<UpdateTarget> storedTargets,
			FolderLookup[] sharedLookup, SongUpdateSession session) {
		record Recheck(UpdateTarget target, ResourceCheck check) {}
		List<UpdateTarget> full = new ArrayList<>(fullTargets);
		for (UpdateTarget target : storedTargets) {
			try {
				final ResourceCheck stored = ResourceCheckStore.get(session.reader, session.conn, target.pathname());
				if (stored == null) {
					full.add(target);
					continue;
				}
				final ResourceCheck check = ResourceChecker.recheck(stored, ResourceCheckStore.lookup(target.path(), sharedLookup));
				session.updateResource(target.pathname(), check, target.previousContent());
			} catch (SQLException | IOException | RuntimeException e) {
				Logger.getGlobal().warning("リソース再チェック失敗 : " + target.pathname() + " : " + e.getMessage());
			}
		}
		List<Recheck> results = session.mapCharts(full, target -> {
			final BMSModel model = decode(target.path(), target.pathname());
			return model == null ? null
					: new Recheck(target, ResourceCheckStore.check(model, target.path(), sharedLookup, target.pathname()));
		});
		for (Recheck result : results) {
			if (result != null && result.check() != null) {
				session.updateResource(result.target().pathname(), result.check(), result.target().previousContent());
			}
		}
	}

	private BMSModel decode(Path path, String pathname) {
		return ResourceCheckStore.decodeChart(path, pathname);
	}

	long getLastModifiedTime() {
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

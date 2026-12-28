package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;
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

	/** model は、プラグインに渡す時だけ残す。 / The model is kept only to be passed to plugins. */
	private record DecodedSong(UpdateTarget target, BMSModel model, SongData song, boolean playable, ResourceCheck check,
			SongInformation information) {
	}

	private record Recheck(UpdateTarget target, ResourceCheck check) {
	}

	/** 解析を始めた譜面と、その後に行うこと / charts being decoded, and what is left to do after them */
	private record ChartWork(List<Future<DecodedSong>> songs, List<Future<Recheck>> rechecks, List<UpdateTarget> storedRechecks,
			List<RegisteredRows.Chart> removed, FolderLookup[] sharedLookup) {
	}

	final Path path;
	boolean updateFolder = true;
	/** 読めなかった直下のファイルとフォルダの登録パス。なくなったとは限らないので行を消さない。 / Stored paths of unreadable children; their rows are kept. */
	final Set<String> unreadable = new HashSet<>();
	/** 登録されないものがあり、登録済みの行だけでは次に何が変わったか分からない。 / Something in it is not registered, so rows alone cannot tell what changes next. */
	boolean incomplete;
	/** 中を列挙せず、登録済みの行から作った。 / Built from its rows without listing it. */
	boolean fromRows;
	/** 調べ終えた印。{@link SongScanner} が付ける。0 なら次の差分更新でも列挙する。 / Set by {@link SongScanner}; 0 to be listed again by the next update. */
	long stamp;
	/** 登録済みの印 / the stamp in the database */
	private long registeredStamp;
	/** 途中で失敗した。フォルダの行を書かず、次の更新でやり直す。 / Failed; its row is not written, so the next update tries again. */
	private boolean broken;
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

	/** ルートの登録済みの行と比べる。変更のないルートの行は書き直さない。 / Compares a root with its row; an unchanged one is not rewritten. */
	void registeredRoot(SongUpdateSession session, RegisteredRows rows) {
		final RegisteredRows.Folder row = rows.folder(SongPaths.storedFolder(path));
		if (row != null) {
			registered(row, session);
			updateFolder |= !SongPaths.parentCrc(path, bmsroot).equals(row.parent());
		}
	}

	private void registered(RegisteredRows.Folder row, SongUpdateSession session) {
		registeredStamp = row.listed();
		updateFolder = row.date() != getLastModifiedTime() || !session.isCurrent(row.adddate());
	}

	/**
	 * 中の譜面の解析を始め、下のフォルダへ進む。データベースへの反映は、解析の終わった順ではなく、ここで予約した順に行う。
	 *
	 * Starts decoding its charts and goes on to the folders below. The database is brought up to date in the order
	 * deferred here, not in the order charts are finished.
	 */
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
		} catch (RuntimeException e) {
			failed(session, e);
		}
	}

	/** 1つのフォルダの失敗で更新全体を止めない。 / A failure in one folder does not stop the update. */
	private void failed(SongUpdateSession session, Exception e) {
		Logger.getGlobal().log(java.util.logging.Level.SEVERE, "楽曲データベース更新時の例外:" + path, e);
		broken = true;
		session.failed = true;
		session.keepPrefix(SongPaths.storedFolder(path));
	}

	private interface Step {
		void run() throws SQLException;
	}

	private void defer(SongUpdateSession session, List<? extends Future<?>> decoding, Step step) {
		session.defer(decoding, () -> {
			if (broken) {
				return;
			}
			try {
				step.run();
			} catch (CancellationException e) {
				throw e;
			} catch (SQLException | RuntimeException e) {
				failed(session, e);
			}
		});
	}

	private void processDirectory(SongUpdateSession session) {
		session.task.checkCancelled();
		final String prefix = SongPaths.storedFolder(path);
		unreadable.forEach(session::keepPrefix);
		if (partlyListed) {
			session.keepPrefix(prefix);
		}
		final Path archive = SongArchives.archivePath(path);
		// 同じ CRC の別のフォルダの行と、別の CRC で登録された行は使わない。 / Rows registered with another CRC are replaced.
		final String crc = SongPaths.crc(path, bmsroot);
		final List<RegisteredRows.Chart> records = archive != null ? session.rows.takeCharts(SongPaths.storedPath(archive) + "!")
				: session.rows.takeCharts(prefix).stream().filter(record -> crc.equals(record.folder())).toList();
		final Map<String, RegisteredRows.Folder> folders = new LinkedHashMap<>();
		for (RegisteredRows.Folder folder : session.rows.takeChildren(prefix)) {
			if (crc.equals(folder.parent())) {
				folders.put(folder.path(), folder);
			}
		}

		final ChartWork work = startCharts(records, session);
		final List<Future<?>> decoding = new ArrayList<>(work.songs());
		decoding.addAll(work.rechecks());
		defer(session, decoding, () -> {
			session.task.addUpdated(finishCharts(work, session));
			session.task.addProcessed(bmsfiles.size());
		});

		for (SongFolder dir : dirs) {
			final RegisteredRows.Folder record = folders.remove(SongPaths.storedFolder(dir.path));
			if (record != null) {
				dir.registered(record, session);
			}
		}
		if (!containsChartFiles()) {
			dirs.forEach(dir -> dir.process(session));
		}
		defer(session, List.of(), () -> finishFolder(folders.values(), session));
	}

	private void finishFolder(Collection<RegisteredRows.Folder> missing, SongUpdateSession session) {
		final String prefix = SongPaths.storedFolder(path);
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
		if (!partlyListed) {
			for (RegisteredRows.Folder folder : missing) {
				if (unreadable.contains(folder.path())) {
					continue;
				}
				session.add(batch -> {
					batch.deletePrefix("folder", folder.path());
					batch.deletePrefix("song", folder.path());
				});
			}
		}
		stampFolder(prefix, session);
		try {
			session.flushIfFull();
		} catch (SQLException e) {
			// 溜めたまま次の機会に書く。最後まで書けなければ更新の失敗になる。 / Stays queued for the next flush; the last one reports failure.
			Logger.getGlobal().warning("楽曲データベースの書き込みを後で再試行します : " + e.getMessage());
		}
	}

	/**
	 * 調べ終えた印を付ける。中の譜面とフォルダがすべて登録された時だけにして、解析できない譜面などは毎回調べる。
	 *
	 * Stamps a completely listed folder, but only when everything found in it is registered: charts that could not be
	 * decoded, for example, are tried again by every update.
	 */
	private void stampFolder(String prefix, SongUpdateSession session) {
		final long wanted = incomplete || partlyListed || !unreadable.isEmpty() ? 0 : stamp;
		final long current = updateFolder ? 0 : registeredStamp;
		// 列挙したフォルダは、印が同じでも中の譜面が変わっている。 / In a listed folder charts changed even if the stamp is the same.
		if (wanted == current && (wanted == 0 || fromRows)) {
			return;
		}
		if (wanted == 0) {
			session.add(batch -> batch.update("UPDATE folder SET listed = NULL WHERE path = ?", prefix));
			return;
		}
		final Path archive = SongArchives.archivePath(path);
		if (archive != null) {
			final String charts = SongPaths.storedPath(archive) + "!";
			session.add(batch -> batch.update("UPDATE folder SET listed = CASE WHEN "
					+ "(SELECT COUNT(*) FROM song WHERE path >= ? AND path < ?) = ? THEN ? END WHERE path = ?",
					charts, SongPaths.afterPrefix(charts), bmsfiles.size(), wanted, prefix));
			return;
		}
		// 譜面のあるフォルダより下は登録しない。前に登録した行が残っていれば、毎回調べる。
		// Nothing below a folder with charts is registered; while older rows remain there, it is listed every time.
		final int folders = containsChartFiles() ? 0 : dirs.size();
		final String crc = SongPaths.crc(path, bmsroot);
		session.add(batch -> batch.update("UPDATE folder SET listed = CASE WHEN "
				+ "(SELECT COUNT(*) FROM song WHERE folder = ?) = ? AND "
				+ "(SELECT COUNT(*) FROM folder WHERE parent = ?) = ? THEN ? END WHERE path = ?",
				crc, bmsfiles.size(), crc, folders, wanted, prefix));
	}

	private ChartWork startCharts(List<RegisteredRows.Chart> rows, SongUpdateSession session) {
		final FolderLookup[] sharedLookup = new FolderLookup[1];
		final List<UpdateTarget> targets = new ArrayList<>();
		// Unchanged charts whose resources must be checked again.
		final List<UpdateTarget> fullRechecks = new ArrayList<>();
		final List<UpdateTarget> storedRechecks = new ArrayList<>();
		final Map<String, RegisteredRows.Chart> records = new LinkedHashMap<>();
		rows.forEach(record -> records.put(record.path(), record));
		final Map<Path, String> parents = new HashMap<>();
		for (ChartFile chart : bmsfiles) {
			final Path chartPath = chart.path();
			final String pathname = SongPaths.storedPath(chartPath);
			final RegisteredRows.Chart record = records.remove(pathname);
			final UpdateTarget target = new UpdateTarget(chartPath, pathname, chart.lastModifiedTime(),
					record != null ? record.content() : -1);
			if (record == null || record.date() != chart.lastModifiedTime() || !session.isCurrent(record.adddate())) {
				targets.add(target);
				continue;
			}
			if (session.task.isRebuild()) {
				// Already rewritten before this rebuild was interrupted.
			} else if (updateFolder) {
				// Files were added, removed or renamed in this folder.
				fullRechecks.add(target);
			} else if ((record.content() & (SongData.CONTENT_MISSING_RESOURCE | SongData.CONTENT_MISSING_IMAGE)) != 0) {
				// Missing files may have been added to a subfolder.
				storedRechecks.add(target);
			}

			// ルートの追加や削除で、最上位に表示するフォルダが変わる。 / Adding or removing roots changes what is at the top level.
			final String parent = parents.computeIfAbsent(chartPath.getParent(), folder -> SongPaths.parentCrc(folder, bmsroot));
			if (!parent.equals(record.parent())) {
				session.add(batch -> batch.update("UPDATE song SET parent=? WHERE path=?", parent, pathname));
			}

			final String oldpp = record.preview() == null ? "" : record.preview();
			if (!fromRows || mayHaveChanged(oldpp)) {
				final String newpp = resolvePreview(chartPath, oldpp);
				if (!oldpp.equals(newpp)) {
					session.add(batch -> batch.update("UPDATE song SET preview=? WHERE path=?", newpp, pathname));
				}
			}
		}

		final List<Future<DecodedSong>> songs = new ArrayList<>(targets.size());
		for (UpdateTarget target : targets) {
			songs.add(session.decode(() -> decodeSong(target, sharedLookup, session)));
		}
		final List<Future<Recheck>> rechecks = new ArrayList<>(fullRechecks.size());
		for (UpdateTarget target : fullRechecks) {
			rechecks.add(session.decode(() -> recheck(target, sharedLookup)));
		}
		return new ChartWork(songs, rechecks, storedRechecks, List.copyOf(records.values()), sharedLookup);
	}

	/** 変更のないフォルダでも、下のフォルダにあるプレビューは変わり得る。 / In an unchanged folder, only a preview in a folder below may have changed. */
	private boolean mayHaveChanged(String preview) {
		return !SongArchives.isVirtualPath(path) && (preview.indexOf('/') >= 0 || preview.indexOf('\\') >= 0);
	}

	/** 解析用のスレッドで行う。 / Runs on a decoding thread. */
	private DecodedSong decodeSong(UpdateTarget target, FolderLookup[] sharedLookup, SongUpdateSession session) {
		final BMSModel model = decode(target.path(), target.pathname());
		if (model == null) {
			return null;
		}
		try {
			final SongData song = new SongData(model, txt, false);
			return new DecodedSong(target, session.plugins.isEmpty() ? null : model, song,
					song.getNotes() != 0 || model.getWavList().length != 0,
					ResourceCheckStore.check(model, target.path(), sharedLookup, target.pathname()),
					session.createInformation(model));
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Error while reading chart metadata at " + target.pathname() + ": " + e.getMessage());
			return null;
		}
	}

	private int finishCharts(ChartWork work, SongUpdateSession session) {
		int count = 0;
		for (Future<DecodedSong> result : work.songs()) {
			final DecodedSong decoded = session.await(result);
			if (decoded == null) {
				continue;
			}
			if (!decoded.playable()) {
				session.deleteSong(decoded.target().pathname());
				continue;
			}
			register(decoded, session);
			count++;
		}
		// ディレクトリ内のファイルに存在しないレコードを削除
		for (RegisteredRows.Chart record : work.removed()) {
			if (!partlyListed && !unreadable.contains(record.path())) {
				session.deleteSong(record.path());
			}
		}
		recheckResources(work, session);
		return count;
	}

	private void register(DecodedSong decoded, SongUpdateSession session) {
		final SongData sd = decoded.song();
		if (sd.getDifficulty() == 0) {
			sd.setDifficulty(guessDifficulty(sd));
		}
		sd.setPreview(resolvePreview(decoded.target().path(), sd.getPreview()));
		final String tag = session.tags.get(sd.getSha256());
		final Integer favorite = session.favorites.get(sd.getSha256());

		for (SongDatabaseAccessorPlugin plugin : session.plugins) {
			plugin.update(decoded.model(), sd);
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
	}

	/** #DIFFICULTY のない譜面の難易度を、題名の表記か、なければノーツ数から決める。 / The difficulty of a chart without #DIFFICULTY, from its title or else its notes. */
	private static int guessDifficulty(SongData song) {
		for (String name : List.of(song.getSubtitle(), song.getTitle() + song.getSubtitle())) {
			final String lower = name.toLowerCase(Locale.ROOT);
			if (lower.contains("beginner")) {
				return 1;
			} else if (lower.contains("normal")) {
				return 2;
			} else if (lower.contains("hyper")) {
				return 3;
			} else if (lower.contains("another")) {
				return 4;
			} else if (lower.contains("insane") || lower.contains("leggendaria")) {
				return 5;
			}
		}
		final int notes = song.getNotes();
		return notes < 250 ? 1 : notes < 600 ? 2 : notes < 1000 ? 3 : notes < 2000 ? 4 : 5;
	}

	/**
	 * Rechecks unchanged charts without rewriting their song rows (which would
	 * reset adddate). Charts recorded as missing files are re-resolved from the
	 * stored names; charts in a changed folder are decoded again.
	 */
	private void recheckResources(ChartWork work, SongUpdateSession session) {
		final List<Future<Recheck>> rechecks = new ArrayList<>(work.rechecks());
		for (UpdateTarget target : work.storedRechecks()) {
			try {
				final ResourceCheck stored = ResourceCheckStore.get(session.reader, session.conn, target.pathname());
				if (stored == null) {
					rechecks.add(session.decode(() -> recheck(target, work.sharedLookup())));
					continue;
				}
				final ResourceCheck check = ResourceChecker.recheck(stored, ResourceCheckStore.lookup(target.path(), work.sharedLookup()));
				session.updateResource(target.pathname(), check, target.previousContent());
			} catch (SQLException | IOException | RuntimeException e) {
				Logger.getGlobal().warning("リソース再チェック失敗 : " + target.pathname() + " : " + e.getMessage());
			}
		}
		for (Future<Recheck> future : rechecks) {
			final Recheck result = session.await(future);
			if (result != null && result.check() != null) {
				session.updateResource(result.target().pathname(), result.check(), result.target().previousContent());
			}
		}
	}

	private Recheck recheck(UpdateTarget target, FolderLookup[] sharedLookup) {
		final BMSModel model = decode(target.path(), target.pathname());
		return model == null ? null
				: new Recheck(target, ResourceCheckStore.check(model, target.path(), sharedLookup, target.pathname()));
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

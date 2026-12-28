package bms.player.beatoraja.song;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import bms.player.beatoraja.TestFiles;

/** Background song updates: held writes, progress, cancellation, resuming, and the request queue. */
public final class SongUpdateTest {
	private static final int SONGS = 1200;
	private static final BooleanSupplier WRITABLE = () -> false;

	private SongUpdateTest() {
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("beatoraja-song-update-");
		try {
			verifyHeldWrites(Files.createDirectory(root.resolve("held")));
			verifyRebuild(Files.createDirectory(root.resolve("rebuild")));
			verifyFolderRemoval(Files.createDirectory(root.resolve("removal")));
			verifyBusyDatabase(Files.createDirectory(root.resolve("busy")));
			verifyRootSpelling(Files.createDirectory(root.resolve("spelling")));
			verifySimilarAndNestedRoots(Files.createDirectory(root.resolve("nested")));
			verifySharedCrc(Files.createDirectory(root.resolve("crc")));
			verifyLinksAndUnreadableFolders(Files.createDirectory(root.resolve("links")));
			verifyMissingRoot(Files.createDirectory(root.resolve("missing")));
			verifySingleArchive(Files.createDirectory(root.resolve("archive")));
			verifyDownloadedFolder(Files.createDirectory(root.resolve("download")));
			verifyUnchangedFolders(Files.createDirectory(root.resolve("unchanged")));
			verifyChangesInRememberedFolders(Files.createDirectory(root.resolve("changes")));
			verifyDecoding();
			verifyTopLevelCrc();
			verifyQueue();
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("SongUpdateTest passed");
	}

	private static void verifyHeldWrites(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		for (int i = 0; i < SONGS; i++) {
			writeSong(songs, "song" + i, i);
		}
		var db = database(dir, songs);
		var info = new SongInformationAccessor(dir.resolve("songinfo.db").toString());
		AtomicBoolean playing = new AtomicBoolean(true);
		var task = new SongUpdateTask(null, roots(songs), SongUpdateTask.DIFFERENTIAL, playing::get);
		check(task.progress().ratio() < 0, "ratio unknown before the scan");
		boolean[] completed = new boolean[1];
		Thread thread = new Thread(() -> completed[0] = db.updateSongDatas(task, info));
		thread.start();
		waitFor(() -> task.progress().phase() == SongUpdateTask.Phase.WAITING, "decoding continues, then waits for the play to end");
		check(task.progress().processed() == SONGS && task.progress().total() == SONGS && task.progress().found() == SONGS,
				"progress counts " + task.progress());
		Thread.sleep(300);
		check(count(dir, "song") == 0 && count(dir, "folder") == 0 && countInformation(dir) == 0, "nothing written during play");
		playing.set(false);
		thread.join(30000);
		check(completed[0] && task.progress().phase() == SongUpdateTask.Phase.ENDED && task.progress().updated() == SONGS, "completed");
		check(count(dir, "song") == SONGS && countInformation(dir) == SONGS, "all charts and information written");

		var again = new SongUpdateTask(null, roots(songs), SongUpdateTask.DIFFERENTIAL, WRITABLE);
		check(db.updateSongDatas(again, info) && again.progress().updated() == 0 && again.progress().processed() == SONGS,
				"second update finds nothing new");
	}

	private static void verifyRebuild(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		for (int i = 0; i < SONGS; i++) {
			writeSong(songs, "song" + i, i);
		}
		var db = database(dir, songs);
		check(db.updateSongDatas(new SongUpdateTask(null, roots(songs), SongUpdateTask.DIFFERENTIAL, WRITABLE), null), "first update");
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("songdata.db"));
				var statement = connection.createStatement()) {
			statement.executeUpdate("UPDATE song SET title = 'old', adddate = 1");
			statement.executeUpdate("UPDATE folder SET adddate = 1");
			statement.executeUpdate("INSERT INTO song (md5, sha256, path, adddate) VALUES ('x', 'x', 'stale', 1)");
		}

		// Stopped after the first transactions: every chart is still selectable.
		final long time = SongUpdateTask.newRebuildTime() + 100;
		final SongUpdateTask[] task = new SongUpdateTask[1];
		task[0] = new SongUpdateTask(null, roots(songs), time, () -> {
			if (task[0].progress().processed() >= SONGS / 2) {
				task[0].cancel();
			}
			return false;
		});
		check(!db.updateSongDatas(task[0], null), "cancelled rebuild is not complete");
		final int rewritten = SONGS - query(dir, "SELECT COUNT(*) FROM song WHERE title = 'old'");
		check(rewritten >= SONGS / 2 && rewritten < SONGS, "decoded charts are kept: " + rewritten);
		check(count(dir, "song") == SONGS + 1, "a rebuild never empties the table");

		var resumed = new SongUpdateTask(null, roots(songs), time, WRITABLE);
		check(db.updateSongDatas(resumed, null), "resumed rebuild completes");
		check(resumed.progress().updated() == SONGS - rewritten, "only the rest is decoded: " + resumed.progress());
		check(query(dir, "SELECT COUNT(*) FROM song WHERE title = 'old' OR path = 'stale'") == 0 && count(dir, "song") == SONGS,
				"old rows replaced or removed");
		check(query(dir, "SELECT COUNT(*) FROM folder WHERE adddate = 1") == 0, "old folders replaced");
	}

	private static void verifyFolderRemoval(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		Path removed = writeSong(songs, "a_b", 1);
		writeSong(songs, "axb", 2);
		var db = database(dir, songs);
		db.updateSongDatas(null, roots(songs), false, null);
		check(count(dir, "song") == 2, "both registered");
		Files.delete(removed);
		Files.delete(removed.getParent());
		db.updateSongDatas(null, roots(songs), false, null);
		check(count(dir, "song") == 1 && query(dir, "SELECT COUNT(*) FROM folder WHERE title = 'axb'") == 1,
				"only the removed folder disappears");
	}

	private static void verifyBusyDatabase(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		writeSong(songs, "song", 1);
		var db = database(dir, songs);
		var task = new SongUpdateTask(null, roots(songs), SongUpdateTask.DIFFERENTIAL, WRITABLE);
		boolean[] completed = new boolean[1];
		Thread thread = new Thread(() -> completed[0] = db.updateSongDatas(task, null));
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("songdata.db"));
				var statement = connection.createStatement()) {
			statement.execute("BEGIN IMMEDIATE");
			thread.start();
			// Longer than SQLite's own 3 s timeout.
			Thread.sleep(4000);
			statement.execute("ROLLBACK");
		}
		thread.join(30000);
		check(completed[0] && count(dir, "song") == 1, "retried while another connection was writing");
	}

	/** A root spelled differently from the stored paths must not delete its own songs. */
	private static void verifyRootSpelling(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		writeSong(songs, "song", 1);
		String separator = java.io.File.separator;
		for (String root : List.of(songs + separator, dir + separator + separator + "songs", dir + separator + "." + separator + "songs")) {
			var db = new SQLiteSongDatabaseAccessor(dir.resolve("songdata.db").toString(), new String[] { root });
			for (int i = 0; i < 3; i++) {
				check(update(db, null, false, root) && count(dir, "song") == 1, "update " + i + " keeps the songs of " + root);
			}
		}
	}

	private static void verifySimilarAndNestedRoots(Path dir) throws Exception {
		writeSong(Files.createDirectory(dir.resolve("bms")), "a", 1);
		writeSong(Files.createDirectory(dir.resolve("bms2")), "b", 2);
		String bms = dir.resolve("bms").toString(), bms2 = dir.resolve("bms2").toString(), pack = dir.resolve("p/pack").toString();
		var db = database(dir, dir);
		update(db, null, false, bms, bms2);
		check(count(dir, "song") == 2, "both roots registered");
		update(db, null, false, bms);
		check(count(dir, "song") == 1 && count(dir, "folder") == 2, "bms2 removed although its name starts with bms");

		writeSong(Files.createDirectories(dir.resolve("p/pack")), "c", 3);
		writeSong(Files.createDirectory(dir.resolve("p/other")), "d", 4);
		update(db, null, false, bms, pack);
		check(query(dir, "SELECT COUNT(*) FROM folder WHERE title = 'pack' AND parent = '" + SongUtils.ROOT_CRC + "'") == 1,
				"a root is at the top level");
		for (int i = 0; i < 3; i++) {
			check(update(db, null, i == 2, bms, pack, dir.resolve("p").toString()) && count(dir, "song") == 3,
					"update " + i + " keeps the other roots");
			check(query(dir, "SELECT COUNT(*) FROM folder WHERE parent = '" + SongUtils.ROOT_CRC + "'") == 2,
					"a root inside another root is shown there");
		}
	}

	/** Different folders can share a CRC32, which large libraries do run into. */
	private static void verifySharedCrc(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		writeSong(songs, "a", 1);
		writeSong(songs, "b", 2);
		var db = database(dir, songs);
		update(db, null, false, songs.toString());
		// A record of another folder that shares this folder's CRC.
		Path other = Files.createDirectories(dir.resolve("other"));
		String root = other.toString();
		writeSong(other, "c", 3);
		update(db, null, false, songs.toString(), root);
		String crc = SongUtils.crc32(songs.resolve("a").toString(), new String[0], ".");
		execute(dir, "UPDATE song SET folder = '" + crc + "' WHERE path LIKE '%other%'");
		update(db, songs.resolve("a").toString(), false, songs.toString(), root);
		check(count(dir, "song") == 3, "a folder with the same CRC keeps its charts");
	}

	private static void verifyLinksAndUnreadableFolders(Path dir) throws Exception {
		if (!Files.getFileStore(dir).supportsFileAttributeView("posix")) {
			return;
		}
		Path songs = Files.createDirectory(dir.resolve("songs")), real = Files.createDirectory(dir.resolve("real"));
		writeSong(songs, "a", 1);
		writeSong(real, "b", 2);
		Files.createSymbolicLink(songs.resolve("link"), real);
		Files.createSymbolicLink(songs.resolve("loop"), songs);
		Files.createSymbolicLink(songs.resolve("dangling"), dir.resolve("nothing"));
		var db = database(dir, songs);
		check(update(db, null, false, songs.toString()) && count(dir, "song") == 2, "linked folders are read, loops are not");

		writeSong(songs, "gone", 3);
		update(db, null, false, songs.toString());
		Files.delete(songs.resolve("gone/chart.bms"));
		Files.delete(songs.resolve("gone"));
		var permissions = Files.getPosixFilePermissions(songs.resolve("a"));
		Files.setPosixFilePermissions(songs.resolve("a"), java.util.Set.of());
		try {
			if (Files.isReadable(songs.resolve("a"))) {
				return; // root
			}
			for (boolean rebuild : new boolean[] { false, true }) {
				update(db, null, rebuild, songs.toString());
				check(count(dir, "song") == 2 && query(dir, "SELECT COUNT(*) FROM folder WHERE title = 'gone'") == 0,
						"only the unreadable folder is kept, rebuild " + rebuild);
			}
		} finally {
			Files.setPosixFilePermissions(songs.resolve("a"), permissions);
		}
	}

	private static void verifyMissingRoot(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs")), drive = Files.createDirectory(dir.resolve("drive"));
		writeSong(songs, "a", 1);
		writeSong(drive, "b", 2);
		var db = database(dir, songs);
		update(db, null, false, songs.toString(), drive.toString());
		Files.move(drive, dir.resolve("disconnected"));
		for (boolean rebuild : new boolean[] { false, true }) {
			update(db, null, rebuild, songs.toString(), drive.toString());
			check(count(dir, "song") == 2, "songs of a disconnected root are kept, rebuild " + rebuild);
		}
		update(db, null, false, songs.toString());
		check(count(dir, "song") == 1, "they go when the root is removed from the settings");
	}

	/** The select screen updates an archive's folder bar by its virtual path. */
	private static void verifySingleArchive(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs")), archive = songs.resolve("pack.zip");
		writeArchive(archive, "a");
		var db = new SQLiteSongDatabaseAccessor(dir.resolve("songdata.db").toString(), roots(songs), null, true);
		update(db, null, false, songs.toString());
		check(count(dir, "song") == 1, "archive registered");
		writeArchive(archive, "a", "b");
		Files.setLastModifiedTime(archive, java.nio.file.attribute.FileTime.fromMillis(1_000_000_000_000L));
		update(db, db.getFolderDatas("title", "pack.zip")[0].getPath(), false, songs.toString());
		check(count(dir, "song") == 2, "the archive alone is updated");
	}

	/** A folder registered alone, as after a download, can be reached from its root. */
	private static void verifyDownloadedFolder(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		writeSong(songs, "a", 1);
		var db = database(dir, songs);
		update(db, null, false, songs.toString());
		Path added = writeSong(Files.createDirectories(songs.resolve("downloads/pack")), "b", 2).getParent();
		check(update(db, added.toString(), false, songs.toString()) && count(dir, "song") == 2, "downloaded song registered");
		check(count(dir, "folder") == 5, "songs, a, downloads, pack and b");
		Path parent = songs;
		for (String name : List.of("downloads", "pack", "b")) {
			String crc = SongUtils.crc32(parent.toString(), new String[0], ".");
			check(query(dir, "SELECT COUNT(*) FROM folder WHERE title = '" + name + "' AND parent = '" + crc + "'") == 1,
					name + " is listed in " + parent);
			parent = parent.resolve(name);
		}
		update(db, null, false, songs.toString());
		check(count(dir, "folder") == 5 && query(dir, "SELECT COUNT(*) FROM folder WHERE date < 0") == 0, "the next update dates them");
	}

	/** Folders are remembered by their modification time; a chart added without changing it shows who lists the folder. */
	private static void verifyUnchangedFolders(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		Path folder = writeSong(songs, "a", 1).getParent();
		var db = database(dir, songs);
		String root = songs.toString();
		update(db, null, false, root);
		check(remembered(dir) == 0, "folders changed just now are listed again");
		age(songs);
		update(db, null, false, root);
		check(remembered(dir) == 2, "songs and a are remembered");

		addSilently(folder, "hidden1");
		update(db, null, false, root);
		check(count(dir, "song") == 1, "an unchanged folder is not listed");
		check(db.updateSongDatas(new SongUpdateTask(null, roots(songs), SongUpdateTask.DIFFERENTIAL, WRITABLE, true), null)
				&& count(dir, "song") == 2, "unless every folder is to be listed");
		addSilently(folder, "hidden2");
		update(db, folder.toString(), false, root);
		check(count(dir, "song") == 3, "or it is updated alone");
		addSilently(folder, "hidden3");
		update(db, null, true, root);
		check(count(dir, "song") == 4, "or the database is rebuilt");

		// An older version rewrites the row without the new column.
		age(songs);
		update(db, null, false, root);
		execute(dir, "UPDATE folder SET listed = NULL");
		addSilently(folder, "hidden4");
		update(db, null, false, root);
		check(count(dir, "song") == 5 && remembered(dir) == 2, "a folder without the stamp is listed and remembered again");
	}

	/** Every kind of change is found below folders that are themselves unchanged. */
	private static void verifyChangesInRememberedFolders(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		Path pack = Files.createDirectory(songs.resolve("pack"));
		Path chart = writeSong(pack, "a", 1), archive = pack.resolve("b.zip"), empty = pack.resolve("empty.zip");
		writeArchive(archive, "b");
		writeArchive(empty);
		var db = new SQLiteSongDatabaseAccessor(dir.resolve("songdata.db").toString(), roots(songs), null, true);
		String root = songs.toString();
		Runnable refresh = () -> {
			try {
				age(songs);
				update(db, null, false, root);
				age(songs);
				update(db, null, false, root);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		};
		refresh.run();
		check(count(dir, "song") == 2 && query(dir, "SELECT listed IS NULL FROM folder WHERE title = 'pack'") == 1,
				"an archive without charts is not registered, so its folder is always listed");
		Files.delete(empty);
		refresh.run();
		check(remembered(dir) == 4, "songs, pack, a and b.zip are remembered");

		writeSong(pack.resolve("a"), "below", 2);
		writeSong(pack, "c", 3);
		refresh.run();
		check(count(dir, "song") == 3, "a folder added two levels down, but nothing below a folder with charts");

		Files.writeString(chart, "#TITLE not a chart\n");
		refresh.run();
		check(count(dir, "song") == 3, "a chart that cannot be decoded keeps its row");
		Files.writeString(chart, "#PLAYER 1\n#TITLE nothing to play\n#BPM 120\n");
		refresh.run();
		check(count(dir, "song") == 2, "a chart overwritten with nothing to play is removed");
		Files.writeString(chart, "#PLAYER 1\n#TITLE fixed\n#BPM 120\n#TOTAL 100\n#WAV01 a.wav\n#00111:01\n");
		refresh.run();
		check(query(dir, "SELECT COUNT(*) FROM song WHERE title = 'fixed'") == 1, "and found again when it is fixed in place");

		writeArchive(archive, "b", "b2");
		refresh.run();
		check(count(dir, "song") == 4, "an archive overwritten in place is read again");
		writeArchive(archive);
		refresh.run();
		check(count(dir, "song") == 2 && query(dir, "SELECT COUNT(*) FROM folder WHERE title = 'b.zip'") == 0, "and removed without charts");
		writeArchive(archive, "b3");
		refresh.run();
		check(count(dir, "song") == 3, "and found again");

		var plain = new SQLiteSongDatabaseAccessor(dir.resolve("songdata.db").toString(), roots(songs), null, false);
		update(plain, null, false, root);
		check(count(dir, "song") == 2, "archives go when they are not to be read");
		update(plain, null, false, root);
		update(db, null, false, root);
		check(count(dir, "song") == 3, "and return although no folder changed");
	}

	/** Charts are decoded in parallel, or one at a time during play, and registered in the order deferred. */
	private static void verifyDecoding() throws Exception {
		AtomicBoolean playing = new AtomicBoolean();
		var task = new SongUpdateTask(null, new String[] { "root" }, SongUpdateTask.DIFFERENTIAL, playing::get);
		try (var session = new SongUpdateSession(task, null, null, null, List.of())) {
			for (boolean held : new boolean[] { false, true }) {
				playing.set(held);
				var running = new java.util.concurrent.atomic.AtomicInteger();
				var most = new java.util.concurrent.atomic.AtomicInteger();
				List<Integer> order = new ArrayList<>(), expected = new ArrayList<>();
				for (int i = 0; i < 300; i++) {
					final int number = i;
					expected.add(number);
					var decoded = session.decode(() -> {
						most.accumulateAndGet(running.incrementAndGet(), Math::max);
						try {
							Thread.sleep(number % 7 == 0 ? 3 : 1);
						} catch (InterruptedException e) {
							throw new IllegalStateException(e);
						}
						running.decrementAndGet();
						return number;
					});
					session.defer(List.of(decoded), () -> order.add(session.await(decoded)));
				}
				check(!order.isEmpty(), "charts are registered while others are decoded");
				session.finishDecoding();
				check(order.equals(expected), "in order");
				check(held ? most.get() == 1 : most.get() > 1 || Runtime.getRuntime().availableProcessors() <= 2,
						"decoded at once: " + most + ", during play: " + held);
			}
		}
	}

	private static void addSilently(Path folder, String name) throws Exception {
		var time = Files.getLastModifiedTime(folder);
		Files.writeString(folder.resolve(name + ".bms"), "#PLAYER 1\n#TITLE " + name + "\n#BPM 120\n#TOTAL 100\n#WAV01 a.wav\n#00111:01\n");
		Files.setLastModifiedTime(folder, time);
	}

	private static long agedTime = 1_000_000_000_000L;

	/** Gives everything changed lately a different time long ago, as if the update ran much later. */
	private static void age(Path songs) throws Exception {
		final long recent = System.currentTimeMillis() - 1_000_000;
		try (var files = Files.walk(songs)) {
			for (Path file : files.sorted(Collections.reverseOrder()).toList()) {
				if (Files.getLastModifiedTime(file).toMillis() > recent) {
					Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(agedTime += 2000));
				}
			}
		}
	}

	private static int remembered(Path dir) throws Exception {
		return query(dir, "SELECT COUNT(*) FROM folder WHERE listed IS NOT NULL");
	}

	private static void verifyTopLevelCrc() {
		Path drive = Path.of("").toAbsolutePath().getRoot(), here = Path.of("").toAbsolutePath();
		check(!SongUtils.crc32(drive.resolve("x").toString(), new String[] { drive.toString() }, ".").equals(SongUtils.ROOT_CRC),
				"a drive can be a root");
		check(SongUtils.crc32("songs", new String[] { Path.of("songs", "pack").toString() }, ".").equals(SongUtils.ROOT_CRC),
				"the parent of a relative root is the top level");
		check(SongUtils.crc32(here.toString(), new String[] { "songs" }, ".").equals(SongUtils.ROOT_CRC), "so is the working folder");
	}

	private static boolean update(SQLiteSongDatabaseAccessor db, String path, boolean rebuild, String... roots) {
		// A rebuild time no earlier row has.
		return db.updateSongDatas(new SongUpdateTask(path, roots, rebuild ? SongUpdateTask.newRebuildTime() + 100
				: SongUpdateTask.DIFFERENTIAL, WRITABLE), null);
	}

	private static void writeArchive(Path archive, String... names) throws Exception {
		try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
			for (String name : names) {
				zip.putNextEntry(new java.util.zip.ZipEntry(name + ".bms"));
				zip.write(("#PLAYER 1\n#TITLE " + name + "\n#BPM 120\n#TOTAL 100\n#WAV01 a.wav\n#00111:01\n").getBytes());
				zip.closeEntry();
			}
		}
	}

	private static void execute(Path dir, String sql) throws Exception {
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + dir.resolve("songdata.db"));
				var statement = connection.createStatement()) {
			statement.executeUpdate(sql);
		}
	}

	private static void verifyQueue() throws Exception {
		List<String> finished = Collections.synchronizedList(new ArrayList<>());
		var queue = new SongUpdateQueue((task, completed) -> finished.add(task.path() + ":" + completed));
		CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
		check(!queue.isBusy() && queue.awaitIdle(0), "idle");
		queue.request(task("a"), task -> {
			started.countDown();
			return release.await(10, TimeUnit.SECONDS);
		});
		started.await();
		check(queue.request(task("b"), task -> { throw new IllegalStateException("expected by this test"); }), "waits");
		check(!queue.request(task("b"), task -> true), "equal waiting request ignored");
		check(queue.request(task("a"), task -> true), "the running folder may be requested again");
		check(queue.isBusy() && queue.current().path().equals("a") && !queue.awaitIdle(20), "busy");
		release.countDown();
		check(queue.awaitIdle(10000), "becomes idle");
		check(finished.equals(List.of("a:true", "b:false", "a:true")), "in order, surviving a failure: " + finished);

		finished.clear();
		CountDownLatch running = new CountDownLatch(1);
		queue.request(task("c"), task -> {
			running.countDown();
			while (!task.isCancelled()) {
				Thread.sleep(5);
			}
			return false;
		});
		queue.request(task("d"), task -> true);
		running.await();
		check(queue.cancelAll().stream().map(SongUpdateTask::path).toList().equals(List.of("c", "d")), "unfinished requests returned");
		check(queue.awaitIdle(10000) && finished.equals(List.of("c:false")), "waiting requests dropped");
	}

	private static SongUpdateTask task(String path) {
		return new SongUpdateTask(path, new String[] { "root" }, SongUpdateTask.DIFFERENTIAL, WRITABLE);
	}

	private static SQLiteSongDatabaseAccessor database(Path dir, Path songs) throws Exception {
		return new SQLiteSongDatabaseAccessor(dir.resolve("songdata.db").toString(), roots(songs));
	}

	private static String[] roots(Path songs) {
		return new String[] { songs.toString() };
	}

	private static Path writeSong(Path songs, String name, int index) throws Exception {
		Path chart = Files.createDirectory(songs.resolve(name)).resolve("chart.bms");
		return Files.writeString(chart, "#PLAYER 1\n#TITLE " + name + "\n#BPM 120\n#PLAYLEVEL 1\n#TOTAL 100\n#WAV01 a.wav\n#"
				+ String.format("%03d", index % 999) + "11:01\n");
	}

	private static int count(Path dir, String table) throws Exception {
		return query(dir, "SELECT COUNT(*) FROM " + table);
	}

	private static int countInformation(Path dir) throws Exception {
		return query(dir, dir.resolve("songinfo.db"), "SELECT COUNT(*) FROM information");
	}

	private static int query(Path dir, String sql) throws Exception {
		return query(dir, dir.resolve("songdata.db"), sql);
	}

	private static int query(Path dir, Path database, String sql) throws Exception {
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
				var statement = connection.createStatement(); var result = statement.executeQuery(sql)) {
			return result.next() ? result.getInt(1) : -1;
		}
	}

	private static void waitFor(BooleanSupplier condition, String message) throws InterruptedException {
		for (int i = 0; i < 600 && !condition.getAsBoolean(); i++) {
			Thread.sleep(50);
		}
		check(condition.getAsBoolean(), message);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}

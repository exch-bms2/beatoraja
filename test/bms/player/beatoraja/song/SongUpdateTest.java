package bms.player.beatoraja.song;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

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
			verifyQueue();
		} finally {
			try (var paths = Files.walk(root)) {
				for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
					Files.delete(path);
				}
			}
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

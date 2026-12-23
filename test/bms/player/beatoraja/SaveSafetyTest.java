package bms.player.beatoraja;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.score.ScoreDataImporter;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.util.SafeFiles;

/** Saved scores, settings and replays must survive locked databases, broken files and charts that disappear. */
public final class SaveSafetyTest {

	private static final String HASH = "b".repeat(64);

	public static void main(String[] args) throws Exception {
		if (args.length != 0) {
			verifySystemConfig();
			return;
		}
		Path root = Files.createTempDirectory("save-safety-");
		try {
			safeFiles(root);
			lockedScores(root);
			playerConfig(root);
			missingChart(root);
		invalidPlaylist(root);
			systemConfig(root);
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("SaveSafetyTest passed");
	}

	private static void safeFiles(Path root) throws Exception {
		Path dir = Files.createDirectory(root.resolve("files"));
		Path file = dir.resolve("a.json");
		SafeFiles.write(file, "one".getBytes());
		SafeFiles.write(file, "two".getBytes());
		check(Files.readString(file).equals("two") && count(dir) == 1, "Replaces the file and leaves no temporary file");
		try {
			Path link = Files.createSymbolicLink(dir.resolve("link.json"), file.getFileName());
			SafeFiles.write(link, "three".getBytes());
			check(Files.isSymbolicLink(link) && Files.readString(file).equals("three"), "Writes through a symbolic link");
		} catch (UnsupportedOperationException | java.nio.file.FileSystemException e) {
			System.out.println("Symbolic links unavailable: " + e);
		}
		if (dir.toFile().setWritable(false) && !Files.isWritable(dir)) {
			SafeFiles.write(file, "four".getBytes());
			dir.toFile().setWritable(true);
			check(Files.readString(file).equals("four"), "Still saves where no new file can be created");
		}
	}

	private static void lockedScores(Path root) throws Exception {
		Files.createDirectories(root.resolve("test"));
		var config = new Config();
		config.setPlayerpath(root.toString());
		config.setPlayername("test");
		var data = new PlayDataAccessor(config);
		Path db = root.resolve("test/score.db");
		var model = new BMSModel();
		model.setMode(Mode.BEAT_7K);
		model.setSHA256(HASH);
		var course = new BMSModel[] { model, model };
		var none = new CourseData.CourseDataConstraint[0];
		check(data.writeScoreData(score(1000, ClearType.Max), model, 0, true), "Saves a score");
		check(data.writeScoreData(score(1000, ClearType.Max), course, 0, 0, none, true), "Saves a course score");
		check(data.findScoreData(course, 0, 0, none).getEpg() == 1000, "Finds the course score under the same mode");
		long plays = data.readPlayerData().getPlaycount();

		// The lock is released between the failed read and the write: the write itself would succeed.
		whileLocked(db, () ->
				check(!data.writeScoreData(score(10, ClearType.Failed), model, 0, true), "Reports that the score was not saved"));
		checkBest(data.readScoreData(model, 0), "A best score that could not be read is not replaced");
		whileLocked(db, () ->
				check(!data.writeScoreData(score(10, ClearType.Failed), course, 0, 0, none, true), "Reports an unsaved course"));
		checkBest(data.readScoreData(course, 0, 0, none), "Nor is a course best");
		whileLocked(db, () -> {
			try {
				data.findScoreData(model, 0);
				throw new AssertionError("A locked database must not look like a missing score");
			} catch (SQLException expected) {
			}
		});
		whileLocked(db, () -> {
			try {
				new ScoreDataImporter(new ScoreDatabaseAccessor(db.toString()))
						.importScores(new ScoreData[] { score(20, ClearType.Easy) }, "IR");
				throw new AssertionError("Import must stop when the existing score cannot be read");
			} catch (SQLException expected) {
			}
		});
		checkBest(data.readScoreData(model, 0), "An import does not replace an unreadable best score either");
		whileLocked(db, () -> data.updatePlayerData(score(10, ClearType.Failed), 1));
		check(data.readPlayerData().getPlaycount() == plays, "Unreadable totals are neither reset nor a crash");

		check(data.writeScoreData(score(10, ClearType.Failed), model, 0, true), "Saves again once unlocked");
		checkBest(data.readScoreData(model, 0), "A lower score keeps the best");
		check(data.readScoreData(model, 0).getPlaycount() == 2, "And counts the play");

		// Course replays are often the first ones a player saves.
		Files.deleteIfExists(root.resolve("test/replay"));
		check(data.wrireReplayData(new ReplayData[] { new ReplayData(), new ReplayData() }, course, 0, 0, none)
				&& data.existsReplayData(course, 0, 0, none), "Saves a course replay without an existing replay folder");
	}

	private static void playerConfig(Path root) throws Exception {
		Path dir = Files.createDirectories(root.resolve("settings"));
		Path file = dir.resolve("config_player.json");
		var player = new PlayerConfig();
		player.setId("settings");
		player.setName("KEEP");
		check(PlayerConfig.writeWithResult(root.toString(), player), "Saves the player config");
		String good = Files.readString(file);

		Files.writeString(file, "");
		check(PlayerConfig.readPlayerConfig(root.toString(), "settings") != null, "An empty config does not stop the start");
		String[] broken = { good.substring(0, good.length() / 2), good.substring(0, good.length() / 3) };
		for (String text : broken) {
			Files.writeString(file, text);
			PlayerConfig.readPlayerConfig(root.toString(), "settings");
			PlayerConfig.readPlayerConfig(root.toString(), "settings");
			PlayerConfig.write(root.toString(), player);
		}
		check(Files.readString(dir.resolve("config_backup.json")).equals(broken[0])
				&& Files.readString(dir.resolve("config_backup_2.json")).equals(broken[1])
				&& Files.notExists(dir.resolve("config_backup_3.json")), "Every broken config is kept once");

		var history = new SkinConfig[256];
		for (int i = 0; i < history.length; i++) {
			history[i] = new SkinConfig("skin/" + i + "/" + "x".repeat(3000) + ".luaskin");
			history[i].setProperties(new SkinConfig.Property());
		}
		player.setSkinHistory(history);
		for (int i = 0; i < history.length; i++) {
			var options = new SkinConfig.Option[30];
			for (int o = 0; o < options.length; o++) {
				options[o] = new SkinConfig.Option();
				options[o].name = "option name " + o;
				options[o].value = 900 + o;
			}
			history[i].getProperties().setOption(options);
		}
		PlayerConfig.write(root.toString(), player);
		check(Files.size(file) > 1024 * 1024, "The fixture passes the old 1 MB limit: " + Files.size(file));
		var loaded = PlayerConfig.readPlayerConfig(root.toString(), "settings");
		check(loaded.getName().equals("KEEP") && loaded.getSkinHistory().length == 256, "A config this game saved is always read back");
	}

	private static void invalidPlaylist(Path root) throws Exception {
		var resource = new PlayerResource(null, new Config(), new PlayerConfig());
		check(!new bms.player.beatoraja.select.bar.GradeBar(new CourseData()).existsAllSongs(), "Empty course");
		check(!resource.setCourseBMSFiles(new Path[0]) && !resource.nextCourse(), "No first chart");
		resource.setAutoPlaySongs(new Path[0], true);
		check(!resource.nextSong(), "Empty loop ends");
		resource.setAutoPlaySongs(new Path[]{root.resolve("missing.bms"), root.resolve("gone.bms")}, true);
		var attempt = new java.util.concurrent.FutureTask<Boolean>(resource::nextSong);
		var thread = new Thread(attempt);
		thread.setDaemon(true);
		thread.start();
		check(!attempt.get(3, TimeUnit.SECONDS), "An unreadable loop terminates after one pass");
		resource.setAutoPlaySongs(new Path[]{root.resolve("gone.bms")}, false);
		check(resource.getCourseIndex() == 0 && !resource.nextSong() && !resource.nextSong(), "New playlist starts at zero");
	}

	private static void missingChart(Path root) throws Exception {
		var config = new Config();
		var player = new PlayerConfig();
		var resource = new PlayerResource(null, config, player);
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		Path chart = root.resolve("a.bms");
		Files.writeString(chart, "#TITLE a\n#BPM 120\n#TOTAL 200\n#WAV01 a.wav\n#00111:01010101\n");
		KeyboardQueueTestSupport.set(resource, PlayerResource.class, "model", resource.loadBMSModel(chart, 0));
		resource.reloadBMSFile();
		check(main.playableState(MainStateType.PLAY, resource) == MainStateType.PLAY, "Retries a chart that still exists");
		check(resource.setCourseBMSFiles(new Path[] { chart, chart }), "Loads the course");
		Files.delete(chart);
		check(resource.nextCourse() && resource.getBMSModel() == null, "Does not go on with the previous chart of the course");
		player.setGauge(4);
		check(main.playableState(MainStateType.PLAY, resource) == MainStateType.MUSICSELECT, "Returns to selection instead");
		check(player.getGauge() == resource.getOrgGaugeOption(), "And restores the gauge option");
		check(main.playableState(MainStateType.RESULT, resource) == MainStateType.RESULT, "Other screens are unaffected");
	}

	/** The config path is relative, so it needs a process in its own folder. */
	private static void systemConfig(Path root) throws Exception {
		Path home = Files.createDirectory(root.resolve("home"));
		var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-ea",
				"-Djava.awt.headless=true", "-cp", absoluteClasspath(), SaveSafetyTest.class.getName(), "system")
				.directory(home.toFile()).inheritIO().start();
		check(process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0, "System config");
	}

	private static void verifySystemConfig() throws Exception {
		Path file = Path.of("config_sys.json");
		var config = new Config();
		config.setBmsroot(new String[] { "songs" });
		Config.write(config);
		check(Arrays.equals(Config.readSystemConfig().getBmsroot(), new String[] { "songs" }), "Reads its own config");
		String half = Files.readString(file).substring(0, 400);
		Files.writeString(file, half);
		Config.write(Config.readSystemConfig());
		check(Files.readString(Path.of("config_sys_backup.json")).equals(half), "A broken system config is kept before it is replaced");
		check(Config.readSystemConfig() != null && Files.notExists(Path.of("config_sys_backup_2.json")), "The new one is readable");
	}

	private static String absoluteClasspath() {
		return String.join(java.io.File.pathSeparator, Arrays.stream(System.getProperty("java.class.path")
				.split(java.io.File.pathSeparator)).map(path -> Path.of(path).toAbsolutePath().toString()).toList());
	}

	private interface Action {
		void run() throws Exception;
	}

	/**
	 * Another program holds the database until the action reports a failure (or ends), so that a write after a failed
	 * read would succeed. Not timed: how long SQLite really waits differs a lot between computers.
	 */
	private static void whileLocked(Path db, Action action) throws Exception {
		var locked = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var holder = new Thread(() -> {
			try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db); var statement = connection.createStatement()) {
				statement.execute("BEGIN EXCLUSIVE");
				locked.countDown();
				release.await(60, TimeUnit.SECONDS);
				statement.execute("COMMIT");
			} catch (Exception e) {
				e.printStackTrace();
			}
		});
		var failure = new Handler() {
			@Override
			public void publish(LogRecord record) {
				if (record.getLevel().intValue() < Level.WARNING.intValue()) return;
				release.countDown();
				try {
					holder.join();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			@Override
			public void flush() {
			}
			@Override
			public void close() {
			}
		};
		holder.start();
		check(locked.await(10, TimeUnit.SECONDS), "Locks the database");
		long start = System.nanoTime();
		Logger.getGlobal().addHandler(failure);
		try {
			action.run();
		} finally {
			Logger.getGlobal().removeHandler(failure);
			System.out.println("Locked database: " + (System.nanoTime() - start) / 1_000_000 + " ms");
			release.countDown();
			holder.join();
		}
	}

	private static ScoreData score(int pg, ClearType clear) {
		var score = new ScoreData(Mode.BEAT_7K);
		score.setSha256(HASH);
		score.setNotes(1000);
		score.setEpg(pg);
		score.setEpr(1000 - pg);
		score.setMinbp(1000 - pg);
		score.setCombo(pg);
		score.setClear(clear.id);
		return score;
	}

	private static void checkBest(ScoreData best, String message) {
		check(best != null && best.getEpg() == 1000 && best.getClear() == ClearType.Max.id, message);
	}

	private static long count(Path dir) throws Exception {
		try (var paths = Files.list(dir)) {
			return paths.count();
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

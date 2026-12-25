package bms.player.beatoraja.score;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TestFiles;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.ir.IRPlayerData;
import bms.player.beatoraja.ir.IRResponse;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.IRScoreDataSyncResponse;
import bms.player.beatoraja.ir.TestIRConnectionBase;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.song.SongData;

public final class RivalDataAccessorTest {
	private static final String CHART = "b".repeat(64);

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("beatoraja-rivals-");
		try {
			verify(Files.createDirectory(root.resolve("single")));
			severalIRs(Files.createDirectory(root.resolve("several")));
			slowIR(Files.createDirectory(root.resolve("slow")));
			fileNames(Files.createDirectory(root.resolve("names")));
			targets(Files.createDirectory(root.resolve("targets")));
			passedNotes();
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("RivalDataAccessorTest passed");
	}

	/** Apart from the cleanup, which needs the databases to be unreferenced. */
	private static void verify(Path root) throws Exception {
		saveRival(root.resolve("FixtureIR42.db"), "42", "Cached IR rival", 12, 400);
		saveRival(root.resolve("local.db"), "local", "Local rival", -1, 500);
		Config config = new Config();
		IRConfig ir = new IRConfig();
		ir.setIrname("FixtureIR");

		checkOfflineRivals(root, config, null);

		ir.setImportrival(false);
		checkOfflineRivals(root, config, new IRStatus(ir, new TestIRConnectionBase() {
			@Override public IRResponse<IRPlayerData[]> getRivals() {
				throw new AssertionError("Disabled rival import must not request IR rivals");
			}
		}, null));

		ir.setImportrival(true);
		for (RivalResponse response : new RivalResponse[]{new RivalResponse(false, null), null, new RivalResponse(true, null)}) {
			checkOfflineRivals(root, config, new IRStatus(ir, new TestIRConnectionBase() {
				@Override public IRResponse<IRPlayerData[]> getRivals() {
					return response;
				}
			}, null));
		}

		checkOfflineRivals(root, config, new IRStatus(ir, new TestIRConnectionBase() {
			@Override public IRResponse<IRPlayerData[]> getRivals() {
				throw new IllegalStateException("Fixture connection failure");
			}
		}, null));
		try (var accessor = new RivalDataAccessor(root)) {
			accessor.updateInBackground(config, new IRStatus(ir, new TestIRConnectionBase() {
				@Override public IRResponse<IRPlayerData[]> getRivals() {
					return new RivalResponse(true, new IRPlayerData[]{new IRPlayerData("42", "Synced IR rival", "")});
				}
				@Override public IRScoreDataSyncResponse getPlayDataSince(IRPlayerData player, long revision) {
					check(player.id.equals("42") && revision == 12, "Incremental sync resumes from the cached revision");
					return new IRScoreDataSyncResponse(true, "", new IRScoreData[0], 13, false);
				}
			}, null));
			check(accessor.getRivalCount() == 2, "The synced DB is not listed a second time as a local rival");
			check(accessor.getRivalInformation(0).getSyncRevision() == 13, "New revision was applied");
			checkScore(accessor, "Synced IR rival", 800);
			checkScore(accessor, "Local rival", 1000);
		}
	}

	/** Every IR contributes, in the configured order, and a failing one only loses its own update. */
	private static void severalIRs(Path root) throws Exception {
		saveRival(root.resolve("B7.db"), "7", "Bob", 3, 100);
		saveRival(root.resolve("local.db"), "local", "Local rival", -1, 500);
		try (var accessor = new RivalDataAccessor(root)) {
			var a = new RivalIR(new IRPlayerData("7", "Alice", ""), new IRPlayerData("8", "Same", ""));
			var c = new RivalIR(new IRPlayerData("9", "Same", ""));
			c.epg = 300;
			var failing = new TestIRConnectionBase() {
				@Override public IRResponse<IRPlayerData[]> getRivals() { throw new IllegalStateException("fixture"); }
			};
			accessor.updateInBackground(new Config(), status("A", a), status("B", failing), status("C", c));
			check(names(accessor).equals(List.of("Alice", "Same (A)", "Bob", "Same (C)", "Local rival")), "Rivals of every IR: " + names(accessor));
			check(accessor.findRival("A:7").information().getName().equals("Alice")
					&& accessor.findRival("B:7").information().getName().equals("Bob"), "Same ID on two IRs");
			checkScore(accessor, "Bob", 200);
			checkScore(accessor, "Same (C)", 600);
		}
		// Offline: the databases themselves tell which IR they belong to.
		try (var accessor = new RivalDataAccessor(root)) {
			accessor.updateInBackground(new Config());
			check(accessor.getRivalCount() == 5 && accessor.findRival("C:9") != null && accessor.findRival("B:7") != null, "Stored rivals keep their IR");
			checkScore(accessor, "Same (C)", 600);
		}
	}

	/** Stored rivals and other IRs do not wait for a slow IR, and a score read before the sync is not kept. */
	private static void slowIR(Path root) throws Exception {
		saveRival(root.resolve("Slow1.db"), "1", "Slow rival", 0, 10);
		var release = new CountDownLatch(1);
		var slow = new RivalIR(new IRPlayerData("1", "Slow rival", "")) {
			@Override public IRResponse<IRPlayerData[]> getRivals() {
				try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
				return super.getRivals();
			}
		};
		slow.epg = 20;
		var fast = new RivalIR(new IRPlayerData("2", "Fast rival", ""));
		fast.epg = 30;
		try (var accessor = new RivalDataAccessor(root)) {
			var update = new Thread(() -> accessor.updateInBackground(new Config(), status("Slow", slow), status("Fast", fast)));
			update.start();
			try {
				long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
				while (accessor.findRival("Fast:2") == null || score(accessor, "Fast rival") == null) {
					check(System.nanoTime() < deadline, "A fast IR must not wait for a slow one");
					Thread.sleep(5);
				}
				check(accessor.legacyRivalKey(0) == null, "Former numbers are unknown until the first IR answers");
				checkScore(accessor, "Slow rival", 20);
			} finally {
				release.countDown();
				update.join(10000);
			}
			checkScore(accessor, "Slow rival", 40);
			check(names(accessor).equals(List.of("Slow rival", "Fast rival")), "The order does not depend on the answers");
		}
	}

	/** IR name and ID are simply joined in the file name, so different rivals may ask for the same file. */
	private static void fileNames(Path root) throws Exception {
		var first = new RivalIR(new IRPlayerData("23", "First", ""), new IRPlayerData("a/b", "Slash", ""));
		var second = new RivalIR(new IRPlayerData("3", "Second", ""));
		first.epg = 100;
		second.epg = 200;
		for (int run = 0; run < 2; run++) {
			try (var accessor = new RivalDataAccessor(root)) {
				accessor.updateInBackground(new Config(), status("IR1", first), status("IR12", second));
				check(names(accessor).equals(List.of("First", "Slash", "Second")), "Everyone is listed once: " + names(accessor));
				checkScore(accessor, "First", 200);
				checkScore(accessor, "Second", 400);
			}
			try (var files = Files.list(root)) {
				check(files.count() == 3, "One database each, reused by the next run");
			}
		}
		// A copy of a database is another rival, not a replacement of the original.
		Files.copy(root.resolve("IR1a_b.db"), root.resolve("0copy.db"));
		try (var accessor = new RivalDataAccessor(root)) {
			accessor.updateInBackground(new Config());
			check(accessor.getRivalCount() == 4 && accessor.findRival("*0copy.db") != null && accessor.findRival("IR1:a/b") != null, "Copies stay apart");
		}
	}

	/** The selected target keeps naming the same rival. */
	private static void targets(Path root) throws Exception {
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		var player = new PlayerConfig();
		KeyboardQueueTestSupport.set(main, MainController.class, "player", player);
		var first = new RivalIR(new IRPlayerData("1", "One", ""), new IRPlayerData("2", "Two", ""));
		var second = new RivalIR(new IRPlayerData("1", "Other", ""));
		try (var accessor = new RivalDataAccessor(root)) {
			KeyboardQueueTestSupport.set(main, MainController.class, "rivals", accessor);
			player.setTargetid("RIVAL_2");
			check(main.refreshRivalTargets() && !main.refreshRivalTargets(), "Targets are rebuilt only after an update");
			check(player.getTargetid().equals("RIVAL_2") && List.of(TargetProperty.getTargets()).contains("RIVAL_2"), "Not known yet");

			accessor.updateInBackground(new Config(), status("A", first), status("B", second));
			check(main.refreshRivalTargets(), "Rivals arrived");
			check(player.getTargetid().equals("RIVAL_ID_A:2"), "The former number becomes the rival it meant: " + player.getTargetid());
			check(TargetProperty.getTargetName(player.getTargetid()).equals("RIVAL Two"), "Target name");
			check(!List.of(TargetProperty.getTargets()).contains("RIVAL_2") && TargetProperty.getTargetName("RIVAL_ID_B:1").equals("RIVAL Other"),
					"Rivals of every IR can be selected");

			accessor.updateInBackground(new Config(), status("B", second), status("A", first));
			main.refreshRivalTargets();
			check(player.getTargetid().equals("RIVAL_ID_A:2") && TargetProperty.getTargetName(player.getTargetid()).equals("RIVAL Two"),
					"Another order does not change the target");

			player.setTargetid("RIVAL_ID_gone:5");
			accessor.updateInBackground(new Config());
			main.refreshRivalTargets();
			check(TargetProperty.getTargetName("RIVAL_ID_gone:5").equals("NO RIVAL"), "An unavailable rival stays selected");
		} finally {
			TargetProperty.setTargets(new String[0], main);
		}
	}

	private static List<String> names(RivalDataAccessor accessor) {
		return accessor.getRivals().stream().map(rival -> rival.information().getName()).toList();
	}

	private static ScoreData score(RivalDataAccessor accessor, String name) {
		SongData song = new SongData();
		song.setSha256(CHART);
		return accessor.getRivals().stream().filter(rival -> name.equals(rival.information().getName()))
				.map(rival -> rival.scores().readScoreData(song, 0)).filter(java.util.Objects::nonNull).findFirst().orElse(null);
	}

	private static IRStatus status(String irname, TestIRConnectionBase connection) {
		var config = new IRConfig();
		config.setIrname(irname);
		return new IRStatus(config, connection, null);
	}

	/** Serves the given rivals, each with one score. */
	private static class RivalIR extends TestIRConnectionBase {
		private final IRPlayerData[] players;
		int epg = 1;

		RivalIR(IRPlayerData... players) {
			this.players = players;
		}

		@Override public IRResponse<IRPlayerData[]> getRivals() { return new RivalResponse(true, players); }

		@Override public IRScoreDataSyncResponse getPlayDataSince(IRPlayerData player, long revision) {
			var score = new ScoreData();
			score.setSha256(CHART);
			score.setNotes(500);
			score.setEpg(epg);
			return new IRScoreDataSyncResponse(true, "", new IRScoreData[]{new IRScoreData(score)}, revision + 1, false);
		}
	}

	/** A play that ended early has passed fewer notes than the chart holds. */
	private static void passedNotes() {
		var played = new ScoreData();
		played.setSha256(CHART);
		played.setNotes(500);
		for (int passed : new int[]{0, 120, 500}) {
			played.setPassnotes(passed);
			ScoreData converted = RivalDataAccessor.convert(new IRScoreData[]{new IRScoreData(played)})[0];
			check(converted.getNotes() == 500 && converted.getPassnotes() == passed,
					"Passed notes " + passed + " became " + converted.getPassnotes());
		}
	}

	private static void checkOfflineRivals(Path root, Config config, IRStatus status) {
		try (var accessor = new RivalDataAccessor(root)) {
			accessor.updateInBackground(config, status);
			check(accessor.getRivalCount() == 2, "Both local DBs must be loaded");
			checkScore(accessor, "Cached IR rival", 800);
			checkScore(accessor, "Local rival", 1000);
		}
	}

	private static void checkScore(RivalDataAccessor accessor, String name, int exScore) {
		SongData song = new SongData();
		song.setSha256(CHART);
		for (int i = 0; i < accessor.getRivalCount(); i++) {
			if (name.equals(accessor.getRivalInformation(i).getName())) {
				ScoreData score = accessor.getRivalScoreDataCache(i).readScoreData(song, 0);
				check(score != null && score.getExscore() == exScore, "Expected stored score for " + name);
				return;
			}
		}
		throw new AssertionError("Missing rival " + name);
	}

	private static void saveRival(Path file, String id, String name, long revision, int epg) throws Exception {
		var db = new ScoreDatabaseAccessor(file.toString());
		db.createTable();
		var info = new PlayerInformation();
		info.setId(id);
		info.setName(name);
		info.setSyncRevision(revision);
		db.setInformation(info);
		var score = new ScoreData();
		score.setSha256(CHART);
		score.setNotes(500);
		score.setEpg(epg);
		db.setScoreData(score);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}

	private record RivalResponse(boolean isSucceeded, IRPlayerData[] getData) implements IRResponse<IRPlayerData[]> {
		@Override public String getMessage() { return "Fixture response"; }
	}
}

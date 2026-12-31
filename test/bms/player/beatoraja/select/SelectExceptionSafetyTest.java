package bms.player.beatoraja.select;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.select.skin.MusicSelectSkin;
import bms.player.beatoraja.select.skin.SkinBar;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinImage;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.song.IllegalSongs;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.stream.command.StreamRequestCommand;
import bms.player.beatoraja.table.TableDataAccessor;
import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;

/** Unusual songs, tables, skins and settings must not end the game on the selection screen. */
public final class SelectExceptionSafetyTest {

	private static final List<String> failures = new ArrayList<>();

	public static void main(String[] args) throws Exception {
		run("missing first course chart", SelectExceptionSafetyTest::missingFirstCourseChart);
		run("graph lifetime", SelectExceptionSafetyTest::graphLifetime);
		run("margin", SelectExceptionSafetyTest::previewKeepsPlayMargin);
		run("score cache", SelectExceptionSafetyTest::scoreCacheThreads);
		run("sort", SelectExceptionSafetyTest::sortExtremes);
		run("table hashes", SelectExceptionSafetyTest::tableWithOneHash);
		run("table directory", SelectExceptionSafetyTest::missingTableDirectory);
		run("illegal songs", SelectExceptionSafetyTest::illegalSongsGone);
		run("bar images", SelectExceptionSafetyTest::barImages);
		run("ranking", SelectExceptionSafetyTest::rankingPlayers);
		run("option events", SelectExceptionSafetyTest::optionEvents);
		run("replication mode", SelectExceptionSafetyTest::replicationMode);
		run("mouse", SelectExceptionSafetyTest::mouseHandlers);
		run("position slider", SelectExceptionSafetyTest::positionSlider);
		run("stream request", SelectExceptionSafetyTest::streamRequest);
		check(failures.isEmpty(), "Failed : " + failures);
		System.out.println("SelectExceptionSafetyTest passed");
		System.exit(0);
	}

	private interface Test { void run() throws Exception; }

	private static void run(String name, Test test) {
		try {
			test.run();
		} catch (Throwable e) {
			Throwable cause = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
			System.out.println("NG " + name + " : " + cause);
			failures.add(name);
		}
	}

	/** The slider reports the bar it moved to, and only when that bar changed. */
	private static void positionSlider() throws Exception {
		var moved = new ArrayList<Integer>();
		var select = new Fixture().select;
		select.moved = () -> moved.add(select.getBarManager().getSelectedIndex());
		var bars = new Bar[4];
		for (int i = 0; i < bars.length; i++) {
			var song = new SongData();
			song.setTitle("song" + i);
			bars[i] = new SongBar(song);
		}
		set(select.getBarManager(), BarManager.class, "currentsongs", bars);
		set(select, MainState.class, "score", new ScoreDataProperty());
		var writer = bms.player.beatoraja.skin.property.FloatPropertyFactory.getRateWriter(1);
		for (float value : new float[] {0.6f, 0.7f, 0.1f}) writer.set(select, value);
		check(moved.equals(List.of(2, 0)), "slider notifications : " + moved);
	}

	private static void missingFirstCourseChart() throws Exception {
		Path chart = Files.createTempFile("select-course", ".bms");
		try {
			Files.writeString(chart, "#TITLE Test\n#BPM 120\n#TOTAL 400\n#WAV01 a.wav\n#00411:01\n");
			var course = new CourseData();
			course.setConstraint(new CourseData.CourseDataConstraint[]{CourseData.CourseDataConstraint.CLASS, CourseData.CourseDataConstraint.HCN});
			var song = new SongData();
			song.setPath(chart.toString());
			course.setSong(new SongData[]{song});
			var config = new PlayerConfig();
			config.setRandom(3);
			config.setLnmode(1);
			var loads = new java.util.concurrent.atomic.AtomicInteger();
			// The first load succeeds. The chart is gone when it is read again with the course options.
			set(config, PlayerConfig.class, "chartScoringPlans",
					new java.util.concurrent.ConcurrentHashMap<String, bms.player.beatoraja.play.ChartScoringPlan>() {
				@Override public bms.player.beatoraja.play.ChartScoringPlan computeIfAbsent(String key,
						java.util.function.Function<? super String, ? extends bms.player.beatoraja.play.ChartScoringPlan> create) {
					if (loads.incrementAndGet() == 2) {
						check(config.getRandom() == 0 && config.getLnmode() == 2, "Course options are applied before the second load");
						try {
							Files.delete(chart);
						} catch (java.io.IOException e) {
							throw new AssertionError(e);
						}
					}
					return super.computeIfAbsent(key, create);
				}
			});
			var resource = new PlayerResource(null, new Config(), config);
			var starter = new PlayStarter(null, resource, config, null, null, () -> PlaySide.P1);
			check(!starter.loadCourse(BMSPlayerMode.PLAY, new GradeBar(course)),
					"Failed first load stays in selection");
			check(loads.get() == 2 && !Files.exists(chart), "The chart disappeared before the second load");
			check(config.getRandom() == 3 && config.getLnmode() == 1, "Failed course restores options");
			check(resource.getCourseBMSModels() == null && course.getSong()[0] == song, "Failed course keeps the original list");
		} finally {
			Files.deleteIfExists(chart);
		}
	}

	private static void graphLifetime() throws Exception {
		Path dir = Files.createTempDirectory("select-graph-");
		try {
			Path chart = dir.resolve("test.bme");
			Files.writeString(chart, "#TITLE Original\n#BPM 120\n#TOTAL 400\n#WAV01 a.wav\n#00411:01\n");
			var resource = new PlayerResource(null, new Config(), new PlayerConfig());
			var song = new SongData();
			song.setTitle("Database");
			song.setPath(chart.toString());
			var info = new bms.player.beatoraja.song.SongInformation();
			song.setInformation(info);
			var loader = new SelectionGraphLoader(song, resource, 0);
			loader.start();
			loader.join(5000);
			check(!loader.isAlive() && song.getBMSModel() != null && song.getTimelines() != null, "Selected graph loads");
			check("Database".equals(song.getTitle()), "Graph does not overwrite chart metadata");
			loader.cancelLoad();
			check(song.getBMSModel() == null && song.getTimelines() == null && song.getInformation() == info,
					"Moving away releases the graph and retains the original information");

			var cancelled = new SelectionGraphLoader(song, resource, 0);
			cancelled.cancelLoad();
			cancelled.run();
			check(song.getBMSModel() == null, "Cancelled graph stays detached");

			var model = resource.loadBMSModel(chart, 0);
			new IRChartData(new SongData() {
				private boolean read;
				@Override public bms.model.BMSModel getBMSModel() {
					check(!read, "IR must snapshot the graph just once");
					read = true;
					return model;
				}
			});
		} finally {
			TestFiles.deleteTree(dir);
		}
	}

	/** The note graph of another chart is loaded in the background and must not move the replay times of the chart to play. */
	private static void previewKeepsPlayMargin() throws Exception {
		Path dir = Files.createTempDirectory("select-safety-");
		Path early = dir.resolve("early.bme"), late = dir.resolve("late.bme");
		Files.writeString(early, "#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#00011:01\n#00219:01\n");
		Files.writeString(late, "#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#00411:01\n#00519:01\n");
		var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
		set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
		var load = PlayerResource.class.getDeclaredMethod("loadBMSModel", bms.model.ChartInformation.class, boolean.class);
		load.setAccessible(true);
		check(load.invoke(resource, new bms.model.ChartInformation(early, 0, null), true) != null, "Loads the chart to play");
		long margin = resource.getMarginTime();
		check(margin > 0, "The first note needs a margin");
		var preview = resource.loadBMSModel(late, 0);
		check(preview != null, "Loads the previewed chart");
		var song = new SongData();
		song.setPath(late.toString());
		song.addAnotherPath("another.bme");
		song.setBMSModel(preview);
		song.setBMSModel(preview);
		check(Arrays.equals(song.getAllPaths(), new String[]{late.toString(), "another.bme"}),
				"Repeated graph loads preserve distinct chart locations");
		check(resource.getMarginTime() == margin, "Previewing another chart keeps the margin");
	}

	/** The render thread and the bar loader use the score cache at the same time. */
	private static void scoreCacheThreads() throws Exception {
		for (int round = 0; round < 30; round++) {
			var cache = new ScoreDataCache() {
				@Override protected ScoreData readScoreDatasFromSource(SongData song, int lnmode) {
					var score = new ScoreData();
					score.setSha256(song.getSha256());
					return score;
				}
				@Override protected void readScoreDatasFromSource(ScoreDatabaseAccessor.ScoreDataCollector c, SongData[] songs, int lnmode) { }
			};
			var failure = new AtomicReference<Throwable>();
			var threads = new Thread[4];
			for (int t = 0; t < threads.length; t++) {
				final int id = t;
				threads[t] = new Thread(() -> {
					try {
						var song = new SongData();
						for (int i = 0; i < 5000; i++) {
							song.setSha256("chart" + id + "-" + i);
							cache.readScoreData(song, 0);
							if (!cache.existsScoreDataCache(song, 0)) throw new AssertionError("Lost a cached score");
						}
					} catch (Throwable e) {
						failure.compareAndSet(null, e);
					}
				});
				threads[t].start();
			}
			for (Thread thread : threads) thread.join();
			if (failure.get() != null) throw new AssertionError(failure.get());
		}
	}

	/** Levels and other values near the int limits overflowed and broke the order, which makes the sort throw. */
	private static void sortExtremes() {
		int[] values = { Integer.MAX_VALUE, Integer.MIN_VALUE, 0, 1, -1, 12, 1_500_000_000, -1_500_000_000 };
		for (BarSorter sorter : BarSorter.values()) {
			for (int seed = 0; seed < 300; seed++) {
				var random = new Random(seed);
				var bars = new Bar[200];
				for (int i = 0; i < bars.length; i++) {
					var song = new SongData();
					song.setTitle("song" + random.nextInt(3));
					song.setSha256("a".repeat(64));
					song.setPath("song.bms");
					song.setLevel(values[random.nextInt(values.length)]);
					song.setDifficulty(values[random.nextInt(values.length)]);
					song.setMaxbpm(values[random.nextInt(values.length)]);
					song.setLength(values[random.nextInt(values.length)]);
					bars[i] = new SongBar(song);
					if (random.nextInt(4) != 0) {
						var score = new ScoreData();
						score.setNotes(100);
						score.setMinbp(values[random.nextInt(values.length)]);
						score.setDate(values[random.nextInt(values.length)] * 1000L);
						score.setAvgjudge(values[random.nextInt(values.length)] * 1000L);
						bars[i].setScore(score);
					}
				}
				BarManager.sort(bars, sorter);
				if (sorter == BarSorter.LEVEL) {
					for (int i = 1; i < bars.length; i++) {
						check(((SongBar) bars[i - 1]).getSongData().getLevel() <= ((SongBar) bars[i]).getSongData().getLevel(), "Ascending levels");
					}
				}
			}
		}
		// The loader publishes scores while the render thread is sorting.
		var bars = new Bar[] { new SongBar(new SongData()), new SongBar(new SongData()) };
		BarManager.sort(bars, (a, b) -> { throw new IllegalArgumentException("Comparison method violates its general contract!"); });
		BarManager.sort(bars, (a, b) -> { throw new NullPointerException(); });
	}

	/** IR tables may have only one of the two hashes of a chart. */
	private static void tableWithOneHash() throws Exception {
		var fixture = new Fixture();
		for (boolean md5 : new boolean[] { false, true }) {
			var chart = new SongData();
			chart.setTitle("remote");
			if (md5) {
				chart.setMd5("b".repeat(32));
				chart.setSha256(null);
			} else {
				chart.setSha256("a".repeat(64));
				chart.setMd5(null);
			}
			var charts = new IRChartData[] { new IRChartData(chart) };
			TableData data = BarManager.toTableData(new IRTableData("ir", new IRTableData.IRTableFolder[] {
					new IRTableData.IRTableFolder("level", charts) }, new IRCourseData[] {
					new IRCourseData("course", charts, null, null, 0) }));
			check(data.validate(), "The table is usable");
			var bar = new TableBar(fixture.select, data, null);
			check(bar.getLevels()[0].getChildren().length == 1, "Opens the folder");
		}
	}

	private static void missingTableDirectory() throws Exception {
		Path dir = Files.createTempDirectory("select-safety-");
		Files.delete(dir);
		new TableDataAccessor(dir.toString()).loadNewTableData(new String[] { "not a url" });
	}

	/** Charts reported at startup may be removed from the database, or hidden, while the game runs. */
	private static void illegalSongsGone() throws Exception {
		var fixture = new Fixture();
		MainLoader.putIllegalSong("f".repeat(64));
		try {
			fixture.manager.updateBar(null);
			throw new AssertionError("No bars shown");
		} catch (Published expected) {
		} finally {
			IllegalSongs.clear();
		}
		check(fixture.manager.currentsongs.length > 0, "Shows the root folder");
	}

	private static void barImages() {
		var bar = new SkinBar(0);
		bar.setBarImage(new SkinImage[1], new SkinImage[3]);
		check(bar.getBarImages(true, 2) == null && bar.getBarImages(true, -1) == null, "A missing selected image is not drawn");
	}

	private static void rankingPlayers() throws Exception {
		var rivals = KeyboardQueueTestSupport.allocate(RivalDataAccessor.class);
		Class<?> rivalType = Class.forName("bms.player.beatoraja.score.RivalDataAccessor$RivalData");
		var constructor = rivalType.getDeclaredConstructors()[0];
		constructor.setAccessible(true);
		var information = new PlayerInformation();
		information.setId("rival");
		Object array = java.lang.reflect.Array.newInstance(rivalType, 1);
		java.lang.reflect.Array.set(array, 0, constructor.newInstance(information, null));
		set(rivals, RivalDataAccessor.class, "rivals", array);
		var scores = new IRScoreData[3];
		String[] ids = { "other", "rival", "me" };
		for (int i = 0; i < scores.length; i++) {
			scores[i] = new IRScoreData("a".repeat(64), 0, ids[i], ids[i], ClearType.Easy, 0, 3 - i, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
					0, 3, 3, 3, 0, 0, 0, 0, 0, null, null, null, "");
		}
		var ranking = new RankingData();
		ranking.updateScore("ir", new IRPlayerData("me", "me", ""), rivals, scores, null);
		check(ranking.getPlayerType(0) == RankingData.PLAYER_NONE && ranking.getPlayerType(1) == RankingData.PLAYER_RIVAL
				&& ranking.getPlayerType(2) == RankingData.PLAYER_YOU, "Tells rivals and the player from the others");
		check(ranking.getPlayerType(3) == Integer.MIN_VALUE, "No player");
		information.setIrname("ir");
		ranking.updateScore("ir", new IRPlayerData("me", "me", ""), rivals, scores, null);
		check(ranking.getPlayerType(1) == RankingData.PLAYER_RIVAL, "A rival of the ranked IR");
		information.setIrname("other ir");
		ranking.updateScore("ir", new IRPlayerData("me", "me", ""), rivals, scores, null);
		check(ranking.getPlayerType(1) == RankingData.PLAYER_NONE, "The same ID on another IR is someone else");
	}

	/** Courses mixing key modes have no play config; the target list may be empty. */
	private static void optionEvents() throws Exception {
		var fixture = new Fixture();
		set(fixture.select, MusicSelector.class, "config", fixture.player);
		var songs = new SongData[2];
		for (int i = 0; i < 2; i++) {
			songs[i] = new SongData();
			songs[i].setTitle("song" + i);
			songs[i].setSha256(("" + i).repeat(64));
			songs[i].setPath("song" + i);
			songs[i].setMode(i == 0 ? bms.model.Mode.BEAT_5K.id : bms.model.Mode.BEAT_14K.id);
		}
		var course = new CourseData();
		course.setName("mixed");
		course.setSong(songs);
		fixture.manager.currentsongs = new Bar[] { new GradeBar(course) };
		check(fixture.select.getSelectedBarPlayConfig() == null, "The fixture has no common play config");
		for (String name : new String[] { "hispeed1p", "hispeed2p", "duration1p", "hsfix", "lanecover", "judgealgorithm" }) {
			EventFactory.getEvent(name).exec(fixture.select, 1, 0);
			EventFactory.getEvent(name).exec(fixture.select, -1, 0);
		}
		TargetProperty.setTargets(new String[0], fixture.main);
		EventFactory.getEvent("target").exec(fixture.select, 1, 0);
		EventFactory.getEvent("target").exec(fixture.select, -1, 0);
	}

	private static void replicationMode() throws Exception {
		var fixture = new Fixture();
		String sort = fixture.player.getSortid();
		fixture.player.setChartReplicationMode("NONE");
		var seen = new ArrayList<String>();
		for (int i = 0; i < 3; i++) {
			EventFactory.getEvent("chartreplicationmode").exec(fixture.select, 1, 0);
			seen.add(fixture.player.getChartReplicationMode());
		}
		check(seen.equals(List.of("RIVALCHART", "RIVALOPTION", "NONE")), "Cycles the modes : " + seen);
		EventFactory.getEvent("chartreplicationmode").exec(fixture.select, -1, 0);
		check(fixture.player.getChartReplicationMode().equals("RIVALOPTION"), "Goes back");
		check(java.util.Objects.equals(sort, fixture.player.getSortid()), "Keeps the sort");
	}

	private static void mouseHandlers() throws Exception {
		var fixture = new Fixture();
		var skin = KeyboardQueueTestSupport.allocate(MusicSelectSkin.class);
		set(skin, Skin.class, "failedObjects", Collections.newSetFromMap(new IdentityHashMap<>()));
		var pressed = new int[1];
		SkinObject below = new TestObject() {
			@Override protected boolean mousePressed(MainState state, int button, float x, float y) { pressed[0]++; return true; }
		};
		SkinObject broken = new TestObject() {
			@Override protected boolean mousePressed(MainState state, int button, float x, float y) { throw new IllegalStateException("Synthetic click failure"); }
		};
		below.draw = broken.draw = true;
		set(skin, Skin.class, "objectarray", new SkinObject[] { below, broken });
		skin.mousePressed(fixture.select, 0, 0, 0);
		check(pressed[0] == 0, "The click stays on the object that failed");
	}

	private abstract static class TestObject extends SkinObject {
		@Override public void draw(Skin.SkinObjectRenderer sprite) { }
		@Override public void dispose() { }
	}

	/** Requests arrive on the pipe thread; the bars belong to the render thread. */
	private static void streamRequest() throws Exception {
		var fixture = new Fixture();
		var posted = Collections.synchronizedList(new ArrayList<Runnable>());
		Gdx.app = (Application) Proxy.newProxyInstance(SelectExceptionSafetyTest.class.getClassLoader(), new Class<?>[] { Application.class },
				(proxy, method, arguments) -> {
					if (method.getName().equals("postRunnable")) posted.add((Runnable) arguments[0]);
					return null;
				});
		set(fixture.main, MainController.class, "current", fixture.select);
		var before = Thread.getAllStackTraces().keySet();
		var command = new StreamRequestCommand(fixture.select, null);
		var started = Thread.getAllStackTraces().keySet().stream().filter(t -> !before.contains(t)).toList();
		command.run("a".repeat(64));
		Thread.sleep(300);
		check(fixture.published == null || fixture.published == Thread.currentThread(), "Never changes the bars on another thread");
		check(posted.size() > 0, "Asks the render thread");
		for (Runnable runnable : List.copyOf(posted)) {
			try { runnable.run(); } catch (Published expected) { }
		}
		check(fixture.published == Thread.currentThread(), "Shows the request");
		command.dispose();
		long deadline = System.nanoTime() + 2_000_000_000L;
		for (Thread thread : started) {
			thread.join(Math.max(1, (deadline - System.nanoTime()) / 1_000_000));
			check(!thread.isAlive(), "Stops : " + thread);
		}
	}

	private static final class Fixture {
		final PlayerConfig player = new PlayerConfig();
		final MainController main = KeyboardQueueTestSupport.allocate(MainController.class);
		final Select select = KeyboardQueueTestSupport.allocate(Select.class);
		final BarManager manager;
		volatile Thread published;

		Fixture() throws Exception {
			select.fixture = this;
			player.validate();
			player.setRandomSelect(false);
			var config = new Config();
			config.setShowNoSongExistingBar(true);
			var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
			set(resource, PlayerResource.class, "config", config);
			set(resource, PlayerResource.class, "pconfig", player);
			set(main, MainController.class, "player", player);
			set(select, MainState.class, "main", main);
			set(select, MainState.class, "resource", resource);
			var song = new SongData();
			song.setTitle("request");
			song.setSha256("a".repeat(64));
			song.setPath("request.bms");
			set(select, MusicSelector.class, "songdb", Proxy.newProxyInstance(SelectExceptionSafetyTest.class.getClassLoader(),
					new Class<?>[] { SongDatabaseAccessor.class }, (proxy, method, arguments) -> {
						if (method.getReturnType() == SongData[].class) {
							return arguments.length == 1 && arguments[0] instanceof String[] hashes && Arrays.asList(hashes).contains(song.getSha256())
									? new SongData[] { song } : new SongData[0];
						}
						if (method.getReturnType().isArray()) return java.lang.reflect.Array.newInstance(method.getReturnType().getComponentType(), 0);
						return null;
					}));
			set(select, MusicSelector.class, "scorecache", new ScoreDataCache() {
				@Override protected ScoreData readScoreDatasFromSource(SongData s, int lnmode) { return null; }
				@Override protected void readScoreDatasFromSource(ScoreDatabaseAccessor.ScoreDataCollector c, SongData[] songs, int lnmode) { }
			});
			manager = new BarManager(select);
			set(select, MusicSelector.class, "manager", manager);
			var table = new TableData();
			table.setName("courses");
			set(manager, BarManager.class, "courses", new TableBar(select, table, null));
			set(manager, BarManager.class, "commands", new Bar[0]);
		}
	}

	private static final class Published extends RuntimeException { }

	/** Stops publishing before graphics and the background loader. */
	private static final class Select extends MusicSelector {
		Fixture fixture;
		Runnable moved;
		private Select() { super(null, false); }
		@Override public void selectedBarMoved() { if (moved != null) moved.run(); else super.selectedBarMoved(); }
		@Override public BarRenderer getBarRender() { fixture.published = Thread.currentThread(); throw new Published(); }
		@Override public void play(SystemSoundManager.SoundType sound) { }
	}

	private static void set(Object object, Class<?> type, String field, Object value) throws Exception {
		KeyboardQueueTestSupport.set(object, type, field, value);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

package bms.player.beatoraja.select;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.KeyInputLog;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.ir.RankingDataCache;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.FloatArray;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.Arrays;

/** Saves the records of a course and finds them again from the selection screen. */
public final class CourseRecordTest {
	private static final String HEADER = "#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n";
	/** A long note whose type is left to the player, and a note. */
	private static final String LONG_NOTE = HEADER + "#00159:0101\n#00219:01\n";

	private final Path directory;
	private final Config config = new Config();
	private final PlayerConfig player = new PlayerConfig();
	private final RankingDataCache rankings = new RankingDataCache();
	private final PlayDataAccessor data;
	private final PlayerResource resource;
	private final GameContext main;
	private final PlayStarter starter;
	private final PrimaryScoreDataCache cache;

	private CourseRecordTest(Path directory) throws Exception {
		this.directory = directory;
		config.setPlayerpath(directory.toString());
		config.setPlayername("test");
		Files.createDirectories(directory.resolve("test"));
		data = new PlayDataAccessor(config);
		resource = new PlayerResource(stub(AudioDriver.class, name -> null), config, player);
		var input = KeyboardQueueTestSupport.input(player.getPlayConfig(Mode.BEAT_7K).getKeyboardConfig());
		main = stub(GameContext.class, name -> switch (name) {
			case "getPlayDataAccessor" -> data;
			case "getPlayerResource" -> resource;
			case "getPlayerConfig" -> player;
			case "getConfig" -> config;
			case "getIRStatus" -> new IRStatus[]{new IRStatus(null, null, null)};
			case "getRankingDataCache" -> rankings;
			case "getInputProcessor" -> input;
			default -> null;
		});
		starter = new PlayStarter(main, resource, player, null, new SelectedRanking(main, player, new TimerManager()), () -> PlaySide.P1);
		cache = new PrimaryScoreDataCache(data, player);
	}

	public static void main(String[] args) throws Exception {
		Path directory = Files.createTempDirectory("course-record-");
		try {
			run(directory);
		} finally {
			TestFiles.deleteTree(directory);
		}
		System.out.println("CourseRecordTest passed (misses of a failed course, LN mode and note count of the course, course replay)");
		System.exit(0);
	}

	/** Keeps the databases out of the method that deletes the folder. */
	private static void run(Path directory) throws Exception {
		var test = new CourseRecordTest(directory);
		test.missesOfAFailedCourse();
		for (int chosen = 0; chosen < 3; chosen++) {
			test.longNoteMode(CourseDataConstraint.LN, 0, chosen);
			test.longNoteMode(CourseDataConstraint.CN, 1, chosen);
			test.longNoteMode(CourseDataConstraint.HCN, 2, chosen);
			test.longNoteMode(null, chosen, chosen);
		}
	}

	/** The notes of the charts that were not reached count as misses once. */
	private void missesOfAFailedCourse() throws Exception {
		var course = course(new CourseDataConstraint[0], HEADER + "#00119:01\n#00219:01\n", HEADER + "#00119:01\n#00219:01\n#00319:01\n",
				HEADER + "#00119:01\n");
		start(course, BMSPlayerMode.PLAY);
		prepare();
		finishSong(0);
		var unplayed = Class.forName("bms.player.beatoraja.result.CourseScoreAccumulator").getDeclaredMethod("addUnplayedCharts", PlayerResource.class);
		unplayed.setAccessible(true);
		unplayed.invoke(null, resource);
		new CourseResult(main).updateScoreDatabase();
		var best = data.readScoreData(hashes(course), false, 0, 0, course.getConstraint());
		check(best != null && best.getMinbp() == 1 + 3 + 1, "Misses of a failed course : " + (best != null ? best.getMinbp() : null));
	}

	/** A course that names its LN mode keeps its records there, whatever the player has chosen. */
	private void longNoteMode(CourseDataConstraint constraint, int played, int chosen) throws Exception {
		final String name = constraint + " with the player on " + chosen + " : ";
		var course = course(constraint != null ? new CourseDataConstraint[]{constraint} : new CourseDataConstraint[0], LONG_NOTE, LONG_NOTE);
		player.setLnmode(chosen);
		for (var song : course.getSong()) check(cache.readScoreData(song, played) == null, name + "Nothing is played yet");
		start(course, BMSPlayerMode.PLAY);
		var replays = new ReplayData[2];
		int notes = 0;
		for (int i = 0; i < 2; i++) {
			prepare();
			check(resource.getBMSModel().getLnmode() == 0 && player.getLnmode() == played, name + "Play uses the LN mode of the course");
			notes += resource.getBMSModel().getTotalNotes();
			resource.setMaxcombo(notes);
			finishSong(100);
			replays[i] = new ReplayData();
			replays[i].sha256 = resource.getBMSModel().getSHA256();
			replays[i].keylog = new KeyInputLog[]{new KeyInputLog(2_000_000, 0, true)};
			resource.nextCourse();
		}
		// An undefined long note is one note as LN and two as CN or HCN.
		check(notes == (played == 0 ? 4 : 6), name + "Notes of the played charts : " + notes);
		check(resource.getCourseScoreData().getNotes() == notes, name + "The course counts the notes that were played : " + resource.getCourseScoreData().getNotes());
		check(resource.getCourseScoreData().getClear() == ClearType.Max.id, name + "Keeping the combo through the course is a full combo");
		new CourseResult(main).updateScoreDatabase();
		check(data.wrireReplayData(replays, resource.getCourseBMSModels(), player.getLnmode(), 0, resource.getConstraint()), name + "Replay is saved");
		var saved = data.readScoreData(hashes(course), true, played, 0, course.getConstraint());
		check(saved != null && saved.getNotes() == notes, name + "The score is saved under the played LN mode");
		var ranking = new RankingData();
		rankings.put(course, player.getLnmode(), ranking);
		starter.refreshPlayedScores(cache);

		check(player.getLnmode() == chosen, name + "Playing the course does not change the LN mode of the player");
		for (var song : course.getSong()) check(cache.readScoreData(song, played) != null, name + "The scores of the charts are read again");
		var bar = new GradeBar(course);
		loadContents(bar);
		check(bar.getScore() != null, name + "The selection screen finds the score");
		check(bar.existsReplay(0), name + "The selection screen finds the replay");
		var selected = new SelectedRanking(main, player, new TimerManager());
		selected.selectionChanged(bar);
		check(selected.get() == ranking, name + "The selection screen finds the ranking");

		start(course, BMSPlayerMode.REPLAY_1);
		prepare();
		check(resource.getPlayMode().mode == BMSPlayerMode.Mode.REPLAY, name + "The replay starts");
		check(player.getLnmode() == played && resource.getBMSModel().getLntype() == played, name + "The replay uses the LN mode of the course");
		for (int i = 0; i < 2; i++) {
			if (i > 0) prepare();
			finishSong(100);
			resource.nextCourse();
		}
		check(resource.getCourseScoreData() != null, name + "The replay has a result");
		new CourseResult(main).updateScoreDatabase();
		check(data.readScoreData(hashes(course), true, played, 0, course.getConstraint()).getPlaycount() == 1, name + "Watching a replay is not a play");
		starter.refreshPlayedScores(cache);
		check(player.getLnmode() == chosen, name + "Watching a replay does not change the LN mode of the player");
	}

	private void loadContents(Bar bar) throws Exception {
		var selector = KeyboardQueueTestSupport.allocate(MusicSelector.class);
		KeyboardQueueTestSupport.set(selector, MainState.class, "main", main);
		KeyboardQueueTestSupport.set(selector, MainState.class, "resource", resource);
		KeyboardQueueTestSupport.set(selector, MusicSelector.class, "scorecache", cache);
		var bars = new BarManager(selector);
		bars.currentsongs = new Bar[]{bar};
		KeyboardQueueTestSupport.set(selector, MusicSelector.class, "manager", bars);
		// The bar is selected before its replays are looked up.
		selector.execute(MusicSelectCommand.RESET_REPLAY);
		selector.selectLoadedReplay();
		check(selector.getSelectedReplay() == -1, "No replay is known yet");
		new BarManager.BarContentsLoaderThread(selector, new Bar[]{bar}).run();
		selector.selectLoadedReplay();
		check(selector.getSelectedReplay() == 0, "The replay is selected once it is known");
		selector.setSelectedReplay(2);
		selector.selectLoadedReplay();
		check(selector.getSelectedReplay() == 2, "A chosen replay stays selected");
	}

	/** Ends the song with one PGREAT, one POOR and the given gauge. */
	private void finishSong(float value) throws Exception {
		var gauge = AbstractGrooveGauge.create(resource.getBMSModel(), player.getGauge(), resource.getGaugeConditions(), BMSPlayerRule.Beatoraja_7);
		var log = new FloatArray[gauge.getGaugeTypeLength()];
		for (int i = 0; i < log.length; i++) log[i] = FloatArray.with(100, value);
		resource.setGauge(log);
		resource.setGrooveGauge(gauge);
		var score = new ScoreData(Mode.BEAT_7K);
		score.setSha256(resource.getBMSModel().getSHA256());
		score.setNotes(resource.getBMSModel().getTotalNotes());
		score.setPassnotes(2);
		score.setEpg(1);
		score.setLpr(1);
		score.setCombo(1);
		score.setMinbp(1);
		score.setClear(ClearType.Failed.id);
		score.setRule(BMSPlayerRule.Beatoraja_7);
		resource.setScoreData(score);
		var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
		save.setAccessible(true);
		save.invoke(new MusicResult(main));
		resource.addCourseGauge(log);
	}

	private void prepare() {
		PlayTestSupport.prepareChart(resource, data, main.getInputProcessor());
	}

	private void start(CourseData course, BMSPlayerMode mode) {
		check(starter.loadCourse(mode, new GradeBar(course)), "Course loads");
	}

	private static String[] hashes(CourseData course) {
		return Arrays.stream(course.getSong()).map(SongData::getSha256).toArray(String[]::new);
	}

	private int files;

	private CourseData course(CourseDataConstraint[] constraint, String... charts) throws Exception {
		var songs = new SongData[charts.length];
		for (int i = 0; i < charts.length; i++) {
			var file = directory.resolve("song" + files++ + ".bme");
			Files.writeString(file, charts[i] + "#TITLE " + files + "\n");
			songs[i] = new SongData(ChartDecoder.getDecoder(file).decode(new ChartInformation(file, 0, null)), false);
			songs[i].setPath(file.toString());
		}
		var course = new CourseData();
		course.setName("test");
		course.setSong(songs);
		course.setConstraint(constraint);
		return course;
	}

	private static <T> T stub(Class<T> type, java.util.function.Function<String, Object> values) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
			var value = values.apply(method.getName());
			if (value != null) return value;
			var result = method.getReturnType();
			if (result == boolean.class) return false;
			if (result == float.class) return 0f;
			if (result == int.class) return 0;
			if (result == long.class) return 0L;
			return null;
		}));
	}

	private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

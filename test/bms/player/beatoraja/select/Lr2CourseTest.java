package bms.player.beatoraja.select;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.*;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.ir.RankingDataCache;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.FloatArray;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.List;

/** Starts, scores and replays courses with LR2 as the primary rule. */
public final class Lr2CourseTest {
	private static final String HEADER = "#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n";
	private static final String NOTES = HEADER + "#00119:01\n#00219:01\n";

	private final Path directory = Files.createTempDirectory("lr2-course-");
	private final Config config = new Config();
	private final PlayerConfig player = new PlayerConfig();
	private final PlayDataAccessor data;
	private final PlayerResource resource;
	private final GameContext main;
	private final PlayStarter starter;
	private final PrimaryScoreDataCache cache;

	private Lr2CourseTest() throws Exception {
		config.setPlayerpath(directory.toString());
		config.setPlayername("test");
		Files.createDirectories(directory.resolve("test"));
		data = new PlayDataAccessor(config);
		var audio = stub(AudioDriver.class, name -> null);
		resource = new PlayerResource(audio, config, player);
		var rankings = new RankingDataCache();
		var input = KeyboardQueueTestSupport.input(player.getPlayConfig(Mode.BEAT_7K).getKeyboardConfig());
		main = stub(GameContext.class, name -> switch (name) {
			case "getPlayDataAccessor" -> data;
			case "getPlayerResource" -> resource;
			case "getPlayerConfig" -> player;
			case "getConfig" -> config;
			case "getIRStatus" -> new IRStatus[0];
			case "getRankingDataCache" -> rankings;
			case "getInputProcessor" -> input;
			default -> null;
		});
		starter = new PlayStarter(main, resource, player, null, new SelectedRanking(main, player, new TimerManager()), () -> PlaySide.P1);
		cache = new PrimaryScoreDataCache(data, player);
		player.setPrimaryScoringRule(Mode.BEAT_7K, SecondaryScoringRule.LR2);
	}

	public static void main(String[] args) throws Exception {
		var test = new Lr2CourseTest();
		test.eligibility();
		test.optionsAndRestore();
		test.scoresAndReplay();
		System.out.println("Lr2CourseTest passed (eligibility, fixed options, separate records, replay)");
		System.exit(0);
	}

	private void eligibility() throws Exception {
		player.setGauge(EASY);
		expect(true, "Plain course", course(NOTES, NOTES));
		expect(true, "Gauge constraint is ignored", course(new CourseDataConstraint[]{CourseDataConstraint.CLASS, CourseDataConstraint.GAUGE_7KEYS}, NOTES));
		expect(true, "NO SPEED stays compatible", course(new CourseDataConstraint[]{CourseDataConstraint.CLASS, CourseDataConstraint.NO_SPEED}, NOTES));
		for (var constraint : new CourseDataConstraint[]{CourseDataConstraint.CN, CourseDataConstraint.HCN,
				CourseDataConstraint.NO_GOOD, CourseDataConstraint.NO_GREAT}) {
			expect(false, "Constraint " + constraint, course(new CourseDataConstraint[]{CourseDataConstraint.CLASS, constraint}, NOTES));
		}
		expect(false, "One CN chart changes the whole course", course(NOTES, HEADER + "#LNMODE 2\n#00159:0101\n"));
		player.setLnmode(1);
		expect(true, "Undefined LN is played as LN", course(NOTES, HEADER + "#00159:0101\n"));
		player.setLnmode(0);
		player.setLongnoteMode(1);
		expect(false, "LN modifier", course(NOTES));
		player.setLongnoteMode(0);
		player.setGauge(EXHARD);
		expect(false, "EXHARD", course(NOTES));
		player.setGauge(ASSISTEASY);
		expect(false, "ASSIST EASY in an ordinary course", course(NOTES));
		expect(true, "ASSIST EASY becomes GROOVE in a dan", course(new CourseDataConstraint[]{CourseDataConstraint.CLASS}, NOTES));
		player.setGauge(NORMAL);
		player.setPrimaryScoringRule(Mode.BEAT_7K, SecondaryScoringRule.BEATORAJA);
		var ordinary = course(NOTES);
		start(ordinary, BMSPlayerMode.PLAY);
		check(resource.getCourseScoring() == null && prepare() == BMSPlayerRule.Beatoraja_7, "beatoraja stays the default");
		player.setPrimaryScoringRule(Mode.BEAT_7K, SecondaryScoringRule.LR2);
		start(ordinary, BMSPlayerMode.AUTOPLAY);
		check(resource.getCourseScoring() == null && prepare() == BMSPlayerRule.Beatoraja_7, "Autoplay uses beatoraja");
		starter.refreshPlayedScores(cache);
	}

	private void expect(boolean lr2, String message, CourseData course) {
		check((cache.courseRule(course) == SecondaryScoringRule.LR2) == lr2, "Selection: " + message);
		start(course, BMSPlayerMode.PLAY);
		check(resource.getCourseScoring().isStandard() != lr2, "Start: " + message + ": " + resource.getCourseScoring());
		int songs = course.getSong().length;
		for (int i = 0; i < songs; i++) {
			check((prepare() == BMSPlayerRule.LunaticRave2) == lr2, "Song " + (i + 1) + ": " + message);
			check(resource.nextCourse() == (i + 1 < songs), "Next song");
		}
		starter.refreshPlayedScores(cache);
	}

	private void optionsAndRestore() throws Exception {
		player.setGauge(NORMAL);
		for (var grade : new CourseDataConstraint[]{CourseDataConstraint.MIRROR, CourseDataConstraint.RANDOM}) {
			player.setRandom(grade == CourseDataConstraint.MIRROR ? 1 : 2);
			player.setLnmode(1);
			start(course(new CourseDataConstraint[]{grade}, HEADER + "#00159:0101\n"), BMSPlayerMode.PLAY);
			check(player.getRandom() == 0 && player.getLnmode() == 0, "A dan is fixed to the original lanes and LN");
			check(resource.getCourseBMSModels()[0].getTotalNotes() == 1, "The course counts an undefined LN as one note");
			starter.refreshPlayedScores(cache);
			check(player.getRandom() == (grade == CourseDataConstraint.MIRROR ? 1 : 2) && player.getLnmode() == 1,
					"Options return with the selection screen");
		}
		player.setRandom(2);
		start(course(NOTES), BMSPlayerMode.PLAY);
		check(player.getRandom() == 2, "An ordinary course keeps lane options");
		starter.refreshPlayedScores(cache);
		player.setRandom(1);
		player.setGauge(EXHARD);
		start(course(new CourseDataConstraint[]{CourseDataConstraint.MIRROR}, NOTES), BMSPlayerMode.PLAY);
		check(player.getRandom() == 1, "A dan that falls back to beatoraja keeps MIRROR");
		starter.refreshPlayedScores(cache);
		player.setGauge(NORMAL);
		player.setRandom(0);
		player.setLnmode(0);
	}

	private void scoresAndReplay() throws Exception {
		var grade = new CourseDataConstraint[]{CourseDataConstraint.CLASS};
		var dan = course(grade, NOTES, NOTES.replace("#00219", "#00319"));
		var hashes = java.util.Arrays.stream(dan.getSong()).map(SongData::getSha256).toArray(String[]::new);
		start(dan, BMSPlayerMode.PLAY);
		var replays = new ReplayData[2];
		float carried = 100;
		for (int i = 0; i < 2; i++) {
			prepare();
			var gauge = AbstractGrooveGauge.create(resource.getBMSModel(), player.getGauge(), resource.getGaugeConditions(), BMSPlayerRule.LunaticRave2);
			check(Math.abs(gauge.getValue() - carried) < 1e-4, "Gauge carries over");
			gauge.update(4);
			carried = gauge.getValue();
			finishSong(gauge);
			replays[i] = new ReplayData();
			replays[i].primaryScoringRuleId = "lr2";
			replays[i].requestedPrimaryScoringRuleId = "lr2";
			replays[i].gauge = player.getGauge();
			replays[i].sha256 = hashes[i];
			replays[i].keylog = new bms.player.beatoraja.input.KeyInputLog[]{new bms.player.beatoraja.input.KeyInputLog(2_000_000, 0, true)};
			resource.nextCourse();
		}
		check(Math.abs(carried - 94) < 1e-4, "Two POORs of a dan");
		var models = resource.getCourseBMSModels();
		new CourseResult(main).updateScoreDatabase();
		var best = data.readRuleCourseBest(SecondaryScoringRule.LR2, hashes, 0, grade);
		check(best != null && best.getExscore() == 4 && best.getNotes() == 4 && best.getMinbp() == 2
				&& best.getClear() == ClearType.Normal.id && best.getRule() == BMSPlayerRule.LunaticRave2, "LR2 course record");
		check(data.readScoreData(hashes, false, 0, 0, grade) == null, "The beatoraja course record is untouched");
		check(data.readRuleCourseBest(SecondaryScoringRule.LR2, hashes, 0, new CourseDataConstraint[0]) == null,
				"An ordinary course of the same songs has its own record");
		var song = data.readRuleBest(SecondaryScoringRule.LR2, hashes[0], 0);
		check(song != null && song.getExscore() == 2 && song.getClear() == ClearType.NoPlay.id, "Song best without a gauge lamp");
		var canonical = data.readScoreData(hashes[0], false, 0);
		check(canonical != null && canonical.getExscore() == 1 && canonical.getClear() == ClearType.NoPlay.id,
				"The beatoraja result judged alongside has no gauge lamp either");
		starter.refreshPlayedScores(cache);

		check(data.wrireReplayData(replays, models, 0, 0, grade), "Course replay is saved");
		player.setPrimaryScoringRule(Mode.BEAT_7K, SecondaryScoringRule.BEATORAJA);
		start(dan, BMSPlayerMode.REPLAY_1);
		check(prepare() == BMSPlayerRule.LunaticRave2, "First song of an LR2 course replay");
		resource.nextCourse();
		check(prepare() == BMSPlayerRule.LunaticRave2, "Second song of an LR2 course replay");
		player.setPrimaryScoringRule(Mode.BEAT_7K, SecondaryScoringRule.LR2);

		// A failed dan is recorded as failed, with the unplayed notes in the denominator.
		var failed = course(grade, NOTES.replace("#00119", "#00118"), NOTES);
		start(failed, BMSPlayerMode.PLAY);
		prepare();
		var gauge = AbstractGrooveGauge.create(resource.getBMSModel(), HARD, resource.getGaugeConditions(), BMSPlayerRule.LunaticRave2);
		for (int i = 0; i < 20; i++) gauge.update(4);
		finishSong(gauge);
		new CourseResult(main).updateScoreDatabase();
		best = data.readRuleCourseBest(SecondaryScoringRule.LR2, java.util.Arrays.stream(failed.getSong()).map(SongData::getSha256)
				.toArray(String[]::new), 0, grade);
		check(best.getClear() == ClearType.Failed.id && best.getNotes() == 4, "Failed dan");
	}

	/** Saves one PGREAT and one POOR through the result screen. */
	private void finishSong(AbstractGrooveGauge gauge) throws Exception {
		var log = new FloatArray[gauge.getGaugeTypeLength()];
		for (int i = 0; i < log.length; i++) log[i] = FloatArray.with(100, gauge.getValue(i));
		resource.setGauge(log);
		resource.setGrooveGauge(gauge);
		resource.setScoreData(score(BMSPlayerRule.LunaticRave2, 1, 0));
		var standard = score(BMSPlayerRule.Beatoraja_7, 0, 1);
		standard.setClear(ClearType.Normal.id);
		resource.setAlternateResultScores(List.of(new PlayerResource.AlternateResultScore("beatoraja", "beatoraja", standard, null, null)));
		var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
		save.setAccessible(true);
		save.invoke(new MusicResult(main));
		resource.addCourseGauge(log);
	}

	private ScoreData score(BMSPlayerRule rule, int pg, int gr) {
		var score = new ScoreData(Mode.BEAT_7K);
		score.setSha256(resource.getBMSModel().getSHA256());
		score.setNotes(2);
		score.setPassnotes(2);
		score.setEpg(pg);
		score.setEgr(gr);
		score.setLpr(1);
		score.setCombo(1);
		score.setMinbp(1);
		score.setClear(ClearType.Failed.id);
		score.setRule(rule);
		return score;
	}

	private BMSPlayerRule prepare() {
		return PlayTestSupport.prepareChart(resource, data, main.getInputProcessor());
	}

	private void start(CourseData course, BMSPlayerMode mode) {
		check(starter.loadCourse(mode, new GradeBar(course)), "Course loads");
	}

	private int files;

	private CourseData course(String... charts) throws Exception {
		return course(new CourseDataConstraint[0], charts);
	}

	private CourseData course(CourseDataConstraint[] constraint, String... charts) throws Exception {
		var songs = new SongData[charts.length];
		for (int i = 0; i < charts.length; i++) {
			var file = directory.resolve("song" + files++ + ".bme");
			Files.writeString(file, charts[i]);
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

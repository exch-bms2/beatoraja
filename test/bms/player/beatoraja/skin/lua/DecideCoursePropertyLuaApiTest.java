package bms.player.beatoraja.skin.lua;

import java.lang.reflect.Array;
import java.util.HashMap;
import java.util.Map;
import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.select.ScoreDataCache;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.FloatArray;
import org.luaj.vm2.*;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

public final class DecideCoursePropertyLuaApiTest {
    public static void main(String[] args) throws Exception {
        verifyDecide();
        verifyCourse(false);
        verifyCourse(true);
        verifyTargets();
        System.out.println("DecideCoursePropertyLuaApiTest passed");
    }

    private static void verifyDecide() throws Exception {
        var f = fixture();
        var song = f.course.getSong()[0]; f.resource.setSongdata(song);
        var pc = f.player.getPlayConfig(Mode.BEAT_7K).getPlayconfig();
        var api = api(new MusicDecide(f.main));
        for (boolean enabled : new boolean[]{true, false}) {
            pc.setEnableConstant(enabled);
            eq(index(api, 400), enabled ? 1 : 0, "decide CONSTANT ID");
            check(api.get("option").call(value(400)).toboolean() == enabled, "decide CONSTANT boolean ID");
            check(api.get("option").call(value("constant")).toboolean() == enabled, "decide CONSTANT name");
        }
        f.player.setLnmode(2);
        for (int i = 0; i < 3; i++) {
            song.setFeature(new int[]{SongData.FEATURE_LONGNOTE, SongData.FEATURE_CHARGENOTE, SongData.FEATURE_HELLCHARGENOTE}[i]);
            eq(index(api, 308), i, "chart-defined LN mode");
        }
        song.setFeature(SongData.FEATURE_UNDEFINEDLN);
        eq(index(api, 308), 2, "undefined LN follows player preference");
        var rival = score(2, 3); rival.setPlayer("Chosen rival");
        f.resource.setRivalScoreData(rival);
        var staleTarget = score(2, 4); staleTarget.setPlayer("Old target");
        f.resource.setTargetScoreData(staleTarget);
        eq(text(api, 1), "Chosen rival", "decide reads chosen rival, not an old target");
        eq(text(api, "rival"), "Chosen rival", "rival name alias");
        f.resource.setRivalScoreData(null);
        eq(text(api, 1), "", "no chosen rival");
        var options = new ReplayData(); options.randomoption = 2; options.randomoption2 = 8; options.doubleoption = 1;
        f.player.setRandom(0); f.player.setRandom2(0); f.player.setDoubleoption(0);
        f.resource.setChartOption(options);
        eq(index(api, 42), 2, "replicated 1P option");
        eq(index(api, 43), 8, "replicated 2P option");
        eq(index(api, 54), 1, "replicated DP option");
        f.resource.setChartOption(null);
        f.player.setRandom(1); f.player.setRandom2(3); f.player.setDoubleoption(2);
        eq(index(api, 42), 1, "ordinary 1P setting remains available");
        eq(index(api, 43), 3, "ordinary 2P setting remains available");
        eq(index(api, 54), 2, "ordinary DP setting remains available");
        eq(text(api, "title"), "Course", "course decide title remains a course title");
    }

    private static void verifyCourse(boolean failedEarly) throws Exception {
        var f = fixture();
        int[][] times = {{-10, 0}, {10, 20}, {30, 40}};
        int stages = failedEarly ? 2 : 3;
        var update = MusicResult.class.getDeclaredMethod("updateScoreDatabase"); update.setAccessible(true);
        var music = new MusicResult(f.main);
        for (int i = 0; i < stages; i++) {
            set(f.resource, PlayerResource.class, "courseindex", i);
            // Actual played models differ from the preparation models stored in course[].
            var played = model(i, times[i], true);
            set(f.resource, PlayerResource.class, "model", played);
            f.resource.setSongdata(f.course.getSong()[i]);
            var songScore = score(2, 4);
            long duration = (Math.abs(times[i][0]) + Math.abs(times[i][1])) * 1000L;
            songScore.setTotalDuration(duration); songScore.setAvgjudge(duration / 2);
            f.resource.setScoreData(songScore);
            update.invoke(music);
            int[] bins = f.resource.getCourseTimingDistribution();
            eq(java.util.Arrays.stream(bins).sum(), (i + 1) * 2, "every played stage publishes its histogram");
            f.resource.setCourseTimingDistribution(music.getTimingDistribution().getTimingDistribution());
            eq(java.util.Arrays.stream(f.resource.getCourseTimingDistribution()).sum(), (i + 1) * 2, "replacing a stage does not double count");
            bins[0] = 123;
            eq(f.resource.getCourseTimingDistribution()[0], 0, "histogram getter returns an independent aggregate");
        }
        if (failedEarly) {
            var score = f.resource.getCourseScoreData();
            score.setTotalDuration(score.getTotalDuration() + 2_000_000L); // Existing unplayed-note penalty.
            score.setClear(ClearType.Failed.id);
        }
        f.resource.setMaxcombo(stages * 2);
        var course = new SilentCourseResult(f.main);
        course.updateScoreDatabase();
        var api = api(course);
        eq(number(api, "score"), stages * 4, "course score, not last-song score");
        eq(number(api, "target_score"), 12, "MAX target covers all stages, including unplayed stages");
        near(floating(api, "target_rate"), 1, "course MAX target rate");
        near(floating(api, "targetscorerate_now"), 1, "course MAX current target rate");
        eq(number(api, "diff_exscore"), stages * 4 - 12, "course target difference after aggregate target update");
        eq(text(api, "target"), "MAX", "course target label");
        near(floating(api, 372), failedEarly ? 340 : 18.333, "course average absolute timing");
        near(floating(api, 374), failedEarly ? 5 : 15, "combined signed timing mean");
        near(floating(api, 376), Math.sqrt(failedEarly ? 125 : 291.6666667), "combined timing standard deviation");
        eq(java.util.Arrays.stream(course.getTimingDistribution().getTimingDistribution()).sum(), stages * 2, "unplayed stages add no fake timing samples");
        near(floating(api, "rate_exscore"), stages / 3.0, "course EX score rate remains correct");
        if (!failedEarly) {
            check(api.get("option").call(value(1336)).toboolean(), "course MAX tie uses aggregate score");
            f.player.setTargetid("RATE_75");
            course.updateScoreDatabase();
            eq(number(api, "target_score"), 9, "course percentage target");
            near(floating(api, "targetscorerate_now"), .75, "changed course current target rate");
            eq(number(api, "diff_exscore"), 3, "changed course target difference");
            check(api.get("option").call(value(336)).toboolean(), "course target update uses aggregate score");
            check(!api.get("option").call(value(1336)).toboolean(), "final-song score cannot produce a false tie");
        }

        var songRanking = ranking("Song ranking", 4, 2);
        var courseRanking = ranking("Course ranking", 11, 7);
        f.cache.put(f.course, f.player.getLnmode(), courseRanking);
        f.resource.setRankingData(songRanking);
        course.prepare();
        check(course.getRankingData() == courseRanking, "course preparation selects course cache");
        eq(text(api, 120), "Course ranking", "ranking property displays course data");
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        course.prepare();
        check(course.getRankingData() != songRanking, "missing course cache never falls back to last song");
        check(f.cache.get(f.course, f.player.getLnmode()) == course.getRankingData(), "new course ranking is cached");
        f.resource.clear();
        check(f.resource.getCourseTimingDistribution() == null, "new play clears course timing snapshots");
    }

    private static void verifyTargets() throws Exception {
        var f = fixture();
        f.resource.setCourseScoreData(score(6, 10));
        var old = score(6, 8);
        eq(TargetProperty.getTargetProperty("MAX").getCourseTarget(f.main, old).getExscore(), 12, "course MAX");
        eq(TargetProperty.getTargetProperty("RATE_75").getCourseTarget(f.main, old).getExscore(), 9, "course fixed rate");
        eq(TargetProperty.getTargetProperty("RANK_NEXT").getCourseTarget(f.main, old).getExscore(), 9, "next rank uses course previous best");
        eq(TargetProperty.getTargetProperty("MAX").getTarget(f.main).getExscore(), 4, "single-song target is unchanged");
        var ranking = ranking("Course IR", 11, 7, 3);
        f.cache.put(f.course, f.player.getLnmode(), ranking);
        f.resource.setRankingData(ranking("Song IR", 4));
        eq(TargetProperty.getTargetProperty("IR_RANK_2").getCourseTarget(f.main, old).getExscore(), 7, "IR rank reads course ranking");
        eq(TargetProperty.getTargetProperty("IR_NEXT_1").getCourseTarget(f.main, old).getExscore(), 11, "IR next uses course best");
        eq(TargetProperty.getTargetProperty("IR_RANKRATE_50").getCourseTarget(f.main, old).getExscore(), 7, "IR percentile");
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        eq(TargetProperty.getTargetProperty("IR_RANK_1").getCourseTarget(f.main, old).getPlayer(), "NO DATA", "missing course IR does not use last-song IR");

        installRivals(f);
        eq(TargetProperty.getTargetProperty("RIVAL_1").getCourseTarget(f.main, old).getExscore(), 6, "rival sums every stage");
        eq(TargetProperty.getTargetProperty("RIVAL_RANK_1").getCourseTarget(f.main, old).getExscore(), 9, "rival ranking uses aggregated scores");
        f.resource.getCourseScoreData().setNotes(0);
        eq(TargetProperty.getTargetProperty("MAX").getCourseTarget(f.main, old).getExscore(), 0, "empty course target");
        var course = new SilentCourseResult(f.main);
        f.resource.getCourseScoreData().setTotalDuration(0);
        course.updateScoreDatabase();
        near(floating(api(course), 372), 0, "zero-note average is finite");
        near(floating(api(course), "target_rate"), 0, "zero-note target rate is finite");
    }

    private static void installRivals(Fixture f) throws Exception {
        var record = Class.forName(RivalDataAccessor.class.getName() + "$RivalData");
        var constructor = record.getDeclaredConstructor(PlayerInformation.class, ScoreDataCache.class); constructor.setAccessible(true);
        var values = Array.newInstance(record, 2);
        for (int i = 0; i < 2; i++) {
            var info = new PlayerInformation(); info.setName("Rival " + i);
            Map<String, ScoreData> scores = new HashMap<>();
            for (var song : f.course.getSong()) scores.put(song.getSha256(), score(2, i + 2));
            var cache = new ScoreDataCache() {
                @Override protected ScoreData readScoreDatasFromSource(SongData song, int lnmode) { return scores.get(song.getSha256()); }
                @Override protected void readScoreDatasFromSource(ScoreDatabaseAccessor.ScoreDataCollector collector, SongData[] songs, int lnmode) { throw new AssertionError(); }
            };
            Array.set(values, i, constructor.newInstance(info, cache));
        }
        var rivals = allocate(RivalDataAccessor.class); set(rivals, RivalDataAccessor.class, "rivals", values);
        set(f.main, MainController.class, "rivals", rivals);
    }

    private static Fixture fixture() throws Exception {
        var f = new Fixture();
        f.player = new PlayerConfig(); f.player.setTargetid("MAX");
        f.resource = allocate(PlayerResource.class);
        set(f.resource, PlayerResource.class, "pconfig", f.player);
        var config = new Config(); config.setAudioConfig(new AudioConfig());
        set(f.resource, PlayerResource.class, "config", config);
        set(f.resource, PlayerResource.class, "courseReplay", new com.badlogic.gdx.utils.Array<ReplayData>());
        set(f.resource, PlayerResource.class, "coursegauge", new com.badlogic.gdx.utils.Array<FloatArray[]>());
        f.models = new BMSModel[]{model(0, new int[]{0, 0}, false), model(1, new int[]{0, 0}, false), model(2, new int[]{0, 0}, false)};
        set(f.resource, PlayerResource.class, "course", f.models);
        set(f.resource, PlayerResource.class, "model", f.models[0]);
        f.course = new CourseData(); f.course.setName("Course");
        SongData[] songs = new SongData[3];
        for (int i = 0; i < songs.length; i++) {
            songs[i] = new SongData(); songs[i].setMode(7); songs[i].setNotes(2);
            songs[i].setSha256(f.models[i].getSHA256()); songs[i].setPath("fixture" + i + ".bms");
        }
        f.course.setSong(songs); f.resource.setCourseData(f.course);
        f.resource.setSongdata(songs[0]); f.resource.setPlayMode(BMSPlayerMode.PLAY);
        var gauge = new GrooveGauge(f.models[0], 2, GaugeProperty.SEVENKEYS);
        FloatArray[] history = new FloatArray[gauge.getGaugeTypeLength()];
        for (int i = 0; i < history.length; i++) history[i] = new FloatArray(new float[]{80});
        f.resource.setGrooveGauge(gauge); f.resource.setGauge(history);
        f.main = allocate(MainController.class);
        set(f.main, MainController.class, "resource", f.resource); set(f.main, MainController.class, "player", f.player);
        set(f.main, MainController.class, "ir", new MainController.IRStatus[0]);
        var database = allocate(TestScoreDatabase.class); database.previousCourse = score(6, 8); database.player = new PlayerData();
        var playData = allocate(PlayDataAccessor.class);
        set(playData, PlayDataAccessor.class, "scoredb", database);
        set(f.main, MainController.class, "playdata", playData);
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        return f;
    }

    private static BMSModel model(int id, int[] times, boolean played) {
        var model = new BMSModel(); model.setMode(Mode.BEAT_7K); model.setSHA256(Integer.toString(id + 1).repeat(64)); model.setTotal(100);
        var line = new TimeLine(0, 1_000_000, Mode.BEAT_7K.key); line.setBPM(120);
        for (int i = 0; i < times.length; i++) { var note = new NormalNote(0); note.setState(played ? 1 : 0); note.setPlayTime(times[i]); line.setNote(i, note); }
        model.setAllTimeLine(new TimeLine[]{line}); return model;
    }
    private static ScoreData score(int notes, int exscore) {
        var score = new ScoreData(Mode.BEAT_7K); score.setNotes(notes); score.setEpg(exscore / 2); score.setEgr(exscore % 2);
        score.setRule(BMSPlayerRule.Beatoraja_7); score.setJudgeAlgorithm(JudgeAlgorithm.Combo); score.setClear(ClearType.Normal.id); score.setMinbp(0);
        return score;
    }
    private static RankingData ranking(String name, int... points) throws Exception {
        var data = new RankingData(); var scores = new IRScoreData[points.length];
        for (int i = 0; i < points.length; i++) { var score = score(6, points[i]); score.setPlayer(name); scores[i] = new IRScoreData(score); }
        set(data, RankingData.class, "scores", scores); set(data, RankingData.class, "irtotal", scores.length); set(data, RankingData.class, "state", RankingData.FINISH); return data;
    }
    private static LuaTable api(MainState state) { var api = new LuaTable(); new MainStatePropertyLuaApiExporter(state).export(api); return api; }
    private static LuaValue value(int id) { return LuaValue.valueOf(id); }
    private static LuaValue value(String name) { return LuaValue.valueOf(name); }
    private static int index(LuaTable api, int id) { return api.get("event_index").call(value(id)).toint(); }
    private static int number(LuaTable api, String name) { return api.get("number").call(value(name)).toint(); }
    private static double floating(LuaTable api, int id) { return api.get("float_number").call(value(id)).todouble(); }
    private static double floating(LuaTable api, String name) { return api.get("float_number").call(value(name)).todouble(); }
    private static String text(LuaTable api, int id) { return api.get("text").call(value(id)).tojstring(); }
    private static String text(LuaTable api, String name) { return api.get("text").call(value(name)).tojstring(); }
    private static void eq(Object actual, Object expected, String message) { check(expected.equals(actual), message + ": expected " + expected + ", got " + actual); }
    private static void near(double actual, double expected, String message) { check(Math.abs(actual - expected) < 0.00001, message + ": expected " + expected + ", got " + actual); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static final class Fixture { PlayerConfig player; PlayerResource resource; MainController main; CourseData course; BMSModel[] models; RankingDataCache cache; }
    private static final class SilentCourseResult extends CourseResult {
        SilentCourseResult(MainController main) { super(main); }
        @Override public String getSound(SystemSoundManager.SoundType type) { return null; }
        @Override public void play(SystemSoundManager.SoundType type, boolean loop) {}
    }
    private static final class TestScoreDatabase extends ScoreDatabaseAccessor {
        ScoreData previousCourse;
        PlayerData player;
        private TestScoreDatabase() throws ClassNotFoundException { super(":memory:"); }
        @Override public ScoreData getScoreData(String hash, int mode) { return hash.length() > 64 ? previousCourse : null; }
        @Override public void setScoreData(ScoreData score) {}
        @Override public PlayerData getPlayerData() { return player; }
        @Override public void setPlayerData(PlayerData player) { this.player = player; }
    }
}

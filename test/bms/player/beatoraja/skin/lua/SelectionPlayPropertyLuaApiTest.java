package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.JudgeManager;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.select.*;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.skin.property.FloatPropertyFactory;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

/** Exercises real property getters and score publication without opening databases or a window. */
public final class SelectionPlayPropertyLuaApiTest {
    public static void main(String[] args) throws Exception {
        verifySelection();
        verifyPlay();
        verifyPlayRates();
        System.out.println("SelectionPlayPropertyLuaApiTest passed");
    }

    private static void verifySelection() throws Exception {
        var config = new PlayerConfig();
        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "pconfig", config);
        var main = allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        set(main, MainController.class, "player", config);
        var selector = allocate(MusicSelector.class);
        set(selector, MainState.class, "main", main);
        set(selector, MainState.class, "resource", resource);
        set(selector, MainState.class, "score", new ScoreDataProperty());
        var manager = allocate(BarManager.class);
        set(manager, BarManager.class, "select", selector);
        set(selector, MusicSelector.class, "manager", manager);
        var song = song(Mode.BEAT_7K, 100);
        song.setTitle("Song title");
        resource.setSongdata(song);
        var first = new SongBar(song);
        var second = new SongBar(song);
        set(manager, BarManager.class, "currentsongs", new Bar[]{first, second});
        var api = api(selector);
        eq(number(api, "score"), Integer.MIN_VALUE, "unloaded selection");
        eq(number(api, "highscore"), 0, "unloaded best");
        var score = score(100, 80, 20);
        score.setCombo(90);
        publish(() -> first.setScore(score));
        eq(number(api, 110), 80, "judgment getter refreshes selection before any score getter");
        eq(number(api, "score"), 180, "background load updates selected score without moving");
        for (String name : new String[]{"highscore", "highscore2"}) {
            eq(number(api, name), 180, name);
        }
        for (String name : new String[]{"best_rate", "bestscorerate", "bestscorerate_now"}) {
            near(floating(api, name), 0.9, name);
        }
        eq(number(api, "best_rate"), 90, "integer best rate");
        eq(number(api, "diff_highscore"), 0, "selection compared to itself");
        near(floating(api, "rate_exscore"), 0.9, "single-song rate is unchanged");
        eq(api.get("text").call(LuaValue.valueOf(10)).tojstring(), "Song title", "single-song title");
        var rival = score(100, 60, 40);
        // Target numbers are only shown while a rival is selected.
        set(selector, MusicSelector.class, "rival", new PlayerInformation());
        publish(() -> first.setRivalScore(rival));
        eq(number(api, "target_score"), 160, "asynchronous rival load");
        eq(number(api, 280), 60, "selection rival judgments");
        near(floating(api, 285), 0.6, "selection rival judgment rate");
        manager.setSelectedPosition(0.5f);
        eq(number(api, "score"), Integer.MIN_VALUE, "moving to unloaded bar clears score");
        eq(number(api, "highscore"), 0, "moving clears previous best");
        near(floating(api, "best_rate"), 0, "moving clears previous best rate");
        publish(() -> first.setScore(score(100, 100, 0)));
        eq(number(api, "score"), Integer.MIN_VALUE, "late load on old bar does not affect selection");
        second.setScore(score(100, 50, 0));
        eq(number(api, "highscore"), 100, "new selected bar publishes its own best");
        second.setScore(null);
        eq(number(api, "highscore"), 0, "clearing score clears best");

        var course = new CourseData();
        course.setName("Course title");
        course.setSong(new SongData[]{song(Mode.BEAT_7K, 50), song(Mode.BEAT_7K, 50)});
        var grade = new GradeBar(course);
        grade.setScore(score);
        set(manager, BarManager.class, "currentsongs", new Bar[]{grade});
        set(manager, BarManager.class, "selectedindex", 0);
        resource.setSongdata(null);
        resource.setCourseData(course);
        near(floating(api, "rate_exscore"), 0.9, "course EX score rate divides by maximum score");
        near(floating(api, "rate_maxcombo"), 0.9, "course combo ratio");
        near(floating(api, "rate_pgreat"), 0.8, "course judgment ratio");
        config.getPlayConfig(Mode.BEAT_7K).getPlayconfig().setHispeed(2.5f);
        verifyHispeed(api, 2.5f);
        verifyTitle(api, "Course title");
        course.getSong()[1].setMode(Mode.POPN_9K.id);
        eq(number(api, "hispeed"), Integer.MIN_VALUE, "mixed-mode course has no single hispeed");
        check(floating(api, "hispeed") == Float.MIN_VALUE, "unavailable float keeps its sentinel");
        course.getSong()[1].setMode(Mode.BEAT_7K.id);
        grade.setScore(null);
        near(floating(api, 147), 0, "course without score");
        grade.setScore(score);
        for (var item : course.getSong()) item.setNotes(0);
        near(floating(api, 147), 0, "zero-note course remains finite");

        var random = new RandomCourseData(); random.setName("Random course");
        set(manager, BarManager.class, "currentsongs", new Bar[]{new RandomCourseBar(random)});
        verifyTitle(api, "Random course");
        var ranking = new RankingData();
        MusicSelectorTestSupport.showRanking(selector, ranking);
        for (int state : new int[]{RankingData.NONE, RankingData.ACCESS, RankingData.FINISH, RankingData.FAIL}) {
            set(ranking, RankingData.class, "state", state);
            check(api.get("option").call(LuaValue.valueOf(608)).toboolean() == (state == RankingData.ACCESS), "IR busy by ID");
            check(api.get("option").call(LuaValue.valueOf("ir_busy")).toboolean() == (state == RankingData.ACCESS), "IR busy by name");
            check(api.get("option").call(LuaValue.valueOf(604)).toboolean() == (state == RankingData.FAIL), "IR failure remains separate");
        }
    }

    private static void verifyPlay() throws Exception {
        var config = new PlayerConfig();
        config.getPlayConfig(Mode.BEAT_7K).getPlayconfig().setJudgetype("Combo");
        var displayConfig = config.getPlayConfig(Mode.POPN_9K).getPlayconfig();
        displayConfig.setJudgetype("Lowest"); displayConfig.setHispeed(2.5f);
        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "pconfig", config);
        resource.setOriginalMode(Mode.BEAT_7K);
        var player = allocate(BMSPlayer.class);
        set(player, MainState.class, "resource", resource);
        set(player, MainState.class, "score", new ScoreDataProperty());
        var model = new BMSModel(); model.setMode(Mode.POPN_9K);
        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[1]);
        var api = api(player);
        verifyHispeed(api, 2.5f); // Skin construction happens before the lane renderer exists.
        eq(api.get("event_index").call(LuaValue.valueOf(340)).toint(), 0, "preload uses original mode's judge algorithm");
        set(player, BMSPlayer.class, "playRule", BMSPlayerRule.LunaticRave2);
        eq(api.get("event_index").call(LuaValue.valueOf(340)).toint(), 2, "LR2 preload uses its actual algorithm");
        set(player, BMSPlayer.class, "playRule", BMSPlayerRule.Beatoraja_7);
        var lane = allocate(LaneRenderer.class);
        var liveConfig = displayConfig.clone(); liveConfig.setHispeed(3.25f);
        set(lane, LaneRenderer.class, "playconfig", liveConfig);
        var judge = allocate(JudgeManager.class);
        var algorithm = JudgeManager.class.getDeclaredMethod("judgeAlgorithm", PlayerResource.class);
        algorithm.setAccessible(true);
        var liveScore = score(100, 20, 10);
        liveScore.setJudgeAlgorithm((JudgeAlgorithm) algorithm.invoke(judge, resource));
        set(judge, AbstractJudgeManager.class, "score", liveScore);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{new BMSPlayer.PlayerProperty(lane, judge, null, null)});
        eq(api.get("event_index").call(LuaValue.valueOf(340)).toint(), 0, "converted chart reports the real judge algorithm");
        liveScore.setJudgeAlgorithm(JudgeAlgorithm.Lowest);
        eq(api.get("event_index").call(LuaValue.valueOf(340)).toint(), 2, "live engine takes precedence over configuration");
        verifyHispeed(api, 3.25f);
        var target = score(100, 60, 20);
        target.setEgd(10); target.setEbd(5); target.setEpr(5);
        resource.setTargetScoreData(target);
        // A different resource rival must not override the actual selected target.
        resource.setRivalScoreData(score(100, 100, 0));
        player.getScoreDataProperty().setTargetScore(150, target.getExscore(), 100);
        player.getScoreDataProperty().update(liveScore, 50);
        int[] judgments = {60, 20, 10, 5, 5};
        for (int i = 0; i < judgments.length; i++) {
            eq(number(api, 280 + i), judgments[i], "target judgment count");
            eq(number(api, 285 + i), judgments[i], "target judgment percentage");
            near(floating(api, 285 + i), judgments[i] / 100.0, "target judgment rate");
        }
        eq(number(api, "target_score"), 140, "target EX score still matches its judgments");
        resource.setPlayMode(BMSPlayerMode.PRACTICE);
        eq(number(api, 280), Integer.MIN_VALUE, "practice must not expose a previous play's target");
        check(floating(api, 285) == Float.MIN_VALUE, "practice keeps unavailable target rate sentinel");
        resource.setPlayMode(BMSPlayerMode.PLAY);
        eq(number(api, 280), 60, "normal play uses its target");
        resource.setTargetScoreData(null);
        eq(number(api, 280), Integer.MIN_VALUE, "absent target count sentinel");
        check(floating(api, 285) == Float.MIN_VALUE, "absent target rate sentinel");
    }

    private static void verifyHispeed(LuaTable api, float speed) {
        eq(number(api, 310), (int) speed, "integer hispeed ID");
        eq(number(api, "hispeed"), (int) speed, "integer hispeed name");
        eq(number(api, 311), (int) (speed * 100) % 100, "hispeed fraction");
        eq(number(api, 10), (int) (speed * 100), "legacy LR2 hispeed");
        near(floating(api, 310), speed, "float hispeed ID");
        near(floating(api, "hispeed"), speed, "float hispeed name");
    }

    private static void verifyPlayRates() throws Exception {
        for (Mode mode : new Mode[]{Mode.BEAT_5K, Mode.BEAT_7K, Mode.BEAT_10K, Mode.BEAT_14K,
                Mode.POPN_9K, Mode.KEYBOARD_24K, Mode.KEYBOARD_24K_DOUBLE}) {
            var player = allocate(BMSPlayer.class);
            var properties = new ScoreDataProperty();
            set(player, MainState.class, "score", properties);
            var resource = allocate(PlayerResource.class);
            set(player, MainState.class, "resource", resource);
            // Results and targets from other plays must not supply live rates.
            resource.setScoreData(score(100, 100, 0));
            resource.setCourseScoreData(score(100, 100, 0));
            resource.setTargetScoreData(score(100, 100, 0));
            var api = api(player);
            verifyRates(player, api, new double[7]); // Before any lane or judgment data exists.
            var live = new ScoreData(mode);
            live.setNotes(200);
            live.setEpg(30); live.setLpg(20);
            live.setEgr(10); live.setLgr(15);
            live.setEgd(5); live.setLgd(7);
            live.setEbd(2); live.setLbd(3);
            live.setEpr(3); live.setLpr(5);
            live.setCombo(64);
            properties.update(live, 100);
            verifyRates(player, api, new double[]{0.25, 0.125, 0.06, 0.025, 0.04, 0.32, 0.3125});
            near(floating(api, "score_rate"), 0.625, "existing processed-note score rate is unchanged");

            live.setEpg(35); live.setLpg(25); live.setCombo(74);
            properties.update(live, 110);
            verifyRates(player, api, new double[]{0.3, 0.125, 0.06, 0.025, 0.04, 0.37, 0.3625});

            var perfect = new ScoreData(mode);
            perfect.setNotes(200); perfect.setEpg(200); perfect.setCombo(200);
            properties.update(perfect, 200);
            verifyRates(player, api, new double[]{1, 0, 0, 0, 0, 1, 1});
            perfect.setNotes(0); // Nonzero numerators must not yield infinity or NaN.
            verifyRates(player, api, new double[7]);
            properties.update((ScoreData) null);
            verifyRates(player, api, new double[7]);
        }
    }

    private static void verifyRates(BMSPlayer player, LuaTable api, double[] expected) {
        int[] ids = {140, 141, 142, 143, 144, 145, 147};
        String[] names = {"rate_pgreat", "rate_great", "rate_good", "rate_bad", "rate_poor", "rate_maxcombo", "rate_exscore"};
        for (int i = 0; i < ids.length; i++) {
            near(floating(api, ids[i]), expected[i], names[i] + " by Lua ID");
            near(floating(api, names[i]), expected[i], names[i] + " by Lua name");
            near(FloatPropertyFactory.getRateProperty(ids[i]).get(player), expected[i], names[i] + " as slider rate");
            check(FloatPropertyFactory.getRateProperty(ids[i]) == FloatPropertyFactory.getRateProperty(names[i]),
                    "legacy slider ID and name share the same property");
        }
    }

    private static void verifyTitle(LuaTable api, String expected) {
        eq(api.get("text").call(LuaValue.valueOf(10)).tojstring(), expected, "title ID");
        eq(api.get("text").call(LuaValue.valueOf("title")).tojstring(), expected, "title name");
        eq(api.get("text").call(LuaValue.valueOf(12)).tojstring(), expected, "fulltitle ID");
        eq(api.get("text").call(LuaValue.valueOf("fulltitle")).tojstring(), expected, "fulltitle name");
    }

    private static SongData song(Mode mode, int notes) {
        var song = new SongData(); song.setMode(mode.id); song.setNotes(notes); song.setPath("fixture.bms"); return song;
    }
    private static ScoreData score(int notes, int pg, int gr) {
        var score = new ScoreData(Mode.BEAT_7K); score.setNotes(notes); score.setEpg(pg); score.setEgr(gr); return score;
    }
    private static void publish(Runnable action) throws InterruptedException {
        var worker = new Thread(action); worker.start(); worker.join();
    }
    private static LuaTable api(MainState state) {
        var api = new LuaTable(); new MainStatePropertyLuaApiExporter(state).export(api); return api;
    }
    private static int number(LuaTable api, int id) { return api.get("number").call(LuaValue.valueOf(id)).toint(); }
    private static int number(LuaTable api, String name) { return api.get("number").call(LuaValue.valueOf(name)).toint(); }
    private static double floating(LuaTable api, int id) { return api.get("float_number").call(LuaValue.valueOf(id)).todouble(); }
    private static double floating(LuaTable api, String name) { return api.get("float_number").call(LuaValue.valueOf(name)).todouble(); }
    private static void eq(Object actual, Object expected, String message) {
        check(expected.equals(actual), message + ": expected " + expected + ", got " + actual);
    }
    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.000001, message + ": expected " + expected + ", got " + actual);
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

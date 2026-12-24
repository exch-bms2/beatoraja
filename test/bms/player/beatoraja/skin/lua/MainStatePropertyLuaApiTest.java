package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.LaneRenderer;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.JudgeManager;
import bms.player.beatoraja.play.JudgeAlgorithm;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.select.BarManager;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.skin.property.FloatPropertyFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;
import bms.player.beatoraja.song.SongData;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

/** Property regressions through the skin-facing API, without a window or user databases. */
public final class MainStatePropertyLuaApiTest {
    public static void main(String[] args) throws Exception {
        var config = new PlayerConfig();
        config.setMode(Mode.BEAT_7K); // The selection filter must not determine the played chart's settings.
        configure(config.getPlayConfig(Mode.BEAT_7K).getPlayconfig(), false);
        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "pconfig", config);
        var main = allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        set(main, MainController.class, "player", config);
        var song = new SongData();
        song.setMode(Mode.POPN_9K.id);
        song.setPath("property-test.bms");
        resource.setSongdata(song);
        var chartConfig = config.getPlayConfig(Mode.POPN_9K).getPlayconfig();

        var selector = allocate(MusicSelector.class);
        var manager = allocate(BarManager.class);
        set(selector, MainState.class, "main", main);
        set(selector, MainState.class, "resource", resource);
        set(selector, MusicSelector.class, "manager", manager);
        set(manager, BarManager.class, "currentsongs", new Bar[]{new SongBar(song)});
        configure(chartConfig, true);
        verifySettings(api(selector), true, "selection uses chart mode");
        configure(chartConfig, false);
        verifySettings(api(selector), false, "selection OFF");

        var player = allocate(BMSPlayer.class);
        set(player, MainState.class, "resource", resource);
        var model = new BMSModel();
        model.setMode(Mode.POPN_9K);
        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[1]);
        configure(chartConfig, true);
        verifySettings(api(player), true, "skin loading before lane initialization uses chart mode");
        verifyChartRecords(api(selector), player);
        configure(chartConfig, false);
        var lane = allocate(LaneRenderer.class);
        var liveConfig = new PlayConfig();
        var judge = allocate(JudgeManager.class);
        var liveScore = new ScoreData();
        set(judge, AbstractJudgeManager.class, "score", liveScore);
        set(lane, LaneRenderer.class, "playconfig", liveConfig);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{
                new BMSPlayer.PlayerProperty(lane, judge, null, null)});
        configure(liveConfig, true);
        liveScore.setJudgeAlgorithm(JudgeAlgorithm.Lowest);
        verifySettings(api(player), true, "play uses live settings instead of saved OFF");
        configure(chartConfig, true);
        configure(liveConfig, false);
        liveScore.setJudgeAlgorithm(JudgeAlgorithm.Combo);
        verifySettings(api(player), false, "play uses live OFF instead of saved ON");

        for (AbstractResult result : new AbstractResult[]{new MusicResult(main), new CourseResult(main)}) {
            var api = api(result);
            verifyNoChartRecords(api);
            resource.setSongdata(song);
            resource.setReplayData(null);
            configure(chartConfig, true);
            verifySettings(api, true, "result falls back to chart mode");
            configure(chartConfig, false);
            verifySettings(api, false, "result fallback OFF");
            var replay = new ReplayData();
            resource.setReplayData(replay);
            configure(chartConfig, true);
            verifySettings(api, true, "legacy replay without config");
            replay.config = new PlayConfig();
            configure(replay.config, false);
            verifySettings(api, false, "recorded OFF takes precedence over saved ON");
            configure(replay.config, true);
            configure(chartConfig, false);
            verifySettings(api, true, "recorded ON takes precedence over saved OFF");
            resource.setSongdata(null);
            verifySettings(api, true, "recorded settings without song metadata");
            resource.setReplayData(null);
            for (int id : new int[]{330, 331, 332, 340, 342}) {
                check(api.get("event_index").call(LuaValue.valueOf(id)).toint() == Integer.MIN_VALUE,
                        "unavailable result setting " + id);
            }
            check(!api.get("option").call(LuaValue.valueOf(400)).toboolean(), "unavailable CONSTANT");
            verifyTiming(result, api);
        }
        verifyResultRates(main, resource);
        verifyLevels(selector, song);
        System.out.println("MainStatePropertyLuaApiTest passed");
    }

    private static void verifyNoChartRecords(LuaTable api) {
        for (String key : new String[]{"clear_best", "minbp_best", "maxcombo_best", "playcount", "clearcount"}) {
            check(api.get(key).call().isnil(), key + " unavailable");
        }
    }

    private static void verifyChartRecords(LuaTable select, BMSPlayer player) throws Exception {
        var properties = new ScoreDataProperty();
        set(player, MainState.class, "score", properties);
        // スキン読み込み時と同じ関数から、後で確定した記録を取得する。
        var play = api(player);
        verifyNoChartRecords(select);
        verifyNoChartRecords(play);
        properties.setChartRecords(null);
        for (String key : new String[]{"clear_best", "playcount", "clearcount"}) {
            check(play.get(key).call().checkint() == 0, key + " without a record");
        }
        check(play.get("minbp_best").call().isnil() && play.get("maxcombo_best").call().isnil(), "no record");

        var score = new ScoreData();
        score.setPlaycount(9);
        score.setClearcount(4);
        for (ClearType lamp : ClearType.values()) {
            score.setClear(lamp.id);
            properties.setChartRecords(score);
            check(play.get("clear_best").call().checkint() == lamp.id, "saved lamp " + lamp);
        }
        check(play.get("minbp_best").call().isnil(), "unset min BP");
        check(play.get("maxcombo_best").call().checkint() == 0, "recorded zero combo");
        score.setMinbp(0);
        score.setCombo(456);
        properties.setChartRecords(score);
        score.setMinbp(7);
        score.setPlaycount(10);
        check(play.get("minbp_best").call().checkint() == 0, "recorded zero BP");
        check(play.get("maxcombo_best").call().checkint() == 456, "saved max combo");
        check(play.get("playcount").call().checkint() == 9, "plays before this play");
        check(play.get("clearcount").call().checkint() == 4, "saved clears");
        properties.setChartRecords(score);
        check(play.get("minbp_best").call().checkint() == 7, "positive min BP");

        // 通常プレーと練習で、既存の自己ベストと差分が従来どおりの値を返すことを確認する。
        var current = new ScoreData(Mode.POPN_9K);
        current.setNotes(8);
        current.setEpg(4);
        for (int best : new int[]{12, 0}) {
            properties.setTargetScore(best, null, 0, null, 8);
            properties.update(current, 4);
            check(play.get("exscore").call().checkint() == 8, "current EX score");
            check(play.get("exscore_best").call().checkint() == best, "best EX score");
            near(play.get("rate_best").call().todouble(), best / 32.0, "best at half progress");
            for (int id : new int[]{150, 170}) {
                check(play.get("number").call(LuaValue.valueOf(id)).checkint() == best, "high score " + id);
            }
            for (int id : new int[]{152, 172}) {
                check(play.get("number").call(LuaValue.valueOf(id)).checkint() == 8 - best / 2, "difference " + id);
            }
            near(play.get("float_number").call(LuaValue.valueOf(183)).todouble(), best / 16.0, "final best rate");
            check(play.get("clear_best").call().checkint() == score.getClear(), "saved lamp unaffected");
            check(play.get("playcount").call().checkint() == 10, "saved count unaffected");
        }
        properties.setTargetScore(12, 0, 8);
        properties.clearChartRecords();
        verifyNoChartRecords(play);
        check(play.get("exscore_best").call().checkint() == 12, "reset only the saved records");
        properties.setChartRecords(score);
        properties.clear();
        verifyNoChartRecords(play);
        check(play.get("exscore_best").call().checkint() == 0, "full reset");
    }

    private static LuaTable api(MainState state) {
        var api = new LuaTable();
        new MainStatePropertyLuaApiExporter(state).export(api);
        return api;
    }

    private static void configure(PlayConfig config, boolean enabled) {
        config.setEnablelanecover(enabled);
        config.setEnablelift(enabled);
        config.setEnablehidden(enabled);
        config.setHispeedAutoAdjust(enabled);
        config.setEnableConstant(enabled);
        config.setJudgetype(enabled ? "Lowest" : "Combo");
    }

    private static void verifySettings(LuaTable api, boolean enabled, String context) {
        for (int id : new int[]{330, 331, 332, 342, 400}) {
            check(api.get("event_index").call(LuaValue.valueOf(id)).toint() == (enabled ? 1 : 0),
                    context + ": event_index(" + id + ")");
        }
        check(api.get("event_index").call(LuaValue.valueOf(340)).toint() == (enabled ? 2 : 0),
                context + ": judge algorithm");
        check(api.get("option").call(LuaValue.valueOf(400)).toboolean() == enabled,
                context + ": option(400)");
        check(api.get("option").call(LuaValue.valueOf("constant")).toboolean() == enabled,
                context + ": named CONSTANT");
    }

    private static void verifyTiming(AbstractResult result, LuaTable api) {
        var distribution = result.getTimingDistribution();
        for (int sign : new int[]{1, -1}) {
            distribution.init();
            distribution.add(sign * 10);
            distribution.add(sign * 21);
            distribution.statisticValueCalcuate();
            near(api.get("float_number").call(LuaValue.valueOf(374)).todouble(), sign * 15.5,
                    "timing average uses samples in milliseconds");
            near(api.get("float_number").call(LuaValue.valueOf("timing_average")).todouble(), sign * 15.5,
                    "named timing average");
            for (String name : new String[]{"timign_stddev", "timing_stddev"}) {
                near(api.get("float_number").call(LuaValue.valueOf(name)).todouble(), 5.5, name);
                check(FloatPropertyFactory.getFloatProperty(name) == FloatPropertyFactory.getFloatProperty(376),
                        "standard deviation aliases share the numeric property");
            }
            for (String name : new String[]{"timing_atddev_afterdot", "timing_stddev_afterdot"}) {
                check(api.get("number").call(LuaValue.valueOf(name)).toint() == 50, name);
                check(IntegerPropertyFactory.getIntegerProperty(name) == IntegerPropertyFactory.getIntegerProperty(377),
                        "standard deviation fractional aliases share the numeric property");
            }
        }
    }

    private static void verifyLevels(MusicSelector selector, SongData song) {
        var api = api(selector);
        int[] modes = {5, 10, 7, 14, 9, 25, 50};
        int[] limits = {9, 9, 12, 12, 50, 10, 10};
        for (int i = 0; i < modes.length; i++) {
            song.setMode(modes[i]);
            song.setLevel(6);
            for (int difficulty = 1; difficulty <= 5; difficulty++) {
                song.setDifficulty(difficulty);
                near(api.get("float_number").call(LuaValue.valueOf(103)).todouble(), 6.0 / limits[i],
                        "level ratio for mode " + modes[i]);
                for (int type = 1; type <= 5; type++) {
                    near(api.get("float_number").call(LuaValue.valueOf(104 + type)).todouble(),
                            type == difficulty ? 6.0 / limits[i] : 0,
                            "difficulty-filtered level ratio for mode " + modes[i]);
                }
            }
        }
        song.setMode(-1);
        near(api.get("float_number").call(LuaValue.valueOf(103)).todouble(), 0, "unsupported mode");
    }

    private static void verifyResultRates(MainController main, PlayerResource resource) {
        var single = rateScore(100, 1, 64);
        var course = rateScore(250, 2, 150);
        resource.setScoreData(single);
        resource.setCourseScoreData(course);
        // Result ratios must use the displayed score's note count, even without chart metadata.
        resource.setSongdata(null);
        var music = new MusicResult(main);
        var courseResult = new CourseResult(main);
        verifyRates(music, api(music), new double[]{0.5, 0.25, 0.12, 0.05, 0.08, 0.64, 0.625});
        verifyRates(courseResult, api(courseResult), new double[]{0.4, 0.2, 0.096, 0.04, 0.064, 0.6, 0.5});

        for (AbstractResult result : new AbstractResult[]{music, courseResult}) {
            var api = api(result);
            boolean isCourse = result instanceof CourseResult;
            var partial = rateScore(200, 1, 64);
            setResultScore(resource, isCourse, partial);
            verifyRates(result, api, new double[]{0.25, 0.125, 0.06, 0.025, 0.04, 0.32, 0.3125});

            var perfect = new ScoreData();
            perfect.setNotes(100);
            perfect.setEpg(100);
            perfect.setCombo(100);
            setResultScore(resource, isCourse, perfect);
            verifyRates(result, api, new double[]{1, 0, 0, 0, 0, 1, 1});

            // Nonzero numerators with zero notes must still return finite zeros.
            perfect.setNotes(0);
            verifyRates(result, api, new double[7]);
            setResultScore(resource, isCourse, null);
            verifyRates(result, api, new double[7]);
        }
    }

    private static void setResultScore(PlayerResource resource, boolean course, ScoreData score) {
        if (course) resource.setCourseScoreData(score);
        else resource.setScoreData(score);
    }

    private static ScoreData rateScore(int notes, int multiplier, int combo) {
        var score = new ScoreData();
        score.setNotes(notes);
        score.setEpg(30 * multiplier);
        score.setLpg(20 * multiplier);
        score.setEgr(10 * multiplier);
        score.setLgr(15 * multiplier);
        score.setEgd(5 * multiplier);
        score.setLgd(7 * multiplier);
        score.setEbd(2 * multiplier);
        score.setLbd(3 * multiplier);
        score.setEpr(3 * multiplier);
        score.setLpr(5 * multiplier);
        score.setCombo(combo);
        return score;
    }

    private static void verifyRates(MainState result, LuaTable api, double[] expected) {
        int[] ids = {140, 141, 142, 143, 144, 145, 147};
        String[] names = {"rate_pgreat", "rate_great", "rate_good", "rate_bad", "rate_poor", "rate_maxcombo", "rate_exscore"};
        for (int i = 0; i < ids.length; i++) {
            near(api.get("float_number").call(LuaValue.valueOf(ids[i])).todouble(), expected[i], names[i] + " by ID");
            near(api.get("float_number").call(LuaValue.valueOf(names[i])).todouble(), expected[i], names[i] + " by name");
            near(FloatPropertyFactory.getRateProperty(ids[i]).get(result), expected[i], names[i] + " as slider rate");
        }
    }

    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.000001, message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

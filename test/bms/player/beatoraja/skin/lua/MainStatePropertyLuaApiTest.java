package bms.player.beatoraja.skin.lua;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.LaneRenderer;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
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
        configure(chartConfig, false);
        var lane = allocate(LaneRenderer.class);
        var liveConfig = new PlayConfig();
        set(lane, LaneRenderer.class, "playconfig", liveConfig);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{
                new BMSPlayer.PlayerProperty(lane, null, null, null)});
        configure(liveConfig, true);
        verifySettings(api(player), true, "play uses live settings instead of saved OFF");
        configure(chartConfig, true);
        configure(liveConfig, false);
        verifySettings(api(player), false, "play uses live OFF instead of saved ON");

        for (AbstractResult result : new AbstractResult[]{new MusicResult(main), new CourseResult(main)}) {
            var api = api(result);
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
        verifyLevels(selector, song);
        System.out.println("MainStatePropertyLuaApiTest passed");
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

    private static void near(double actual, double expected, String message) {
        check(Math.abs(actual - expected) < 0.000001, message + ": expected " + expected + ", got " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

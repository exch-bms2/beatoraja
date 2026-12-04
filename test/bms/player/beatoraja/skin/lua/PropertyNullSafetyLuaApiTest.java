package bms.player.beatoraja.skin.lua;

import java.lang.reflect.Proxy;
import java.util.Calendar;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.select.BarManager;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.utils.FloatArray;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

/** Reads properties before screen initialization and with absent optional data; no window or databases. */
public final class PropertyNullSafetyLuaApiTest {
    public static void main(String[] args) throws Exception {
        var previousGraphics = Gdx.graphics;
        try {
            Gdx.graphics = (Graphics) Proxy.newProxyInstance(Graphics.class.getClassLoader(),
                    new Class<?>[]{Graphics.class}, (proxy, method, arguments) -> 0);
            var fixture = new Fixture();
            verifyConfiguration(fixture);
            verifySelection(fixture);
            verifyPlay(fixture);
            verifyResults(fixture);
        } finally {
            Gdx.graphics = previousGraphics;
        }
        System.out.println("PropertyNullSafetyLuaApiTest passed");
    }

    private static void verifyConfiguration(Fixture f) throws Exception {
        var skin = new SkinConfiguration(f.main, f.player);
        scan(skin);
        var api = api(skin);
        for (int id : new int[]{-1, 999, 65536}) {
            eq(read(api, "event_index", id).toint(), 0, "undefined image index");
        }
        var keys = new KeyConfiguration(f.main);
        f.player.getPlayConfig(Mode.BEAT_5K).getKeyboardConfig().getKeyAssign()[0] = Keys.A;
        // This is also the state observed by Lua while the editor skin is loading.
        eq(read(api(keys), "text", 40).tojstring(), "A", "assignment before create");
        eq(api(keys).get("text").call(LuaValue.valueOf("key1")).tojstring(), "A", "named assignment");
        scan(keys);
        scan(new MusicDecide(f.main));
    }

    private static void verifySelection(Fixture f) throws Exception {
        var selector = allocate(MusicSelector.class);
        f.initialize(selector);
        set(selector, MusicSelector.class, "config", f.player);
        var manager = new BarManager(selector);
        set(selector, MusicSelector.class, "manager", manager);
        scan(selector); // No bars have been built yet.
        var api = api(selector);
        for (int id : new int[]{75, 76, 77, 78, 79, 105, 174, 177}) {
            eq(read(api, "number", id).toint(), Integer.MIN_VALUE, "no selected score " + id);
        }
        eq(read(api, "event_index", 370).toint(), Integer.MIN_VALUE, "no selected clear");
        eq(read(api, "event_index", 371).toint(), Integer.MIN_VALUE, "no selected rival clear");
        near(read(api, "float_number", 1).todouble(), 0, "no bars scroll position");
        set(manager, BarManager.class, "currentsongs", new Bar[0]);
        near(read(api, "float_number", 1).todouble(), 0, "empty bar list scroll position");
        scan(selector); // Empty lists must behave like an absent selection.

        var song = new SongData(); song.setNotes(100); song.setPath("null-safety.bms");
        var course = new CourseData(); course.setSong(new SongData[]{song, null});
        var grade = new GradeBar(course);
        var score = new ScoreData(); score.setCombo(50); score.setEpg(50);
        grade.setScore(score);
        set(manager, BarManager.class, "currentsongs", new Bar[]{grade});
        scan(selector); // A removed chart must not crash rates for a previously scored course.
        set(f.resource, PlayerResource.class, "coursedata", course);
        var decide = api(new MusicDecide(f.main));
        eq(read(decide, "number", 74).toint(), Integer.MIN_VALUE, "incomplete course total");
        eq(read(decide, "event_index", 55).toint(), Integer.MIN_VALUE, "incomplete course HS fix");
        for (int id : new int[]{140, 141, 142, 143, 144, 145, 147}) {
            near(read(api, "float_number", id).todouble(), 0, "incomplete course rate " + id);
            FloatPropertyFactory.getRateProperty(id).get(selector);
        }
        course.setSong(new SongData[]{song});
        eq(read(decide, "number", 74).toint(), 100, "complete course total");
        eq(read(decide, "event_index", 55).toint(), f.player.getPlayConfig(song.getMode()).getPlayconfig().getFixhispeed(), "complete course HS fix");
        set(f.resource, PlayerResource.class, "coursedata", null);
        near(read(api, "float_number", 140).todouble(), .5, "complete course judgment rate");
        near(read(api, "float_number", 145).todouble(), .5, "complete course combo rate");
        near(read(api, "float_number", 147).todouble(), .5, "complete course EX rate");
        score.setPlaycount(8); score.setClearcount(3); score.setMinbp(12); score.setClear(ClearType.Hard.id);
        eq(read(api, "number", 75).toint(), 50, "selected combo");
        eq(read(api, "number", 76).toint(), 12, "selected misses");
        eq(read(api, "number", 77).toint(), 8, "selected plays");
        eq(read(api, "number", 78).toint(), 3, "selected clears");
        eq(read(api, "number", 79).toint(), 5, "selected failures");
        eq(read(api, "event_index", 370).toint(), ClearType.Hard.id, "selected clear type");
    }

    private static void verifyPlay(Fixture f) throws Exception {
        var player = allocate(BMSPlayer.class);
        f.initialize(player);
        var model = new BMSModel(); model.setMode(Mode.BEAT_7K);
        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[1]);
        set(player, BMSPlayer.class, "practice", new PracticeConfiguration());
        set(player, BMSPlayer.class, "playinfo", new ReplayData());
        scan(player); // create() calls loadSkin() before players[0] is assigned.
        var api = api(player);
        eq(api.get("gauge").call().toint(), 0, "Lua gauge before initialization");
        eq(api.get("gauge_type").call().toint(), 0, "Lua gauge type before initialization");
        eq(api.get("judge").call(LuaValue.ZERO).toint(), 0, "Lua judge before initialization");
        for (int id : new int[]{14, 75, 107, 160, 312, 313, 314, 315, 316, 407}) {
            eq(read(api, "number", id).toint(), Integer.MIN_VALUE, "uninitialized play number " + id);
        }
        for (int id : new int[]{42, 43, 230, 271, 272, 273, 1046}) {
            check(!read(api, "option", id).toboolean(), "uninitialized play option " + id);
        }
        // Verify the same getters resume live values after initialization, without cached fallbacks.
        var lane = allocate(LaneRenderer.class);
        var config = new PlayConfig(); config.setLanecover(.25f); config.setLift(.5f); config.setHidden(.125f);
        config.setEnablelanecover(true); config.setEnablelift(true); config.setEnablehidden(true);
        set(lane, LaneRenderer.class, "playconfig", config);
        set(lane, LaneRenderer.class, "currentduration", 400);
        var judge = allocate(JudgeManager.class);
        var score = new ScoreData(); score.setCombo(12); score.setEpg(7);
        set(judge, AbstractJudgeManager.class, "score", score);
        var gauge = new GrooveGauge(model, 2, GaugeProperty.SEVENKEYS); gauge.setValue(65.5f);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{
                new BMSPlayer.PlayerProperty(lane, judge, gauge, null)});
        eq(read(api, "number", 14).toint(), 250, "live lane cover");
        eq(read(api, "number", 314).toint(), 500, "live lift");
        eq(read(api, "number", 315).toint(), 125, "live hidden");
        eq(read(api, "number", 312).toint(), 400, "live duration");
        eq(read(api, "number", 313).toint(), 240, "live green duration");
        eq(read(api, "number", 75).toint(), 12, "live combo");
        near(read(api, "float_number", 4).todouble(), .125, "live covered lane ratio");
        near(read(api, "float_number", 5).todouble(), .125, "legacy lane ratio ID");
        eq(api.get("judge").call(LuaValue.ZERO).toint(), 7, "live judge");
        near(api.get("gauge").call().todouble(), 65.5, "live Lua gauge");
        near(read(api, "float_number", 1107).todouble(), 65.5, "live float gauge");
        for (int id : new int[]{271, 272, 273}) check(read(api, "option", id).toboolean(), "live lane option " + id);
    }

    private static void verifyResults(Fixture f) throws Exception {
        for (AbstractResult result : new AbstractResult[]{new MusicResult(f.main), new CourseResult(f.main)}) {
            f.resource.setReplayData(null); f.resource.setScoreData(null); f.resource.setCourseScoreData(null);
            f.resource.setGauge(null);
            scan(result);
            var api = api(result);
            for (int id : new int[]{42, 43, 54}) {
                eq(read(api, "event_index", id).toint(), Integer.MIN_VALUE, "missing replay option " + id);
            }
            for (int id : new int[]{330, 331, 332, 1330, 1331, 1332}) {
                check(!read(api, "option", id).toboolean(), "missing result score " + id);
            }
            for (FloatArray[] history : new FloatArray[][]{null, new FloatArray[0], {null}, {new FloatArray()}}) {
                f.resource.setGauge(history);
                near(read(api, "float_number", 1107).todouble(), 0, "missing gauge history");
            }
            var values = new FloatArray(); values.add(61.5f);
            f.resource.setGauge(new FloatArray[]{values});
            near(read(api, "float_number", 1107).todouble(), 61.5, "result gauge history");
            set(result, AbstractResult.class, "gaugeType", 8);
            near(read(api, "float_number", 1107).todouble(), 0, "missing gauge type");
            set(result, AbstractResult.class, "gaugeType", 0);
            eq(read(api, "event_index", 450).toint(), 0, "missing assignment model");
            var replay = new ReplayData(); replay.randomoption = 3; replay.randomoption2 = 4; replay.doubleoption = 1;
            f.resource.setReplayData(replay);
            eq(read(api, "event_index", 42).toint(), 3, "recorded random");
            eq(read(api, "event_index", 43).toint(), 4, "recorded random 2P");
            eq(read(api, "event_index", 54).toint(), 1, "recorded double option");
            eq(read(api, "event_index", 450).toint(), 0, "replay without assignment model");
            var score = new ScoreData(); score.setEpg(10); score.setCombo(8); score.setMinbp(3);
            f.resource.setScoreData(score); f.resource.setCourseScoreData(score);
            result.getOldScore().setMinbp(9);
            for (int id : new int[]{330, 331, 332}) check(read(api, "option", id).toboolean(), "result update " + id);
            result.getOldScore().setEpg(10); result.getOldScore().setCombo(8); result.getOldScore().setMinbp(3);
            for (int id : new int[]{1330, 1331, 1332}) check(read(api, "option", id).toboolean(), "result tie " + id);
        }
        var course = new CourseResult(f.main);
        var api = api(course);
        for (BMSModel[] models : new BMSModel[][]{null, {null}}) {
            set(f.resource, PlayerResource.class, "course", models);
            eq(read(api, "number", 74).toint(), Integer.MIN_VALUE, "missing course model");
        }
        var model = new BMSModel(); model.setMode(Mode.BEAT_7K);
        set(f.resource, PlayerResource.class, "course", new BMSModel[]{model});
        eq(read(api, "number", 74).toint(), 0, "available zero-note course");
        var secondary = new HistoryResult(f.main);
        api = api(secondary);
        for (FloatArray[] values : new FloatArray[][]{null, new FloatArray[0], {null}, {new FloatArray()}}) {
            secondary.history = new PlayerResource.GaugeHistory(null, values, null, 0);
            near(read(api, "float_number", 1107).todouble(), 0, "missing alternate gauge history");
        }
        var values = new FloatArray(); values.add(42.5f);
        secondary.history = new PlayerResource.GaugeHistory(null, new FloatArray[]{values}, null, 0);
        near(read(api, "float_number", 1107).todouble(), 42.5, "alternate gauge history");
    }

    private static LuaTable api(MainState state) {
        var table = new LuaTable(); new MainStatePropertyLuaApiExporter(state).export(table); return table;
    }

    private static LuaValue read(LuaTable api, String function, int id) {
        return api.get(function).call(LuaValue.valueOf(id));
    }

    private static void scan(MainState state) {
        var api = api(state);
        int count = 0;
        for (int id = 0; id < 3000; id++) {
            for (String function : new String[]{"number", "option", "float_number", "text", "event_index"}) {
                boolean exists = switch (function) {
                    case "number" -> IntegerPropertyFactory.getIntegerProperty(id) != null;
                    case "option" -> BooleanPropertyFactory.getBooleanProperty(id) != null;
                    case "float_number" -> FloatPropertyFactory.getFloatProperty(id) != null;
                    case "text" -> StringPropertyFactory.getStringProperty(id) != null;
                    default -> IntegerPropertyFactory.getImageIndexProperty(id) != null;
                };
                if (exists) {
                    try { read(api, function, id); }
                    catch (RuntimeException e) { throw new AssertionError(state.getClass().getSimpleName() + " " + function + "(" + id + ")", e); }
                    count++;
                }
            }
        }
        check(count >= 1000, "property scan coverage");
    }

    private static final class HistoryResult extends MusicResult {
        PlayerResource.GaugeHistory history;
        HistoryResult(MainController main) { super(main); }
        @Override public PlayerResource.GaugeHistory getDisplayGaugeHistory() { return history; }
    }

    private static final class Fixture {
        final PlayerConfig player = new PlayerConfig();
        final PlayerResource resource = allocate(PlayerResource.class);
        final MainController main = allocate(MainController.class);
        Fixture() throws Exception {
            var config = new Config(); config.setAudioConfig(new AudioConfig());
            set(resource, PlayerResource.class, "config", config);
            set(resource, PlayerResource.class, "pconfig", player);
            set(resource, PlayerResource.class, "playerdata", new PlayerData());
            set(resource, PlayerResource.class, "tablename", "");
            set(resource, PlayerResource.class, "mode", BMSPlayerMode.PLAY);
            var bms = allocate(BMSResource.class);
            var audio = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                    new Class<?>[]{AudioDriver.class}, (proxy, method, arguments) -> 0f);
            set(bms, BMSResource.class, "audio", audio);
            set(resource, PlayerResource.class, "bmsresource", bms);
            set(main, MainController.class, "resource", resource);
            set(main, MainController.class, "player", player);
            set(main, MainController.class, "config", config);
            set(main, MainController.class, "timer", new TimerManager());
            set(main, MainController.class, "cl", Calendar.getInstance());
            set(main, MainController.class, "ir", new MainController.IRStatus[0]);
            set(main, MainController.class, "input", input(player.getPlayConfig(Mode.BEAT_7K).getKeyboardConfig()));
        }
        void initialize(MainState state) throws Exception {
            set(state, MainState.class, "main", main);
            set(state, MainState.class, "resource", resource);
            set(state, MainState.class, "timer", main.getTimer());
            set(state, MainState.class, "score", new ScoreDataProperty());
        }
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
    private static void eq(int actual, int expected, String label) { check(actual == expected, label + ": " + actual + " != " + expected); }
    private static void eq(String actual, String expected, String label) { check(expected.equals(actual), label + ": " + actual); }
    private static void near(double actual, double expected, String label) { check(Math.abs(actual - expected) < .0001, label + ": " + actual); }
}

package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import java.lang.reflect.Proxy;
import java.util.Calendar;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.audio.EffectSettings;
import bms.player.beatoraja.audio.EffectTarget;
import bms.player.beatoraja.audio.EffectType;
import bms.player.beatoraja.audio.EqualizerSettings;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.select.BarManager;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.MusicSelectorTestSupport;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.ir.IRPlayerData;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.judge.JudgeManager;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.util.Resolution;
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
            verifyIRNames(fixture);
            verifySelection(fixture);
            verifyPlay(fixture);
            verifyResults(fixture);
            verifyRivalProperties(fixture);
            verifyTargetUpdates(fixture);
            verifyTimers(fixture);
            verifyEqualizer(fixture);
            verifyEffects(fixture);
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

    /** The IR name and the user name always belong to the same IR, even when the first configured IR failed to log in. */
    private static void verifyIRNames(Fixture f) throws Exception {
        var first = new IRConfig(); first.setIrname("first");
        var second = new IRConfig(); second.setIrname("second");
        var configured = f.player.getIrconfig();
        f.player.setIrconfig(new IRConfig[]{first, second});
        var api = api(new MusicDecide(f.main));
        try {
            eq(read(api, "text", 1020).tojstring(), "first", "configured IR while none is logged in");
            eq(read(api, "text", 1021).tojstring(), "", "no user while none is logged in");
            var one = new IRStatus(first, null, new IRPlayerData("1", "first user", ""));
            var two = new IRStatus(second, null, new IRPlayerData("2", "second user", ""));
            set(f.main, MainController.class, "ir", new IRStatus[]{one, two});
            eq(read(api, "text", 1020).tojstring(), "first", "Primary IR");
            eq(read(api, "text", 1021).tojstring(), "first user", "user of the Primary IR");
            set(f.main, MainController.class, "ir", new IRStatus[]{two});
            eq(read(api, "text", 1020).tojstring(), "second", "IR in use after the Primary failed to log in");
            eq(read(api, "text", 1021).tojstring(), "second user", "user of the IR in use");
        } finally {
            f.player.setIrconfig(configured);
            set(f.main, MainController.class, "ir", new IRStatus[0]);
        }
    }

    private static void verifySelection(Fixture f) throws Exception {
        var selector = allocate(MusicSelector.class);
        f.initialize(selector);
        set(selector, MusicSelector.class, "config", f.player);
        var manager = new BarManager(selector);
        set(selector, MusicSelector.class, "manager", manager);
        MusicSelectorTestSupport.createParts(selector);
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
            result.getOldScore().setCombo(2); result.getOldScore().setMinbp(9);
            scan(result); // A retained previous best must not make missing-current-score differences throw.
            var api = api(result);
            for (int id : new int[]{175, 178}) eq(read(api, "number", id).toint(), Integer.MIN_VALUE, "missing current difference " + id);
            for (String name : new String[]{"diff_maxcombo", "diff_misscount"}) {
                eq(api.get("number").call(LuaValue.valueOf(name)).toint(), Integer.MIN_VALUE, "named missing difference " + name);
            }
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
            eq(read(api, "number", 175).toint(), 6, "available combo difference");
            eq(read(api, "number", 178).toint(), -6, "available miss difference");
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

    private static void verifyRivalProperties(Fixture f) throws Exception {
        var selectedRival = new ScoreData(); selectedRival.setNotes(100); selectedRival.setEpg(7);
        var target = new ScoreData(); target.setNotes(100);
        target.setEpg(20); target.setEgr(10); target.setEgd(5); target.setEbd(3); target.setEpr(2);
        var selector = allocate(MusicSelector.class); f.initialize(selector);
        var manager = new BarManager(selector); set(selector, MusicSelector.class, "manager", manager);
        MusicSelectorTestSupport.createParts(selector);
        var bar = new SongBar(new SongData()); bar.setRivalScore(selectedRival);
        set(manager, BarManager.class, "currentsongs", new Bar[]{bar});
        // Decide reads the selected rival; results read the played target, not the selected rival.
        for (MainState state : new MainState[]{selector, new MusicDecide(f.main), new MusicResult(f.main), new CourseResult(f.main)}) {
            f.resource.setRivalScoreData(selectedRival); f.resource.setTargetScoreData(target);
            var api = api(state);
            int[] counts = state instanceof AbstractResult ? new int[]{20, 10, 5, 3, 2} : new int[]{7, 0, 0, 0, 0};
            String[] names = {"rival_perfect_rate", "rival_great_rate", "rival_good_rate", "rival_bad_rate", "rival_poor_rate"};
            for (int i = 0; i < counts.length; i++) {
                eq(read(api, "number", 280 + i).toint(), counts[i], "rival judgment count " + state.type);
                eq(read(api, "number", 285 + i).toint(), counts[i], "rival judgment percentage");
                near(read(api, "float_number", 285 + i).todouble(), counts[i] / 100.0, "rival judgment rate");
                near(api.get("float_number").call(LuaValue.valueOf(names[i])).todouble(), counts[i] / 100.0, "named rival rate");
            }
            selectedRival.setEpg(11); target.setEpg(30);
            eq(read(api, "number", 280).toint(), state instanceof AbstractResult ? 30 : 11, "rival getters observe score changes");
            selectedRival.setEpg(7); target.setEpg(20);
            f.resource.setRivalScoreData(null); f.resource.setTargetScoreData(null); bar.setRivalScore(null);
            eq(read(api, "number", 280).toint(), Integer.MIN_VALUE, "missing rival count");
            check(read(api, "float_number", 285).tofloat() == Float.MIN_VALUE, "missing rival rate sentinel");
            bar.setRivalScore(selectedRival);
        }
    }

    private static void verifyTargetUpdates(Fixture f) {
        var result = new MusicResult(f.main); var properties = result.getScoreDataProperty(); var api = api(result);
        var score = new ScoreData(); score.setNotes(100); score.setEpg(10);
        // Target numbers are hidden when no target score is selected.
        f.resource.setTargetScoreData(new ScoreData());
        properties.setTargetScore(80, 0, 100); properties.update(score, 25);
        properties.updateTargetScore(150);
        eq(read(api, "number", 121).toint(), 150, "updated target score");
        eq(read(api, "number", 108).toint(), -17, "updated target difference at current progress");
        near(read(api, "float_number", 114).todouble(), .185, "updated current target ratio");
        near(read(api, "float_number", 115).todouble(), .75, "updated final target ratio");
        near(api.get("rate_rival").call().todouble(), .75, "updated Lua target ratio");
        eq(properties.getNowBestScore(), 20, "target update leaves best-score progress unchanged");
        properties.updateTargetScore(80);
        eq(properties.getNowRivalScore(), 20, "second target update replaces prior value");
        properties.update(score, 50);
        eq(properties.getNowRivalScore(), 40, "subsequent score updates use new target");
        var ghost = new ScoreDataProperty(); var shortScore = new ScoreData(); shortScore.setNotes(4);
        ghost.setTargetScore(0, null, 5, new int[]{0, 1, 2, 0}, 4); ghost.update(shortScore, 2);
        ghost.updateTargetScore(6);
        eq(ghost.getNowRivalScore(), 3, "numeric target update preserves ghost progress");
        ghost.update(shortScore, 4);
        eq(ghost.getNowRivalScore(), 5, "target update never double-counts ghost notes");
        var empty = new ScoreDataProperty(); empty.updateTargetScore(100);
        near(empty.getNowRivalScoreRate(), 0, "target update before score initialization");
        empty.update(new ScoreData()); empty.updateTargetScore(200);
        near(empty.getNowRivalScoreRate(), 0, "zero-note target update");
    }

    private static void verifyTimers(Fixture f) throws Exception {
        var selector = allocate(MusicSelector.class); f.initialize(selector);
        var player = allocate(BMSPlayer.class); f.initialize(player);
        for (MainState state : new MainState[]{selector, player, new MusicDecide(f.main), new MusicResult(f.main),
                new CourseResult(f.main), new SkinConfiguration(f.main, f.player), new KeyConfiguration(f.main)}) {
            var timer = state.timer; timer.setMainState(null);
            var api = api(state); var property = TimerPropertyFactory.getTimerProperty(10000);
            for (boolean hasCurrent : new boolean[]{false, true}) {
                if (hasCurrent) timer.setMainState(state);
                check(property.getMicro(state) == Long.MIN_VALUE && property.get(state) == Long.MIN_VALUE / 1000
                                && property.getNowTime(state) == 0, "custom timer off before skin initialization");
                check(property.isOff(state) && !property.isOn(state), "custom timer property flags");
                check(read(api, "timer", 10000).tolong() == Long.MIN_VALUE, "Lua timer off value");
                check(!read(api, "timer_is_on", 10000).toboolean() && read(api, "timer_is_off", 10000).toboolean(), "Lua timer flags");
                for (String function : new String[]{"timer_elapsed", "timer_elapsed_ms", "timer_elapsed_seconds"}) {
                    near(read(api, function, 10000).todouble(), -1, "off elapsed timer " + function);
                }
            }
            var header = new SkinHeader(); header.setSourceResolution(Resolution.HD); header.setDestinationResolution(Resolution.HD);
            var skin = new Skin(header); state.setSkin(skin);
            skin.setMicroCustomTimer(10000, 500_000);
            set(timer, TimerManager.class, "nowmicrotime", 750_000L);
            check(property.getMicro(state) == 500_000 && property.get(state) == 500, "loaded custom timer units");
            check(property.isOn(state) && property.getNowTime(state) == 250, "loaded custom timer progress");
            check(read(api, "timer", 10000).tolong() == 500_000, "Lua loaded custom timer");
            near(read(api, "timer_elapsed", 10000).todouble(), 250_000, "microsecond timer progress");
            near(read(api, "timer_elapsed_ms", 10000).todouble(), 250, "millisecond timer progress");
            near(read(api, "timer_elapsed_seconds", 10000).todouble(), .25, "second timer progress");
            timer.setMicroTimer(10, 123_000);
            check(TimerPropertyFactory.getTimerProperty(10).getMicro(state) == 123_000, "built-in timer unchanged");
            state.setSkin(null);
            check(property.getMicro(state) == Long.MIN_VALUE, "custom timer off after skin disposal");
        }
    }

    /** LR2互換のEQスライダー(10-16)・数値(50-56)・ボタン(29)とLua APIが設定とドライバを更新する */
    private static void verifyEqualizer(Fixture f) throws Exception {
        var applied = new java.util.ArrayList<EqualizerSettings>();
        var audio = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                new Class<?>[]{AudioDriver.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("setEqualizer")) applied.add((EqualizerSettings) arguments[0]);
                    if (method.getName().equals("isEqualizerSupported")) return true;
                    return method.getReturnType() == boolean.class ? false : null;
                });
        set(f.main, MainController.class, "audio", audio);
        try {
            var state = new SkinConfiguration(f.main, f.player);
            var audioConfig = f.main.getConfig().getAudioConfig();

            FloatPropertyFactory.getRateWriter(10).set(state, 1f);
            check(audioConfig.getEqualizerGain(0) == 12f, "slider 10 max -> EQ#0 +12dB");
            near(FloatPropertyFactory.getRateProperty(10).get(state), 1, "slider 10 reads back");
            FloatPropertyFactory.getRateWriter(16).set(state, 0.27f);
            check(audioConfig.getEqualizerGain(6) == -6f, "slider rounds to 1dB: " + audioConfig.getEqualizerGain(6));
            near(FloatPropertyFactory.getRateProperty(16).get(state), 0.25, "slider snaps to the rounded gain");
            eq(IntegerPropertyFactory.getIntegerProperty(50).get(state), 12, "number 50");
            eq(IntegerPropertyFactory.getIntegerProperty(56).get(state), -6, "number 56");
            check(applied.size() == 2 && applied.get(1).getGain(6) == -6f, "slider changes reach the driver");
            FloatPropertyFactory.getRateWriter(16).set(state, 0.26f);
            check(applied.size() == 2, "unchanged rounded gain is not re-applied");

            eq(IntegerPropertyFactory.getImageIndexProperty(29).get(state), 0, "EQ button off");
            EventFactory.getEvent(29).exec(state);
            check(audioConfig.isEqualizerEnabled(), "event 29 toggles EQ on");
            eq(IntegerPropertyFactory.getImageIndexProperty(29).get(state), 1, "EQ button on");
            check(applied.get(applied.size() - 1).isEnabled(), "toggle reaches the driver");

            var api = api(state);
            check(api.get("equalizer_supported").call().toboolean(), "lua supported");
            eq(api.get("equalizer_bands").call().toint(), EqualizerSettings.BANDS, "lua bands");
            near(api.get("equalizer_frequency").call(LuaValue.valueOf(3)).todouble(), 1000, "lua frequency");
            check(api.get("set_equalizer_gain").call(LuaValue.valueOf(3), LuaValue.valueOf(-5.4)).toboolean(), "lua set gain");
            near(api.get("equalizer_gain").call(LuaValue.valueOf(3)).todouble(), -5, "lua gain rounded");
            check(!api.get("set_equalizer_gain").call(LuaValue.valueOf(7), LuaValue.valueOf(1)).toboolean(), "lua rejects bad band");
            check(api.get("set_equalizer_enabled").call(LuaValue.FALSE).toboolean() && !audioConfig.isEqualizerEnabled(), "lua disable");
            check(api.get("reset_equalizer").call().toboolean() && audioConfig.getEqualizerSettings().getGain(0) == 0f, "lua reset");
            check(!applied.get(applied.size() - 1).isEnabled() && applied.get(applied.size() - 1).getGain(3) == 0f, "lua changes reach the driver");
        } finally {
            set(f.main, MainController.class, "audio", null);
            f.main.getConfig().setAudioConfig(new AudioConfig());
        }
    }

    /** LR2互換のFXボタン(20-28)・スライダー(20-25)・数値(60-65)とLua APIが設定とドライバを更新する */
    private static void verifyEffects(Fixture f) throws Exception {
        var applied = new java.util.ArrayList<EffectSettings>();
        var audio = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                new Class<?>[]{AudioDriver.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("setEffects")) applied.add((EffectSettings) arguments[0]);
                    if (method.getName().equals("isEffectSupported")) return true;
                    return method.getReturnType() == boolean.class ? false : null;
                });
        set(f.main, MainController.class, "audio", audio);
        try {
            var state = new SkinConfiguration(f.main, f.player);
            var audioConfig = f.main.getConfig().getAudioConfig();

            eq(IntegerPropertyFactory.getImageIndexProperty(20).get(state), 0, "FX#0 type none");
            EventFactory.getEvent(20).exec(state, 1);
            eq(audioConfig.getEffectType(0), EffectType.REVERB.ordinal(), "event 20 -> reverb");
            EventFactory.getEvent(21).exec(state, -1);
            eq(audioConfig.getEffectType(1), EffectType.DISTORTION.ordinal(), "event 21 backwards wraps to dist");
            eq(IntegerPropertyFactory.getImageIndexProperty(21).get(state), 7, "FX#1 type index");
            EventFactory.getEvent(25).exec(state);
            check(audioConfig.isEffectEnabled(2), "event 25 toggles FX#2");
            eq(IntegerPropertyFactory.getImageIndexProperty(25).get(state), 1, "FX#2 button on");
            eq(IntegerPropertyFactory.getImageIndexProperty(23).get(state), 0, "FX#0 button off");
            EventFactory.getEvent(28).exec(state, 1);
            eq(audioConfig.getEffectTarget(2), EffectTarget.KEY.ordinal(), "event 28 -> key");
            eq(IntegerPropertyFactory.getImageIndexProperty(28).get(state), 1, "FX#2 target index");

            FloatPropertyFactory.getRateWriter(25).set(state, 0.734f);
            eq(audioConfig.getEffectParam(2, 1), 73, "slider 25 -> FX#2 p1");
            eq(IntegerPropertyFactory.getIntegerProperty(65).get(state), 73, "number 65");
            near(FloatPropertyFactory.getRateProperty(25).get(state), 0.73, "slider 25 reads back");
            FloatPropertyFactory.getRateWriter(20).set(state, 0.1f);
            eq(audioConfig.getEffectParam(0, 0), 10, "slider 20 outside play -> FX#0 p0");
            eq(IntegerPropertyFactory.getIntegerProperty(60).get(state), 10, "number 60");
            near(FloatPropertyFactory.getRateProperty(20).get(state), 0.1, "slider 20 reads FX#0 p0 outside play");
            FloatPropertyFactory.getRateWriter("effect0_param1").set(state, 0.2f);
            eq(audioConfig.getEffectParam(0, 1), 20, "named slider effect0_param1");
            int count = applied.size();
            FloatPropertyFactory.getRateWriter(25).set(state, 0.73f);
            check(applied.size() == count, "unchanged param is not re-applied");
            var last = applied.get(applied.size() - 1);
            check(last.getType(0) == EffectType.REVERB && last.isActive(2) == false && last.getParam(0, 1) == 20,
                    "changes reach the driver: " + last);

            var player = allocate(BMSPlayer.class);
            f.initialize(player);
            var practice = new PracticeConfiguration();
            var model = new BMSModel();
            model.setMode(Mode.BEAT_7K);
            set(practice, PracticeConfiguration.class, "model", model);
            set(practice, PracticeConfiguration.class, "visibleItemCount", 1);
            set(player, BMSPlayer.class, "practice", practice);
            eq(bms.player.beatoraja.skin.SkinProperty.SLIDER_PRACTICE_POSITION, 27, "practice slider constant");
            check(FloatPropertyFactory.getRateProperty(27) == FloatPropertyFactory.getRateProperty("practice_position"),
                    "practice numeric and named getters match");
            check(FloatPropertyFactory.getRateWriter(27) == FloatPropertyFactory.getRateWriter("practice_position"),
                    "practice numeric and named writers match");
            check(FloatPropertyFactory.getRateProperty(20) == FloatPropertyFactory.getRateProperty("effect0_param0"),
                    "FX numeric and named getters match");
            check(FloatPropertyFactory.getRateWriter(20) == FloatPropertyFactory.getRateWriter("effect0_param0"),
                    "FX numeric and named writers match");

            FloatPropertyFactory.getRateWriter(27).set(player, 1f);
            near(practice.getItemScrollPosition(), 1, "slider 27 scrolls practice menu");
            near(FloatPropertyFactory.getFloatProperty(27).get(player), 1, "float getter reads practice slider");
            eq(audioConfig.getEffectParam(0, 0), 10, "practice slider leaves FX unchanged");
            FloatPropertyFactory.getRateWriter(20).set(player, 0.4f);
            eq(audioConfig.getEffectParam(0, 0), 40, "slider 20 controls FX during play");
            near(FloatPropertyFactory.getRateProperty(20).get(player), 0.4, "slider 20 reads FX during play");
            near(practice.getItemScrollPosition(), 1, "FX slider leaves practice menu unchanged");
            FloatPropertyFactory.getRateWriter("practice_position").set(player, 0f);
            near(practice.getItemScrollPosition(), 0, "named practice writer scrolls menu");
            near(FloatPropertyFactory.getRateProperty(27).get(player), 0, "numeric getter follows named writer");
            FloatPropertyFactory.getRateWriter(27).set(state, 1f);
            FloatPropertyFactory.getRateWriter("practice_position").set(state, 1f);
            near(FloatPropertyFactory.getRateProperty(27).get(state), 0, "practice slider outside play returns zero");
            eq(audioConfig.getEffectParam(0, 0), 40, "practice slider outside play leaves FX unchanged");

            var api = api(state);
            check(api.get("effect_supported").call().toboolean(), "lua supported");
            eq(api.get("effect_slots").call().toint(), EffectSettings.SLOTS, "lua slots");
            check(api.get("set_effect_type").call(LuaValue.valueOf(1), LuaValue.valueOf(EffectType.DELAY.ordinal())).toboolean(), "lua set type");
            eq(api.get("effect_type").call(LuaValue.valueOf(1)).toint(), EffectType.DELAY.ordinal(), "lua type");
            check(api.get("set_effect_target").call(LuaValue.valueOf(1), LuaValue.valueOf(2)).toboolean(), "lua set target");
            eq(api.get("effect_target").call(LuaValue.valueOf(1)).toint(), 2, "lua target");
            check(api.get("set_effect_param").call(LuaValue.valueOf(1), LuaValue.valueOf(0), LuaValue.valueOf(150)).toboolean(), "lua set param");
            eq(api.get("effect_param").call(LuaValue.valueOf(1), LuaValue.valueOf(0)).toint(), 100, "lua param clamped");
            check(api.get("set_effect_enabled").call(LuaValue.valueOf(1), LuaValue.TRUE).toboolean(), "lua enable");
            check(api.get("effect_enabled").call(LuaValue.valueOf(1)).toboolean(), "lua enabled");
            check(!api.get("set_effect_type").call(LuaValue.valueOf(3), LuaValue.valueOf(1)).toboolean(), "lua rejects bad slot");
            check(!api.get("set_effect_type").call(LuaValue.valueOf(0), LuaValue.valueOf(8)).toboolean(), "lua rejects bad type");
            check(api.get("effect_type").call(LuaValue.valueOf(-1)).isnil(), "lua bad slot -> nil");
            last = applied.get(applied.size() - 1);
            check(last.isActive(1) && last.getTarget(1) == EffectTarget.BGM && last.getParam(1, 0) == 100,
                    "lua changes reach the driver: " + last);
        } finally {
            set(f.main, MainController.class, "audio", null);
            f.main.getConfig().setAudioConfig(new AudioConfig());
        }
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
            set(main, MainController.class, "ir", new IRStatus[0]);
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

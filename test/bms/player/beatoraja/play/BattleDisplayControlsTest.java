package bms.player.beatoraja.play;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.JudgeManager;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.play.skin.SkinNote;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.util.Resolution;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Json;
import java.util.Arrays;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

/** Exercises both side controls, real note positions, profile persistence and LR2 values. */
public final class BattleDisplayControlsTest {
    public static void main(String[] args) throws Exception {
        persistence();
        visibilityOptions();
        defaultSkins();
        for (Mode mode : new Mode[]{Mode.BEAT_10K, Mode.BEAT_14K, Mode.KEYBOARD_24K_DOUBLE}) {
            controls(mode);
        }
        fixedSpeedAndReplay();
        drawing();
        System.out.println("BattleDisplayControlsTest passed");
    }

    private static void defaultSkins() throws Exception {
        for (String name : new String[]{"play10.json", "play14.json", "play24double.json"}) {
            var json = new com.badlogic.gdx.utils.JsonReader().parse(java.nio.file.Files.readString(java.nio.file.Path.of("skin/default", name)));
            boolean rightCover = false;
            for (var slider : json.get("slider")) {
                if (slider.getInt("id") == 1061) {
                    rightCover = slider.getInt("type") == 5;
                }
            }
            check(rightCover, name + ": right cover uses the 2P slider value");
        }
    }

    private static void visibilityOptions() throws Exception {
        var definition = new com.badlogic.gdx.utils.JsonReader().parse(java.nio.file.Files.readString(java.nio.file.Path.of("skin/default/select.json")));
        for (int side = 0; side < 2; side++) {
            String id = "note-visibility" + (side + 1) + "p";
            boolean button = false, label = false;
            for (var image : definition.get("image")) {
                if ((id + "-button").equals(image.getString("id"))) button = image.getInt("act") == 50 + side;
            }
            for (var text : definition.get("text")) {
                if (id.equals(text.getString("id"))) label = text.getInt("ref") == 84 + side;
            }
            check(button && label, "default select exposes each side's control and state");
        }
        var json = new Json();
        check(json.fromJson(PlayConfig.class, "{}").getNoteVisibility() == 0, "old profiles default to OFF");
        var mode = new PlayModeConfig(Mode.BEAT_14K);
        var selector = allocate(Selection.class);
        selector.configs = new PlayConfig[]{mode.getPlayconfig(), mode.getBattle2PPlayconfig()};
        EventFactory.getEvent(50).exec(selector, 1, 0);
        EventFactory.getEvent(51).exec(selector, 1, 0);
        EventFactory.getEvent(51).exec(selector, 1, 0);
        check(IntegerPropertyFactory.getImageIndexProperty(50).get(selector) == 1, "1P HIDDEN button value");
        check(IntegerPropertyFactory.getImageIndexProperty(51).get(selector) == 2, "2P SUDDEN button value");
        check(StringPropertyFactory.getStringProperty(84).get(selector).equals("HIDDEN"), "1P LR2 label");
        check(StringPropertyFactory.getStringProperty(85).get(selector).equals("SUDDEN"), "2P LR2 label");
        EventFactory.getEvent(51).exec(selector, -1, 0);
        EventFactory.getEvent(51).exec(selector, -1, 0);
        EventFactory.getEvent(51).exec(selector, -1, 0);
        check(selector.configs[1].getNoteVisibility() == 3 && selector.configs[0].getNoteVisibility() == 1,
                "reverse wrap and side isolation");
        var restored = json.fromJson(PlayModeConfig.class, json.toJson(mode));
        check(restored.getPlayconfig().getNoteVisibility() == 1 && restored.getBattle2PPlayconfig().getNoteVisibility() == 3,
                "both settings persist per mode");
        var f = new Fixture(Mode.BEAT_14K);
        set(f.player, BMSPlayer.class, "restoredBattle2PConfig", restored.getBattle2PPlayconfig());
        check(f.player.battle2PDisplayConfig().getNoteVisibility() == 3, "restore the 2P replay mask");
        f.left.getPlayConfig().setNoteVisibility(2); f.right.getPlayConfig().setNoteVisibility(3);
        var save = BMSPlayer.class.getDeclaredMethod("saveConfig"); save.setAccessible(true); save.invoke(f.player);
        var replay = new ReplayData(); replay.config = f.left.getPlayConfig().clone(); replay.config2P = f.right.getPlayConfig().clone();
        var roundTrip = json.fromJson(ReplayData.class, json.toJson(replay));
        check(roundTrip.config.getNoteVisibility() == 2 && roundTrip.config2P.getNoteVisibility() == 3, "replay mask round trip");
        check(f.settings.getMode14().getBattle2PPlayconfig().getNoteVisibility() == 3, "save the 2P mask");
    }

    private static final class Selection extends bms.player.beatoraja.select.MusicSelector {
        PlayConfig[] configs;
        private Selection() { super(null, false); }
        @Override public PlayConfig getSelectedBarPlayConfig() { return configs[0]; }
        @Override public PlayConfig getSelectedBarPlayConfig(int side) { return configs[side]; }
        @Override public void play(SystemSoundManager.SoundType sound) { }
    }

    private static void persistence() {
        var json = new Json();
        var mode = json.fromJson(PlayModeConfig.class, "{}");
        mode.getPlayconfig().setHispeed(2);
        near(2, mode.getBattle2PPlayconfig().getHispeed());
        check(mode.getBattle2PPlayconfig() != mode.getPlayconfig(), "independent legacy default");
        mode.getBattle2PPlayconfig().setHispeed(3);
        mode.getBattle2PPlayconfig().setLanecover(.4f);
        var restored = json.fromJson(PlayModeConfig.class, json.toJson(mode));
        near(2, restored.getPlayconfig().getHispeed());
        near(3, restored.getBattle2PPlayconfig().getHispeed());
        near(.4f, restored.getBattle2PPlayconfig().getLanecover());
        var replay = new ReplayData();
        replay.config = mode.getPlayconfig().clone();
        replay.config2P = mode.getBattle2PPlayconfig().clone();
        var read = json.fromJson(ReplayData.class, json.toJson(replay));
        near(3, read.config2P.getHispeed());
        check(json.fromJson(ReplayData.class, "{}").config2P == null, "legacy replay fallback");
    }

    private static void controls(Mode mode) throws Exception {
        var f = new Fixture(mode);
        int half = mode == Mode.BEAT_10K ? 7 : mode == Mode.BEAT_14K ? 9 : 26;
        var toggle = new Fixture(mode);
        toggle.input.startChanged(1, true); toggle.controls.input();
        toggle.input.startChanged(1, false); toggle.controls.input();
        toggle.input.startChanged(1, true); toggle.controls.input();
        check(toggle.left.isEnableLanecover() && !toggle.right.isEnableLanecover(), "2P double START only toggles 2P cover");
        // A 1P START cannot change 2P, even if its keys are pressed.
        f.input.startChanged(0, true);
        f.controls.input(); f.controls.input();
        f.input.setKeyState(half + 1, true, 1000); f.controls.input();
        near(2, f.left.getHispeed()); near(3, f.right.getHispeed());
        f.input.setKeyState(half + 1, false, 2000); f.controls.input();
        f.input.startChanged(1, true); f.controls.input(); f.controls.input();
        f.input.setKeyState(half + 1, true, 3000); f.controls.input();
        near(2, f.left.getHispeed()); near(3.25f, f.right.getHispeed());
        f.input.setKeyState(1, true, 4000); f.controls.input();
        near(2.25f, f.left.getHispeed()); near(3.25f, f.right.getHispeed());
        check(f.input.startPressed(), "aggregate menu control");
        f.input.startChanged(0, false);
        check(f.input.startPressed(1) && !f.input.startPressed(0), "release is side-local");
        int scratch = half + (mode == Mode.BEAT_10K ? 5 : mode == Mode.BEAT_14K ? 7 : 25);
        f.input.setAnalogState(scratch, true, 0); f.input.resetAnalogInput(scratch);
        f.input.setAnalogState(scratch, true, .0085f); f.controls.input();
        near(.2f, f.left.getLanecover()); near(.401f, f.right.getLanecover());
        // SELECT belongs to its own side, even while 1P START is held.
        f.input.startChanged(1, false); f.input.setSelectPressed(1, true);
        f.controls.input(); f.controls.input();
        f.input.setKeyState(half + 1, false, 5000); f.controls.input();
        int before = f.right.getDuration();
        f.input.setKeyState(half + 1, true, 6000); f.controls.input();
        check(f.right.getDuration() == before + 1, "2P SELECT green-number control");
        // Shared keyboard START still routes each key to its own half.
        f.input.setSelectPressed(1, false); f.input.startChanged(true);
        f.controls.input(); f.controls.input();
        f.input.setKeyState(half + 1, false, 7000); f.controls.input();
        f.input.setKeyState(half + 1, true, 8000); f.controls.input();
        near(3.5f, f.right.getHispeed()); near(2.25f, f.left.getHispeed());
        f.right.setEnableLanecover(true);
        near(.401f, FloatPropertyFactory.getRateProperty(5).get(f.player));
        check(IntegerPropertyFactory.getIntegerProperty(11).get(f.player) == 350, "2P LR2 hispeed");
        check(IntegerPropertyFactory.getIntegerProperty(15).get(f.player) == 401, "2P LR2 cover amount");
        var save = BMSPlayer.class.getDeclaredMethod("saveConfig"); save.setAccessible(true); save.invoke(f.player);
        near(3.5f, f.settings.getPlayConfig(mode).getBattle2PPlayconfig().getHispeed());
        near(.401f, f.settings.getPlayConfig(mode).getBattle2PPlayconfig().getLanecover());
        f.input.resetStartSelect();
        check(!f.input.startPressed() && !f.input.isSelectPressed(), "leave-play reset clears every control source");
    }

    private static void fixedSpeedAndReplay() throws Exception {
        var f = new Fixture(Mode.BEAT_14K);
        var mode = f.settings.getMode14();
        mode.getPlayconfig().setFixhispeed(PlayConfig.FIX_HISPEED_MAINBPM);
        var restored = mode.getBattle2PPlayconfig().clone();
        restored.setHispeed(4); restored.setLanecover(.6f);
        set(f.player, BMSPlayer.class, "restoredBattle2PConfig", restored);
        var display = f.player.battle2PDisplayConfig();
        check(display.getFixhispeed() == PlayConfig.FIX_HISPEED_MAINBPM, "HS-FIX remains shared");
        near(4, display.getHispeed()); near(.6f, display.getLanecover());
        near(3, mode.getBattle2PPlayconfig().getHispeed()); // replay does not replace the profile
        set(f.right, LaneRenderer.class, "playconfig", display);
        set(f.right, LaneRenderer.class, "basebpm", 120d);
        f.right.setDuration(500);
        near(1.6f, f.right.getHispeed()); near(2, f.left.getHispeed());
        var save = BMSPlayer.class.getDeclaredMethod("saveConfig"); save.setAccessible(true); save.invoke(f.player);
        check(mode.getBattle2PPlayconfig().getDuration() == 500, "save the 2P green number even after changing shared HS-FIX");
    }

    private static void drawing() throws Exception {
        com.badlogic.gdx.utils.GdxNativesLoader.load();
        try (var gl = new MockTextureEnvironment()) {
            var texture = gl.createTexture();
            try {
                var f = new Fixture(Mode.BEAT_14K);
                f.left.getPlayConfig().setHispeed(1);
                f.right.getPlayConfig().setHispeed(2);
                var header = new SkinHeader(); header.setSourceResolution(Resolution.HD); header.setDestinationResolution(Resolution.HD);
                var skin = new PlaySkin(header); skin.setLaneGroupRegion(new Rectangle[0]);
                set(f.player, MainState.class, "skin", skin);
                var lanes = new SkinNote.SkinLane[16];
                for (int i = 0; i < lanes.length; i++) {
                    var lane = lanes[i] = allocate(SkinNote.SkinLane.class);
                    lane.region = new Rectangle(i < 8 ? 100 : 500, 100, 40, 600);
                    lane.scale = 8; lane.dstnote2 = Integer.MIN_VALUE;
                    lane.noteImage = new TextureRegion(texture);
                }
                var tl = new TimeLine(.25, 1_000_000, 16); tl.setBPM(120); tl.setScroll(1);
                tl.setNote(0, new NormalNote(0)); tl.setNote(8, new NormalNote(0));
                var timelines = new TimeLine[]{tl};
                for (var renderer : new LaneRenderer[]{f.left, f.right}) set(renderer, LaneRenderer.class, "timelines", timelines);
                var batch = SkinObjectOffsetCenterTest.recordingBatch();
                var sprite = SkinObjectOffsetCenterTest.renderer(batch);
                f.left.drawLane(sprite, 0, lanes, new SkinOffset[0], 0);
                check(batch.draws.size() == 2, "one note per side without duplicate rendering");
                near(250, batch.draws.get(0).y()); near(400, batch.draws.get(1).y());
                near(-120, f.player.getOffsetValue(SkinProperty.OFFSET_LANECOVER).y);
                near(-240, f.player.getOffsetValue(SkinProperty.OFFSET_LANECOVER_2P).y);
                visibilityDrawing(f, lanes, sprite);
            } finally { texture.dispose(); }
        }
    }

    private static void visibilityDrawing(Fixture f, SkinNote.SkinLane[] lanes, Skin.SkinObjectRenderer sprite) throws Exception {
        var previousGraphics = com.badlogic.gdx.Gdx.graphics;
        var previousGL = com.badlogic.gdx.Gdx.gl;
        var clips = new java.util.ArrayList<int[]>();
        com.badlogic.gdx.Gdx.graphics = (com.badlogic.gdx.Graphics)java.lang.reflect.Proxy.newProxyInstance(
                com.badlogic.gdx.Graphics.class.getClassLoader(), new Class<?>[]{com.badlogic.gdx.Graphics.class},
                (proxy, method, args) -> switch(method.getName()) {
                    case "getWidth", "getBackBufferWidth" -> 1280;
                    case "getHeight", "getBackBufferHeight" -> 720;
                    default -> method.invoke(previousGraphics, args);
                });
        com.badlogic.gdx.Gdx.gl = (com.badlogic.gdx.graphics.GL20)java.lang.reflect.Proxy.newProxyInstance(
                com.badlogic.gdx.graphics.GL20.class.getClassLoader(), new Class<?>[]{com.badlogic.gdx.graphics.GL20.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("glScissor")) clips.add(new int[]{(int)args[0], (int)args[1], (int)args[2], (int)args[3]});
                    return method.invoke(previousGL, args);
                });
        try {
            var camera = new com.badlogic.gdx.graphics.OrthographicCamera(); camera.setToOrtho(false, 1280, 720);
            set(sprite, Skin.SkinObjectRenderer.class, "camera", camera);
            set(sprite, Skin.SkinObjectRenderer.class, "clipBounds", new Rectangle());
            set(sprite, Skin.SkinObjectRenderer.class, "scissors", new com.badlogic.gdx.utils.Array<Rectangle>());
            set(sprite.getSpriteBatch(), com.badlogic.gdx.graphics.g2d.SpriteBatch.class, "transformMatrix", new com.badlogic.gdx.math.Matrix4());
            f.left.getPlayConfig().setNoteVisibility(1);
            f.right.getPlayConfig().setNoteVisibility(3);
            f.left.drawLane(sprite, 0, lanes, new SkinOffset[0], 0);
            check(clips.size() == 2, "both sides apply their own scissor");
            check(Arrays.equals(clips.get(0), new int[]{0,292,1280,288}), "HIDDEN uses 1P visible height");
            check(Arrays.equals(clips.get(1), new int[]{0,226,1280,36}), "HIDDEN+SUDDEN uses 2P visible height");
            check(com.badlogic.gdx.scenes.scene2d.utils.ScissorStack.peekScissors() == null, "no clip leaks into the rest of the skin");
            clips.clear(); f.left.getPlayConfig().setNoteVisibility(2); f.right.getPlayConfig().setNoteVisibility(0);
            f.left.drawLane(sprite, 0, lanes, new SkinOffset[0], 0);
            check(clips.size() == 1 && Arrays.equals(clips.get(0), new int[]{0,100,1280,192}), "SUDDEN hides only 1P upper notes");
            clips.clear(); f.left.getPlayConfig().setNoteVisibility(0);
            f.left.drawLane(sprite, 0, lanes, new SkinOffset[0], 0);
            check(clips.isEmpty(), "OFF does not clip");
        } finally {
            com.badlogic.gdx.Gdx.graphics = previousGraphics;
            com.badlogic.gdx.Gdx.gl = previousGL;
        }
    }

    private static final class Fixture {
        final PlayerConfig settings = new PlayerConfig();
        final LaneRenderer left = allocate(LaneRenderer.class), right = allocate(LaneRenderer.class);
        final BMSPlayer player = allocate(BMSPlayer.class);
        final BMSPlayerInputProcessor input;
        final ControlInputProcessor controls;
        Fixture(Mode mode) throws Exception {
            var saved = settings.getPlayConfig(mode).getPlayconfig();
            saved.setHispeed(2); saved.setHispeedMargin(.25f); saved.setFixhispeed(PlayConfig.FIX_HISPEED_OFF);
            saved.setEnablelanecover(true); saved.setLanecover(.2f);
            var second = settings.getPlayConfig(mode).getBattle2PPlayconfig(); second.setHispeed(3); second.setLanecover(.4f);
            input = input(settings.getPlayConfig(mode).getKeyboardConfig());
            set(input, BMSPlayerInputProcessor.class, "analogScroll", true);
            set(input, BMSPlayerInputProcessor.class, "lastAnalogValue", new float[256]);
            set(input, BMSPlayerInputProcessor.class, "analogLastResetTime", new long[256]);
            var main = allocate(MainController.class);
            set(main, MainController.class, "input", input); set(main, MainController.class, "player", settings);
            var offsets = new SkinOffset[SkinProperty.OFFSET_MAX + 1]; Arrays.setAll(offsets, i -> new SkinOffset());
            set(main, MainController.class, "offset", offsets);
            var resource = allocate(PlayerResource.class); set(resource, PlayerResource.class, "pconfig", settings);
            var model = new BMSModel(); model.setMode(mode); model.setBpm(120);
            set(resource, PlayerResource.class, "model", model);
            set(player, MainState.class, "main", main); set(player, MainState.class, "resource", resource);
            set(player, MainState.class, "timer", new TimerManager()); set(player, BMSPlayer.class, "model", model);
            set(player, BMSPlayer.class, "state", BMSPlayer.STATE_PLAY);
            var info = new ReplayData(); info.keyModeConvert = KeyModeConvert.BATTLE.id();
            set(player, BMSPlayer.class, "playinfo", info);
            var judge = allocate(JudgeManager.class); var score = new ScoreData(); score.setNotes(1);
            set(judge, AbstractJudgeManager.class, "score", score);
            set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{new BMSPlayer.PlayerProperty(left, judge, null, null)});
            set(player, BMSPlayer.class, "battleLaneRenderer", right);
            for (int side = 0; side < 2; side++) {
                var renderer = side == 0 ? left : right;
                set(renderer, LaneRenderer.class, "main", player); set(renderer, LaneRenderer.class, "model", model);
                set(renderer, LaneRenderer.class, "config", settings);
                set(renderer, LaneRenderer.class, "playconfig", (side == 0 ? saved : second).clone());
                set(renderer, LaneRenderer.class, "side", side);
                set(renderer, LaneRenderer.class, "visibilityClip", new Rectangle());
                set(renderer, LaneRenderer.class, "hispeedmargin", .25f);
            }
            controls = new ControlInputProcessor(player, BMSPlayerMode.PLAY);
        }
    }
    private static void near(float expected, float actual) {
        if (Math.abs(expected - actual) > .0001f) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}

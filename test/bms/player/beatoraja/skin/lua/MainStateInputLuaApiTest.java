package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import java.lang.reflect.Proxy;

import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.song.SongData;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Input API checks without a native window or controller. */
public final class MainStateInputLuaApiTest {

    public static void main(String[] args) throws Exception {
        verifyResultConstant();
        Input oldInput = Gdx.input;
        Graphics oldGraphics = Gdx.graphics;
        try {
            Gdx.input = (Input) Proxy.newProxyInstance(Input.class.getClassLoader(), new Class<?>[]{Input.class},
                    (proxy, method, values) -> switch (method.getName()) {
                        case "isKeyPressed", "isKeyJustPressed" -> (int) values[0] == Input.Keys.LEFT;
                        case "isButtonPressed" -> (int) values[0] == Input.Buttons.RIGHT;
                        case "getX" -> 120;
                        case "getY" -> 80;
                        default -> throw new AssertionError("Unexpected input method: " + method.getName());
                    });
            Gdx.graphics = (Graphics) Proxy.newProxyInstance(Graphics.class.getClassLoader(), new Class<?>[]{Graphics.class},
                    (proxy, method, values) -> switch (method.getName()) {
                        case "getWidth" -> 800;
                        case "getHeight" -> 600;
                        default -> throw new AssertionError("Unexpected graphics method: " + method.getName());
                    });
            LuaTable api = new LuaTable();
            new MainStatePropertyLuaApiExporter(null).export(api);
            check(api.get("key_pressed").call(LuaValue.valueOf("LEFT")).toboolean(), "Existing key name API");
            check(api.get("key_pressed").call(LuaValue.valueOf("Left")).toboolean(), "Display key name");
            check(api.get("key_just_pressed").call(LuaValue.valueOf("LEFT")).toboolean(), "Key name edge");
            check(api.get("key_just_pressed").call(LuaValue.valueOf(Input.Keys.LEFT)).toboolean(), "Repeated numeric edge");
            check(!api.get("key_just_pressed").call(LuaValue.valueOf("UNKNOWN_KEY")).toboolean(), "Unknown key");
            check(!api.get("key_pressed").call(LuaValue.valueOf(256)).toboolean(), "Out-of-range key");
            check(api.get("mouse_pressed").call(LuaValue.valueOf(1)).toboolean(), "Right mouse button");
            check(!api.get("mouse_pressed").call(LuaValue.valueOf(-1)).toboolean(), "Invalid mouse button");
            check(!api.get("mouse_pressed").call(LuaValue.valueOf(1.5)).toboolean(), "Fractional mouse button");
            check(!api.get("key_pressed").call(LuaValue.valueOf(Double.NaN)).toboolean(), "Non-finite key");
            check(!api.get("mouse_pressed").call(LuaValue.valueOf("LEFT")).toboolean(), "Button IDs are numeric");
            check(!api.get("input_pressed").call(LuaValue.valueOf(0)).toboolean(), "No logical input context");
            check(!api.get("start_pressed").call().toboolean(), "No START context");
            check(!api.get("select_pressed").call().toboolean(), "No SELECT context");
            check(!api.get("mouse_just_pressed").call(LuaValue.valueOf(0)).toboolean(), "No mouse edge context");
            check(api.get("mouse_x").call().todouble() == 120, "Window X fallback");
            check(api.get("mouse_y").call().todouble() == 520, "Bottom-left Y fallback");
            Gdx.input = null;
            Gdx.graphics = null;
            check(!api.get("key_just_pressed").call(LuaValue.valueOf(21)).toboolean(), "Missing keyboard");
            check(!api.get("mouse_pressed").call(LuaValue.valueOf(0)).toboolean(), "Missing mouse");
            check(api.get("mouse_x").call().todouble() == 0 && api.get("mouse_y").call().todouble() == 0, "Missing coordinates");
        } finally {
            Gdx.input = oldInput;
            Gdx.graphics = oldGraphics;
        }
    }

    private static void verifyResultConstant() throws Exception {
        var resource = allocate(PlayerResource.class);
        var config = new PlayerConfig();
        set(resource, PlayerResource.class, "pconfig", config);
        var song = new SongData();
        song.setMode(Mode.BEAT_7K.id);
        resource.setSongdata(song);
        var main = allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        for (MainState result : new MainState[]{new MusicResult(main), new CourseResult(main)}) {
            var api = new LuaTable();
            new MainStatePropertyLuaApiExporter(result).export(api);
            var event = api.get("event_index");
            var id = LuaValue.valueOf(400);
            var playConfig = config.getPlayConfig(Mode.BEAT_7K).getPlayconfig();
            resource.setSongdata(song);
            resource.setReplayData(null);
            playConfig.setEnableConstant(true);
            check(event.call(id).toint() == 1, "Result CONSTANT uses the chart mode's configuration");
            playConfig.setEnableConstant(false);
            check(event.call(id).toint() == 0, "Result CONSTANT OFF");
            var replay = new ReplayData();
            resource.setReplayData(replay);
            check(event.call(id).toint() == 0, "Replay without configuration falls back to chart configuration");
            replay.config = new PlayConfig();
            replay.config.setEnableConstant(true);
            check(event.call(id).toint() == 1, "Result uses the recorded CONSTANT setting");
            playConfig.setEnableConstant(true);
            replay.config.setEnableConstant(false);
            check(event.call(id).toint() == 0, "Recorded OFF takes precedence over current ON");
            resource.setSongdata(null);
            check(event.call(id).toint() == 0, "Recorded setting is available without song data");
            resource.setReplayData(null);
            check(event.call(id).toint() == -1, "Missing result context retains the unavailable value");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

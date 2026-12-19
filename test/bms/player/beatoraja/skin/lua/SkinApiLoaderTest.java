package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.skin.json.*;
import bms.player.beatoraja.skin.property.*;
import com.badlogic.gdx.utils.Json;
import java.nio.file.Files;
import java.nio.file.Path;

/** Check header negotiation and real deserializers without requiring a graphics context. */
public final class SkinApiLoaderTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("skin-api-test");
        Path jsonPath = root.resolve("test.json");
        Path luaPath = root.resolve("test.luaskin");
        try {
            var loader = new JSONSkinLoader();
            Files.writeString(jsonPath, "{\"type\":8}");
            check(loader.loadHeader(jsonPath) != null, "legacy header");
            Files.writeString(jsonPath, "{\"type\":8,\"apiVersion\":3}");
            check(loader.loadHeader(jsonPath) == null, "future version");
            Files.writeString(jsonPath, "{\"type\":8,\"requires\":[\"missing\"]}");
            check(loader.loadHeader(jsonPath) == null, "missing required feature");
            Files.writeString(luaPath, """
                    assert(require("skin_api") == skin_api)
                    assert(skin_api.version() == 2 and skin_api.supports("named_ref"))
                    assert(not skin_api.supports("unknown"))
                    return {type=8, apiVersion=2, requires={"named_event"}, optional={"future"}}
                    """);
            check(LuaSkinLoader.loadSandboxedHeader(luaPath) != null, "sandbox features");
            Files.writeString(luaPath, "return {type=8,requires={'unavailable'}}");
            check(LuaSkinLoader.loadSandboxedHeader(luaPath) == null, "sandbox requirements");

            var lua = new SkinLuaAccessor(false);
            try {
                var json = new Json();
                new JsonSkinSerializer(lua, java.io.File::new).setSerializers(json, null, jsonPath);
                verify(json.fromJson(JsonSkin.Skin.class, """
                        {"type":8,"image":[{"ref":"keyconfig_mode","act":"keyconfig_mode","timer":"timer_ready"}],
                         "text":[{"ref":"keyconfig_mode"},{"ref":"key1"},{"ref":3100}],
                         "value":[{"ref":"score"}],"floatvalue":[{"ref":"perfect_rate"}],
                         "graph":[{"type":"score","isRefNum":true}],"slider":[{"type":"music_progress"}],
                         "destination":[{"offset":"offset_all","offsets":[3,"offset_lanecover"],"op":["keyconfig_waiting_input"]}]}
                        """));
            } finally {
                lua.dispose();
            }
            new LuaProbe().verifyDefinition();
        } finally {
            Files.deleteIfExists(jsonPath);
            Files.deleteIfExists(luaPath);
            Files.deleteIfExists(root);
        }
        System.out.println("SkinApiLoaderTest passed");
    }

    private static final class LuaProbe extends LuaSkinLoader {
        void verifyDefinition() {
            try {
                var ui = fromLuaValue(JsonSkin.Skin.class, lua.exec("""
                        assert(skin_api.supports("pointer") and skin_api.supports("shape"))
                        return {shape={{id="disc",type="arc",onClick="keyconfig_assign"}},
                            image={{id="bar",ninepatch={1,2,3,4},onWheel="change_skin"}},
                            destination={{id="bar",hitRect={x=-2,y=-3,w=54,h=56},
                                dst={{color="#FF00FF",easing="easeOutCubic"}}}}}
                        """));
                check(ui.image[0].onWheel.getEventId() == 190 && ui.shape[0].onClick.getEventId() == 3101,
                        "Lua pointer events");
                check(ui.image[0].ninepatch[3] == 4 && ui.destination[0].hitRect.x == -2
                        && ui.destination[0].dst[0].easing.equals("easeOutCubic"), "Lua layout");
                verify(fromLuaValue(JsonSkin.Skin.class, lua.exec("""
                        return {type=8,image={{ref="keyconfig_mode",act="keyconfig_mode",timer="timer_ready"}},
                            text={{ref="keyconfig_mode"},{ref="key1"},{ref=3100}},
                            value={{ref="score"}},floatvalue={{ref="perfect_rate"}},
                            graph={{type="score",isRefNum=true}},slider={{type="music_progress"}},
                            destination={{offset="offset_all",offsets={3,"offset_lanecover"},op={"keyconfig_waiting_input"}}}}
                        """)));
            } finally {
                lua.dispose();
            }
        }
    }

    private static void verify(JsonSkin.Skin definition) {
        check(definition.image[0].ref == 143, "image index");
        check(definition.image[0].act == EventFactory.getEvent(143), "act");
        check(definition.image[0].timer.getTimerId() == 40, "timer");
        check(definition.value[0].ref == 71 && definition.floatvalue[0].ref == 85, "number and float");
        check(definition.text[0].ref == 3100 && definition.text[2].ref == 3100, "typed text ref");
        check(definition.text[1].value == StringPropertyFactory.getStringProperty("key1"), "name-only ref");
        check(definition.graph[0].type == 71 && definition.slider[0].type == 6, "graph and slider");
        check(definition.destination[0].offset == 10
                && java.util.Arrays.equals(definition.destination[0].offsets, new int[]{3, 4}), "offsets");
        check(definition.destination[0].op[0].property == BooleanPropertyFactory.getBooleanProperty(3108), "op");
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

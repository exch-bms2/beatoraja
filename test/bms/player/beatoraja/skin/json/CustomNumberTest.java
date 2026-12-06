package bms.player.beatoraja.skin.json;

import java.nio.file.Path;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import com.badlogic.gdx.utils.Json;
import org.luaj.vm2.LuaValue;

/**
 * スキンが宣言するカスタム数値(number)が JSON / Lua の両方で読み込まれ、保存値・既定値・範囲制限、
 * skin_config.number への公開が正しく働くこと。
 */
public final class CustomNumberTest {
    public static void main(String[] args) throws Exception {
        var loader = new ExposedLoader();
        var path = Path.of("skin/test.json");

        // JSON 宣言 (カテゴリー所属、min/max の入れ替え、範囲外の既定値)
        var json = new Json();
        json.setIgnoreUnknownFields(true);
        var fromJson = json.fromJson(JsonSkin.Skin.class, """
                {"type":0,"name":"t",
                 "category":[{"name":"Judge","item":["fs"]}],
                 "number":[{"category":"fs","name":"FAST/SLOW ms","min":0,"max":50,"def":10},
                           {"name":"Swapped","min":20,"max":-20,"def":99}]}
                """);
        var header = loader.header(fromJson, path);
        var numbers = header.getCustomNumbers();
        check(numbers.length == 2, "Both JSON numbers are declared");
        check(numbers[0].min == 0 && numbers[0].max == 50 && numbers[0].def == 10, "JSON range and default are kept");
        check(numbers[1].min == -20 && numbers[1].max == 20 && numbers[1].def == 20, "Reversed range is swapped and default clamped");
        check(header.getCustomCategories()[0].items[0] == numbers[0], "Number is placed in its category");

        // Lua 宣言も同じ JsonSkin 経由で読まれる
        var fromLuaValue = LuaSkinLoader.class.getDeclaredMethod("fromLuaValue", Class.class, LuaValue.class);
        fromLuaValue.setAccessible(true);
        var lua = new SkinLuaAccessor(false);
        var luaLoader = new LuaSkinLoader();
        try {
            var fromLua = (JsonSkin.Skin) fromLuaValue.invoke(luaLoader, JsonSkin.Skin.class, lua.exec(
                    "return {type=0,name='t',number={{name='FAST/SLOW ms',min=0,max=50,def=10}}}"));
            var luaHeader = loader.header(fromLua, path);
            check(luaHeader.getCustomNumbers().length == 1 && luaHeader.getCustomNumbers()[0].max == 50,
                    "Lua numbers are declared");

            // 保存値の反映・範囲制限・未保存時の既定値
            var property = new SkinConfig.Property();
            property.setNumber(new SkinConfig.NumberValue[]{value("FAST/SLOW ms", 999), value(null, 1)});
            check(property.validate() && property.getNumber().length == 1, "Unnamed stored numbers are dropped");
            check(property.candidateFor(null).getNumber().length == 1, "Candidate properties keep numbers");
            header.setSkinConfigProperty(property);
            check(numbers[0].getValue() == 50, "Stored value is clamped to max");
            check(numbers[1].getValue() == 20, "Missing stored value uses the default");

            // skin_config.number
            lua.exportSkinProperty(header, property, p -> p);
            check(lua.exec("return skin_config.number['FAST/SLOW ms']").toint() == 50, "Lua sees the clamped value");
            check(lua.exec("return skin_config.number['Swapped']").toint() == 20, "Lua sees the default value");
            check(lua.exec("return skin_config.number['Missing']").isnil(), "Undeclared numbers are nil");
        } finally {
            lua.dispose();
            luaLoader.lua.dispose();
        }

        System.out.println("CustomNumberTest passed (JSON/Lua declaration, stored/default/clamped values, skin_config.number)");
    }

    private static SkinConfig.NumberValue value(String name, int value) {
        var number = new SkinConfig.NumberValue();
        number.name = name;
        number.value = value;
        return number;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class ExposedLoader extends JSONSkinLoader {
        SkinHeader header(JsonSkin.Skin sk, Path path) {
            sk.type = SkinType.PLAY_7KEYS.getId();
            return loadJsonSkinHeader(sk, path);
        }
    }
}

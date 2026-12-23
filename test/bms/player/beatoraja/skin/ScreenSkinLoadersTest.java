package bms.player.beatoraja.skin;

import java.util.EnumMap;
import java.util.Map;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.json.JSONSkinLoader;

/** Pins which loader class builds the skins of each type, and which types LR2 skins do not support. */
public final class ScreenSkinLoadersTest {
    private static final String ROOT = "bms.player.beatoraja.";

    public static void main(String[] args) {
        Map<SkinType, String> json = new EnumMap<>(SkinType.class);
        Map<SkinType, String> lr2 = new EnumMap<>(SkinType.class);
        for (SkinType type : SkinType.values()) {
            if (type.isPlay()) json.put(type, "play.skin.JsonPlaySkinObjectLoader");
        }
        for (SkinType type : new SkinType[] {SkinType.PLAY_5KEYS, SkinType.PLAY_7KEYS, SkinType.PLAY_9KEYS,
                SkinType.PLAY_10KEYS, SkinType.PLAY_14KEYS, SkinType.PLAY_5KEYS_BATTLE, SkinType.PLAY_7KEYS_BATTLE}) {
            lr2.put(type, "play.skin.LR2PlaySkinLoader");
        }
        json.put(SkinType.MUSIC_SELECT, "select.skin.JsonSelectSkinObjectLoader");
        lr2.put(SkinType.MUSIC_SELECT, "select.skin.LR2SelectSkinLoader");
        json.put(SkinType.DECIDE, "decide.JsonDecideSkinObjectLoader");
        lr2.put(SkinType.DECIDE, "decide.LR2DecideSkinLoader");
        json.put(SkinType.RESULT, "result.skin.JsonResultSkinObjectLoader");
        lr2.put(SkinType.RESULT, "result.skin.LR2ResultSkinLoader");
        json.put(SkinType.COURSE_RESULT, "result.skin.JsonCourseResultSkinObjectLoader");
        lr2.put(SkinType.COURSE_RESULT, "result.skin.LR2CourseResultSkinLoader");
        json.put(SkinType.SKIN_SELECT, "config.skin.JsonSkinConfigurationSkinObjectLoader");
        lr2.put(SkinType.SKIN_SELECT, "config.skin.LR2SkinSelectSkinLoader");
        json.put(SkinType.KEY_CONFIG, "config.skin.JsonKeyConfigurationSkinObjectLoader");
        lr2.put(SkinType.KEY_CONFIG, "config.skin.LR2KeyConfigSkinLoader");
        json.put(SkinType.SOUND_SET, "config.skin.JsonKeyConfigurationSkinObjectLoader");
        json.put(SkinType.THEME, "config.skin.JsonKeyConfigurationSkinObjectLoader");

        for (SkinType type : SkinType.values()) {
            ScreenSkinLoaders loaders = ScreenSkinLoaders.of(type);
            check(type + " JSON", json.get(type), loaders.createJsonLoader(type, new JSONSkinLoader()));
            check(type + " LR2", lr2.get(type), loaders.createLr2Loader(type, Resolution.HD, new Config()));
        }
        System.out.println("Screen skin loaders passed: " + SkinType.values().length + " types");
    }

    private static void check(String what, String expected, Object actual) {
        String name = actual == null ? null : actual.getClass().getName();
        if (!java.util.Objects.equals(expected == null ? null : ROOT + expected, name))
            throw new AssertionError(what + ": expected " + expected + " but was " + name);
    }
}

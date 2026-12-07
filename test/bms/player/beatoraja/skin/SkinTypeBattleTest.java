package bms.player.beatoraja.skin;

import bms.model.Mode;

/**
 * BATTLE スキン: プレイ中の譜面(変換後)のモードからのスキン種別の選択、レーン配置のモード、
 * BATTLE スキンが無いときの代わりのスキン、LR2 の 7KEYS BATTLE スキンの 5KEYS BATTLE への流用を確認する。
 */
public final class SkinTypeBattleTest {

    public static void main(String[] args) {
        playSkinTypes();
        laneModes();
        fallbacks();
        catalog();
        System.out.println("SkinTypeBattleTest passed");
    }

    private static void playSkinTypes() {
        check(SkinType.getPlaySkinType(Mode.BEAT_7K, false) == SkinType.PLAY_7KEYS, "7KEYS");
        check(SkinType.getPlaySkinType(Mode.BEAT_14K, false) == SkinType.PLAY_14KEYS, "14KEYS");
        check(SkinType.getPlaySkinType(Mode.KEYBOARD_24K_DOUBLE, false) == SkinType.PLAY_24KEYS_DOUBLE, "24KEYS DOUBLE");
        check(SkinType.getPlaySkinType(Mode.BEAT_14K, true) == SkinType.PLAY_7KEYS_BATTLE, "7KEYS BATTLE");
        check(SkinType.getPlaySkinType(Mode.BEAT_10K, true) == SkinType.PLAY_5KEYS_BATTLE, "5KEYS BATTLE");
        check(SkinType.getPlaySkinType(Mode.KEYBOARD_24K_DOUBLE, true) == SkinType.PLAY_24KEYS_BATTLE, "24KEYS BATTLE");
        check(SkinType.getPlaySkinType(Mode.POPN_9K, true) == null, "9KEYS BATTLE is not played");
        check(SkinType.getPlaySkinType(Mode.BEAT_7K, true) == null, "SP charts have no battle skin");
    }

    private static void laneModes() {
        check(SkinType.PLAY_7KEYS_BATTLE.getMode() == Mode.BEAT_7K && SkinType.PLAY_7KEYS_BATTLE.getLaneMode() == Mode.BEAT_14K,
                "7KEYS BATTLE lanes");
        check(SkinType.PLAY_5KEYS_BATTLE.getLaneMode() == Mode.BEAT_10K, "5KEYS BATTLE lanes");
        check(SkinType.PLAY_24KEYS_BATTLE.getLaneMode() == Mode.KEYBOARD_24K_DOUBLE, "24KEYS BATTLE lanes");
        for (SkinType type : SkinType.values()) {
            if (type.isPlay() && !type.isBattle()) {
                check(type.getLaneMode() == type.getMode(), type + ": lanes follow the mode");
            }
            if (!type.isPlay()) {
                check(type.getLaneMode() == null, type + ": no lanes");
            }
        }
    }

    private static void fallbacks() {
        check(SkinType.PLAY_7KEYS_BATTLE.getBattleFallback() == SkinType.PLAY_14KEYS, "7KEYS BATTLE falls back to 14KEYS");
        check(SkinType.PLAY_5KEYS_BATTLE.getBattleFallback() == SkinType.PLAY_10KEYS, "5KEYS BATTLE falls back to 10KEYS");
        check(SkinType.PLAY_24KEYS_BATTLE.getBattleFallback() == SkinType.PLAY_24KEYS_DOUBLE, "24KEYS BATTLE falls back to 24KEYS DOUBLE");
        check(SkinType.PLAY_7KEYS.getBattleFallback() == null && SkinType.MUSIC_SELECT.getBattleFallback() == null,
                "only battle skins fall back");
    }

    private static void catalog() {
        var lr2 = header(SkinHeader.TYPE_LR2SKIN, SkinType.PLAY_7KEYS_BATTLE);
        check(SkinCatalog.supports(lr2, SkinType.PLAY_7KEYS_BATTLE) && SkinCatalog.supports(lr2, SkinType.PLAY_5KEYS_BATTLE),
                "LR2 7KEYS BATTLE skins serve 5KEYS BATTLE");
        check(!SkinCatalog.supports(lr2, SkinType.PLAY_14KEYS), "battle skins are not DP skins");
        var json = header(SkinHeader.TYPE_BEATORJASKIN, SkinType.PLAY_7KEYS_BATTLE);
        check(!SkinCatalog.supports(json, SkinType.PLAY_5KEYS_BATTLE), "only LR2 skins are reused for 5KEYS BATTLE");
    }

    private static SkinHeader header(int format, SkinType type) {
        var header = new SkinHeader();
        header.setType(format);
        header.setSkinType(type);
        return header;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

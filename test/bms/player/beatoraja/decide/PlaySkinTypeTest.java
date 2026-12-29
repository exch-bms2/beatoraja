package bms.player.beatoraja.decide;

import bms.model.Mode;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.skin.SkinType;

/** The play skin that the decide screen prepares follows the key mode conversion. */
public final class PlaySkinTypeTest {
    public static void main(String[] args) {
        expect(Mode.BEAT_7K, KeyModeConvert.OFF, SkinType.PLAY_7KEYS);
        expect(Mode.BEAT_14K, KeyModeConvert.OFF, SkinType.PLAY_14KEYS);
        expect(Mode.POPN_9K, KeyModeConvert.OFF, SkinType.PLAY_9KEYS);
        expect(Mode.BEAT_7K, KeyModeConvert.SEVEN_TO_NINE, SkinType.PLAY_9KEYS);
        expect(Mode.BEAT_5K, KeyModeConvert.SEVEN_TO_NINE, SkinType.PLAY_5KEYS);
        expect(Mode.BEAT_7K, KeyModeConvert.DOUBLE_MIRROR, SkinType.PLAY_14KEYS);
        expect(Mode.BEAT_7K, KeyModeConvert.BATTLE, SkinType.PLAY_7KEYS_BATTLE);
        expect(Mode.BEAT_14K, KeyModeConvert.BATTLE, SkinType.PLAY_14KEYS);
        System.out.println("PlaySkinTypeTest passed");
    }

    private static void expect(Mode chart, KeyModeConvert convert, SkinType expected) {
        SkinType actual = MusicDecide.playSkinType(chart, new KeyModeConvert.Setting(convert, 3, 0, 0));
        if (actual != expected) throw new AssertionError(chart + " " + convert + ": " + actual + ", expected " + expected);
    }
}

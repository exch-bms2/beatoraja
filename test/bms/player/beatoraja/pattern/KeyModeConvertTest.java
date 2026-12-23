package bms.player.beatoraja.pattern;

import bms.model.*;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.pattern.KeyModeConvert.Setting;
import bms.player.beatoraja.pattern.PatternModifier.AssistLevel;
import com.badlogic.gdx.utils.Json;

/**
 * KEY MODE CONVERT: 旧設定・旧リプレイの読み替え、変換先、DOUBLE MIRROR / BATTLE の複製を確認する。
 */
public final class KeyModeConvertTest {

    public static void main(String[] args) {
        configMigration();
        replayCompatibility();
        targets();
        doubleMirror();
        battle();
        sevenToNine();
        legacySkinValues();
        System.out.println("KeyModeConvertTest passed");
    }

    private static void configMigration() {
        var json = new Json();
        var fresh = config(json, "{}");
        check(fresh.getKeyModeConvert() == 0 && fresh.getSevenToNinePattern() == 3 && fresh.getDoubleoption() == 0,
                "New config: convert OFF, default 7to9 pattern");

        var battle = config(json, "{doubleoption:2}");
        check(battle.getKeyModeConvert() == KeyModeConvert.DOUBLE_MIRROR.id() && battle.getDoubleMirrorScratch() == 0
                && battle.getDoubleoption() == 0, "Old BATTLE becomes DOUBLE MIRROR (manual)");

        var battleAs = config(json, "{doubleoption:3,sevenToNinePattern:2}");
        check(battleAs.getKeyModeConvert() == KeyModeConvert.DOUBLE_MIRROR.id() && battleAs.getDoubleMirrorScratch() == 1
                && battleAs.getSevenToNinePattern() == 2, "Old BATTLE AS wins over 7to9 and keeps the 7to9 pattern");

        var seven = config(json, "{sevenToNinePattern:4,sevenToNineType:2,doubleoption:1}");
        check(seven.getKeyModeConvert() == KeyModeConvert.SEVEN_TO_NINE.id() && seven.getSevenToNinePattern() == 4
                && seven.getSevenToNineType() == 2 && seven.getDoubleoption() == 1, "Old 7to9 becomes SEVEN_TO_NINE, FLIP kept");

        var migrated = config(json, "{sevenToNinePattern:5}");
        migrated.setKeyModeConvert(KeyModeConvert.OFF.id());
        var reloaded = config(json, json.toJson(migrated));
        check(reloaded.getKeyModeConvert() == 0 && reloaded.getSevenToNinePattern() == 5,
                "Explicit OFF survives a save/reload even with a pattern stored");

        var setter = config(json, "{}");
        setter.setDoubleoption(3);
        check(setter.getKeyModeConvert() == KeyModeConvert.DOUBLE_MIRROR.id() && setter.getDoubleMirrorScratch() == 1
                && setter.getDoubleoption() == 0, "Legacy setter value 3 selects DOUBLE MIRROR AUTO");
    }

    private static void replayCompatibility() {
        var oldBattle = new ReplayData();
        oldBattle.doubleoption = 3;
        var s = Setting.fromReplay(oldBattle, Setting.NONE);
        check(s.convert() == KeyModeConvert.DOUBLE_MIRROR && s.doubleMirrorScratch() == 1, "Old BATTLE AS replay");

        var oldSeven = new ReplayData();
        oldSeven.sevenToNinePattern = 6;
        s = Setting.fromReplay(oldSeven, Setting.NONE);
        check(s.convert() == KeyModeConvert.SEVEN_TO_NINE && s.sevenToNinePattern() == 6 && s.sevenToNineType() == 0,
                "Old 7to9 replay uses type 0, not the current setting");

        var rivalOption = new ReplayData();
        rivalOption.doubleoption = 1;
        var configured = new Setting(KeyModeConvert.SEVEN_TO_NINE, 2, 1, 0);
        check(Setting.fromReplay(rivalOption, configured) == configured && Setting.fromReplay(new ReplayData(), Setting.NONE) == Setting.NONE,
                "Options without a recorded convert fall back to the given setting");

        var written = new ReplayData();
        written.doubleoption = 1;
        new Setting(KeyModeConvert.SEVEN_TO_NINE, 1, 2, 0).writeTo(written);
        var read = Setting.fromReplay(written, Setting.NONE);
        check(read.convert() == KeyModeConvert.SEVEN_TO_NINE && read.sevenToNinePattern() == 1 && read.sevenToNineType() == 2
                && written.doubleoption == 1, "New replay records the 7to9 type");

        var json = new Json();
        var restored = json.fromJson(ReplayData.class, json.toJson(written));
        check(Setting.fromReplay(restored, Setting.NONE).equals(read), "Replay fields survive JSON");

        var dm = new ReplayData();
        dm.doubleoption = 2;
        new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0).writeTo(dm);
        check(dm.doubleoption == 0 && dm.sevenToNinePattern == 0 && dm.keyModeConvert == 2, "Writing normalizes legacy fields");
    }

    private static void targets() {
        check(KeyModeConvert.SEVEN_TO_NINE.target(Mode.BEAT_7K) == Mode.POPN_9K
                && KeyModeConvert.SEVEN_TO_NINE.target(Mode.BEAT_5K) == null, "7to9 targets");
        check(KeyModeConvert.DOUBLE_MIRROR.target(Mode.BEAT_5K) == Mode.BEAT_10K
                && KeyModeConvert.DOUBLE_MIRROR.target(Mode.BEAT_7K) == Mode.BEAT_14K
                && KeyModeConvert.DOUBLE_MIRROR.target(Mode.KEYBOARD_24K) == Mode.KEYBOARD_24K_DOUBLE
                && KeyModeConvert.DOUBLE_MIRROR.target(Mode.BEAT_14K) == null
                && KeyModeConvert.DOUBLE_MIRROR.target(Mode.POPN_9K) == null, "DOUBLE MIRROR targets");
        var s = new Setting(KeyModeConvert.SEVEN_TO_NINE, 2, 0, 0);
        check(s.effective(Mode.BEAT_5K).convert() == KeyModeConvert.OFF && s.effective(Mode.BEAT_5K).assist() == AssistLevel.NONE
                && s.effective(Mode.BEAT_7K) == s, "Non-matching modes are not converted");
        check(KeyModeConvert.SEVEN_TO_NINE.randomStage() == KeyModeConvert.RandomStage.BEFORE_CONVERT
                && KeyModeConvert.DOUBLE_MIRROR.randomStage() == KeyModeConvert.RandomStage.AFTER_CONVERT, "Random stages");
        check(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 1).assist() == AssistLevel.ASSIST
                && new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0).assist() == AssistLevel.LIGHT_ASSIST
                && new Setting(KeyModeConvert.SEVEN_TO_NINE, 3, 0, 0).assist() == AssistLevel.LIGHT_ASSIST, "Assist levels");
    }

    private static void doubleMirror() {
        var config = config(new Json(), "{}");
        for (Mode source : new Mode[] {Mode.BEAT_5K, Mode.BEAT_7K, Mode.KEYBOARD_24K}) {
            var model = model(source);
            var modifier = new ModeModifier(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0), config.getHranThresholdBPM());
            modifier.modify(model);
            var target = KeyModeConvert.DOUBLE_MIRROR.target(source);
            check(model.getMode() == target && modifier.getAssistLevel() == AssistLevel.LIGHT_ASSIST, source + ": mode and assist");
            for (TimeLine tl : model.getAllTimeLines()) {
                for (int lane = 0; lane < source.key; lane++) {
                    Note left = tl.getNote(lane), right = tl.getNote(lane + source.key);
                    check((left == null) == (right == null), source + ": lane " + lane + " is duplicated");
                    check(left == null || left != right, source + ": duplicated notes are separate objects");
                    if (left instanceof LongNote ln) {
                        check(right instanceof LongNote rln && rln.isEnd() == ln.isEnd() && rln.getPair() != ln.getPair()
                                && rln.getPair() != null, source + ": long note pairs are duplicated per side");
                    }
                }
            }

            var auto = model(source);
            var autoModifier = new ModeModifier(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 1), config.getHranThresholdBPM());
            autoModifier.modify(auto);
            check(autoModifier.getAssistLevel() == AssistLevel.ASSIST, source + ": AUTO is ASSIST");
            for (TimeLine tl : auto.getAllTimeLines()) {
                for (int lane : target.scratchKey) {
                    check(tl.getNote(lane) == null, source + ": scratch lane " + lane + " is automatic");
                }
            }
        }
        var dp = model(Mode.BEAT_14K);
        new ModeModifier(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0), config.getHranThresholdBPM()).modify(dp);
        check(dp.getMode() == Mode.BEAT_14K, "DP charts are not converted");
    }

    /**
     * BATTLE: 譜面の作り方・RANDOM の位置・アシストは DOUBLE MIRROR と同じ。設定とリプレイに残る
     */
    private static void battle() {
        check(KeyModeConvert.BATTLE.id() == 3 && KeyModeConvert.get(3) == KeyModeConvert.BATTLE, "BATTLE id");
        for (Mode source : Mode.values()) {
            check(KeyModeConvert.BATTLE.target(source) == KeyModeConvert.DOUBLE_MIRROR.target(source), source + ": BATTLE target");
        }
        check(KeyModeConvert.BATTLE.randomStage() == KeyModeConvert.RandomStage.AFTER_CONVERT, "BATTLE random stage");
        check(new Setting(KeyModeConvert.BATTLE, 3, 0, 0).assist() == AssistLevel.LIGHT_ASSIST
                && new Setting(KeyModeConvert.BATTLE, 3, 0, 1).assist() == AssistLevel.ASSIST, "BATTLE assist until scores are split");

        var config = config(new Json(), "{}");
        config.setKeyModeConvert(KeyModeConvert.BATTLE.id());
        check(config.getKeyModeConvert() == 3 && config.getKeyModeConvertSetting().convert() == KeyModeConvert.BATTLE, "BATTLE in config");
        check(config.getKeyModeConvertSetting().legacyDoubleOption(1) == 1, "BATTLE keeps the DP option (skin ID 54)");
        var oldConfig = config(new Json(), "{sevenToNinePattern:4,sevenToNineType:1}");
        check(oldConfig.getKeyModeConvertSetting().equals(new Setting(KeyModeConvert.SEVEN_TO_NINE, 4, 1, 0)),
                "A config without KEY MODE CONVERT uses its 7to9 pattern");
        config.setGauge(3);
        check(config.getGauge2P() == 3, "2P gauge follows 1P until set");
        config.setGauge2P(1);
        check(config.getGauge2P() == 1 && config.getGauge() == 3, "2P gauge is separate once set");
        config.setGauge2P(9);
        check(config.getGauge2P() == 5, "2P gauge is clamped");
        var saved = new Json().toJson(config);
        check(config(new Json(), saved).getGauge2P() == 5, "2P gauge is saved");
        check(new ReplayData().gauge2P == -1, "replays without a 2P gauge use the 1P gauge");

        var replay = new ReplayData();
        new Setting(KeyModeConvert.BATTLE, 3, 0, 1).writeTo(replay);
        var read = Setting.fromReplay(replay, Setting.NONE);
        check(read.convert() == KeyModeConvert.BATTLE && read.doubleMirrorScratch() == 1, "BATTLE replay round trip");

        for (Mode source : new Mode[] {Mode.BEAT_5K, Mode.BEAT_7K, Mode.KEYBOARD_24K}) {
            var mirror = model(source);
            new ModeModifier(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0), config.getHranThresholdBPM()).modify(mirror);
            var battle = model(source);
            new ModeModifier(new Setting(KeyModeConvert.BATTLE, 3, 0, 0), config.getHranThresholdBPM()).modify(battle);
            check(battle.getMode() == mirror.getMode(), source + ": BATTLE mode");
            var a = mirror.getAllTimeLines();
            var b = battle.getAllTimeLines();
            for (int i = 0; i < a.length; i++) {
                for (int lane = 0; lane < battle.getMode().key; lane++) {
                    check((a[i].getNote(lane) == null) == (b[i].getNote(lane) == null), source + ": BATTLE chart lane " + lane);
                }
            }
        }
    }

    private static void sevenToNine() {
        var config = config(new Json(), "{}");
        var model = model(Mode.BEAT_7K);
        new ModeModifier(new Setting(KeyModeConvert.SEVEN_TO_NINE, 1, 0, 0), config.getHranThresholdBPM()).modify(model);
        check(model.getMode() == Mode.POPN_9K, "7to9 converts 7K");
        // SC1KEY2~8: 鍵盤 1〜7 はレーン 2〜8 (index 1〜7)、皿はレーン 1 (index 0)
        var first = model.getAllTimeLines()[0];
        check(first.getNote(0) != null && first.getNote(1) != null && first.getNote(8) == null, "SC1KEY2~8 layout");

        var five = model(Mode.BEAT_5K);
        new ModeModifier(new Setting(KeyModeConvert.SEVEN_TO_NINE, 1, 0, 0), config.getHranThresholdBPM()).modify(five);
        check(five.getMode() == Mode.BEAT_5K, "7to9 leaves 5K charts");
    }

    private static void legacySkinValues() {
        check(new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0).legacyDoubleOption(1) == 2
                && new Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 1).legacyDoubleOption(0) == 3
                && new Setting(KeyModeConvert.SEVEN_TO_NINE, 3, 0, 0).legacyDoubleOption(1) == 1, "Skin ID 54 values");
        check(new Setting(KeyModeConvert.SEVEN_TO_NINE, 5, 0, 0).legacySevenToNinePattern() == 5
                && new Setting(KeyModeConvert.DOUBLE_MIRROR, 5, 0, 0).legacySevenToNinePattern() == 0, "Skin ID 360 values");
    }

    /** 全レーンに通常ノーツ、レーン 0 にロングノーツ、皿にも通常ノーツを置いた譜面 */
    private static BMSModel model(Mode mode) {
        var model = new BMSModel();
        model.setMode(mode);
        var timelines = new TimeLine[4];
        for (int i = 0; i < timelines.length; i++) {
            timelines[i] = new TimeLine(i, i * 500_000L, mode.key);
            timelines[i].setBPM(120);
        }
        for (int lane = 1; lane < mode.key; lane++) {
            timelines[0].setNote(lane, new NormalNote(1));
            timelines[3].setNote(lane, new NormalNote(1));
        }
        var start = new LongNote(1);
        var end = new LongNote(-2);
        timelines[1].setNote(0, start);
        timelines[2].setNote(0, end);
        start.setPair(end);
        timelines[0].setNote(0, new NormalNote(1));
        model.setAllTimeLine(timelines);
        return model;
    }

    private static PlayerConfig config(Json json, String text) {
        var config = json.fromJson(PlayerConfig.class, text);
        config.validate();
        return config;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

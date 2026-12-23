package bms.player.beatoraja.play;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.skin.property.*;
import com.badlogic.gdx.utils.Json;
import java.nio.file.Files;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

/** RANDOM の LUCK をプレイ・譜面再現・リプレイ・コースのどこで効かせるかと、設定の保存を確認する。 */
public final class RandomLuckPlayTest {
    private static BMSModel model;

    public static void main(String[] args) throws Exception {
        java.util.logging.Logger.getGlobal().setLevel(java.util.logging.Level.WARNING);
        var file = Files.createTempFile("random-luck-", ".bme");
        try {
            Files.writeString(file, "#PLAYER 1\n#BPM 150\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n"
                    + "#00111:0100010001000100\n#00112:0001000100010001\n#00118:0100000001000000\n#00119:0000000100000001\n#00116:01\n");
            model = ChartDecoder.getDecoder(file).decode(file);
        } finally {
            Files.deleteIfExists(file);
        }
        check(model.getMode() == Mode.BEAT_7K, "7KEY fixture");

        for (int i = 0; i < 100; i++) {
            var win = apply(info(2, -1, 0), BMSPlayerMode.PLAY, false, Mode.BEAT_7K);
            check(win.randomoptionseed >= 0 && win.randomLuck == 0, "LUCK picks a seed");
            var lose = apply(info(2, -1, 4), BMSPlayerMode.AUTOPLAY, false, Mode.BEAT_7K);
            check(win.randomLuckPercent > 0 && win.randomLuckPercent < lose.randomLuckPercent, "A win outranks a loss");
        }
        var retry = apply(info(2, 4321, 0), BMSPlayerMode.PLAY, false, Mode.BEAT_7K);
        check(retry.randomoptionseed == 4321 && retry.randomLuckPercent > 0, "A reproduced arrangement keeps its seed and is ranked");

        var recorded = info(2, 4321, 3); recorded.randomLuckPercent = 88;
        apply(recorded, BMSPlayerMode.REPLAY_1, false, Mode.BEAT_7K);
        check(recorded.randomoptionseed == 4321 && recorded.randomLuck == 3 && recorded.randomLuckPercent == 88, "Replays keep the recorded rank");

        var course = apply(info(2, -1, 0), BMSPlayerMode.PLAY, true, Mode.BEAT_7K);
        check(course.randomoptionseed == -1 && course.randomLuck == 2 && course.randomLuckPercent == -1, "Courses ignore LUCK");
        for (int option : new int[]{0, 1, 3, 4, 8}) {
            var other = apply(info(option, -1, 0), BMSPlayerMode.PLAY, false, Mode.BEAT_7K);
            check(other.randomoptionseed == -1 && other.randomLuck == 2, "Options other than RANDOM ignore LUCK");
        }
        check(apply(info(2, -1, 0), BMSPlayerMode.PLAY, false, null).randomoptionseed == -1, "KEY MODE CONVERT ignores LUCK");

        var sevenKeys = model;
        file = Files.createTempFile("random-luck-", ".pms");
        try {
            Files.writeString(file, "#PLAYER 3\n#BPM 150\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n"
                    + "#00111:01010101\n#00112:01010101\n#00113:01010101\n#00124:0100000001000000\n");
            model = ChartDecoder.getDecoder(file).decode(file);
        } finally {
            Files.deleteIfExists(file);
        }
        var nineWin = apply(info(2, -1, 0), BMSPlayerMode.PLAY, false, Mode.POPN_9K);
        var nineLose = apply(info(2, -1, 4), BMSPlayerMode.PLAY, false, Mode.POPN_9K);
        check(nineWin.randomoptionseed >= 0 && nineWin.randomLuckPercent < nineLose.randomLuckPercent, "9KEY RANDOM uses LUCK");
        check(apply(info(8, -1, 0), BMSPlayerMode.PLAY, false, Mode.POPN_9K).randomoptionseed == -1, "P-RANDOM ignores LUCK");
        model = sevenKeys;

        persistence();
        properties(retry);
        System.out.println("RandomLuckPlayTest passed");
    }

    private static void persistence() {
        var json = new Json();
        json.setIgnoreUnknownFields(true);
        var config = json.fromJson(PlayerConfig.class, "{}");
        config.validate();
        check(config.getRandomLuck() == 2, "Existing profiles stay on ordinary RANDOM");
        config.setRandomLuck(0);
        var reloaded = json.fromJson(PlayerConfig.class, json.toJson(config)); reloaded.validate();
        check(reloaded.getRandomLuck() == 0, "The setting survives a save");
        var broken = json.fromJson(PlayerConfig.class, "{randomLuck:9}"); broken.validate();
        check(broken.getRandomLuck() == 2, "Unknown settings fall back to ordinary RANDOM");
        var old = json.fromJson(ReplayData.class, "{randomoption:2,randomoptionseed:5}");
        check(old.randomLuck == 2 && old.randomLuckPercent == -1, "Older replays are unranked ordinary RANDOM");
        old.randomLuck = 4; old.randomLuckPercent = 99;
        var saved = json.fromJson(ReplayData.class, json.toJson(old));
        check(saved.randomLuck == 4 && saved.randomLuckPercent == 99, "Replays record the setting and rank");
    }

    private static void properties(ReplayData info) throws Exception {
        var player = allocate(BMSPlayer.class);
        set(player, BMSPlayer.class, "playinfo", info);
        var setting = IntegerPropertyFactory.getImageIndexProperty(357);
        var percent = IntegerPropertyFactory.getIntegerProperty(470);
        var text = StringPropertyFactory.getStringProperty(87);
        info.randomLuck = 0; info.randomLuckPercent = 4;
        check(setting.get(player) == 0 && percent.get(player) == 4 && text.get(player).contains("4%"), "Skins read the current arrangement");
        info.randomLuckPercent = -1;
        check(percent.get(player) == Integer.MIN_VALUE && text.get(player).isEmpty(), "Unranked plays show nothing");
        check(EventFactory.getEvent(357) != null, "Skins can change the setting");
    }

    private static ReplayData info(int option, long seed, int luck) {
        var info = new ReplayData();
        info.randomoption = option;
        info.randomoptionseed = seed;
        info.randomLuck = luck;
        return info;
    }

    private static ReplayData apply(ReplayData info, BMSPlayerMode mode, boolean course, Mode randomMode) throws Exception {
        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
        set(resource, PlayerResource.class, "mode", mode);
        if (course) set(resource, PlayerResource.class, "course", new BMSModel[]{model});
        var player = allocate(PlayChartSetup.class);
        set(player, PlayChartSetup.class, "resource", resource);
        set(player, PlayChartSetup.class, "model", model);
        set(player, PlayChartSetup.class, "playinfo", info);
        var method = PlayChartSetup.class.getDeclaredMethod("applyRandomLuck", Mode.class);
        method.setAccessible(true);
        method.invoke(player, randomMode);
        return info;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package bms.player.beatoraja.play;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.PatternModifier;
import bms.player.beatoraja.score.ReplayData;
import com.badlogic.gdx.utils.Json;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** 9KEY の RANDOM-PLAYABLE は、シードだけで配置が決まり、記録のあるリプレイはその配置に戻る。 */
public final class PlayableRandomTest {
    private static final int OPTION = 8;
    /** 1・2・3 と 7・8・9 の同時押し / chords on both sides */
    private static final String CHORDS = "#00111:0100\n#00112:0100\n#00113:0100\n#00123:0001\n#00124:0001\n#00125:0001\n";
    /** 7個押し。無理押しのない配置がない / a seven-note chord, impossible in every arrangement */
    private static final String IMPOSSIBLE = "#00111:01\n#00112:01\n#00113:01\n#00114:01\n#00115:01\n#00122:01\n#00123:01\n#00224:01\n#00325:01\n";
    /** 両手で押せない3個 / three lanes two hands cannot reach */
    private static final int[][] UNREACHABLE = {{1, 4, 7}, {1, 4, 8}, {1, 4, 9}, {1, 5, 8}, {1, 5, 9}, {1, 6, 9}, {2, 5, 8}, {2, 5, 9}, {2, 6, 9}, {3, 6, 9}};

    public static void main(String[] args) throws Exception {
        java.util.logging.Logger.getGlobal().setLevel(java.util.logging.Level.WARNING);
        seeds();
        replays();
        System.out.println("PlayableRandomTest passed");
    }

    private static void seeds() {
        var arrangements = new HashSet<String>();
        for (long seed = 0; seed < 1 << 24; seed += 400_009) {
            var first = shuffled(CHORDS, seed);
            check(lanes(first).equals(lanes(shuffled(CHORDS, seed))), "The same seed gives the same arrangement");
            arrangements.add(lanes(first));
            for (TimeLine tl : first.getAllTimeLines()) for (int[] chord : UNREACHABLE) {
                check(Arrays.stream(chord).anyMatch(lane -> tl.getNote(lane - 1) == null), "No impossible chord");
            }
        }
        check(arrangements.size() > 5, "Seeds give different arrangements");
        // Fixed values: a change here would rearrange every replay and score saved with a seed.
        check(lanes(shuffled(CHORDS, 1)).equals("128/346/"), "Saved seeds keep their meaning: " + lanes(shuffled(CHORDS, 1)));

        var both = new HashSet<String>();
        for (long seed = 0; seed < 1 << 24; seed += 400_009) {
            check(lanes(shuffled(IMPOSSIBLE, seed)).equals(lanes(shuffled(IMPOSSIBLE, seed))), "Also without a playable arrangement");
            both.add(lanes(shuffled(IMPOSSIBLE, seed)));
        }
        check(both.size() == 2 && both.contains(lanes(chart(IMPOSSIBLE))), "Then it is the original or its mirror");
    }

    private static void replays() throws Exception {
        var played = new ReplayData();
        played.randomoption = OPTION;
        var original = setup(played, null, null);
        check(played.randomoptionseed >= 0 && played.laneShufflePattern[0].length == 9, "Play records the seed and the arrangement");
        var json = new Json();
        var saved = json.fromJson(ReplayData.class, json.toJson(played));
        check(setup(new ReplayData(), saved, null).equals(original), "The replay has the played arrangement");
        check(setup(new ReplayData(), null, saved).equals(original), "So has a retry or the chart copied from a replay");

        // Before the seed decided the arrangement, replays held an unrelated seed but the real arrangement.
        saved.laneShufflePattern[0] = new int[] {2, 0, 1, 3, 4, 5, 6, 8, 7};
        var old = setup(new ReplayData(), saved, null);
        var expected = chart(CHORDS);
        for (TimeLine tl : expected.getAllTimeLines()) {
            var notes = new Note[9];
            for (int lane = 0; lane < 9; lane++) notes[lane] = tl.getNote(saved.laneShufflePattern[0][lane]);
            for (int lane = 0; lane < 9; lane++) tl.setNote(lane, notes[lane]);
        }
        check(old.equals(lanes(expected)), "An older replay returns to the arrangement it recorded");
        for (int[] broken : new int[][] {null, {}, {0, 0, 1, 2, 3, 4, 5, 6, 7}, {1, 2, 3, 4, 5, 6, 7, 8, 9}}) {
            saved.laneShufflePattern = new int[][] {broken};
            check(setup(new ReplayData(), saved, null).equals(original), "A broken record falls back to the seed");
        }
    }

    /** Runs the option setup of the play screen and returns the lanes it made. */
    private static String setup(ReplayData info, ReplayData replay, ReplayData copied) throws Exception {
        var model = chart(CHORDS);
        var resource = allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
        set(resource, PlayerResource.class, "mode", replay != null ? BMSPlayerMode.REPLAY_1 : BMSPlayerMode.PLAY);
        resource.setReplayData(new ReplayData());
        var setup = new PlayChartSetup(resource, null, null);
        set(setup, PlayChartSetup.class, "model", model);
        set(setup, PlayChartSetup.class, "playinfo", info);
        set(setup, PlayChartSetup.class, "replay", replay);
        set(setup, PlayChartSetup.class, "convertSetting", bms.player.beatoraja.pattern.KeyModeConvert.Setting.NONE);
        if (copied != null) {
            var restore = PlayChartSetup.class.getDeclaredMethod("restoreReplayChart", ReplayData.class);
            restore.setAccessible(true);
            restore.invoke(setup, copied);
        }
        var apply = PlayChartSetup.class.getDeclaredMethod("applyPatternOptions");
        apply.setAccessible(true);
        apply.invoke(setup);
        return lanes(model);
    }

    private static BMSModel shuffled(String notes, long seed) {
        var model = chart(notes);
        var modifier = PatternModifier.create(OPTION, 0, Mode.POPN_9K, 120);
        modifier.setSeed(seed);
        modifier.modify(model);
        return model;
    }

    private static BMSModel chart(String notes) {
        var model = new BMSDecoder().decode(("#PLAYER 1\n#BPM 150\n#TOTAL 400\n#WAV01 a.wav\n" + notes).getBytes(StandardCharsets.UTF_8),
                "playable.pms", true, new int[0]);
        check(model.getMode() == Mode.POPN_9K, "9KEY fixture");
        return model;
    }

    private static String lanes(BMSModel model) {
        var text = new StringBuilder();
        for (TimeLine tl : model.getAllTimeLines()) {
            if (!tl.existNote()) continue;
            for (int lane = 0; lane < 9; lane++) if (tl.getNote(lane) != null) text.append(lane + 1);
            text.append('/');
        }
        return text.toString();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

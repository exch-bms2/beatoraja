package bms.player.beatoraja.play.judge;

import bms.model.BMSDecoder;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Pick;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Profile;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.RankChange;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Scroll;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.ScrollClock;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Behavior of the scroll distance judgment with made-up windows. */
public final class ScrollJudgeEngineTest {
    private static final double[] RANKS = {48, 64, 100, 120, 160};
    private static final Profile LINKED = profile(Scroll.BPM_LINKED, Pick.NEAREST);
    private static final Profile FIXED = profile(Scroll.FIXED, Pick.NEAREST);
    // 120 BPM: one measure takes 2 seconds.
    private static final ScrollClock STEADY = new ScrollClock(new long[]{0}, new long[]{0}, new double[]{0}, new double[]{120});

    private final List<String> log = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        windows();
        bpm();
        stop();
        ranks();
        pick();
        cadence();
        chart();
        System.out.println("ScrollJudgeEngineTest passed (windows, BPM, STOP, rank changes, note choice, caller cadence, chart)");
    }

    private static Profile profile(Scroll scroll, Pick pick) {
        return new Profile(scroll, scroll == Scroll.FIXED ? 120 : 0, new double[]{20, 50, 100}, new double[]{20, 50, 80},
                RANKS, pick);
    }

    private ScrollJudgeEngine engine(ScrollClock clock, Profile profile, List<RankChange> ranks, double... notes) {
        return new ScrollJudgeEngine(clock, new double[][]{notes}, 100, ranks, profile,
                (lane, index, grade, distance, us) -> log.add(index + ":" + grade));
    }

    private static String press(ScrollClock clock, Profile profile, double note, long us) {
        var test = new ScrollJudgeEngineTest();
        var engine = test.engine(clock, profile, List.of(), note);
        engine.press(0, us);
        return String.join(" ", test.log);
    }

    private static void windows() {
        // The note reaches the line at 2 seconds.
        equal("", press(STEADY, LINKED, 1, 1_899_900));
        equal("0:2", press(STEADY, LINKED, 1, 1_900_100));
        equal("0:1", press(STEADY, LINKED, 1, 1_950_100));
        equal("0:0", press(STEADY, LINKED, 1, 1_980_100));
        equal("0:0", press(STEADY, LINKED, 1, 2_019_900));
        equal("0:1", press(STEADY, LINKED, 1, 2_020_100));
        equal("0:2", press(STEADY, LINKED, 1, 2_079_900));
        equal("0:3", press(STEADY, LINKED, 1, 2_081_100));
    }

    private static void bpm() {
        var fast = new ScrollClock(new long[]{0}, new long[]{0}, new double[]{0}, new double[]{240});
        // 40 ms early at 240 BPM is as far as 80 ms at 120 BPM.
        equal("0:1", press(fast, LINKED, 1, 960_000));
        equal("0:2", press(fast, FIXED, 1, 960_000));
        // 60 ms early, of which the last 30 ms run at 240 BPM: 30 + 60 ms at the BPM of the press.
        var change = new ScrollClock(new long[]{0, 1_970_000}, new long[]{0, 0}, new double[]{0, .985}, new double[]{120, 240});
        equal("0:2", press(change, LINKED, 1.015, 1_940_000));
        equal("0:1", press(change, LINKED, 1.015, 1_970_000));
    }

    private static void stop() {
        // The scroll stands still for a second at 1.96 s, 40 ms before the note.
        var stop = new ScrollClock(new long[]{0, 1_960_000}, new long[]{0, 1_000_000},
                new double[]{0, .98}, new double[]{120, 120});
        equal("0:1", press(stop, LINKED, 1, 2_000_000));
        equal("0:1", press(stop, LINKED, 1, 2_900_000));
        equal("0:0", press(stop, LINKED, 1, 3_000_000));
    }

    private static void ranks() {
        var test = new ScrollJudgeEngineTest();
        var engine = test.engine(STEADY, LINKED, List.of(new RankChange(1.5, 50), new RankChange(2.5, 200)), 1, 2, 3);
        engine.press(0, 1_970_000);
        engine.press(0, 3_970_000);
        engine.press(0, 5_970_000);
        equal("0:1 1:2 2:0", String.join(" ", test.log));
    }

    private static void pick() {
        // Notes at 2000 and 2070 ms, pressed at 2040 ms.
        for (var pick : Pick.values()) {
            var test = new ScrollJudgeEngineTest();
            var engine = test.engine(STEADY, profile(Scroll.BPM_LINKED, pick), List.of(), 1, 1.035);
            engine.press(0, 2_040_000);
            engine.advance(3_000_000);
            equal(pick == Pick.NEAREST ? "1:1 0:3" : "0:1 1:3", String.join(" ", test.log));
        }
    }

    private static void cadence() {
        var change = new ScrollClock(new long[]{0, 2_040_500}, new long[]{0, 0}, new double[]{0, 1.02025}, new double[]{120, 30});
        String expected = null;
        for (long step : new long[]{100, 1_000, 7_777, 2_040_000}) {
            var test = new ScrollJudgeEngineTest();
            var engine = test.engine(change, LINKED, List.of(), 1, 1.03);
            for (long us = 0; us < 2_060_000; us += step) engine.advance(Math.min(us, 2_060_000));
            engine.press(0, 2_060_000);
            engine.advance(5_000_000);
            if (expected == null) expected = String.join(" ", test.log);
            equal(expected, String.join(" ", test.log));
        }
        var engine = new ScrollJudgeEngineTest().engine(STEADY, LINKED, List.of(), 1);
        engine.advance(1_000_000);
        try {
            engine.press(0, 990_000);
        } catch (IllegalArgumentException rejected) {
            return;
        }
        throw new AssertionError("Accepted input from the past");
    }

    private static void chart() throws Exception {
        var path = Files.createTempFile("scroll-judge-", ".bme");
        try {
            Files.writeString(path, """
                    #BPM 120
                    #TOTAL 200
                    #DEFEXRANK 70
                    #RANK 0
                    #EXRANKAA 48.5
                    #exrank01 130
                    #WAV01 a.wav
                    #00119:01
                    #00202:0.5
                    #002A0:00AA0001
                    #00319:01
                    #00402:0.25
                    #004A0:00AA
                    """);
            var model = new BMSDecoder().decode(path.toFile());
            var ranks = ScrollJudgeChart.ranks(model, RANKS);
            check(ranks.initial() == 48 && ranks.changes().equals(List.of(new RankChange(2.125, 48.5),
                    new RankChange(2.375, 130), new RankChange(3.625, 48.5))), "Rank changes: " + ranks);
            var log = new ArrayList<String>();
            var engine = ScrollJudgeChart.create(model, LINKED, (lane, index, grade, distance, us) ->
                    log.add(lane + "/" + index + ":" + grade));
            engine.press(6, 2_000_000);
            engine.press(6, 4_940_000);
            equal("6/0:0 6/1:1", String.join(" ", log));

            Files.writeString(path, "#BPM 120\n#TOTAL 200\n#RANK 9\n#WAV01 a.wav\n#00159:0101\n");
            model = new BMSDecoder().decode(path.toFile());
            check(ScrollJudgeChart.ranks(model, RANKS).initial() == 100, "An unknown #RANK has to mean NORMAL");
            try {
                ScrollJudgeChart.create(model, LINKED, (lane, index, grade, distance, us) -> {});
            } catch (IllegalArgumentException rejected) {
                return;
            }
            throw new AssertionError("Accepted a long note");
        } finally {
            Files.deleteIfExists(path);
        }
    }

    private static void equal(String expected, String actual) {
        check(expected.equals(actual), "expected <" + expected + "> but was <" + actual + ">");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

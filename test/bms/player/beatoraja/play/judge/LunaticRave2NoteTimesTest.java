package bms.player.beatoraja.play.judge;

import bms.model.*;
import bms.player.beatoraja.play.BMSPlayerRule;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Checks the milliseconds in which LR2 judges each note. The expected times are from the original LR2 code. */
public final class LunaticRave2NoteTimesTest {
    /** Lane, time and LN end in milliseconds. */
    private static final double[][] EXPECTED = {
            {0, 699.99998807907104}, {0, 2300.000011920929}, {0, 2699.999988079071}, {0, 3299.9999523162842},
            {0, 8112.3781009625427, 8544.4861344082055},
            {1, 699.99998807907104}, {1, 1100.0000238418579}, {1, 1399.9999761581421},
            {2, 4133.3333373069763}, {2, 4666.6666507720947}, {2, 5433.3333015441895}, {2, 5833.3333015441895},
            {3, 6300.0000029802322}, {3, 6780.0450005212942}, {3, 6960.0900010425885}, {3, 7680.2701104429552},
            {6, 9105.6264088373828}, {6, 9405.7014164134052}, {6, 9555.7389168478167}, {6, 9855.8139713742348},
            {6, 10005.851498637445}, {6, 10455.964026769478}, {6, 10756.038973980707}};
    /** LR2 starts this chart 1350 ms later, because of an empty measure of 1350.34 ms. */
    private static final double[][] EXPECTED_AT_START = {
            {0, 1350.3375843960987}, {0, 2025.5063765941482}, {0, 2363.0907726931728}, {1,
            1543.2429622190834}, {1, 2314.8644533894239}, {6, 2925.7314328582138}, {6,
            3375.8439609902466}, {6, 3825.9564891222794}, {6, 4276.0690172543127}};

    public static void main(String[] args) throws Exception {
        checkTimes("note-times.bms", EXPECTED, 0, false);
        checkTimes("note-times.bms", EXPECTED, 0, true);
        checkTimes("note-at-start.bms", EXPECTED_AT_START, 1_350, false);
        checkTimes("note-at-start.bms", EXPECTED_AT_START, 1_350, true);
        checkJudge();
        System.out.println("LunaticRave2NoteTimesTest: OK");
    }

    private static void checkTimes(String chart, double[][] notes, long leadMs, boolean margin) throws Exception {
        var model = load(chart);
        var times = BMSPlayerRule.ChartParameters.fromBms(model).noteTimes();
        long marginMs = margin ? BMSModelUtils.setStartNoteTime(model, 1_000) : 0;
        check(margin == marginMs > 0, "the first note should need a margin");
        check(times.leadMs() == leadMs, "empty measure: " + times.leadMs());
        int moved = 0;
        int index = 0;
        for (int lane = 0; lane < model.getMode().key; lane++) {
            for (var note : model.getLanes()[lane].getNotes()) {
                if (note instanceof LongNote ln && ln.isEnd()) continue;
                var expected = notes[index++];
                check(expected[0] == lane, "lane of note " + index);
                var actual = new ArrayList<>(List.of(note));
                if (note instanceof LongNote ln) actual.add(ln.getPair());
                check(actual.size() == expected.length - 1, "LN at note " + index);
                for (int i = 0; i < actual.size(); i++) {
                    long noteUs = actual.get(i).getMicroTime();
                    long us = times.get(noteUs, marginMs * 1_000);
                    long expectedMs = (long) expected[i + 1] - leadMs + marginMs;
                    check(us / 1_000 == expectedMs, "note " + index + ": expected " + expectedMs + " ms, got " + us + " us");
                    check(Math.abs(us - noteUs) <= 1_000, "note " + index + ": moved too far");
                    if (us != noteUs) moved++;
                }
            }
        }
        check(index == notes.length, "number of notes");
        check(moved > 0, "the chart should have notes in another millisecond than beatoraja");
    }

    /** The first note is in millisecond 699 for LR2 and 700 for beatoraja, so PGREAT (18 ms) ends at 717 ms. */
    private static void checkJudge() throws Exception {
        for (int[] expected : new int[][] {{717, 0}, {718, 1}}) {
            var model = load("note-times.bms");
            var parameters = BMSPlayerRule.ChartParameters.fromBms(model);
            check(model.getLanes()[0].getNotes()[0].getMicroTime() == 700_000, "time of the first note");
            BMSPlayerRule.validate(model);
            var fixture = new KeyboardJudgeCompatibilityTest.Fixture(model, true, BMSPlayerRule.LunaticRave2, parameters,
                    GrooveGauge.NORMAL);
            fixture.input.setKeyState(0, true, expected[0] * 1_000L);
            fixture.judge.update(expected[0] * 1_000L);
            check(fixture.judge.getJudgeCount(expected[1]) == 1, "press at " + expected[0] + " ms: expected judge " + expected[1]);
        }
    }

    private static BMSModel load(String chart) throws Exception {
        try (var input = Objects.requireNonNull(LunaticRave2NoteTimesTest.class
                .getResourceAsStream("/play/lunatic-rave2/" + chart))) {
            return new BMSDecoder().decode(input.readAllBytes(), chart, false, new int[0]);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

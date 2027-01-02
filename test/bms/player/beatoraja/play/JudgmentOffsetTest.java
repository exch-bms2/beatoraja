package bms.player.beatoraja.play;

import bms.model.LongNote;
import bms.model.NormalNote;
import bms.model.TimeLine;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ReplayData;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;
import bms.player.beatoraja.play.KeyboardJudgeCompatibilityTest.Fixture;

import static bms.player.beatoraja.play.KeyboardJudgeCompatibilityTest.*;

/** Translation invariance: moving every input and poll by the configured amount must preserve the result. */
public final class JudgmentOffsetTest {
    public static void main(String[] args) throws Exception {
        var profile = new PlayerConfig();
        assert profile.getJudgmentOffsetMs() == 0;
        profile.setJudgmentOffsetMs(Integer.MIN_VALUE);
        assert profile.getJudgmentOffsetMs() == -PlayerConfig.JUDGMENT_OFFSET_LIMIT_MS;
        profile.setJudgmentOffsetMs(Integer.MAX_VALUE);
        assert profile.getJudgmentOffsetMs() == PlayerConfig.JUDGMENT_OFFSET_LIMIT_MS;
        for (boolean queued : new boolean[] {false, true}) {
            for (long delta : new long[] {-150_001, -60_001, -20_001, -20_000, -1, 0, 1, 20_000, 20_001, 60_001, 150_001}) {
                var reference = hit(queued, 0, delta);
                for (int ms : new int[] {-300, 300}) compare(reference, hit(queued, ms, delta));
            }
            for (int type : new int[] {LongNote.TYPE_LONGNOTE, LongNote.TYPE_CHARGENOTE, LongNote.TYPE_HELLCHARGENOTE}) {
                for (int lane : new int[] {0, 7}) {
                    var reference = hold(queued, 0, lane, type);
                    for (int ms : new int[] {-250, 250}) compare(reference, hold(queued, ms, lane, type));
                }
            }
        }
        for (int ms : new int[] {-500, 0, 500}) {
            var line = line(1_000_000);
            line.setNote(0, new NormalNote(0));
            var f = fixture(true, ms, line);
            long lastBad = 1_000_000 + ms * 1_000L - f.judge.getJudgeWindow().getTime(JudgeProperty.NoteType.NOTE, 3, false);
            f.judge.update(lastBad);
            assert f.judge.getPastNotes() == 0;
            f.judge.update(lastBad + 1);
            assert f.judge.getJudgeCount(4) == 1;
        }
        verifySkinOffset();
        var demo = hit(true, 0, 0);
        demo.resource.setPlayMode(BMSPlayerMode.AUTOPLAY);
        demo.playerConfig.setJudgmentOffsetMs(75);
        demo.judge.init(demo.model, demo.resource);
        assert demo.judge.judgmentTime(123_456) == 123_456;
        System.out.println("JudgmentOffsetTest passed (clock, FIFO/legacy, windows, holds, scratch, autoplay)");
    }

    private static void verifySkinOffset() throws Exception {
        var offset = IntegerPropertyFactory.getIntegerProperty(538);
        assert offset != null && offset == IntegerPropertyFactory.getIntegerProperty("judgmentoffset");
        var f = hit(true, 12, 0); // Profile changed to -12 after initialization.
        assert offset.get(f.player) == 12;
        assert IntegerPropertyFactory.getIntegerProperty(12).get(f.player) == 19;
        var select = KeyboardQueueTestSupport.allocate(MusicSelector.class);
        var result = KeyboardQueueTestSupport.allocate(MusicResult.class);
        var course = KeyboardQueueTestSupport.allocate(CourseResult.class);
        for (MainState state : new MainState[] { select, result, course }) {
            KeyboardQueueTestSupport.set(state, MainState.class, "resource", f.resource);
        }
        f.resource.setPlayMode(BMSPlayerMode.REPLAY_1);
        var recorded = new ReplayData.ScoringSettings();
        recorded.judgmentOffsetMs = -23;
        f.resource.setScoringSettings(recorded, f.playerConfig.getGauge());
        f.judge.init(f.model, f.resource);
        assert offset.get(f.player) == -23 && offset.get(result) == -23 && offset.get(course) == -23;
        assert offset.get(select) == -12;
        f.resource.setPlayMode(BMSPlayerMode.AUTOPLAY);
        f.judge.init(f.model, f.resource);
        assert offset.get(f.player) == 0 && offset.get(result) == 0;
    }

    private static Fixture fixture(boolean queued, int ms, TimeLine... lines) throws Exception {
        var model = model();
        model.setAllTimeLine(lines);
        var f = new Fixture(model, queued);
        f.playerConfig.setJudgetiming(19);
        f.playerConfig.setJudgmentOffsetMs(ms);
        f.judge.init(model, f.resource);
        f.playerConfig.setJudgmentOffsetMs(-ms); // Frozen for this play.
        f.judge.update(0);
        return f;
    }

    private static Fixture hit(boolean queued, int ms, long delta) throws Exception {
        var line = line(1_000_000);
        var note = new NormalNote(0);
        line.setNote(0, note);
        var f = fixture(queued, ms, line);
        long time = 1_000_000 + ms * 1_000L + delta;
        f.judge.update(time - 1);
        assert f.audioEvents.isEmpty();
        f.input.setKeyState(0, true, time);
        f.judge.update(time);
        if (Math.abs(delta) <= 20_000) {
            assert !f.audioEvents.isEmpty() && note.getMicroPlayTime() == -delta;
            assert note.getMicroTime() == 1_000_000 && f.playerConfig.getJudgetiming() == 19;
        }
        f.judge.update(time + 700_000);
        return f;
    }

    private static Fixture hold(boolean queued, int ms, int lane, int type) throws Exception {
        var start = line(1_000_000);
        var end = line(2_000_000);
        var head = new LongNote(0);
        var tail = new LongNote(0);
        head.setType(type);
        tail.setType(type);
        start.setNote(lane, head);
        end.setNote(lane, tail);
        head.setPair(tail);
        var f = fixture(queued, ms, start, end);
        long time = 1_000_000 + ms * 1_000L;
        f.input.setKeyState(lane, true, time);
        f.judge.update(time);
        time += 1_000_000;
        f.judge.update(time - 1);
        f.input.setKeyState(lane, false, time);
        if (lane == 7) f.input.setKeyState(8, true, time);
        f.judge.update(time);
        f.judge.update(time + 700_000);
        assert f.judge.getJudgeCount(0) > 0;
        return f;
    }

    private static void compare(Fixture expected, Fixture actual) {
        for (int grade = 0; grade < 6; grade++) {
            for (boolean fast : new boolean[] {true, false}) {
                assert expected.judge.getJudgeCount(grade, fast) == actual.judge.getJudgeCount(grade, fast) : grade;
            }
        }
        assert expected.audioEvents.equals(actual.audioEvents);
        assert expected.gauge.getValue() == actual.gauge.getValue();
    }
}

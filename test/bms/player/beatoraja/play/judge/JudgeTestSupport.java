package bms.player.beatoraja.play.judge;

import bms.model.Lane;
import bms.model.Mode;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.LaneProperty;

/** Lets tests of other packages prepare a judgment without a chart. */
public final class JudgeTestSupport {
    private JudgeTestSupport() {}

    /** Gives the judgment the lanes of a mode, with a single lane that has no notes. */
    public static void initLanes(JudgeManager judge, Mode mode) throws Exception {
        KeyboardQueueTestSupport.set(judge, AbstractJudgeManager.class, "states", judge.initLanes(new LaneProperty(mode), new Lane[1]));
    }

    public static void record(SkinJudgments judgments, int lane, int side, int judge, long time, long timing) {
        judgments.record(lane, side, judge, time, timing);
    }
}

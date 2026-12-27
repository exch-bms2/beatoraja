package bms.player.beatoraja.play;

import bms.model.BMSModel;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.score.ReplayData;

/** Lets the judgment tests use package-private parts of the play screen. */
public final class PlayTestSupport {
    private PlayTestSupport() {}

    public static boolean shouldFinishSong(int state, AbstractJudgeManager.PlayEnd judgeEnd, long playMs, long endMs) {
        return BMSPlayer.shouldFinishSong(state, judgeEnd, playMs, endMs);
    }

    public static BMSPlayerRule[] lunaticRave2RuleSet() {
        return BMSPlayerRuleSet.LunaticRave2.ruleset;
    }

    public static PrimaryScoringSelection resolveReplay(ReplayData replay, BMSModel model, PlayerResource resource) {
        return PrimaryScoringSelection.resolveReplay(replay, model, resource);
    }

    /** Prepares the current chart as the play screen does. */
    public static BMSPlayerRule prepareChart(PlayerResource resource, bms.player.beatoraja.score.PlayDataAccessor records,
            BMSPlayerInputProcessor input) {
        return new PlayChartSetup(resource, records, input).prepare().playRule();
    }

    /** Restores the scoring settings of a replay as the chart setup does. */
    public static void prepareScoringSettings(PlayerResource resource, BMSPlayerInputProcessor input, ReplayData info,
            ReplayData saved) throws Exception {
        var setup = new PlayChartSetup(resource, null, input);
        KeyboardQueueTestSupport.set(setup, PlayChartSetup.class, "playinfo", info);
        KeyboardQueueTestSupport.set(setup, PlayChartSetup.class, "replay", saved);
        var prepare = PlayChartSetup.class.getDeclaredMethod("prepareScoringSettings");
        prepare.setAccessible(true);
        prepare.invoke(setup);
    }
}

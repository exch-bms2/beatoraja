package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.MusicResult;

final class ScoreDataPropertyResolver {
    private ScoreDataPropertyResolver() {}

    static ScoreData getRivalScore(MainState state) {
        if (state instanceof BMSPlayer) {
            var mode = state.resource.getPlayMode();
            return mode != null && mode.mode == BMSPlayerMode.Mode.PRACTICE
                    ? null : state.resource.getTargetScoreData();
        }
        if (state instanceof MusicDecide) {
            return state.resource.getRivalScoreData();
        }
        if (state instanceof AbstractResult) {
            // Alternate rule results have no corresponding primary-rule target.
            return state instanceof MusicResult result && result.isShowingSecondaryScore()
                    ? null : state.resource.getTargetScoreData();
        }
        return state.getScoreDataProperty().getRivalScoreData();
    }
}

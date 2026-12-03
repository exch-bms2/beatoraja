package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.play.BMSPlayer;

final class ScoreDataPropertyResolver {
    private ScoreDataPropertyResolver() {}

    static ScoreData getRivalScore(MainState state) {
        if (state instanceof BMSPlayer) {
            var mode = state.resource.getPlayMode();
            return mode != null && mode.mode == BMSPlayerMode.Mode.PRACTICE
                    ? null : state.resource.getTargetScoreData();
        }
        return state.getScoreDataProperty().getRivalScoreData();
    }
}

package bms.player.beatoraja.result.skin;

import com.badlogic.gdx.graphics.Pixmap;

import bms.player.beatoraja.MainState;

/** Lets tests of other packages check the gauge graph without a window. */
public final class GaugeGraphs {
    private GaugeGraphs() {
    }

    public static boolean update(SkinGaugeGraphObject graph, MainState state) {
        return graph.updateGraphData(state);
    }

    public static void drawTimedHistory(SkinGaugeGraphObject graph, Pixmap shape) {
        graph.drawTimedHistory(shape);
    }
}

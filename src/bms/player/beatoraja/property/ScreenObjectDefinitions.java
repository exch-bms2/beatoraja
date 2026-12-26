package bms.player.beatoraja.property;

import bms.player.beatoraja.config.SkinPreview;
import bms.player.beatoraja.play.skin.SkinGauge;
import bms.player.beatoraja.play.skin.SkinHitErrorVisualizer;
import bms.player.beatoraja.play.skin.SkinNoteDistributionGraph;
import bms.player.beatoraja.play.skin.SkinTimingVisualizer;
import bms.player.beatoraja.result.skin.SkinGaugeGraphObject;
import bms.player.beatoraja.result.skin.SkinTimingDistributionGraph;
import bms.player.beatoraja.select.skin.SkinDistributionGraph;
import bms.player.beatoraja.skin.ScreenObjects;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.property.TimerProperty;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.TextureRegion;

/** 各画面のオブジェクトを {@link ScreenObjects} としてまとめる */
public final class ScreenObjectDefinitions implements ScreenObjects {
	@Override
	public SkinObject gauge(TextureRegion[][] image, int timer, int cycle, int parts, int type, int range, int duration,
			int starttime, int endtime, int player, boolean battleOnly) {
		var gauge = new SkinGauge(image, timer, cycle, parts, type, range, duration);
		gauge.setStarttime(starttime);
		gauge.setEndtime(endtime);
		gauge.setPlayer(player);
		gauge.setBattleOnly(battleOnly);
		return gauge;
	}

	@Override
	public SkinObject gaugeGraph(JsonSkin.GaugeGraph graph) {
		var object = createGaugeGraph(graph);
		object.setPlayer(graph.player - 1);
		return object;
	}

	private static SkinGaugeGraphObject createGaugeGraph(JsonSkin.GaugeGraph graph) {
		if(graph.color != null) {
			Color[][] colors = new Color[6][4];
			for(int i = 0;i < 24 && i < graph.color.length;i++) {
				colors[i / 4][i % 4] = Color.valueOf(graph.color[i]);
			}
			return new SkinGaugeGraphObject(colors);
		} else {
			return new SkinGaugeGraphObject(graph.assistClearBGColor, graph.assistAndEasyFailBGColor, graph.grooveFailBGColor, graph.grooveClearAndHardBGColor, graph.exHardBGColor, graph.hazardBGColor,
					graph.assistClearLineColor, graph.assistAndEasyFailLineColor, graph.grooveFailLineColor, graph.grooveClearAndHardLineColor, graph.exHardLineColor, graph.hazardLineColor,
					graph.borderlineColor, graph.borderColor);								
		}
	}

	@Override
	public SkinObject distributionGraph(int type, TextureRegion[][] image, TimerProperty timer, int cycle) {
		return new SkinDistributionGraph(type, image, timer, cycle);
	}

	@Override
	public SkinObject noteDistributionGraph(JsonSkin.JudgeGraph graph) {
		var object = new SkinNoteDistributionGraph(graph.type, graph.delay, graph.backTexOff, graph.orderReverse, graph.noGap, graph.noGapX);
		object.setPlayer(graph.player - 1);
		return object;
	}

	@Override
	public SkinObject hitErrorVisualizer(JsonSkin.HitErrorVisualizer visualizer) {
		var object = new SkinHitErrorVisualizer(visualizer.width, visualizer.judgeWidthMillis, visualizer.lineWidth, visualizer.colorMode, visualizer.hiterrorMode, visualizer.emaMode, visualizer.lineColor, visualizer.centerColor, visualizer.PGColor, visualizer.GRColor, visualizer.GDColor, visualizer.BDColor, visualizer.PRColor, visualizer.emaColor, visualizer.alpha, visualizer.windowLength, visualizer.transparent, visualizer.drawDecay);
		object.setPlayer(visualizer.player - 1);
		return object;
	}

	@Override
	public SkinObject timingVisualizer(JsonSkin.TimingVisualizer visualizer) {
		var object = new SkinTimingVisualizer(visualizer.width, visualizer.judgeWidthMillis, visualizer.lineWidth, visualizer.lineColor, visualizer.centerColor, visualizer.PGColor, visualizer.GRColor, visualizer.GDColor, visualizer.BDColor, visualizer.PRColor, visualizer.transparent, visualizer.drawDecay);
		object.setPlayer(visualizer.player - 1);
		return object;
	}

	@Override
	public SkinObject timingDistributionGraph(JsonSkin.TimingDistributionGraph graph) {
		var object = new SkinTimingDistributionGraph(graph.width, graph.lineWidth, graph.graphColor, graph.averageColor, graph.devColor, graph.PGColor, graph.GRColor, graph.GDColor, graph.BDColor, graph.PRColor, graph.drawAverage, graph.drawDev);
		object.setPlayer(graph.player - 1);
		return object;
	}

	@Override
	public SkinObject skinPreview() {
		return new SkinPreview();
	}
}

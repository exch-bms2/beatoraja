package bms.player.beatoraja.skin;

import java.util.ServiceLoader;

import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.property.TimerProperty;
import com.badlogic.gdx.graphics.g2d.TextureRegion;

/**
 * 画面の内容を描くオブジェクトのうち、どの画面のスキンにも置けるものを作る。
 *
 * <p>ゲージや判定のグラフは画面の内容を読むため、クラスは画面側にある。スキンの読み込み処理はこの窓口だけを使う。
 * 実装は META-INF/services で 1 つだけ登録する。
 */
public interface ScreenObjects {
	ScreenObjects INSTALLED = load();

	/**
	 * ゲージ
	 *
	 * @param starttime リザルトで 0 から増える演出の開始時間(ms)
	 * @param endtime リザルトで 0 から増える演出の終了時間(ms)
	 * @param player 0:1P 1:2P
	 * @param battleOnly BATTLE 以外では表示しない。false なら、BATTLE 以外の 2P は 1P のゲージを表示する(LR2)
	 */
	SkinObject gauge(TextureRegion[][] image, int timer, int cycle, int parts, int type, int range, int duration,
			int starttime, int endtime, int player, boolean battleOnly);

	SkinObject gaugeGraph(JsonSkin.GaugeGraph graph);

	/** フォルダのランプ(type 0)またはランク(type 1)の分布 */
	SkinObject distributionGraph(int type, TextureRegion[][] image, TimerProperty timer, int cycle);

	SkinObject noteDistributionGraph(JsonSkin.JudgeGraph graph);

	SkinObject hitErrorVisualizer(JsonSkin.HitErrorVisualizer visualizer);

	SkinObject timingVisualizer(JsonSkin.TimingVisualizer visualizer);

	SkinObject timingDistributionGraph(JsonSkin.TimingDistributionGraph graph);

	/** 選択中のスキンの縮小表示 */
	SkinObject skinPreview();

	private static ScreenObjects load() {
		// The loader of this class also works where the context class loader is a plugin's.
		var found = ServiceLoader.load(ScreenObjects.class, ScreenObjects.class.getClassLoader()).stream().toList();
		if (found.size() != 1)
			throw new IllegalStateException(found.size() + " screen object factories found, expected 1 in META-INF/services/"
					+ ScreenObjects.class.getName());
		return found.get(0).get();
	}
}

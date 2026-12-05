package bms.player.beatoraja.preview;

import java.util.Arrays;
import java.util.List;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinObject.SkinOffset;
import bms.player.beatoraja.skin.property.EventFactory.EventType;

/**
 * コースリザルト画面のデモ。4曲のコースを通した疑似プレイの結果({@link PreviewFixtures#courseResult})を表示し、
 * 本物と同じ順にタイマーを進めて、Timer=0 から繰り返す。
 * スコアの保存・リプレイの保存・IR 送信・効果音・画面遷移は行わない。
 */
public final class DemoCourseResult extends CourseResult implements PreviewDemo {

	private final PreviewContext context;
	private int scenario = PreviewFixtures.COURSE_CLEAR;

	/**
	 * @param best 自己ベスト(今回より前のコーススコア)
	 */
	public DemoCourseResult(MainController main, PreviewContext context, ScoreData best) {
		super(main, context.timer(), context.resource());
		this.context = context;
		load(best);
	}

	/** PlayerResource に入っている結果を表示する */
	private void load(ScoreData best) {
		final ScoreData now = resource.getCourseScoreData();
		oldscore = best;
		resource.setTargetScoreData(best);
		getScoreDataProperty().setTargetScore(best.getExscore(), best.getExscore(), now.getNotes());
		getScoreDataProperty().update(now);
		avgduration = now.getAvgjudge();
		timingDistribution.init();
		final int[] distribution = resource.getCourseTimingDistribution();
		if (distribution != null) {
			System.arraycopy(distribution, 0, timingDistribution.getTimingDistribution(), 0, distribution.length);
		}
		timingDistribution.statisticValueCalcuate();
		Arrays.fill(saveReplay, ReplayStatus.NOT_EXIST);
		gaugeType = resource.getGrooveGauge().getType();
		ranking = new RankingData();
		state = STATE_OFFLINE;
	}

	@Override
	public List<String> scenarios() {
		return PreviewFixtures.COURSE_SCENARIOS;
	}

	@Override
	public int scenario() {
		return scenario;
	}

	@Override
	public void setScenario(int index) {
		scenario = index;
		load(PreviewFixtures.courseResult(resource, index));
	}

	@Override
	public void create() {
		// スキンは PreviewContext が読み込む。スコアは保存しない
	}

	@Override
	public void prepare() {
		// IR 送信・リザルト音なし
	}

	@Override
	public void shutdown() {
	}

	@Override
	public void render() {
		final Skin skin = getSkin();
		if (skin != null) {
			// 本物のコースリザルトは、スコア更新をすぐに表示する
			DemoScript.advanceResult(timer, skin, context, false);
		}
	}

	@Override
	public void input() {
	}

	@Override
	public void saveReplayData(int index) {
		PreviewGuard.blocks("replay write");
	}

	@Override
	public void executeEvent(int id, int arg1, int arg2) {
		PreviewGuard.blocks("event " + id);
	}

	@Override
	public void executeEvent(EventType e, int arg1, int arg2) {
		PreviewGuard.blocks("event " + e.name());
	}

	@Override
	protected SkinOffset resolveOffsetValue(int id) {
		return context.offset(id);
	}
}

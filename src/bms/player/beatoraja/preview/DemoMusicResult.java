package bms.player.beatoraja.preview;

import java.util.Arrays;
import java.util.List;

import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.result.skin.MusicResultSkin;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.property.EventDefinitions.EventType;

/**
 * リザルト画面のデモ。疑似プレイの結果({@link PreviewFixtures#result})を表示し、
 * グラフ表示 → 入力受付開始 → スコア更新 → フェードアウトの順に進めて、Timer=0 から繰り返す。
 * スコアの保存・リプレイの保存・IR 送信・効果音・画面遷移は行わない。
 */
public final class DemoMusicResult extends MusicResult implements PreviewDemo {

	private final PreviewContext context;
	private int scenario = PreviewFixtures.RESULT_CLEAR;

	/**
	 * @param best 自己ベスト(今回より前のスコア)
	 */
	public DemoMusicResult(GameContext main, PreviewContext context, ScoreData best) {
		super(main, context.timer(), context.resource());
		this.context = context;
		load(best);
	}

	/** PlayerResource に入っている結果を表示する */
	private void load(ScoreData best) {
		final ScoreData now = resource.getScoreData();
		oldscore = best;
		final ScoreData target = resource.getTargetScoreData();
		getScoreDataProperty().setTargetScore(best.getExscore(), target != null ? target.getExscore() : 0,
				now.getNotes());
		getScoreDataProperty().update(now);
		avgduration = now.getAvgjudge();
		timingDistribution.init();
		PreviewFixtures.addTiming(resource.getBMSModel(), timingDistribution.getTimingDistribution(), 0,
				isBattleResult() ? 2 : 1);
		timingDistribution.statisticValueCalcuate();
		Arrays.fill(saveReplay, ReplayStatus.NOT_EXIST);
		nextClears.clear();
		if (!isBattleResult()) {
			nextClears.put(resource.getPrimaryScoringSelection().effective().id(),
					NextClear.of(now, resource.getBMSModel().getMode(), SecondaryScoringRule.BEATORAJA));
		}
		gaugeType = resource.getGrooveGauge().getType();
		ranking = new RankingData();
		state = STATE_OFFLINE;
	}

	@Override
	public List<String> scenarios() {
		return PreviewFixtures.RESULT_SCENARIOS;
	}

	@Override
	public int scenario() {
		return scenario;
	}

	@Override
	public void setScenario(int index) {
		scenario = index;
		load(PreviewFixtures.result(resource, index));
	}

	@Override
	public boolean canSwitchPlayStyle() {
		return true;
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
			DemoScript.advanceResult(timer, skin, context,
					skin instanceof MusicResultSkin result && result.getRankTime() != 0);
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

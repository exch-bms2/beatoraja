package bms.player.beatoraja.result;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.play.skin.SkinTimingVisualizer;
import bms.player.beatoraja.result.AbstractResult.TimingDistribution;
import bms.player.beatoraja.score.ScoreDataProperty;

/**
 * リザルトに表示する判定方式の切り替え。主の判定方式の結果と、同時に判定した副の結果を順に見せる。
 *
 * Which scoring rule the result screen shows: the primary result, or one of the results judged alongside it.
 */
final class ResultScoreDisplay {

	private static final String[] GAUGE_NAMES = { "ASSIST EASY", "EASY", "NORMAL", "HARD", "EX-HARD", "HAZARD", "CLASS",
			"EX-CLASS", "EX-HARD CLASS" };

	private final PlayerResource resource;
	private final int timingRange;
	private List<Secondary> secondaries = List.of();
	/** 0 は主の判定方式 / 0 is the primary rule */
	private int index;
	private final Map<PlayerResource.TimingData, TimingDistribution> distributions = new IdentityHashMap<>();
	private final TimingDistribution emptyDistribution;

	/** 副の判定方式の結果 / a result judged by a secondary rule */
	static final class Secondary {
		final PlayerResource.AlternateResultScore result;
		final ScoreData previousBest;
		final ScoreDataProperty properties = new ScoreDataProperty();
		int gaugeType;

		private Secondary(PlayerResource.AlternateResultScore result) {
			this.result = result;
			gaugeType = result.gaugeHistory() != null && result.gaugeHistory().gauge() != null
					? result.gaugeHistory().gauge().getType() : result.score().getGauge();
			previousBest = result.previousBest() != null ? result.previousBest() : new ScoreData();
			properties.setTargetScore(previousBest.getRuleScore(), null, 0, null, result.score().getNotes(), result.score().getRuleMaxScore());
			properties.update(result.score());
		}
	}

	ResultScoreDisplay(PlayerResource resource, int timingRange) {
		this.resource = resource;
		this.timingRange = timingRange;
		emptyDistribution = new TimingDistribution(timingRange);
		emptyDistribution.init();
	}

	/** 今のプレイの結果を取り込み、主の判定方式から見せる。 / Takes the results of this play and starts with the primary one. */
	void prepare() {
		distributions.clear();
		clear();
		var model = resource.getBMSModel();
		if (model == null || resource.getScoreData() == null
				|| resource.getPlayMode() == null || resource.getPlayMode().mode != BMSPlayerMode.Mode.PLAY
				|| resource.getCourseBMSModels() != null) {
			return;
		}
		secondaries = resource.getAlternateResultScores().stream()
				.filter(candidate -> Objects.equals(candidate.score().getSha256(), model.getSHA256()))
				.filter(candidate -> !candidate.ruleId().equals(resource.getPrimaryScoringSelection().effective().id()))
				.map(Secondary::new).toList();
	}

	void clear() {
		index = 0;
		secondaries = List.of();
	}

	boolean canSwitch() {
		return !secondaries.isEmpty();
	}

	void change(int direction) {
		index = Math.floorMod(index + (direction >= 0 ? 1 : -1), secondaries.size() + 1);
	}

	boolean isSecondary() {
		return index != 0;
	}

	/** @return 表示中の副の結果。主の結果を表示中なら null / the secondary result shown, or null while the primary one is */
	Secondary secondary() {
		return isSecondary() ? secondaries.get(index - 1) : null;
	}

	/** @return 表示中の副の結果のゲージ推移。なければ null / gauge history of the secondary result shown, or null */
	PlayerResource.GaugeHistory gaugeHistory() {
		var secondary = secondary();
		return secondary != null ? secondary.result.gaugeHistory() : null;
	}

	String ruleId() {
		var secondary = secondary();
		return secondary != null ? secondary.result.ruleId() : resource.getPrimaryScoringSelection().effective().id();
	}

	String ruleName() {
		var secondary = secondary();
		return secondary != null ? secondary.result.ruleName() : resource.getPrimaryScoringSelection().effective().displayName();
	}

	String primaryDetails() {
		var selection = resource.getPrimaryScoringSelection();
		return selection.requested().displayName() + " → " + selection.effective().displayName()
				+ (selection.reason().isEmpty() ? "" : " (" + selection.reason() + ")");
	}

	String summary(int gauge, ScoreData score) {
		String gaugeName = ruleId().equals(SecondaryScoringRule.ANGOLMOIS.id()) ? "NORMAL"
				: gauge >= 0 && gauge < GAUGE_NAMES.length ? GAUGE_NAMES[gauge] : "GAUGE";
		String notice = (isSecondary() ? "Secondary: " : "Primary: ") + ruleName() + " / " + gaugeName;
		if (score != null && score.getNativeScore() >= 0) notice += " / SCORE " + score.getNativeScore() + " / " + score.getNativeMaxScore();
		return notice;
	}

	boolean isScoreUpdateAllowed() {
		var rule = SecondaryScoringRule.byId(ruleId());
		return rule != null ? resource.getScoringEligibility(rule).updateScore() : resource.isUpdateScore();
	}

	int[] timingJudgeArea() {
		var timing = resource.getScoringTiming(ruleId());
		return timing != null ? timing.judgeArea() : SkinTimingVisualizer.getJudgeArea(resource);
	}

	/** @param standard 判定方式ごとの記録がない、beatoraja の判定で使う分布 / used for beatoraja judgments without their own record */
	TimingDistribution timingDistribution(TimingDistribution standard) {
		var timing = resource.getScoringTiming(ruleId());
		if (timing == null) return isSecondary() || !resource.getPrimaryScoringSelection().isStandard()
				? emptyDistribution : standard;
		return distribution(timing);
	}

	/** @return BATTLE の 2P の分布。BATTLE でなければ null / the distribution of 2P in BATTLE, or null */
	TimingDistribution battleTimingDistribution() {
		var timing = resource.getBattleTiming();
		return timing != null ? distribution(timing) : null;
	}

	private TimingDistribution distribution(PlayerResource.TimingData timing) {
		return distributions.computeIfAbsent(timing, data -> {
			var distribution = new TimingDistribution(timingRange);
			distribution.init();
			for (int value : data.timings()) distribution.add(value);
			distribution.statisticValueCalcuate();
			return distribution;
		});
	}
}

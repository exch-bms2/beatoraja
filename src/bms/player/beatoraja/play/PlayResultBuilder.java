package bms.player.beatoraja.play;

import java.util.*;
import java.util.function.Supplier;
import java.util.logging.Logger;

import bms.model.BMSModel;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.AngolmoisEngine;
import bms.player.beatoraja.play.judge.SecondaryJudgingGroup;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreTrophies;

/**
 * プレイが終わった後に、スコアとリプレイを組み立てる。同時に判定した副の判定方式の結果は、ここで保存もする。
 *
 * Builds the score and the replay after play. The results of the secondary rules are also saved here.
 */
final class PlayResultBuilder {

	private final GameContext main;
	private final PlayerResource resource;
	private final BMSModel model;
	private final ReplayData playinfo;
	private final int assist;
	private final long playtime;
	private final Supplier<String> skinName;

	/**
	 * @param playinfo 実際に使った譜面オプション / the chart options in effect
	 * @param playtime プレイした時間(ms) / time played in ms
	 * @param skinName スキンの名前。スコアを作るときだけ読む / read only when there is a score
	 */
	PlayResultBuilder(GameContext main, PlayerResource resource, BMSModel model, ReplayData playinfo, int assist, long playtime,
			Supplier<String> skinName) {
		this.main = main;
		this.resource = resource;
		this.model = model;
		this.playinfo = playinfo;
		this.assist = assist;
		this.playtime = playtime;
		this.skinName = skinName;
	}

	/** この結果からスコアを作るか。作らなければリザルト画面には進まない。 / Whether this play gets a score, and with it a result screen. */
	boolean hasScore(ScoreData score) {
		return resource.getCourseBMSModels() != null || hasJudgedNotes(score) || hasIndependentBeatorajaJudgments();
	}

	/**
	 * 主の判定方式のスコアを作る。 / Builds the score of the primary rule.
	 *
	 * @param state プレイ画面の状態。閉店か完奏かを見る / state of the play screen, for failed or finished
	 * @return 1つも判定していなければ null / null when nothing was judged
	 */
	ScoreData createScore(AbstractJudgeManager judge, AbstractGrooveGauge gauge, int state) {
		ScoreData score = judge.getScoreData();
		resource.setScoringTiming(resource.getPrimaryScoringSelection().effective().id(), judge.getTimingData());
		resource.setBattleTiming(judge.getBattleTimingData());
		score.setPlaytime(playtime);
		if (!hasScore(score)) {
			return null;
		}

		ClearType comboClear = state == BMSPlayer.STATE_FINISHED && assist == 0 && resource.getCourseBMSModels() == null
				? judge.getCompletedComboClear() : null;
		ClearType clear = comboClear != null ? comboClear : ClearType.Failed;
		if (comboClear == null && state != BMSPlayer.STATE_FAILED && gauge.isQualified()) {
			if (assist > 0) {
				if(resource.getCourseBMSModels() == null) clear = assist == 1 ? ClearType.LightAssistEasy : ClearType.AssistEasy;
			} else {
				if (judge.getPastNotes() == judge.getCombo()) {
					if (judge.getJudgeCount(2) == 0) {
						if (judge.getJudgeCount(1) == 0) {
							clear = ClearType.Max;
						} else {
							clear = ClearType.Perfect;
						}
					} else {
						clear = ClearType.FullCombo;
					}
				} else if (resource.getCourseBMSModels() == null) {
					clear = gauge.getClearType();
				}
			}
		}
		score.setClear(clear.id);
		score.setGauge(gauge.isTypeChanged() ? -1 : gauge.getType());
		score.setOption(playinfo.randomoption + (model.getMode().player == 2
				? (playinfo.randomoption2 * 10 + playinfo.doubleoption * 100) : 0));
		score.setSeed((model.getMode().player == 2 ? playinfo.randomoption2seed * 65536 * 256 : 0) + playinfo.randomoptionseed);
		score.encodeGhost(judge.getGhost());
		score.setPassnotes(judge.getPastNotes());
		score.setMinbp(score.getEbd() + score.getLbd() + score.getEpr() + score.getLpr() + score.getEms() + score.getLms() + score.getNotes() - judge.getPastNotes());
		judge.completeScoreStatistics();
		score.setGaugeProgress(gauge.getProgress(judge.getPastNotes(), score.getNotes(), clear));

		fillMetadata(score, assist);
		return score;
	}

	/**
	 * スコアと一緒に保存するリプレイを埋める。 / Fills the replay saved along with the score.
	 *
	 * @param gauge2P       BATTLE の 2P が選んだゲージ。BATTLE でなければ -1 / 2P gauge in BATTLE, or -1
	 * @param displayConfig プレイ開始時の表示設定 / display settings at the start of play
	 * @param config2P      BATTLE の 2P の表示設定。なければ null / 2P display settings in BATTLE, or null
	 */
	void fillReplay(ReplayData replay, BMSPlayerRule playRule, int gauge2P, PlayConfig displayConfig, PlayConfig config2P) {
		final PlayerConfig config = resource.getPlayerConfig();
		final BMSPlayerInputProcessor input = main.getInputProcessor();
		replay.player = main.getPlayerConfig().getName();
		replay.sha256 = model.getSHA256();
		replay.mode = config.getLnmode();
		replay.date = Calendar.getInstance().getTimeInMillis() / 1000;
		replay.keylog = input.getKeyInputLog();
		replay.keyinput = null;
		replay.keyboardEventKeys = input.getKeyboardReplayKeys();
		replay.controllerEventKeys = input.getControllerReplayKeys();
		replay.mouseScratchEventKeys = input.getMouseScratchReplayKeys();
		replay.laneShufflePattern = playinfo.laneShufflePattern;
		replay.rand = playinfo.rand;
		replay.gauge = config.getGauge();
		replay.gauge2P = gauge2P;
		replay.primaryScoringRuleId = resource.getPrimaryScoringSelection().effective().id();
		replay.requestedPrimaryScoringRuleId = resource.getPrimaryScoringSelection().requested().id();
		replay.primaryScoringFallbackReason = resource.getPrimaryScoringSelection().reason();
		replay.scoringFrameUs = playRule == BMSPlayerRule.Angolmois ? AngolmoisEngine.FRAME_US : 0;
		replay.chartModifiers = playinfo.chartModifiers;
		replay.scoringSettings = playinfo.scoringSettings;
		replay.judgeAlgorithm = playinfo.judgeAlgorithm;
		replay.sevenToNineHranThresholdBPM = playinfo.sevenToNineHranThresholdBPM;
		replay.randomoption = playinfo.randomoption;
		replay.randomoptionseed = playinfo.randomoptionseed;
		replay.randomLuck = playinfo.randomLuck;
		replay.randomLuckPercent = playinfo.randomLuckPercent;
		replay.randomoption2 = playinfo.randomoption2;
		replay.randomoption2seed = playinfo.randomoption2seed;
		replay.doubleoption = playinfo.doubleoption;
		KeyModeConvert.Setting.fromReplay(playinfo, KeyModeConvert.Setting.NONE).writeTo(replay);
		replay.config = displayConfig;
		replay.config2P = config2P;
	}

	/** 副の判定方式の結果を保存し、リザルトに渡す形で返す。 / Saves the results of the secondary rules and returns them for the result screen. */
	List<PlayerResource.AlternateResultScore> saveSecondary(List<SecondaryJudgingGroup.Result> results) {
		var display = new ArrayList<PlayerResource.AlternateResultScore>(results.size());
		for (var result : results) {
			var rule = result.rule();
			var secondary = result.judgment();
			Logger.getGlobal().info(rule.displayName() + " secondary result: " + secondary.outcome());
			try {
				var data = main.getPlayDataAccessor();
				var attempt = secondary.toLocalAttempt(model);
				var score = attempt.toScoreData(model.getMode());
				var eligibility = resource.getScoringEligibility(rule);
				fillMetadata(score, eligibility.assist());
				score.setTrophy(ScoreTrophies.merge(null, eligibility.updateScore()
						&& (secondary.outcome() == SecondaryJudgingGroup.Outcome.FINISHED || secondary.outcome() == SecondaryJudgingGroup.Outcome.FAILED)
						? ScoreTrophies.forAttempt(score) : Set.of()));
				attempt = attempt.withMetadata(score);
				if (secondary.outcome() != SecondaryJudgingGroup.Outcome.ERROR
						&& secondary.outcome() != SecondaryJudgingGroup.Outcome.INPUT_LOST) {
					var previous = rule == SecondaryScoringRule.BEATORAJA ? data.readScoreData(model, resource.getPlayerConfig().getLnmode())
							: data.readRuleBest(rule, attempt.sha256(), attempt.mode());
					score.setRule(rule == SecondaryScoringRule.BEATORAJA
							? BMSPlayerRule.getBMSPlayerRule(resource.getOriginalMode()) : rule.scoreRule());
					display.add(new PlayerResource.AlternateResultScore(rule.id(), rule.displayName(),
							score, previous, secondary.gaugeHistory(), secondary.outcome() == SecondaryJudgingGroup.Outcome.FINISHED));
				}
				if (rule != SecondaryScoringRule.BEATORAJA) data.writeRuleAttempt(rule, attempt, eligibility.updateScore());
			} catch (RuntimeException e) {
				// ここで落ちると、主スコアの保存まで届かない。 / Crashing here would lose the primary score too.
				Logger.getGlobal().warning("Could not save the local " + rule.displayName() + " score: " + e);
			}
		}
		return display;
	}

	private static boolean hasJudgedNotes(ScoreData score) {
		return score != null && score.getJudgeCount(0) + score.getJudgeCount(1)
				+ score.getJudgeCount(2) + score.getJudgeCount(3) > 0;
	}

	private boolean hasIndependentBeatorajaJudgments() {
		return !resource.getPrimaryScoringSelection().isStandard() && resource.getAlternateResultScores().stream()
				.anyMatch(result -> result.ruleId().equals(SecondaryScoringRule.BEATORAJA.id())
						&& result.score() != null && Objects.equals(result.score().getSha256(), model.getSHA256()) && hasJudgedNotes(result.score()));
	}

	private void fillMetadata(ScoreData score, int scoringAssist) {
		score.setPlaytime(playtime);
		score.setOption(playinfo.randomoption + (model.getMode().player == 2
				? playinfo.randomoption2 * 10 + playinfo.doubleoption * 100 : 0));
		score.setSeed((model.getMode().player == 2 ? playinfo.randomoption2seed * 65536 * 256 : 0) + playinfo.randomoptionseed);
		score.setAssist(scoringAssist);
		score.setDeviceType(main.getInputProcessor().getDeviceType());
		score.setSkin(skinName.get());
		if (score.getClear() != ClearType.Failed.id && scoringAssist > 0)
			score.setClear(scoringAssist == 1 ? ClearType.LightAssistEasy.id : ClearType.AssistEasy.id);
	}
}

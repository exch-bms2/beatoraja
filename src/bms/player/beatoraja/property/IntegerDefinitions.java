package bms.player.beatoraja.property;

import bms.player.beatoraja.skin.property.*;
import static bms.player.beatoraja.skin.property.SkinApiCatalog.Kind.*;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.Arrays;
import java.util.Calendar;
import java.util.function.IntFunction;

import bms.model.Mode;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.pattern.Random;
import bms.player.beatoraja.result.MusicResult;
import com.badlogic.gdx.Gdx;

import bms.model.BMSModel;
import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.AbstractResult.TimingDistribution;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.score.GaugeProgress;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.DirectoryBar;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.song.ResourceCheck;
import bms.player.beatoraja.song.ResourceCheckTask;
import bms.player.beatoraja.song.SongData;

public class IntegerDefinitions {
	private static int targetNumber(MainState state, int value) {
		return TargetProperty.isTargetAvailable(state) ? value : Integer.MIN_VALUE;
	}

	/**
	 * BATTLE の 2P のスコア。プレイ中は 2P の現在のスコア、リザルトは 2P の結果。BATTLE でなければ null
	 */
	private static ScoreData battle2PScore(MainState state) {
		if (state instanceof BMSPlayer bp) {
			return bp.isPlayerReady() && bp.getJudgeManager().isBattle() ? bp.getJudgeManager().getScoreData(1) : null;
		}
		if (state instanceof AbstractResult && KeyModeConvert.isBattle(state.resource.getReplayData())) {
			return state.resource.getTargetScoreData();
		}
		return null;
	}

	/**
	 * RANDOM の LUCK と配置の順位。プレイ・リザルトではそのプレイのもの、譜面を再現する決定画面では再現元のもの。
	 * これから引く画面では null
	 */
	static ReplayData randomLuckInformation(MainState state) {
		if (state instanceof BMSPlayer player) {
			return player.getOptionInformation();
		}
		if (state instanceof MusicResult) {
			return state.resource.getReplayData();
		}
		final ReplayData chart = state instanceof MusicDecide ? state.resource.getChartOption() : null;
		return chart != null && chart.randomoptionseed != -1 ? chart : null;
	}

	private static IntegerProperty createBattle2PProperty(java.util.function.ToIntFunction<ScoreData> value) {
		return (state) -> {
			final ScoreData score = battle2PScore(state);
			return score != null ? value.applyAsInt(score) : Integer.MIN_VALUE;
		};
	}

	private static final int ID_LENGTH = 65536;
	private static final IntegerProperty[] vcache = new IntegerProperty[ID_LENGTH];
	private static final IntegerProperty[] icache = new IntegerProperty[ID_LENGTH];
	// The factories have a fixed ID set. Remember misses without adding work to cache hits.
	private static final boolean[] missingValues = new boolean[ID_LENGTH];
	private static final boolean[] missingImages = new boolean[ID_LENGTH];
	
	public static IntegerProperty getIntegerProperty(int optionid) {
		if(optionid < 0 || optionid >= ID_LENGTH) {
			return null;
		}
		if(vcache[optionid] != null) {
			return vcache[optionid];
		}
		if (missingValues[optionid]) return null;
		IntegerProperty result = IntegerPropertyPattern.get(PropertyScope.VALUE, optionid);
		if (result == null) {
			result = ValueType.getProperty(optionid);
		}
		
		vcache[optionid] = result;
		if (result == null) missingValues[optionid] = true;
		return result;
	}
	
	public static IntegerProperty getIntegerProperty(String name) {
		if ("timing_stddev_afterdot".equals(name)) {
			return ValueType.timing_atddev_afterdot.property;
		}
		IntegerProperty property = IntegerPropertyPattern.get(PropertyScope.VALUE, name);
		if (property != null) {
			return property;
		}
		for(ValueType t : ValueType.values()) {
			if(t.name().equals(name)) {
				return t.property;
			}
		}
		Integer id = SkinApiCatalog.id(NUMBER, name);
		return id != null ? getIntegerProperty(id) : null;
	}
	
	/**
	 * Sound / BGA availability of the current chart in percent, or its first
	 * decimal. Unchecked charts and missing details give Integer.MIN_VALUE.
	 */
	private static int resourceRate(MainState state, boolean sound, boolean afterdot) {
		final SongData song = state.resource.getSongdata();
		if (song == null || !song.isResourceChecked()) {
			return Integer.MIN_VALUE;
		}
		int permille = 1000;
		if (sound ? song.hasMissingSound() : song.hasMissingBGA()) {
			final ResourceCheck check = ResourceCheckTask.details(song, state.main.getSongDatabase());
			if (check == null) {
				return Integer.MIN_VALUE;
			}
			permille = sound ? check.getSoundRatePermille() : check.getBgaRatePermille();
		}
		return afterdot ? permille % 10 : permille / 10;
	}

	public enum ValueType {
		
		hispeed_lr2(NUMBER_HISPEED_LR2, createHispeedProperty(true, false)),
        hispeed_lr2_2p(NUMBER_HISPEED_LR2_2P, (state) -> {
            if (state instanceof BMSPlayer bp && bp.isPlayerReady()) return (int)(bp.getLanerender(1).getHispeed() * 100);
            if (state instanceof MusicSelector selector) {
                var pc = selector.getSelectedBarPlayConfig(1);
                return pc != null ? (int)(pc.getHispeed() * 100) : Integer.MIN_VALUE;
            }
            return Integer.MIN_VALUE;
        }),
		notesdisplaytiming(12, (state) -> (state.resource.getPlayerConfig().getJudgetiming())), 
        lanecover_lr2_2p(NUMBER_LANECOVER_LR2_2P, state -> {
            if (state instanceof BMSPlayer bp && bp.isPlayerReady()) return (int)(bp.getLanerender(1).getLanecover() * 1000);
            return Integer.MIN_VALUE;
        }),
        duration2p(NUMBER_DURATION_2P, state -> {
            if (state instanceof BMSPlayer bp && bp.isPlayerReady()) return bp.getLanerender(1).getCurrentDuration();
            if (state instanceof MusicSelector selector) {
                var pc = selector.getSelectedBarPlayConfig(1);
                return pc != null ? pc.getDuration() : Integer.MIN_VALUE;
            }
            return Integer.MIN_VALUE;
        }),
		lanecover1(NUMBER_LANECOVER1, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				return (int) (bp.getLanerender().getLanecover() * 1000);
			}
			return Integer.MIN_VALUE;
		}),
		lift1(NUMBER_LIFT1, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				return (int) (bp.getLanerender().getLiftRegion() * 1000);
			}
			return Integer.MIN_VALUE;
		}),
		hidden1(NUMBER_HIDDEN1, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				return (int) (bp.getLanerender().getHiddenCover() * 1000);
			}
			return Integer.MIN_VALUE;
		}),
		lanecover2(NUMBER_LANECOVER2, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				LaneRenderer laneRenderer = bp.getLanerender(1);
				return (int)((1.0 - laneRenderer.getLiftRegion()) * laneRenderer.getLanecover() * 1000);
			}
			return Integer.MIN_VALUE;
		}),

		playtime_total_hour(17, (state) -> ((int) (state.resource.getPlayerData().getPlaytime() / 3600))),
		playtime_total_minute(18, (state) -> ((int) (state.resource.getPlayerData().getPlaytime() / 60) % 60)),
		playtime_totla_saecond(19, (state) -> ((int) (state.resource.getPlayerData().getPlaytime()) % 60)),

		current_fps(20, (state) -> (Gdx.graphics.getFramesPerSecond())),
		currenttime_year(21, (state) -> (state.main.getCurrnetTime().get(Calendar.YEAR))),
		currenttime_month(22, (state) -> (state.main.getCurrnetTime().get(Calendar.MONTH) + 1)),
		currenttime_day(23, (state) -> (state.main.getCurrnetTime().get(Calendar.DATE))),
		currenttime_hour(24, (state) -> (state.main.getCurrnetTime().get(Calendar.HOUR_OF_DAY))),
		currenttime_minute(25, (state) -> (state.main.getCurrnetTime().get(Calendar.MINUTE))),
		currenttime_saecond(26, (state) -> (state.main.getCurrnetTime().get(Calendar.SECOND))),
		boottime_hour(27, (state) -> ((int) (state.main.getPlayTime() / 3600000))),
		boottime_minute(28, (state) -> ((int) (state.main.getPlayTime() / 60000) % 60)),
		boottime_second(29, (state) -> ((int) (state.main.getPlayTime() / 1000) % 60)),
		
		player_playcount(30, (state) -> ((int)state.resource.getPlayerData().getPlaycount())),
		player_clearcount(31, (state) -> ((int)state.resource.getPlayerData().getClear())),		
		player_failcount(32, (state) -> ((int)state.resource.getPlayerData().getPlaycount() - (int)state.resource.getPlayerData().getClear())),
		player_perfect(33, (state) -> ((int)state.resource.getPlayerData().getJudgeCount(0))),
		player_great(34, (state) -> ((int)state.resource.getPlayerData().getJudgeCount(1))),
		player_good(35, (state) -> ((int)state.resource.getPlayerData().getJudgeCount(2))),
		player_bad(36, (state) -> ((int)state.resource.getPlayerData().getJudgeCount(3))),
		player_poor(37, (state) -> ((int)state.resource.getPlayerData().getJudgeCount(4))),
		player_notes(333, (state) -> {
			final PlayerData pd = state.resource.getPlayerData();
			return (int) (pd.getJudgeCount(0) + pd.getJudgeCount(1) + pd.getJudgeCount(2) + pd.getJudgeCount(3));
		}),

		equalizer0(50, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(0))),
		equalizer1(51, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(1))),
		equalizer2(52, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(2))),
		equalizer3(53, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(3))),
		equalizer4(54, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(4))),
		equalizer5(55, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(5))),
		equalizer6(56, (state) -> Math.round(state.resource.getConfig().getAudioConfig().getEqualizerGain(6))),
		volume_system(57, (state) -> ((int)(state.resource.getConfig().getAudioConfig().getSystemvolume() * 100))),
		volume_key(58, (state) -> ((int)(state.resource.getConfig().getAudioConfig().getKeyvolume() * 100))),
		volume_background(59, (state) -> ((int)(state.resource.getConfig().getAudioConfig().getBgvolume() * 100))),
		/** LR2互換: FX#0 - FX#2 のパラメータ(0 - 100) */
		effect0_param0(60, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(0, 0)),
		effect0_param1(61, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(0, 1)),
		effect1_param0(62, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(1, 0)),
		effect1_param1(63, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(1, 1)),
		effect2_param0(64, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(2, 0)),
		effect2_param1(65, (state) -> state.resource.getConfig().getAudioConfig().getEffectParam(2, 1)),

		score(NUMBER_SCORE, createScoreProperty()),
		maxscore(NUMBER_MAXSCORE, (state) -> {
			var info = state instanceof MusicSelector selector ? selector.getSelectedScoringInfo() : null;
			if (info != null) return info.maximumScore();
			var score = state.getScoreDataProperty().getScoreData();
			if (score != null) return score.getRuleMaxScore();
			return 0;
		}),
		totalnotes(NUMBER_TOTALNOTES, createTotalNotesProperty()),
		maxcombo(NUMBER_MAXCOMBO, createMaxComboProperty()),
		misscount(NUMBER_MISSCOUNT, createMissCountProperty()),
		playcount(77, (state) -> {
			if (state instanceof MusicSelector) {
				final ScoreData score = ((MusicSelector)state).getScoreDataProperty().getScoreData();
				return score != null ? score.getPlaycount() : Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		clearcount(78, (state) -> {
			if (state instanceof MusicSelector) {
				final ScoreData score = ((MusicSelector)state).getScoreDataProperty().getScoreData();
				return score != null ? score.getClearcount() : Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		failcount(79, (state) -> {
			if (state instanceof MusicSelector) {
				final ScoreData score = ((MusicSelector)state).getScoreDataProperty().getScoreData();
				return score != null ? score.getPlaycount() - score.getClearcount() : Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		playlevel(NUMBER_PLAYLEVEL, createPlayLevelProperty()),
		folder_level_beginner(NUMBER_FOLDER_BEGINNER, createPlayLevelProperty()),
		folder_level_normal(NUMBER_FOLDER_NORMAL, createPlayLevelProperty()),
		folder_level_hyper(NUMBER_FOLDER_HYPER, createPlayLevelProperty()),
		folder_level_another(NUMBER_FOLDER_ANOTHER, createPlayLevelProperty()),
		folder_level_insane(NUMBER_FOLDER_INSANE, createPlayLevelProperty()),

		maxbpm(90, (state) -> (state.resource.getSongdata() != null
				? state.resource.getSongdata().getMaxbpm()
				: Integer.MIN_VALUE)),
		minbpm(91, (state) -> (state.resource.getSongdata() != null
				? state.resource.getSongdata().getMinbpm()
				: Integer.MIN_VALUE)),
		mainbpm(92, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (int) (song.getInformation().getMainbpm());
			}
			return Integer.MIN_VALUE;
		}),
		point(NUMBER_POINT, (state) -> (state.getScoreDataProperty().getNowScore())),
		score2(NUMBER_SCORE2, createScoreProperty()),
		score_rate(NUMBER_SCORE_RATE, (state) -> (state.getScoreDataProperty().getScoreData() != null
				? state.getScoreDataProperty().getNowRateInt()
				: Integer.MIN_VALUE)),
		score_rate_afterdot(NUMBER_SCORE_RATE_AFTERDOT, (state) -> (state.getScoreDataProperty().getScoreData() != null
				? state.getScoreDataProperty().getNowRateAfterDot()
				: Integer.MIN_VALUE)),
		maxcombo2(NUMBER_MAXCOMBO2, createMaxComboProperty()),
		totalnotes2(NUMBER_TOTALNOTES2, createTotalNotesProperty()),
		groovegauge(NUMBER_GROOVEGAUGE, createGrooveGaugeProperty()),
		groovegauge_afterdot(NUMBER_GROOVEGAUGE_AFTERDOT, createGrooveGaugeAfterDotProperty()),
		diff_exscore(NUMBER_DIFF_EXSCORE, createDiffRivalScoreProperty()),
		total_rate(NUMBER_TOTAL_RATE, createTotalRateProperty()),
		total_rate_afterdot(NUMBER_TOTAL_RATE_AFTERDOT, createTotalRateAfterDotProperty()),
		target_score(NUMBER_TARGET_SCORE, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalScore())),
		target_score_rate(NUMBER_TARGET_SCORE_RATE, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateInt())),
		target_score_rate_afterdot(NUMBER_TARGET_SCORE_RATE_AFTERDOT, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateAfterDot())),
		diff_exscore2(NUMBER_DIFF_EXSCORE2, createDiffRivalScoreProperty()),
		target_total_rate(NUMBER_TARGET_TOTAL_RATE, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateInt())),
		target_total_rate_afterdot(NUMBER_TARGET_TOTAL_RATE_AFTERDOT, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateAfterDot())),
		point_2p(NUMBER_2P_POINT, createBattle2PProperty(ScoreDataProperty::computePoint)),
		combo_2p(NUMBER_2P_COMBO, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady() && bp.getJudgeManager().isBattle()) {
				return bp.getJudgeManager().getCombo(1);
			}
			return Integer.MIN_VALUE;
		}),
		maxcombo_2p(NUMBER_2P_MAXCOMBO, createBattle2PProperty(ScoreData::getCombo)),
		totalnotes_2p(NUMBER_2P_TOTALNOTES, createBattle2PProperty(ScoreData::getNotes)),
		groovegauge_2p(NUMBER_2P_GROOVEGAUGE, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady() && bp.getJudgeManager().isBattle()) {
				return (int) bp.getGauge(1).getValue();
			}
			if (state instanceof AbstractResult && state.resource.getBattleGrooveGauge() != null) {
				return (int) state.resource.getBattleGrooveGauge().getValue();
			}
			return Integer.MIN_VALUE;
		}),
		perfect_2p(NUMBER_2P_PERFECT, createBattle2PProperty(score -> score.getJudgeCount(0))),
		great_2p(NUMBER_2P_GREAT, createBattle2PProperty(score -> score.getJudgeCount(1))),
		good_2p(NUMBER_2P_GOOD, createBattle2PProperty(score -> score.getJudgeCount(2))),
		bad_2p(NUMBER_2P_BAD, createBattle2PProperty(score -> score.getJudgeCount(3))),
		poor_2p(NUMBER_2P_POOR, createBattle2PProperty(score -> score.getJudgeCount(4))),
		highscore(NUMBER_HIGHSCORE, createHighScoreProperty()),
		target_score2(NUMBER_TARGET_SCORE2, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalScore())),
		diff_highscore(NUMBER_DIFF_HIGHSCORE, createDiffHighScoreProperty()),
		diff_targetscore(NUMBER_DIFF_TARGETSCORE, createDiffRivalScoreProperty()),
		diff_nextrank(NUMBER_DIFF_NEXTRANK, (state) -> (state.getScoreDataProperty().getNextRank())),
		score_rate2(NUMBER_SCORE_RATE2, createTotalRateProperty()),
		score_rate_afterdot2(NUMBER_SCORE_RATE_AFTERDOT2, createTotalRateAfterDotProperty()),
		target_score_rate2(NUMBER_TARGET_SCORE_RATE2, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateInt())),
		target_score_rate_afterdot2(NUMBER_TARGET_SCORE_RATE_AFTERDOT2, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalRateAfterDot())),
		nowbpm(160, (state) -> (state instanceof BMSPlayer player && player.isPlayerReady() ? (int)player.getLanerender().getNowBPM() : Integer.MIN_VALUE)),
		playtime_minute(161, (state) -> ((int) (((int) (state.timer.isTimerOn(TIMER_PLAY) ? state.timer.getNowTime(TIMER_PLAY) : 0)) / 60000))),
		playtime_second(162, (state) -> ((((int) (state.timer.isTimerOn(TIMER_PLAY) ? state.timer.getNowTime(TIMER_PLAY) : 0)) / 1000) % 60)),
		timeleft_minute(163, (state) -> {
			if (state instanceof BMSPlayer) {
				return (int) (Math.max((((BMSPlayer) state).getPlaytime()
						- (int) (state.timer.isTimerOn(TIMER_PLAY) ? state.timer.getNowTime(TIMER_PLAY) : 0) + 1000),
						0) / 60000);
			}
			return Integer.MIN_VALUE;
		}),
		timeleft_second(164, (state) -> {
			if (state instanceof BMSPlayer) {
				return (Math.max((((BMSPlayer) state).getPlaytime()
						- (int) (state.timer.isTimerOn(TIMER_PLAY) ? state.timer.getNowTime(TIMER_PLAY) : 0) + 1000),
						0) / 1000) % 60;
			}
			return Integer.MIN_VALUE;
		}),

		loading_progress(165, (state) -> {
			final BMSResource resource = state.resource.getBMSResource();
			return (int) ((resource.isBGAOn()
					? (resource.getBGAProcessor().getProgress() + resource.getAudioDriver().getProgress()) / 2
					: resource.getAudioDriver().getProgress()) * 100);
		}),
		highscore2(NUMBER_HIGHSCORE2, createHighScoreProperty()),
		score3(NUMBER_SCORE3, createScoreProperty()),
		diff_highscore2(NUMBER_DIFF_HIGHSCORE2, createDiffHighScoreProperty()),
		target_maxcombo(NUMBER_TARGET_MAXCOMBO, createTargetMaxComboProperty()),
		maxcombo3(NUMBER_MAXCOMBO3, createMaxComboProperty()),
		diff_maxcombo(NUMBER_DIFF_MAXCOMBO, createDiffMaxComboProperty()),
		target_misscount(NUMBER_TARGET_MISSCOUNT, createTargetMissCountProperty()),
		misscount2(NUMBER_MISSCOUNT2, createMissCountProperty()),
		diff_misscount(NUMBER_DIFF_MISSCOUNT, createDiffMissCountProperty()),
		ir_rank(179, (state) -> {
			if (state instanceof MusicSelector) {
				final RankingData irc = ((MusicSelector) state).getCurrentRankingData();
				return irc != null && irc.getState() == RankingData.FINISH ? irc.getRank() : Integer.MIN_VALUE;
			}
			if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getState() != AbstractResult.STATE_OFFLINE
						? ((AbstractResult) state).getIRRank()
						: Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		ir_totalplayer(NUMBER_IR_TOTALPLAYER, createIRTotalPlayerProperty()),
		ir_prevrank(182, (state) -> {
			if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getState() != AbstractResult.STATE_OFFLINE
						? ((AbstractResult) state).getOldIRRank()
						: Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		best_rate(NUMBER_BEST_RATE, (state) -> (state.getScoreDataProperty().getBestRateInt())),
		best_rate_afterdot(NUMBER_BEST_RATE_AFTERDOT, (state) -> (state.getScoreDataProperty().getBestRateAfterDot())),
		ir_totalplayer2(NUMBER_IR_TOTALPLAYER2, createIRTotalPlayerProperty()),
		ir_update_waiting(220, (state) -> {
			if (state instanceof MusicSelector) {
				final long dtime = ((MusicSelector) state).getCurrentRankingDuration();
				if(dtime == -1) {
					return Integer.MIN_VALUE;						
				}
				final long time = state.timer.getTimer(TIMER_SONGBAR_CHANGE) + dtime  - state.timer.getNowTime();
				return (int) (time > 0 ? time / 1000 + 1 : Integer.MIN_VALUE);
			}
			return Integer.MIN_VALUE;
		}),
		ir_totalclear(226, createIRTotalClearCountProperty(new int[]{2,3,4,5,6,7,8,9,10})),
		ir_totalclearrate(227, createIRTotalClearRateProperty(new int[]{2,3,4,5,6,7,8,9,10}, false)),
		ir_totalclearrate_afterdot(241, createIRTotalClearRateProperty(new int[]{2,3,4,5,6,7,8,9,10}, true)),
		ir_totalfullcombo(228,createIRTotalClearCountProperty(new int[]{8,9,10})),
		ir_totalfullcomborate(229,createIRTotalClearRateProperty(new int[]{8,9,10}, false)),
		ir_totalfullcomborate_afterdot(242,createIRTotalClearRateProperty(new int[]{8,9,10}, true)),		

		lastplay_timestamp(243, createLastPlayTimestampProperty()),
		lastplay_year(244, createLastPlayDateProperty(Calendar.YEAR)),
		lastplay_month(245, createLastPlayDateProperty(Calendar.MONTH)),
		lastplay_day(246, createLastPlayDateProperty(Calendar.DATE)),
		lastplay_hour(247, createLastPlayDateProperty(Calendar.HOUR_OF_DAY)),
		lastplay_minute(248, createLastPlayDateProperty(Calendar.MINUTE)),
		lastplay_second(249, createLastPlayDateProperty(Calendar.SECOND)),
		rival_score(NUMBER_RIVAL_SCORE, (state) -> targetNumber(state, state.getScoreDataProperty().getRivalScore())),
		folder_totalsongs(NUMBER_FOLDER_TOTALSONGS, new FolderTotalClearCountProperty(new int[]{0,1,2,3,4,5,6,7,8,9,10})),
		hispeed(NUMBER_HISPEED, createHispeedProperty(false, false)),
		hispeed_afterdot(NUMBER_HISPEED_AFTERDOT, createHispeedProperty(false, true)),
		duration(312, (state) -> {
			if (state instanceof MusicSelector selector) {
				final PlayConfig pc = selector.getSelectedBarPlayConfig();
				return pc != null ? pc.getDuration() : Integer.MIN_VALUE;
			} else if (state instanceof BMSPlayer player && player.isPlayerReady()) {
				return player.getLanerender().getCurrentDuration();
			} else if (state.resource.getSongdata() != null) {
				SongData song = state.resource.getSongdata();
				PlayConfig pc = state.resource.getPlayerConfig().getPlayConfig(song.getMode()).getPlayconfig();
				return pc.getDuration();
			}
			return Integer.MIN_VALUE;
		}),
		duration_green(313, (state) -> {
			if (state instanceof MusicSelector selector) {
				final PlayConfig pc = selector.getSelectedBarPlayConfig();
				return pc != null ? pc.getDuration() * 3 / 5 : Integer.MIN_VALUE;
			} else if (state instanceof BMSPlayer player && player.isPlayerReady()) {
				return player.getLanerender().getCurrentDuration() * 3 / 5;
			} else if (state.main.getPlayerResource().getSongdata() != null) {
				SongData song = state.resource.getSongdata();
				PlayConfig pc = state.resource.getPlayerConfig().getPlayConfig(song.getMode()).getPlayconfig();
				return pc.getDuration() * 3 / 5;
			}
			return Integer.MIN_VALUE;
		}),

		chart_totalnote_n(350, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return song.getInformation().getN();
			}
			return Integer.MIN_VALUE;
		}),
		chart_totalnote_ln(351, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return song.getInformation().getLn();
			}
			return Integer.MIN_VALUE;
		}),
		chart_totalnote_s(352, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return song.getInformation().getS();
			}
			return Integer.MIN_VALUE;
		}),
		chart_totalnote_ls(353, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return song.getInformation().getLs();
			}
			return Integer.MIN_VALUE;
		}),
		chart_averagedensity(364, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (int) song.getInformation().getDensity();
			}
			return Integer.MIN_VALUE;
		}),
		chart_averagedensity_afterdot(365, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return ((int) (song.getInformation().getDensity() * 100)) % 100;
			}
			return Integer.MIN_VALUE;
		}),
		chart_enddensity(362, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (int) song.getInformation().getEnddensity();
			}
			return Integer.MIN_VALUE;
		}),
		chart_enddensity_peak(363, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return ((int) (song.getInformation().getEnddensity() * 100)) % 100;
			}
			return Integer.MIN_VALUE;
		}),
		chart_peakdensity(360, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (int) song.getInformation().getPeakdensity();
			}
			return Integer.MIN_VALUE;
		}),
		chart_peakdensity_afterdot(361, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return ((int) (song.getInformation().getPeakdensity() * 100)) % 100;
			}
			return Integer.MIN_VALUE;
		}),
		chart_resource_soundrate(NUMBER_RESOURCE_SOUND_RATE, state -> resourceRate(state, true, false)),
		chart_resource_soundrate_afterdot(NUMBER_RESOURCE_SOUND_RATE_AFTERDOT, state -> resourceRate(state, true, true)),
		chart_resource_bgarate(NUMBER_RESOURCE_BGA_RATE, state -> resourceRate(state, false, false)),
		chart_resource_bgarate_afterdot(NUMBER_RESOURCE_BGA_RATE_AFTERDOT, state -> resourceRate(state, false, true)),
		random_luck_percent(NUMBER_RANDOM_LUCK_PERCENT, state -> {
			final ReplayData info = randomLuckInformation(state);
			return info != null && info.randomLuckPercent > 0 ? info.randomLuckPercent : Integer.MIN_VALUE;
		}),
		chart_resource_missingfiles(NUMBER_RESOURCE_MISSING_FILES, state -> {
			final SongData song = state.resource.getSongdata();
			if (song == null || !song.isResourceChecked()) {
				return Integer.MIN_VALUE;
			}
			if ((song.getContent() & SongData.CONTENT_MISSING_RESOURCE) == 0) {
				return 0;
			}
			final ResourceCheck check = ResourceCheckTask.details(song, state.main.getSongDatabase());
			return check != null ? (int) check.getMissing().stream()
					.filter(m -> m.type() == ResourceCheck.Type.WAV || m.type() == ResourceCheck.Type.BMP).count()
					: Integer.MIN_VALUE;
		}),
		chart_totalgauge(368, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (int) song.getInformation().getTotal();
			}
			return Integer.MIN_VALUE;
		}), 
		clear(NUMBER_CLEAR, (state) -> {
			if (state instanceof AbstractResult) {
				final ScoreData score = ((AbstractResult) state).getDisplayScore();
				return score != null ? score.getClear() : Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		target_clear(NUMBER_TARGET_CLEAR, (state) -> {
			if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getDisplayOldScore().getClear();
			}
			return Integer.MIN_VALUE;
		}),

		duration_average(372, (state) -> {
			if (state instanceof AbstractResult) {
				long duration = ((AbstractResult) state).getAverageDuration();
				return duration == Long.MAX_VALUE ? Integer.MIN_VALUE : (int) (duration / 1000);
			}
			return Integer.MIN_VALUE;
		}),
		duration_average_afterdot(373, (state) -> {
			if (state instanceof AbstractResult) {
				long duration = ((AbstractResult) state).getAverageDuration();
				return duration == Long.MAX_VALUE ? Integer.MIN_VALUE : (int) ((duration / 10) % 100);
			}
			return Integer.MIN_VALUE;
		}),
		timing_average(374, state -> (state instanceof AbstractResult result ? (int) result.getTimingDistribution().getAverage() : Integer.MIN_VALUE)),
		timing_average_afterdot(375, (state) -> {
			if (state instanceof AbstractResult) {
				TimingDistribution timingDistribution = ((AbstractResult) state).getTimingDistribution();
				if (timingDistribution.getAverage() >= 0.0) {
					return (int) (timingDistribution.getAverage() * 100) % 100;
				} else {
					return (int) ( -1 * ((Math.abs(timingDistribution.getAverage()) * 100) % 100));
				}
			}
			return Integer.MIN_VALUE;
		}),
		timing_stddev(376, (state) -> (state instanceof AbstractResult result ? (int) result.getTimingDistribution().getStdDev() :  Integer.MIN_VALUE)),
		timing_atddev_afterdot(377, (state) -> {
			if (state instanceof AbstractResult) {
				return (int) (((AbstractResult) state).getTimingDistribution().getStdDev() * 100) % 100;
			}
			return Integer.MIN_VALUE;
		}),

		judgerank(400, (state) -> (state.resource.getSongdata() != null
				? state.resource.getSongdata().getJudge() : Integer.MIN_VALUE)),
		miss(NUMBER_MISS, (state) -> (state.getJudgeCount(5, true) + state.getJudgeCount(5, false))),
		early_miss(NUMBER_EARLY_MISS, (state) -> (state.getJudgeCount(5, true))),
		late_miss(NUMBER_LATE_MISS, (state) -> (state.getJudgeCount(5, false))),
		totalearly(NUMBER_TOTALEARLY, (state) -> {
			int ecount = 0;
			for (int i = 1; i < 6; i++) {
				ecount += state.getJudgeCount(i, true);
			}
			return ecount;
		}),
		totallate(NUMBER_TOTALLATE, (state) -> {
			int ecount = 0;
			for (int i = 1; i < 6; i++) {
				ecount += state.getJudgeCount(i, false);
			}
			return ecount;
		}),
		combobreak(NUMBER_COMBOBREAK, (state) -> (state.getJudgeCount(3, true) + state.getJudgeCount(3, false)
				+ state.getJudgeCount(4, true) + state.getJudgeCount(4, false))),
		poor_plus_miss(NUMBER_POOR_PLUS_MISS, (state) -> (state.getJudgeCount(4, true) + state.getJudgeCount(4, false)
				+ state.getJudgeCount(5, true) + state.getJudgeCount(5, false))),
		bad_plus_poor_plus_miss(NUMBER_BAD_PLUS_POOR_PLUS_MISS, (state) -> (state.getJudgeCount(3, true) + state.getJudgeCount(3, false)
				+ state.getJudgeCount(4, true) + state.getJudgeCount(4, false) + state.getJudgeCount(5, true)
				+ state.getJudgeCount(5, false))),

		judge_duration1(525, createJudgeduration(0)),
		judge_duration2(526, createJudgeduration(1)),
		judge_duration3(527, createJudgeduration(2)),
		judge_duration_k1(VALUE_JUDGE_1P_KEYS_DURATION, createSplitJudgeDuration(0, false)),
		judge_duration_k2(VALUE_JUDGE_2P_KEYS_DURATION, createSplitJudgeDuration(1, false)),
		judge_duration_k3(VALUE_JUDGE_3P_KEYS_DURATION, createSplitJudgeDuration(2, false)),
		judge_duration_s1(VALUE_JUDGE_1P_SCRATCH_DURATION, createSplitJudgeDuration(0, true)),
		judge_duration_s2(VALUE_JUDGE_2P_SCRATCH_DURATION, createSplitJudgeDuration(1, true)),
		judge_duration_s3(VALUE_JUDGE_3P_SCRATCH_DURATION, createSplitJudgeDuration(2, true)),

		chartlength_minute(1163, (state) -> (state.resource.getSongdata() != null
			? (state.resource.getSongdata().getLength() / 60000) % 60
					: Integer.MIN_VALUE)),
		chartlength_second(1164, (state) -> (state.resource.getSongdata() != null
			? (state.resource.getSongdata().getLength() / 1000) % 60
					: Integer.MIN_VALUE)),
		next_clear(NUMBER_NEXT_CLEAR, NextClearResolver.number(next -> next.clear().id)),
		next_clear_value(NUMBER_NEXT_CLEAR_VALUE, NextClearResolver.number(next -> next.value() != null ? next.value().intValue() : null)),
		next_clear_rest(NUMBER_NEXT_CLEAR_REST, NextClearResolver.number(NextClear::rest)),
		next_clear_rate(NUMBER_NEXT_CLEAR_RATE, NextClearResolver.number(NextClear::percent)),
		reached_notes_hard(NUMBER_REACHED_NOTES_HARD, NextClearResolver.progress(GaugeProgress::hard)),
		reached_notes_exhard(NUMBER_REACHED_NOTES_EXHARD, NextClearResolver.progress(GaugeProgress::exhard)),

		;
		
		/**
		 * property ID
		 */
		private final int id;
		/**
		 * StringProperty
		 */
		private final IntegerProperty property;
		
		private ValueType(int id, IntegerProperty property) {
			this.id = id;
			this.property = property;
		}

		private static IntegerProperty getProperty(int id) {
			if (id >= NUMBER_DURATION_LANECOVER_ON && id <= NUMBER_MAXBPM_DURATION_GREEN_LANECOVER_OFF) {
				return createDurationLanecoverProperty(id);
			}
			if (id >= NUMBER_PERFECT2 && id <= NUMBER_POOR2) {
				final int index = id - NUMBER_PERFECT2;
				return (state) -> (state.getScoreDataProperty().getScoreData() != null ?
						state.getScoreDataProperty().getScoreData().getJudgeCount(index) : Integer.MIN_VALUE);
			}
			if (id >= NUMBER_PERFECT_RATE && id <= NUMBER_POOR_RATE) {
				final int index = id - NUMBER_PERFECT_RATE;
				return (state) -> {
					final ScoreData score = state.getScoreDataProperty().getScoreData();
					return score != null && score.getNotes() > 0 ? score.getJudgeCount(index) * 100 / score.getNotes() : Integer.MIN_VALUE;
				};
			}
			if (id >= NUMBER_PERFECT && id <= NUMBER_POOR) {
				final int index = id - NUMBER_PERFECT;
				return (state) -> (state.getJudgeCount(index, true) + state.getJudgeCount(index, false));
			}
			if (id >= NUMBER_EARLY_PERFECT && id <= NUMBER_LATE_POOR) {
				final int index = (id - NUMBER_EARLY_PERFECT) / 2;
				final boolean early = (id - NUMBER_EARLY_PERFECT) % 2 == 0;
				return (state) -> (state.getJudgeCount(index, early));
			}
			if (id >= NUMBER_RIVAL_PERFECT && id <= NUMBER_RIVAL_POOR) {
				final int index = id - NUMBER_RIVAL_PERFECT;
				return (state) -> {
					final ScoreData rival = ScoreDataPropertyResolver.getRivalScore(state);
					return rival != null ? rival.getJudgeCount(index) : Integer.MIN_VALUE;
				};
			}
			if (id >= NUMBER_RIVAL_PERFECT_RATE && id <= NUMBER_RIVAL_POOR_RATE) {
				final int index = id - NUMBER_RIVAL_PERFECT_RATE;
				return (state) -> {
					final ScoreData rival = ScoreDataPropertyResolver.getRivalScore(state);
					return rival != null && rival.getNotes() > 0 ? rival.getJudgeCount(index) * 100 / rival.getNotes() : Integer.MIN_VALUE;
				};
			}
			for(ValueType t : ValueType.values()) {
				if(t.id == id) {
					return t.property;
				}
			}
			return null;
		}

		private static IntegerProperty createDurationLanecoverProperty(int id) {
			final boolean green = (id - NUMBER_DURATION_LANECOVER_ON) % 2 == 1;
			final boolean cover = (id - NUMBER_DURATION_LANECOVER_ON) % 4 < 2;
			final int mode = (id - NUMBER_DURATION_LANECOVER_ON) / 4;
			return (state) -> {
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					final LaneRenderer lanerender = bp.getLanerender();
					double bpm = switch (mode) {
						case 0 -> lanerender.getNowBPM();
						case 1 -> lanerender.getMainBPM();
						case 2 -> lanerender.getMinBPM();
						case 3 -> lanerender.getMaxBPM();
						default -> 0;
					};
					return (int) Math.round((240000 / bpm / lanerender.getHispeed())
							* (cover ? 1 - lanerender.getLanecover() : 1) * (green ? 0.6 : 1));
				}
				return 0;
			};
		}

		private static IntegerProperty createTotalNotesProperty() {
			return (state) -> {
				if (state instanceof MusicResult result) return result.getTotalNotes();
				if (state instanceof BMSPlayer player && player.isPlayerReady()) return player.getJudgeManager().getScoreData().getNotes();
				if (state instanceof MusicSelector selector && selector.getSelectedScoringInfo() != null)
					return selector.getSelectedScoringInfo().notes();
				if (state instanceof MusicSelector && state.getScoreDataProperty().getScoreData() != null)
					return state.getScoreDataProperty().getScoreData().getNotes();
				if(state instanceof CourseResult) {
					int notes = 0;
					final var models = state.resource.getCourseBMSModels();
					if (models == null) return Integer.MIN_VALUE;
					for (BMSModel model : models) {
						if (model == null) return Integer.MIN_VALUE;
						notes += model.getTotalNotes();
					}
					return notes;
				}
				if (state.resource.getSongdata() != null) return state.resource.getSongdata().getNotes();
				final var course = state.resource.getCourseData();
				if (course == null) return Integer.MIN_VALUE;
				int notes = 0;
				for (SongData song : course.getSong()) {
					if (song == null) return Integer.MIN_VALUE;
					notes += song.getNotes();
				}
				return notes;
			};
		}

		private static IntegerProperty createPlayLevelProperty() {
			return (state) -> (state.resource.getSongdata() != null
					? state.resource.getSongdata().getLevel()
					: Integer.MIN_VALUE);
		}

		private static IntegerProperty createHispeedProperty(boolean lr2, boolean afterdot) {
			return (state) -> {
				final PlayConfig pc = PlayConfigPropertyResolver.getForHispeed(state);
				if (pc == null) return Integer.MIN_VALUE;
				final float hispeed = pc.getHispeed();
				if (lr2) {
					return (int) (hispeed * 100);
				}
				return afterdot ? (int) (hispeed * 100) % 100 : (int) hispeed;
			};
		}

		private static IntegerProperty createScoreProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayScore();
					return score != null ? score.getRuleScore() : Integer.MIN_VALUE;
				}
				return state.getScoreDataProperty().getScoreData() != null
						? state.getScoreDataProperty().getNowEXScore()
						: Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createHighScoreProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					return ((AbstractResult) state).getDisplayOldScore().getRuleScore();
				}
				return state.getScoreDataProperty().getBestScore();
			};
		}

		private static IntegerProperty createMaxComboProperty() {
			return (state) -> {
				if (state instanceof MusicSelector) {
					final ScoreData score = ((MusicSelector)state).getScoreDataProperty().getScoreData();
					return score != null ? score.getCombo() : Integer.MIN_VALUE;
				}
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					return bp.getJudgeManager().getScoreData().getCombo();
				}
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayScore();
					return score != null ? score.getCombo() : Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createMissCountProperty() {
			return (state) -> {
				if (state instanceof MusicSelector) {
					final ScoreData score = ((MusicSelector)state).getScoreDataProperty().getScoreData();
					return score != null ? score.getMinbp() : Integer.MIN_VALUE;
				}
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayScore();
					return score != null ? score.getMinbp() : Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createGrooveGaugeProperty() {
			return (state) -> {
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					return (int) (bp.getGauge().getValue());
				}
				if (state instanceof AbstractResult result) {
					return (int) result.getDisplayGaugeValue();
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createGrooveGaugeAfterDotProperty() {
			return (state) -> {
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					final AbstractGrooveGauge gauge = bp.getGauge();
					return gauge.getValue() > 0 && gauge.getValue() < 0.1 ? 1 : ((int) (gauge.getValue() * 10)) % 10;
				}
				if (state instanceof AbstractResult result) {
					float value = result.getDisplayGaugeValue() * 10;
					if (value > 0 && value < 1)
						value = 1;
					return ((int) value) % 10;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createTotalRateProperty() {
			return (state) -> (state.getScoreDataProperty().getScoreData() != null
					? state.getScoreDataProperty().getRateInt()
					: Integer.MIN_VALUE);
		}

		private static IntegerProperty createTotalRateAfterDotProperty() {
			return (state) -> (state.getScoreDataProperty().getScoreData() != null
					? state.getScoreDataProperty().getRateAfterDot()
					: Integer.MIN_VALUE);
		}

		private static IntegerProperty createDiffHighScoreProperty() {
			return (state) -> (state.getScoreDataProperty().getNowEXScore()
					- state.getScoreDataProperty().getNowBestScore());
		}

		private static IntegerProperty createDiffRivalScoreProperty() {
			return (state) -> targetNumber(state, state.getScoreDataProperty().getNowEXScore()
					- state.getScoreDataProperty().getNowRivalScore());
		}

		private static IntegerProperty createTargetMissCountProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayOldScore();
					return score.getMinbp() != Integer.MAX_VALUE ? score.getMinbp() : Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createDiffMissCountProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayOldScore();
					final ScoreData current = ((AbstractResult) state).getDisplayScore();
					return current != null && score != null && score.getMinbp() != Integer.MAX_VALUE
							? current.getMinbp() - score.getMinbp()
							: Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createTargetMaxComboProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayOldScore();
					return score.getCombo() > 0 ? score.getCombo() : Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createDiffMaxComboProperty() {
			return (state) -> {
				if (state instanceof AbstractResult) {
					final ScoreData score = ((AbstractResult) state).getDisplayOldScore();
					final ScoreData current = ((AbstractResult) state).getDisplayScore();
					return current != null && score != null && score.getCombo() > 0 ? current.getCombo() - score.getCombo()
							: Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createIRTotalPlayerProperty() {
			return (state) -> {
				if (state instanceof MusicSelector) {
					final RankingData irc = ((MusicSelector) state).getCurrentRankingData();
					return irc != null && irc.getState() == RankingData.FINISH ? irc.getTotalPlayer() : Integer.MIN_VALUE;
				}
				if (state instanceof AbstractResult) {
					return ((AbstractResult) state).getState() != AbstractResult.STATE_OFFLINE
							? ((AbstractResult) state).getIRTotalPlayer()
							: Integer.MIN_VALUE;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createLastPlayTimestampProperty() {
			return (state) -> {
				ScoreData score = getCurrentScoreData(state);
				long date = score != null ? score.getDate() : 0;
				return date > 0 && date <= Integer.MAX_VALUE ? (int) date : Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createLastPlayDateProperty(int field) {
			return (state) -> {
				ScoreData score = getCurrentScoreData(state);
				long date = score != null ? score.getDate() : 0;
				if (date <= 0) {
					return Integer.MIN_VALUE;
				}
				Calendar calendar = Calendar.getInstance();
				calendar.setTimeInMillis(date * 1000L);
				int value = calendar.get(field);
				return field == Calendar.MONTH ? value + 1 : value;
			};
		}

		private static ScoreData getCurrentScoreData(MainState state) {
			if (state instanceof MusicSelector selector) {
				Bar selected = selector.getBarManager().getSelected();
				return selected != null ? selected.getScore() : null;
			}
			return state.getScoreDataProperty().getScoreData();
		}

		private static IntegerProperty createFolderClearCountProperty(final int clearType) {
			return (state) -> {
				if (state instanceof MusicSelector) {
					final Bar selected = ((MusicSelector)state).getBarManager().getSelected();
					if (selected instanceof DirectoryBar) {
						return ((DirectoryBar) selected).getLamps()[clearType];
					}
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createIRClearCountProperty(final int clearType) {
			return (state) -> {
				RankingData irc = null;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
				} else if(state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
				}
				return irc != null && irc.getState() == RankingData.FINISH ? irc.getClearCount(clearType) : Integer.MIN_VALUE;
			};
		}
		
		private static IntegerProperty createIRClearRateProperty(int clearType, boolean afterdot) {
			return (state) -> {
				RankingData irc = null;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
				} else if(state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
				}
				return irc != null && irc.getState() == RankingData.FINISH && irc.getTotalPlayer() > 0 ?
						(afterdot ? (irc.getClearCount(clearType) * 1000 / irc.getTotalPlayer()) % 10 : irc.getClearCount(clearType) * 100 / irc.getTotalPlayer()) : Integer.MIN_VALUE;
			};
		}
		
		private static IntegerProperty createIRTotalClearCountProperty(int[] clearType) {
			return (state) -> {
				RankingData irc = null;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
				} else if(state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
				}

				if(irc != null && irc.getState() == RankingData.FINISH) {
					int count = 0;
					for(int c : clearType) {
						count += irc.getClearCount(c);
					}
					return count;
				}
				return Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createIRTotalClearRateProperty (int[] clearType, boolean afterdot) {
			return (state) -> {
				RankingData irc = null;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
				} else if(state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
				}
				if(irc != null && irc.getState() == RankingData.FINISH && irc.getTotalPlayer() > 0) {
					int count = 0;
					for(int c : clearType) {
						count += irc.getClearCount(c);
					}
					return (afterdot ? (count * 1000 / irc.getTotalPlayer()) % 10 : count * 100 / irc.getTotalPlayer());
				}
				return Integer.MIN_VALUE;
			};
		}
		
		private static IntegerProperty createRankingexscore(int index) {
			return (state) -> {
				RankingData irc = null;
				int rankingOffset = 0;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
					rankingOffset = ((MusicSelector) state).getRankingOffset();
				}
				if (state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
					rankingOffset = ((AbstractResult) state).getRankingOffset();
				}
				IRScoreData score = irc != null ? irc.getScore(index + rankingOffset) : null;
				return score != null ? score.getExscore() : Integer.MIN_VALUE;
			};
		}
		
		private static IntegerProperty createRankingindex(int index) {
			return (state) -> {
				RankingData irc = null;
				int rankingOffset = 0;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
					rankingOffset = ((MusicSelector) state).getRankingOffset();
				}
				if (state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
					rankingOffset = ((AbstractResult) state).getRankingOffset();
				}
				return irc != null ? irc.getScoreRanking(index + rankingOffset) : Integer.MIN_VALUE;
			};
		}
		
		private static IntegerProperty createJudgeduration(int player) {
			return (state) -> {
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					final AbstractJudgeManager judge = bp.getJudgeManager();
					return (int) judge.getRecentJudgeTiming(player);
				}
				return 0;
			};
		}

		private static IntegerProperty createSplitJudgeDuration(int region, boolean scratch) {
			return state -> {
				if (state instanceof BMSPlayer player && player.isPlayerReady()) {
					var judgement = player.getJudgeManager().getSplitJudgement(region, scratch);
					if (judgement != null) {
						return judgement.timingMs();
					}
				}
				return Integer.MIN_VALUE;
			};
		}
	}

	public static IntegerProperty getImageIndexProperty(int optionid) {
		if(optionid < 0 || optionid >= icache.length) {
			return null;
		}
		if(icache[optionid] != null) {
			return icache[optionid];
		}
		if (missingImages[optionid]) return null;
		IntegerProperty result = null;

		if ((optionid >= VALUE_JUDGE_1P_SCRATCH && optionid <= VALUE_JUDGE_2P_KEY9)
				|| (optionid >= VALUE_JUDGE_1P_KEY10 && optionid <= VALUE_JUDGE_2P_KEY99)) {
			result = (state) -> {
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					return bp.getJudgeManager().getJudge(optionid);
				}
				return 0;
			};
		}

		if (SkinPropertyMapper.isKeyConfigImageIndexId(optionid)) {
			// LR2互換: キーコンフィグの割り当て対象・選択中キー・ページ・スロット
			result = (state) -> state instanceof KeyConfiguration keyconfig
					? keyconfig.getLr2ImageIndex(optionid) : Integer.MIN_VALUE;
		}

		if (SkinPropertyMapper.isSkinSelectTypeId(optionid)) {
			final SkinType t = SkinPropertyMapper.getSkinSelectType(optionid);
			// 386-388 also describe ranking slots 7-9 outside skin select.
			final IntegerProperty ranking = IntegerPropertyPattern.get(PropertyScope.IMAGE_INDEX, optionid);
			result = state -> state instanceof SkinConfiguration configuration
					? (configuration.getSkinType() == t ? 1 : 0)
					: ranking != null ? ranking.get(state) : Integer.MIN_VALUE;
		}
		
		if (result == null) {
			result = IntegerPropertyPattern.get(PropertyScope.IMAGE_INDEX, optionid);
		}

		if (result == null) {
			for(IndexType t : IndexType.values()) {
				if(t.id == optionid) {
					result = t.property;
					break;
				}
			}
		}

		icache[optionid] = result;
		if (result == null) missingImages[optionid] = true;
		return result;
	}
	
	public static IntegerProperty getImageIndexProperty(String name) {
		Integer id = SkinApiCatalog.id(IMAGE_INDEX, name);
		return id != null ? getImageIndexProperty(id) : null;
	}

	private enum PropertyScope {
		VALUE,
		IMAGE_INDEX,
	}

	/**
	 * Groups numbered Integer properties by their ID range and skin-facing name pattern.
	 */
	private enum IntegerPropertyPattern {
		RANKING_EXSCORE(PropertyScope.VALUE, numberedIds(380, 10), numberedNames("ranking_exscore", 10), ValueType::createRankingexscore),
		RANKING_INDEX(PropertyScope.VALUE, numberedIds(390, 10), numberedNames("ranking_index", 10), ValueType::createRankingindex),
		IR_CLEAR_COUNT(PropertyScope.VALUE,
				new int[] {202, 210, 204, 206, 212, 214, 216, 208, 218, 222, 224}, irClearNames(""),
				ValueType::createIRClearCountProperty),
		IR_CLEAR_RATE(PropertyScope.VALUE,
				new int[] {203, 211, 205, 207, 213, 215, 217, 209, 219, 223, 225}, irClearNames("_rate"),
				index -> ValueType.createIRClearRateProperty(index, false)),
		IR_CLEAR_RATE_AFTERDOT(PropertyScope.VALUE,
				new int[] {230, 234, 231, 232, 235, 236, 237, 233, 238, 239, 240}, irClearNames("_rate_afterdot"),
				index -> ValueType.createIRClearRateProperty(index, true)),
		FOLDER_CLEAR_COUNT(PropertyScope.VALUE, numberedIds(320, 11),
				new String[] {"folder_noplay", "folder_failed", "folder_assist", "folder_lightassist", "folder_easy",
						"folder_normal", "folder_hard", "folder_exhard", "folder_fullcombo", "folder_prefect", "folder_max"},
				ValueType::createFolderClearCountProperty),
		RANKING_PLAYERTYPE(PropertyScope.IMAGE_INDEX, numberedIds(380, 10), numberedNames("playertype_ranking", 10),
				IndexType::createRankingPlayertypeProperty),
		RANKING_CLEARTYPE(PropertyScope.IMAGE_INDEX, numberedIds(390, 10), numberedNames("cleartype_ranking", 10),
				IndexType::createRankinCleartypeProperty);

		private final PropertyScope scope;
		private final int[] ids;
		private final String[] names;
		private final IntegerProperty[] properties;

		IntegerPropertyPattern(PropertyScope scope, int[] ids, String[] names, IntFunction<IntegerProperty> propertyFactory) {
			this.scope = scope;
			this.ids = ids;
			this.names = names;
			this.properties = new IntegerProperty[ids.length];
			for (int index = 0; index < ids.length; index++) {
				properties[index] = propertyFactory.apply(index);
			}
		}

		private IntegerProperty getById(int id) {
			for (int index = 0; index < ids.length; index++) {
				if (ids[index] == id) {
					return properties[index];
				}
			}
			return null;
		}

		private IntegerProperty getByName(String name) {
			if (name != null) {
				for (int index = 0; index < names.length; index++) {
					if (names[index].equals(name)) {
						return properties[index];
					}
				}
			}
			return null;
		}

		private static IntegerProperty get(PropertyScope scope, int id) {
			for (IntegerPropertyPattern pattern : values()) {
				if (pattern.scope == scope) {
					IntegerProperty property = pattern.getById(id);
					if (property != null) {
						return property;
					}
				}
			}
			return null;
		}

		private static IntegerProperty get(PropertyScope scope, String name) {
			for (IntegerPropertyPattern pattern : values()) {
				if (pattern.scope == scope) {
					IntegerProperty property = pattern.getByName(name);
					if (property != null) {
						return property;
					}
				}
			}
			return null;
		}

		private static int[] numberedIds(int firstId, int count) {
			int[] ids = new int[count];
			for (int index = 0; index < count; index++) {
				ids[index] = firstId + index;
			}
			return ids;
		}

		private static String[] numberedNames(String prefix, int count) {
			String[] names = new String[count];
			for (int index = 0; index < count; index++) {
				names[index] = prefix + (index + 1);
			}
			return names;
		}

		private static String[] irClearNames(String suffix) {
			return new String[] {"ir_player_noplay" + suffix, "ir_player_failed" + suffix,
					"ir_player_assist" + suffix, "ir_player_lightassist" + suffix, "ir_player_easy" + suffix,
					"ir_player_normal" + suffix, "ir_player_hard" + suffix, "ir_player_exhard" + suffix,
					"ir_player_fullcombo" + suffix, "ir_player_perfect" + suffix, "ir_player_max" + suffix};
		}
	}

	public enum IndexType {
		
		/** LR2互換: 選曲画面のパネル1 - 7 が開いているか(0 = 閉, 1 = 開) */
		panel1(1, (state) -> state.getPanelState() == 1 ? 1 : 0),
		panel2(2, (state) -> state.getPanelState() == 2 ? 1 : 0),
		panel3(3, (state) -> state.getPanelState() == 3 ? 1 : 0),
		panel4(4, (state) -> state.getPanelState() == 4 ? 1 : 0),
		panel5(5, (state) -> state.getPanelState() == 5 ? 1 : 0),
		panel6(6, (state) -> state.getPanelState() == 6 ? 1 : 0),
		panel7(7, (state) -> state.getPanelState() == 7 ? 1 : 0),
		/** LR2互換: FX#0 - FX#2 の種類(none/reverb/delay/lpf/hpf/flanger/chorus/dist)・OFF/ON・対象(master/key/bgm) */
		effect0_type(20, (state) -> state.resource.getConfig().getAudioConfig().getEffectType(0)),
		effect1_type(21, (state) -> state.resource.getConfig().getAudioConfig().getEffectType(1)),
		effect2_type(22, (state) -> state.resource.getConfig().getAudioConfig().getEffectType(2)),
		effect0(23, (state) -> (state.resource.getConfig().getAudioConfig().isEffectEnabled(0) ? 1 : 0)),
		effect1(24, (state) -> (state.resource.getConfig().getAudioConfig().isEffectEnabled(1) ? 1 : 0)),
		effect2(25, (state) -> (state.resource.getConfig().getAudioConfig().isEffectEnabled(2) ? 1 : 0)),
		effect0_target(26, (state) -> state.resource.getConfig().getAudioConfig().getEffectTarget(0)),
		effect1_target(27, (state) -> state.resource.getConfig().getAudioConfig().getEffectTarget(1)),
		effect2_target(28, (state) -> state.resource.getConfig().getAudioConfig().getEffectTarget(2)),
		equalizer(29, (state) -> (state.resource.getConfig().getAudioConfig().isEqualizerEnabled() ? 1 : 0)),
        note_visibility1p(BUTTON_NOTE_VISIBILITY_1P, state -> {
            var config = PlayConfigPropertyResolver.get(state, 0);
            return config != null ? config.getNoteVisibility() : Integer.MIN_VALUE;
        }),
        note_visibility2p(BUTTON_NOTE_VISIBILITY_2P, state -> {
            var config = PlayConfigPropertyResolver.get(state, 1);
            return config != null ? config.getNoteVisibility() : Integer.MIN_VALUE;
        }),
		showjudgearea(303, (state) -> (state.resource.getPlayerConfig().isShowjudgearea() ? 1 : 0)),
		markprocessednote(305, (state) -> (state.resource.getPlayerConfig().isMarkprocessednote() ? 1 : 0)),
		bpmguide(306, (state) -> (state.resource.getPlayerConfig().isBpmguide() ? 1 : 0)),

		customjudge(301, (state) -> (state.resource.getPlayerConfig().isCustomJudge() ? 1 : 0)),
		lnmode(308, (state) -> {
			if (state instanceof BMSPlayer || state instanceof MusicResult || state instanceof MusicDecide) {
				SongData model = state.resource.getSongdata();
				if (model != null && model.hasAnyLongNote() && !model.hasUndefinedLongNote()) { // #LNMODE defined
					if (model.hasLongNote()) {
						return 0;
					} else if (model.hasChargeNote()) {
						return 1;
					} else {
						return 2;
					}
				}
			}
			return state.resource.getPlayerConfig().getLnmode();
		}),
		notesdisplaytimingautoadjust(75, (state) -> (state.resource.getPlayerConfig().isNotesDisplayTimingAutoAdjust() ? 1 : 0)),
		gaugeautoshift(78, (state) -> (state.resource.getPlayerConfig().getGaugeAutoShift())),
		bottomshiftablegauge(341, (state) -> (state.resource.getPlayerConfig().getBottomShiftableGauge())),
		bga(72, (state) -> (state.resource.getConfig().getBga())),

		difficulty(10, (state) -> {
			if (state instanceof MusicSelector) {
				return state.main.getPlayerConfig().getDifficultyFilter().getSkinNumber();
			}
			return Integer.MIN_VALUE;
		}),
		mode(11, (state) -> {
			if (state instanceof MusicSelector) {
				return state.main.getPlayerConfig().getModeFilter().getSkinNumber();
			}
			return Integer.MIN_VALUE;
		}),
		sort(12, (state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSort() : Integer.MIN_VALUE)),
		gaugetype_1p(40, (state) -> {
			if(state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				return bp.getGauge().getType();
			} else if(state instanceof AbstractResult) {
				return ((AbstractResult) state).getGaugeType();
			}
			return state.resource.getPlayerConfig().getGauge();
		}),
		gaugetype_2p(41, (state) -> {
			if(state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				return bp.getGauge(1).getType();
			}
			return state.resource.getPlayerConfig().getGauge2P();
		}),
		option_1p(42, (state) -> {
			if(state instanceof BMSPlayer) {
				return ((BMSPlayer)state).getOptionInformation().randomoption;
			} else if(state instanceof AbstractResult) {
				final var replay = state.resource.getReplayData();
				return replay != null ? replay.randomoption : Integer.MIN_VALUE;
			}
			if (state instanceof MusicDecide && state.resource.getChartOption() != null) {
				return state.resource.getChartOption().randomoption;
			}
			return state.resource.getPlayerConfig().getRandom();
		}),
		option_2p(43, (state) -> {
			if(state instanceof BMSPlayer) {
				return ((BMSPlayer)state).getOptionInformation().randomoption2;
			} else if(state instanceof AbstractResult) {
				final var replay = state.resource.getReplayData();
				return replay != null ? replay.randomoption2 : Integer.MIN_VALUE;
			}
			if (state instanceof MusicDecide && state.resource.getChartOption() != null) {
				return state.resource.getChartOption().randomoption2;
			}
			return state.resource.getPlayerConfig().getRandom2();
		}),
		option_dp(54, (state) -> {
			// 旧 DP オプション互換: KEY MODE CONVERT の DOUBLE MIRROR は 2(手動)/3(AUTO)
			if(state instanceof BMSPlayer) {
				final ReplayData info = ((BMSPlayer)state).getOptionInformation();
				return keyModeConvert(info, KeyModeConvert.Setting.NONE).legacyDoubleOption(info.doubleoption);
			} else if(state instanceof AbstractResult) {
				final var replay = state.resource.getReplayData();
				return replay != null ? keyModeConvert(replay, KeyModeConvert.Setting.NONE).legacyDoubleOption(replay.doubleoption) : Integer.MIN_VALUE;
			}
			if (state instanceof MusicDecide && state.resource.getChartOption() != null) {
				final ReplayData option = state.resource.getChartOption();
				return keyModeConvert(option, state.resource.getPlayerConfig().getKeyModeConvertSetting()).legacyDoubleOption(option.doubleoption);
			}
			final PlayerConfig config = state.resource.getPlayerConfig();
			return config.getKeyModeConvertSetting().legacyDoubleOption(config.getDoubleoption());
		}),

		hsfix(55, (state) -> {
			if (state.resource.getSongdata() != null) {
				SongData song = state.resource.getSongdata();
				PlayConfig pc = state.resource.getPlayerConfig().getPlayConfig(song.getMode())
						.getPlayconfig();
				return pc.getFixhispeed();
			} else if (state.resource.getCourseData() != null) {
				PlayConfig pc = null;
				for (SongData song : state.resource.getCourseData().getSong()) {
					if (song == null || song.getPath() == null) {
						pc = null;
						break;
					}
					PlayConfig pc2 = state.resource.getPlayerConfig().getPlayConfig(song.getMode()).getPlayconfig();
					if (pc == null) {
						pc = pc2;
					}
					if (pc != pc2) {
						pc = null;
						break;
					}
				}
				if (pc != null) {
					return pc.getFixhispeed();
				}
			}
			return Integer.MIN_VALUE;
		}),
		
		option_target1_1p(61, (state) -> {
			if (!TargetProperty.isTargetAvailable(state)) return Integer.MIN_VALUE;
			final ScoreData rival = (state instanceof BMSPlayer || state instanceof AbstractResult)
					? state.resource.getTargetScoreData() : state.getScoreDataProperty().getRivalScoreData();
			if(rival != null && rival.getOption() >= 0) {
				return rival.getOption() % 10;
			}
			return Integer.MIN_VALUE;
		}),
		option_target1_2p(62, (state) -> {
			if (!TargetProperty.isTargetAvailable(state)) return Integer.MIN_VALUE;
			final ScoreData rival = (state instanceof BMSPlayer || state instanceof AbstractResult)
					? state.resource.getTargetScoreData() : state.getScoreDataProperty().getRivalScoreData();
			if(rival != null && rival.getOption() >= 0) {
				return (rival.getOption() / 10) % 10;
			}
			return Integer.MIN_VALUE;
		}),
		option_target1_dp(63, (state) -> {
			if (!TargetProperty.isTargetAvailable(state)) return Integer.MIN_VALUE;
			final ScoreData rival = (state instanceof BMSPlayer || state instanceof AbstractResult)
					? state.resource.getTargetScoreData() : state.getScoreDataProperty().getRivalScoreData();
			if(rival != null && rival.getOption() >= 0) {
				return (rival.getOption() / 100) % 10;
			}
			return Integer.MIN_VALUE;
		}),
		// TODO 64-69はtarget2, target3に割り当てたい

		hispeedautoadjust(342, (state) -> {
			final PlayConfig pc = PlayConfigPropertyResolver.get(state);
			if (pc != null) {
				return pc.isEnableHispeedAutoAdjust() ? 1 : 0;
			}
			return Integer.MIN_VALUE;
		}),

		/** LR2: 0 = fullscreen, 1 = windowed (including borderless). */
		screen_mode(80, (state) -> state.main.getConfig().getDisplaymode() == Config.DisplayMode.FULLSCREEN ? 0 : 1),
		vsync(82, (state) -> state.main.getConfig().isVsync() ? 1 : 0),
		favorite_song(89, (state) -> {
			final SongData sd = state.resource.getSongdata();
			if(sd != null) {
				int type = 1;
				if((sd.getSongReview().getFavorite() & (SongData.FAVORITE_SONG | SongData.INVISIBLE_SONG)) == 0) {
					type = 0;
				} else if((sd.getSongReview().getFavorite() & SongData.INVISIBLE_SONG) != 0) {
					type = 2;
				}
				return type;
			}
			return Integer.MIN_VALUE;
		}),
		favorite_chart(90, (state) -> {
			final SongData sd = state.resource.getSongdata();
			if(sd != null) {
				int type = 1;
				if((sd.getSongReview().getFavorite() & (SongData.FAVORITE_CHART | SongData.INVISIBLE_CHART)) == 0) {
					type = 0;
				} else if((sd.getSongReview().getFavorite() & SongData.INVISIBLE_CHART) != 0) {
					type = 2;
				}
				return type;
			}
			return Integer.MIN_VALUE;
		}),

		autosave_replay1(321, (state) -> (state.resource.getPlayerConfig().getAutoSaveReplay()[0])),
		autosave_replay2(322, (state) -> (state.resource.getPlayerConfig().getAutoSaveReplay()[1])),
		autosave_replay3(323, (state) -> (state.resource.getPlayerConfig().getAutoSaveReplay()[2])),
		autosave_replay4(324, (state) -> (state.resource.getPlayerConfig().getAutoSaveReplay()[3])),

		lanecover(330, (state) -> {
			final PlayConfig pc = PlayConfigPropertyResolver.get(state);
			if (pc != null) {
				return pc.isEnablelanecover() ? 1 : 0;
			}
			return Integer.MIN_VALUE;
		}),
		lift(331, (state) -> {
			final PlayConfig pc = PlayConfigPropertyResolver.get(state);
			if (pc != null) {
				return pc.isEnablelift() ? 1 : 0;
			}
			return Integer.MIN_VALUE;
		}),
		hidden(332, (state) -> {
			final PlayConfig pc = PlayConfigPropertyResolver.get(state);
			if (pc != null) {
				return pc.isEnablehidden() ? 1 : 0;
			}
			return Integer.MIN_VALUE;
		}),

		judgealgorithm(340, (state) -> {
			if (state instanceof BMSPlayer player) {
				final int index = JudgeAlgorithm.getIndex(player.getJudgeAlgorithm().name());
				return index >= 0 ? index : Integer.MIN_VALUE;
			}
			final PlayConfig pc = PlayConfigPropertyResolver.get(state);
			if (pc != null) {
				final String[] algorithms = {JudgeAlgorithm.Combo.name(), JudgeAlgorithm.Duration.name(), JudgeAlgorithm.Lowest.name()};
				final String jt = pc.getJudgetype();
				for (int i = 0; i < algorithms.length; i++) {
					if (jt.equals(algorithms[i])) {
						return i;
					}
				}
			}
			return Integer.MIN_VALUE;
		}),
		guidese(343, (state) -> (state.resource.getPlayerConfig().isGuideSE() ? 1 : 0)),

		extranotedepth(350, (state) -> (state.resource.getPlayerConfig().getExtranoteDepth())),
		minemode(351, (state) -> (state.resource.getPlayerConfig().getMineMode())),
		scrollmode(352, (state) -> (state.resource.getPlayerConfig().getScrollMode())),
		longnotemode(353, (state) -> (state.resource.getPlayerConfig().getLongnoteMode())),

		keymode_convert(355, (state) -> {
			final KeyModeConvert.Setting setting = keyModeConvert(state);
			return setting != null ? setting.convert().id() : Integer.MIN_VALUE;
		}),
		/**
		 * LR2 の BATTLE ボタン(OFF/BATTLE/…)。KEY MODE CONVERT が BATTLE なら 1、それ以外は 0
		 */
		battle(56, (state) -> {
			final KeyModeConvert.Setting setting = keyModeConvert(state);
			return setting != null ? (setting.convert() == KeyModeConvert.BATTLE ? 1 : 0) : Integer.MIN_VALUE;
		}),
		double_mirror_scratch(356, (state) -> {
			final KeyModeConvert.Setting setting = keyModeConvert(state);
			return setting != null ? setting.doubleMirrorScratch() : Integer.MIN_VALUE;
		}),
		random_luck(BUTTON_RANDOM_LUCK, (state) -> {
			final ReplayData info = randomLuckInformation(state);
			return info != null ? info.randomLuck : state.resource.getPlayerConfig().getRandomLuck();
		}),
		// 旧 7to9 皿位置互換: 7to9 以外の変換・OFF は 0
		seventonine_pattern(360, (state) -> {
			final KeyModeConvert.Setting setting = keyModeConvert(state);
			return setting != null ? setting.legacySevenToNinePattern() : Integer.MIN_VALUE;
		}),
		seventonine_type(361, (state) -> (state.resource.getPlayerConfig().getSevenToNineType())),

		cleartype(370, (state) -> {
			if (state instanceof MusicSelector) {
				final Bar selected = ((MusicSelector) state).getBarManager().getSelected();
				return selected != null && selected.getScore() != null ? selected.getScore().getClear() : Integer.MIN_VALUE;
			} else if (state instanceof AbstractResult) {
				final ScoreData score = ((AbstractResult) state).getDisplayScore();
				if (score != null) {
					return score.getClear();
				}
				return Integer.MIN_VALUE;
			}
			return Integer.MIN_VALUE;
		}),
		cleartype_target(371, (state) -> {
			if (state instanceof MusicSelector) {
				final Bar selected = ((MusicSelector) state).getBarManager().getSelected();
				return selected != null && selected.getRivalScore() != null ? selected.getRivalScore().getClear() : Integer.MIN_VALUE;
			} else if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getDisplayOldScore().getClear();
			}
			return Integer.MIN_VALUE;
		}),
		next_clear(372, NextClearResolver.number(next -> next.clear().id)),
		constant(400, (state) -> {
			if (state instanceof MusicSelector || state instanceof MusicDecide || state instanceof BMSPlayer || state instanceof AbstractResult) {
				final PlayConfig pc = PlayConfigPropertyResolver.get(state);
				return pc != null ? (pc.isEnableConstant() ? 1 : 0) : -1;
			}
			return -1;
		}),

		pattern_1p_1(450, getAssignedLane(0, false)),
		pattern_1p_2(451, getAssignedLane(1, false)),
		pattern_1p_3(452, getAssignedLane(2, false)),
		pattern_1p_4(453, getAssignedLane(3, false)),
		pattern_1p_5(454, getAssignedLane(4, false)),
		pattern_1p_6(455, getAssignedLane(5, false)),
		pattern_1p_7(456, getAssignedLane(6, false)),
		pattern_1p_8(457, getAssignedLane(7, false)),
		pattern_1p_9(458, getAssignedLane(8, false)),
		pattern_1p_SCR(459, getAssignedLane(-1, false)),
		pattern_2p_1(460, getAssignedLane(0, true)),
		pattern_2p_2(461, getAssignedLane(1, true)),
		pattern_2p_3(462, getAssignedLane(2, true)),
		pattern_2p_4(463, getAssignedLane(3, true)),
		pattern_2p_5(464, getAssignedLane(4, true)),
		pattern_2p_6(465, getAssignedLane(5, true)),
		pattern_2p_7(466, getAssignedLane(6, true)),
		pattern_2p_SCR(469, getAssignedLane(-1, true)),

		
		// 旧仕様
		assist_constant(BUTTON_ASSIST_CONSTANT, (state) -> (state.resource.getPlayerConfig().getScrollMode() == 1 ? 1 : 0)),
		assist_legacy(BUTTON_ASSIST_LEGACY, (state) -> (state.resource.getPlayerConfig().getLongnoteMode() == 1 ? 1 : 0)),
		assist_nomine(BUTTON_ASSIST_NOMINE, (state) -> (state.resource.getPlayerConfig().getMineMode() == 1 ? 1 : 0)),
		
		;
		/**
		 * property ID
		 */
		private final int id;
		/**
		 * StringProperty
		 */
		private final IntegerProperty property;
		
		private IndexType(int id, IntegerProperty property) {
			this.id = id;
			this.property = property;
		}

		/**
		 * 状態に応じた KEY MODE CONVERT の設定。プレイ中・リザルトは実際に掛かった変換、
		 * 決定画面で譜面再現があればその指定、それ以外はプレイヤー設定。リザルトでリプレイがなければ null
		 */
		private static KeyModeConvert.Setting keyModeConvert(MainState state) {
			if (state instanceof BMSPlayer player) {
				return keyModeConvert(player.getOptionInformation(), KeyModeConvert.Setting.NONE);
			} else if (state instanceof AbstractResult) {
				final var replay = state.resource.getReplayData();
				return replay != null ? keyModeConvert(replay, KeyModeConvert.Setting.NONE) : null;
			}
			final KeyModeConvert.Setting config = state.resource.getPlayerConfig().getKeyModeConvertSetting();
			if (state instanceof MusicDecide && state.resource.getChartOption() != null) {
				return keyModeConvert(state.resource.getChartOption(), config);
			}
			return config;
		}

		private static KeyModeConvert.Setting keyModeConvert(ReplayData data, KeyModeConvert.Setting unspecified) {
			return KeyModeConvert.Setting.fromReplay(data, unspecified);
		}

		private static IntegerProperty createRankingPlayertypeProperty(int index) {
			return (state) -> {
				RankingData irc = null;
				int rankingOffset = 0;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
					rankingOffset = ((MusicSelector) state).getRankingOffset();
				}
				if (state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
					rankingOffset = ((AbstractResult) state).getRankingOffset();
				}
				return irc != null ? irc.getPlayerType(index + rankingOffset) : Integer.MIN_VALUE;
			};
		}

		private static IntegerProperty createRankinCleartypeProperty(int index) {
			return (state) -> {
				RankingData irc = null;
				int rankingOffset = 0;
				if (state instanceof MusicSelector) {
					irc = ((MusicSelector) state).getCurrentRankingData();
					rankingOffset = ((MusicSelector) state).getRankingOffset();
				}
				if (state instanceof AbstractResult) {
					irc = ((AbstractResult) state).getRankingData();
					rankingOffset = ((AbstractResult) state).getRankingOffset();
				}
				IRScoreData score = irc != null ? irc.getScore(index + rankingOffset) : null;
				return score != null ? score.clear.id : Integer.MIN_VALUE;
			};
		}

		/**
		 * ランダムオプションで割り当てられたレーンを返す
		 */
		private static IntegerProperty getAssignedLane(int key, boolean is2PSide){
			return (state) -> {
				ReplayData rd;
				Mode mode;
				if (state instanceof BMSPlayer player) {
					rd = player.getOptionInformation();
					mode = player.getMode();
				} else if (state instanceof MusicResult) {
					rd = state.resource.getReplayData();
					final var model = state.resource.getBMSModel();
					mode = model != null ? model.getMode() : null;
				} else {
					return 0;
				}

				if (mode == null || rd == null || rd.laneShufflePattern == null) {
					return 0;
				}
				Random type = Random.getRandom(is2PSide? rd.randomoption2: rd.randomoption, mode);

				switch (type){
					case RANDOM:
					case ROTATE:
					case CROSS:
					case RANDOM_EX:
						break;
					default:
						return 0;
				}

				int side = is2PSide ? 1 : 0;
				if (side >= mode.player || side >= rd.laneShufflePattern.length) {
					return 0;
				}
				int keyNum = mode.key / mode.player;

				int index;
				if(key >= keyNum || (mode.scratchKey.length != 0 && key == mode.scratchKey[0])) {
					return 0;
				} else if(key == -1){ // scratch
					if (mode.scratchKey.length == 0 || type != Random.RANDOM_EX){ // no scratch
						return 0;
					}
					index = mode.scratchKey[0];
				} else {
					index = key;
				}

				int[] pattern = rd.laneShufflePattern[side];
				if (pattern == null || index >= pattern.length) {
					return 0;
				}
				return pattern[index] + 1 - (is2PSide? keyNum: 0);
			};
		}
	}

	private static class FolderTotalClearCountProperty implements IntegerProperty {

		private final int[] clearType;
		
		public FolderTotalClearCountProperty(int[] clearType) {
			this.clearType = clearType;
		}
		@Override
		public int get(MainState state) {
			if (state instanceof MusicSelector) {
				final Bar selected = ((MusicSelector)state).getBarManager().getSelected();
				if (selected instanceof DirectoryBar) {
					int[] lamps = ((DirectoryBar) selected).getLamps();
					int count = 0;
					for (int clear : clearType) {
						count += lamps[clear];
					}
					return count;
				}
			}
			return Integer.MIN_VALUE;
		}		
	}	

	static void describe(SkinApiCatalog catalog) {
		for (var t : ValueType.values()) catalog.add(NUMBER, t.id, t.name());
		catalog.alias(NUMBER, ValueType.timing_atddev_afterdot.id, "timing_stddev_afterdot");
		for (var t : IndexType.values()) catalog.add(IMAGE_INDEX, t.id, t.name());
		for (var p : IntegerPropertyPattern.values()) {
			for (int i = 0; i < p.ids.length; i++)
				catalog.add(p.scope == PropertyScope.VALUE ? NUMBER : IMAGE_INDEX, p.ids[i], p.names[i]);
		}
	}
}

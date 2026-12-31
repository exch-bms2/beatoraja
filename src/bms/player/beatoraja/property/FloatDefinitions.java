package bms.player.beatoraja.property;

import bms.player.beatoraja.skin.property.*;
import static bms.player.beatoraja.skin.property.SkinApiCatalog.Kind.*;
import bms.player.beatoraja.audio.EffectControl;
import bms.player.beatoraja.audio.EqualizerControl;
import static bms.player.beatoraja.skin.SkinProperty.*;

import bms.player.beatoraja.BMSResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.PlayConfig;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.result.AbstractResult;
import com.badlogic.gdx.utils.IntMap;

import java.util.HashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

/**
 * FloatProperty/FloatWriterのFactoryクラス
 * 
 * @author exch
 */
public class FloatDefinitions {
	
	private static final IntMap<RateType> RATE_TYPES_BY_ID = new IntMap<>(RateType.values().length);
	private static final IntMap<FloatType> FLOAT_TYPES_BY_ID = new IntMap<>(FloatType.values().length);
	private static final Map<String, RateType> RATE_TYPES_BY_NAME = new HashMap<>();
	private static final Map<String, FloatType> FLOAT_TYPES_BY_NAME = new HashMap<>();

	private static final int PG = 0;
	private static final int GR = 1;
	private static final int GD = 2;
	private static final int BD = 3;
	private static final int PR = 4;

	static {
		for (RateType type : RateType.values()) {
			RATE_TYPES_BY_ID.put(type.id, type);
			RATE_TYPES_BY_NAME.put(type.name(), type);
		}
		for (FloatType type : FloatType.values()) {
			FLOAT_TYPES_BY_ID.put(type.id, type);
			FLOAT_TYPES_BY_NAME.put(type.name(), type);
		}
		FLOAT_TYPES_BY_NAME.put("timing_stddev", FloatType.timign_stddev);
	}

	/**
	 * RateType IDに対応するFloatPropertyを返す
	 * 
	 * @param id property ID
	 * @return 対応するFloatProperty
	 */
	public static FloatProperty getRateProperty(int optionid) {
		RateType type = RATE_TYPES_BY_ID.get(optionid);
		return type != null ? type.property : null;
	}

	/**
	 * RateType名に対応するFloatPropertyを返す
	 * 
	 * @param name property name
	 * @return 対応するFloatProperty
	 */
	public static FloatProperty getRateProperty(String name) {
		RateType type = RATE_TYPES_BY_NAME.get(name);
		return type != null ? type.property : null;
	}

	/**
	 * property IDに対応するFloatWriterを返す
	 * 
	 * @param id property ID
	 * @return 対応するFloatWriter
	 */
	public static FloatWriter getRateWriter(int id) {
		RateType type = RATE_TYPES_BY_ID.get(id);
		return type != null ? type.writer : null;
	}
	
	/**
	 * property nameに対応するFloatWriterを返す
	 * 
	 * @param name property name
	 * @return 対応するFloatWriter
	 */
	public static FloatWriter getRateWriter(String name) {
		RateType type = RATE_TYPES_BY_NAME.get(name);
		return type != null ? type.writer : null;
	}

	/**
	 * FloatType IDに対応するFloatPropertyを返す
	 * なければRateType IDに対応するFloatPropertyを返す
	 * 
	 * @param id property ID
	 * @return 対応するFloatProperty
	 */
	public static FloatProperty getFloatProperty(int optionid) {
		FloatProperty property = FloatPropertyPattern.get(optionid);
		if (property != null) {
			return property;
		}
		FloatType type = FLOAT_TYPES_BY_ID.get(optionid);
		return type != null ? type.property : getRateProperty(optionid);
	}

	/**
	 * FloatType名に対応するFloatPropertyを返す
	 * なければRateTYpe名に対応するFloatPropertyを返す
	 * 
	 * @param name property name
	 * @return 対応するFloatProperty
	 */
	public static FloatProperty getFloatProperty(String name) {
		FloatProperty property = FloatPropertyPattern.get(name);
		if (property != null) {
			return property;
		}
		FloatType type = FLOAT_TYPES_BY_NAME.get(name);
		return type != null ? type.property : getRateProperty(name);
	}

	private static FloatProperty createMusicProgress() {
		return (state) -> {
			if (state instanceof BMSPlayer player) {
				if (state.timer.isTimerOn(TIMER_PLAY)) {
					return Math.min((float) state.timer.getNowTime(TIMER_PLAY) / player.getPlaytime(), 1);
				}
			}
			return 0;
		};
	}

	private static FloatProperty createLanecover(int side) {
		return (state) -> {
			if (state instanceof BMSPlayer player && player.isPlayerReady() && player.getLanerender() != null) {
				final PlayConfig pc = player.getLanerender(side).getPlayConfig();
				if (pc.isEnablelanecover()) {
					float lane = pc.getLanecover();
					if (pc.isEnablelift()) {
						lane = lane * (1 - pc.getLift());
					}
					return lane;
				}
			}
			return 0;
		};
	}

	private static FloatProperty createSelectedScoreRate(ToIntFunction<ScoreData> scoreValue, boolean divideSongNotesByTwo) {
		return (state) -> {
			if (state instanceof BMSPlayer || state instanceof AbstractResult) {
				final ScoreData score = state instanceof AbstractResult result ? result.getDisplayScore()
						: state.getScoreDataProperty().getScoreData();
				return score != null && score.getNotes() > 0
						? ((float) scoreValue.applyAsInt(score)) / score.getNotes() / (divideSongNotesByTwo ? 2 : 1)
						: 0;
			}
			if (state instanceof MusicSelector selector) {
				final Bar selected = selector.getBarManager().getSelected();
				if (selected instanceof SongBar songbar) {
					ScoreData score = selected.getScore();
					int maximum = score == null ? 0 : selectedScoreMaximum(score, score.getNotes(), divideSongNotesByTwo);
					return maximum > 0 ? (float) scoreValue.applyAsInt(score) / maximum : 0;
				}
				if (selected instanceof GradeBar gradebar) {
					ScoreData score = selected.getScore();
					if (score == null) return 0;
					int notes = 0;
					for (SongData songData : gradebar.getSongDatas()) {
						// A course can retain scores after one of its charts has been removed.
						if (songData == null) return 0;
						notes += songData.getNotes();
					}
					int maximum = selectedScoreMaximum(score, notes, divideSongNotesByTwo);
					return maximum > 0 ? (float) scoreValue.applyAsInt(score) / maximum : 0;
				}
			}
			return 0;
		};
	}

	/**
	 * Groups related Float properties that use a shared property factory but non-contiguous IDs.
	 */
	private enum FloatPropertyPattern {
		IR_CLEAR_RATE(
				new int[] {203, 211, 205, 207, 213, 215, 217, 209, 219, 223, 225},
				new String[] {"ir_player_noplay_rate", "ir_player_failed_rate", "ir_player_assist_rate",
						"ir_player_lightassist_rate", "ir_player_easy_rate", "ir_player_normal_rate",
						"ir_player_hard_rate", "ir_player_exhard_rate", "ir_player_fullcombo_rate",
						"ir_player_perfect_rate", "ir_player_max_rate"});

		// values() は呼ぶたびに配列を複製する。float_number(id) の毎回の確保をなくす。 / values() clones its array on every call.
		private static final FloatPropertyPattern[] PATTERNS = values();

		private final IntMap<FloatProperty> propertiesById = new IntMap<>();
		private final Map<String, FloatProperty> propertiesByName = new HashMap<>();

		private final int[] ids;
		private final String[] names;

		FloatPropertyPattern(int[] ids, String[] names) {
			this.ids = ids;
			this.names = names;
			for (int index = 0; index < ids.length; index++) {
				FloatProperty property = createIRClearRateProperty(index);
				propertiesById.put(ids[index], property);
				propertiesByName.put(names[index], property);
			}
		}

		private static FloatProperty get(int id) {
			for (FloatPropertyPattern pattern : PATTERNS) {
				FloatProperty property = pattern.propertiesById.get(id);
				if (property != null) {
					return property;
				}
			}
			return null;
		}

		private static FloatProperty get(String name) {
			for (FloatPropertyPattern pattern : PATTERNS) {
				FloatProperty property = pattern.propertiesByName.get(name);
				if (property != null) {
					return property;
				}
			}
			return null;
		}
	}

		public enum RateType {

		musicselect_position(1,
				(state) -> (state instanceof MusicSelector ? ((MusicSelector) state).getBarManager().getSelectedPosition() : 0),
				(state, value) -> {
					if(state instanceof MusicSelector) {
						final MusicSelector select = (MusicSelector) state;
						final Bar previous = select.getBarManager().getSelected();
						select.getBarManager().setSelectedPosition(value);
						// The ranking and other details follow the bar that is selected at this point.
						if (select.getBarManager().getSelected() != previous) select.selectedBarMoved();
					}
				}),
		lanecover(4, createLanecover(0)),
		lanecover2(5, createLanecover(1)),
		music_progress(6, createMusicProgress()),
		skinselect_position(7,
				(state) -> ((state instanceof SkinConfiguration) ? ((SkinConfiguration) state).getSkinSelectPosition() : 0),
				(state, value) -> {
					if(state instanceof SkinConfiguration) {
						((SkinConfiguration) state).setSkinSelectPosition(value);
					}
				}),
		ranking_position(8,
				(state) -> {
					if(state instanceof MusicSelector) {
						return ((MusicSelector) state).getRankingPosition();
					}
					if(state instanceof AbstractResult) {
						return ((AbstractResult) state).getRankingPosition();
					}
					return 0;
				},
				(state, value) -> {
					if(state instanceof MusicSelector) {
						((MusicSelector) state).setRankingPosition(value);
					}
					if(state instanceof AbstractResult) {
						((AbstractResult) state).setRankingPosition(value);
					}
				}),
		equalizer0(10,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(0)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 0, EqualizerControl.rateToGain(value))),
		equalizer1(11,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(1)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 1, EqualizerControl.rateToGain(value))),
		equalizer2(12,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(2)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 2, EqualizerControl.rateToGain(value))),
		equalizer3(13,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(3)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 3, EqualizerControl.rateToGain(value))),
		equalizer4(14,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(4)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 4, EqualizerControl.rateToGain(value))),
		equalizer5(15,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(5)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 5, EqualizerControl.rateToGain(value))),
		equalizer6(16,
				(state) -> EqualizerControl.gainToRate(state.resource.getConfig().getAudioConfig().getEqualizerGain(6)),
				(state, value) -> EqualizerControl.setGain(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 6, EqualizerControl.rateToGain(value))),
		mastervolume(17,
				(state) -> (state.resource.getConfig().getAudioConfig().getSystemvolume()),
				(state, value) -> {
					state.resource.getConfig().getAudioConfig().setSystemvolume(value);					
				}),
		keyvolume(18,
				(state) -> (state.resource.getConfig().getAudioConfig().getKeyvolume()),
				(state, value) -> {
					state.resource.getConfig().getAudioConfig().setKeyvolume(value);					
				}),
		bgmvolume(19,
				(state) -> (state.resource.getConfig().getAudioConfig().getBgvolume()),
				(state, value) -> {
					state.resource.getConfig().getAudioConfig().setBgvolume(value);					
				}),
		/** LR2互換 FX#0 - FX#2 のパラメータ (ID 20 - 25)。 */
		effect0_param0(20,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(0, 0)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 0, 0, EffectControl.rateToParam(value))),
		effect0_param1(21,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(0, 1)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 0, 1, EffectControl.rateToParam(value))),
		effect1_param0(22,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(1, 0)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 1, 0, EffectControl.rateToParam(value))),
		effect1_param1(23,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(1, 1)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 1, 1, EffectControl.rateToParam(value))),
		effect2_param0(24,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(2, 0)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 2, 0, EffectControl.rateToParam(value))),
		effect2_param1(25,
				(state) -> EffectControl.paramToRate(state.resource.getConfig().getAudioConfig().getEffectParam(2, 1)),
				(state, value) -> EffectControl.setParam(state.resource.getConfig().getAudioConfig(),
						state.main.getAudioProcessor(), 2, 1, EffectControl.rateToParam(value))),
		practice_position(SLIDER_PRACTICE_POSITION,
				state -> state instanceof BMSPlayer player
						? player.getPracticeConfiguration().getItemScrollPosition() : 0,
				(state, value) -> {
					if (state instanceof BMSPlayer player) {
						player.getPracticeConfiguration().setItemScrollPosition(value);
					}
				}),
		music_progress_bar(101, createMusicProgress()),
		load_progress(102, (state) -> {
			final BMSResource resource = state.resource.getBMSResource();
			return resource.isBGAOn()
					? (resource.getBGAProcessor().getProgress() + resource.getAudioDriver().getProgress()) / 2
					: resource.getAudioDriver().getProgress();
		}),
		level(103, getLevelRate(-1)),
		level_beginner(105, getLevelRate(1)),
		level_normal(106, getLevelRate(2)),
		level_hyper(107, getLevelRate(3)),
		level_another(108, getLevelRate(4)),
		level_insane(109, getLevelRate(5)),
		scorerate(110, (state) -> (state.getScoreDataProperty().getRate())),
		scorerate_final(111, (state) -> (state.getScoreDataProperty().getNowRate())),
		bestscorerate_now(112, (state) -> (state.getScoreDataProperty().getNowBestScoreRate())),
		bestscorerate(113, (state) -> (state.getScoreDataProperty().getBestScoreRate())),
		targetscorerate_now(114, (state) -> (bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state) ? state.getScoreDataProperty().getNowRivalScoreRate() : 0)),
		targetscorerate(115, (state) -> (bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state) ? state.getScoreDataProperty().getRivalScoreRate() : 0)),
		rate_pgreat(140, createJudgeRate(0)),
		rate_great(141, createJudgeRate(1)),
		rate_good(142, createJudgeRate(2)),
		rate_bad(143, createJudgeRate(3)),
		rate_poor(144, createJudgeRate(4)),
		rate_maxcombo(145, createSelectedScoreRate(ScoreData::getCombo, false)),
		rate_exscore(147, createSelectedScoreRate(ScoreData::getRuleScore, true)),
		next_clear_rate(148, (state) -> {
			final NextClear next = NextClearResolver.get(state);
			return next != null && next.rate() != null ? next.rate().floatValue() : 0;
		}),
		;
		
		private final int id;
		private final FloatProperty property;
		private final FloatWriter writer;

		private RateType(int id, FloatProperty property) {
			this(id, property, null);
		}

		private RateType(int id, FloatProperty property, FloatWriter writer) {
			this.id = id;
			this.property = property;
			this.writer = writer;
		}
	}
	
	public enum FloatType {

		score_rate(1102, (state) -> {
			if (state.getScoreDataProperty().getScoreData() != null) {
				return state.getScoreDataProperty().getNowRate();
			} else {
				return Float.MIN_VALUE;
			}
		}),
		total_rate(1115, (state) -> {
			if (state.getScoreDataProperty().getScoreData() != null) {
				return state.getScoreDataProperty().getRate();
			} else {
				return Float.MIN_VALUE;
			}
		}),
		score_rate2(155, FloatType.total_rate.property),

		duration_average(372, (state) ->{
			if (state instanceof AbstractResult) {
				long duration = ((AbstractResult) state).getAverageDuration();
				// Long.MAX_VALUE means that no result is available.
				return duration == Long.MAX_VALUE ? 0 : duration / 1000.0f;
			}
			return Float.MIN_VALUE;
		}),
		timing_average(374, (state) ->{
			if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getTimingDistribution().getAverage();
			}
			return Float.MIN_VALUE;
		}),
		timign_stddev(376, (state) ->{
			if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getTimingDistribution().getStdDev();
			}
			return Float.MIN_VALUE;
		}),
		perfect_rate(85, (state) -> {
			final var score = state.getScoreDataProperty().getScoreData();
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(PG) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		great_rate(86, (state) -> {
			final var score = state.getScoreDataProperty().getScoreData();
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(GR) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		good_rate(87, (state) -> {
			final var score = state.getScoreDataProperty().getScoreData();
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(GD) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		bad_rate(88, (state) -> {
			final var score = state.getScoreDataProperty().getScoreData();
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(BD) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		poor_rate(89, (state) -> {
			final var score = state.getScoreDataProperty().getScoreData();
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(PR) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		rival_perfect_rate(285, (state) -> {
			final var score = ScoreDataPropertyResolver.getRivalScore(state);
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(PG) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		rival_great_rate(286, (state) -> {
			final var score = ScoreDataPropertyResolver.getRivalScore(state);
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(GR) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		rival_good_rate(287, (state) -> {
			final var score = ScoreDataPropertyResolver.getRivalScore(state);
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(GD) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		rival_bad_rate(288, (state) -> {
			final var score = ScoreDataPropertyResolver.getRivalScore(state);
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(BD) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		rival_poor_rate(289, (state) -> {
			final var score = ScoreDataPropertyResolver.getRivalScore(state);
			if (score != null && score.getNotes() > 0) {
				return 1.0f *  score.getJudgeCount(PR) / score.getNotes();
			}
			return Float.MIN_VALUE;
		}),
		best_rate(183, state -> state.getScoreDataProperty().getBestScoreRate()),
		rival_rate(122, state -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state) ? state.getScoreDataProperty().getRivalScoreRate() : 0),
		target_rate(135, FloatType.rival_rate.property),
		target_rate2(157, FloatType.rival_rate.property),

		hispeed(310, (state) -> {
			final PlayConfig pc = PlayConfigPropertyResolver.getForHispeed(state);
			return pc != null ? pc.getHispeed() : Float.MIN_VALUE;
		}),
		groovegauge_1p(1107, (state) -> {
			if (state instanceof BMSPlayer player && player.isPlayerReady() && player.getGauge() != null) {
				return player.getGauge().getValue();
			}
			if (state instanceof AbstractResult result) {
				return result.getDisplayGaugeValue();
			}
			return Float.MIN_VALUE;
		}),
		chart_averagedensity(367, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (float) song.getInformation().getDensity();
			}
			return Float.MIN_VALUE;
		}),
		chart_enddensity(362, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (float) song.getInformation().getEnddensity();
			}
			return Float.MIN_VALUE;
		}),
		chart_peakdensity(360, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (float) song.getInformation().getPeakdensity();
			}
			return Float.MIN_VALUE;
		}),
		chart_totalgauge(368, (state) -> {
			final SongData song = state.resource.getSongdata();
			if (song != null && song.getInformation() != null) {
				return (float) song.getInformation().getTotal();
			}
			return Float.MIN_VALUE;
		}),
		loading_progress(165, (state) -> {
			final BMSResource resource = state.resource.getBMSResource();
			return resource.isBGAOn()
					? (resource.getBGAProcessor().getProgress() + resource.getAudioDriver().getProgress()) / 2
					: resource.getAudioDriver().getProgress();
		}),
		ir_totalclearrate(227, createIRTotalClearRateProperty(new int[]{2,3,4,5,6,7,8,9,10})),
		ir_totalfullcomborate(229,createIRTotalClearRateProperty(new int[]{8,9,10})),
		;

		private final int id;
		private final FloatProperty property;

		private FloatType(int id, FloatProperty property) {
			this.id = id;
			this.property = property;
		}

	}

	private static FloatProperty createIRClearRateProperty(int clearType) {
		return (state) -> {
			RankingData irc = null;
			if (state instanceof MusicSelector) {
				irc = ((MusicSelector) state).getCurrentRankingData();
			} else if(state instanceof AbstractResult) {
				irc = ((AbstractResult) state).getRankingData();
			}
			if (irc != null && irc.getState() == RankingData.FINISH && irc.getTotalPlayer() > 0) {
				return 1.0f * irc.getClearCount(clearType) / irc.getTotalPlayer();
			} else {
				return Float.MIN_VALUE;
			}
		};
	}

	private static FloatProperty createIRTotalClearRateProperty (int[] clearType) {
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
				return 1.0f * count / irc.getTotalPlayer();
			}
			return Float.MIN_VALUE;
		};
	}

	/**
	 * Denominator of a selected score rate. A score without a native maximum uses the chart's note count.
	 */
	private static int selectedScoreMaximum(ScoreData score, int notes, boolean exScore) {
		if (!exScore) return notes;
		return score.getNativeMaxScore() >= 0 ? score.getRuleMaxScore() : notes * 2;
	}

	private static FloatProperty createJudgeRate(final int judge) {
		return createSelectedScoreRate(score -> score.getJudgeCount(judge), false);
	}

	private static FloatProperty getLevelRate(final int difficulty) {
		return (state) -> {
			if (state instanceof MusicSelector) {
				final Bar selected = ((MusicSelector) state).getBarManager().getSelected();
				if (selected instanceof SongBar && ((SongBar) selected).getSongData() != null) {
					SongData sd = ((SongBar) selected).getSongData();
					if (difficulty >= 0 && sd.getDifficulty() != difficulty) {
						return 0;
					}
					int maxLevel = switch (sd.getMode()) {
						case 5, 10 -> 9;
						case 7, 14 -> 12;
						case 9 -> 50;
						case 25, 50 -> 10;
						default -> 0;
					};
					if (maxLevel > 0) {
						return 1.0f * sd.getLevel() / maxLevel;
					}
				}
			}
			return 0;
		};
	}


	static void describe(SkinApiCatalog catalog) {
		for (var t : RateType.values()) catalog.add(RATE, t.id, t.name());
		for (var t : FloatType.values()) catalog.add(FLOAT, t.id, t.name());
		for (var p : FloatPropertyPattern.values()) {
			for (int i = 0; i < p.ids.length; i++) catalog.add(FLOAT, p.ids[i], p.names[i]);
		}
	}
}

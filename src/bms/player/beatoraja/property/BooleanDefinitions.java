package bms.player.beatoraja.property;

import bms.player.beatoraja.skin.property.*;
import static bms.player.beatoraja.skin.property.SkinApiCatalog.Kind.*;
import static bms.player.beatoraja.ClearType.*;
import static bms.player.beatoraja.skin.SkinProperty.*;

import bms.model.Mode;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.*;
import bms.player.beatoraja.ScoreData.SongTrophy;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge.Gauge;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.song.SongData;

import java.util.function.Predicate;

public class BooleanDefinitions {

	private static final int ID_LENGTH = 65536;
	private static final BooleanProperty[] pcache = new BooleanProperty[ID_LENGTH];
	private static final BooleanProperty[] npcache = new BooleanProperty[ID_LENGTH];
	// Positive and negated forms are both absent when the underlying ID is unknown.
	private static final boolean[] missingIds = new boolean[ID_LENGTH];
	
	public static BooleanProperty getBooleanProperty(int optionid) {
		final int id = Math.abs(optionid);
		if(id < 0 || id >= ID_LENGTH) {
			return null;
		}
		if(optionid >= 0 && pcache[id] != null) {
			return pcache[id];
		}
		if(optionid < 0 && npcache[id] != null) {
			return npcache[id];
		}
		if (missingIds[id]) return null;
		BooleanProperty result = BooleanPropertyPattern.get(id);
		for(BooleanType t : BooleanType.values()) {
			if(result == null && t.id == id) {
				result = t.property;
				break;
			}
		}

		if (result != null) {
			if(optionid < 0) {
				final BooleanProperty dc = result;
				result = new BooleanProperty() {
					@Override
					public boolean isStatic(MainState state) {
						return dc.isStatic(state);
					}

					public boolean get(MainState state) {
						return !dc.get(state);
					}
				};
				npcache[id] = result;
			} else {
				pcache[id] = result;				
			}
		}

		if (result == null) missingIds[id] = true;
		return result;
	}

	public static BooleanProperty getBooleanProperty(String name) {
		if (name != null && name.startsWith("!")) {
			BooleanProperty property = getBooleanProperty(name.substring(1));
			return property != null ? negate(property) : null;
		}
		BooleanProperty property = BooleanPropertyPattern.get(name);
		if (property != null) {
			return property;
		}
		for(BooleanType t : BooleanType.values()) {
			if(t.name().equals(name)) {
				return t.property;
			}
		}
		return null;
	}

	private static BooleanProperty negate(BooleanProperty property) {
		return new BooleanProperty() {
			@Override
			public boolean isStatic(MainState state) {
				return property.isStatic(state);
			}

			@Override
			public boolean get(MainState state) {
				return !property.get(state);
			}
		};
	}

	private static BooleanProperty createPracticeItemProperty(int index, boolean selected) {
		return new DrawProperty(DrawProperty.TYPE_NO_STATIC, state -> {
			if (state instanceof BMSPlayer player && player.getState() == BMSPlayer.STATE_PRACTICE) {
				return selected ? player.getPracticeConfiguration().isVisibleItemSelected(index)
						: player.getPracticeConfiguration().isVisibleItemAvailable(index);
			}
			return false;
		});
	}

	/**
	 * Groups numbered Boolean properties by their ID range and skin-facing name pattern.
	 */
	private enum BooleanPropertyPattern {
		PRACTICE_ITEM(OPTION_PRACTICE_ITEM1, 16, "practice_item", "", index -> createPracticeItemProperty(index, false)),
		PRACTICE_ITEM_SELECTED(OPTION_PRACTICE_ITEM1_SELECTED, 16, "practice_item", "_selected",
				index -> createPracticeItemProperty(index, true)),
		/** キーコンフィグ: 特定のデバイスだけを受け付ける入力待ち中(keyconfig_waiting_keyboard など) */
		KEYCONFIG_WAITING_SLOT(OPTION_KEYCONFIG_WAITING_KEYBOARD, 4, "keyconfig_waiting_slot", "",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.getCaptureSlot() == index)),
		KEYCONFIG_SHORTCUT_ROW(OPTION_KEYCONFIG_SHORTCUT_ROW1, KeyConfiguration.SHORTCUT_VISIBLE_ROWS, "keyconfig_shortcut", "",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.isEditingShortcuts()
								&& keyconfig.hasShortcutRow(index))),
		KEYCONFIG_SHORTCUT_ROW_SELECTED(OPTION_KEYCONFIG_SHORTCUT_ROW1_SELECTED, KeyConfiguration.SHORTCUT_VISIBLE_ROWS,
				"keyconfig_shortcut", "_selected",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.isEditingShortcuts()
								&& keyconfig.isShortcutRowSelected(index))),
		KEYCONFIG_KEY(OPTION_KEYCONFIG_KEY1, KeyConfiguration.KEY_ROWS, "keyconfig_key", "",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.hasKey(index))),
		KEYCONFIG_KEY_SELECTED(OPTION_KEYCONFIG_KEY1_SELECTED, KeyConfiguration.KEY_ROWS, "keyconfig_key", "_selected",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.isKeySelected(index))),
		KEYCONFIG_KEY_WAITING(OPTION_KEYCONFIG_KEY1_WAITING, KeyConfiguration.KEY_ROWS, "keyconfig_key", "_waiting",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.isKeyWaiting(index))),
		KEYCONFIG_ROW(OPTION_KEYCONFIG_ROW1, KeyConfiguration.LIST_ROWS, "keyconfig_row", "",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.hasListRow(index))),
		KEYCONFIG_ROW_SELECTED(OPTION_KEYCONFIG_ROW1_SELECTED, KeyConfiguration.LIST_ROWS, "keyconfig_row", "_selected",
				index -> new DrawProperty(DrawProperty.TYPE_NO_STATIC,
						state -> state instanceof KeyConfiguration keyconfig && keyconfig.isListRowSelected(index)));

		private final int firstId;
		private final String prefix;
		private final String suffix;
		private final BooleanProperty[] properties;

		BooleanPropertyPattern(int firstId, int count, String prefix, String suffix,
				java.util.function.IntFunction<BooleanProperty> factory) {
			this.firstId = firstId;
			this.prefix = prefix;
			this.suffix = suffix;
			this.properties = new BooleanProperty[count];
			for (int index = 0; index < count; index++) {
				properties[index] = factory.apply(index);
			}
		}

		private BooleanProperty getById(int id) {
			int index = id - firstId;
			return index >= 0 && index < properties.length ? properties[index] : null;
		}

		private BooleanProperty getByName(String name) {
			if (name == null || !name.startsWith(prefix) || !name.endsWith(suffix)) {
				return null;
			}
			int end = name.length() - suffix.length();
			if (end <= prefix.length()) {
				return null;
			}
			try {
				int index = Integer.parseInt(name.substring(prefix.length(), end)) - 1;
				return index >= 0 && index < properties.length ? properties[index] : null;
			} catch (NumberFormatException e) {
				return null;
			}
		}

		private static BooleanProperty get(int id) {
			for (BooleanPropertyPattern pattern : values()) {
				BooleanProperty property = pattern.getById(id);
				if (property != null) {
					return property;
				}
			}
			return null;
		}

		private static BooleanProperty get(String name) {
			for (BooleanPropertyPattern pattern : values()) {
				BooleanProperty property = pattern.getByName(name);
				if (property != null) {
					return property;
				}
			}
			return null;
		}
	}

	private static DrawProperty createCourseDataConstraintProperty(CourseData.CourseDataConstraint constraint) {
		return new DrawProperty(DrawProperty.TYPE_NO_STATIC,(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).existsConstraint(constraint) : false));
	}

	private static DrawProperty createCourseStageProperty(int index) {
		return new DrawProperty(DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT, (state) -> {
			final CourseData course = state.resource.getCourseData();
			final int courseIndex = state.resource.getCourseIndex();
			return course != null && index == courseIndex && index != course.getSong().length - 1;
		});
	}

	private static DrawProperty createCourseFinalStageProperty() {
		return new DrawProperty(DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT, (state) -> {
			final CourseData course = state.resource.getCourseData();
			final int courseIndex = state.resource.getCourseIndex();
			return course != null && courseIndex == course.getSong().length - 1;
		});
	}

	private static class DrawProperty extends DrawConditionProperty {

		public final BProperty bool;

		public DrawProperty(BProperty type, BProperty bool) {
			super(type);
			this.bool = bool;
		}

		@Override
		public boolean get(MainState state) {
			return bool.get(state);
		}
	}

	private interface BProperty {
		public boolean get(MainState state);
	}

	private static abstract class DrawConditionProperty implements BooleanProperty {

		public final BProperty type;

		public static final BProperty TYPE_NO_STATIC = (state) -> (false);
		public static final BProperty TYPE_STATIC_WITHOUT_MUSICSELECT = (state) -> !(state instanceof MusicSelector);
		public static final BProperty TYPE_STATIC_PLAYSTYLE = (state) -> !(state instanceof MusicSelector)
				&& !(state instanceof MusicResult result && result.canSwitchPlayStyle());
		public static final BProperty TYPE_STATIC_ON_RESULT = state -> state instanceof CourseResult
				|| (state instanceof MusicResult result && !result.canSwitchScoreDisplay());
		public static final BProperty TYPE_STATIC_ALL = (state) -> (true);

		public DrawConditionProperty(BProperty type) {
			this.type = type;
		}

		@Override
		public boolean isStatic(MainState state) {
			return type.get(state);
		}

	}
	
	/**
	 * プレイスタイル(LR2 の OPTION 10〜13 用)
	 */
	enum PlayStyle {
		SINGLE, DOUBLE, BATTLE;
	}

	/**
	 * 現在の状態のプレイスタイル。プレイ・リザルトはプレイした内容、それ以外(選曲・決定)は
	 * 選択中の譜面のモードと KEY MODE CONVERT の設定から決める
	 */
	static PlayStyle playStyle(MainState state) {
		if (state instanceof BMSPlayer bp) {
			if (bp.isBattle()) {
				return PlayStyle.BATTLE;
			}
			return bp.getMode() != null && bp.getMode().player == 2 ? PlayStyle.DOUBLE : PlayStyle.SINGLE;
		}
		if (state instanceof AbstractResult) {
			if (KeyModeConvert.isBattle(state.resource.getReplayData())) {
				return PlayStyle.BATTLE;
			}
			final var model = state.resource.getBMSModel();
			return model != null && model.getMode() != null && model.getMode().player == 2 ? PlayStyle.DOUBLE : PlayStyle.SINGLE;
		}
		Mode mode = null;
		if (state instanceof MusicSelector selector) {
			if (selector.getSelectedBar() instanceof SongBar song && song.getSongData() != null) {
				mode = modeOf(song.getSongData().getMode());
			}
		} else if (state.resource.getSongdata() != null) {
			mode = modeOf(state.resource.getSongdata().getMode());
		}
		KeyModeConvert.Setting setting = state.resource.getPlayerConfig().getKeyModeConvertSetting();
		if (state instanceof MusicDecide && state.resource.getChartOption() != null) {
			setting = KeyModeConvert.Setting.fromReplay(state.resource.getChartOption(), setting);
		}
		final KeyModeConvert convert = setting.convert();
		if (mode == null) {
			return convert == KeyModeConvert.BATTLE ? PlayStyle.BATTLE : PlayStyle.SINGLE;
		}
		final Mode converted = convert.target(mode);
		if (converted != null && convert == KeyModeConvert.BATTLE) {
			return PlayStyle.BATTLE;
		}
		return (converted != null ? converted : mode).player == 2 ? PlayStyle.DOUBLE : PlayStyle.SINGLE;
	}

	private static Mode modeOf(int id) {
		for (Mode mode : Mode.values()) {
			if (mode.id == id) {
				return mode;
			}
		}
		return null;
	}

	/**
	 * POOR BGA の表示時間中か(LR2 の OPTION 247/248, 267/268)。プレイ中以外は表示時間中・時間外のどちらでもない
	 */
	private static DrawProperty createPoorLayer(final int player, final boolean showing) {
		return new DrawProperty(DrawConditionProperty.TYPE_NO_STATIC, (state) -> {
			if (!(state instanceof BMSPlayer bp) || !bp.isPlayerReady()
					|| (player == 1 && !bp.getJudgeManager().isBattle())) {
				return false;
			}
			return bp.isPoorLayerShowing(player) == showing;
		});
	}

	/**
	 * リザルトの 2P(BATTLE の 2P、それ以外はターゲット)のランク。区切りは 1P と同じ
	 */
	private static DrawProperty createResult2PRank(int rank) {
		final int[] values = { 0, 6, 9, 12, 15, 18, 21, 24, 28 };
		final int low = values[rank];
		final int high = values[rank + 1];
		return new DrawProperty(DrawConditionProperty.TYPE_NO_STATIC, (state) -> {
			if (!(state instanceof AbstractResult) || !TargetProperty.isTargetAvailable(state)) {
				return false;
			}
			final float rate = state.getScoreDataProperty().getRivalScoreRate();
			return rate >= low / 27.0f && (high > 27 || rate < high / 27.0f);
		});
	}

	private static DrawProperty createNowJudge(final int player, final int type) {
		return new DrawProperty(DrawConditionProperty.TYPE_NO_STATIC, (state) -> {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				AbstractJudgeManager judge = bp.getJudgeManager();
				if (type == 0) {
					return judge.getNowJudge(player) == 1;
				} else if (type >= 3) {
					// 3:GREAT 4:GOOD 5:BAD 6:POOR 7:空POOR (LR2 の OPTION 242〜246, 262〜266)
					return judge.getNowJudge(player) == type - 1;
				} else if (type == 1) {
					return judge.getNowJudge(player) > 1 && judge.getRecentJudgeTiming(player) > 0;
				} else {
					return judge.getNowJudge(player) > 1 && judge.getRecentJudgeTiming(player) < 0;
				}
			}
			return false;
		});

	}

	private static DrawProperty createSplitNowJudge(int region, boolean scratch, boolean early) {
		return new DrawProperty(DrawConditionProperty.TYPE_NO_STATIC, state -> {
			if (state instanceof BMSPlayer player && player.isPlayerReady()) {
				var judgement = player.getJudgeManager().getSplitJudgement(region, scratch);
				return judgement != null && judgement.rank() > 1
						&& (early ? judgement.timingMs() > 0 : judgement.timingMs() < 0);
			}
			return false;
		});
	}

	private static class SongDataBooleanProperty extends DrawConditionProperty {

		public final Predicate<SongData> bool;

		public SongDataBooleanProperty(Predicate<SongData> bool) {
			super(TYPE_STATIC_WITHOUT_MUSICSELECT);
			this.bool = bool;
		}

		@Override
		public boolean get(MainState state) {
			final SongData model = state.resource.getSongdata();
			return model != null && bool.test(model);
		}
	}

	private static class SelectedBarClearDrawCondition extends DrawProperty {

		public SelectedBarClearDrawCondition(final ClearType type) {
			super(TYPE_NO_STATIC, (state) -> {
				if(state instanceof MusicSelector) {
					ScoreData score = state.getScoreDataProperty().getScoreData();
					return score != null ? score.getClear() == type.id : false; 
				}
				return false;				
			});
		}
	}

	private static DrawProperty createNowRank(int rank) {
		final int[] values = { 0, 6, 9, 12, 15, 18, 21, 24, 28 };
		final int low = values[rank];
		final int high = values[rank + 1];
		return new DrawProperty(DrawConditionProperty.TYPE_STATIC_ON_RESULT, (state) -> {
			final ScoreDataProperty score = state.getScoreDataProperty();
			return score.qualifyNowRank(low) && (high > 27 ? true : !score.qualifyNowRank(high));
		});
	}

	/**
	 * BATTLE の 2P の現在のランク(1P の {@link #createNowRank} と同じ区切り)。BATTLE 以外は false
	 */
	private static DrawProperty createBattle2PRank(int rank) {
		final int[] values = { 0, 6, 9, 12, 15, 18, 21, 24, 28 };
		final int low = values[rank];
		final int high = values[rank + 1];
		return new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			if (!(state instanceof BMSPlayer bp) || !bp.isPlayerReady() || !bp.getJudgeManager().isBattle()) {
				return false;
			}
			final ScoreData score = bp.getJudgeManager().getScoreData(1);
			if (score.getNotes() == 0) {
				return false;
			}
			final double maximum = score.getRuleProgressMaximum(score.getPassnotes());
			final double rate = maximum == 0 ? 1.0 : score.getRuleScore() / maximum;
			return rate >= low / 27.0 && (high > 27 || rate < high / 27.0);
		});
	}

	/**
	 * BATTLE の 2P のゲージの種類。BATTLE 以外は Integer.MIN_VALUE
	 */
	private static int battle2PGaugeType(MainState state) {
		return state instanceof BMSPlayer bp && bp.isPlayerReady() && bp.getJudgeManager().isBattle()
				? bp.getGauge(1).getType() : Integer.MIN_VALUE;
	}

	private static DrawProperty createBestRank(int rank) {
		final int[] values = { 0, 6, 9, 12, 15, 18, 21, 24, 28 };
		final int low = values[rank];
		final int high = values[rank + 1];
		return new DrawProperty(DrawConditionProperty.TYPE_STATIC_ON_RESULT, (state) -> {
			final ScoreDataProperty score = state.getScoreDataProperty();
			return score.qualifyBestRank(low) && (high > 27 ? true : !score.qualifyBestRank(high));
		});
	}

	private static class GaugeDrawCondition extends DrawConditionProperty {

		private final float low;
		private final float high;

		public GaugeDrawCondition(int range) {
			super(TYPE_STATIC_ON_RESULT);
			low = (range) * 0.1f;
			high = (range + 1) * 0.1f;
		}

		@Override
		public boolean get(MainState state) {
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				final Gauge gauge = bp.getGauge().getGauge();
				return gauge.getValue() >= low * gauge.getProperty().max
						&& gauge.getValue() < high * gauge.getProperty().max;
			}
			return false;
		}

	}

	private static class TrophyDrawCondition extends DrawProperty {

		public TrophyDrawCondition(final SongTrophy trophy) {
			super(state -> TYPE_STATIC_WITHOUT_MUSICSELECT.get(state)
					&& !(state instanceof MusicResult result && result.canSwitchScoreDisplay()), (state) -> {
				final ScoreData score = state.getScoreDataProperty().getScoreData();
				return score != null && score.getTrophy() != null && score.getTrophy().indexOf(trophy.character) >= 0;				
			});
		}
	}

	private static DrawProperty createReplayProperty(final int index, final int type) {
		return new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			if (state instanceof MusicSelector) {
				final Bar current = ((MusicSelector) state).getSelectedBar();
				return (current instanceof SelectableBar)
						&& index >= 0 && index < MusicSelector.REPLAY
						&& (type == 0 ? ((SelectableBar) current).existsReplay(index)
								: !((SelectableBar) current).existsReplay(index));
			} else if (state instanceof AbstractResult) {
				return ((AbstractResult) state).getReplayStatus(index) == (type == 0 ? AbstractResult.ReplayStatus.EXIST
						: (type == 1 ? AbstractResult.ReplayStatus.NOT_EXIST : AbstractResult.ReplayStatus.SAVED));
			}
			return false;				
		});
	}
	
	public enum BooleanType {

		keyconfig_page_9key(OPTION_KEYCONFIG_PAGE_9KEY, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.getLr2Page() == 1),
		keyconfig_page_5key(OPTION_KEYCONFIG_PAGE_5KEY, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.getLr2Page() == 2),
		keyconfig_mode_5keys(OPTION_KEYCONFIG_MODE_5KEYS, keyConfigMode(0)),
		keyconfig_mode_7keys(OPTION_KEYCONFIG_MODE_5KEYS + 1, keyConfigMode(1)),
		keyconfig_mode_9keys(OPTION_KEYCONFIG_MODE_5KEYS + 2, keyConfigMode(2)),
		keyconfig_mode_10keys(OPTION_KEYCONFIG_MODE_5KEYS + 3, keyConfigMode(3)),
		keyconfig_mode_14keys(OPTION_KEYCONFIG_MODE_5KEYS + 4, keyConfigMode(4)),
		keyconfig_mode_24keys(OPTION_KEYCONFIG_MODE_5KEYS + 5, keyConfigMode(5)),
		keyconfig_mode_24keys_double(OPTION_KEYCONFIG_MODE_24KEYS_DOUBLE, keyConfigMode(6)),
		keyconfig_2p_side(OPTION_KEYCONFIG_2P_SIDE, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.isEditingRightSide()),
		keyconfig_waiting_input(OPTION_KEYCONFIG_WAITING_INPUT, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.isWaitingInput()),
		keyconfig_device_selecting(OPTION_KEYCONFIG_DEVICE_SELECTING, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.isSelectingDevice()),
		keyconfig_shortcut_editor(OPTION_KEYCONFIG_SHORTCUT_EDITOR, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.isEditingShortcuts()),
		keyconfig_shortcut_capturing(OPTION_KEYCONFIG_SHORTCUT_CAPTURING, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.isCapturingShortcut()),
		keyconfig_controller2(OPTION_KEYCONFIG_CONTROLLER2, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof KeyConfiguration keyconfig && keyconfig.hasController2()),
		result_level_review_editable(OPTION_RESULT_LEVEL_REVIEW_EDITABLE, DrawProperty.TYPE_NO_STATIC,
				state -> state instanceof MusicResult result && result.getEditableLevelReview() != null),
		table_song(OPTION_TABLE_SONG, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getTablename().length() != 0)),
		randomselectbar(OPTION_RANDOMSELECTBAR, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedBar() instanceof ExecutableBar : false)),
		randomcoursebar(OPTION_RANDOMCOURSEBAR, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedBar() instanceof RandomCourseBar : false)),
		playablebar(OPTION_PLAYABLEBAR, DrawProperty.TYPE_NO_STATIC,
				(state) -> {
					if(state instanceof MusicSelector) {
						Bar selected = ((MusicSelector) state).getSelectedBar();
						return ((selected instanceof SongBar) && ((SongBar)selected).getSongData().getPath() != null) ||
								((selected instanceof GradeBar) && ((GradeBar)selected).existsAllSongs()) ||
								((selected instanceof RandomCourseBar) && ((RandomCourseBar)selected).existsAllSongs()) ||
								(selected instanceof ExecutableBar);
					}
					return false;
				}),
		not_compare_rival(OPTION_NOT_COMPARE_RIVAL, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector selector) ? selector.getRival() == null || !selector.canCompareRival() : false)),
		compare_rival(OPTION_COMPARE_RIVAL, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector selector) ? selector.getRival() != null && selector.canCompareRival() : false)),
		select_bar_not_played(OPTION_SELECT_BAR_NOT_PLAYED, DrawProperty.TYPE_NO_STATIC,
				(state) -> {
					if(state instanceof MusicSelector) {
						Bar current = ((MusicSelector) state).getSelectedBar();
						ScoreData score = state.getScoreDataProperty().getScoreData();
						return (current instanceof SongBar || current instanceof GradeBar)
								&& (score == null || (score != null && score.getClear() == NoPlay.id));
					}
					return false;
				}),
		disable_save_score(OPTION_DISABLE_SAVE_SCORE, DrawProperty.TYPE_NO_STATIC,
				// TODO select, decide時の実装
				(state) -> (!(state instanceof MusicResult result ? result.isDisplayScoreUpdateAllowed() : state.resource.isUpdateScore()))),
		enable_save_score(OPTION_ENABLE_SAVE_SCORE, DrawProperty.TYPE_NO_STATIC,
				// TODO select, decide時の実装
				(state) -> (state instanceof MusicResult result ? result.isDisplayScoreUpdateAllowed() : state.resource.isUpdateScore())),
		no_save_clear(OPTION_NO_SAVE_CLEAR, DrawProperty.TYPE_NO_STATIC,
				// TODO 未実装
				(state) -> (state instanceof MusicResult result ? result.isDisplayScoreUpdateAllowed() : state.resource.isUpdateScore())),

			bgaoff(40, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT, state -> (!state.resource.getBMSResource().isBGAOn())),
			bgaon(41, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT, state -> (state.resource.getBMSResource().isBGAOn())),
		gauge_groove(42, DrawProperty.TYPE_NO_STATIC, (state) -> {
			int type = Integer.MIN_VALUE;
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				type = bp.getGauge().getType();
			} else if (state instanceof AbstractResult) {
				type = ((AbstractResult) state).getGaugeType();
			}
			if (type != Integer.MIN_VALUE)
				return type <= 2;
			return false;
		}),
		gauge_hard(43, DrawProperty.TYPE_NO_STATIC, (state) -> {
			int type = Integer.MIN_VALUE;
			if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
				type = bp.getGauge().getType();
			} else if (state instanceof AbstractResult) {
				type = ((AbstractResult) state).getGaugeType();
			}
			if (type != Integer.MIN_VALUE)
				return type >= 3;
			return false;			
		}),
		autoplay_on(33, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? state.resource.getPlayMode().mode == BMSPlayerMode.Mode.AUTOPLAY : false)),
		autoplay_off(32, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? state.resource.getPlayMode().mode != BMSPlayerMode.Mode.AUTOPLAY : false)),
		replay_off(82, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? state.resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY || state.resource.getPlayMode().mode == BMSPlayerMode.Mode.PRACTICE : false)),
		replay_playing(84, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? state.resource.getPlayMode().mode == BMSPlayerMode.Mode.REPLAY : false)),
		state_practice(OPTION_STATE_PRACTICE, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? ((BMSPlayer) state).getState() == BMSPlayer.STATE_PRACTICE : false)),
		now_loading(80, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? ((BMSPlayer) state).getState() == BMSPlayer.STATE_PRELOAD : false)),
		loaded(81, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer) ? ((BMSPlayer) state).getState() != BMSPlayer.STATE_PRELOAD : false)),

		song_no_text(174, new SongDataBooleanProperty(model -> !model.hasDocument())),
		song_text(175, new SongDataBooleanProperty(model -> model.hasDocument())),
		chart_no_ln(172, new SongDataBooleanProperty(model -> !model.hasAnyLongNote())),
		chart_ln(173, new SongDataBooleanProperty(model -> model.hasAnyLongNote())),
		song_no_bga(170, new SongDataBooleanProperty(model -> !model.hasBGA())),
		song_bga(171, new SongDataBooleanProperty(model -> model.hasBGA())),
		chart_no_randomsequence(178, new SongDataBooleanProperty(model -> !model.hasRandomSequence())),
		chart_randomsequence(179, new SongDataBooleanProperty(model -> model.hasRandomSequence())),
		chart_no_bpmchange(176, new SongDataBooleanProperty(model -> model.getMinbpm() == model.getMaxbpm())),
		chart_bpmchange(177, new SongDataBooleanProperty(model -> model.getMinbpm() < model.getMaxbpm())),
		chart_bpmstop(1177, new SongDataBooleanProperty(model -> model.isBpmstop())),
		// Not static: the play-time check may update the flags after the screen starts.
		chart_resource_complete(OPTION_RESOURCE_COMPLETE, DrawConditionProperty.TYPE_NO_STATIC, state -> {
			final SongData song = state.resource.getSongdata();
			return song != null && song.isResourceChecked()
					&& (song.getContent() & SongData.CONTENT_MISSING_RESOURCE) == 0;
		}),
		chart_resource_missing(OPTION_RESOURCE_MISSING, DrawConditionProperty.TYPE_NO_STATIC, state -> {
			final SongData song = state.resource.getSongdata();
			return song != null && (song.getContent() & SongData.CONTENT_MISSING_RESOURCE) != 0;
		}),
		chart_resource_sound_missing(OPTION_RESOURCE_SOUND_MISSING, DrawConditionProperty.TYPE_NO_STATIC, state -> {
			final SongData song = state.resource.getSongdata();
			return song != null && song.hasMissingSound();
		}),
		chart_resource_bga_missing(OPTION_RESOURCE_BGA_MISSING, DrawConditionProperty.TYPE_NO_STATIC, state -> {
			final SongData song = state.resource.getSongdata();
			return song != null && song.hasMissingBGA();
		}),
		chart_difficulty_0(150, new SongDataBooleanProperty(model -> model.getDifficulty() <= 0 || model.getDifficulty() > 5)),
		chart_difficulty_1(151, new SongDataBooleanProperty(model -> model.getDifficulty() == 1)),
		chart_difficulty_2(152, new SongDataBooleanProperty(model -> model.getDifficulty() == 2)),
		chart_difficulty_3(153, new SongDataBooleanProperty(model -> model.getDifficulty() == 3)),
		chart_difficulty_4(154, new SongDataBooleanProperty(model -> model.getDifficulty() == 4)),
		chart_difficulty_5(155, new SongDataBooleanProperty(model -> model.getDifficulty() == 5)),
		chart_judge_veryhard(180, new SongDataBooleanProperty(model -> model.getJudge() == 0 || (model.getJudge() >= 10 && model.getJudge() < 35))),
		chart_judge_hard(181, new SongDataBooleanProperty(model -> model.getJudge() == 1 || (model.getJudge() >= 35 && model.getJudge() < 60))),
		chart_judge_normal(182, new SongDataBooleanProperty(model -> model.getJudge() == 2 || (model.getJudge() >= 60 && model.getJudge() < 85))),
		chart_judge_easy(183, new SongDataBooleanProperty(model -> model.getJudge() == 3 || (model.getJudge() >= 85 && model.getJudge() < 110))),
		chart_judge_veryeasy(184, new SongDataBooleanProperty(model -> model.getJudge() == 4 || model.getJudge() >= 110)),
		
		chart_7key(160, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.BEAT_7K.id))),
		chart_5key(161, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.BEAT_5K.id))),
		chart_14key(162, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.BEAT_14K.id))),
		chart_10key(163, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.BEAT_10K.id))),
		chart_9key(164, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.POPN_9K.id))),
		
		select_bar_failed(OPTION_SELECT_BAR_FAILED, new SelectedBarClearDrawCondition(Failed)),
		select_bar_assist_easy(OPTION_SELECT_BAR_ASSIST_EASY_CLEARED, new SelectedBarClearDrawCondition(AssistEasy)),
		select_bar_light_assist_easy(OPTION_SELECT_BAR_LIGHT_ASSIST_EASY_CLEARED, new SelectedBarClearDrawCondition(LightAssistEasy)),
		select_bar_easy(OPTION_SELECT_BAR_EASY_CLEARED, new SelectedBarClearDrawCondition(Easy)),
		select_bar_normal(OPTION_SELECT_BAR_NORMAL_CLEARED, new SelectedBarClearDrawCondition(Normal)),
		select_bar_hard(OPTION_SELECT_BAR_HARD_CLEARED, new SelectedBarClearDrawCondition(Hard)),
		select_bar_exhard(OPTION_SELECT_BAR_EXHARD_CLEARED, new SelectedBarClearDrawCondition(ExHard)),
		select_bar_fullcombo(OPTION_SELECT_BAR_FULL_COMBO_CLEARED, new SelectedBarClearDrawCondition(FullCombo)),
		select_bar_perfect(OPTION_SELECT_BAR_PERFECT_CLEARED, new SelectedBarClearDrawCondition(Perfect)),
		select_bar_max(OPTION_SELECT_BAR_MAX_CLEARED, new SelectedBarClearDrawCondition(Max)),

		replaydata_exist_1(OPTION_REPLAYDATA, createReplayProperty(0, 0)),
		replaydata_exist_2(OPTION_REPLAYDATA2, createReplayProperty(1, 0)),
		replaydata_exist_3(OPTION_REPLAYDATA3, createReplayProperty(2, 0)),
		replaydata_exist_4(OPTION_REPLAYDATA4, createReplayProperty(3, 0)),
		replaydata_no_1(OPTION_NO_REPLAYDATA, createReplayProperty(0, 1)),
		replaydata_no_2(OPTION_NO_REPLAYDATA2, createReplayProperty(1, 1)),
		replaydata_no_3(OPTION_NO_REPLAYDATA3, createReplayProperty(2, 1)),
		replaydata_no_4(OPTION_NO_REPLAYDATA4, createReplayProperty(3, 1)),
		replaydata_saved_1(OPTION_REPLAYDATA_SAVED, createReplayProperty(0, 2)),
		replaydata_saved_2(OPTION_REPLAYDATA2_SAVED, createReplayProperty(1, 2)),
		replaydata_saved_3(OPTION_REPLAYDATA3_SAVED, createReplayProperty(2, 2)),
		replaydata_saved_4(OPTION_REPLAYDATA4_SAVED, createReplayProperty(3, 2)),
		
		select_replaydata_1(OPTION_SELECT_REPLAYDATA, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedReplay() == 0 : false))),
		select_replaydata_2(OPTION_SELECT_REPLAYDATA2, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedReplay() == 1 : false))),
		select_replaydata_3(OPTION_SELECT_REPLAYDATA3, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedReplay() == 2 : false))),
		select_replaydata_4(OPTION_SELECT_REPLAYDATA4, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedReplay() == 3 : false))),


		select_panel1(21, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 1),
		select_panel2(22, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 2),
		select_panel3(23, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 3),
		select_panel4(24, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 4),
		select_panel5(25, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 5),
		select_panel6(26, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 6),
		select_panel7(27, DrawProperty.TYPE_NO_STATIC,
				state -> state.getPanelState() == 7),
		select_somgbar(2, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedBar() instanceof SongBar : false)),
		select_folderbar(1, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedBar() instanceof DirectoryBar : false)),
		select_coursebar(3, DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector) state).getSelectedBar() instanceof GradeBar : false)),

		course_class(OPTION_GRADEBAR_CLASS,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.CLASS)),
		course_mirror(OPTION_GRADEBAR_MIRROR,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.MIRROR)),
		course_random(OPTION_GRADEBAR_RANDOM,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.RANDOM)),
		course_nospeed(OPTION_GRADEBAR_NOSPEED,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.NO_SPEED)),
		course_nogood(OPTION_GRADEBAR_NOGOOD,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.NO_GOOD)),
		course_nogreat(OPTION_GRADEBAR_NOGREAT,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.NO_GREAT)),
		course_gauge_lr2(OPTION_GRADEBAR_GAUGE_LR2,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.GAUGE_LR2)),
		course_gauge_5keys(OPTION_GRADEBAR_GAUGE_5KEYS,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.GAUGE_5KEYS)),
		course_gauge_7keys(OPTION_GRADEBAR_GAUGE_7KEYS,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.GAUGE_7KEYS)),
		course_gauge_9keys(OPTION_GRADEBAR_GAUGE_9KEYS,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.GAUGE_9KEYS)),
		course_gauge_24keys(OPTION_GRADEBAR_GAUGE_24KEYS, createCourseDataConstraintProperty(CourseData.CourseDataConstraint.GAUGE_24KEYS)),
		course_ln(OPTION_GRADEBAR_LN,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.LN)),
		course_cn(OPTION_GRADEBAR_CN,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.CN)),
		course_hcn(OPTION_GRADEBAR_HCN,createCourseDataConstraintProperty(CourseData.CourseDataConstraint.HCN)),
		course_stage1(OPTION_COURSE_STAGE1, createCourseStageProperty(0)),
		course_stage2(OPTION_COURSE_STAGE2, createCourseStageProperty(1)),
		course_stage3(OPTION_COURSE_STAGE3, createCourseStageProperty(2)),
		course_stage4(OPTION_COURSE_STAGE4, createCourseStageProperty(3)),
		course_stage_final(OPTION_COURSE_STAGE_FINAL, createCourseFinalStageProperty()),
		mode_course(OPTION_MODE_COURSE, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getCourseData() != null)),

		stagefile(191, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getStagefile() != null)),
		no_stagefile(190, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getStagefile() == null)),
		backbmp(195, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getBackbmp() != null)),
		no_backbmp(194, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getBackbmp() == null)),
		banner(193, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getBanner() != null)),
		no_banner(192, DrawProperty.TYPE_STATIC_WITHOUT_MUSICSELECT,
				(state) -> (state.resource.getBMSResource().getBanner() == null)),

		judge_1p_perfect(241, createNowJudge(0, 0)),
		judge_1p_early(1242, createNowJudge(0, 1)),
		judge_1p_late(1243, createNowJudge(0, 2)),
		judge_2p_perfect(261, createNowJudge(1, 0)),
		judge_2p_early(1262, createNowJudge(1, 1)),
		judge_2p_late(1263, createNowJudge(1, 2)),
		judge_3p_perfect(361, createNowJudge(2, 0)),
		judge_3p_early(1362, createNowJudge(2, 1)),
		judge_3p_late(1363, createNowJudge(2, 2)),
		judge_1p_great(OPTION_1P_GREAT, createNowJudge(0, 3)),
		judge_1p_good(OPTION_1P_GOOD, createNowJudge(0, 4)),
		judge_1p_bad(OPTION_1P_BAD, createNowJudge(0, 5)),
		judge_1p_poor(OPTION_1P_POOR, createNowJudge(0, 6)),
		judge_1p_miss(OPTION_1P_MISS, createNowJudge(0, 7)),
		judge_2p_great(OPTION_2P_GREAT, createNowJudge(1, 3)),
		judge_2p_good(OPTION_2P_GOOD, createNowJudge(1, 4)),
		judge_2p_bad(OPTION_2P_BAD, createNowJudge(1, 5)),
		judge_2p_poor(OPTION_2P_POOR, createNowJudge(1, 6)),
		judge_2p_miss(OPTION_2P_MISS, createNowJudge(1, 7)),
		judge_3p_great(OPTION_3P_GREAT, createNowJudge(2, 3)),
		judge_3p_good(OPTION_3P_GOOD, createNowJudge(2, 4)),
		judge_3p_bad(OPTION_3P_BAD, createNowJudge(2, 5)),
		judge_3p_poor(OPTION_3P_POOR, createNowJudge(2, 6)),
		judge_3p_miss(OPTION_3P_MISS, createNowJudge(2, 7)),
		poorbga_1p_off(OPTION_1P_POORBGA_OFF, createPoorLayer(0, false)),
		poorbga_1p_on(OPTION_1P_POORBGA_ON, createPoorLayer(0, true)),
		poorbga_2p_off(OPTION_2P_POORBGA_OFF, createPoorLayer(1, false)),
		poorbga_2p_on(OPTION_2P_POORBGA_ON, createPoorLayer(1, true)),
		playstyle_double(OPTION_PLAYSTYLE_DOUBLE, DrawProperty.TYPE_STATIC_PLAYSTYLE,
				(state) -> playStyle(state) == PlayStyle.DOUBLE),
		playstyle_battle(OPTION_PLAYSTYLE_BATTLE, DrawProperty.TYPE_STATIC_PLAYSTYLE,
				(state) -> playStyle(state) == PlayStyle.BATTLE),
		playstyle_double_or_battle(OPTION_PLAYSTYLE_DOUBLE_OR_BATTLE, DrawProperty.TYPE_STATIC_PLAYSTYLE,
				(state) -> playStyle(state) != PlayStyle.SINGLE),
		playstyle_battle_or_ghost_battle(OPTION_PLAYSTYLE_BATTLE_OR_GHOST_BATTLE, DrawProperty.TYPE_STATIC_PLAYSTYLE,
				(state) -> playStyle(state) == PlayStyle.BATTLE),
		judge_k1_early(OPTION_1P_KEYS_EARLY, createSplitNowJudge(0, false, true)),
		judge_k1_late(OPTION_1P_KEYS_LATE, createSplitNowJudge(0, false, false)),
		judge_k2_early(OPTION_2P_KEYS_EARLY, createSplitNowJudge(1, false, true)),
		judge_k2_late(OPTION_2P_KEYS_LATE, createSplitNowJudge(1, false, false)),
		judge_k3_early(OPTION_3P_KEYS_EARLY, createSplitNowJudge(2, false, true)),
		judge_k3_late(OPTION_3P_KEYS_LATE, createSplitNowJudge(2, false, false)),
		judge_s1_early(OPTION_1P_SCRATCH_EARLY, createSplitNowJudge(0, true, true)),
		judge_s1_late(OPTION_1P_SCRATCH_LATE, createSplitNowJudge(0, true, false)),
		judge_s2_early(OPTION_2P_SCRATCH_EARLY, createSplitNowJudge(1, true, true)),
		judge_s2_late(OPTION_2P_SCRATCH_LATE, createSplitNowJudge(1, true, false)),
		judge_s3_early(OPTION_3P_SCRATCH_EARLY, createSplitNowJudge(2, true, true)),
		judge_s3_late(OPTION_3P_SCRATCH_LATE, createSplitNowJudge(2, true, false)),
		
		judge_perfect_exist(OPTION_PERFECT_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(0, true) + state.getJudgeCount(0, false) > 0))),
		judge_great_exist(OPTION_GREAT_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(1, true) + state.getJudgeCount(1, false) > 0))),
		judge_good_exist(OPTION_GOOD_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(2, true) + state.getJudgeCount(2, false) > 0))),
		judge_bad_exist(OPTION_BAD_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(3, true) + state.getJudgeCount(3, false) > 0))),
		judge_poor_exist(OPTION_POOR_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(4, true) + state.getJudgeCount(4, false) > 0))),
		judge_miss_exist(OPTION_MISS_EXIST, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT,
				(state) -> (state.getJudgeCount(5, true) + state.getJudgeCount(5, false) > 0))),
		
		lanecover1_changing(OPTION_LANECOVER1_CHANGING, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> (state.main.getInputProcessor().startPressed() || state.main.getInputProcessor().isSelectPressed()))),
		lanecover1_on(OPTION_LANECOVER1_ON, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer bp && bp.isPlayerReady()) ? bp.getLanerender().getPlayConfig().isEnablelanecover() : false))),
		lift1_on(OPTION_LIFT1_ON, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer bp && bp.isPlayerReady()) ? bp.getLanerender().getPlayConfig().isEnablelift() : false))),
		hidden1_on(OPTION_HIDDEN1_ON, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer bp && bp.isPlayerReady()) ? bp.getLanerender().getPlayConfig().isEnablehidden() : false))),
		border_or_more_1p(OPTION_1P_BORDER_OR_MORE, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> ((state instanceof BMSPlayer bp && bp.isPlayerReady()) ? bp.getGauge().getGauge().isQualified() : false))),

		gauge_1p_0_10(OPTION_1P_0_9, new GaugeDrawCondition(0)),
		gauge_1p_10_20(OPTION_1P_10_19, new GaugeDrawCondition(1)),
		gauge_1p_20_30(OPTION_1P_20_29, new GaugeDrawCondition(2)),
		gauge_1p_30_40(OPTION_1P_30_39, new GaugeDrawCondition(3)),
		gauge_1p_40_50(OPTION_1P_40_49, new GaugeDrawCondition(4)),
		gauge_1p_50_60(OPTION_1P_50_59, new GaugeDrawCondition(5)),
		gauge_1p_60_70(OPTION_1P_60_69, new GaugeDrawCondition(6)),
		gauge_1p_70_80(OPTION_1P_70_79, new GaugeDrawCondition(7)),
		gauge_1p_80_90(OPTION_1P_80_89, new GaugeDrawCondition(8)),
		gauge_1p_90_100(OPTION_1P_90_99, new GaugeDrawCondition(9)),
		gauge_1p_100(OPTION_1P_100, new GaugeDrawCondition(10)),
		rank_1p_aaa(200, createNowRank(7)),
		rank_1p_aa(201, createNowRank(6)),
		rank_1p_a(202, createNowRank(5)),
		rank_1p_b(203, createNowRank(4)),
		rank_1p_c(204, createNowRank(3)),
		rank_1p_d(205, createNowRank(2)),
		rank_1p_e(206, createNowRank(1)),
		rank_1p_f(207, createNowRank(0)),
		rank_2p_aaa(OPTION_2P_AAA, createBattle2PRank(7)),
		rank_2p_aa(OPTION_2P_AA, createBattle2PRank(6)),
		rank_2p_a(OPTION_2P_A, createBattle2PRank(5)),
		rank_2p_b(OPTION_2P_B, createBattle2PRank(4)),
		rank_2p_c(OPTION_2P_C, createBattle2PRank(3)),
		rank_2p_d(OPTION_2P_D, createBattle2PRank(2)),
		rank_2p_e(OPTION_2P_E, createBattle2PRank(1)),
		rank_2p_f(OPTION_2P_F, createBattle2PRank(0)),
		gauge_groove_2p(OPTION_GAUGE_GROOVE_2P, DrawProperty.TYPE_NO_STATIC, (state) -> {
			final int type = battle2PGaugeType(state);
			return type != Integer.MIN_VALUE && type <= 2;
		}),
		gauge_hard_2p(OPTION_GAUGE_HARD_2P, DrawProperty.TYPE_NO_STATIC, (state) -> {
			final int type = battle2PGaugeType(state);
			return type != Integer.MIN_VALUE && type >= 3;
		}),
		gauge_ex_2p(OPTION_GAUGE_EX_2P, DrawProperty.TYPE_NO_STATIC, (state) -> {
			final int type = battle2PGaugeType(state);
			return type == 0 || type == 1 || type == 4 || type == 5 || type == 7 || type == 8;
		}),
		rank_result_1p_aaa(OPTION_RESULT_AAA_1P, createNowRank(7)),
		rank_result_1p_aa(OPTION_RESULT_AA_1P, createNowRank(6)),
		rank_result_1p_a(OPTION_RESULT_A_1P, createNowRank(5)),
		rank_result_1p_b(OPTION_RESULT_B_1P, createNowRank(4)),
		rank_result_1p_c(OPTION_RESULT_C_1P, createNowRank(3)),
		rank_result_1p_d(OPTION_RESULT_D_1P, createNowRank(2)),
		rank_result_1p_e(OPTION_RESULT_E_1P, createNowRank(1)),
		rank_result_1p_f(OPTION_RESULT_F_1P, createNowRank(0)),
		rank_result_2p_aaa(OPTION_RESULT_AAA_2P, createResult2PRank(7)),
		rank_result_2p_aa(OPTION_RESULT_AA_2P, createResult2PRank(6)),
		rank_result_2p_a(OPTION_RESULT_A_2P, createResult2PRank(5)),
		rank_result_2p_b(OPTION_RESULT_B_2P, createResult2PRank(4)),
		rank_result_2p_c(OPTION_RESULT_C_2P, createResult2PRank(3)),
		rank_result_2p_d(OPTION_RESULT_D_2P, createResult2PRank(2)),
		rank_result_2p_e(OPTION_RESULT_E_2P, createResult2PRank(1)),
		rank_result_2p_f(OPTION_RESULT_F_2P, createResult2PRank(0)),
		// リザルトの 1P/2P の入れ替え(LR2 の #FLIPRESULT)は行わないので、常に「無効」
		resultflip_disabled(OPTION_DISABLE_RESULTFLIP, DrawProperty.TYPE_STATIC_ALL, (state) -> true),
		resultflip_enabled(OPTION_ENABLE_RESULTFLIP, DrawProperty.TYPE_STATIC_ALL, (state) -> false),
		rank_now_1p_aaa(340, createNowRank(7)),
		rank_now_1p_aa(341, createNowRank(6)),
		rank_now_1p_a(342, createNowRank(5)),
		rank_now_1p_b(343, createNowRank(4)),
		rank_now_1p_c(344, createNowRank(3)),
		rank_now_1p_d(345, createNowRank(2)),
		rank_now_1p_e(346, createNowRank(1)),
		rank_now_1p_f(347, createNowRank(0)),
		rank_best_1p_aaa(320, createBestRank(7)),
		rank_best_1p_aa(321, createBestRank(6)),
		rank_best_1p_a(322, createBestRank(5)),
		rank_best_1p_b(323, createBestRank(4)),
		rank_best_1p_c(324, createBestRank(3)),
		rank_best_1p_d(325, createBestRank(2)),
		rank_best_1p_e(326, createBestRank(1)),
		rank_best_1p_f(327, createBestRank(0)),
		rank_aaa(OPTION_AAA, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(24)))),
		rank_aa(OPTION_AA, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(21)))),
		rank_a(OPTION_A, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(18)))),
		rank_b(OPTION_B, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(15)))),
		rank_c(OPTION_C, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(12)))),
		rank_d(OPTION_D, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(9)))),
		rank_e(OPTION_E, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(6)))),
		rank_f(OPTION_F, new DrawProperty(DrawProperty.TYPE_STATIC_ON_RESULT, (state) -> (state.getScoreDataProperty().qualifyRank(0)))),
		update_score(OPTION_UPDATE_SCORE, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getRuleScore() > result.getDisplayOldScore().getRuleScore())),
		draw_score(OPTION_DRAW_SCORE, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getRuleScore() == result.getDisplayOldScore().getRuleScore())),
		update_maxcombo(OPTION_UPDATE_MAXCOMBO, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getCombo() > result.getDisplayOldScore().getCombo())),
		draw_maxcombo(OPTION_DRAW_MAXCOMBO, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getCombo() == result.getDisplayOldScore().getCombo())),
		update_misscount(OPTION_UPDATE_MISSCOUNT, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getMinbp() < result.getDisplayOldScore().getMinbp())),
		draw_misscount(OPTION_DRAW_MISSCOUNT, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result
						&& result.getDisplayScore() != null && result.getDisplayOldScore() != null
						&& result.getDisplayScore().getMinbp() == result.getDisplayOldScore().getMinbp())),
		update_scorerank(OPTION_UPDATE_SCORERANK, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> (state.getScoreDataProperty().getNowRate() > state.getScoreDataProperty().getBestScoreRate()))),
		draw_scorerank(OPTION_DRAW_SCORERANK, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> (state.getScoreDataProperty().getNowRate() == state.getScoreDataProperty().getBestScoreRate()))),
		update_target(OPTION_UPDATE_TARGET, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result && bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
						&& result.getDisplayScore() != null
						&& result.getDisplayScore().getRuleScore() > state.getScoreDataProperty().getRivalScore())),
		draw_target(OPTION_DRAW_TARGET, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				(state) -> state instanceof AbstractResult result && bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
						&& result.getDisplayScore() != null
						&& result.getDisplayScore().getRuleScore() == state.getScoreDataProperty().getRivalScore())),

		result_clear(OPTION_RESULT_CLEAR,new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			final ScoreData score = state instanceof MusicResult result ? result.getDisplayScore() : state.resource.getScoreData();
			final ScoreData cscore = state.resource.getCourseScoreData();
			return score != null && score.getClear() != Failed.id && (cscore == null || cscore.getClear() != Failed.id);
		})),
		result_fail(OPTION_RESULT_FAIL,new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			final ScoreData score = state instanceof MusicResult result ? result.getDisplayScore() : state.resource.getScoreData();
			final ScoreData cscore = state.resource.getCourseScoreData();
			return (score != null && score.getClear() == Failed.id) || (cscore != null && cscore.getClear() == Failed.id);
		})),
		result_1pwin(352,DrawProperty.TYPE_NO_STATIC,
				(state) -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
						&& state.getScoreDataProperty().getNowEXScore() > state.getScoreDataProperty().getRivalScore()),
		result_2pwin(353,DrawProperty.TYPE_NO_STATIC,
				(state) -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
						&& state.getScoreDataProperty().getNowEXScore() < state.getScoreDataProperty().getRivalScore()),
		result_draw(354,DrawProperty.TYPE_NO_STATIC,
				(state) -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
						&& state.getScoreDataProperty().getNowEXScore() == state.getScoreDataProperty().getRivalScore()),

		ir_offline(50, DrawProperty.TYPE_STATIC_ALL, (state) -> (state.main.getIRStatus().length == 0)),
		ir_online(51, DrawProperty.TYPE_STATIC_ALL, (state) -> (state.main.getIRStatus().length > 0)),
		ir_no_player(OPTION_IR_NOPLAYER, new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			if(state instanceof MusicSelector) {
				final RankingData irc = ((MusicSelector)state).getCurrentRankingData();
				return irc != null && irc.getState() == RankingData.FINISH && irc.getTotalPlayer() == 0;
			}
			return false;
		})),
		ir_failed(OPTION_IR_FAILED,new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			if(state instanceof MusicSelector) {
				final RankingData irc = ((MusicSelector)state).getCurrentRankingData();
				return irc != null && irc.getState() == RankingData.FAIL;
			}
			return false;
		})),		
		ir_busy(OPTION_IR_BUSY, new DrawProperty(DrawProperty.TYPE_NO_STATIC, (state) -> {
			if(state instanceof MusicSelector) {
				final RankingData irc = ((MusicSelector)state).getCurrentRankingData();
				return irc != null && irc.getState() == RankingData.ACCESS;
			}
			return false;
		})),
		ir_waiting(OPTION_IR_WAITING, new DrawProperty(DrawProperty.TYPE_NO_STATIC,	
				(state) -> ((state instanceof MusicSelector) ? ((MusicSelector)state).getCurrentRankingData() == null : false))),
		
		chart_24key(1160, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.KEYBOARD_24K.id))),
		chart_48key(1161, new SongDataBooleanProperty((model) -> (model.getMode() == Mode.KEYBOARD_24K_DOUBLE.id))),
		gauge_ex(1046, new DrawConditionProperty(DrawConditionProperty.TYPE_NO_STATIC) {
			@Override
			public boolean get(MainState state) {
				int type = Integer.MIN_VALUE;
				if (state instanceof BMSPlayer bp && bp.isPlayerReady()) {
					type = bp.getGauge().getType();
				} else if (state instanceof AbstractResult) {
					type = ((AbstractResult) state).getGaugeType();
				}
				if (type != Integer.MIN_VALUE)
					return type == 0 || type == 1 || type == 4 || type == 5 || type == 7 || type == 8;
				return false;
			}
		}),
		
		trophy_gauge_easy(OPTION_CLEAR_EASY, new TrophyDrawCondition(SongTrophy.EASY)),
		trophy_gauge_normal(OPTION_CLEAR_GROOVE, new TrophyDrawCondition(SongTrophy.GROOVE)),
		trophy_gauge_hard(OPTION_CLEAR_HARD, new TrophyDrawCondition(SongTrophy.HARD)),
		trophy_gauge_exhard(OPTION_CLEAR_EXHARD, new TrophyDrawCondition(SongTrophy.EXHARD)),
		trophy_option_normal(OPTION_CLEAR_NORMAL, new TrophyDrawCondition(SongTrophy.NORMAL)),
		trophy_option_mirror(OPTION_CLEAR_MIRROR, new TrophyDrawCondition(SongTrophy.MIRROR)),
		trophy_option_random(OPTION_CLEAR_RANDOM, new TrophyDrawCondition(SongTrophy.RANDOM)),
		trophy_option_rrandom(OPTION_CLEAR_RRANDOM, new TrophyDrawCondition(SongTrophy.R_RANDOM)),
		trophy_option_srandom(OPTION_CLEAR_SRANDOM, new TrophyDrawCondition(SongTrophy.S_RANDOM)),
		trophy_option_spiral(OPTION_CLEAR_SPIRAL, new TrophyDrawCondition(SongTrophy.SPIRAL)),
		trophy_option_hrandom(OPTION_CLEAR_HRANDOM, new TrophyDrawCondition(SongTrophy.H_RANDOM)),
		trophy_option_allscr(OPTION_CLEAR_ALLSCR, new TrophyDrawCondition(SongTrophy.ALL_SCR)),
		trophy_option_exrandom(OPTION_CLEAR_EXRANDOM, new TrophyDrawCondition(SongTrophy.EX_RANDOM)),
		trophy_option_exsrandom(OPTION_CLEAR_EXSRANDOM, new TrophyDrawCondition(SongTrophy.EX_S_RANDOM)),

		/** キーコンフィグ画面では LR2 互換の 7KEY ページ({@link SkinProperty#OPTION_KEYCONFIG_PAGE_7KEY}) */
		constant(OPTION_CONSTANT, new DrawProperty(DrawProperty.TYPE_NO_STATIC,
				state -> {
					if (state instanceof KeyConfiguration keyconfig) {
						return keyconfig.getLr2Page() == 0;
					}
					if (state instanceof MusicSelector || state instanceof MusicDecide || state instanceof BMSPlayer || state instanceof AbstractResult) {
						final PlayConfig pc = PlayConfigPropertyResolver.get(state);
						return pc != null && pc.isEnableConstant();
					}
					return false;
				})),

		;
		/**
		 * property ID
		 */
		private final int id;
		/**
		 * StringProperty
		 */
		private final BooleanProperty property;
		
		private static BooleanProperty keyConfigMode(int mode) {
			return new DrawProperty(DrawProperty.TYPE_NO_STATIC,
					state -> state instanceof KeyConfiguration keyconfig && keyconfig.getModeIndex() == mode);
		}

		private BooleanType(int id, BooleanProperty property) {
			this.id = id;
			this.property = property;
		}

		private BooleanType(int id, BProperty type, BProperty bool) {
			this.id = id;
			this.property = new DrawProperty(type, bool);
		}

	}

	static void describe(SkinApiCatalog catalog) {
		for (var t : BooleanType.values()) catalog.add(OPTION, t.id, t.name());
		for (var p : BooleanPropertyPattern.values()) {
			for (int i = 0; i < p.properties.length; i++)
				catalog.add(OPTION, p.firstId + i, p.prefix + (i + 1) + p.suffix);
		}
	}
}

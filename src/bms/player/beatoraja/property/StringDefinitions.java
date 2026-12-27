package bms.player.beatoraja.property;

import bms.player.beatoraja.skin.property.*;
import static bms.player.beatoraja.skin.property.SkinApiCatalog.Kind.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.select.RandomStageData;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.pattern.RandomLuck;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.DirectoryBar;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.select.bar.RandomCourseBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import com.badlogic.gdx.utils.IntMap;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;

import static bms.player.beatoraja.skin.SkinProperty.*;

/**
 * StringPropertyのFactoryクラス
 * 
 * @author exch
 */
public class StringDefinitions {

	/**
	 * property IDに対応するStringPropertyを返す
	 * 
	 * @param id property ID
	 * @return 対応するStringProperty
	 */
	public static StringProperty getStringProperty(final int id) {
		StringProperty property = StringPropertyPattern.get(id);
		if (property != null) {
			return property;
		}
		StringType type = StringType.get(id);
		return type != null ? type.property : null;
	}
	
	/**
	 * property nameに対応するStringPropertyを返す
	 * 
	 * @param name property name
	 * @return 対応するStringProperty
	 */
	public static StringProperty getStringProperty(final String name) {
		StringProperty property = StringPropertyPattern.get(name);
		if (property != null) {
			return property;
		}
		StringType type = StringType.get(name);
		return type != null ? type.property : null;
	}

	public static StringWriter getStringWriter(final int id) {
		StringType type = StringType.get(id);
		return type != null ? type.writer : null;
	}

	public static StringWriter getStringWriter(final String name) {
		StringType type = StringType.get(name);
		return type != null ? type.writer : null;
	}

	private static SongData selectedReviewChart(MainState state) {
		if (state instanceof MusicResult result) {
			var review = result.getEditableLevelReview();
			return review != null ? review.song() : null;
		}
		return state instanceof MusicSelector selector && selector.getSelectedBar() instanceof SongBar bar
				&& bar.existsSong() && !bar.getSongData().getSha256().isEmpty() ? bar.getSongData() : null;
	}

	private static void writeReviewLevel(GameContext main, SongDatabaseAccessor database, SongData song, int lnmode, String input) {
		if (input == null) return;
		String value = input.strip();
		if (value.length() > 1024) return;
		try {
			BigDecimal decimal = value.isEmpty() ? BigDecimal.ZERO : new BigDecimal(value);
			double level = decimal.doubleValue();
			if (decimal.signum() >= 0 && Double.isFinite(level) && (level != 0 || decimal.signum() == 0)
					&& level != song.getSongReview().getLevelreview()
					&& database.setSongReviewLevel(song, level) && main != null) {
				main.syncReviewLevel(song.getSha256(), level, lnmode);
			}
		} catch (NumberFormatException ignored) {
		}
	}

	private static final class ReviewLevelWriter implements StringWriter {
		@Override
		public void set(MainState state, String value) {
			StringWriter bound = bind(state);
			if (bound != null) bound.set(state, value);
		}

		@Override
		public StringWriter bind(MainState state) {
			if (state instanceof MusicResult result) {
				var target = result.getEditableLevelReview();
				if (target == null) return null;
				GameContext main = result.main;
				return (owner, value) -> writeReviewLevel(main, main.getSongDatabase(), target.song(), target.lnmode(), value);
			}
			SongData song = selectedReviewChart(state);
			if (song == null) return null;
			SongDatabaseAccessor database = ((MusicSelector) state).getSongDatabase();
			if (database == null) return null;
			GameContext main = state.main;
			int lnmode = main != null ? main.getReviewLnMode(song) : 0;
			return (owner, value) -> writeReviewLevel(main, database, song, lnmode, value);
		}
	}

	private static StringProperty keyText(int key, int slot) {
		return state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getKeyText(key, slot) : "";
	}

	private static StringProperty listRowText(int line, int slot) {
		return state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getListRowText(line, slot) : "";
	}

	/**
	 * Groups numbered String properties by their ID range and skin-facing name pattern.
	 */
	private enum StringPropertyPattern {
		/** 行 n の割り当て名(名前 key1-54 のみ。数値 ID 40-47 は LR2 互換のスロット) */
		KEY(-1, 54, StringType::createKeyname, new NamePattern("key", "")),
		/** LR2互換: 選択中キーの割り当てスロット #0-#7 の割り当て名 */
		KEYCONFIG_SLOT(STRING_KEYCONFIG_SLOT1, KeyConfiguration.SLOT_COUNT,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getSlotText(index) : "",
				new NamePattern("keyconfig_slot", "")),
		KEYCONFIG_SHORTCUT_LABEL(STRING_KEYCONFIG_SHORTCUT_ROW1_LABEL, KeyConfiguration.SHORTCUT_VISIBLE_ROWS,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getShortcutRowLabel(index) : "",
				new NamePattern("keyconfig_shortcut", "_label")),
		KEYCONFIG_SHORTCUT_BINDING(STRING_KEYCONFIG_SHORTCUT_ROW1_BINDING, KeyConfiguration.SHORTCUT_VISIBLE_ROWS,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getShortcutRowBinding(index) : "",
				new NamePattern("keyconfig_shortcut", "_binding")),
		KEYCONFIG_SHORTCUT_SCOPE(STRING_KEYCONFIG_SHORTCUT_ROW1_SCOPE, KeyConfiguration.SHORTCUT_VISIBLE_ROWS,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getShortcutRowScope(index) : "",
				new NamePattern("keyconfig_shortcut", "_scope")),
		KEYCONFIG_KEY_LABEL(STRING_KEYCONFIG_KEY1_LABEL, KeyConfiguration.KEY_ROWS,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getKeyLabel(index) : "",
				new NamePattern("keyconfig_key", "_label")),
		KEYCONFIG_KEY_KEYBOARD(STRING_KEYCONFIG_KEY1_KEYBOARD, KeyConfiguration.KEY_ROWS,
				index -> keyText(index, KeyConfiguration.SLOT_KEYBOARD), new NamePattern("keyconfig_key", "_keyboard")),
		KEYCONFIG_KEY_CONTROLLER1(STRING_KEYCONFIG_KEY1_CONTROLLER1, KeyConfiguration.KEY_ROWS,
				index -> keyText(index, KeyConfiguration.SLOT_CONTROLLER1), new NamePattern("keyconfig_key", "_controller1")),
		KEYCONFIG_KEY_CONTROLLER2(STRING_KEYCONFIG_KEY1_CONTROLLER2, KeyConfiguration.KEY_ROWS,
				index -> keyText(index, KeyConfiguration.SLOT_CONTROLLER2), new NamePattern("keyconfig_key", "_controller2")),
		KEYCONFIG_KEY_MIDI(STRING_KEYCONFIG_KEY1_MIDI, KeyConfiguration.KEY_ROWS,
				index -> keyText(index, KeyConfiguration.SLOT_MIDI), new NamePattern("keyconfig_key", "_midi")),
		KEYCONFIG_ROW_LABEL(STRING_KEYCONFIG_ROW1_LABEL, KeyConfiguration.LIST_ROWS,
				index -> state -> state instanceof KeyConfiguration keyconfig ? keyconfig.getListRowLabel(index) : "",
				new NamePattern("keyconfig_row", "_label")),
		KEYCONFIG_ROW_KEYBOARD(STRING_KEYCONFIG_ROW1_KEYBOARD, KeyConfiguration.LIST_ROWS,
				index -> listRowText(index, KeyConfiguration.SLOT_KEYBOARD), new NamePattern("keyconfig_row", "_keyboard")),
		KEYCONFIG_ROW_CONTROLLER1(STRING_KEYCONFIG_ROW1_CONTROLLER1, KeyConfiguration.LIST_ROWS,
				index -> listRowText(index, KeyConfiguration.SLOT_CONTROLLER1), new NamePattern("keyconfig_row", "_controller1")),
		KEYCONFIG_ROW_CONTROLLER2(STRING_KEYCONFIG_ROW1_CONTROLLER2, KeyConfiguration.LIST_ROWS,
				index -> listRowText(index, KeyConfiguration.SLOT_CONTROLLER2), new NamePattern("keyconfig_row", "_controller2")),
		KEYCONFIG_ROW_MIDI(STRING_KEYCONFIG_ROW1_MIDI, KeyConfiguration.LIST_ROWS,
				index -> listRowText(index, KeyConfiguration.SLOT_MIDI), new NamePattern("keyconfig_row", "_midi")),
		SKIN_CATEGORY(STRING_SKIN_CUSTOMIZE_CATEGORY1, 10, StringType::createSkincategory, new NamePattern("skincategory", "")),
		SKIN_ITEM(STRING_SKIN_CUSTOMIZE_ITEM1, 10, StringType::createSkinitem, new NamePattern("skinitem", "")),
		RANKING_NAME(STRING_RANKING1_NAME, 10, StringType::createRankingname, new NamePattern("rankingname", "")),
		COURSE_TITLE(STRING_COURSE1_TITLE, 10, StringType::createCoursetitle, new NamePattern("coursetitle", "")),
		TARGET_NAME_PREVIOUS(200, 10, index -> StringType.createTargetname(index - 10),
				new NamePattern("targetnamep", "", value -> 10 - value)),
		TARGET_NAME_NEXT(210, 10, index -> StringType.createTargetname(index + 1), new NamePattern("targetnamen", "")),
		PRACTICE_ITEM(STRING_PRACTICE_ITEM1, 16,
				index -> state -> state instanceof BMSPlayer player
						? player.getPracticeConfiguration().getVisibleItemText(index) : "",
				new NamePattern("practice_item", "")),
		PRACTICE_ITEM_LABEL(STRING_PRACTICE_ITEM_LABEL1, 16,
				index -> state -> state instanceof BMSPlayer player
						? player.getPracticeConfiguration().getVisibleItemLabel(index) : "",
				new NamePattern("practice_item", "_label"), new NamePattern("practice_item_label", "")),
		PRACTICE_ITEM_VALUE(STRING_PRACTICE_ITEM_VALUE1, 16,
				index -> state -> state instanceof BMSPlayer player
						? player.getPracticeConfiguration().getVisibleItemValue(index) : "",
				new NamePattern("practice_item", "_value"), new NamePattern("practice_item_value", ""));

		private static final StringPropertyPattern[] PATTERNS = values();
		private static final IntMap<StringProperty> BY_ID = new IntMap<>();

		static {
			// Preserve declaration-order precedence if ranges overlap.
			for (StringPropertyPattern pattern : PATTERNS) {
				if (pattern.firstId < 0) continue; // 名前でだけ参照できる
				for (int index = 0; index < pattern.properties.length; index++) {
					int id = pattern.firstId + index;
					if (!BY_ID.containsKey(id)) BY_ID.put(id, pattern.properties[index]);
				}
			}
		}

		private final int firstId;
		private final StringProperty[] properties;
		private final NamePattern[] namePatterns;

		StringPropertyPattern(int firstId, int count, IntFunction<StringProperty> propertyFactory, NamePattern... namePatterns) {
			this.firstId = firstId;
			this.properties = new StringProperty[count];
			for (int index = 0; index < count; index++) {
				properties[index] = propertyFactory.apply(index);
			}
			this.namePatterns = namePatterns;
		}

		private StringProperty getByName(String name) {
			for (NamePattern namePattern : namePatterns) {
				int index = namePattern.getIndex(name);
				if (index >= 0 && index < properties.length) {
					return properties[index];
				}
			}
			return null;
		}

		private static StringProperty get(int id) {
			return BY_ID.get(id);
		}

		private static StringProperty get(String name) {
			for (StringPropertyPattern pattern : PATTERNS) {
				StringProperty property = pattern.getByName(name);
				if (property != null) {
					return property;
				}
			}
			return null;
		}

		private record NamePattern(String prefix, String suffix, IntUnaryOperator indexMapper) {
			private NamePattern(String prefix, String suffix) {
				this(prefix, suffix, value -> value - 1);
			}

			private int getIndex(String name) {
				if (name == null || !name.startsWith(prefix) || !name.endsWith(suffix)) {
					return -1;
				}
				int end = name.length() - suffix.length();
				if (end <= prefix.length()) {
					return -1;
				}
				try {
					return indexMapper.applyAsInt(Integer.parseInt(name.substring(prefix.length(), end)));
				} catch (NumberFormatException e) {
					return -1;
				}
			}
		}
	}
	
    private static String noteVisibilityLabel(MainState state, int side) {
        var config = PlayConfigPropertyResolver.get(state, side);
        return config != null ? bms.player.beatoraja.play.NoteVisibility.of(config.getNoteVisibility()).label() : "";
    }

	private static String randomLuckLabel(MainState state) {
		if (state instanceof BMSPlayer || state instanceof MusicResult) {
			// LUCK の対象でなければ空
			final ReplayData info = IntegerDefinitions.randomLuckInformation(state);
			return info != null && info.randomLuckPercent > 0
					? RandomLuck.get(info.randomLuck).label(info.randomLuckPercent) : "";
		}
		final ReplayData info = IntegerDefinitions.randomLuckInformation(state);
		return RandomLuck.get(info != null ? info.randomLuck : state.resource.getPlayerConfig().getRandomLuck()).label();
	}

	private static String scoringRuleName(MainState state, boolean configured) {
		bms.player.beatoraja.play.SecondaryScoringRule rule;
		if (state instanceof MusicSelector selector) {
			rule = selector.getSelectedPrimaryScoringRule(configured);
		} else if (state instanceof BMSPlayer || state instanceof MusicResult || state instanceof CourseResult) {
			// A course uses one rule for all songs rather than a per-key-mode primary setting.
			if (state instanceof CourseResult || state.resource.getCourseBMSModels() != null)
				return state.resource.getPrimaryScoringSelection().effective().displayName();
			var selection = state.resource.getPrimaryScoringSelection();
			rule = configured ? selection.requested() : selection.effective();
		} else {
			return "";
		}
		return rule != null ? rule.displayName() : "";
	}

	public enum StringType {
        note_visibility1p(STRING_NOTE_VISIBILITY_1P, state -> noteVisibilityLabel(state, 0)),
        note_visibility2p(STRING_NOTE_VISIBILITY_2P, state -> noteVisibilityLabel(state, 1)),
		primary_scoring_rule(STRING_PRIMARY_SCORING_RULE, state -> scoringRuleName(state, false)),
		display_scoring_rule(STRING_DISPLAY_SCORING_RULE, state -> state instanceof MusicResult result
				? result.getDisplayScoringRuleName() : scoringRuleName(state, false)),
		configured_primary_scoring_rule(STRING_CONFIGURED_PRIMARY_SCORING_RULE, state -> scoringRuleName(state, true)),
		scoring_rule(STRING_SCORING_RULE, state -> state instanceof MusicResult result ? result.getDisplayScoringSummary() : ""),
		keyconfig_mode(STRING_KEYCONFIG_MODE, keyConfig(KeyConfiguration::getModeName)),
		keyconfig_target(STRING_KEYCONFIG_TARGET, keyConfig(KeyConfiguration::getTargetName)),
		keyconfig_controller1(STRING_KEYCONFIG_CONTROLLER1, keyConfig(keyconfig -> keyconfig.getControllerName(0))),
		keyconfig_controller2(STRING_KEYCONFIG_CONTROLLER2, keyConfig(keyconfig -> keyconfig.getControllerName(1))),
		keyconfig_input_device(STRING_KEYCONFIG_INPUT_DEVICE, keyConfig(KeyConfiguration::getInputDevice)),
		keyconfig_status(STRING_KEYCONFIG_STATUS, keyConfig(KeyConfiguration::getStatus)),
		keyconfig_musicselect_input(STRING_KEYCONFIG_MUSICSELECT_INPUT, keyConfig(KeyConfiguration::getMusicSelectInputName)),
		keyconfig_position(STRING_KEYCONFIG_POSITION, keyConfig(KeyConfiguration::getPosition)),
		keyconfig_shortcut_status(STRING_KEYCONFIG_SHORTCUT_STATUS, keyConfig(KeyConfiguration::getShortcutStatus)),
		keyconfig_shortcut_position(STRING_KEYCONFIG_SHORTCUT_POSITION, keyConfig(KeyConfiguration::getShortcutPosition)),
		primary_scoring_details(STRING_PRIMARY_SCORING_DETAILS, state -> state instanceof MusicResult result ? result.getPrimaryScoringDetails() : ""),
		
		rival(1, (state) -> {
			if (state instanceof MusicSelector selector) {
				if (!selector.canCompareRival()) return "";
				final PlayerInformation rival = selector.getRival();
				return rival != null ? rival.getName() : "";
			} else if (state instanceof MusicDecide) {
				final ScoreData rival = state.resource.getRivalScoreData();
				return rival != null ? rival.getPlayer() : "";
			} else {
				if ((state instanceof BMSPlayer || state instanceof AbstractResult) && !TargetProperty.isTargetAvailable(state)) return "";
				final ScoreData rival = state.resource.getTargetScoreData();
				return rival != null ? rival.getPlayer() : "";
			}
		}),
		player(2, (state) -> (state.resource.getPlayerConfig().getName())),
		target(3, (state) -> {
			if (state instanceof MusicSelector selector) {
				String id = state.resource.getPlayerConfig().getTargetid();
				if (!selector.canCompareRival() && (id.startsWith("IR_") || id.startsWith("RIVAL_"))) return "";
				return TargetProperty.getTargetName(state.resource.getPlayerConfig().getTargetid());					
			} else {
				if ((state instanceof BMSPlayer || state instanceof AbstractResult) && !TargetProperty.isTargetAvailable(state)) return "";
				final ScoreData target = state.resource.getTargetScoreData();
				return target != null ? target.getPlayer() : "";
			}
		}),
		title(10, (state) -> {
			if (state instanceof MusicSelector selector && (selector.getSelectedBar() instanceof DirectoryBar
					|| selector.getSelectedBar() instanceof GradeBar || selector.getSelectedBar() instanceof RandomCourseBar)) {
				return selector.getSelectedBar().getTitle();
			} else if ((state instanceof MusicDecide || state instanceof CourseResult) && state.resource.getCoursetitle() != null) {
				return state.resource.getCoursetitle();						
			}
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getTitle() : "";
		}),
		subtitle(11, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getSubtitle() : "";
		}),
		fulltitle(12, (state) -> {
			if (state instanceof MusicSelector selector && (selector.getSelectedBar() instanceof DirectoryBar
					|| selector.getSelectedBar() instanceof GradeBar || selector.getSelectedBar() instanceof RandomCourseBar)) {
				return selector.getSelectedBar().getTitle();
			} else if ((state instanceof MusicDecide || state instanceof CourseResult) && state.resource.getCoursetitle() != null) {
				return state.resource.getCoursetitle();
			}
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getFullTitle() : "";
		}),
		genre(13, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getGenre() : "";
		}),
		artist(14, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getArtist() : "";
		}),
		subartist(15, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getSubartist() : "";
		}),
		fullartist(16, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getFullArtist() : "";
		}),
		levelreview(STRING_LEVELREVIEW, state -> {
			SongData song = selectedReviewChart(state);
			return song != null ? song.getSongReview().getLevelreviewText() : "";
		}, new ReviewLevelWriter()),
		searchword(30, (state) -> "", (state, value) -> {
			if (state instanceof MusicSelector selector) {
				selector.search(value);
			}
		}),
		mode(60, (state) -> state.resource.getPlayerConfig().getModeFilter().getDisplayName()),

		sort(61, (state) -> state.resource.getPlayerConfig().getSortid()),
		difficulty(62, (state) -> state.resource.getPlayerConfig().getDifficultyFilter().getDisplayName()),

		random_luck(STRING_RANDOM_LUCK, StringDefinitions::randomLuckLabel),
		chartreplication(86, (state) -> state.resource.getPlayerConfig().getChartReplicationMode()),

		skinname(50, (state) -> {
			if (state instanceof SkinConfiguration skinconfig) {
				return skinconfig.getSelectedSkinHeader() != null ? skinconfig.getSelectedSkinHeader().getName() : "";
			} else if(state.getSkin() != null && state.getSkin().header != null) {
				return state.getSkin().header.getName();
			}
			return "";
		}),
		skinauthor(51, (state) -> {
			if (state instanceof SkinConfiguration skinconfig) {
				return skinconfig.getSelectedSkinHeader() != null ? skinconfig.getSelectedSkinHeader().getAuthor() : "";
			} else if(state.getSkin() != null && state.getSkin().header != null) {
				return state.getSkin().header.getAuthor();
			}
			return "";
		}),
		directory(1000, (state) -> ((state instanceof MusicSelector selector) ? selector.getBarManager().getDirectoryString() : "")),
		tablename(1001, (state) -> (state.resource.getTablename())),
		tablelevel(1002, (state) -> (state.resource.getTablelevel())),
		tablefull(1003, (state) -> (state.resource.getTableFullname())),
		version(1010, (state) -> (state.main.getVersionName())),
		irname(1020, (state) -> {
			// ランキングやユーザー名と同じIRを示す。設定の先頭のIRは、ログインに失敗していることがある
			// The IR of the ranking and the user name; the first configured one may have failed to log in.
			final IRStatus[] ir = state.main.getIRStatus();
			if (ir.length > 0) {
				return ir[0].config.getIrname();
			}
			final IRConfig[] irconfig = state.resource.getPlayerConfig().getIrconfig();
			if (irconfig.length > 0) {
				return irconfig[0].getIrname();
			}
			return "";
		}),
		irUserName(1021, (state) -> {
			final IRStatus[] ir = state.main.getIRStatus();
			if (ir.length > 0) {
				return ir[0].player.name;
			}
			return "";
		}),
		songhashmd5(1030, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getMd5() : "";
		}),
		songhashsha256(1031, (state) -> {
			final SongData song = state.resource.getSongdata();
			return song != null ? song.getSha256() : "";
		}),
		;
		
		/**
		 * property ID
		 */
		private final int id;
		/**
		 * StringProperty
		 */
		private final StringProperty property;
		/**
		 * StringWriter
		 */
		private final StringWriter writer;

		public static final List<StringType> VALUES = Collections.unmodifiableList(Arrays.asList(StringType.values()));

		private static final IntMap<StringType> ID_MAP;
		private static final Map<String, StringType> NAME_MAP;

		static {
			ID_MAP = new IntMap<>(VALUES.size());
			NAME_MAP = new HashMap<>(VALUES.size());
			for (StringType type : VALUES) {
				ID_MAP.put(type.id, type);
				NAME_MAP.put(type.name(), type);
			}
		}

		public static StringType get(int id) {
			return ID_MAP.get(id);
		}

		public static StringType get(String name) {
			return NAME_MAP.get(name);
		}
		
		private StringType(int id, StringProperty property) {
			this(id, property, null);
		}

		private StringType(int id, StringProperty property, StringWriter writer) {
			this.id = id;
			this.property = property;
			this.writer = writer;
		}
		
		private static StringProperty createSkincategory(final int index) {
			return (state) -> {
				if (state instanceof SkinConfiguration) {
					return ((SkinConfiguration)state).getCategoryName(index);
				}
				return "";
			};
		}
		
		private static StringProperty createSkinitem(final int index) {
			return (state) -> {
				if (state instanceof SkinConfiguration) {
					return ((SkinConfiguration)state).getDisplayValue(index);
				}
				return "";
			};
		}
		
		private static StringProperty createRankingname(final int index) {
			return (state) -> {
				RankingData irc = null;
				int rankingOffset = 0;
				if (state instanceof MusicSelector selector) {
					irc =selector.getCurrentRankingData();
					rankingOffset = selector.getRankingOffset();
				}
				if (state instanceof AbstractResult result) {
					irc = result.getRankingData();
					rankingOffset = result.getRankingOffset();
				}
				IRScoreData score = irc != null ? irc.getScore(index + rankingOffset) : null;
				return score != null ? score.player : "";
			};

		}
		
		private static StringProperty createTargetname(final int index) {
			return (state) -> {
				String[] targets = TargetProperty.getTargets();
				int id = -1;
				for(int i = 0;i < targets.length;i++) {
					if(targets[i].equals(state.resource.getPlayerConfig().getTargetid())) {
						id = i;
						break;
					}
				}
				int offset = index >= 0 ? index : (targets.length + index);
				return id >= 0 ? TargetProperty.getTargetName(targets[(id + offset) % targets.length]) : "";
			};
		}
		
		private static StringProperty createCoursetitle(final int index) {
			return (state) -> {
				if (state instanceof MusicSelector selector) {
					final Bar bar = selector.getSelectedBar();
					if (bar instanceof GradeBar coursebar) {
						if (coursebar.getSongDatas().length > index) {
							SongData song = coursebar.getSongDatas()[index];
							final String songname = song != null && song.getTitle() != null ? song.getTitle()
									: "----";
							return song != null && song.getPath() != null ? songname : "(no song) " + songname;
						}
					} else if (bar instanceof RandomCourseBar randomcoursebar) {
						if (randomcoursebar.getCourseData().getStage().length > index) {
							RandomStageData stage = randomcoursebar.getCourseData().getStage()[index];
							final String stagename = stage != null && stage.getTitle() != null ? stage.getTitle()
									: "----";
							return stage != null ? stagename : "(no song) " + stagename;
						}
					}
				} else {
					CourseData course = state.resource.getCourseData();
					if (course != null && course.getSong().length > index && course.getSong()[index] != null) {
						return course.getSong()[index].getTitle();
					}
				}
				return "";
			};
		}
		
		private static StringProperty keyConfig(final java.util.function.Function<KeyConfiguration, String> getter) {
			return (state) -> state instanceof KeyConfiguration keyconfig ? getter.apply(keyconfig) : "";
		}

		private static StringProperty createKeyname(final int index) {
			return (state) -> {
				if (state instanceof KeyConfiguration keyconfig) {
					return keyconfig.getKeyAssign(index);
				}
				return "";
			};
		}		
	}

	static void describe(SkinApiCatalog catalog) {
		for (var t : StringType.values()) catalog.add(TEXT, t.id, t.name());
		for (var p : StringPropertyPattern.values()) {
			for (var pattern : p.namePatterns) {
				for (int n = 1; n <= p.properties.length; n++) {
					int i = pattern.indexMapper.applyAsInt(n);
					String name = pattern.prefix + n + pattern.suffix;
					if (pattern == p.namePatterns[0]) catalog.add(TEXT, p.firstId < 0 ? null : p.firstId + i, name);
					else catalog.alias(TEXT, p.firstId + i, name);
				}
			}
		}
	}
}

package bms.player.beatoraja.skin.property;

import static bms.player.beatoraja.skin.property.SkinApiCatalog.Kind.*;
import bms.player.beatoraja.audio.EffectControl;
import bms.player.beatoraja.audio.EqualizerControl;
import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.external.DesktopActions;
import bms.player.beatoraja.MainState.MainStateType;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.pattern.RandomLuck;
import bms.player.beatoraja.play.JudgeAlgorithm;
import bms.player.beatoraja.play.TargetProperty;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.select.ModeFilter;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.archive.SongArchives;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.MathUtils;

import static bms.player.beatoraja.SystemSoundManager.SoundType.OPTION_CHANGE;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.*;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * EventのFactoryクラス
 * 
 * @author excln
 */
public class EventFactory {

	private static void syncSongReviewFlags(SongData selected, SongData[] songs) {
		for (SongData song : songs) {
			if (selected.getSha256().equals(song.getSha256())) {
				selected.getSongReview().setFavorite(song.getSongReview().getFavorite());
				return;
			}
		}
	}
	
    private static BiConsumer<MainState, Integer> changeNoteVisibility(int side) {
        return (state, direction) -> {
            if (state instanceof MusicSelector selector) {
                PlayConfig config = selector.getSelectedBarPlayConfig(side);
                if (config != null) {
                    config.setNoteVisibility(Math.floorMod(config.getNoteVisibility() + (direction >= 0 ? 1 : -1), 4));
                    state.play(OPTION_CHANGE);
                }
            }
        };
    }


	/**
	 * ID指定によるイベント取得(組み込みまたはカスタムイベントとして登録したもの)
	 * 
	 * @param eventId イベントID
	 * @return イベントオブジェクト
	 */

	public static Event getEvent(int eventId) {
		Event registered = getRegisteredEvent(eventId);
		return registered != null ? registered : delegatedEvent(eventId);
	}

	private static Event delegatedEvent(int eventId) {
		return createTwoArgEvent((state, arg1, arg2) -> state.executeEvent(eventId, arg1, arg2), eventId);
	}

	/** Unlike getEvent(int), does not manufacture a fallback for arbitrary IDs. */
	public static Event getRegisteredEvent(int eventId) {
		Event patternEvent = EventPattern.get(eventId);
		if (patternEvent != null) {
			return patternEvent;
		}
		for(EventType t : EventType.values()) {
			if(t.id == eventId) {
				return t.event;
			}
		}

		return SkinPropertyMapper.isSkinSelectTypeId(eventId) || SkinPropertyMapper.isSkinCustomizeButton(eventId)
				? delegatedEvent(eventId) : null;
	}

	/**
	 * name指定によるイベント取得(組み込みまたはカスタムイベントとして登録したもの)
	 * 
	 * @param eventName イベント名称
	 * @return イベントオブジェクト
	 */
	public static Event getEvent(String eventName) {
		Event patternEvent = EventPattern.get(eventName);
		if (patternEvent != null) {
			return patternEvent;
		}
		for(EventType t : EventType.values()) {
			if(t.name().equals(eventName)) {
				return t.event;
			}
		}
		Integer id = SkinApiCatalog.id(EVENT, eventName);
		return id != null ? getRegisteredEvent(id) : null;
	}

	/**
	 * Groups numbered Events by their IDs and skin-facing name pattern.
	 */
	private enum EventPattern {
		/** 行 n を入力待ちにする(名前 keyassign1-54 のみ。数値 ID 101- は LR2 互換の割り当て対象ボタン) */
		KEY_ASSIGN(null, 54, "keyassign",
				(index, eventId) -> createZeroArgEvent(EventType.changeKeyAssign(index), eventId)),
		/** LR2互換: 割り当て対象を選ぶ(101-113: 1P, 121-133: 2P) */
		KEYCONFIG_TARGET(keyConfigTargetIds(), 26, "keyconfig_target",
				(index, eventId) -> createZeroArgEvent(state -> {
					if (state instanceof KeyConfiguration keyconfig) keyconfig.selectLr2Button(eventId);
				}, eventId)),
		/** LR2互換: 割り当てスロット #0-#7(150-157)へのデバイスを限定した入力待ち */
		KEYCONFIG_SLOT(numberedIds(SkinProperty.BUTTON_KEYCONFIG_SLOT1, KeyConfiguration.SLOT_COUNT), KeyConfiguration.SLOT_COUNT,
				"keyconfig_slot",
				(index, eventId) -> createZeroArgEvent(state -> {
					if (state instanceof KeyConfiguration keyconfig) keyconfig.startSlotAssign(index);
				}, eventId)),
		/** キーコンフィグ: 一覧の表示行を選ぶ(選択中の行なら入力待ち) */
		/** キーコンフィグ: キー(今のモードの行)を選ぶ(選択中のキーなら入力待ち) */
		KEYCONFIG_KEY(numberedIds(SkinProperty.BUTTON_KEYCONFIG_KEY1, KeyConfiguration.KEY_ROWS), "keyconfig_key",
				(index, eventId) -> createZeroArgEvent(state -> {
					if (state instanceof KeyConfiguration keyconfig) keyconfig.selectKey(index);
				}, eventId)),
		KEYCONFIG_KEY_KEYBOARD(keyAssignIds(SkinProperty.BUTTON_KEYCONFIG_KEY1_KEYBOARD), "keyconfig_key", "_keyboard",
				keyAssign(KeyConfiguration.SLOT_KEYBOARD)),
		KEYCONFIG_KEY_CONTROLLER1(keyAssignIds(SkinProperty.BUTTON_KEYCONFIG_KEY1_CONTROLLER1), "keyconfig_key", "_controller1",
				keyAssign(KeyConfiguration.SLOT_CONTROLLER1)),
		KEYCONFIG_KEY_CONTROLLER2(keyAssignIds(SkinProperty.BUTTON_KEYCONFIG_KEY1_CONTROLLER2), "keyconfig_key", "_controller2",
				keyAssign(KeyConfiguration.SLOT_CONTROLLER2)),
		KEYCONFIG_KEY_MIDI(keyAssignIds(SkinProperty.BUTTON_KEYCONFIG_KEY1_MIDI), "keyconfig_key", "_midi",
				keyAssign(KeyConfiguration.SLOT_MIDI)),
		KEYCONFIG_ROW(numberedIds(SkinProperty.BUTTON_KEYCONFIG_ROW1, KeyConfiguration.LIST_ROWS), "keyconfig_row",
				(index, eventId) -> createZeroArgEvent(state -> {
					if (state instanceof KeyConfiguration keyconfig) keyconfig.selectListRow(index);
				}, eventId)),
		KEYCONFIG_ROW_KEYBOARD(listRowAssignIds(SkinProperty.BUTTON_KEYCONFIG_ROW1_KEYBOARD), "keyconfig_keyboard",
				listRowAssign(KeyConfiguration.SLOT_KEYBOARD)),
		KEYCONFIG_ROW_CONTROLLER1(listRowAssignIds(SkinProperty.BUTTON_KEYCONFIG_ROW1_CONTROLLER1), "keyconfig_controller1_",
				listRowAssign(KeyConfiguration.SLOT_CONTROLLER1)),
		KEYCONFIG_ROW_CONTROLLER2(listRowAssignIds(SkinProperty.BUTTON_KEYCONFIG_ROW1_CONTROLLER2), "keyconfig_controller2_",
				listRowAssign(KeyConfiguration.SLOT_CONTROLLER2)),
		KEYCONFIG_ROW_MIDI(listRowAssignIds(SkinProperty.BUTTON_KEYCONFIG_ROW1_MIDI), "keyconfig_midi",
				listRowAssign(KeyConfiguration.SLOT_MIDI)),
		KEYCONFIG_SHORTCUT_ROW(numberedIds(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_ROW1, KeyConfiguration.SHORTCUT_VISIBLE_ROWS),
				"keyconfig_shortcut",
				(index, eventId) -> createZeroArgEvent(state -> {
					if (state instanceof KeyConfiguration keyconfig) keyconfig.selectShortcutRow(index);
				}, eventId)),
		PRACTICE_ITEM(numberedIds(SkinProperty.BUTTON_PRACTICE_ITEM1, 16), "practice_item",
				(index, eventId) -> createTwoArgEvent((state, arg1, arg2) -> state.executeEvent(eventId, arg1, arg2), eventId));

		/** 数値 ID。null なら名前でだけ参照できる */
		private final int[] ids;
		private final String namePrefix;
		private final String nameSuffix;
		private final Event[] events;

		EventPattern(int[] ids, String namePrefix, EventGenerator generator) {
			this(ids, ids.length, namePrefix, "", generator);
		}

		EventPattern(int[] ids, String namePrefix, String nameSuffix, EventGenerator generator) {
			this(ids, ids.length, namePrefix, nameSuffix, generator);
		}

		EventPattern(int[] ids, int count, String namePrefix, EventGenerator generator) {
			this(ids, count, namePrefix, "", generator);
		}

		EventPattern(int[] ids, int count, String namePrefix, String nameSuffix, EventGenerator generator) {
			this.ids = ids;
			this.namePrefix = namePrefix;
			this.nameSuffix = nameSuffix;
			this.events = new Event[count];
			for (int index = 0; index < count; index++) {
				events[index] = generator.create(index, ids != null ? ids[index] : Integer.MIN_VALUE);
			}
		}

		private Event getById(int eventId) {
			if (ids == null) {
				return null;
			}
			for (int index = 0; index < ids.length; index++) {
				if (ids[index] == eventId) {
					return events[index];
				}
			}
			return null;
		}

		private Event getByName(String name) {
			if (name == null || !name.startsWith(namePrefix) || !name.endsWith(nameSuffix)
					|| name.length() <= namePrefix.length() + nameSuffix.length()) {
				return null;
			}
			try {
				int index = Integer.parseInt(name.substring(namePrefix.length(), name.length() - nameSuffix.length())) - 1;
				return index >= 0 && index < events.length ? events[index] : null;
			} catch (NumberFormatException e) {
				return null;
			}
		}

		private static Event get(int eventId) {
			for (EventPattern pattern : values()) {
				Event event = pattern.getById(eventId);
				if (event != null) {
					return event;
				}
			}
			return null;
		}

		private static Event get(String name) {
			for (EventPattern pattern : values()) {
				Event event = pattern.getByName(name);
				if (event != null) {
					return event;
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

		private static int[] keyAssignIds(int firstId) {
			return numberedIds(firstId, KeyConfiguration.KEY_ROWS);
		}

		private static EventGenerator keyAssign(int slot) {
			return (index, eventId) -> createZeroArgEvent(state -> {
				if (state instanceof KeyConfiguration keyconfig) keyconfig.startKeyAssign(index, slot);
			}, eventId);
		}

		private static int[] listRowAssignIds(int firstId) {
			return numberedIds(firstId, KeyConfiguration.LIST_ROWS);
		}

		private static EventGenerator listRowAssign(int slot) {
			return (index, eventId) -> createZeroArgEvent(state -> {
				if (state instanceof KeyConfiguration keyconfig) keyconfig.startListRowAssign(index, slot);
			}, eventId);
		}

		private static int[] keyConfigTargetIds() {
			int count = SkinProperty.BUTTON_KEYCONFIG_1P_SELECT - SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 + 1;
			int[] ids = new int[count * 2];
			for (int index = 0; index < count; index++) {
				ids[index] = SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 + index;
				ids[count + index] = SkinProperty.BUTTON_KEYCONFIG_2P_KEY1 + index;
			}
			return ids;
		}
	}

	@FunctionalInterface
	private interface EventGenerator {
		Event create(int index, int eventId);
	}

	private static void togglePanel(MainState state, int panel) {
		if (state instanceof MusicSelector selector) {
			if (selector.getClickPanel() == panel) {
				selector.closePanel();
			} else {
				selector.openPanel(panel);
			}
		} else if (state instanceof KeyConfiguration keyconfig) {
			keyconfig.togglePanel(panel);
		}
	}

	public enum EventType {

		/**
		 * 次の譜面類似度フィルター(BEGINNER, NORMAL, ...)へ移動
		 */
		difficulty(10, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				int difficulty = 0;
				PlayerConfig config = selector.resource.getPlayerConfig();
				for(;difficulty < MusicSelector.DIFFICULTY.length && MusicSelector.DIFFICULTY[difficulty] != config.getDifficultyFilter();difficulty++);
				config.setDifficultyFilter(MusicSelector.DIFFICULTY[(difficulty + (arg1 >= 0 ? 1 : MusicSelector.DIFFICULTY.length - 1)) % MusicSelector.DIFFICULTY.length]);
				selector.getBarManager().updateBar();
				selector.play(OPTION_CHANGE);
			}
		}),
		/**
		 * 次のMODEフィルター(5KEY, 7KEY, ...)へ移動
		 */
		mode(11, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				PlayerConfig config = selector.resource.getPlayerConfig();
				config.setModeFilter(ModeFilter.nextEnabled(config.getModeFilter(), config, arg1));
				selector.getBarManager().updateBar();
				selector.play(OPTION_CHANGE);
			}
		}),
		/**
		 * 選曲バーソート(曲名,  クリアランプ, ...)変更
		 */
		sort(12, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				selector.main.getPlayerConfig().cycleBarSorter(arg1);
				selector.getBarManager().updateBar();
				selector.play(OPTION_CHANGE);
			}
		}),
		/**
		 * 選曲バーソート(曲名,  クリアランプ, ...)変更
		 */
		songbar_sort(312, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				selector.main.getPlayerConfig().cycleBarSorter(arg1);
				selector.getBarManager().updateBar();
				selector.play(OPTION_CHANGE);
			}
		}),
		/**
		 * キーコンフィグへ遷移
		 */
		keyconfig(13, (state) -> {
			if(state instanceof MusicSelector) {
				state.main.changeState(MainStateType.CONFIG);
			}
		}),
		/**
		 * スキンコンフィグへ遷移
		 */
		skinconfig(14, (state) -> {
			if(state instanceof MusicSelector) {
				state.main.changeState(MainStateType.SKINCONFIG);
			}			
		}),
		change_skin(SkinProperty.BUTTON_CHANGE_SKIN, (state, arg1) -> {
			if (state instanceof SkinConfiguration configuration) {
				configuration.changeSkin(arg1);
			}
		}),
		/**
		 * スキン設定画面のプレビューを最初から再生する
		 */
		preview_restart(SkinProperty.BUTTON_PREVIEW_RESTART, (state) -> {
			if (state instanceof SkinConfiguration configuration) {
				configuration.restartPreview();
			}
		}),
		/**
		 * スキン設定画面のプレビューを一時停止する・再開する
		 */
		preview_pause(SkinProperty.BUTTON_PREVIEW_PAUSE, (state) -> {
			if (state instanceof SkinConfiguration configuration) {
				configuration.togglePreviewPause();
			}
		}),
		/**
		 * スキン設定画面のプレビューを前後に移動する。arg1 &gt;= 0 で進める、&lt; 0 で戻す
		 */
		preview_seek(SkinProperty.BUTTON_PREVIEW_SEEK, (state, arg1) -> {
			if (state instanceof SkinConfiguration configuration) {
				configuration.seekPreview(arg1 >= 0 ? SkinConfiguration.PREVIEW_SEEK_MILLIS : -SkinConfiguration.PREVIEW_SEEK_MILLIS);
			}
		}),
		/**
		 * スキン設定画面のプレビューのシナリオを切り替える。arg1 &gt;= 0 で次、&lt; 0 で前
		 */
		preview_scenario(SkinProperty.BUTTON_PREVIEW_SCENARIO, (state, arg1) -> {
			if (state instanceof SkinConfiguration configuration) {
				configuration.changePreviewScenario(arg1);
			}
		}),
		/** LR2互換: 7KEY / 9KEY / 5KEY ページの選択中キー。選択を前後に移動する(arg1 &gt;= 0 で次) */
		keyconfig_cursor_7key(SkinProperty.BUTTON_KEYCONFIG_CURSOR_7KEY, keyConfig((keyconfig, arg1) -> keyconfig.moveLr2Cursor(arg1))),
		keyconfig_cursor_9key(SkinProperty.BUTTON_KEYCONFIG_CURSOR_9KEY, keyConfig((keyconfig, arg1) -> keyconfig.moveLr2Cursor(arg1))),
		keyconfig_cursor_5key(SkinProperty.BUTTON_KEYCONFIG_CURSOR_5KEY, keyConfig((keyconfig, arg1) -> keyconfig.moveLr2Cursor(arg1))),
		/** LR2互換: キーコンフィグのモードを切り替える(arg1 &gt;= 0 で次) */
		keyconfig_mode(SkinProperty.BUTTON_KEYCONFIG_MODE, keyConfig((keyconfig, arg1) -> keyconfig.changeMode(arg1))),
		/** キーコンフィグ: 選択を行の順に前後へ移動する(arg1 &gt;= 0 で次) */
		keyconfig_cursor(SkinProperty.BUTTON_KEYCONFIG_CURSOR, keyConfig((keyconfig, arg1) -> keyconfig.moveCursor(arg1))),
		keyconfig_assign(SkinProperty.BUTTON_KEYCONFIG_ASSIGN, keyConfig(keyconfig -> keyconfig.setKeyAssignMode(keyconfig.getCursor()))),
		keyconfig_delete(SkinProperty.BUTTON_KEYCONFIG_DELETE, keyConfig(KeyConfiguration::deleteAssign)),
		keyconfig_cancel(SkinProperty.BUTTON_KEYCONFIG_CANCEL, keyConfig(KeyConfiguration::cancel)),
		keyconfig_controller1(SkinProperty.BUTTON_KEYCONFIG_CONTROLLER1, keyConfig(keyconfig -> keyconfig.cycleController(0))),
		keyconfig_controller2(SkinProperty.BUTTON_KEYCONFIG_CONTROLLER2, keyConfig(keyconfig -> keyconfig.cycleController(1))),
		keyconfig_select_controller1(SkinProperty.BUTTON_KEYCONFIG_SELECT_CONTROLLER1, keyConfig(keyconfig -> keyconfig.selectControllerByPress(0))),
		keyconfig_select_controller2(SkinProperty.BUTTON_KEYCONFIG_SELECT_CONTROLLER2, keyConfig(keyconfig -> keyconfig.selectControllerByPress(1))),
		keyconfig_default_keyboard(SkinProperty.BUTTON_KEYCONFIG_DEFAULT_KEYBOARD,
				keyConfig(keyconfig -> keyconfig.restoreDefault(KeyConfiguration.SLOT_KEYBOARD))),
		keyconfig_default_controller(SkinProperty.BUTTON_KEYCONFIG_DEFAULT_CONTROLLER,
				keyConfig(keyconfig -> keyconfig.restoreDefault(KeyConfiguration.SLOT_CONTROLLER1))),
		keyconfig_default_midi(SkinProperty.BUTTON_KEYCONFIG_DEFAULT_MIDI,
				keyConfig(keyconfig -> keyconfig.restoreDefault(KeyConfiguration.SLOT_MIDI))),
		keyconfig_musicselect_input(SkinProperty.BUTTON_KEYCONFIG_MUSICSELECT_INPUT,
				keyConfig((keyconfig, arg1) -> keyconfig.changeMusicSelectInput(arg1))),
		keyconfig_shortcuts(SkinProperty.BUTTON_KEYCONFIG_SHORTCUTS, keyConfig(KeyConfiguration::openShortcuts)),
		keyconfig_back(SkinProperty.BUTTON_KEYCONFIG_BACK, keyConfig(KeyConfiguration::back)),
		keyconfig_shortcut_cursor(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_CURSOR,
				keyConfig((keyconfig, arg1) -> keyconfig.moveShortcutCursor(arg1))),
		keyconfig_shortcut_assign(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_ASSIGN, keyConfig(KeyConfiguration::startShortcutCapture)),
		keyconfig_shortcut_disable(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_DISABLE, keyConfig(KeyConfiguration::disableShortcut)),
		keyconfig_shortcut_default(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_DEFAULT, keyConfig(KeyConfiguration::restoreShortcutDefault)),
		keyconfig_shortcut_reset_all(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_RESET_ALL, keyConfig(KeyConfiguration::resetAllShortcuts)),
		keyconfig_shortcut_close(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_CLOSE, keyConfig(keyconfig -> {
			if (keyconfig.isCapturingShortcut()) keyconfig.cancelShortcutCapture();
			else keyconfig.closeShortcuts();
		})),
		play(15, (state) -> {
			if(state instanceof MusicSelector) {
				((MusicSelector) state).selectSong(BMSPlayerMode.PLAY);
			}						
		}),
		autoplay(16, (state) -> {
			if(state instanceof MusicSelector) {
				((MusicSelector) state).selectSong(BMSPlayerMode.AUTOPLAY);
			}						
		}),
		practice(315, (state) -> {
			if(state instanceof MusicSelector) {
				((MusicSelector) state).selectSong(BMSPlayerMode.PRACTICE);
			}						
		}),
		/*
		 * LR2互換: 選曲画面のパネル1 - 7を開く(開いていれば閉じる)。
		 * 1:プレイオプション 2:システムオプション 3:スコア詳細 4:タグエディタ 5:FX 6:プレイヤー情報 7:IR情報
		 */
		panel1(1, (state) -> togglePanel(state, 1)),
		panel2(2, (state) -> togglePanel(state, 2)),
		panel3(3, (state) -> togglePanel(state, 3)),
		panel4(4, (state) -> togglePanel(state, 4)),
		panel5(5, (state) -> togglePanel(state, 5)),
		panel6(6, (state) -> togglePanel(state, 6)),
		panel7(7, (state) -> togglePanel(state, 7)),
		/**
		 * MASTERイコライザーのOFF/ON切り替え
		 */
		equalizer(29, (state) -> {
			EqualizerControl.toggle(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor());
		}),
		/*
		 * LR2互換 FX#0 - FX#2: 種類(20 - 22)・OFF/ON(23 - 25)・対象(26 - 28)の切り替え
		 */
		effect0_type(20, (state, arg1) -> {
			EffectControl.cycleType(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 0, arg1);
		}),
		effect1_type(21, (state, arg1) -> {
			EffectControl.cycleType(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 1, arg1);
		}),
		effect2_type(22, (state, arg1) -> {
			EffectControl.cycleType(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 2, arg1);
		}),
		effect0(23, (state) -> {
			EffectControl.toggle(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 0);
		}),
		effect1(24, (state) -> {
			EffectControl.toggle(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 1);
		}),
		effect2(25, (state) -> {
			EffectControl.toggle(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 2);
		}),
		effect0_target(26, (state, arg1) -> {
			EffectControl.cycleTarget(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 0, arg1);
		}),
		effect1_target(27, (state, arg1) -> {
			EffectControl.cycleTarget(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 1, arg1);
		}),
		effect2_target(28, (state, arg1) -> {
			EffectControl.cycleTarget(state.resource.getConfig().getAudioConfig(), state.main.getAudioProcessor(), 2, arg1);
		}),
		/**
		 * 楽曲ファイルのドキュメントをOS既定のドキュメントビューアーで開く
		 */
		open_document(17, (state) -> {
			if(state instanceof MusicSelector selector && selector.getBarManager().getSelected() instanceof SongBar songbar && songbar.existsSong()) {
				try (Stream<Path> paths = Files.list(Paths.get(songbar.getSongData().getPath()).getParent())) {
					paths.filter(p -> !Files.isDirectory(p) && p.toString().toLowerCase(Locale.ROOT).endsWith(".txt")).forEach(p -> {
						DesktopActions.openPath(p);
					});
				} catch (Throwable e) {
					e.printStackTrace();
				}
			}
		}),

	    /**
	     * ゲージオプションの変更
	     */
		gauge1p(40, (state, arg1) -> {
			if(state instanceof MusicSelector) {
	            PlayerConfig config = state.resource.getPlayerConfig();
	            config.setGauge((config.getGauge() + (arg1 >= 0 ? 1 : 5)) % 6);
	            state.play(OPTION_CHANGE);				
			}
		}),
	    /**
	     * 2P側(BATTLE)ゲージの変更
	     */
		gauge2p(41, (state, arg1) -> {
			if(state instanceof MusicSelector) {
	            PlayerConfig config = state.resource.getPlayerConfig();
	            config.setGauge2P((config.getGauge2P() + (arg1 >= 0 ? 1 : 5)) % 6);
	            state.play(OPTION_CHANGE);
			}
		}),
	    /**
	     * 1P側譜面オプションの変更
	     */
		option1p(42, (state, arg1) -> {
			if(state instanceof MusicSelector) {
	            PlayerConfig config = state.resource.getPlayerConfig();
	            config.setRandom((config.getRandom() + (arg1 >= 0 ? 1 : 9)) % 10);
	            state.play(OPTION_CHANGE);				
			}
		}),
	    /**
	     * 2P側譜面オプションの変更
	     */
		option2p(43, (state, arg1) -> {
			if(state instanceof MusicSelector) {
	            PlayerConfig config = state.resource.getPlayerConfig();
	            config.setRandom2((config.getRandom2() + (arg1 >= 0 ? 1 : 9)) % 10);
	            state.play(OPTION_CHANGE);
			}
		}),
	    /**
	     * DP譜面オプションの変更
	     */
		optiondp(54, (state, arg1) -> {
			if(state instanceof MusicSelector) {
	            // 旧 DP オプション互換: 0:OFF 1:FLIP 2:DOUBLE MIRROR 3:DOUBLE MIRROR(皿AUTO) を循環
	            PlayerConfig config = state.resource.getPlayerConfig();
	            final int current = KeyModeConvert.Setting.of(config).legacyDoubleOption(config.getDoubleoption());
	            final int next = (current + (arg1 >= 0 ? 1 : 3)) % 4;
	            if (next >= 2) {
	                config.setDoubleoption(next);
	            } else {
	                if (config.getKeyModeConvert() == KeyModeConvert.DOUBLE_MIRROR.id()) {
	                    config.setKeyModeConvert(KeyModeConvert.OFF.id());
	                }
	                config.setDoubleoption(next);
	            }
	            state.play(OPTION_CHANGE);
			}
		}),
	    /**
	     * ハイスピード固定オプションの変更
	     */
		hsfix(55, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
	            PlayConfig pc = selector.getSelectedBarPlayConfig();
	            if (pc != null) {
	                pc.setFixhispeed((pc.getFixhispeed() + (arg1 >= 0 ? 1 : 4)) % 5);
	                state.play(OPTION_CHANGE);
	            }				
			}
		}),
        /** 左右別のHIDDEN/SUDDEN表示方式 */
        note_visibility1p(SkinProperty.BUTTON_NOTE_VISIBILITY_1P, changeNoteVisibility(0)),
        note_visibility2p(SkinProperty.BUTTON_NOTE_VISIBILITY_2P, changeNoteVisibility(1)),
        /** hispeedの変更 */
		hispeed1p(57, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
	            PlayConfig pc = selector.getSelectedBarPlayConfig();
	            // キーモードの違う曲が混ざったコースでは null。 / Null for courses that mix key modes.
	            if (pc == null) {
	            	return;
	            }
            	float hispeed = pc.getHispeed() + (arg1 >= 0 ? pc.getHispeedMargin() : -pc.getHispeedMargin());
            	hispeed = MathUtils.clamp(hispeed, PlayConfig.HISPEED_MIN, PlayConfig.HISPEED_MAX);
            	if(hispeed != pc.getHispeed()) {
            		pc.setHispeed(hispeed);
	                state.play(OPTION_CHANGE);		        	
            	}
			}
		}),
	    /** 2P側のハイスピード変更(BATTLE) */
        hispeed2p(58, (state, arg1) -> {
            if (state instanceof MusicSelector selector) {
                PlayConfig pc = selector.getSelectedBarPlayConfig(1);
                if (pc != null) {
                    pc.setHispeed(MathUtils.clamp(pc.getHispeed() + (arg1 >= 0 ? pc.getHispeedMargin() : -pc.getHispeedMargin()), PlayConfig.HISPEED_MIN, PlayConfig.HISPEED_MAX));
                    state.play(OPTION_CHANGE);
                }
            }
        }),
	    /** durationの変更 */
		duration1p(59, (state, arg1, arg2) -> {
			if(state instanceof MusicSelector selector) {
	            PlayConfig pc = selector.getSelectedBarPlayConfig();
	            if (pc == null) {
	            	return;
	            }
            	final int inc = arg2 > 0 ? arg2 : 1;
            	int duration = pc.getDuration() + (arg1 >= 0 ? inc : -inc);
        		duration = MathUtils.clamp(duration, PlayConfig.DURATION_MIN, PlayConfig.DURATION_MAX);
		        if(duration != pc.getDuration()) {
		        	pc.setDuration(duration);
	                state.play(OPTION_CHANGE);		        	
		        }	            	
			}
		}),
		hispeedautoadjust(342, (state) -> {
			if(state instanceof MusicSelector selector) {
				PlayConfig pc = selector.getSelectedBarPlayConfig();
				if (pc != null) {
					pc.setHispeedAutoAdjust(!pc.isEnableHispeedAutoAdjust());
					state.play(OPTION_CHANGE);
				}
			}
		}),

		replay1(19, getReplayEventConsumer(0)),
		replay2(316, getReplayEventConsumer(1)),
		replay3(317, getReplayEventConsumer(2)),
		replay4(318, getReplayEventConsumer(3)),
		/**
		 * 楽曲ファイルのIRサイトをOS既定のブラウザーで開く
		 */
		open_ir(210, (state) -> {
			IRConnection ir = state.main.getIRStatus().length > 0 ? state.main.getIRStatus()[0].connection : null;
			if(ir == null) {
				return;
			}
			String url = null;
			if(state instanceof MusicSelector selector) {
				Bar current = selector.getBarManager().getSelected();
				if(current instanceof SongBar songbar) {
					url = ir.getSongURL(new IRChartData(songbar.getSongData()));
				} else if(current instanceof GradeBar coursebar) {
					url = ir.getCourseURL(new IRCourseData(coursebar.getCourseData()));
				}
			} else if(state instanceof MusicResult) {
	            url = ir.getSongURL(new IRChartData(state.resource.getSongdata()));
			} else if(state instanceof CourseResult) {
	            url = ir.getCourseURL(new IRCourseData(state.resource.getCourseData()));
			}
			if (url != null) {
				DesktopActions.openUri(url);
			}
		}),
		/**
		 * 楽曲フォルダ/難易度表を更新する
		 */
		update_folder(211, state -> {
			if(state instanceof MusicSelector selector) {
				Bar selected = selector.getBarManager().getSelected();
				if (selector.getBarManager().handleLocalTableUpdate(selected)) return;
				if (selected instanceof FolderBar) {
					selector.main.updateSong(((FolderBar) selected).getFolderData().getPath());
				} else if (selected instanceof TableBar) {
					selector.main.updateTable((TableBar) selected);
				} else if (selected instanceof SongBar) {
					final String path = ((SongBar) selected).getSongData().getPath();
					if (path != null) {
						selector.main.updateSong(Paths.get(path).getParent().toString());
					}
				}				
			}
		}),
		/**
		 * 楽曲ファイルの場所をOS既定のファイルブラウザーで開く
		 */
		open_with_explorer(212, state -> {
			if(state instanceof MusicSelector selector) {
				Bar current = selector.getBarManager().getSelected();
				if (current instanceof SongBar songbar) {
					if (songbar.existsSong()) {
						openWithExplorer(songbar.getSongData().getPath(), false);
					} else if (songbar.getSongData() != null && songbar.getSongData().getOrg_md5() != null) {
						String[] md5 = songbar.getSongData().getOrg_md5()
								.toArray(new String[songbar.getSongData().getOrg_md5().size()]);
						SongData[] songdata = selector.getSongDatabase().getSongDatas(md5);
						for (SongData sd : songdata) {
							if (sd.getPath() != null) {
								openWithExplorer(sd.getPath(), false);
								break;
							}
						}
					} else {
						Matcher m = Pattern.compile(".[^\\(\\[～~]*").matcher(current.getTitle());
						if (m.find()) {
							SongData[] songdata = selector.getSongDatabase().getSongDatasByText(m.group());
							for (SongData sd : songdata) {
								if (sd.getPath() != null) {
									openWithExplorer(sd.getPath(), false);
									break;
								}
							}
						}
					}
				} else if (current instanceof FolderBar folderBar) {
					openWithExplorer(folderBar.getFolderData().getPath(), true);
				}
			}
		}),
		/**
		 * 楽曲ファイルのDLサイトをOS既定のブラウザーで開く
		 */
		open_download_site(213, state -> {
			if(state instanceof MusicSelector selector) {
				Bar current = selector.getBarManager().getSelected();
				if (current instanceof SongBar) {
					final SongData song = ((SongBar) current).getSongData();
					if (song != null) {
						if (song.getUrl() != null && song.getUrl().length() > 0) {
							DesktopActions.openUri(song.getUrl());
						}
						if (song.getAppendurl() != null && song.getAppendurl().length() > 0
								&& !song.getAppendurl().equals(song.getUrl())) {
							DesktopActions.openUri(song.getAppendurl());
						}
						// 外部ダウンローダーが失敗時に示したURL
						var download = selector.main.getSongDownloadService();
						String fallback = download != null ? download.getFallbackUrl(song) : null;
						if (fallback != null && !fallback.equals(song.getUrl()) && !fallback.equals(song.getAppendurl())) {
							DesktopActions.openUri(fallback);
						}
					}
				}				
			}
		}), 

		bga(72, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				state.main.getConfig().setBga((state.resource.getConfig().getBga() + (arg1 >= 0 ? 1 : 2)) % 3);
				state.play(OPTION_CHANGE);				
			}
		}),
		bgaexpand(73, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				state.main.getConfig().setBgaExpand((state.resource.getConfig().getBgaExpand() + (arg1 >= 0 ? 1 : 2)) % 3);
				state.play(OPTION_CHANGE);				
			}
		}),
		notesdisplaytiming(74, (state, arg1) -> {
	        final PlayerConfig config = state.resource.getPlayerConfig();

	        int inc = arg1 >= 0 ? (config.getJudgetiming() < PlayerConfig.JUDGETIMING_MAX ? 1 : 0)
	        		: (config.getJudgetiming() > PlayerConfig.JUDGETIMING_MIN ? -1 : 0);
	        
	        if(inc != 0) {
                config.setJudgetiming(config.getJudgetiming() + inc);
    			if(state instanceof MusicSelector) {
                    state.play(OPTION_CHANGE);		        	
    			}
	        }
		}),
		notesdisplaytimingautoadjust(75, (state) -> {
	        final PlayerConfig config = state.resource.getPlayerConfig();
            config.setNotesDisplayTimingAutoAdjust(!config.isNotesDisplayTimingAutoAdjust());
			if(state instanceof MusicSelector) {
                state.play(OPTION_CHANGE);		        	
			}
		}),
		target(77, (state, arg1) -> {
			if(state instanceof MusicSelector) {
		        final PlayerConfig config = state.resource.getPlayerConfig();
	            final String[] targets = TargetProperty.getTargets();
	            if (targets.length == 0) {
	            	return;
	            }
	            int index = 0;
	            for(;index < targets.length;index++) {
	            	if(targets[index].equals(config.getTargetid())) {
	            		break;
	            	}
	            }
	            config.setTargetid(targets[(index + (arg1 >= 0 ? 1 : targets.length - 1)) % targets.length]);
			}
		}),
		gaugeautoshift(78, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				final int gaslength = 5;
	            selector.resource.getPlayerConfig().setGaugeAutoShift((selector.resource.getPlayerConfig().getGaugeAutoShift() + (arg1 >= 0 ?1 : gaslength - 1)) % gaslength);
	            selector.play(OPTION_CHANGE);
			}
		}),
		bottomshiftablegauge(341, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				final int gaugelength = 3;
				selector.resource.getPlayerConfig().setBottomShiftableGauge((selector.resource.getPlayerConfig().getBottomShiftableGauge() + (arg1 >= 0 ? 1 : gaugelength - 1)) % gaugelength);
				selector.play(OPTION_CHANGE);
			}
		}),
		/**
		 * 選択ライバル変更
		 */
		rival(79, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				final RivalDataAccessor rivals = state.main.getRivalDataAccessor();
	            int index = -1;
	            for(int i = 0;i < rivals.getRivalCount();i++) {
	            	if(selector.getRival() == rivals.getRivalInformation(i)) {
	            		index = i;
	            		break;
	            	}
	            }
	            index = (index + (arg1 >= 0 ? 2 : rivals.getRivalCount() + 1)) % (rivals.getRivalCount() + 1) - 1;
	            selector.setRival(index != -1 ? rivals.getRivalInformation(index) : null);
	            selector.play(OPTION_CHANGE);
			}
		}),
		screen_mode(SkinProperty.BUTTON_SCREEN_MODE, (state) -> state.main.toggleScreenMode()),
		vsync(SkinProperty.BUTTON_VSYNC, (state) -> state.main.toggleVsync()),
		review_reactions(88, (state) -> state.main.openFavoriteReview()),
		favorite_chart(90, (state, arg1) -> {
			final Consumer<SongData> changeFav = (sd) -> {
				if(sd == null) {
					return;
				}
				int type = (sd.getSongReview().getFavorite() & SongData.FAVORITE_CHART) != 0 ? 1 : 0;
				int favorite = sd.getSongReview().getFavorite();
				String message = "";
				switch (type) {
					case 0 -> {
						favorite |= SongData.FAVORITE_CHART;
						favorite &= 0xffffffff ^ SongData.INVISIBLE_CHART;
						message = "Added to Favorite Chart";
					}
					case 1 -> {
						favorite &= 0xffffffff ^ (SongData.FAVORITE_CHART | SongData.INVISIBLE_CHART);
						message = "Removed from Favorite Chart";
					}
				}
				sd.getSongReview().setFavorite(favorite);
				state.main.getSongDatabase().setSongReviews(new SongData[]{sd});
				state.main.getMessageRenderer().addMessage(message, 1200, Color.GREEN, 1);
			};
			if(state instanceof MusicSelector selector && selector.getSelectedBar() instanceof SongBar songbar) {
				final SongData sd = songbar.getSongData();

				if (sd != null && sd.getPath() != null) {
					changeFav.accept(sd);
					selector.getBarManager().updateBar();
					selector.play(OPTION_CHANGE);
				}
			}
			if(state instanceof MusicResult) {
				changeFav.accept(state.resource.getSongdata());					
			}
		}),
		favorite_song(89, (state, arg1) -> {
			final Consumer<SongData> changeFav = (sd) -> {
				if(sd == null) {
					return;
				}
				int type = (sd.getSongReview().getFavorite() & SongData.FAVORITE_SONG) != 0 ? 1 : 0;
				String message = "";
				SongData[] songs = state.main.getSongDatabase().getSongDatas("folder", sd.getFolder());
				for(SongData song : songs) {
					int favorite = song.getSongReview().getFavorite();
					switch (type) {
						case 0 -> {
							favorite |= SongData.FAVORITE_SONG;
							favorite &= 0xffffffff ^ SongData.INVISIBLE_SONG;
							message = "Added to Favorite Song";
						}
						case 1 -> {
							favorite &= 0xffffffff ^ (SongData.FAVORITE_SONG | SongData.INVISIBLE_SONG);
							message = "Removed from Favorite Song";
						}
					}
					song.getSongReview().setFavorite(favorite);
					state.main.getMessageRenderer().addMessage(message, 1200, Color.GREEN, 1);
				}
				state.main.getSongDatabase().setSongReviews(songs);
				syncSongReviewFlags(sd, songs);
			};

			if(state instanceof MusicSelector selector && selector.getSelectedBar() instanceof SongBar songbar) {
				final SongData sd = songbar.getSongData();
				if(sd != null && sd.getPath() != null) {
					changeFav.accept(sd);					
					selector.getBarManager().updateBar();
					selector.play(OPTION_CHANGE);
				}
			}
			if(state instanceof MusicResult) {
				changeFav.accept(state.resource.getSongdata());					
			}
		}),
		invisible_chart(290, (state, arg1) -> {
			final Consumer<SongData> changeFav = (sd) -> {
				if(sd == null) {
					return;
				}
				int type = (sd.getSongReview().getFavorite() & SongData.INVISIBLE_CHART) != 0 ? 1 : 0;
				int favorite = sd.getSongReview().getFavorite();
				String message = "";
				switch (type) {
					case 0 -> {
						favorite |= SongData.INVISIBLE_CHART;
						favorite &= ~SongData.FAVORITE_CHART;
						message = "Added to Invisible Chart";
					}
					case 1 -> {
						favorite &= ~SongData.INVISIBLE_CHART;
						message = "Removed from Invisible Chart";
					}
				}
				sd.getSongReview().setFavorite(favorite);
				state.main.getSongDatabase().setSongReviews(new SongData[]{sd});
				state.main.getMessageRenderer().addMessage(message, 1200, Color.GREEN, 1);
			};
			if(state instanceof MusicSelector selector && selector.getSelectedBar() instanceof SongBar songbar) {
				final SongData sd = songbar.getSongData();

				if (sd != null && sd.getPath() != null) {
					changeFav.accept(sd);
					selector.getBarManager().updateBar();
					selector.play(OPTION_CHANGE);
				}
			}
			if(state instanceof MusicResult) {
				changeFav.accept(state.resource.getSongdata());					
			}
		}),
		invisible_song(289, (state, arg1) -> {
			final Consumer<SongData> changeFav = (sd) -> {
				if(sd == null) {
					return;
				}
				int type = (sd.getSongReview().getFavorite() & SongData.INVISIBLE_SONG) != 0 ? 1 : 0;
				String message = "";
				SongData[] songs = state.main.getSongDatabase().getSongDatas("folder", sd.getFolder());
				for(SongData song : songs) {
					int favorite = song.getSongReview().getFavorite();
					switch (type) {
						case 0 -> {
							favorite |= SongData.INVISIBLE_SONG;
							favorite &= ~SongData.FAVORITE_SONG;
							message = "Added to Invisible Song";
						}
						case 1 -> {
							favorite &= ~SongData.INVISIBLE_SONG;
							message = "Removed from Invisible Song";
						}
					}
					song.getSongReview().setFavorite(favorite);
					state.main.getMessageRenderer().addMessage(message, 1200, Color.GREEN, 1);
				}
				state.main.getSongDatabase().setSongReviews(songs);
				syncSongReviewFlags(sd, songs);
			};

			if(state instanceof MusicSelector selector && selector.getSelectedBar() instanceof SongBar songbar) {
				final SongData sd = songbar.getSongData();
				if(sd != null && sd.getPath() != null) {
					changeFav.accept(sd);					
					selector.getBarManager().updateBar();
					selector.play(OPTION_CHANGE);
				}
			}
			if(state instanceof MusicResult) {
				changeFav.accept(state.resource.getSongdata());					
			}
		}),
	    /**
	     * LNモードの変更
	     */
		lnmode(308, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				final int lnmodelength = 3;
	            PlayerConfig config = selector.resource.getPlayerConfig();
	            config.setLnmode((config.getLnmode() + (arg1 >= 0 ? 1 : lnmodelength - 1)) % lnmodelength);
	            selector.getBarManager().updateBar();
	            selector.play(OPTION_CHANGE);
			}
		}),
		autosavereplay1(321, changeAutoSaveReplay(0)),
		autosavereplay2(322, changeAutoSaveReplay(1)),
		autosavereplay3(323, changeAutoSaveReplay(2)),
		autosavereplay4(324, changeAutoSaveReplay(3)),
		lanecover(330, (state) -> {
			if(state instanceof MusicSelector selector) {
				PlayConfig pc = selector.getSelectedBarPlayConfig();
				if (pc != null) {
					pc.setEnablelanecover(!pc.isEnablelanecover());
					state.play(OPTION_CHANGE);
				}
			}
		}),
		lift(331, (state) -> {
			if(state instanceof MusicSelector) {
				PlayConfig pc = ((MusicSelector)state).getSelectedBarPlayConfig();
				if (pc != null) {
					pc.setEnablelift(!pc.isEnablelift());
					state.play(OPTION_CHANGE);
				}
			}
		}),
		hidden(332, (state) -> {
			if(state instanceof MusicSelector selector) {
				PlayConfig pc = selector.getSelectedBarPlayConfig();
				if (pc != null) {
					pc.setEnablehidden(!pc.isEnablehidden());
					state.play(OPTION_CHANGE);
				}
			}
		}),
		judgealgorithm(340, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				PlayConfig pc = selector.getSelectedBarPlayConfig();
				if (pc == null) {
					return;
				}
				final JudgeAlgorithm[] algorithms = JudgeAlgorithm.defaultAlgorithm;
				final String jt = pc.getJudgetype();
				for (int i = 0; i < algorithms.length; i++) {
					if (jt.equals(algorithms[i].name())) {
						pc.setJudgetype(algorithms[(arg1 >= 0 ? i + 1 : i + algorithms.length - 1) % algorithms.length].name());
						state.play(OPTION_CHANGE);
					}
				}
			}
		}),
		guidese(343, (state) -> {
			if(state instanceof MusicSelector) {
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setGuideSE(!config.isGuideSE());
				state.play(OPTION_CHANGE);
			}
		}),
		chartreplicationmode(344, (state, arg1) -> {
			if(state instanceof MusicSelector selector) {
				final PlayerConfig config = selector.main.getPlayerConfig();
				final var values = MusicSelector.ChartReplicationMode.allMode;
				final int index = Arrays.asList(values).indexOf(MusicSelector.ChartReplicationMode.get(config.getChartReplicationMode()));
				config.setChartReplicationMode(values[(index + (arg1 >= 0 ? 1 : values.length - 1)) % values.length].name());
				selector.play(OPTION_CHANGE);
			}
		}),

		scoring_rule(345, (state, arg1) -> {
			if (state instanceof MusicResult result) {
				result.changeScoreDisplay(arg1);
			}
		}),
		extranotedepth(350, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int depthlength = 4;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setExtranoteDepth((config.getExtranoteDepth() + (arg1 >= 0 ? 1 : depthlength - 1)) % depthlength);
				state.play(OPTION_CHANGE);
			}
		}),
		minemode(351, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int modelength = 5;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setMineMode((config.getMineMode() + (arg1 >= 0 ? 1 : modelength - 1)) % modelength);
				state.play(OPTION_CHANGE);
			}
		}),
		scrollmode(352, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int modelength = 3;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setScrollMode((config.getScrollMode() + (arg1 >= 0 ? 1 : modelength - 1)) % modelength);
				state.play(OPTION_CHANGE);
			}
		}),
		longnotemode(353, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int modelength = 6;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setLongnoteMode((config.getLongnoteMode() + (arg1 >= 0 ? 1 : modelength - 1)) % modelength);
				state.play(OPTION_CHANGE);
			}
		}),
		/**
		 * KEY MODE CONVERT の変換先 0:OFF 1:7to9 2:DOUBLE MIRROR 3:BATTLE を循環
		 */
		keymode_convert(355, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int length = KeyModeConvert.values().length;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setKeyModeConvert((config.getKeyModeConvert() + (arg1 >= 0 ? 1 : length - 1)) % length);
				state.play(OPTION_CHANGE);
			}
		}),
		/**
		 * DOUBLE MIRROR / BATTLE の皿 0:手動 1:AUTO を切り替え
		 */
		/**
		 * LR2 の BATTLE ボタン: KEY MODE CONVERT の BATTLE を ON/OFF する(BATTLE 以外の変換中なら BATTLE にする)
		 */
		battle(56, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setKeyModeConvert(KeyModeConvert.get(config.getKeyModeConvert()) == KeyModeConvert.BATTLE
						? KeyModeConvert.OFF.id() : KeyModeConvert.BATTLE.id());
				state.play(OPTION_CHANGE);
			}
		}),
		double_mirror_scratch(356, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setDoubleMirrorScratch(1 - config.getDoubleMirrorScratch());
				state.play(OPTION_CHANGE);
			}
		}),
		/**
		 * RANDOM の LUCK 0:大当たり 1:当たり 2:通常 3:外れ 4:大外れ を循環
		 */
		random_luck(SkinProperty.BUTTON_RANDOM_LUCK, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int length = RandomLuck.values().length;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setRandomLuck((config.getRandomLuck() + (arg1 >= 0 ? 1 : length - 1)) % length);
				state.play(OPTION_CHANGE);
			}
		}),
		/**
		 * 旧 7to9 皿位置互換: 0(OFF)〜6 を循環。0 で 7to9 を OFF、1〜6 で 7to9 を選ぶ
		 */
		seventonine_pattern(360, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int patternlength = 7;
				PlayerConfig config = state.resource.getPlayerConfig();
				final int current = KeyModeConvert.Setting.of(config).legacySevenToNinePattern();
				final int next = (current + (arg1 >= 0 ? 1 : patternlength - 1)) % patternlength;
				if (next == 0) {
					if (config.getKeyModeConvert() == KeyModeConvert.SEVEN_TO_NINE.id()) {
						config.setKeyModeConvert(KeyModeConvert.OFF.id());
					}
				} else {
					config.setSevenToNinePattern(next);
					config.setKeyModeConvert(KeyModeConvert.SEVEN_TO_NINE.id());
				}
				state.play(OPTION_CHANGE);
			}
		}),
		seventonine_type(361, (state, arg1) -> {
			if(state instanceof MusicSelector) {
				final int typelength = 3;
				PlayerConfig config = state.resource.getPlayerConfig();
				config.setSevenToNineType((config.getSevenToNineType() + (arg1 >= 0 ? 1 : typelength - 1)) % typelength);
				state.play(OPTION_CHANGE);
			}
		}),
		constant(SkinProperty.OPTION_CONSTANT, (state) -> {
			if(state instanceof MusicSelector selector) {
				PlayConfig pc = selector.getSelectedBarPlayConfig();
				if (pc != null) {
					pc.setEnableConstant(!pc.isEnableConstant());
					state.play(OPTION_CHANGE);
				}
			}
		}),
		;

		/**
		 * property ID
		 */
		public final int id;
		/**
		 * event
		 */
		public final Event event;

		private EventType(int id, Consumer<MainState> action) {
			this.id = id;
			this.event = createZeroArgEvent(action, id);
		}

		private EventType(int id, BiConsumer<MainState, Integer> action) {
			this.id = id;
			this.event = createOneArgEvent(action, id);
		}
		
		private EventType(int id, TriConsumer<MainState, Integer, Integer> action) {
			this.id = id;
			this.event = createTwoArgEvent(action, id);
		}

		private static void openWithExplorer(String pathText, boolean directory) {
			if (pathText == null) {
				return;
			}
			try {
				Path path = Paths.get(pathText);
				Path archive = SongArchives.archivePath(path);
				Path target = archive != null ? archive.getParent() : directory ? path : path.getParent();
				if (target == null || !Files.isDirectory(target)) {
					Logger.getGlobal().warning("エクスプローラーで開く対象が存在しません : " + pathText);
					return;
				}
				DesktopActions.openPath(target);
			} catch (RuntimeException e) {
				Logger.getGlobal().warning("エクスプローラーで開く処理に失敗しました : " + pathText + " : " + e.getMessage());
			}
		}
		
	    private static BiConsumer<MainState, Integer> changeAutoSaveReplay(final int index) {
	    	return (state, arg1) -> {
	    		if(state instanceof MusicSelector selector) {
	    	        int[] asr = selector.resource.getPlayerConfig().getAutoSaveReplay();
	    	        final int length = AbstractResult.ReplayAutoSaveConstraint.values().length;
	    	        asr[index] = (asr[index] + (arg1 >= 0 ? 1 : length - 1)) % length;
	    	        selector.resource.getPlayerConfig().setAutoSaveReplay(asr);
	    	        selector.play(OPTION_CHANGE);
	    		}
	    	};
	    }
	    
	    private static Consumer<MainState> keyConfig(final Consumer<KeyConfiguration> action) {
	    	return (state) -> {
	    		if (state instanceof KeyConfiguration keyconfig) action.accept(keyconfig);
	    	};
	    }

	    private static BiConsumer<MainState, Integer> keyConfig(final BiConsumer<KeyConfiguration, Integer> action) {
	    	return (state, arg1) -> {
	    		if (state instanceof KeyConfiguration keyconfig) action.accept(keyconfig, arg1);
	    	};
	    }

	    private static Consumer<MainState> changeKeyAssign(final int index) {
	    	return (state) -> {
	    		if(state instanceof KeyConfiguration) {
					final KeyConfiguration keyconfig = (KeyConfiguration) state;
					keyconfig.setKeyAssignMode(index);
	    		}
	    	};
	    }
	    
		private static Consumer<MainState> getReplayEventConsumer(int index) {
			return (state) -> {
				if(state instanceof MusicSelector) {
					((MusicSelector) state).selectSong(BMSPlayerMode.getReplayMode(index));;
				}
				if(state instanceof MusicResult) {
					((MusicResult) state).saveReplayData(index);
				}
				if(state instanceof CourseResult) {
					((CourseResult) state).saveReplayData(index);
				}
			};
		}
	}
	
	@FunctionalInterface
	public interface TriConsumer<T, U, V> {
		void accept(T t, U u, V v);
	}

	public static Event createZeroArgEvent(Consumer<MainState> action) {
		return createZeroArgEvent(action, Integer.MIN_VALUE);
	}

	public static Event createOneArgEvent(BiConsumer<MainState, Integer> action) {
		return createOneArgEvent(action, Integer.MIN_VALUE);
	}

	public static Event createTwoArgEvent(TriConsumer<MainState, Integer, Integer> action) {
		return createTwoArgEvent(action, Integer.MIN_VALUE);
	}

	public static Event createZeroArgEvent(Consumer<MainState> action, int eventId) {
		return new Event() {
			@Override
			public void exec(MainState state, int arg1, int arg2) {
				action.accept(state);
			}

			@Override
			public int getEventId() {
				return eventId;
			}
		};
	}

	public static Event createOneArgEvent(BiConsumer<MainState, Integer> action, int eventId) {
		return new Event() {
			@Override
			public void exec(MainState state, int arg1, int arg2) {
				action.accept(state, arg1);
			}

			@Override
			public int getEventId() {
				return eventId;
			}
		};
	}

	public static Event createTwoArgEvent(TriConsumer<MainState, Integer, Integer> action, int eventId) {
		return new Event() {
			@Override
			public void exec(MainState state, int arg1, int arg2) {
				action.accept(state, arg1, arg2);
			}

			@Override
			public int getEventId() {
				return eventId;
			}
		};
	}

	static void describe(SkinApiCatalog catalog) {
		for (var t : EventType.values()) catalog.add(EVENT, t.id, t.name());
		for (var p : EventPattern.values()) {
			for (int i = 0; i < p.events.length; i++)
				catalog.add(EVENT, p.ids == null ? null : p.ids[i], p.namePrefix + (i + 1) + p.nameSuffix);
		}
	}
}

package bms.player.beatoraja.config;

import bms.player.beatoraja.input.keyboard.KeyBoardInputProcesseor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.text.SystemFontFactory;

import java.util.logging.Logger;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer.ShapeType;
import com.badlogic.gdx.utils.GdxRuntimeException;

import bms.model.Mode;
import bms.player.beatoraja.*;
import bms.player.beatoraja.PlayModeConfig.*;
import bms.player.beatoraja.config.skin.KeyConfigurationSkin;
import bms.player.beatoraja.input.*;
import bms.player.beatoraja.input.controller.BMControllerInputProcessor;
import bms.player.beatoraja.input.midi.MidiInputProcessor;
import bms.player.beatoraja.play.LaneProperty;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.input.controller.BMKeys;
import bms.player.beatoraja.util.Resolution;

/**
 * キーコンフィグ画面
 *
 * @author exch
 */
public class KeyConfiguration extends MainState {

	// TODO スキンベースへ移行

	private BitmapFont titlefont;

	private static final String[] SELECTKEY = { "7 KEYS", "9 KEYS", "14 KEYS" };

	/** 割り当てスロット: キーボード(マウス皿を含む) */
	public static final int SLOT_KEYBOARD = 0;
	/** 割り当てスロット: コントローラー1 */
	public static final int SLOT_CONTROLLER1 = 1;
	/** 割り当てスロット: コントローラー2 */
	public static final int SLOT_CONTROLLER2 = 2;
	/** 割り当てスロット: MIDI */
	public static final int SLOT_MIDI = 3;
	/** LR2 のスロット数。#4 以降は対応するデバイスがなく常に空 */
	public static final int SLOT_COUNT = 8;
	/** スキンの一覧に表示する行数 */
	public static final int LIST_ROWS = 16;
	/** スキンでキー(行)ごとに参照できる数。24KEY DOUBLE の 54 行を含む */
	public static final int KEY_ROWS = 64;
	private static final String[] SLOT_NAME = { "Keyboard", "Controller 1", "Controller 2", "MIDI" };

	/** LR2 のページ(0: 7KEY, 1: 9KEY, 2: 5KEY)ごとの割り当て対象ボタン。並びは選択中キー画像(140-142)のコマ順(先頭の NONE を除く) */
	private static final int[][] LR2_PAGE_BUTTONS = {
			{ 101, 102, 103, 104, 105, 106, 107, 110, 111, 112, 113,
					121, 122, 123, 124, 125, 126, 127, 130, 131, 132, 133 },
			{ 101, 102, 103, 104, 105, 106, 107, 108, 109, 112, 113 },
			{ 101, 102, 103, 104, 105, 110, 111, 112, 113, 121, 122, 123, 124, 125, 130, 131, 132, 133 } };
	/** MODE ごとの 1 プレイヤーあたりの鍵盤数(24KEYS 系は LR2 に対応ページがないので 0) */
	private static final int[] LR2_KEYS = { 5, 7, 9, 5, 7, 0, 0 };

	private int cursorpos = 0;
	/** LR2 スキンで最後に選んだ割り当て対象ボタン。START/SELECT のように同じ行に複数のボタンがあるときの表示に使う */
	private int cursorButton = 0;
	/** 入力待ちで受け付けるスロット。-1 はすべてのデバイス */
	private int captureSlot = -1;
	private int scrollpos = 0;
	private final int[] listStarts = new int[KEY_ROWS + 1];
	private boolean keyinput = false;
	private int deviceSelectionSlot = -1;
	private final boolean assignmentDiagnostics = Boolean.getBoolean("beatoraja.inputDiagnostics");
	private String assignmentDevice = "";
	private String assignmentResult = "";

	private int mode = 0;
	private int modeSlot;
	private static final int[] INDEPENDENT_MODE_ORDER = {
			0, KeyModes.NAMES.length, 1, KeyModes.NAMES.length + 1, 2, 3, 4, 5, KeyModes.NAMES.length + 5, 6
	};
	private boolean editingRightSide;

	private ShapeRenderer shape;

	private BMSPlayerInputProcessor input;
	private KeyBoardInputProcesseor keyboard;
	private BMControllerInputProcessor[] controllers;
	private MidiInputProcessor midiinput;

	private PlayerConfig config;
	/** 編集中のモードの割り当て。モードを選ぶまでは null */
	private KeyAssignments assignments;

	private boolean deletepressed = false;
	private static final KeyboardShortcut[] SHORTCUTS = KeyboardShortcut.values();
	/** スキンのショートカット一覧に表示する行数 */
	public static final int SHORTCUT_VISIBLE_ROWS = 10;
	private boolean editingShortcuts;
	private boolean capturingShortcut;
	private int shortcutCursor;
	private int shortcutScroll;
	private String shortcutStatus = "";
	/** LR2 スキンの BUTTON 1 - 7 で開いているパネル。0 なら開いていない */
	private int panel;
	/** パネルを開いている間、押したキーをスキンに伝えるためのレーン */
	private LaneProperty keyTestLanes;

	public KeyConfiguration(GameContext main) {
		super(main, MainStateType.CONFIG);

	}

	protected KeyConfiguration(GameContext main, TimerManager timer, PlayerResource resource) {
		super(main, MainStateType.CONFIG, timer, resource);
		controllers = new BMControllerInputProcessor[0];
	}

	/** デモ専用。実機のキャプチャやプレイヤー設定の更新を行わない。 */
	protected final void previewLayout(int mode, boolean waiting, boolean selecting, boolean shortcuts, String name) {
		PlayerConfig fixture = new PlayerConfig();
		fixture.setIndependentPlaySides(false);
		cursorpos = cursorButton = scrollpos = 0;
		setMode(mode, fixture);
		keyinput = waiting;
		captureSlot = waiting ? SLOT_KEYBOARD : -1;
		deviceSelectionSlot = selecting ? 0 : -1;
		editingShortcuts = shortcuts;
		assignments.getControllers()[0].setName(name);
		assignmentDevice = name;
		assignmentResult = selecting ? "Press a controller button" : "";
	}

	public void create() {
		keyinput = false;
		editingShortcuts = capturingShortcut = false;
		shortcutCursor = shortcutScroll = 0;
		shortcutStatus = "";
		deviceSelectionSlot = -1;
		assignmentDevice = "";
		assignmentResult = "";
		captureSlot = -1;
		cursorButton = 0;
		panel = 0;
		keyTestLanes = null;
		setMode(0);
		loadSkin(SkinType.KEY_CONFIG);
		if(getSkin() == null) {
			SkinHeader header = new SkinHeader();
			header.setSourceResolution(Resolution.HD);
			header.setDestinationResolution(main.getConfig().getResolution());
			this.setSkin(new KeyConfigurationSkin(header));
		}

		try {
			// 機器名などシステムフォントにない文字は、必要になったとき代替フォントから作る。
			// Characters the system font lacks (device names, ...) are built from the fallback fonts on demand.
			FreeTypeFontParameter parameter = new FreeTypeFontParameter();
			parameter.size = (int) (20 * getSkin().getScaleY());
			titlefont = SystemFontFactory.createFont(
					Gdx.files.internal(main.getConfig().getSystemfontpath()), parameter);
		} catch (GdxRuntimeException e) {
			Logger.getGlobal().severe("Font読み込み失敗");
		}
		if (titlefont == null) {
			titlefont = new BitmapFont();
		}

		shape = new ShapeRenderer();

		input = main.getInputProcessor();
		keyboard = input.getKeyBoardInputProcesseor();
		controllers = input.getBMInputProcessor();
		if (assignmentDiagnostics) Logger.getGlobal().info("KeyConfig controller enumeration: backend="
				+ main.getConfig().getControllerBackend() + ", count=" + controllers.length);
		for (BMControllerInputProcessor controller: controllers) {
			controller.setEnable(true);
			logController(controller);
		}
		midiinput = input.getMidiInputProcessor();
	}

	public void render() {
		if (editingShortcuts) {
			renderShortcuts();
			return;
		}
		if (panel != 0) {
			Gdx.gl.glClearColor(0, 0, 0, 1);
			Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
			if (input.isControlKeyPressed(ControlKeys.ESCAPE)) {
				closePanel();
			} else {
				updateKeyTest();
			}
			return;
		}
		if (!keyinput && deviceSelectionSlot < 0 && input.isControlKeyPressed(ControlKeys.ESCAPE)) {
			returnToMusicSelect();
			return;
		}
		if (!keyinput && deviceSelectionSlot < 0 && input.isControlKeyPressed(ControlKeys.NUM0)) {
			openShortcuts();
			if (editingShortcuts) renderShortcuts();
			return;
		}
		var detectedControllers = input.getBMInputProcessor();
		if (controllers != detectedControllers) {
			for (var controller : detectedControllers) {
				controller.setEnable(true);
				boolean known = false;
				for (var previous : controllers) if (previous == controller) { known = true; break; }
				if (!known) {
					logController(controller);
					controller.setAssignmentTrace(keyinput);
					controller.setDeviceSelectionCapture(deviceSelectionSlot >= 0);
				}
			}
			controllers = detectedControllers;
		}

		Gdx.gl.glClearColor(0, 0, 0, 1);
		Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);

		if (deviceSelectionSlot < 0 && input.isControlKeyPressed(ControlKeys.LEFT)) {
			changeMode(-1);
		}
		if (deviceSelectionSlot < 0 && input.isControlKeyPressed(ControlKeys.RIGHT)) {
			changeMode(1);
		}

		String[] keys = KeyModes.KEYS[mode];
		int[] keysa = KeyModes.INDICES[mode];

		if (deviceSelectionSlot >= 0) {
			if (input.isControlKeyPressed(ControlKeys.ESCAPE) || keyboard.getLastPressedKey() == Keys.ESCAPE) {
				cancel();
			} else {
				for (var controller : controllers) {
					if (controller.takeDeviceSelectionButton() < 0) continue;
					KeyAssignments.selectController(assignments.getControllers(), deviceSelectionSlot, controller.getName());
					assignmentDevice = displayDeviceName(controller.getName());
					assignmentResult = "Selected as Controller " + (deviceSelectionSlot + 1);
					finishDeviceSelection();
					break;
				}
			}
		} else if (keyinput) {
			if (input.isControlKeyPressed(ControlKeys.ESCAPE) || keyboard.getLastPressedKey() == Keys.ESCAPE) {
				cancel();
			}
			if (keyinput && keyboard.getLastPressedKey() != -1) {
				if (accepts(SLOT_KEYBOARD)) {
					keyinput = !setKeyboardKeyAssign(keysa[cursorpos]);
					if (!keyinput) keyboard.suppressHeldControlKeys();
				} else {
					keyboard.setLastPressedKey(-1);
				}
			}
			if (keyinput && keyboard.getMouseScratchInput().getLastMouseScratch() != -1) {
				if (accepts(SLOT_KEYBOARD)) {
					assignments.assignMouseScratch(keysa[cursorpos], keyboard.getMouseScratchInput().getLastMouseScratch());
					keyinput = false;
				} else {
					keyboard.getMouseScratchInput().setLastMouseScratch(-1);
				}
			}
			for (BMControllerInputProcessor bmc : controllers) {
				if (!keyinput) break;
				int button = bmc.takeLastPressedButton();
				if (button < 0) continue;
				if (captureSlot == SLOT_KEYBOARD || captureSlot == SLOT_MIDI) continue;
				int onlySlot = captureSlot == SLOT_CONTROLLER1 ? 0 : captureSlot == SLOT_CONTROLLER2 ? 1 : -1;
				int slot = assignments.assignButton(keysa[cursorpos], bmc.getName(), button, onlySlot);
				assignmentDevice = displayDeviceName(bmc.getName());
				assignmentResult = "#" + button + " " + BMKeys.toString(button)
						+ (slot >= 0 ? " - Assigned to Controller " + (slot + 1)
								: onlySlot >= 0 ? " - Not Controller " + (onlySlot + 1) : " - Device not selected");
				if (assignmentDiagnostics) Logger.getGlobal().info("KeyConfig controller assignment: device="
						+ bmc.getAssignmentTraceId() + ", name=" + assignmentDevice + ", logical=" + button
						+ ", target=" + keys[cursorpos] + ", slot=" + (slot + 1)
						+ ", result=" + (slot >= 0 ? "assigned (pending config save)" : "not selected; still waiting"));
				if (slot >= 0) keyinput = false;
			}
			if (keyinput && midiinput.hasLastPressedKey()) {
				if (accepts(SLOT_MIDI)) {
					assignments.assignMidi(keysa[cursorpos], midiinput.getLastPressedKey());
					keyinput = false;
				} else {
					midiinput.clearLastPressedKey();
				}
			}
			if (input.isControlKeyPressed(ControlKeys.DEL)) {
				deletepressed = true;
			}
			if (!keyinput) finishAssignment();
		} else {
			if (input.isControlKeyPressed(ControlKeys.UP)) {
				moveCursor(-1);
			}
			if (input.isControlKeyPressed(ControlKeys.DOWN)) {
				moveCursor(1);
			}
			if (input.isControlKeyPressed(ControlKeys.NUM1)) {
				changeMusicSelectInput(1);
			}
			// change contronnler device 1
			if (input.isControlKeyPressed(ControlKeys.NUM2)) {
				cycleController(0);
			}
			// change contronnler device 2
			if (input.isControlKeyPressed(ControlKeys.NUM3)) {
				cycleController(1);
			}

			if (input.isControlKeyPressed(ControlKeys.NUM7)) {
				restoreDefault(SLOT_KEYBOARD);
			}
			if (input.isControlKeyPressed(ControlKeys.NUM8)) {
				restoreDefault(SLOT_CONTROLLER1);
			}
			if (input.isControlKeyPressed(ControlKeys.NUM9)) {
				restoreDefault(SLOT_MIDI);
			}

			if (input.isControlKeyPressed(ControlKeys.NUM4)) {
				selectControllerByPress(0);
			} else if (input.isControlKeyPressed(ControlKeys.NUM5)) {
				selectControllerByPress(1);
			} else if (input.isControlKeyPressed(ControlKeys.ENTER)) {
				setKeyAssignMode(cursorpos);
			}

			if (input.isControlKeyPressed(ControlKeys.DEL)) {
				if(!deletepressed) deleteAssign();
				deletepressed = true;
			} else deletepressed = false;
		}

		if (cursorpos < scrollpos) {
			scrollpos = cursorpos;
		} else if (cursorpos - scrollpos > 24) {
			scrollpos = cursorpos - 24;
		}
		if (drawsLegacyView()) {
			drawLegacyView(keys, keysa);
		}
	}

	/**
	 * スキンが描画オブジェクトを持たないときだけ、従来の文字だけの画面を描く。
	 */
	private boolean drawsLegacyView() {
		return !(getSkin() instanceof KeyConfigurationSkin skin) || !skin.drawsKeyConfiguration();
	}

	private void drawLegacyView(String[] keys, int[] keysa) {
		final SpriteBatch sprite = main.getSpriteBatch();
		final float scaleX = (float) getSkin().getScaleX();
		final float scaleY = (float) getSkin().getScaleY();
		sprite.begin();
		if(titlefont != null) {
			titlefont.setColor(Color.CYAN);
			titlefont.draw(sprite, "<-- " + KeyModes.NAMES[mode] + (editingRightSide ? " (2P)" : "") + " -->", 80 * scaleX, 650 * scaleY);
			titlefont.setColor(Color.YELLOW);
			titlefont.draw(sprite, "Keyboard", 180 * scaleX, 620 * scaleY);
			titlefont.draw(sprite, "Controller1", 330 * scaleX, 620 * scaleY);
			titlefont.draw(sprite, "MIDI", 630 * scaleX, 620 * scaleY);
			titlefont.setColor(Color.ORANGE);
			titlefont.draw(sprite, "Music Select Input (press [1] to change) :   ", 750 * scaleX, 620 * scaleY);
			titlefont.draw(sprite, SELECTKEY[config.getMusicselectinput()], 780 * scaleX, 590 * scaleY);

			titlefont.draw(sprite, "Controller 1 ([2] Next / [4] Select by press)", 750 * scaleX, 500 * scaleY);
			titlefont.draw(sprite, assignments.getControllers()[0].getName(), 780 * scaleX, 470 * scaleY);
			if (assignments.getControllers().length > 1) {
				titlefont.setColor(Color.YELLOW);
				titlefont.draw(sprite, "Controller2", 480 * scaleX, 620 * scaleY);
				titlefont.setColor(Color.ORANGE);
				titlefont.draw(sprite, "Controller 2 ([3] Next / [5] Select by press)", 750 * scaleX, 300 * scaleY);
				titlefont.draw(sprite, assignments.getControllers()[1].getName(), 780 * scaleX, 270 * scaleY);
			}

			titlefont.draw(sprite, "[7] Restore to Default (Keyboard)", 750 * scaleX, 150 * scaleY);
			titlefont.draw(sprite, "[8] Restore to Default (Controller)", 750 * scaleX, 120 * scaleY);
			titlefont.draw(sprite, "[9] Restore to Default (MIDI)", 750 * scaleX, 90 * scaleY);
			titlefont.draw(sprite, "[0] Shortcut Keys", 750 * scaleX, 60 * scaleY);
			if (!assignmentResult.isEmpty()) {
				titlefont.setColor(keyinput ? Color.YELLOW : Color.WHITE);
				titlefont.draw(sprite, assignmentDevice, 750 * scaleX, 420 * scaleY, 0, assignmentDevice.length(),
						500 * scaleX, com.badlogic.gdx.utils.Align.left, false, "...");
				titlefont.draw(sprite, assignmentResult, 750 * scaleX, 390 * scaleY);
				if (keyinput) titlefont.draw(sprite, "Waiting for input (Esc to cancel)", 750 * scaleX, 360 * scaleY);
			}
		}

		sprite.end();
		for (int i = scrollpos; i < keys.length; i++) {
			int y = 576 - (i - scrollpos) * 24;
			if (i == cursorpos) {
				shape.begin(ShapeType.Filled);
				shape.setColor(keyinput ? Color.RED : Color.BLUE);
				shape.rect(200 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.rect(350 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.rect(650 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.end();
			}
			sprite.begin();
			if(titlefont != null) {
				titlefont.setColor(Color.WHITE);
				titlefont.draw(sprite, keys[i], 50 * scaleX, (y + 22) * scaleY);
				titlefont.draw(sprite, assignments.getMouseScratchText(keysa[i], assignments.getKey(keysa[i]) != -1 ? 
					KeyAssignments.keyName(assignments.getKey(keysa[i])) : "----"), 202 * scaleX, (y + 22) * scaleY);
				titlefont.draw(sprite, assignments.getButton(0, keysa[i]) != -1
						? BMKeys.toString(assignments.getButton(0, keysa[i])) : "----",
						352 * scaleX, (y + 22) * scaleY);
				if (assignments.getControllers().length > 1) {
					titlefont.draw(sprite, assignments.getButton(1, keysa[i]) != -1 ?
							BMKeys.toString(assignments.getButton(1, keysa[i])) : "----", 502 * scaleX,
							(y + 22) * scaleY);
				}
				titlefont.draw(sprite,
						assignments.getMidi(keysa[i]) != null ? assignments.getMidi(keysa[i]).toString() : "----",
						652 * scaleX, (y + 22) * scaleY);				
			}
			sprite.end();
		}
	}

	// ---- スキンのイベント・キー操作から使う操作 ----

	/** 入力・スキンの準備ができていて、ほかの操作の途中でもないとき true */
	private boolean idle() {
		return input != null && controllers != null && midiinput != null && !editingShortcuts && !keyinput
				&& deviceSelectionSlot < 0 && panel == 0;
	}

	/** 編集するモードを切り替える。LR2 スキンでは LR2 にページのない 24KEYS 系を飛ばす */
	public void changeMode(int direction) {
		if (config == null || editingShortcuts || keyinput || deviceSelectionSlot >= 0 || panel != 0) return;
		int count = modeCount();
		int slot = modeSlot;
		for (int i = 0; i < count; i++) {
			slot = Math.floorMod(slot + (direction >= 0 ? 1 : -1), count);
			if (!skipsMode(slot)) break;
		}
		setMode(slot);
	}

	private boolean skipsMode(int slot) {
		return getSkin() instanceof KeyConfigurationSkin skin && skin.isLr2Layout()
				&& lr2Page(modeIdAt(slot, config.isIndependentPlaySides()) % KeyModes.NAMES.length) < 0;
	}

	/** 選択を行の順に前後へ移動する */
	public void moveCursor(int direction) {
		if (assignments == null || editingShortcuts || keyinput || deviceSelectionSlot >= 0) return;
		int length = KeyModes.KEYS[mode].length;
		cursorpos = Math.floorMod(cursorpos + (direction >= 0 ? 1 : -1), length);
	}

	public void changeMusicSelectInput(int direction) {
		if (!idle()) return;
		config.setMusicselectinput(Math.floorMod(config.getMusicselectinput() + (direction >= 0 ? 1 : -1), SELECTKEY.length));
	}

	/** コントローラー1 / 2 (device = 0 / 1) を接続中の機器から順に切り替える */
	public void cycleController(int device) {
		if (idle()) assignments.cycleController(device, controllers);
	}

	/** ボタンを押した機器をコントローラー1 / 2 (device = 0 / 1) にする */
	public void selectControllerByPress(int device) {
		if (!idle() || device >= assignments.getControllers().length) return;
		startDeviceSelection(device);
	}

	/** キーボード / コントローラー / MIDI (SLOT_KEYBOARD / SLOT_CONTROLLER1 / SLOT_MIDI) の既定値に戻す */
	public void restoreDefault(int device) {
		if (!idle()) return;
		assignments.restoreDefault(device);
	}

	/** 選択中の対象の割り当てを削除する */
	public void deleteAssign() {
		if (!idle()) return;
		assignments.delete(KeyModes.INDICES[mode][cursorpos]);
	}

	/** 入力待ち・コントローラー選択を取り消す */
	public void cancel() {
		if (deviceSelectionSlot >= 0) {
			finishDeviceSelection();
			assignmentResult = "Device selection cancelled";
		} else if (keyinput) {
			keyinput = false;
			assignmentResult = "Assignment cancelled";
			finishAssignment();
		}
	}

	public void openShortcuts() {
		if (!idle()) return;
		editingShortcuts = true;
		keyboard.setShortcutEditorActive(true);
	}

	/** 設定を保存して選曲画面へ戻る */
	public void back() {
		if (!idle()) return;
		returnToMusicSelect();
	}

	/**
	 * スロットのデバイスだけを受け付ける入力待ちにする(LR2 のスロット #0-#7)。
	 * 割り当てると、ほかのデバイスの同じキーへの割り当ては今までどおり消える。
	 */
	public void startSlotAssign(int slot) {
		if (!idle() || !isSlotAvailable(slot)) return;
		setKeyAssignMode(cursorpos);
		if (!keyinput) return;
		captureSlot = slot;
		assignmentDevice = SLOT_NAME[slot];
		assignmentResult = "";
	}

	private boolean accepts(int slot) {
		return captureSlot < 0 || captureSlot == slot;
	}

	private void finishAssignment() {
		captureSlot = -1;
		stopAssignmentTrace();
	}

	// ---- LR2 キーコンフィグスキン互換 ----

	@Override
	public int getPanelState() {
		return panel;
	}

	/**
	 * パネルを開く。開いているパネルなら閉じる(LR2 の BUTTON 1 - 7)。
	 * 開いている間は割り当てを変更できず、今の割り当てで押したキーのタイマー(100 -, 120 -)が動く。
	 */
	public void togglePanel(int panel) {
		if (panel < 1 || panel > SkinProperty.TIMER_PANEL7_ON - SkinProperty.TIMER_PANEL1_ON + 1) return;
		if (this.panel == panel) {
			closePanel();
			return;
		}
		if (this.panel != 0) closePanel();
		if (!idle()) return;
		this.panel = panel;
		timer.setTimerOn(SkinProperty.TIMER_PANEL1_ON + panel - 1);
		timer.setTimerOff(SkinProperty.TIMER_PANEL1_OFF + panel - 1);
		keyTestLanes = new LaneProperty(KeyModes.MODES[mode]);
		input.rebindMusicSelectInputs(assignments.getConfig());
	}

	public void closePanel() {
		if (panel == 0) return;
		timer.setTimerOff(SkinProperty.TIMER_PANEL1_ON + panel - 1);
		timer.setTimerOn(SkinProperty.TIMER_PANEL1_OFF + panel - 1);
		panel = 0;
		input.resetAllKeyState();
		updateKeyTest();
		keyTestLanes = null;
		// rebindMusicSelectInputs は設定にないコントローラーを止めるので、割り当て用に戻す
		for (BMControllerInputProcessor controller : controllers) controller.setEnable(true);
		if (keyboard != null) keyboard.suppressHeldControlKeys();
	}

	/** 押しているキーに合わせてキーオン・キーオフタイマーを動かす */
	private void updateKeyTest() {
		int[] offsets = keyTestLanes.getLaneSkinOffset();
		for (int lane = 0; lane < offsets.length; lane++) {
			boolean pressed = false;
			for (int key : keyTestLanes.getLaneKeyAssign()[lane]) pressed |= input.getKeyState(key);
			int player = editingRightSide ? 1 : keyTestLanes.getLanePlayer()[lane];
			int on = SkinPropertyMapper.keyOnTimerId(player, offsets[lane]);
			int off = SkinPropertyMapper.keyOffTimerId(player, offsets[lane]);
			if (pressed == timer.isTimerOn(on)) continue;
			timer.setTimerOn(pressed ? on : off);
			timer.setTimerOff(pressed ? off : on);
		}
	}

	/**
	 * MODE の index に対応する LR2 のページ(0: 7KEY, 1: 9KEY, 2: 5KEY)。対応するページがないとき -1
	 */
	static int lr2Page(int mode) {
		return switch (mode) {
			case 1, 4 -> 0;
			case 2 -> 1;
			case 0, 3 -> 2;
			default -> -1;
		};
	}

	/**
	 * LR2 の割り当て対象ボタン(101-113, 121-133)が指す行(KEYS / KEYSA の index)を返す。
	 * 今のモードで使わないボタンは -1。
	 * シングルプレイのモードでは 1P 側のボタンだけを使う。独立した 2P 側を編集中は 2P 側のボタンだけを使う。
	 */
	static int lr2ButtonRow(int mode, boolean rightSide, int button) {
		final int player, code;
		if (button >= SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 && button <= SkinProperty.BUTTON_KEYCONFIG_1P_SELECT) {
			player = 0;
			code = button - SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 + 1;
		} else if (button >= SkinProperty.BUTTON_KEYCONFIG_2P_KEY1 && button <= SkinProperty.BUTTON_KEYCONFIG_2P_SELECT) {
			player = 1;
			code = button - SkinProperty.BUTTON_KEYCONFIG_2P_KEY1 + 1;
		} else {
			return -1;
		}
		if (mode < 0 || mode >= LR2_KEYS.length || LR2_KEYS[mode] == 0) return -1;
		final boolean doublePlay = mode == 3 || mode == 4;
		if (!doublePlay && player != (rightSide ? 1 : 0)) return -1;
		final int rows = KeyModes.INDICES[mode].length;
		if (code == 12) return rows - 2;
		if (code == 13) return rows - 1;
		final int keys = LR2_KEYS[mode];
		final boolean scratch = mode != 2;
		final int local;
		if (code >= 1 && code <= keys) {
			local = code - 1;
		} else if (scratch && (code == 10 || code == 11)) {
			local = keys + code - 10;
		} else {
			return -1;
		}
		return (doublePlay ? player * (keys + 2) : 0) + local;
	}

	/** LR2 のページ。キーコンフィグスキンの OPTION 400-402 と BUTTON 143 に使う */
	public int getLr2Page() {
		return lr2Page(mode);
	}

	private int currentLr2Button() {
		if (cursorButton != 0 && lr2ButtonRow(mode, editingRightSide, cursorButton) == cursorpos) {
			return cursorButton;
		}
		int page = lr2Page(mode);
		if (page < 0) return 0;
		for (int button : LR2_PAGE_BUTTONS[page]) {
			if (lr2ButtonRow(mode, editingRightSide, button) == cursorpos) return button;
		}
		return 0;
	}

	/** LR2 の割り当て対象ボタン(101-113, 121-133)を選ぶ */
	public void selectLr2Button(int button) {
		if (assignments == null || editingShortcuts || keyinput || deviceSelectionSlot >= 0 || panel != 0) return;
		int row = lr2ButtonRow(mode, editingRightSide, button);
		if (row < 0) return;
		cursorpos = row;
		cursorButton = button;
	}

	/** LR2 のページのコマ順で選択を前後に移動する。LR2 のページがないモードでは行の順に移動する */
	public void moveLr2Cursor(int direction) {
		if (assignments == null || editingShortcuts || keyinput || deviceSelectionSlot >= 0 || panel != 0) return;
		int page = lr2Page(mode);
		if (page < 0) {
			moveCursor(direction);
			return;
		}
		int[] buttons = LR2_PAGE_BUTTONS[page];
		int current = 0;
		int position = -1;
		for (int i = 0; i < buttons.length; i++) {
			if (buttons[i] == currentLr2Button()) position = i;
		}
		for (int i = 1; i <= buttons.length; i++) {
			int next = Math.floorMod(position + (direction >= 0 ? i : -i), buttons.length);
			if (position < 0 && direction < 0) next = Math.floorMod(-i, buttons.length);
			if (lr2ButtonRow(mode, editingRightSide, buttons[next]) >= 0) {
				current = buttons[next];
				break;
			}
		}
		if (current != 0) selectLr2Button(current);
	}

	/**
	 * LR2 キーコンフィグスキンのボタン(101-157)の画像 index。表示しないときは Integer.MIN_VALUE
	 */
	public int getLr2ImageIndex(int id) {
		if (assignments == null) setMode(modeSlot);
		if (id >= SkinProperty.BUTTON_KEYCONFIG_SLOT1 && id <= SkinProperty.BUTTON_KEYCONFIG_SLOT8) {
			int slot = id - SkinProperty.BUTTON_KEYCONFIG_SLOT1;
			if (!isSlotAvailable(slot)) return Integer.MIN_VALUE;
			return keyinput && captureSlot == slot ? 1 : 0;
		}
		int page = lr2Page(mode);
		if (id == SkinProperty.BUTTON_KEYCONFIG_MODE) {
			return page >= 0 ? page : Integer.MIN_VALUE;
		}
		if (id >= SkinProperty.BUTTON_KEYCONFIG_CURSOR_7KEY && id <= SkinProperty.BUTTON_KEYCONFIG_CURSOR_5KEY) {
			if (page != id - SkinProperty.BUTTON_KEYCONFIG_CURSOR_7KEY) return Integer.MIN_VALUE;
			int button = currentLr2Button();
			int[] buttons = LR2_PAGE_BUTTONS[page];
			for (int i = 0; i < buttons.length; i++) {
				if (buttons[i] == button) return i + 1;
			}
			return 0;
		}
		if (lr2ButtonRow(mode, editingRightSide, id) < 0) return Integer.MIN_VALUE;
		return id == currentLr2Button() ? 1 : 0;
	}

	/** スロットに対応するデバイスがあるか(#0 キーボード, #1 コントローラー1, #2 コントローラー2(DP など), #3 MIDI) */
	public boolean isSlotAvailable(int slot) {
		return assignments != null && assignments.hasSlot(slot);
	}

	/** 選択中の対象の、スロットのデバイスへの割り当て名。割り当てがないときは空文字 */
	public String getSlotText(int slot) {
		if (assignments == null) setMode(modeSlot);
		return assignments.getText(cursorpos, slot);
	}

	// ---- beatoraja 独自のスキン用の値 ----

	/** 一覧の先頭に表示する行。選択中の行が一覧に入るように動かす */
	public int dynamicFirst(int count, boolean scroll) {
		if (!scroll || count > KEY_ROWS) return 0;
		if (assignments == null) setMode(modeSlot);
		int first = Math.max(cursorpos - count + 1, Math.min(cursorpos,listStarts[count]));
		return listStarts[count] = Math.max(0,Math.min(first,KeyModes.KEYS[mode].length - count));
	}

	/** Number of keys in the current mode. */
	public int getKeyCount() {
		if (assignments == null) setMode(modeSlot);
		return KeyModes.KEYS[mode].length;
	}

	public void scrollKeys(int delta) {
		if (idle()) {
			cursorpos = (int)Math.max(0,Math.min(KeyModes.KEYS[mode].length-1,(long)cursorpos-delta));
			cursorButton = 0;
		}
	}

	private int listTop() {
		if (assignments == null) setMode(modeSlot);
		int rows = KeyModes.KEYS[mode].length;
		if (cursorpos < scrollpos) scrollpos = cursorpos;
		if (cursorpos >= scrollpos + LIST_ROWS) scrollpos = cursorpos - LIST_ROWS + 1;
		scrollpos = Math.max(0, Math.min(scrollpos, rows - LIST_ROWS));
		return scrollpos;
	}

	/** 一覧の表示行(0 から)が指す行。行がないときは -1 */
	private int listRow(int line) {
		int row = listTop() + line;
		return line >= 0 && line < LIST_ROWS && row < KeyModes.KEYS[mode].length ? row : -1;
	}

	public boolean hasListRow(int line) {
		return listRow(line) >= 0;
	}

	public boolean isListRowSelected(int line) {
		int row = listRow(line);
		return row >= 0 && row == cursorpos;
	}

	public String getListRowLabel(int line) {
		int row = listRow(line);
		return row >= 0 ? KeyModes.KEYS[mode][row] : "";
	}

	/** 一覧の表示行の、スロット(SLOT_KEYBOARD など)のデバイスへの割り当て名 */
	public String getListRowText(int line, int slot) {
		int row = listRow(line);
		return row >= 0 ? assignments.getText(row, slot) : "";
	}

	/** 一覧の表示行を選ぶ。選択中の行をもう一度選ぶと、どのデバイスでも受け付ける入力待ちにする */
	public void selectListRow(int line) {
		if (idle()) selectRow(listRow(line));
	}

	/** 一覧の表示行を選び、スロットのデバイスだけを受け付ける入力待ちにする */
	public void startListRowAssign(int line, int slot) {
		if (idle()) startRowAssign(listRow(line), slot);
	}

	private void selectRow(int row) {
		if (row < 0) return;
		if (row == cursorpos) {
			setKeyAssignMode(row);
		} else {
			cursorpos = row;
			cursorButton = 0;
		}
	}

	private void startRowAssign(int row, int slot) {
		if (row < 0 || !isSlotAvailable(slot)) return;
		cursorpos = row;
		cursorButton = 0;
		startSlotAssign(slot);
	}

	// ---- キー(行)ごとの値。一覧と違いスクロールせず、key は今のモードの行(KEYS の index) ----

	private int keyRow(int key) {
		if (assignments == null) setMode(modeSlot);
		return key >= 0 && key < KEY_ROWS && key < KeyModes.KEYS[mode].length ? key : -1;
	}

	/** 今のモードにキー(行)があるか */
	public boolean hasKey(int key) {
		return keyRow(key) >= 0;
	}

	public boolean isKeySelected(int key) {
		int row = keyRow(key);
		return row >= 0 && row == cursorpos;
	}

	/** キーが入力待ち中か */
	public boolean isKeyWaiting(int key) {
		return keyinput && isKeySelected(key);
	}

	public String getKeyLabel(int key) {
		int row = keyRow(key);
		return row >= 0 ? KeyModes.KEYS[mode][row] : "";
	}

	/** キーの、スロット(SLOT_KEYBOARD など)のデバイスへの割り当て名 */
	public String getKeyText(int key, int slot) {
		int row = keyRow(key);
		return row >= 0 ? assignments.getText(row, slot) : "";
	}

	/** キーを選ぶ。選択中のキーをもう一度選ぶと、どのデバイスでも受け付ける入力待ちにする */
	public void selectKey(int key) {
		if (idle()) selectRow(keyRow(key));
	}

	/** キーを選び、スロットのデバイスだけを受け付ける入力待ちにする */
	public void startKeyAssign(int key, int slot) {
		if (idle()) startRowAssign(keyRow(key), slot);
	}

	/** 入力待ちで受け付けるスロット。どのデバイスでも受け付けるとき、入力待ちでないときは -1 */
	public int getCaptureSlot() {
		return keyinput ? captureSlot : -1;
	}

	public String getPosition() {
		if (assignments == null) setMode(modeSlot);
		return (cursorpos + 1) + " / " + KeyModes.KEYS[mode].length;
	}

	/** 選択中の行(KEYS / KEYSA の index) */
	public int getCursor() {
		return cursorpos;
	}

	public int getModeIndex() {
		return config != null ? mode : -1;
	}

	public boolean isEditingRightSide() {
		return editingRightSide;
	}

	public boolean isWaitingInput() {
		return keyinput;
	}

	public boolean isSelectingDevice() {
		return deviceSelectionSlot >= 0;
	}

	public boolean hasController2() {
		if (assignments == null) setMode(modeSlot);
		return assignments.getControllers().length > 1;
	}

	public String getModeName() {
		if (assignments == null) setMode(modeSlot);
		return KeyModes.NAMES[mode] + (editingRightSide ? " (2P)" : "");
	}

	public String getTargetName() {
		if (assignments == null) setMode(modeSlot);
		return cursorpos < KeyModes.KEYS[mode].length ? KeyModes.KEYS[mode][cursorpos] : "";
	}

	public String getControllerName(int device) {
		if (assignments == null) setMode(modeSlot);
		return assignments.getControllerName(device);
	}

	public String getInputDevice() {
		return assignmentDevice;
	}

	public String getStatus() {
		if (keyinput && assignmentResult.isEmpty()) {
			return captureSlot >= 0 ? "Waiting for " + SLOT_NAME[captureSlot] + " input (Esc to cancel)"
					: "Waiting for input (Esc to cancel)";
		}
		return assignmentResult;
	}

	public String getMusicSelectInputName() {
		if (assignments == null) setMode(modeSlot);
		return SELECTKEY[config.getMusicselectinput()];
	}

	private void renderShortcuts() {
		var action = SHORTCUTS[shortcutCursor];
		if (capturingShortcut) {
			int key = keyboard.getLastPressedKey();
			boolean cancel = input.isControlKeyPressed(ControlKeys.ESCAPE);
			if (cancel || key == Keys.ESCAPE) {
				cancelShortcutCapture();
			} else if (key != -1 && !KeyboardShortcut.isModifier(key)) {
				setShortcut(action, KeyboardShortcut.chord(key, keyboard.getLastPressedModifiers()));
			}
			if (key != -1) keyboard.setLastPressedKey(-1);
		} else if (input.isControlKeyPressed(ControlKeys.ESCAPE)) {
			closeShortcuts();
			return;
		} else if (input.isControlKeyPressed(ControlKeys.UP)) {
			moveShortcutCursor(-1);
		} else if (input.isControlKeyPressed(ControlKeys.DOWN)) {
			moveShortcutCursor(1);
		} else if (input.isControlKeyPressed(ControlKeys.ENTER)) {
			startShortcutCapture();
		} else if (input.isControlKeyPressed(ControlKeys.DEL)) {
			disableShortcut();
		} else if (input.isControlKeyPressed(ControlKeys.LEFT)) {
			restoreShortcutDefault();
		} else if (input.isControlKeyPressed(ControlKeys.RIGHT)) {
			resetAllShortcuts();
		}

		Gdx.gl.glClearColor(0, 0, 0, 1);
		Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
		if (titlefont == null || skinDrawsShortcuts()) return;
		var sprite = main.getSpriteBatch();
		float sx = (float) getSkin().getScaleX(), sy = (float) getSkin().getScaleY();
		sprite.begin();
		titlefont.setColor(Color.CYAN);
		titlefont.draw(sprite, "Shortcut Keys", 80 * sx, 650 * sy);
		titlefont.draw(sprite, getShortcutPosition(), 1010 * sx, 650 * sy);
		int top = shortcutListTop();
		for (int i = top; i < Math.min(SHORTCUTS.length, top + SHORTCUT_VISIBLE_ROWS); i++) {
			var shortcut = SHORTCUTS[i];
			int binding = config.getShortcutBinding(shortcut);
			float y = (590 - (i - top) * 39) * sy;
			titlefont.setColor(i == shortcutCursor ? Color.YELLOW : Color.WHITE);
			titlefont.draw(sprite, (i == shortcutCursor ? "> " : "   ") + shortcut.label(), 80 * sx, y);
			titlefont.draw(sprite, formatShortcut(binding), 570 * sx, y);
			titlefont.draw(sprite, shortcut.scopeLabel(), 855 * sx, y);
		}
		titlefont.setColor(Color.WHITE);
		titlefont.draw(sprite, shortcutStatus, 80 * sx, 175 * sy);
		titlefont.draw(sprite, "[Enter] Assign   [Delete] Disable   [Left] Default   [Right] Reset all   [Esc] Back",
				80 * sx, 112 * sy);
		titlefont.draw(sprite, "Open KeyConfig: Ctrl+6 (fixed fallback)", 80 * sx, 78 * sy);
		sprite.end();
	}

	// ---- ショートカット編集(スキンのイベント・キー操作から使う) ----

	/**
	 * スキンがショートカット編集画面も描くか。描かないスキン(LR2 スキンなど)では、Java で文字だけの画面を描く。
	 */
	public boolean skinDrawsShortcuts() {
		return getSkin() instanceof KeyConfigurationSkin skin && skin.drawsShortcutEditor();
	}

	/** 今の画面でスキンを描くか。ショートカット編集中は、スキンが対応しているときだけ描く */
	public boolean drawsSkin() {
		return !editingShortcuts || skinDrawsShortcuts();
	}

	private boolean editingShortcutsIdle() {
		return editingShortcuts && !capturingShortcut && config != null;
	}

	public void moveShortcutCursor(int direction) {
		if (!editingShortcutsIdle()) return;
		shortcutCursor = Math.floorMod(shortcutCursor + (direction >= 0 ? 1 : -1), SHORTCUTS.length);
	}

	/** 選択中のショートカットのキー入力待ちにする */
	public void startShortcutCapture() {
		if (!editingShortcutsIdle()) return;
		keyboard.setLastPressedKey(-1);
		capturingShortcut = true;
		shortcutStatus = "Press a key with optional Ctrl, Shift or Alt (Esc to cancel)";
	}

	public void cancelShortcutCapture() {
		if (!editingShortcuts || !capturingShortcut) return;
		capturingShortcut = false;
		shortcutStatus = "Assignment cancelled";
		keyboard.suppressHeldControlKeys();
	}

	public void disableShortcut() {
		if (!editingShortcutsIdle()) return;
		setShortcut(SHORTCUTS[shortcutCursor], KeyboardShortcut.DISABLED);
	}

	public void restoreShortcutDefault() {
		if (!editingShortcutsIdle()) return;
		var action = SHORTCUTS[shortcutCursor];
		setShortcut(action, action.defaultBinding());
	}

	public void resetAllShortcuts() {
		if (!editingShortcutsIdle()) return;
		config.resetShortcuts();
		shortcutStatus = "All shortcuts restored";
	}

	/** ショートカット編集を閉じてキーコンフィグに戻る */
	public void closeShortcuts() {
		if (!editingShortcutsIdle()) return;
		editingShortcuts = false;
		shortcutStatus = "";
		keyboard.suppressHeldControlKeys();
		keyboard.setShortcutEditorActive(false);
	}

	/** 一覧の先頭に表示するショートカット。選択中のものが一覧に入るように動かす */
	private int shortcutListTop() {
		shortcutScroll = Math.max(shortcutCursor - SHORTCUT_VISIBLE_ROWS + 1, Math.min(shortcutCursor, shortcutScroll));
		return shortcutScroll;
	}

	private int shortcutListRow(int line) {
		int row = shortcutListTop() + line;
		return line >= 0 && line < SHORTCUT_VISIBLE_ROWS && row < SHORTCUTS.length ? row : -1;
	}

	public boolean hasShortcutRow(int line) {
		return shortcutListRow(line) >= 0;
	}

	public boolean isShortcutRowSelected(int line) {
		int row = shortcutListRow(line);
		return row >= 0 && row == shortcutCursor;
	}

	public String getShortcutRowLabel(int line) {
		int row = shortcutListRow(line);
		return row >= 0 ? SHORTCUTS[row].label() : "";
	}

	public String getShortcutRowBinding(int line) {
		int row = shortcutListRow(line);
		if (row < 0) return "";
		if (config == null) setMode(modeSlot);
		return formatShortcut(config.getShortcutBinding(SHORTCUTS[row]));
	}

	public String getShortcutRowScope(int line) {
		int row = shortcutListRow(line);
		return row >= 0 ? SHORTCUTS[row].scopeLabel() : "";
	}

	/** 一覧の表示行を選ぶ。選択中の行をもう一度選ぶと、キー入力待ちにする */
	public void selectShortcutRow(int line) {
		if (!editingShortcutsIdle()) return;
		int row = shortcutListRow(line);
		if (row < 0) return;
		if (row == shortcutCursor) {
			startShortcutCapture();
		} else {
			shortcutCursor = row;
		}
	}

	public boolean isCapturingShortcut() {
		return editingShortcuts && capturingShortcut;
	}

	public String getShortcutStatus() {
		return shortcutStatus;
	}

	public String getShortcutPosition() {
		return (shortcutCursor + 1) + " / " + SHORTCUTS.length;
	}

	public boolean isEditingShortcuts() {
		return editingShortcuts;
	}

	static String formatShortcut(int binding) {
		if (binding == KeyboardShortcut.DISABLED) return "Disabled";
		int mods = KeyboardShortcut.modifiers(binding);
		return ((mods & KeyboardShortcut.MASK_CTRL) != 0 ? "Ctrl+" : "")
				+ ((mods & KeyboardShortcut.MASK_SHIFT) != 0 ? "Shift+" : "")
				+ ((mods & KeyboardShortcut.MASK_ALT) != 0 ? "Alt+" : "")
				+ KeyAssignments.keyName(KeyboardShortcut.key(binding));
	}

	private void setShortcut(KeyboardShortcut action, int binding) {
		var conflict = config.getShortcutConflict(action, binding);
		if (conflict != null) {
			shortcutStatus = "Already assigned: " + conflict.label();
		} else if (binding >= 0 && conflictsWithLayout(config, action, KeyboardShortcut.key(binding))) {
			shortcutStatus = "Already used by a keyboard layout in this screen";
		} else if (config.setShortcutBinding(action, binding)) {
			capturingShortcut = false;
			shortcutStatus = binding == KeyboardShortcut.DISABLED ? "Shortcut disabled" : "Shortcut updated";
			keyboard.suppressHeldControlKeys();
		} else {
			shortcutStatus = "This key is reserved";
		}
	}

	static boolean conflictsWithLayout(PlayerConfig config, KeyboardShortcut action, int key) {
		if (action.activeIn(MainStateType.MUSICSELECT) && conflictsWithSelectLayout(config, key)) return true;
		if (action.activeIn(MainStateType.PLAY) || action.activeIn(MainStateType.RESULT)
				|| action.activeIn(MainStateType.COURSERESULT)) {
			for (Mode mode : KeyModes.MODES) {
				if (usesKeyboardKey(config.getPlayInputConfig(mode, PlaySide.P1).getKeyboardConfig(), key)
						|| (config.isIndependentPlaySides()
								&& usesKeyboardKey(config.getPlayInputConfig(mode, PlaySide.P2).getKeyboardConfig(), key))) return true;
			}
		}
		return false;
	}

	static boolean conflictsWithSelectLayout(PlayerConfig config, int key) {
		if (key < 0 || KeyboardShortcut.isDigit(key)) return false;
		return usesKeyboardKey(config.getMusicSelectInputConfig(PlaySide.P1).getKeyboardConfig(), key)
				|| (config.isIndependentPlaySides() && usesKeyboardKey(
						config.getMusicSelectInputConfig(PlaySide.P2).getKeyboardConfig(), key));
	}

	private static boolean usesKeyboardKey(KeyboardConfig config, int key) {
		if (config.getStart() == key || config.getSelect() == key) return true;
		for (int assigned : config.getKeyAssign()) if (assigned == key) return true;
		return false;
	}

	void returnToMusicSelect() {
		boolean saved = main.saveConfigAndReportPlayerResult();
		if (assignmentDiagnostics) Logger.getGlobal().info("KeyConfig controller assignment: player config "
				+ (saved ? "saved" : "save failed"));
		main.changeState(MainStateType.MUSICSELECT);
	}
	
	public void setKeyAssignMode(final int index) {
		if (index < 0 || index >= KeyModes.INDICES[mode].length || input == null || controllers == null || midiinput == null
				|| deviceSelectionSlot >= 0 || editingShortcuts) return;
		input.getKeyBoardInputProcesseor().setLastPressedKey(-1);
		input.getKeyBoardInputProcesseor().getMouseScratchInput().setLastMouseScratch(-1);
		for (BMControllerInputProcessor bmc : controllers) {
			bmc.setLastPressedButton(-1);
			bmc.setAssignmentTrace(true);
		}
		midiinput.clearLastPressedKey();
		assignmentDevice = "";
		assignmentResult = "";
		captureSlot = -1;
		cursorpos = index;
		keyinput = true;
	}

	private void startDeviceSelection(int slot) {
		deviceSelectionSlot = slot;
		keyboard.setLastPressedKey(-1);
		assignmentDevice = "Controller " + (slot + 1);
		assignmentResult = "Press a controller button (Esc to cancel)";
		for (var controller : controllers) controller.setDeviceSelectionCapture(true);
	}

	private void finishDeviceSelection() {
		if (deviceSelectionSlot < 0) return;
		deviceSelectionSlot = -1;
		for (var controller : controllers) controller.setDeviceSelectionCapture(false);
	}

	/**
	 * キーインデックスに対応するキーの文字列を返す
	 * 
	 * @param index 
	 * @return
	 */
	public String getKeyAssign(final int index) {
		// Lua skins may read assignments before create() has initialized the editor.
		if (assignments == null) setMode(modeSlot);
		return assignments.getText(index);
	}

	private int modeCount() {
		return config.isIndependentPlaySides() ? INDEPENDENT_MODE_ORDER.length : KeyModes.NAMES.length;
	}

	static int modeIdAt(int slot, boolean independentSides) {
		return independentSides ? INDEPENDENT_MODE_ORDER[slot] : slot;
	}

	private void setMode(int slot) {
		setMode(slot, main.getPlayerResource().getPlayerConfig());
	}

	private void setMode(int slot, PlayerConfig settings) {
		modeSlot = slot;
		config = settings;
		int modeId = modeIdAt(slot, config.isIndependentPlaySides());
		editingRightSide = modeId >= KeyModes.NAMES.length;
		int mode = this.mode = modeId % KeyModes.NAMES.length;
		assignments = new KeyAssignments(config.getPlayInputConfig(KeyModes.MODES[mode], editingRightSide ? PlaySide.P2 : PlaySide.P1), mode);

		if (cursorpos >= KeyModes.KEYS[mode].length) {
			cursorpos = 0;
		}
	}

	private boolean setKeyboardKeyAssign(int index) {
		int key = keyboard.getLastPressedKey();
		String rejection = KeyAssignments.rejection(config, assignments.getKeyboard(), index, key);
		bms.player.beatoraja.input.keyboard.WindowsConversionKeyDiagnostics.log("assignment", key,
				"target=" + index + ", result=" + (rejection == null ? "accepted" : rejection));
		if (rejection != null) {
			assignmentResult = rejection;
			keyboard.setLastPressedKey(-1);
			return false;
		}
		assignments.assignKey(index, key);
		return true;
	}

	private static String displayDeviceName(String name) {
		return name.replace('\r', ' ').replace('\n', ' ');
	}

	private void logController(BMControllerInputProcessor controller) {
		if (assignmentDiagnostics) Logger.getGlobal().info("KeyConfig controller enumerated: backend="
				+ main.getConfig().getControllerBackend() + ", device=" + controller.getAssignmentTraceId()
				+ ", name=" + displayDeviceName(controller.getName()));
	}

	private void stopAssignmentTrace() {
		if (controllers != null) for (var controller : controllers) controller.setAssignmentTrace(false);
	}

	@Override
	public void shutdown() {
		releaseView();
	}

	@Override
	public void dispose() {
		releaseView();
		super.dispose();
	}

	private void releaseView() {
		finishDeviceSelection();
		stopAssignmentTrace();
		if (titlefont != null) {
			titlefont.dispose();
			titlefont = null;
		}
		if (shape != null) {
			shape.dispose();
			shape = null;
		}
	}
}

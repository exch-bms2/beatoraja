package bms.player.beatoraja.config;

import com.badlogic.gdx.Input.Keys;

import bms.model.Mode;
import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.PlayModeConfig.KeyboardConfig;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.input.keyboard.KeyBoardInputProcesseor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

/**
 * キーコンフィグ画面のショートカット編集。選択中の行、キー入力待ち、結果の表示を持つ
 */
final class ShortcutEditor {

	/** 一覧に表示する行数 */
	static final int VISIBLE_ROWS = 10;

	private static final KeyboardShortcut[] SHORTCUTS = KeyboardShortcut.values();

	private PlayerConfig config;
	private KeyBoardInputProcesseor keyboard;

	private boolean open;
	private boolean capturing;
	private int cursor;
	private int scroll;
	private String status = "";

	void reset() {
		open = capturing = false;
		cursor = scroll = 0;
		status = "";
	}

	void open(PlayerConfig config, KeyBoardInputProcesseor keyboard) {
		this.config = config;
		this.keyboard = keyboard;
		open = true;
	}

	/** 選択中の行などを残したまま隠す */
	void hide() {
		open = false;
	}

	boolean isOpen() {
		return open;
	}

	boolean isCapturing() {
		return open && capturing;
	}

	String getStatus() {
		return status;
	}

	/**
	 * キー操作を1つ処理する
	 *
	 * @return 編集を続けるとき true、閉じる操作だったとき false
	 */
	boolean update(BMSPlayerInputProcessor input) {
		if (capturing) {
			int key = keyboard.getLastPressedKey();
			boolean cancel = input.isControlKeyPressed(ControlKeys.ESCAPE);
			if (cancel || key == Keys.ESCAPE) {
				cancelCapture();
			} else if (key != -1 && !KeyboardShortcut.isModifier(key)) {
				assign(SHORTCUTS[cursor], KeyboardShortcut.chord(key, keyboard.getLastPressedModifiers()));
			}
			if (key != -1) keyboard.setLastPressedKey(-1);
		} else if (input.isControlKeyPressed(ControlKeys.ESCAPE)) {
			close();
			return false;
		} else if (input.isControlKeyPressed(ControlKeys.UP)) {
			moveCursor(-1);
		} else if (input.isControlKeyPressed(ControlKeys.DOWN)) {
			moveCursor(1);
		} else if (input.isControlKeyPressed(ControlKeys.ENTER)) {
			startCapture();
		} else if (input.isControlKeyPressed(ControlKeys.DEL)) {
			disable();
		} else if (input.isControlKeyPressed(ControlKeys.LEFT)) {
			restoreDefault();
		} else if (input.isControlKeyPressed(ControlKeys.RIGHT)) {
			resetAll();
		}
		return true;
	}

	private boolean idle() {
		return open && !capturing && config != null;
	}

	void moveCursor(int direction) {
		if (!idle()) return;
		cursor = Math.floorMod(cursor + (direction >= 0 ? 1 : -1), SHORTCUTS.length);
	}

	/** 選択中のショートカットのキー入力待ちにする */
	void startCapture() {
		if (!idle()) return;
		keyboard.setLastPressedKey(-1);
		capturing = true;
		status = "Press a key with optional Ctrl, Shift or Alt (Esc to cancel)";
	}

	void cancelCapture() {
		if (!isCapturing()) return;
		capturing = false;
		status = "Assignment cancelled";
		keyboard.suppressHeldControlKeys();
	}

	void disable() {
		if (!idle()) return;
		assign(SHORTCUTS[cursor], KeyboardShortcut.DISABLED);
	}

	void restoreDefault() {
		if (!idle()) return;
		assign(SHORTCUTS[cursor], SHORTCUTS[cursor].defaultBinding());
	}

	void resetAll() {
		if (!idle()) return;
		config.resetShortcuts();
		status = "All shortcuts restored";
	}

	void close() {
		if (!idle()) return;
		open = false;
		status = "";
		keyboard.suppressHeldControlKeys();
		keyboard.setShortcutEditorActive(false);
	}

	void assign(KeyboardShortcut action, int binding) {
		var conflict = config.getShortcutConflict(action, binding);
		if (conflict != null) {
			status = "Already assigned: " + conflict.label();
		} else if (binding >= 0 && conflictsWithLayout(config, action, KeyboardShortcut.key(binding))) {
			status = "Already used by a keyboard layout in this screen";
		} else if (config.setShortcutBinding(action, binding)) {
			capturing = false;
			status = binding == KeyboardShortcut.DISABLED ? "Shortcut disabled" : "Shortcut updated";
			keyboard.suppressHeldControlKeys();
		} else {
			status = "This key is reserved";
		}
	}

	// ---- 一覧 ----

	/** 一覧の先頭に表示するショートカット。選択中のものが一覧に入るように動かす */
	private int listTop() {
		scroll = Math.max(cursor - VISIBLE_ROWS + 1, Math.min(cursor, scroll));
		return scroll;
	}

	private int row(int line) {
		int row = listTop() + line;
		return line >= 0 && line < VISIBLE_ROWS && row < SHORTCUTS.length ? row : -1;
	}

	boolean hasRow(int line) {
		return row(line) >= 0;
	}

	boolean isSelected(int line) {
		int row = row(line);
		return row >= 0 && row == cursor;
	}

	String getLabel(int line) {
		int row = row(line);
		return row >= 0 ? SHORTCUTS[row].label() : "";
	}

	String getBinding(int line, PlayerConfig config) {
		int row = row(line);
		return row >= 0 ? format(config.getShortcutBinding(SHORTCUTS[row])) : "";
	}

	String getScope(int line) {
		int row = row(line);
		return row >= 0 ? SHORTCUTS[row].scopeLabel() : "";
	}

	/** 行を選ぶ。選択中の行をもう一度選ぶと、キー入力待ちにする */
	void select(int line) {
		if (!idle()) return;
		int row = row(line);
		if (row < 0) return;
		if (row == cursor) {
			startCapture();
		} else {
			cursor = row;
		}
	}

	String getPosition() {
		return (cursor + 1) + " / " + SHORTCUTS.length;
	}

	static String format(int binding) {
		if (binding == KeyboardShortcut.DISABLED) return "Disabled";
		int mods = KeyboardShortcut.modifiers(binding);
		return ((mods & KeyboardShortcut.MASK_CTRL) != 0 ? "Ctrl+" : "")
				+ ((mods & KeyboardShortcut.MASK_SHIFT) != 0 ? "Shift+" : "")
				+ ((mods & KeyboardShortcut.MASK_ALT) != 0 ? "Alt+" : "")
				+ KeyAssignments.keyName(KeyboardShortcut.key(binding));
	}

	// ---- キー割り当てとの重なり ----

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
}

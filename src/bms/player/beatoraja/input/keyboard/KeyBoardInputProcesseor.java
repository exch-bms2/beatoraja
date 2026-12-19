package bms.player.beatoraja.input.keyboard;

import bms.player.beatoraja.input.BMSPlayerInputDevice;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.InputDiagnostics;
import bms.player.beatoraja.input.mouse.MouseScratchInput;
import bms.player.beatoraja.input.PollingLwjgl3Input;

import java.util.Arrays;

import bms.player.beatoraja.PlayModeConfig.KeyboardConfig;
import bms.player.beatoraja.Resolution;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.MainState.MainStateType;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.InputProcessor;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.Input.Keys;

/**
 * キーボード入力処理用クラス
 * 
 * @author exch
 */
public class KeyBoardInputProcesseor extends BMSPlayerInputDevice implements InputProcessor {

	public static final int MASK_SHIFT = 1 << 0;
	public static final int MASK_CTRL = 1 << 1;
	public static final int MASK_ALT = 1 << 2;

	private int[] keys = new int[] { Keys.Z, Keys.S, Keys.X, Keys.D, Keys.C, Keys.F, Keys.V, Keys.SHIFT_LEFT,
			Keys.CONTROL_LEFT, Keys.COMMA, Keys.L, Keys.PERIOD, Keys.SEMICOLON, Keys.SLASH, Keys.APOSTROPHE,
			Keys.BACKSLASH, Keys.SHIFT_RIGHT, Keys.CONTROL_RIGHT };
	private int[] control = new int[] { Keys.Q, Keys.W };
	private int[] configuredKeys;
	private KeyboardConfig keyboardConfig;
	private PlayerConfig shortcutProfile;
	private MainStateType shortcutScreen;
	private boolean shortcutEditorActive;
	private boolean livePlay;
	private final boolean[] heldDigitsAtEntry = new boolean[10];
	private final KeyboardShortcutInput shortcuts = new KeyboardShortcutInput();

	private MouseScratchInput mouseScratchInput;

	private final IntArray reserved;
	/**
	 * 最後に押されたキー
	 */
	private int lastPressedKey = -1;
	private int lastPressedModifiers;

	private boolean textmode = false;
	private final boolean[] suppressedTextControlKeys = new boolean[256];

	/**
	 * 画面の解像度。マウスの入力イベント処理で使用
	 */
	private Resolution resolution;

	/**
	 * 各キーのon/off状態
	 */
	private final boolean[] keystate = new boolean[256];
	/**
	 * 各キーの状態変化時間
	 */
	private final long[] keytime = new long[256];
	/**
	 * 各キーが最後に押されたときで押されてる修飾キー
	 */
	private final int[] keymodifiers = new int[256];
	/**
	 * キーの最少入力間隔(ms)
	 */
	private int duration;
	private int[] queuedGameKeys = new int[0];
	private final long[] keyboardEventTimes = new long[256];

	public KeyBoardInputProcesseor(BMSPlayerInputProcessor bmsPlayerInputProcessor, KeyboardConfig config, Resolution resolution) {
		super(bmsPlayerInputProcessor, Type.KEYBOARD);
		this.mouseScratchInput = new MouseScratchInput(bmsPlayerInputProcessor, this, config);
		this.setConfig(config);
		this.resolution = resolution;
		
		reserved = new IntArray();
		Arrays.stream(ControlKeys.values()).forEach(keys -> reserved.add(keys.keycode));
		
		Arrays.fill(keytime, Long.MIN_VALUE);
		Arrays.fill(keyboardEventTimes, Long.MIN_VALUE);
	}

	public synchronized void setConfig(KeyboardConfig config) {
		this.keyboardConfig = config;
		this.configuredKeys = config.getKeyAssign().clone();
		this.duration = config.getDuration();
		this.control = new int[] { config.getStart(), config.getSelect() };
		mouseScratchInput.setConfig(config);
		configureShortcuts();
		rebuildLaneKeys(config);
	}

	private void rebuildLaneKeys(KeyboardConfig config) {
		keys = configuredKeys.clone();
		for (int i = 0; i < keys.length; i++) {
			if ((!livePlay && KeyboardShortcut.isDigit(keys[i]))
					|| (shortcutScreen == MainStateType.MUSICSELECT && shortcuts.owns(keys[i]))) keys[i] = -1;
		}
		var mouse = config.getMouseScratchConfig();
		queuedGameKeys = java.util.stream.IntStream.range(0, keys.length)
				.filter(i -> keys[i] >= 0 && (!mouse.isMouseScratchEnabled()
						|| i >= mouse.getKeyAssign().length || mouse.getKeyAssign()[i] < 0)).toArray();
		if (Gdx.input instanceof PollingLwjgl3Input input) input.configureKeyboardEvents(textmode ? new int[0] : keys);
	}

	public synchronized void setShortcutContext(PlayerConfig profile, MainStateType screen, boolean livePlay) {
		if (this.livePlay == livePlay && shortcutProfile == profile && shortcutScreen == screen) return;
		boolean resetDigits = this.livePlay != livePlay || screen == MainStateType.MUSICSELECT
				|| shortcutScreen == MainStateType.MUSICSELECT;
		shortcutProfile = profile;
		shortcutScreen = screen;
		shortcutEditorActive = false;
		this.livePlay = livePlay;
		configureShortcuts();
		for (int i = 0; i < keys.length; i++) {
			int key = keys[i];
			if (key < 0 || !((resetDigits && KeyboardShortcut.isDigit(key))
					|| (screen == MainStateType.MUSICSELECT && shortcuts.owns(key)))) continue;
			if (keystate[key]) bmsPlayerInputProcessor.setKeyState(i, false, Long.MIN_VALUE);
			keystate[key] = false;
			keytime[key] = keyboardEventTimes[key] = Long.MIN_VALUE;
		}
		if (resetDigits) for (int key = Keys.NUM_0; key <= Keys.NUM_9; key++) {
			keystate[key] = false;
			keytime[key] = Long.MIN_VALUE;
			keyboardEventTimes[key] = Long.MIN_VALUE;
			boolean held = physicalPressed(key);
			heldDigitsAtEntry[key - Keys.NUM_0] = livePlay && held;
			suppressedTextControlKeys[key] = !livePlay && held;
		}
		rebuildLaneKeys(keyboardConfig);
	}

	private void configureShortcuts() {
		shortcuts.configure(shortcutProfile, shortcutScreen, key -> {
			// A conflicting profile edited outside KeyConfig must not steal gameplay or result input.
			if (shortcutScreen == MainStateType.MUSICSELECT || shortcutScreen == MainStateType.CONFIG
					|| shortcutScreen == MainStateType.SKINCONFIG) return true;
			for (int assigned : configuredKeys) if (key == assigned) return false;
			return key != control[0] && key != control[1];
		}, KeyBoardInputProcesseor::physicalPressed);
	}

	public synchronized void setShortcutEditorActive(boolean active) {
		shortcutEditorActive = active;
		configureShortcuts();
	}

	private static boolean physicalPressed(int key) {
		return Gdx.input != null && Gdx.input.isKeyPressed(key);
	}

	public synchronized boolean isShortcutHeld(KeyboardShortcut action) {
		return !textmode && !shortcutEditorActive && shortcutProfile != null
				&& shortcuts.held(action, shortcutProfile.getShortcutBinding(action));
	}

	public synchronized boolean consumeShortcut(KeyboardShortcut action) {
		return !imeTextMode && !shortcutEditorActive && shortcuts.consume(action);
	}

	/** The overlay owns the render-thread input while ordinary polling is suspended. */
	public synchronized boolean isOverlayTogglePressed() {
		if (textmode || shortcutProfile == null) return false;
		int binding = shortcutProfile.getShortcutBinding(KeyboardShortcut.ADJUST_SKIN);
		int key = KeyboardShortcut.key(binding);
		return binding >= 0 && Gdx.input.isKeyJustPressed(key)
				&& shortcuts.match(key, currentlyHeldModifiers()) == KeyboardShortcut.ADJUST_SKIN;
	}

	public boolean keyDown(int keycode) {
		if (WindowsConversionKeyDiagnostics.enabledFor(keycode))
			WindowsConversionKeyDiagnostics.log("keyDown", keycode,
					"textMode=" + textmode + ", ime=" + imeTextMode);
		lastPressedModifiers = currentlyHeldModifiers();
		setLastPressedKey(keycode);
		return true;
	}

	public boolean keyTyped(char keycode) {
		return false;
	}

	public boolean keyUp(int keycode) {
		return true;
	}

	public synchronized void clear() {
		// Arrays.fill(keystate, false);
		Arrays.fill(keytime, Long.MIN_VALUE);
		Arrays.fill(keyboardEventTimes, Long.MIN_VALUE);
		Arrays.fill(suppressedTextControlKeys, false);
		lastPressedKey = -1;
		mouseScratchInput.clear();
		if (Gdx.input instanceof PollingLwjgl3Input input) input.resetKeyboardEvents();
	}

    public synchronized int[] getQueuedMouseScratchGameKeys() { return mouseScratchInput.getQueuedGameKeys(); }

    public synchronized void resetWindowInput() {
        clear();
        shortcuts.reset(KeyBoardInputProcesseor::physicalPressed);
        mouseScratchInput.resetWindowInput();
        Arrays.fill(keystate, false);
        Arrays.fill(keymodifiers, 0);
    }

	public synchronized void poll(final long microtime) {
		final InputDiagnostics diagnostics = Gdx.input instanceof PollingLwjgl3Input input ? input.getDiagnostics() : null;
		if (!imeTextMode && !shortcutEditorActive)
			shortcuts.poll(KeyBoardInputProcesseor::physicalPressed, KeyBoardInputProcesseor::currentlyHeldModifiers, textmode);
		if (!textmode) {
			for (int i = 0; i < keys.length; i++) {
				if(keys[i] < 0) {
					continue;
				}
				int digit = KeyboardShortcut.isDigit(keys[i]) ? keys[i] - Keys.NUM_0 : -1;
				if (Gdx.input instanceof PollingLwjgl3Input input) {
					int value;
					if (digit >= 0 && heldDigitsAtEntry[digit]) {
						// Discard the held baseline, but keep a new press after its release in the same FIFO.
						if (input.getKeyboardEvents().pollReady(keys[i], true, microtime, Long.MIN_VALUE, 0) != 0)
							continue;
						heldDigitsAtEntry[digit] = false;
					}
					while ((value = input.getKeyboardEvents().pollReady(keys[i], keystate[keys[i]], microtime,
							keyboardEventTimes[keys[i]], duration)) >= 0) {
						if (diagnostics != null) {
							diagnostics.keyboardEventRead(keys[i], input.getKeyboardEvents().callbackTime(keys[i]),
									input.getKeyboardEvents().publicationTime(keys[i]), System.nanoTime());
							diagnostics.keyboardDecision(keys[i], true, System.nanoTime());
						}
						keystate[keys[i]] = value != 0;
						keytime[keys[i]] = microtime;
						keyboardEventTimes[keys[i]] = microtime;
						var timing = input.getKeyboardEvents().lastTrace(keys[i]);
						bmsPlayerInputProcessor.keyboardKeyChanged(microtime, i, value != 0,
								timing != null ? new KeyboardTimingTrace.Accepted(timing, System.nanoTime()) : null);
						bmsPlayerInputProcessor.setAnalogState(i, false, 0);
					}
					if (value == -2 && diagnostics != null) diagnostics.keyboardDecision(keys[i], false, System.nanoTime());
					continue;
				}
				final boolean pressed = Gdx.input.isKeyPressed(keys[i]);
				if (digit >= 0 && heldDigitsAtEntry[digit]) {
					if (!pressed) heldDigitsAtEntry[digit] = false;
					continue;
				}
				if (diagnostics != null && pressed != keystate[keys[i]])
					diagnostics.keyboardDecision(keys[i], microtime >= keytime[keys[i]] + duration * 1000, System.nanoTime());
				if (pressed != keystate[keys[i]] && microtime >= keytime[keys[i]] + duration * 1000) {
					keystate[keys[i]] = pressed;
					keytime[keys[i]] = microtime;
					keyChanged(microtime, i, pressed);
					this.bmsPlayerInputProcessor.setAnalogState(i, false, 0);
				}
			}

			final boolean startpressed = unsuppressedControlState(control[0]);
			if (startpressed != keystate[control[0]]) {
				keystate[control[0]] = startpressed;
				this.bmsPlayerInputProcessor.startChanged(startpressed);
			}
			final boolean selectpressed = unsuppressedControlState(control[1]);
			if (selectpressed != keystate[control[1]]) {
				keystate[control[1]] = selectpressed;
				this.bmsPlayerInputProcessor.setSelectPressed(selectpressed);
			}
		}
		
		for (ControlKeys key : ControlKeys.values()) {
			if (livePlay && KeyboardShortcut.isDigit(key.keycode)) continue;
			final boolean pressed = controlState(key.keycode);
			if (suppressedTextControlKeys[key.keycode]) {
				if (!pressed) {
					suppressedTextControlKeys[key.keycode] = false;
					keystate[key.keycode] = false;
					keytime[key.keycode] = Long.MIN_VALUE;
				}
				continue;
			}
			if (!(textmode && isEditingControl(key)) && pressed != keystate[key.keycode]) {
				keystate[key.keycode] = pressed;
				keytime[key.keycode] = microtime;
				keymodifiers[key.keycode] = pressed ? currentlyHeldModifiers() : 0;
			}
		}
		
		mouseScratchInput.poll(microtime);
	}

	public synchronized void poll(long microtime, long origin) {
		if (origin == bmsPlayerInputProcessor.getStartTime()) poll(microtime);
	}

	private boolean controlState(int key) {
		if (Gdx.input instanceof PollingLwjgl3Input)
			for (int assigned : keys) if (assigned == key) return keystate[key];
		return Gdx.input.isKeyPressed(key);
	}

	private boolean unsuppressedControlState(int key) {
		if ((!livePlay && KeyboardShortcut.isDigit(key))
				|| (shortcutScreen == MainStateType.MUSICSELECT && shortcuts.owns(key))) return false;
		if (suppressedTextControlKeys[key]) {
			if (!Gdx.input.isKeyPressed(key)) suppressedTextControlKeys[key] = false;
			return false;
		}
		return controlState(key);
	}

	public synchronized void suppressHeldControlKeys() {
		shortcuts.reset(KeyBoardInputProcesseor::physicalPressed);
		for (ControlKeys key : ControlKeys.values()) {
			if (livePlay && KeyboardShortcut.isDigit(key.keycode)) continue;
			suppressedTextControlKeys[key.keycode] = Gdx.input.isKeyPressed(key.keycode);
			if (KeyboardShortcut.isDigit(key.keycode))
				keytime[key.keycode] = Long.MIN_VALUE;
		}
		for (int key : control)
			suppressedTextControlKeys[key] = Gdx.input.isKeyPressed(key);
	}

	private static int currentlyHeldModifiers() {
		boolean shift = physicalPressed(Keys.SHIFT_LEFT) || physicalPressed(Keys.SHIFT_RIGHT);
		boolean ctrl = physicalPressed(Keys.CONTROL_LEFT) || physicalPressed(Keys.CONTROL_RIGHT);
		boolean alt = physicalPressed(Keys.ALT_LEFT) || physicalPressed(Keys.ALT_RIGHT);
		return (shift ? MASK_SHIFT : 0) | (ctrl ? MASK_CTRL : 0) | (alt ? MASK_ALT : 0);
	}


	public boolean getKeyState(int keycode) {
		return keystate[keycode];
	}
	
	protected void setKeyState(int keycode, boolean pressed) {
		keystate[keycode] = pressed;
	}

	public boolean isKeyPressed(int keycode) {
		if(keystate[keycode] && keytime[keycode] != Long.MIN_VALUE) {
			keytime[keycode] = Long.MIN_VALUE;
			return true;
		}
		return false;
	}

	public boolean isKeyPressed(int keycode, int heldModifiers, int... notHeldModifiers) {
		if(keystate[keycode] && keytime[keycode] != Long.MIN_VALUE) {
			int modifiers = keymodifiers[keycode];
			if ((modifiers & heldModifiers) != heldModifiers) return false;
			for (int i = 0; i < notHeldModifiers.length; i++) {
				if ((modifiers & notHeldModifiers[i]) == notHeldModifiers[i]) return false;
			}
			keytime[keycode] = Long.MIN_VALUE;
			return true;
		}
		return false;
	}

	public boolean mouseMoved(int x, int y) {
		bmsPlayerInputProcessor.mouseMoved(x, y, resolution);
		return false;
	}

	/**
	 * 旧InputProcessorのメソッド
	 * libGDX更新時に削除
	 */
	public boolean scrolled(int amount) {
		return scrolled(0, amount);
	}

	public boolean scrolled(float amountX, float amountY) {
		bmsPlayerInputProcessor.addScroll(amountX, amountY);
		return false;
	}

	public boolean touchDown(int x, int y, int point, int button) {
		bmsPlayerInputProcessor.mousePressed(x, y, button, resolution);
		return false;
	}

	public boolean touchDragged(int x, int y, int point) {
		bmsPlayerInputProcessor.mouseDragged(x, y, resolution);
		return false;
	}

	public boolean touchUp(int x, int y, int pointer, int button) {
		bmsPlayerInputProcessor.mouseReleased(x, y, button, resolution);
		return false;
	}

	@Override
	public boolean touchCancelled(int x, int y, int pointer, int button) {
		bmsPlayerInputProcessor.setMousePressed();
		bmsPlayerInputProcessor.setMouseDragged();
		return false;
	}

	public int getLastPressedKey() {
		return lastPressedKey;
	}

	public int getLastPressedModifiers() { return lastPressedModifiers; }

	public void setLastPressedKey(int lastPressedKey) {
		this.lastPressedKey = lastPressedKey;
	}

	public MouseScratchInput getMouseScratchInput() {
		return mouseScratchInput;
	}

	public synchronized void setTextInputMode(boolean textmode) {
		setTextInputMode(textmode, false);
	}

	private boolean imeTextMode;

	/** Native IME sessions reserve function keys too; legacy editing keeps its shortcuts. */
	public synchronized void setTextInputMode(boolean textmode, boolean ime) {
		if (this.textmode != textmode) shortcuts.reset(KeyBoardInputProcesseor::physicalPressed);
		if (textmode) imeTextMode = ime;
		if (!this.textmode && textmode) {
			for (ControlKeys key : ControlKeys.values()) if (isEditingControl(key)) {
				keystate[key.keycode] = false;
				keytime[key.keycode] = Long.MIN_VALUE;
			}
		}
		if (this.textmode && !textmode) {
			if (Gdx.input instanceof PollingLwjgl3Input input) input.suppressHeldConversionKeys();
			for (ControlKeys key : ControlKeys.values()) {
				if (isEditingControl(key) && Gdx.input.isKeyPressed(key.keycode)) {
					suppressedTextControlKeys[key.keycode] = true;
					keystate[key.keycode] = false;
					keytime[key.keycode] = Long.MIN_VALUE;
				}
			}
		}
		this.textmode = textmode;
		if (!textmode) imeTextMode = false;
		if (Gdx.input instanceof PollingLwjgl3Input input) input.configureKeyboardEvents(textmode ? new int[0] : keys);
	}

	public synchronized int[] getQueuedGameKeys() {
		return Gdx.input instanceof PollingLwjgl3Input ? queuedGameKeys.clone() : new int[0];
	}
	
	public boolean isReservedKey(int key) {
		return reserved.contains(key);
	}
	
	private boolean isEditingControl(ControlKeys key) {
		if (livePlay && KeyboardShortcut.isDigit(key.keycode)) return false;
		return imeTextMode || key.text || switch (key) {
			case UP, DOWN, LEFT, RIGHT, DEL, ESCAPE -> true;
			default -> false;
		};
	}

	public enum ControlKeys {
		NUM0(0, Keys.NUM_0, true),
		NUM1(1, Keys.NUM_1, true),
		NUM2(2, Keys.NUM_2, true),
		NUM3(3, Keys.NUM_3, true),
		NUM4(4, Keys.NUM_4, true),
		NUM5(5, Keys.NUM_5, true),
		NUM6(6, Keys.NUM_6, true),
		NUM7(7, Keys.NUM_7, true),
		NUM8(8, Keys.NUM_8, true),
		NUM9(9, Keys.NUM_9, true),
		
		F1(10, Keys.F1, false),
		F2(11, Keys.F2, false),
		F3(12, Keys.F3, false),
		F4(13, Keys.F4, false),
		F5(14, Keys.F5, false),
		F6(15, Keys.F6, false),
		F7(16, Keys.F7, false),
		F8(17, Keys.F8, false),
		F9(18, Keys.F9, false),
		F10(19, Keys.F10, false),
		F11(20, Keys.F11, false),
		F12(21, Keys.F12, false),
		
		UP(22, Keys.UP, false),
		DOWN(23, Keys.DOWN, false),
		LEFT(24, Keys.LEFT, false),
		RIGHT(25, Keys.RIGHT, false),
		
		ENTER(26, Keys.ENTER, true),
		DEL(27, Keys.FORWARD_DEL, false),
		ESCAPE(28, Keys.ESCAPE, false),
		;
		
		public final int id;
		
		public final int keycode;
		
		public final boolean text;
		
		private ControlKeys(int id, int keycode, boolean text) {
			this.id = id;
			this.keycode = keycode;
			this.text = text;
		}
	}

}

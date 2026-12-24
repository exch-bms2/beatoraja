package bms.player.beatoraja.config;

import java.util.function.IntConsumer;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input.Keys;

import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.PlayModeConfig;
import bms.player.beatoraja.PlayModeConfig.*;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.PollingLwjgl3Input;
import bms.player.beatoraja.input.controller.BMControllerInputProcessor;
import bms.player.beatoraja.input.controller.BMKeys;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

/**
 * 1つのモードの、キーボード・マウス皿・コントローラー・MIDI への割り当て。
 * index は割り当て番号({@link KeyModes#INDICES})で、-1 は START、-2 は SELECT を指す。
 */
final class KeyAssignments {

	private static final int PLAYER_OFFSET = 100;

	private final PlayModeConfig config;
	private final int mode;
	private final KeyboardConfig keyboard;
	private ControllerConfig[] controllers;
	private final MidiConfig midi;

	/** キーの数が足りない設定は補充する */
	KeyAssignments(PlayModeConfig config, int mode) {
		this.config = config;
		this.mode = mode;
		keyboard = config.getKeyboardConfig();
		controllers = config.getController();
		midi = config.getMidiConfig();
		validateKeyboardLength();
		validateControllerLength();
		validateMidiLength();
	}

	PlayModeConfig getConfig() {
		return config;
	}

	KeyboardConfig getKeyboard() {
		return keyboard;
	}

	ControllerConfig[] getControllers() {
		return controllers;
	}

	// ---- 割り当ての読み取り ----

	int getKey(int index) {
		if (index >= 0) {
			return keyboard.getKeyAssign()[index];
		} else if (index == -1) {
			return keyboard.getStart();
		} else if (index == -2) {
			return keyboard.getSelect();
		}
		return 0;
	}

	/** マウス皿への割り当て名。割り当てがないときは defaultText */
	String getMouseScratchText(int index, String defaultText) {
		String text = null;
		if (index >= 0) {
			text = keyboard.getMouseScratchConfig().getKeyString(index);
		} else if (index == -1) {
			text = keyboard.getMouseScratchConfig().getStartString();
		} else if (index == -2) {
			text = keyboard.getMouseScratchConfig().getSelectString();
		}
		return text != null ? text : defaultText;
	}

	int getButton(int device, int index) {
		if (index >= 0) {
			return controllers[device].getKeyAssign()[index];
		} else if (index == -1) {
			return controllers[device].getStart();
		} else if (index == -2) {
			return controllers[device].getSelect();
		}
		return 0;
	}

	MidiConfig.Input getMidi(int index) {
		if (index >= 0) {
			return midi.getKeyAssign(index);
		} else if (index == -1) {
			return midi.getStart();
		} else if (index == -2) {
			return midi.getSelect();
		}
		return new MidiConfig.Input();
	}

	String getControllerName(int device) {
		return device < config.getController().length ? config.getController()[device].getName() : "";
	}

	/** スロット({@link KeyConfiguration#SLOT_KEYBOARD} など)に対応するデバイスがあるか */
	boolean hasSlot(int slot) {
		return switch (slot) {
			case KeyConfiguration.SLOT_KEYBOARD, KeyConfiguration.SLOT_MIDI -> true;
			case KeyConfiguration.SLOT_CONTROLLER1 -> controllers.length > 0;
			case KeyConfiguration.SLOT_CONTROLLER2 -> controllers.length > 1;
			default -> false;
		};
	}

	/** 行の割り当て名。キーボード、マウス皿、コントローラー、MIDI の順に、最初に見つかったものを返す */
	String getText(int row) {
		if (row < 0 || row >= KeyModes.INDICES[mode].length) {
			return "!!!";
		}
		final int index = KeyModes.INDICES[mode][row];
		if (getKey(index) != -1) {
			return keyName(getKey(index));
		}
		final String mouse = getMouseScratchText(index, null);
		if (mouse != null) {
			return mouse;
		}
		if (getButton(0, index) != -1) {
			return BMKeys.toString(getButton(0, index));
		}
		if (config.getController().length > 1 && getButton(1, index) != -1) {
			return BMKeys.toString(getButton(1, index));
		}
		return getMidi(index) != null ? getMidi(index).toString() : "---";
	}

	/** 行の、スロットのデバイスへの割り当て名。割り当てがないときは空文字 */
	String getText(int row, int slot) {
		if (!hasSlot(slot) || row < 0 || row >= KeyModes.INDICES[mode].length) return "";
		final int index = KeyModes.INDICES[mode][row];
		final String name = switch (slot) {
			case KeyConfiguration.SLOT_KEYBOARD ->
				getMouseScratchText(index, getKey(index) != -1 ? keyName(getKey(index)) : "");
			case KeyConfiguration.SLOT_MIDI -> getMidi(index) != null ? getMidi(index).toString() : "";
			default -> {
				final int button = getButton(slot - KeyConfiguration.SLOT_CONTROLLER1, index);
				yield button != -1 ? BMKeys.toString(button) : "";
			}
		};
		return name != null ? name : "";
	}

	static String keyName(int key) {
		return Gdx.input instanceof PollingLwjgl3Input input ? input.keyName(key) : Keys.toString(key);
	}

	// ---- 割り当ての変更。レーンに割り当てると、ほかのデバイスの同じレーンへの割り当ては消える ----

	void assignKey(int index, int key) {
		reset(index);
		if (index >= 0) {
			keyboard.getKeyAssign()[index] = key;
		} else if (index == -1) {
			keyboard.setStart(key);
		} else if (index == -2) {
			keyboard.setSelect(key);
		}
	}

	void assignMouseScratch(int index, int direction) {
		reset(index);
		if (index >= 0) {
			keyboard.getMouseScratchConfig().getKeyAssign()[index] = direction;
		} else if (index == -1) {
			keyboard.getMouseScratchConfig().setStart(direction);
		} else if (index == -2) {
			keyboard.getMouseScratchConfig().setSelect(direction);
		}
	}

	/** @see #assignController(ControllerConfig[], int, String, int, IntConsumer, int) */
	int assignButton(int index, String device, int button, int onlySlot) {
		return assignController(controllers, index, device, button, this::reset, onlySlot);
	}

	void assignMidi(int index, MidiConfig.Input input) {
		reset(index);
		if (index >= 0) {
			midi.setKeyAssign(index, input);
		} else if (index == -1) {
			midi.setStart(input);
		} else if (index == -2) {
			midi.setSelect(input);
		}
	}

	private void reset(int index) {
		if (index >= 0) {
			keyboard.getKeyAssign()[index] = -1;
			for (ControllerConfig cc : controllers) {
				cc.getKeyAssign()[index] = -1;
			}
			keyboard.getMouseScratchConfig().getKeyAssign()[index] = -1;
			midi.setKeyAssign(index, null);
		}
	}

	/** すべてのデバイスから割り当てを削除する。START と SELECT のキーボードの割り当ては残す */
	void delete(int index) {
		final int noAssign = -1;
		if (index >= 0) keyboard.getKeyAssign()[index] = noAssign;
		if(index >= 0) {
			keyboard.getMouseScratchConfig().getKeyAssign()[index] = noAssign;
			for (ControllerConfig cc : controllers) {
				cc.getKeyAssign()[index] = noAssign;
			}
			midi.setKeyAssign(index, null);
		} else if (index == -1) {
			keyboard.getMouseScratchConfig().setStart(noAssign);
			for (int i = 0; i < controllers.length; i++) {
				controllers[i].setStart(noAssign);
			}
			midi.setStart(null);
		} else if (index == -2) {
			keyboard.getMouseScratchConfig().setSelect(noAssign);
			for (int i = 0; i < controllers.length; i++) {
				controllers[i].setSelect(noAssign);
			}
			midi.setSelect(null);
		}
	}

	/** slot のデバイスを既定値に戻し、ほかのデバイスの割り当てを消す */
	void restoreDefault(int slot) {
		keyboard.setKeyAssign(KeyModes.MODES[mode], slot == KeyConfiguration.SLOT_KEYBOARD);
		keyboard.getMouseScratchConfig().setKeyAssign(KeyModes.MODES[mode]);
		for (int i = 0; i < controllers.length; i++) {
			controllers[i].setKeyAssign(KeyModes.MODES[mode], i,
					slot == KeyConfiguration.SLOT_CONTROLLER1 || slot == KeyConfiguration.SLOT_CONTROLLER2);
		}
		midi.setKeyAssign(KeyModes.MODES[mode], slot == KeyConfiguration.SLOT_MIDI);
	}

	/** コントローラー1 / 2 (device = 0 / 1) を、接続中の機器から順に切り替える */
	void cycleController(int device, BMControllerInputProcessor[] connected) {
		if (connected.length == 0 || config.getController().length <= device) return;
		int index = 0;
		for (; index < connected.length; index++) {
			if (connected[index].getName().equals(config.getController()[device].getName())) {
				break;
			}
		}
		config.getController()[device]
				.setName(connected[index == connected.length ? 0 : (index + 1) % connected.length].getName());
		config.setController(config.getController());
	}

	static void selectController(ControllerConfig[] configs, int slot, String device) {
		configs[slot].setName(device);
	}

	static int assignController(ControllerConfig[] configs, int index, String device, int button,
			IntConsumer reset) {
		return assignController(configs, index, device, button, reset, -1);
	}

	/**
	 * 押されたボタンを、その機器が選ばれているコントローラー枠に割り当てる。
	 * onlySlot が 0 以上なら、その枠の機器のときだけ割り当てる。
	 *
	 * @return 割り当てた枠。割り当てなかったときは -1
	 */
	static int assignController(ControllerConfig[] configs, int index, String device, int button,
			IntConsumer reset, int onlySlot) {
		for (int slot = 0; slot < configs.length; slot++) {
			if (onlySlot >= 0 && slot != onlySlot) continue;
			var config = configs[slot];
			if (!device.equals(config.getName())) continue;
			reset.accept(index);
			if (index >= 0) config.getKeyAssign()[index] = button;
			else if (index == -1) config.setStart(button);
			else if (index == -2) config.setSelect(button);
			return slot;
		}
		return -1;
	}

	/** キーを割り当てられない理由。割り当てられるときは null */
	static String rejection(PlayerConfig config, KeyboardConfig keyboardConfig, int index, int key) {
		if (key <= Keys.UNKNOWN || key > Keys.MAX_KEYCODE) {
			return "Unrecognized key";
		}
		for (var shortcut : KeyboardShortcut.values()) {
			int binding = config.getShortcutBinding(shortcut);
			if (binding < 0 || KeyboardShortcut.key(binding) != key) continue;
			if (!shortcut.activeIn(MainStateType.PLAY) && !shortcut.activeIn(MainStateType.RESULT)
					&& !shortcut.activeIn(MainStateType.COURSERESULT)
					&& !(!KeyboardShortcut.isDigit(key) && shortcut.activeIn(MainStateType.MUSICSELECT)
							&& (keyboardConfig == config.getMusicSelectInputConfig(PlaySide.P1).getKeyboardConfig()
									|| keyboardConfig == config.getMusicSelectInputConfig(PlaySide.P2).getKeyboardConfig()))) continue;
			return "Already used by a shortcut: " + shortcut.label();
		}
		if (KeyboardShortcut.isDigit(key)) {
			var assigned = keyboardConfig.getKeyAssign();
			for (int i = 0; i < assigned.length; i++) {
				if (i == index || assigned[i] != key) continue;
				return "This number is already assigned to another lane";
			}
			if ((index != -1 && key == keyboardConfig.getStart()) || (index != -2 && key == keyboardConfig.getSelect())) {
				return "This number is already assigned to START / SELECT";
			}
		} else if (key < Keys.F1 || key > Keys.F12) {
			for (var control : ControlKeys.values()) {
				if (control.keycode == key) return "This key is reserved: " + control.name();
			}
		}
		return null;
	}

	private void validateKeyboardLength() {
		int maxKey = 0;
		for (int key : KeyModes.INDICES[mode]) {
			if (key > maxKey) {
				maxKey = key;
			}
		}
		if (keyboard.getKeyAssign().length <= maxKey) {
			int[] keys = new int[maxKey + 1];
			for (int i = 0; i < keyboard.getKeyAssign().length; i++) {
				keys[i] = keyboard.getKeyAssign()[i];
			}
			keyboard.setKeyAssign(keys);
		}
	}

	private void validateControllerLength() {
		int maxPlayer = 0;
		int maxKey = 0;
		for (int key : KeyModes.INDICES[mode]) {
			if (key / PLAYER_OFFSET > maxPlayer) {
				maxPlayer = key / PLAYER_OFFSET;
			}
			if (key % PLAYER_OFFSET > maxKey) {
				maxKey = key % PLAYER_OFFSET;
			}
		}
		if (controllers.length <= maxPlayer) {
			ControllerConfig[] configs = new ControllerConfig[maxPlayer + 1];
			for (int i = 0; i < configs.length; i++) {
				configs[i] = i < controllers.length ? controllers[i] : new ControllerConfig();
			}
			config.setController(configs);
			controllers = configs;
		}
		for (ControllerConfig controllerConfig : controllers) {
			if (controllerConfig.getKeyAssign().length <= maxKey) {
				int[] keys = new int[maxKey + 1];
				for (int i = 0; i < controllerConfig.getKeyAssign().length; i++) {
					keys[i] = controllerConfig.getKeyAssign()[i];
				}
				controllerConfig.setKeyAssign(keys);
			}
		}
	}

	private void validateMidiLength() {
		int maxKey = 0;
		for (int key : KeyModes.INDICES[mode]) {
			if (key > maxKey) {
				maxKey = key;
			}
		}
		if (midi.getKeys().length <= maxKey) {
			MidiConfig.Input[] keys = new MidiConfig.Input[maxKey + 1];
			for (int i = 0; i < keys.length; i++) {
				keys[i] = i < midi.getKeys().length ? midi.getKeys()[i] : new MidiConfig.Input();
			}
			midi.setKeys(keys);
		}
	}
}

package bms.player.beatoraja.config;

import bms.player.beatoraja.PlayModeConfig;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.input.keyboard.KeyBoardInputProcesseor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

/** Lets tests of other packages edit bindings without creating the key configuration screen. */
public final class KeyConfigurationTestSupport {
	private KeyConfigurationTestSupport() {
	}

	public static void edit(KeyConfiguration screen, PlayerConfig player, PlayModeConfig bindings, int mode) throws Exception {
		KeyboardQueueTestSupport.set(screen, KeyConfiguration.class, "config", player);
		KeyboardQueueTestSupport.set(screen, KeyConfiguration.class, "assignments", new KeyAssignments(bindings, mode));
	}

	/** Assigns a shortcut as the shortcut editor does, without suspending the shortcuts as an open editor would. */
	public static void setShortcut(PlayerConfig player, KeyBoardInputProcesseor keyboard, KeyboardShortcut action, int binding) {
		var editor = new ShortcutEditor();
		editor.open(player, keyboard);
		editor.assign(action, binding);
	}
}

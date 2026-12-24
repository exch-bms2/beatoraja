package bms.player.beatoraja.config;

import bms.player.beatoraja.PlayModeConfig;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;

/** Lets tests of other packages edit bindings without creating the key configuration screen. */
public final class KeyConfigurationTestSupport {
	private KeyConfigurationTestSupport() {
	}

	public static void edit(KeyConfiguration screen, PlayerConfig player, PlayModeConfig bindings, int mode) throws Exception {
		KeyboardQueueTestSupport.set(screen, KeyConfiguration.class, "config", player);
		KeyboardQueueTestSupport.set(screen, KeyConfiguration.class, "assignments", new KeyAssignments(bindings, mode));
	}
}

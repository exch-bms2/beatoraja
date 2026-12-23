package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.json.ListSource;
import java.util.Set;

/** キー設定のキーの一覧 */
final class KeyListSource extends ListSource {
	KeyListSource() {
		super(Set.of(SkinType.KEY_CONFIG),
				Set.of("name", "keyboard", "controller1", "controller2", "midi"), Set.of(),
				Set.of("selected", "waiting"), Set.of("select", "keyboard", "controller1", "controller2", "midi"));
	}

	private static int slot(String device) {
		return switch (device) {
			case "keyboard" -> KeyConfiguration.SLOT_KEYBOARD;
			case "controller1" -> KeyConfiguration.SLOT_CONTROLLER1;
			case "controller2" -> KeyConfiguration.SLOT_CONTROLLER2;
			default -> KeyConfiguration.SLOT_MIDI;
		};
	}

	@Override protected int first(MainState state, JsonSkin.SkinList list) {
		return state instanceof KeyConfiguration k ? k.dynamicFirst(list.visibleRows, list.scroll) : 0;
	}

	@Override protected int count(MainState state) { return state instanceof KeyConfiguration k ? k.getKeyCount() : 0; }
	@Override protected Object content(MainState state) { return count(state); }

	@Override protected String text(MainState state, int index, String field) {
		var k = (KeyConfiguration)state;
		return field.equals("name") ? k.getKeyLabel(index) : k.getKeyText(index, slot(field));
	}

	@Override protected boolean condition(MainState state, int index, String name) {
		var k = (KeyConfiguration)state;
		return name.equals("waiting") ? k.isKeyWaiting(index) : k.isKeySelected(index);
	}

	@Override protected void act(MainState state, int index, String action) {
		var k = (KeyConfiguration)state;
		if (action.equals("select")) k.selectKey(index);
		else k.startKeyAssign(index, slot(action));
	}

	@Override protected boolean hasWheel() { return true; }
	@Override protected void wheel(MainState state, JsonSkin.SkinList list, int delta) {
		if (state instanceof KeyConfiguration k) k.scrollKeys(delta);
	}
}

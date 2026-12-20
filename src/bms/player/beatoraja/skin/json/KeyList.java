package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.property.BooleanProperty;
import java.util.*;

/** Build just the visible rows. Each binding resolves its row against the current mode at runtime. */
final class KeyList {
	private KeyList() {}

	static void expand(JsonSkin.Skin skin, SkinType type) {
		if (skin.list.length == 0) return;
		if (type != SkinType.KEY_CONFIG) throw new IllegalArgumentException("keyconfig.keys requires KEY_CONFIG");
		Map<String,JsonSkin.RowTemplate> templates = new HashMap<>();
		for (var t : skin.rowTemplate)
			if (t.id == null || t.destination.length == 0 || templates.put(t.id,t) != null)
				throw new IllegalArgumentException("Invalid rowTemplate " + t.id);
		Map<String,String> labels = new HashMap<>();
		for (var text : skin.text) if (text.item != null) labels.put(text.id,text.item);
		Map<String,JsonSkin.SkinList> lists = new HashMap<>();
		for (var list : skin.list) {
			if (!"keyconfig.keys".equals(list.source) || list.id == null || !templates.containsKey(list.template)
					|| list.visibleRows < 1 || list.visibleRows > KeyConfiguration.KEY_ROWS || list.rowHeight <= 0
					|| lists.put(list.id,list) != null)
				throw new IllegalArgumentException("Invalid key list " + list.id);
		}
		var result = new ArrayList<JsonSkin.Destination>();
		for (var anchor : skin.destination) {
			var list = lists.remove(anchor.id);
			if (list == null) {
				result.add(anchor);
				continue;
			}
			for (int i=0; i<list.visibleRows; i++) {
				var row = new Row(list,i);
				for (var part : templates.get(list.template).destination)
					result.add(row.bind(part,anchor,labels.get(part.id)));
			}
		}
		if (!lists.isEmpty()) throw new IllegalArgumentException("Missing list destination " + lists.keySet());
		skin.destination = result.toArray(JsonSkin.Destination[]::new);
		skin.list = new JsonSkin.SkinList[0];
	}

	private static int slot(String field) {
		return switch (field) {
			case "keyboard" -> KeyConfiguration.SLOT_KEYBOARD;
			case "controller1" -> KeyConfiguration.SLOT_CONTROLLER1;
			case "controller2" -> KeyConfiguration.SLOT_CONTROLLER2;
			case "midi" -> KeyConfiguration.SLOT_MIDI;
			default -> throw new IllegalArgumentException("Unknown key list field " + field);
		};
	}

	private record Row(JsonSkin.SkinList list, int line) {
		int index(KeyConfiguration k) { return k.dynamicRow(line,list.visibleRows,list.scroll); }

		JsonSkin.Destination bind(JsonSkin.Destination part, JsonSkin.Destination anchor, String field) {
			var d = part.copy();
			d.dst = Arrays.stream(part.dst).map(JsonSkin.Animation::copy).toArray(JsonSkin.Animation[]::new);
			for (int i=0; i<d.dst.length; i++) {
				var a = d.dst[i];
				if (i == 0 || a.x != Integer.MIN_VALUE) a.x = list.x + (a.x == Integer.MIN_VALUE ? 0 : a.x);
				if (i == 0 || a.y != Integer.MIN_VALUE) a.y = list.y - line*list.rowHeight + (a.y == Integer.MIN_VALUE ? 0 : a.y);
			}
			if (field != null) {
				int slot = field.equals("name") ? -1 : slot(field);
				d.rowValue = state -> state instanceof KeyConfiguration k
						? slot < 0 ? k.getKeyLabel(index(k)) : k.getKeyText(index(k),slot) : "";
			}
			if (d.action != null) {
				int slot = d.action.equals("select") ? -1 : slot(d.action);
				d.rowEvent = (state,a,b) -> {
					if (!(state instanceof KeyConfiguration k)) return;
					if (slot < 0) k.selectKey(index(k));
					else k.startKeyAssign(index(k),slot);
				};
			}
			if (list.scroll && d.onWheel == null)
				d.onWheel = (state,delta,b) -> { if (state instanceof KeyConfiguration k) k.scrollKeys(delta); };
			if (d.when != null && !Set.of("selected","waiting","even","odd").contains(d.when))
				throw new IllegalArgumentException("Unknown row condition " + d.when);
			d.op = Arrays.copyOf(part.op,part.op.length + anchor.op.length + 1);
			System.arraycopy(anchor.op,0,d.op,part.op.length,anchor.op.length);
			d.op[d.op.length-1] = new JsonSkin.DestinationOption(new BooleanProperty() {
				public boolean isStatic(MainState state) { return false; }
				public boolean get(MainState state) {
					if (!(state instanceof KeyConfiguration k)) return false;
					int i = index(k);
					if (i < 0) return false;
					if (d.when == null) return true;
					return switch (d.when) {
						case "selected" -> k.isKeySelected(i);
						case "waiting" -> k.isKeyWaiting(i);
						case "even" -> i % 2 == 1;
						default -> i % 2 == 0;
					};
				}
			});
			return d;
		}
	}
}

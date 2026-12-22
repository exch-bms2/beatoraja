package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.SkinEasing;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.property.BooleanProperty;
import java.util.*;

/** Build just the visible rows. Each binding resolves its row against the current data at runtime. */
final class ListRows {
	private static final int MAX_ROWS = 64;
	static final int MAX_DURATION = 10000;

	private ListRows() {}

	static void expand(JsonSkin.Skin skin, SkinType type) {
		if (skin.list.length == 0) return;
		Map<String,JsonSkin.RowTemplate> templates = new HashMap<>();
		for (var t : skin.rowTemplate)
			if (t.id == null || t.destination.length == 0 || templates.put(t.id,t) != null)
				throw new IllegalArgumentException("Invalid rowTemplate " + t.id);
		Map<String,String> texts = new HashMap<>(), numbers = new HashMap<>();
		for (var text : skin.text) if (text.item != null) texts.put(text.id,text.item);
		for (var value : skin.value) if (value.item != null) numbers.put(value.id,value.item);
		for (var set : skin.imageset) if (set.item != null) numbers.put(set.id,set.item);
		Map<String,JsonSkin.SkinList> lists = new HashMap<>();
		for (var list : skin.list) {
			if (list.id == null || !templates.containsKey(list.template)
					|| list.visibleRows < 1 || list.visibleRows > MAX_ROWS || list.rowHeight <= 0
					|| list.cursorRow < 0 || list.cursorRow > list.visibleRows || list.wrap && list.cursorRow == 0
					|| lists.put(list.id,list) != null)
				throw new IllegalArgumentException("Invalid list " + list.id);
			var source = ListSource.of(list.source);
			if (!source.supports(type)) throw new IllegalArgumentException(list.source + " is not available on " + type);
			if (list.duration < 0 || list.duration > MAX_DURATION) throw new IllegalArgumentException("Invalid duration of list " + list.id);
			SkinEasing.parse(list.easing);
			if (list.cursorRow > 0 && !source.hasCursorRow())
				throw new IllegalArgumentException("cursorRow is not available for " + list.source);
		}
		// Rows share the IDs of their template, so their group is kept per destination.
		Map<String,String> groups = new HashMap<>();
		for (var g : skin.group) {
			for (String child : g.children)
				if (lists.containsKey(child)) {
					if (g.layout != null)
						throw new IllegalArgumentException("Put list " + child + " in a group of its own inside layout " + g.id);
					if (groups.put(child,g.id) != null) throw new IllegalArgumentException("Repeated group member " + child);
				}
			g.children = Arrays.stream(g.children).filter(c -> !lists.containsKey(c)).toArray(String[]::new);
		}
		var result = new ArrayList<JsonSkin.Destination>();
		for (var anchor : skin.destination) {
			var list = lists.remove(anchor.id);
			if (list == null) {
				result.add(anchor);
				continue;
			}
			var source = ListSource.of(list.source);
			var motion = list.duration == 0 ? null : new ListMotion(source,list,SkinEasing.parse(list.easing));
			// While scrolling, parts of one more row than usual are visible.
			for (int i=0; i<list.visibleRows + (motion == null ? 0 : 1); i++) {
				var row = new Row(source,list,i,motion);
				for (var part : templates.get(list.template).destination) {
					var d = row.bind(part,anchor,texts.get(part.id),numbers.get(part.id));
					d.group = groups.get(list.id);
					result.add(d);
				}
			}
		}
		if (!lists.isEmpty()) throw new IllegalArgumentException("Missing list destination " + lists.keySet());
		skin.destination = result.toArray(JsonSkin.Destination[]::new);
		skin.list = new JsonSkin.SkinList[0];
	}

	private record Row(ListSource source, JsonSkin.SkinList list, int line, ListMotion motion) {
		private int row(MainState state) { return (motion == null ? source.first(state,list) : motion.first(state)) + line; }

		int index(MainState state) {
			if (line == list.visibleRows && motion.shift(state) == 0) return -1;
			return source.item(state,list,row(state));
		}

		/** A short wrapped list repeats its items, but only the fixed cursor row marks the selection. */
		private boolean onCursorRow(MainState state, String when) {
			return list.cursorRow == 0 || !when.equals("selected")
					|| row(state) == source.first(state,list) + list.cursorRow - 1;
		}

		JsonSkin.Destination bind(JsonSkin.Destination part, JsonSkin.Destination anchor, String text, String number) {
			var d = part.copy();
			d.dst = Arrays.stream(part.dst).map(JsonSkin.Animation::copy).toArray(JsonSkin.Animation[]::new);
			for (int i=0; i<d.dst.length; i++) {
				var a = d.dst[i];
				if (i == 0 || a.x != Integer.MIN_VALUE) a.x = list.x + (a.x == Integer.MIN_VALUE ? 0 : a.x);
				if (i == 0 || a.y != Integer.MIN_VALUE) a.y = list.y - line*list.rowHeight + (a.y == Integer.MIN_VALUE ? 0 : a.y);
			}
			if (motion != null) {
				d.motion = motion;
				d.rowHeight = list.rowHeight;
				if (line == 0 || line == list.visibleRows)
					d.edges = new int[]{list.y - (list.visibleRows-1)*list.rowHeight, list.y + list.rowHeight};
			}
			if (text != null) {
				source.checkText(text);
				d.rowValue = state -> {
					int i = index(state);
					return i < 0 ? "" : source.display(state,i,text);
				};
			}
			if (number != null) {
				source.checkNumber(number);
				d.rowNumber = state -> {
					int i = index(state);
					return i < 0 ? Integer.MIN_VALUE : source.value(state,i,number);
				};
			}
			if (d.action != null) {
				String action = d.action;
				source.checkAction(action);
				d.rowEvent = (state,a,b) -> {
					int i = index(state);
					if (i >= 0) source.act(state,i,action);
				};
			}
			if (list.scroll && source.hasWheel() && d.onWheel == null)
				d.onWheel = (state,delta,b) -> source.wheel(state,list,delta);
			if (d.when != null) source.checkCondition(d.when);
			d.op = Arrays.copyOf(part.op,part.op.length + anchor.op.length + 1);
			System.arraycopy(anchor.op,0,d.op,part.op.length,anchor.op.length);
			d.op[d.op.length-1] = new JsonSkin.DestinationOption(new BooleanProperty() {
				public boolean isStatic(MainState state) { return false; }
				public boolean get(MainState state) {
					int i = index(state);
					return i >= 0 && (d.when == null || onCursorRow(state,d.when) && source.matches(state,i,d.when));
				}
			});
			return d;
		}
	}
}

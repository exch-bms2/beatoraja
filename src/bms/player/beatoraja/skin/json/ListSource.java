package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import java.util.Set;

/** The data behind a list. Items are addressed by their zero-based index; every read uses data already in memory. */
public abstract class ListSource {
	private final Set<SkinType> types;
	private final Set<String> texts, numbers, conditions, actions;

	protected ListSource(Set<SkinType> types, Set<String> texts, Set<String> numbers, Set<String> conditions, Set<String> actions) {
		this.types = types;
		this.texts = texts;
		this.numbers = numbers;
		this.conditions = conditions;
		this.actions = actions;
	}

	static ListSource of(String name) {
		ListSource source = name == null ? null : ScreenSkinLoaders.listSource(name);
		if (source != null) return source;
		throw new IllegalArgumentException("Unknown list source " + name);
	}

	/** Row of the first visible line. Rows count from the first item and may lie outside the data. */
	protected abstract int first(MainState state, JsonSkin.SkinList list);
	protected abstract int count(MainState state);
	/** Changes when the list shows other data, which must not look like scrolling. */
	protected abstract Object content(MainState state);

	/** The item of a row, or -1 for an empty one. */
	final int item(MainState state, JsonSkin.SkinList list, int row) {
		int count = count(state);
		if (list.wrap && count > 0) row = Math.floorMod(row, count);
		return row >= 0 && row < count ? row : -1;
	}

	/** First visible item, moved only as far as needed to keep the selected one visible. */
	protected static int keepVisible(JsonSkin.SkinList list, int selected, int count) {
		if (list.scroll) list.first = Math.max(selected - list.visibleRows + 1, Math.min(selected, list.first));
		return list.first = Math.max(0, Math.min(list.first, count - list.visibleRows));
	}

	protected String text(MainState state, int index, String field) { return ""; }
	/** Integer.MIN_VALUE when the item has no such value. */
	protected int number(MainState state, int index, String field) { return Integer.MIN_VALUE; }
	protected abstract boolean condition(MainState state, int index, String name);
	protected void act(MainState state, int index, String action) {}
	protected void wheel(MainState state, JsonSkin.SkinList list, int delta) {}
	protected boolean hasWheel() { return false; }
	protected boolean hasCursorRow() { return false; }

	final boolean supports(SkinType type) { return types.contains(type); }

	final int value(MainState state, int index, String field) {
		return field.equals("index") ? index + 1 : number(state, index, field);
	}

	final String display(MainState state, int index, String field) {
		if (texts.contains(field)) {
			String text = text(state, index, field);
			return text == null ? "" : text;
		}
		int value = value(state, index, field);
		return value == Integer.MIN_VALUE ? "" : Integer.toString(value);
	}

	final boolean matches(MainState state, int index, String name) {
		return switch (name) {
			case "even" -> index % 2 == 1;
			case "odd" -> index % 2 == 0;
			default -> condition(state, index, name);
		};
	}

	final void checkText(String field) {
		if (!texts.contains(field)) checkNumber(field);
	}

	final void checkNumber(String field) {
		if (!field.equals("index")) check(numbers, field, "field $item.");
	}

	final void checkCondition(String name) {
		if (!name.equals("even") && !name.equals("odd")) check(conditions, name, "row condition ");
	}

	final void checkAction(String name) { check(actions, name, "row action "); }

	private static void check(Set<String> names, String name, String kind) {
		if (!names.contains(name)) throw new IllegalArgumentException("Unknown " + kind + name);
	}
}

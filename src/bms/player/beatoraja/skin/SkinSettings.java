package bms.player.beatoraja.skin;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.json.JsonSkin;
import java.util.*;
import java.util.function.*;

/** Shared persistence and visibility rules for both configuration screens. */
public final class SkinSettings {
	private final SkinHeader header;
	private JsonSkin.Setting[] settings = {};
	private JsonSkin.Preset[] presets = {};
	private boolean enabled;

	SkinSettings(SkinHeader header) { this.header = header; }
	public JsonSkin.Setting[] items() { return settings; }
	public JsonSkin.Preset[] presets() { return presets; }
	public boolean enabled() { return enabled; }

	public void configure(JsonSkin.Setting[] items, JsonSkin.Preset[] actions) {
		settings = items;
		presets = actions;
		enabled = items.length > 0 || actions.length > 0;
		List<SkinHeader.CustomItem> legacy = new ArrayList<>();
		Collections.addAll(legacy, header.getCustomOptions());
		Collections.addAll(legacy, header.getCustomNumbers());
		Collections.addAll(legacy, header.getCustomFiles());
		Collections.addAll(legacy, header.getCustomOffsets());
		for (var item : legacy) enabled |= !Objects.equals(item.name,item.label) || item.visibleWhen != null;
		for (var option : header.getCustomOptions()) {
			if (option.choices == null) continue;
			var keys = new HashSet<String>();
			for (var id : option.choices) if (id != null) {
				checkKey(keys,id);
				enabled = true;
			}
		}
		if (!enabled) return;
		Set<String> keys = new HashSet<>();
		for (var item : legacy) checkKey(keys,item.name);
		for (var item : items) {
			checkKey(keys,item.id);
			if (item.name == null) item.name = item.id;
			if (!"color".equals(item.type) && !"string".equals(item.type))
				throw new IllegalArgumentException("Unknown setting type: " + item.type);
			if (item.def == null) item.def = "color".equals(item.type) ? "#FFFFFF" : "";
			if (!valid(item,item.def)) throw new IllegalArgumentException("Invalid default: " + item.id);
		}
		for (var preset : actions) {
			checkKey(keys,preset.id);
			if (preset.name == null) preset.name = preset.id;
			if (preset.values == null || preset.values.isEmpty()) throw new IllegalArgumentException("Empty preset " + preset.id);
			apply(new SkinConfig.Property(), preset);
		}
		for (var item : legacy) checkConditions(item.visibleWhen);
		for (var item : items) checkConditions(item.visibleWhen);
		for (var preset : actions) checkConditions(preset.visibleWhen);
	}

	private static void checkKey(Set<String> keys, String id) {
		if (id == null || id.isBlank() || !keys.add(id)) throw new IllegalArgumentException("Invalid or duplicate setting ID " + id);
	}

	private void checkConditions(Map<String,String> conditions) {
		if (conditions != null) for (var key : conditions.keySet())
			if (read(new SkinConfig.Property(),key) == null) throw new IllegalArgumentException("Unknown visibleWhen key " + key);
	}

	public static boolean valid(JsonSkin.Setting item, String value) {
		return value != null && (!"color".equals(item.type) || value.matches("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?"));
	}

	private static <T> T migrate(T[] entries, SkinHeader.CustomItem item, Function<T,String> key, BiConsumer<T,String> rename) {
		for (T entry : entries) if (item.name.equals(key.apply(entry))) return entry;
		for (T entry : entries) if (item.label.equals(key.apply(entry))) {
			rename.accept(entry,item.name);
			return entry;
		}
		return null;
	}

	/** Upgrade legacy labels once. An existing stable key always wins. */
	public void restore(SkinConfig.Property p) {
		if (!enabled) return;
		for (var option : header.getCustomOptions()) {
			var entry = migrate(p.getOption(),option,e -> e.name,(e,k) -> e.name = k);
			if (entry == null || option.choices == null) continue;
			if (entry.choice != null) {
				int index = Arrays.asList(option.choices).indexOf(entry.choice);
				entry.value = index < 0 ? option.getDefaultOption() : option.option[index];
			}
			entry.choice = option.choice(entry.value);
		}
		for (var n : header.getCustomNumbers()) migrate(p.getNumber(),n,e -> e.name,(e,k) -> e.name = k);
		for (var f : header.getCustomFiles()) migrate(p.getFile(),f,e -> e.name,(e,k) -> e.name = k);
		for (var o : header.getCustomOffsets()) migrate(p.getOffset(),o,e -> e.name,(e,k) -> e.name = k);
	}

	public String read(SkinConfig.Property p, String key) {
		for (var item : settings) if (item.id.equals(key)) {
			for (var e : p.getSetting()) if (item.id.equals(e.id) && valid(item,e.value)) return e.value;
			return item.def;
		}
		for (var option : header.getCustomOptions()) if (option.name.equals(key)) {
			int value = option.getDefaultOption();
			for (var e : p.getOption()) if (key.equals(e.name)) { value = e.value; break; }
			return Objects.requireNonNullElse(option.choice(value),Integer.toString(value));
		}
		for (var n : header.getCustomNumbers()) if (n.name.equals(key)) {
			for (var e : p.getNumber()) if (key.equals(e.name)) return Integer.toString(n.clamp(e.value));
			return Integer.toString(n.def);
		}
		return null;
	}

	public boolean visible(SkinConfig.Property p, Map<String,String> conditions) {
		if (conditions == null) return true;
		for (var condition : conditions.entrySet()) {
			String key = condition.getKey(), expected = condition.getValue(), actual = read(p, key);
			if (Objects.equals(expected, actual)) continue;
			if (actual == null || expected == null || Arrays.stream(settings).noneMatch(item ->
					item.id.equals(key) && "color".equals(item.type) && valid(item, expected)
							&& rgba(expected).equalsIgnoreCase(rgba(actual)))) return false;
		}
		return true;
	}

	private static String rgba(String color) {
		return color.length() == 7 ? color + "FF" : color;
	}

	public void apply(SkinConfig.Property p, JsonSkin.Preset preset) {
		for (var entry : preset.values.entrySet()) {
			String key = entry.getKey(), value = entry.getValue();
			if (!write(p,key,value)) throw new IllegalArgumentException("Invalid preset " + preset.id + ": " + key + "=" + value);
		}
	}

	private boolean write(SkinConfig.Property p, String key, String value) {
		for (var item : settings) if (item.id.equals(key) && valid(item,value)) {
			p.putSetting(key,value);
			return true;
		}
		for (var option : header.getCustomOptions()) if (option.name.equals(key)) {
			for (int i=0; i<option.option.length; i++) {
				String choice = option.choice(option.option[i]);
				if (!value.equals(Objects.requireNonNullElse(choice,Integer.toString(option.option[i])))) continue;
				var values = p.getOption();
				var stored = Arrays.stream(values).filter(e -> key.equals(e.name)).findFirst().orElse(null);
				if (stored == null) {
					var copy = Arrays.copyOf(values,values.length+1);
					stored = copy[values.length] = new SkinConfig.Option();
					stored.name = key;
					p.setOption(copy);
				}
				stored.choice = choice;
				stored.value = option.option[i];
				return true;
			}
		}
		for (var number : header.getCustomNumbers()) if (number.name.equals(key)) {
			int v = Integer.parseInt(value);
			if (v != number.clamp(v)) return false;
			var values = p.getNumber();
			for (var e : values) if (key.equals(e.name)) { e.value = v; return true; }
			var copy = Arrays.copyOf(values,values.length+1);
			var stored = copy[values.length] = new SkinConfig.NumberValue();
			stored.name = key;
			stored.value = v;
			p.setNumber(copy);
			return true;
		}
		return false;
	}
}

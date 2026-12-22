package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.skin.SkinApi;
import bms.player.beatoraja.skin.SkinType;
import java.util.*;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import java.util.logging.Logger;

/** Validate the expanded definition after includes and option selection, before GPU allocation. */
public final class SkinValidator {
    private SkinValidator() {}

    public static void unknownField(Class<?> owner, String name) {
        if ("comment".equals(name)) return;
        var sandbox = bms.player.beatoraja.preview.PreviewGuard.current();
        if (!Boolean.getBoolean("beatoraja.skin.validate") && (sandbox == null || !sandbox.isReloading())) return;
        String hint = switch (name) {
            case "defaultType" -> " (defaultCategory?)";
            case "sampleBMS" -> " (customBMS?)";
            default -> "";
        };
        Logger.getGlobal().warning("Unknown skin field: " + owner.getSimpleName() + "." + name + hint);
    }

    /** Negative IDs name images of the current song or skin, such as -100 for the stage file. */
    private static boolean builtIn(String id) {
        return id != null && id.matches("-[0-9]+");
    }

    private static void pointer(JsonSkin.Pointer p, String field, Set<Integer> custom, List<String> issues) {
        for (var event : new Event[]{p.onClick, p.onRightClick, p.onPress, p.onRelease, p.onDoubleClick,
                p.onMouseEnter, p.onMouseLeave, p.onDrag, p.onWheel, p.onFocus, p.onBlur})
            action(event, field, custom, issues);
    }

    private static void action(Event event, String field, Set<Integer> custom, List<String> issues) {
        if (event == null) return;
        int id = event.getEventId();
        if (id != Integer.MIN_VALUE && id != 0 && !custom.contains(id) && EventFactory.getRegisteredEvent(id) == null)
            issues.add(field + ".act: unknown event " + id);
    }

    public static List<String> validate(JsonSkin.Skin skin, SkinType type) {
        List<String> issues = new ArrayList<>();
        if (skin.destination != null) {
            try {
                ListRows.expand(skin,type);
                new SkinUi(skin);
            } catch (IllegalArgumentException e) {
                issues.add(e.getMessage());
            }
        }
        String problem = SkinApi.incompatibility(skin.apiVersion, skin.requires);
        if (problem != null) issues.add(problem);
        if (skin.type != type.getId()) issues.add("type: expected " + type + ", got " + skin.type);
        if (skin.w <= 0 || skin.h <= 0) issues.add("w/h: invalid resolution " + skin.w + "x" + skin.h);
        Set<Integer> events = new HashSet<>(), options = new HashSet<>(), timers = new HashSet<>();
        for (var e : skin.customEvents)
            if (!SkinPropertyMapper.isCustomEventId(e.id) || !events.add(e.id)) issues.add("customEvents: invalid or duplicate " + e.id);
        for (var t : skin.customTimers)
            if (!SkinPropertyMapper.isCustomTimerId(t.id) || !timers.add(t.id)) issues.add("customTimers: invalid or duplicate " + t.id);
        for (var property : skin.property) {
            if (property.item.length == 0) issues.add("property " + property.name + ": no items");
            for (var item : property.item)
                if (item.op <= 0 || !options.add(item.op)) issues.add("property " + property.name + ": invalid or duplicate op " + item.op);
        }
        Set<String> sources = new HashSet<>(), fonts = new HashSet<>(), images = new HashSet<>();
        for (int i = 0; i < skin.source.length; i++) {
            var source = skin.source[i];
            String field = "source[" + i + "]";
            register(sources, source.id, field, issues);
            if (source.path == null || source.path.isBlank()) issues.add(field + ".path: missing");
        }
        for (int i = 0; i < skin.font.length; i++) register(fonts, skin.font[i].id, "font[" + i + "]", issues);
        for (int i = 0; i < skin.image.length; i++) {
            var image = skin.image[i];
            String field = "image[" + i + "] (" + image.id + ")";
            register(images, image.id, field, issues);
            action(image.act, field, events, issues);
            if (image.ref != 0 && IntegerPropertyFactory.getImageIndexProperty(image.ref) == null)
                issues.add(field + ".ref: unknown image index " + image.ref);
            if (image.divx <= 0 || image.divy <= 0) issues.add(field + ": invalid divx/divy");
            if (!sources.contains(image.src)) issues.add(field + ".src: unknown source " + image.src);
        }
        for (var set : skin.imageset) {
            action(set.act, "imageset " + set.id, events, issues);
            for (String id : set.images)
                if (!images.contains(id)) issues.add("imageset " + set.id + ": unknown image " + id);
        }
        for (var v : skin.floatvalue) {
            if (!sources.contains(v.src)) issues.add("floatvalue " + v.id + ": unknown source " + v.src);
            if (v.value == null && v.ref != 0 && FloatPropertyFactory.getFloatProperty(v.ref) == null
                    && FloatPropertyFactory.getRateProperty(v.ref) == null)
                issues.add("floatvalue " + v.id + ": unknown ref " + v.ref);
        }
        for (var v : skin.slider)
            checkRate("slider " + v.id, sources, v.src, v.type, v.value, v.isRefNum, issues);
        for (var v : skin.graph)
            checkRate("graph " + v.id, sources, v.src, v.type == -1 || v.type == -2 ? 0 : v.type, v.value, v.isRefNum, issues);
        for (var value : skin.value) {
            if (!sources.contains(value.src)) issues.add("value " + value.id + ": unknown source " + value.src);
            if (value.ref != 0 && value.value == null && IntegerPropertyFactory.getIntegerProperty(value.ref) == null)
                issues.add("value " + value.id + ": unknown ref " + value.ref);
        }
        for (int i = 0; i < skin.text.length; i++) {
            var text = skin.text[i];
            if (text.ref != 0 && text.value == null && text.constantText == null && StringPropertyFactory.getStringProperty(text.ref) == null)
                issues.add("text " + text.id + ": unknown ref " + text.ref);
            if (!fonts.contains(text.font)) issues.add("text[" + i + "] (" + text.id + ").font: unknown font " + text.font);
        }
        Set<String> embedded = new HashSet<>();
        if (skin.note != null) embedded.add(skin.note.id);
        if (skin.songlist != null) embedded.add(skin.songlist.id);
        for (var judge : skin.judge) embedded.add(judge.id);
        Set<String> objects = new HashSet<>();
        for (var field : JsonSkin.Skin.class.getFields()) {
            if (Set.of("destination", "font", "source", "color", "setting", "preset", "rowTemplate", "number", "property", "filepath").contains(field.getName())) continue;
            try {
                Object value = field.get(skin);
                if (value == null) continue;
                Class<?> cls = field.getType();
                var id = (cls.isArray() ? cls.componentType() : cls).getField("id");
                if (id.getType() != String.class) continue;
                for (Object obj : value instanceof Object[] array ? array : new Object[]{value}) {
                    if (obj == null) continue;
                    String key = (String) id.get(obj);
                    if (key != null && !objects.add(key)) issues.add(field.getName() + ": duplicate object " + key);
                }
            } catch (NoSuchFieldException ignored) {
                // Configuration fields have no object ID.
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        if (skin.destination == null || skin.destination.length == 0) {
            issues.add("destination: empty");
            return issues;
        }
        for (var group : skin.group) {
            if (Arrays.stream(skin.destination).filter(d -> Objects.equals(d.id, group.id)).count() != 1)
                issues.add("group " + group.id + ": expected one destination");
            for (String child : group.children)
                if (!objects.contains(child) && !builtIn(child)) issues.add("group " + group.id + ": unknown child " + child);
        }
        for (var shape : skin.shape) {
            action(shape.act, "shape " + shape.id, events, issues);
            pointer(shape, "shape " + shape.id, events, issues);
        }
        for (var image : skin.image) pointer(image, "image " + image.id, events, issues);
        for (int i = 0; i < skin.destination.length; i++) {
            var d = skin.destination[i];
            String field = "destination[" + i + "] (" + d.id + ")";
            pointer(d, field, events, issues);
            if (d.id == null || d.id.isBlank()) issues.add(field + ".id: missing");
            else if (!objects.contains(d.id) && !builtIn(d.id)) issues.add(field + ".id: unknown object");
            for (int op : d.getOptionIds())
                if (!options.contains(Math.abs(op)) && BooleanPropertyFactory.getBooleanProperty(op) == null)
                    issues.add(field + ".op: unknown option " + op);
            int previous = Integer.MIN_VALUE;
            if (d.dst != null) for (var frame : d.dst) {
                if (frame.time == Integer.MIN_VALUE) continue;
                if (previous > frame.time) issues.add(field + ".dst: time decreased at " + frame.time);
                previous = frame.time;
            }
            if (!embedded.contains(d.id) && (d.dst == null || d.dst.length == 0)) issues.add(field + ".dst: empty");
        }
        return issues;
    }

    private static void checkRate(String field, Set<String> sources, String src, int type, FloatProperty value,
                                  boolean number, List<String> issues) {
        if (!sources.contains(src)) issues.add(field + ": unknown source " + src);
        if (value == null && type != 0 && (number ? IntegerPropertyFactory.getIntegerProperty(type) == null
                : FloatPropertyFactory.getRateProperty(type) == null)) issues.add(field + ": unknown type " + type);
    }

    private static void register(Set<String> ids, String id, String field, List<String> issues) {
        if (id == null || id.isBlank()) issues.add(field + ".id: missing");
        else if (!ids.add(id)) issues.add(field + ".id: duplicate " + id);
    }
}

package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.skin.SkinApi;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import bms.player.beatoraja.skin.property.SkinApiCatalog.Kind;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Verify the public lookup paths, then optionally emit a reproducible TSV for authors. */
public final class SkinApiCatalogTest {
    public static void main(String[] args) throws Exception {
        var ids = new EnumMap<Kind, BitSet>(Kind.class);
        var primary = new HashSet<String>();
        var names = new HashSet<String>();
        var report = new StringBuilder("apiVersion\tkind\tid\tname\tregistration\n");
        for (var entry : SkinApiCatalog.entries()) {
            Kind kind = entry.kind();
            String name = entry.name();
            Integer id = entry.id();
            check(names.add(kind + "/" + name), "Duplicate name " + entry);
            check(Objects.equals(id, SkinApiCatalog.id(kind, name)), "Wrong mapping " + entry);
            if (id == null) {
                check(switch (kind) {
                    case EVENT -> EventFactory.getEvent(name) != null;
                    case TEXT -> StringPropertyFactory.getStringProperty(name) != null;
                    default -> false;
                }, "Unknown name-only entry " + entry);
            } else {
                check(id >= 0 && id < 65536, "Invalid ID " + entry);
                if (!entry.alias()) check(primary.add(kind + "/" + id), "Duplicate ID " + entry);
                ids.computeIfAbsent(kind, k -> new BitSet()).set(id);
                check(matches(kind, name, id), "Mismatched lookup " + entry);
            }
            report.append(SkinApi.VERSION).append('\t').append(kind).append('\t')
                    .append(id == null ? "" : id).append('\t').append(name).append('\t')
                    .append(id == null ? "name-only" : entry.alias() ? "alias" : "primary").append('\n');
        }
        for (int id = 0; id < 65536; id++) {
            coverage(ids, Kind.NUMBER, id, IntegerPropertyFactory.getIntegerProperty(id));
            coverage(ids, Kind.IMAGE_INDEX, id, IntegerPropertyFactory.getImageIndexProperty(id));
            coverage(ids, Kind.OPTION, id, BooleanPropertyFactory.getBooleanProperty(id));
            coverage(ids, Kind.TEXT, id, StringPropertyFactory.getStringProperty(id));
            coverage(ids, Kind.RATE, id, FloatPropertyFactory.getRateProperty(id));
            coverage(ids, Kind.FLOAT, id, FloatPropertyFactory.getFloatProperty(id));
            coverage(ids, Kind.EVENT, id, EventFactory.getRegisteredEvent(id));
        }
        if (args.length == 1) {
            Path path = Path.of(args[0]);
            Files.createDirectories(path.getParent());
            Files.writeString(path, report);
            System.out.println(path);
        }
        System.out.println("SkinApiCatalogTest passed (" + names.size() + " names)");
    }

    private static void coverage(Map<Kind, BitSet> ids, Kind kind, int id, Object property) {
        boolean known = ids.get(kind).get(id) || kind == Kind.FLOAT && ids.get(Kind.RATE).get(id);
        if (known != (property != null)) throw new AssertionError("Catalog coverage " + kind + " " + id);
    }

    private static boolean matches(Kind kind, String name, int id) {
        return switch (kind) {
            case EVENT -> !SkinPropertyMapper.isCustomEventId(id)
                    && EventFactory.getEvent(name).getEventId() == id;
            case OFFSET -> id <= bms.player.beatoraja.skin.SkinProperty.OFFSET_MAX;
            case TIMER -> !SkinPropertyMapper.isCustomTimerId(id)
                    && TimerPropertyFactory.getTimerProperty(name).getTimerId() == id;
            case NUMBER -> IntegerPropertyFactory.getIntegerProperty(name) == IntegerPropertyFactory.getIntegerProperty(id);
            case IMAGE_INDEX -> IntegerPropertyFactory.getImageIndexProperty(name) == IntegerPropertyFactory.getImageIndexProperty(id);
            case TEXT -> StringPropertyFactory.getStringProperty(name) == StringPropertyFactory.getStringProperty(id);
            case OPTION -> BooleanPropertyFactory.getBooleanProperty(name) == BooleanPropertyFactory.getBooleanProperty(id);
            case RATE -> FloatPropertyFactory.getRateProperty(name) == FloatPropertyFactory.getRateProperty(id);
            case FLOAT -> FloatPropertyFactory.getFloatProperty(name) == FloatPropertyFactory.getFloatProperty(id);
        };
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}

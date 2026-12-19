package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinPropertyMapper;

import java.util.*;

/** Factory declarations shared by the authoring tools and named numeric references.
 * Numeric lookups in the frame loop still use the original factory caches. */
public final class SkinApiCatalog {
    public enum Kind { OPTION, NUMBER, FLOAT, RATE, TEXT, IMAGE_INDEX, EVENT, TIMER, OFFSET }
    public record Entry(Kind kind, Integer id, String name, boolean alias) {}

    private final List<Entry> entries = new ArrayList<>();
    private final BitSet timers = new BitSet();
    private final Map<Kind, Map<String, Integer>> ids = new EnumMap<>(Kind.class);

    private static class Holder {
        static final SkinApiCatalog INSTANCE = new SkinApiCatalog();
    }

    private SkinApiCatalog() {
        BooleanPropertyFactory.describe(this);
        IntegerPropertyFactory.describe(this);
        FloatPropertyFactory.describe(this);
        StringPropertyFactory.describe(this);
        EventFactory.describe(this);
        // Timer names and numeric-only families have no named enum.
        laneTimers("bomb", SkinPropertyMapper::bombTimerId);
        laneTimers("hold", SkinPropertyMapper::holdTimerId);
        laneTimers("keyon", SkinPropertyMapper::keyOnTimerId);
        laneTimers("keyoff", SkinPropertyMapper::keyOffTimerId);
        laneTimers("hcn_active", SkinPropertyMapper::hcnActiveTimerId);
        laneTimers("hcn_damage", SkinPropertyMapper::hcnDamageTimerId);
        for (var field : SkinProperty.class.getFields()) {
            String key = field.getName();
            if (field.getType() != int.class) continue;
            int id;
            try {
                id = field.getInt(null);
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
            String name = key.toLowerCase(Locale.ROOT);
            if (key.startsWith("TIMER_") && id < SkinProperty.TIMER_MAX && id >= 0) {
                if (!ids.get(Kind.TIMER).containsKey(name)) alias(Kind.TIMER, id, name);
                timers.set(id);
            } else if (key.startsWith("OFFSET_") && !key.equals("OFFSET_MAX")) {
                alias(Kind.OFFSET, id, name);
            } else if (key.startsWith("NUMBER_") && IntegerPropertyFactory.getIntegerProperty(id) != null) {
                alias(Kind.NUMBER, id, name);
            } else if (key.startsWith("BUTTON_SKINSELECT_") && SkinPropertyMapper.isSkinSelectTypeId(id)) {
                alias(Kind.EVENT, id, name.substring("button_".length()));
                alias(Kind.IMAGE_INDEX, id, name.substring("button_".length()));
            }
        }
        for (int i = 0; i < 10; i++)
            add(Kind.EVENT, SkinProperty.BUTTON_SKIN_CUSTOMIZE1 + i, "skin_customize" + (i + 1));
        for (var event : List.copyOf(entries)) {
            if (event.kind == Kind.EVENT && event.id != null
                    && bms.player.beatoraja.config.KeyConfiguration.isLr2ImageIndexId(event.id))
                alias(Kind.IMAGE_INDEX, event.id, event.name);
        }
        judgeImages(SkinProperty.VALUE_JUDGE_1P_SCRATCH, SkinProperty.VALUE_JUDGE_2P_KEY9);
        judgeImages(SkinProperty.VALUE_JUDGE_1P_KEY10, SkinProperty.VALUE_JUDGE_2P_KEY99);
        entries.sort(Comparator.comparing(Entry::kind)
                .thenComparing(Entry::id, Comparator.nullsLast(Integer::compareTo)).thenComparing(Entry::name));
    }

    private void laneTimers(String family, java.util.function.IntBinaryOperator mapper) {
        for (int side = 0; side < 2; side++) {
            String prefix = "timer_" + family + "_" + (side + 1) + "p_";
            for (int key = 0; key < 100; key++) {
                int id = mapper.applyAsInt(side, key);
                add(Kind.TIMER, id, prefix + (key == 0 ? "scratch" : "key" + key));
                timers.set(id);
            }
        }
    }

    private void judgeImages(int first, int last) {
        for (int id = first; id <= last; id++) add(Kind.IMAGE_INDEX, id, "judge_index_" + id);
    }

    void add(Kind kind, Integer id, String name) {
        register(new Entry(kind, id, name, false));
    }

    void alias(Kind kind, int id, String name) {
        register(new Entry(kind, id, name, true));
    }

    private void register(Entry entry) {
        entries.add(entry);
        if (entry.id != null)
            ids.computeIfAbsent(entry.kind, k -> new HashMap<>()).putIfAbsent(entry.name, entry.id);
    }

    public static List<Entry> entries() {
        return Collections.unmodifiableList(Holder.INSTANCE.entries);
    }

    public static boolean hasTimer(int id) {
        return id >= 0 && Holder.INSTANCE.timers.get(id);
    }

    public static Integer id(Kind kind, String name) {
        return Holder.INSTANCE.ids.get(kind).get(name);
    }
}

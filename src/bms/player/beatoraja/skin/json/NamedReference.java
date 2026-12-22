package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.skin.property.SkinApiCatalog;
import bms.player.beatoraja.skin.property.SkinApiCatalog.Kind;
import bms.player.beatoraja.skin.property.StringPropertyFactory;
import com.badlogic.gdx.utils.SerializationException;

/** Resolve only numeric reference fields. Script-valued fields keep their own name/script rules. */
public final class NamedReference {
    private NamedReference() {}

    public static boolean accepts(Object object, String field) {
        return field.equals("ref")
                || field.equals("type") && (object instanceof JsonSkin.Graph || object instanceof JsonSkin.Slider)
                || field.equals("offset") && object instanceof JsonSkin.Destination;
    }

    public static int resolve(Object object, String name, boolean isRefNum) {
        try {
            return Integer.parseInt(name);
        } catch (NumberFormatException ignored) {
            // A symbolic reference.
        }
        if (name.startsWith("$item.")) {
            String item = name.substring(6);
            if (object instanceof JsonSkin.Text text) text.item = item;
            else if (object instanceof JsonSkin.Value value) value.item = item;
            else if (object instanceof JsonSkin.ImageSet set) set.item = item;
            else throw new SerializationException("List items need a text, value or imageset: " + name);
            return 0;
        }
        Kind kind;
        if (object instanceof JsonSkin.Graph || object instanceof JsonSkin.Slider)
            kind = isRefNum ? Kind.NUMBER : Kind.RATE;
        else if (object instanceof JsonSkin.Destination) kind = Kind.OFFSET;
        else if (object instanceof JsonSkin.Text) kind = Kind.TEXT;
        else if (object instanceof JsonSkin.Value) kind = Kind.NUMBER;
        else if (object instanceof JsonSkin.FloatValue) kind = Kind.FLOAT;
        else if (object instanceof JsonSkin.Image || object instanceof JsonSkin.ImageSet) kind = Kind.IMAGE_INDEX;
        else throw new SerializationException("Unsupported ref on " + object.getClass().getSimpleName());
        Integer id = SkinApiCatalog.id(kind, name);
        if (id == null && kind == Kind.FLOAT) id = SkinApiCatalog.id(Kind.RATE, name);
        if (id != null) return id;
        if (object instanceof JsonSkin.Text text) {
            var property = StringPropertyFactory.getStringProperty(name);
            if (property != null) {
                if (text.value == null) text.value = property;
                return -1; // legacy name-only key1 ... key54
            }
        }
        throw new SerializationException("Unknown " + kind + " ref: " + name);
    }
}

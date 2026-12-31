package bms.player.beatoraja.skin;

import java.util.Set;

/** Specification level shared by JSON headers, Lua headers and runtime Lua. */
public final class SkinApi {
    private SkinApi() {}

    public static final int VERSION = 2;
    private static final Set<String> FEATURES = Set.of(
            "named_ref", "named_event", "property_probe", "keyconfig.per_key",
            "shape", "color", "group", "pointer", "ninepatch", "easing",
            "group.nested", "group.transform", "group.clip", "group.layout", "group.layout.motion",
            "setting_id", "setting_color", "setting_string", "visible_when", "preset", "keyconfig.list", "list.select", "list.ranking", "list.motion",
            "play_context", "lane", "judge_history", "gauge_info", "select_context", "select_bar", "result_context", "next_clear", "result.player", "play.player",
            "mask", "shader", "composite", "effect.layer", "anchor");

    public static boolean supports(String name) {
        return name != null && FEATURES.contains(name);
    }

    public static String incompatibility(int version, String[] required) {
        if (version < 1 || version > VERSION) return "unsupported apiVersion " + version;
        if (required != null) {
            for (String feature : required) {
                if (!supports(feature)) return "unsupported required feature " + feature;
            }
        }
        return null;
    }
}

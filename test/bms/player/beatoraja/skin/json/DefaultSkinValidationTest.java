package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.*;
import java.nio.file.Path;
import java.util.*;

public final class DefaultSkinValidationTest {
    /** Bundled music select skins besides the default one. */
    private static final String[] SAMPLES = {"skin/default/select/select.luaskin"};

    private static void checkInvalid() {
        var skin = new JsonSkin.Skin();
        skin.type = 8;
        var image = new JsonSkin.Image();
        image.id = "icon";
        image.src = "absent";
        image.act = bms.player.beatoraja.skin.property.EventFactory.getEvent(65432);
        skin.image = new JsonSkin.Image[]{image, image};
        var d = new JsonSkin.Destination();
        d.id = "missing";
        d.op = new JsonSkin.DestinationOption[]{new JsonSkin.DestinationOption(65432)};
        d.dst = new JsonSkin.Animation[]{new JsonSkin.Animation(), new JsonSkin.Animation()};
        d.dst[0].time = 10;
        d.dst[1].time = 5;
        skin.destination = new JsonSkin.Destination[]{d};
        var issues = SkinValidator.validate(skin, SkinType.KEY_CONFIG);
        for (String message : List.of("duplicate", "unknown source", "unknown object", "time decreased",
                "unknown option", "unknown event")) {
            if (issues.stream().noneMatch(i -> i.contains(message))) throw new AssertionError(message + ": " + issues);
        }
    }

    public static void main(String[] args) {
        System.setProperty("beatoraja.skin.validate", "true");
        checkInvalid();
        List<String> errors = new ArrayList<>();
        for (var entry : SkinConfig.Default.values()) check(entry.path, entry.type, errors);
        for (String path : SAMPLES) check(path, SkinType.MUSIC_SELECT, errors);
        if (!errors.isEmpty()) throw new AssertionError(String.join("\n", errors));
        System.out.println("DefaultSkinValidationTest passed: " + (SkinConfig.Default.values().length + SAMPLES.length));
    }

    private static void check(String file, SkinType type, List<String> errors) {
        Path path = Path.of(file);
        List<String> issues = new ArrayList<>();
        boolean[] parsed = {false};
        JSONSkinLoader loader = file.endsWith(".luaskin")
            ? new LuaSkinLoader(path.toAbsolutePath().getParent()) {
                @Override protected Skin loadJsonSkin(SkinHeader header, JsonSkin.Skin sk, SkinType type,
                        SkinConfig.Property property, Path p) {
                    issues.addAll(SkinValidator.validate(sk, type));
                    parsed[0] = true;
                    return null;
                }
            }
            : new JSONSkinLoader(new SkinLuaAccessor(false)) {
                @Override protected Skin loadJsonSkin(SkinHeader header, JsonSkin.Skin sk, SkinType type,
                        SkinConfig.Property property, Path p) {
                    issues.addAll(SkinValidator.validate(sk, type));
                    parsed[0] = true;
                    return null;
                }
            };
        loader.loadSkin(path, type, new SkinConfig.Property());
        if (!parsed[0]) issues.add("definition could not be read");
        for (String issue : issues) errors.add(path + ": " + issue);
    }
}

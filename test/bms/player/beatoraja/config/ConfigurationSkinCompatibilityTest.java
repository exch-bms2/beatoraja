package bms.player.beatoraja.config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;

import bms.player.beatoraja.*;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.json.*;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.property.*;
import com.badlogic.gdx.utils.IntMap;
import org.luaj.vm2.LuaValue;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

/** Configuration skin regressions without a window, audio devices, or user databases. */
public final class ConfigurationSkinCompatibilityTest {
    public static void main(String[] args) throws Exception {
        var fixture = new Fixture();
        verifyScrollAndButtons(fixture);
        verifyChangeSkinEvent(fixture);
        verifyFiles(fixture);
        verifyPreviewOffsets(fixture);
        verifyKeyEvents(fixture);
        System.out.println("ConfigurationSkinCompatibilityTest passed");
    }

    private static void verifyScrollAndButtons(Fixture f) throws Exception {
        var view = new SkinConfiguration(f.main, f.player);
        near(FloatPropertyFactory.getFloatProperty(7).get(view), 0, "no scroll range");
        set(view, SkinConfiguration.class, "customOptionOffsetMax", 5);
        var writer = FloatPropertyFactory.getRateWriter("skinselect_position");
        writer.set(view, 1);
        near(FloatPropertyFactory.getFloatProperty("skinselect_position").get(view), 1, "slider bottom");
        writer.set(view, Float.NaN); writer.set(view, Float.POSITIVE_INFINITY); writer.set(view, -1);
        near(view.getSkinSelectPosition(), 1, "invalid positions ignored");
        writer.set(view, 0);
        near(view.getSkinSelectPosition(), 0, "slider top");
        var saved = new SkinConfig(); saved.setProperties(new SkinConfig.Property());
        set(view, SkinConfiguration.class, "config", saved);
        var header = header();
        var options = new SkinHeader.CustomOption[10];
        for (int i = 0; i < options.length; i++) {
            options[i] = new SkinHeader.CustomOption("Option " + i, new int[]{1000, 1001}, new String[]{"A", "B"});
        }
        header.setCustomOptions(options);
        set(view, SkinConfiguration.class, "selectedSkinHeader", header);
        set(view, SkinConfiguration.class, "customOptions", new ArrayList<>());
        invoke(view, "updateCustomOptions");
        for (int i = 0; i < 10; i++) {
            check(SkinPropertyMapper.isSkinCustomizeButton(220 + i), "customize button " + i);
            view.executeEvent(220 + i, 1, 0);
            eq(StringPropertyFactory.getStringProperty(110 + i).get(view), "B", "custom item " + i);
            eq(saved.getProperties().getOption()[i].value, 1001, "saved custom item " + i);
            view.executeEvent(220 + i, -1, 0);
            eq(StringPropertyFactory.getStringProperty("skinitem" + (i + 1)).get(view), "A", "reverse custom item " + i);
        }
        check(!SkinPropertyMapper.isSkinCustomizeButton(219) && !SkinPropertyMapper.isSkinCustomizeButton(230), "button bounds");
        set(view, SkinConfiguration.class, "customOptionOffset", 3);
        invoke(view, "selectSkin", new Class<?>[]{int.class}, -1);
        near(view.getSkinSelectPosition(), 0, "deselection resets scroll");
        eq(view.getDisplayValue(0), "", "deselection clears item");

        for (boolean imageSet : new boolean[]{false, true}) {
            var definition = new JsonSkin.Skin();
            definition.skinSelect = new JsonSkin.SkinConfigurationProperty();
            definition.destination = new JsonSkin.Destination[0];
            if (imageSet) {
                var image = new JsonSkin.ImageSet(); image.id = "tenth"; image.act = EventFactory.getEvent(229);
                definition.imageset = new JsonSkin.ImageSet[]{image};
            } else {
                var image = new JsonSkin.Image(); image.id = "tenth"; image.act = EventFactory.getEvent(229);
                definition.image = new JsonSkin.Image[]{image};
            }
            var loaded = (SkinConfigurationSkin) new Loader().load(definition);
            check(loaded != null, "load skin selection definition");
            eq(loaded.getCustomPropertyCount(), 10, "automatic row count includes button 229");
            loaded.dispose();
        }
    }

    private static void verifyChangeSkinEvent(Fixture f) throws Exception {
        var view = new SkinConfiguration(f.main, f.player);
        var skin = new SkinConfigurationSkin(header());
        var available = new ArrayList<SkinHeader>();
        for (int i = 0; i < 3; i++) {
            var header = header();
            header.setPath(Path.of("skin/event-test-" + i + ".json"));
            available.add(header);
        }
        set(view, SkinConfiguration.class, "skin", skin);
        set(view, SkinConfiguration.class, "type", SkinType.SKIN_SELECT);
        set(view, SkinConfiguration.class, "availableSkins", available);
        set(view, SkinConfiguration.class, "selectedSkinIndex", -1);
        var event = EventFactory.getEvent("change_skin");
        check(event != null && event == EventFactory.getEvent(SkinProperty.BUTTON_CHANGE_SKIN)
                && event.getEventId() == 190, "change_skin resolves by name and legacy ID");
        try {
            event.exec(view, 0, 0);
            check(view.getSelectedSkinHeader() == available.get(0), "select first available skin");
            event.exec(view, 1, 0);
            check(view.getSelectedSkinHeader() == available.get(1), "named event selects next skin");
            view.executeEvent(190, -1, 0);
            check(view.getSelectedSkinHeader() == available.get(0), "direct legacy call selects previous skin");
            event.exec(view, -1, 0);
            check(view.getSelectedSkinHeader() == available.get(2), "reverse selection wraps");
            EventFactory.getEvent(190).exec(view, 1, 0);
            check(view.getSelectedSkinHeader() == available.get(0), "numeric event wraps forward");
            event.exec(new KeyConfiguration(f.main), 1, 0);
        } finally {
            view.shutdown();
            skin.dispose();
        }
    }

    private static void verifyFiles(Fixture f) throws Exception {
        Path directory = Files.createTempDirectory("skin-config-files");
        try {
            Files.writeString(directory.resolve("bg-found.png"), "");
            for (String selection : new String[]{"deleted.png", "Random", "bg-found.png", "found.png"}) {
                var view = new SkinConfiguration(f.main, f.player);
                var config = new SkinConfig(); var property = new SkinConfig.Property(); config.setProperties(property);
                var file = new SkinConfig.FilePath(); file.name = "Background"; file.path = selection;
                property.setFile(new SkinConfig.FilePath[]{file});
                var header = header();
                header.setCustomFiles(new SkinHeader.CustomFile[]{new SkinHeader.CustomFile("Background", directory + "/bg-*.png", "bg-found")});
                set(view, SkinConfiguration.class, "config", config);
                set(view, SkinConfiguration.class, "selectedSkinHeader", header);
                set(view, SkinConfiguration.class, "customOptions", new ArrayList<>());
                invoke(view, "updateCustomFiles");
                eq(view.getDisplayValue(0), selection.equals("Random") ? "Random" : "bg-found", "resolved file display " + selection);
                eq(file.path, selection.equals("Random") ? "Random" : "bg-found.png", "resolved saved path " + selection);
                // Item indices and labels must agree so the next click selects the next candidate.
                set(view, SkinConfiguration.class, "selectedSkinHeader", null);
                view.executeEvent(220, 1, 0);
                eq(view.getDisplayValue(0), selection.equals("Random") ? "bg-found" : "Random", "next file selection");
            }
        } finally {
            Files.deleteIfExists(directory.resolve("bg-found.png")); Files.delete(directory);
        }
    }

    private static void verifyPreviewOffsets(Fixture f) throws Exception {
        var view = new SkinConfiguration(f.main, f.player);
        var preview = new Skin(header());
        var offsets = new IntMap<SkinConfig.Offset>();
        var saved = new SkinConfig.Offset(); saved.x = 42; saved.y = 12; saved.w = 3; saved.h = 4; saved.r = 5; saved.a = 6;
        offsets.put(10, saved); preview.setOffset(offsets);
        f.offsets[10].x = 5; f.offsets[11].x = 9;
        var object = new Probe();
        object.setDestination(0, 0, 0, 10, 10, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, 0, 0, 0, 10);
        var lua = new SkinLuaAccessor(false);
        lua.exportMainStateAccessor(view);
        try {
            view.withPreviewOffsets(preview, () -> {
                object.prepareRegion(0, view);
                near(object.getOffsets()[0].x, 42, "prepared object uses preview offset");
                check(lua.exec("local s=require('main_state'); local o=s.offset(10); return o.x==42 and o.y==12 and o.w==3 and o.h==4 and o.r==5 and o.a==6 and s.offset(11).x==0").toboolean(), "Lua preview offsets");
                near(f.offsets[10].x, 5, "global offsets unchanged during preview");
            });
            near(view.getOffsetValue(10).x, 5, "UI offset restored");
            try {
                view.withPreviewOffsets(preview, () -> { throw new IllegalStateException("preview failure"); });
                throw new AssertionError("expected preview failure");
            } catch (IllegalStateException expected) { }
            near(view.getOffsetValue(10).x, 5, "offset restored after failure");
            var nested = new Skin(header());
            view.withPreviewOffsets(preview, () -> {
                view.withPreviewOffsets(nested, () -> near(view.getOffsetValue(10).x, 0, "nested preview"));
                near(view.getOffsetValue(10).x, 42, "outer preview restored");
            });
            nested.dispose();
        } finally { lua.dispose(); preview.dispose(); }

        Path path = Files.createTempFile("skin-config-preview", ".luaskin");
        try {
            Files.writeString(path, "local s=require('main_state'); return {type=6,name=tostring(s.offset(10).x),offset={{name='Position',id=10,x=true}},destination={}}");
            var property = new SkinConfig.Property(); saved.name = "Position"; property.setOffset(new SkinConfig.Offset[]{saved});
            var config = new SkinConfig(path.toString()); config.setProperties(property);
            var header = header(); header.setCustomOffsets(new SkinHeader.CustomOffset[]{new SkinHeader.CustomOffset("Position", 10, true, false, false, false, false, false)});
            set(view, SkinConfiguration.class, "config", config);
            set(view, SkinConfiguration.class, "selectedSkinHeader", header);
            set(view, SkinConfiguration.class, "type", SkinType.DECIDE);
            SkinLoader.initPixmapResourcePool(1);
            invoke(view, "loadSelectedSkinPreview");
            check(view.getSelectedSkin() != null, "load preview skin");
            near(Double.parseDouble(view.getSelectedSkin().header.getName()), 42, "Lua reads saved offset while loading");
            saved.x = 84;
            invoke(view, "reloadSelectedSkinPreview");
            near(Double.parseDouble(view.getSelectedSkin().header.getName()), 84, "edited preview reload");
            view.withPreviewOffsets(view.getSelectedSkin(), () -> near(view.getOffsetValue(10).x, 84, "loaded preview offset"));
            near(view.getOffsetValue(10).x, 5, "UI offset after loading");
        } finally { view.shutdown(); Files.deleteIfExists(path); }
    }

    private static void verifyKeyEvents(Fixture f) throws Exception {
        var view = new KeyConfiguration(f.main);
        EventFactory.getEvent(101).exec(view); // Events during loading must safely wait for input initialization.
        var input = f.main.getInputProcessor();
        set(view, KeyConfiguration.class, "input", input);
        set(view, KeyConfiguration.class, "controllers", input.getBMInputProcessor());
        set(view, KeyConfiguration.class, "midiinput", input.getMidiInputProcessor());
        invoke(view, "setMode", new Class<?>[]{int.class}, 0);
        for (Object event : new Object[]{101, "keyassign1"}) {
            set(view, KeyConfiguration.class, "keyinput", false);
            if (event instanceof Integer id) EventFactory.getEvent(id).exec(view);
            else EventFactory.getEvent((String) event).exec(view);
            check((boolean) field(view, "keyinput"), "assignment capture starts " + event);
            eq((int) field(view, "cursorpos"), 0, "assignment row " + event);
        }
        set(view, KeyConfiguration.class, "keyinput", false);
        EventFactory.getEvent(164).exec(view);
        check(!(boolean) field(view, "keyinput"), "out-of-mode assignment ignored");
        invoke(view, "setMode", new Class<?>[]{int.class}, 6); // 24-key double, including SELECT as row 54.
        for (Object event : new Object[]{164, "keyassign54"}) {
            set(view, KeyConfiguration.class, "keyinput", false);
            if (event instanceof Integer id) EventFactory.getEvent(id).exec(view);
            else EventFactory.getEvent((String) event).exec(view);
            check((boolean) field(view, "keyinput"), "last assignment capture " + event);
            eq((int) field(view, "cursorpos"), 53, "last assignment row");
        }
        set(view, KeyConfiguration.class, "keyinput", false);
        set(view, KeyConfiguration.class, "editingShortcuts", true);
        EventFactory.getEvent("keyassign1").exec(view);
        check(!(boolean) field(view, "keyinput"), "shortcut editor keeps input capture");
    }

    private static SkinHeader header() {
        var header = new SkinHeader(); header.setSourceResolution(Resolution.HD); header.setDestinationResolution(Resolution.HD); return header;
    }
    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static void invoke(Object owner, String name) throws Exception { invoke(owner, name, new Class<?>[0]); }
    private static void invoke(Object owner, String name, Class<?>[] types, Object... arguments) throws Exception {
        Method method = owner.getClass().getDeclaredMethod(name, types); method.setAccessible(true); method.invoke(owner, arguments);
    }
    private static final class Loader extends JSONSkinLoader {
        Skin load(JsonSkin.Skin skin) { return loadJsonSkin(header(), skin, SkinType.SKIN_SELECT, new SkinConfig.Property(), Path.of("skin/test.json")); }
    }
    private static final class Probe extends SkinObject {
        @Override public void draw(Skin.SkinObjectRenderer renderer) { }
        @Override public void dispose() { }
    }
    private static final class Fixture {
        final MainController main = allocate(MainController.class);
        final PlayerConfig player = new PlayerConfig();
        final SkinObject.SkinOffset[] offsets = new SkinObject.SkinOffset[MainController.offsetCount];
        Fixture() throws Exception {
            var config = new Config(); config.setAudioConfig(new AudioConfig());
            var resource = allocate(PlayerResource.class);
            set(resource, PlayerResource.class, "pconfig", player); set(resource, PlayerResource.class, "config", config);
            set(main, MainController.class, "resource", resource); set(main, MainController.class, "config", config);
            set(main, MainController.class, "player", player); set(main, MainController.class, "timer", new TimerManager());
            set(main, MainController.class, "input", input(player.getMode5().getKeyboardConfig()));
            for (int i = 0; i < offsets.length; i++) offsets[i] = new SkinObject.SkinOffset();
            set(main, MainController.class, "offset", offsets);
        }
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
    private static void eq(int actual, int expected, String label) { check(actual == expected, label + ": " + actual); }
    private static void eq(String actual, String expected, String label) { check(expected.equals(actual), label + ": " + actual); }
    private static void near(double actual, double expected, String label) { check(Math.abs(actual - expected) < .0001, label + ": " + actual); }
}

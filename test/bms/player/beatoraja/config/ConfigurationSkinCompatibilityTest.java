package bms.player.beatoraja.config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.skin.KeyConfigurationSkin;
import bms.player.beatoraja.config.skin.LR2KeyConfigSkinLoader;
import bms.player.beatoraja.config.skin.SkinConfigurationSkin;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.MusicSelectorTestSupport;
import bms.player.beatoraja.skin.json.*;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.util.Resolution;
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
        verifySettingsEditor(fixture);
        verifyPreviewOffsets(fixture);
        verifyKeyEvents(fixture);
        verifyDefaultKeyConfigSkin();
        System.out.println("ConfigurationSkinCompatibilityTest passed");
    }

    private static void verifyScrollAndButtons(Fixture f) throws Exception {
        var view = new SkinConfiguration(f.main, f.player);
        var selector = allocate(MusicSelector.class);
        MusicSelectorTestSupport.showRanking(selector, new RankingData() {
            @Override public int getPlayerType(int index) { return index; }
        });
        selector.setRankingOffset(10);
        for (int i = 0; i < 3; i++) {
            eq(IntegerPropertyFactory.getImageIndexProperty(386 + i).get(selector), 16 + i, "ranking index");
            eq(IntegerPropertyFactory.getImageIndexProperty("playertype_ranking" + (7 + i)).get(selector),
                    16 + i, "ranking by name");
        }
        set(view, SkinConfiguration.class, "type", SkinType.PLAY_24KEYS);
        eq(IntegerPropertyFactory.getImageIndexProperty(386).get(view), 1, "24K selection shares ranking ID");
        eq(IntegerPropertyFactory.getImageIndexProperty("skinselect_24key_double").get(view), 0, "24K DP not selected");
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

    private static void verifySettingsEditor(Fixture f) throws Exception {
        var view = new SkinConfiguration(f.main, f.player);
        var header = bms.player.beatoraja.skin.lua.LuaSkinLoader.loadSandboxedHeader(
                Path.of("skin/default/keyconfig/keyconfig.luaskin"));
        set(view, SkinConfiguration.class, "config", new SkinConfig());
        set(view, SkinConfiguration.class, "selectedSkinHeader", header);
        set(view, SkinConfiguration.class, "type", SkinType.SKIN_SELECT);
        invoke(view, "refreshOptions");
        check(SkinConfiguration.settingWriter(0).bind(view) == null, "ordinary option passes click through");
        var title = SkinConfiguration.settingWriter(2).bind(view);
        SkinConfiguration.settingWriter(1).set(view, "#123456");
        eq(view.getDisplayValue(1), "#123456", "edit color");
        view.executeEvent(224, 1, 0);
        eq(view.getCategoryName(1), "一覧の行数", "preset reveals rows");
        title.set(view, "設定");
        eq(view.getDisplayValue(3), "設定", "bound title follows item");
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
        com.badlogic.gdx.utils.GdxNativesLoader.load();
        try (var gl = new bms.player.beatoraja.skin.MockTextureEnvironment()) {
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
            var previous = view.getSelectedSkin();
            set(view, SkinConfiguration.class, "skin", new SkinConfigurationSkin(header()));
            set(view, SkinConfiguration.class, "availableSkins", new ArrayList<>(java.util.List.of(header)));
            set(view, SkinConfiguration.class, "selectedSkinIndex", 0);
            view.togglePreviewPause();
            Files.writeString(path, "return {type=6,name='broken',destination={{id='missing'}}}");
            view.hotReload();
            check(view.getSelectedSkin() == previous, "invalid reload keeps last preview");
            Files.writeString(path, "return {type=6,name='new',destination={{id=-1,dst={{x=1,y=1,w=8,h=8}}}}}");
            view.hotReload();
            check(view.getSelectedSkin() != previous, "fixed definition replaces previous skin");
            eq(view.getSelectedSkin().header.getName(), "new", "new preview header");
            check(((bms.player.beatoraja.preview.PreviewContext) field(view, "previewContext")).isPaused(), "reload keeps pause");
            check(PreviewWatcher.relevant("a.LUA") && PreviewWatcher.relevant("b.png")
                    && !PreviewWatcher.relevant("c.cim"), "watch source files only");
        } finally { view.shutdown(); Files.deleteIfExists(path); }
    }

    private static void verifyLuaEvents(KeyConfiguration view) {
        var lua = new SkinLuaAccessor(false);
        var skin = new KeyConfigurationSkin(header());
        view.setSkin(skin);
        int[] custom = new int[3];
        skin.addCustomEvent(new CustomEvent(1001, (state, first, second) -> {
            custom[0]++;
            custom[1] = first;
            custom[2] = second;
            state.executeEvent(1001); // a recursive custom action must not re-enter itself
        }, null, 0));
        try {
            lua.exportMainStateAccessor(view);
            lua.exec("""
                    local s = require("main_state")
                    assert(s.has_option("keyconfig_waiting_input") and not s.option(3108))
                    assert(s.has_number(71) and s.has_number("score") and not s.has_number(65536))
                    assert(s.has_text("key1") and s.has_text(3100) and not s.has_text("missing"))
                    assert(s.has_float_number("music_progress") and s.has_float_number(85))
                    assert(s.has_offset("offset_all") and s.offset("offset_all").x == s.offset(10).x)
                    assert(not s.has_offset(200) and s.offset("missing") == nil)
                    assert(s.has_timer("timer_keyon_1p_key42") and s.has_timer(40))
                    assert(s.timer("timer_ready") == s.timer(40))
                    assert(s.has_event_index("keyconfig_mode") and s.event_index("keyconfig_mode") == s.event_index(143))
                    assert(s.has_event("keyassign1") and s.has_event(101))
                    assert(not s.has_event(1998) and not s.event_exec(1998))
                    assert(not s.has_event(65535) and not s.event_exec("missing"))
                    assert(not s.event_exec("open_document") and not s.has_event(212))
                    assert(s.event_exec("keyconfig_cursor", 1) and s.text(3101) == "2 KEY")
                    assert(s.event_exec(3100, -1) and s.text(3101) == "1 KEY")
                    assert(s.event_exec(3101) and s.option(3108))
                    assert(s.event_exec("keyconfig_cancel") and not s.option(3108))
                    assert(s.has_event(1001) and s.event_exec(1001, -2, 7))
                    """);
            check(Arrays.equals(custom, new int[]{1, -2, 7}), "custom args and re-entry guard");
        } finally {
            lua.dispose();
            view.setSkin(null);
        }
    }

    private static void verifyKeyEvents(Fixture f) throws Exception {
        var view = new KeyConfiguration(f.main);
        EventFactory.getEvent(101).exec(view); // Events during loading must safely wait for input initialization.
        EventFactory.getEvent("keyassign1").exec(view);
        check(!(boolean) field(view, "keyinput"), "assignment waits for input initialization");
        var input = f.main.getInputProcessor();
        set(view, KeyConfiguration.class, "input", input);
        set(view, KeyConfiguration.class, "controllers", input.getBMInputProcessor());
        set(view, KeyConfiguration.class, "midiinput", input.getMidiInputProcessor());
        invoke(view, "setMode", new Class<?>[]{int.class}, 0);
        verifyLuaEvents(view);
        // The names keep the row meaning; the numbers 101- now follow LR2 (select a target, no capture).
        set(view, KeyConfiguration.class, "cursorpos", 3);
        EventFactory.getEvent(101).exec(view);
        check(!(boolean) field(view, "keyinput"), "LR2 target button only selects");
        eq((int) field(view, "cursorpos"), 0, "LR2 1P KEY1 row");
        set(view, KeyConfiguration.class, "cursorpos", 3);
        EventFactory.getEvent("keyassign1").exec(view);
        check((boolean) field(view, "keyinput"), "assignment capture starts keyassign1");
        eq((int) field(view, "cursorpos"), 0, "assignment row keyassign1");
        set(view, KeyConfiguration.class, "keyinput", false);
        EventFactory.getEvent(164).exec(view);
        check(!(boolean) field(view, "keyinput"), "164 is no longer a row assignment");
        invoke(view, "setMode", new Class<?>[]{int.class}, 6); // 24-key double, including SELECT as row 54.
        EventFactory.getEvent("keyassign54").exec(view);
        check((boolean) field(view, "keyinput"), "last assignment capture");
        eq((int) field(view, "cursorpos"), 53, "last assignment row");
        set(view, KeyConfiguration.class, "keyinput", false);
        set(view, KeyConfiguration.class, "editingShortcuts", true);
        EventFactory.getEvent("keyassign1").exec(view);
        check(!(boolean) field(view, "keyinput"), "shortcut editor keeps input capture");
        set(view, KeyConfiguration.class, "editingShortcuts", false);
        check(StringPropertyFactory.getStringProperty("key1") != null, "row name key1");
        check(StringPropertyFactory.getStringProperty("key54") != null, "row name key54");
        check(StringPropertyFactory.getStringProperty(48) == null && StringPropertyFactory.getStringProperty(240) == null,
                "row strings are name-only");
        verifyLr2KeyConfig(view);
    }

    /** LR2 key config skin IDs: pages, target buttons, cursor frames and device slots. */
    private static void verifyLr2KeyConfig(KeyConfiguration view) throws Exception {
        // Target buttons map to rows of the current mode.
        int[][] table = {
                // mode, rightSide, button, row
                {1, 0, 101, 0}, {1, 0, 107, 6}, {1, 0, 110, 7}, {1, 0, 111, 8}, {1, 0, 112, 9}, {1, 0, 113, 10},
                {1, 0, 108, -1}, {1, 0, 121, -1}, {1, 1, 121, 0}, {1, 1, 101, -1}, {1, 1, 133, 10},
                {4, 0, 121, 9}, {4, 0, 127, 15}, {4, 0, 130, 16}, {4, 0, 131, 17}, {4, 0, 132, 18}, {4, 0, 133, 19},
                {4, 0, 112, 18},
                {0, 0, 105, 4}, {0, 0, 110, 5}, {0, 0, 111, 6}, {0, 0, 106, -1}, {0, 0, 112, 7},
                {3, 0, 121, 7}, {3, 0, 130, 12}, {3, 0, 131, 13}, {3, 0, 132, 14}, {3, 0, 133, 15},
                {2, 0, 109, 8}, {2, 0, 110, -1}, {2, 0, 112, 9}, {2, 0, 113, 10}, {2, 0, 121, -1},
                {5, 0, 101, -1}, {6, 0, 121, -1}, {1, 0, 114, -1}, {1, 0, 140, -1}};
        for (int[] row : table) {
            eq(KeyConfiguration.lr2ButtonRow(row[0], row[1] != 0, row[2]), row[3],
                    "LR2 button " + row[2] + " in mode " + row[0] + (row[1] != 0 ? " 2P" : ""));
        }
        var keys = (String[][]) staticField(KeyConfiguration.class, "KEYS");
        eq(keys[4][KeyConfiguration.lr2ButtonRow(4, false, 130)], "2P-F-SCR", "14K 2P SC LEFT label");
        eq(keys[3][KeyConfiguration.lr2ButtonRow(3, false, 125)], "2P-5 KEY", "10K 2P KEY5 label");
        eq(keys[0][KeyConfiguration.lr2ButtonRow(0, false, 111)], "R-SCR", "5K SC RIGHT label");

        invoke(view, "setMode", new Class<?>[]{int.class}, 1); // 7 KEYS
        set(view, KeyConfiguration.class, "cursorpos", 0);
        check(BooleanPropertyFactory.getBooleanProperty(400).get(view), "7KEY page");
        check(!BooleanPropertyFactory.getBooleanProperty(401).get(view), "not 9KEY page");
        check(!BooleanPropertyFactory.getBooleanProperty(402).get(view), "not 5KEY page");
        check(BooleanPropertyFactory.getBooleanProperty("keyconfig_mode_7keys").get(view), "7 KEYS mode option");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_MODE_5KEYS + 1).get(view), "mode option id");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_MODE).get(view), "7 KEYS", "mode name");
        eq(StringPropertyFactory.getStringProperty("keyconfig_target").get(view), "1 KEY", "target name");
        eq(image(view, 143), 0, "page frame");
        eq(image(view, 101), 1, "selected target");
        eq(image(view, 102), 0, "other target");
        eq(image(view, 121), Integer.MIN_VALUE, "2P target hidden in 7 KEYS");
        eq(image(view, 140), 1, "cursor frame");
        eq(image(view, 141), Integer.MIN_VALUE, "other page cursor hidden");
        EventFactory.getEvent(140).exec(view, 1, 0);
        eq((int) field(view, "cursorpos"), 1, "cursor next");
        eq(image(view, 140), 2, "cursor next frame");
        EventFactory.getEvent(140).exec(view, -1, 0);
        EventFactory.getEvent(140).exec(view, -1, 0);
        eq((int) field(view, "cursorpos"), 10, "cursor wraps to SELECT");
        eq(image(view, 140), 11, "SELECT frame");
        EventFactory.getEvent(140).exec(view, 1, 0);
        eq((int) field(view, "cursorpos"), 0, "cursor skips unused 2P targets");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CURSOR).exec(view, 1, 0);
        eq((int) field(view, "cursorpos"), 1, "row cursor");

        // 14 KEYS: both START buttons select the same row; the frame follows the clicked one.
        invoke(view, "setMode", new Class<?>[]{int.class}, 4);
        EventFactory.getEvent(132).exec(view);
        eq((int) field(view, "cursorpos"), 18, "2P START row");
        eq(image(view, 140), 21, "2P START frame");
        eq(image(view, 132), 1, "2P START selected");
        eq(image(view, 112), 0, "1P START not selected");
        EventFactory.getEvent("keyconfig_target1").exec(view);
        eq((int) field(view, "cursorpos"), 0, "target by name");

        // Slots: #0 keyboard, #1 controller 1, #2 controller 2 (DP), #3 MIDI, #4- unused.
        var keyboard = (PlayModeConfig.KeyboardConfig) field(view, "keyboardConfig");
        eq(StringPropertyFactory.getStringProperty(40).get(view),
                com.badlogic.gdx.Input.Keys.toString(keyboard.getKeyAssign()[0]), "keyboard slot text");
        eq(StringPropertyFactory.getStringProperty(44).get(view), "", "unused slot text");
        eq(StringPropertyFactory.getStringProperty("keyconfig_slot5").get(view), "", "unused slot by name");
        eq(image(view, 150), 0, "keyboard slot");
        eq(image(view, 152), 0, "controller 2 slot in DP");
        eq(image(view, 154), Integer.MIN_VALUE, "unused slot hidden");
        EventFactory.getEvent(154).exec(view);
        check(!(boolean) field(view, "keyinput"), "unused slot ignored");
        EventFactory.getEvent(151).exec(view);
        check((boolean) field(view, "keyinput"), "controller 1 slot capture");
        eq((int) field(view, "captureSlot"), KeyConfiguration.SLOT_CONTROLLER1, "capture slot");
        eq(image(view, 151), 1, "capturing slot frame");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_WAITING_INPUT).get(view), "waiting option");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_STATUS).get(view),
                "Waiting for Controller 1 input (Esc to cancel)", "waiting status");
        EventFactory.getEvent(140).exec(view, 1, 0);
        eq((int) field(view, "cursorpos"), 0, "cursor locked while waiting");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CANCEL).exec(view);
        check(!(boolean) field(view, "keyinput"), "cancel");
        eq((int) field(view, "captureSlot"), -1, "capture slot reset");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ASSIGN).exec(view);
        eq((int) field(view, "captureSlot"), -1, "any-device capture");
        EventFactory.getEvent("keyconfig_cancel").exec(view);

        invoke(view, "setMode", new Class<?>[]{int.class}, 1);
        eq(image(view, 152), Integer.MIN_VALUE, "no controller 2 slot in SP");
        check(!BooleanPropertyFactory.getBooleanProperty("keyconfig_controller2").get(view), "controller 2 option");

        // Controller assignment can be limited to one controller slot.
        var configs = new PlayModeConfig.ControllerConfig[]{new PlayModeConfig.ControllerConfig(), new PlayModeConfig.ControllerConfig()};
        configs[0].setName("A"); configs[1].setName("B");
        configs[0].setKeyAssign(new int[]{-1}); configs[1].setKeyAssign(new int[]{-1});
        eq(KeyConfiguration.assignController(configs, 0, "A", 3, i -> {}, 1), -1, "wrong controller for slot");
        eq(KeyConfiguration.assignController(configs, 0, "B", 3, i -> {}, 1), 1, "controller for slot");
        eq(configs[1].getKeyAssign()[0], 3, "slot assignment");

        // LR2 pages: 9 KEYS and 5 KEYS, and skipping 24 KEYS modes for LR2 skins.
        invoke(view, "setMode", new Class<?>[]{int.class}, 2);
        check(BooleanPropertyFactory.getBooleanProperty(401).get(view) && !BooleanPropertyFactory.getBooleanProperty(400).get(view), "9KEY page");
        eq(image(view, 143), 1, "9KEY page frame");
        invoke(view, "setMode", new Class<?>[]{int.class}, 3);
        check(BooleanPropertyFactory.getBooleanProperty(402).get(view), "10 KEYS uses 5KEY page");
        invoke(view, "setMode", new Class<?>[]{int.class}, 5);
        eq(image(view, 143), Integer.MIN_VALUE, "24 KEYS has no LR2 page");
        check(!BooleanPropertyFactory.getBooleanProperty(400).get(view), "24 KEYS no 7KEY page");
        var skin = new KeyConfigurationSkin(header());
        view.setSkin(skin);
        invoke(view, "setMode", new Class<?>[]{int.class}, 4);
        EventFactory.getEvent(143).exec(view, 1, 0);
        eq(view.getModeIndex(), 5, "beatoraja skins reach 24 KEYS");
        skin.setLr2Layout(true);
        invoke(view, "setMode", new Class<?>[]{int.class}, 4);
        EventFactory.getEvent(143).exec(view, 1, 0);
        eq(view.getModeIndex(), 0, "LR2 skins skip 24 KEYS");
        EventFactory.getEvent(143).exec(view, -1, 0);
        eq(view.getModeIndex(), 4, "LR2 skins skip 24 KEYS backwards");
        view.setSkin(null);
        verifyListView(view);
        verifyShortcutEditor(view);
        verifyKeyView(view);
        verifyLr2TestPanel(view);
    }

    /** Shortcut editor values and events, and which skins draw the editor themselves. */
    private static void verifyShortcutEditor(KeyConfiguration view) throws Exception {
        var originalInput = com.badlogic.gdx.Gdx.input;
        var originalKeyboard = field(view, "keyboard");
        com.badlogic.gdx.Gdx.input = (com.badlogic.gdx.Input) java.lang.reflect.Proxy.newProxyInstance(
                com.badlogic.gdx.Input.class.getClassLoader(), new Class<?>[]{com.badlogic.gdx.Input.class},
                (proxy, method, arguments) -> method.getReturnType() == boolean.class ? false
                        : method.getReturnType() == int.class ? 0
                        : method.getReturnType() == long.class ? 0L
                        : method.getReturnType() == float.class ? 0f : null);
        try {
            var input = bms.player.beatoraja.input.KeyboardQueueTestSupport.input(
                    (PlayModeConfig.KeyboardConfig) field(view, "keyboardConfig"));
            set(view, KeyConfiguration.class, "keyboard", field(input, "kbinput"));
            verifyShortcutEditorEvents(view);
        } finally {
            set(view, KeyConfiguration.class, "keyboard", originalKeyboard);
            com.badlogic.gdx.Gdx.input = originalInput;
        }
    }

    private static void verifyShortcutEditorEvents(KeyConfiguration view) throws Exception {
        var shortcuts = bms.player.beatoraja.input.keyboard.KeyboardShortcut.values();
        var player = (PlayerConfig) field(view, "config");
        check(!BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_EDITOR).get(view), "not editing");
        check(!BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_ROW1).get(view), "no rows outside editor");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_ASSIGN).exec(view);
        check(!(boolean) field(view, "capturingShortcut"), "shortcut events wait for the editor");
        set(view, KeyConfiguration.class, "shortcutCursor", 0);
        set(view, KeyConfiguration.class, "shortcutScroll", 0);
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUTS).exec(view);
        check(view.isEditingShortcuts(), "open shortcut editor");
        check(BooleanPropertyFactory.getBooleanProperty("keyconfig_shortcut_editor").get(view), "editor option");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ASSIGN).exec(view);
        check(!(boolean) field(view, "keyinput"), "key config events wait while editing shortcuts");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_SHORTCUT_ROW1_LABEL).get(view),
                shortcuts[0].label(), "first shortcut label");
        eq(StringPropertyFactory.getStringProperty("keyconfig_shortcut1_binding").get(view),
                KeyConfiguration.formatShortcut(player.getShortcutBinding(shortcuts[0])), "first shortcut binding");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_SHORTCUT_ROW1_SCOPE + 1).get(view),
                shortcuts[1].scopeLabel(), "second shortcut scope");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_SHORTCUT_POSITION).get(view),
                "1 / " + shortcuts.length, "shortcut position");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_ROW1_SELECTED).get(view), "first row selected");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_ROW1 + 2).exec(view);
        eq((int) field(view, "shortcutCursor"), 2, "row click selects");
        check(!(boolean) field(view, "capturingShortcut"), "first click only selects");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_DISABLE).exec(view);
        eq(player.getShortcutBinding(shortcuts[2]), bms.player.beatoraja.input.keyboard.KeyboardShortcut.DISABLED, "disable");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_DEFAULT).exec(view);
        eq(player.getShortcutBinding(shortcuts[2]), shortcuts[2].defaultBinding(), "default");
        EventFactory.getEvent("keyconfig_shortcut3").exec(view);
        check((boolean) field(view, "capturingShortcut"), "second click captures");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_CAPTURING).get(view), "capturing option");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_CURSOR).exec(view, 1, 0);
        eq((int) field(view, "shortcutCursor"), 2, "cursor locked while capturing");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_CLOSE).exec(view);
        check(!(boolean) field(view, "capturingShortcut") && view.isEditingShortcuts(), "close cancels capture first");
        for (int i = 0; i < 12; i++) EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_CURSOR).exec(view, 1, 0);
        int cursor = (int) field(view, "shortcutCursor");
        int top = Math.max(0, cursor - KeyConfiguration.SHORTCUT_VISIBLE_ROWS + 1);
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_SHORTCUT_ROW1_SELECTED + cursor - top).get(view),
                "selected row follows scrolling");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_SHORTCUT_ROW1_LABEL).get(view),
                shortcuts[top].label(), "shortcut list scrolled");

        // Skins without the shortcut editor option keep the Java editor and hide the skin while editing.
        var skin = new KeyConfigurationSkin(header());
        var plain = new Probe(); plain.setDrawCondition(new int[]{SkinProperty.OPTION_KEYCONFIG_WAITING_INPUT});
        skin.add(plain);
        view.setSkin(skin);
        check(!view.skinDrawsShortcuts() && !view.drawsSkin(), "plain skin hidden in shortcut editor");
        var editorSkin = new KeyConfigurationSkin(header());
        var editor = new Probe(); editor.setDrawCondition(new int[]{SkinProperty.OPTION_KEYCONFIG_SHORTCUT_EDITOR});
        editorSkin.add(plain); editorSkin.add(editor);
        view.setSkin(editorSkin);
        check(view.skinDrawsShortcuts() && view.drawsSkin(), "editor skin draws shortcut editor");
        view.setSkin(null);

        EventFactory.getEvent("keyconfig_shortcut_close").exec(view);
        check(!view.isEditingShortcuts(), "close shortcut editor");
        check(view.drawsSkin(), "skin drawn outside shortcut editor");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SHORTCUT_RESET_ALL).exec(view);
    }

    /** List rows for the default skin: scrolling, selection and per-device cells. */
    /**
     * An LR2 CSV skin shaped like RED_BELT: keys shown only while panel 7 is closed (-27), a TEST PLAY button made of
     * overlapping buttons, "plus only" 2 for backwards, and a panel-0 button that closes the panel.
     */
    private static void verifyLr2TestPanel(KeyConfiguration view) throws Exception {
        com.badlogic.gdx.utils.GdxNativesLoader.load();
        Path theme = Files.createTempDirectory("lr2-keyconfig-");
        var originalInput = com.badlogic.gdx.Gdx.input;
        var originalFiles = com.badlogic.gdx.Gdx.files;
        Path image = theme.resolve("a.png"), csv = theme.resolve("keyconfig.lr2skin");
        try (var gl = new MockTextureEnvironment()) {
            com.badlogic.gdx.Gdx.files = new com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files();
            com.badlogic.gdx.Gdx.input = (com.badlogic.gdx.Input) java.lang.reflect.Proxy.newProxyInstance(
                    com.badlogic.gdx.Input.class.getClassLoader(), new Class<?>[]{com.badlogic.gdx.Input.class},
                    (proxy, method, arguments) -> method.getReturnType() == boolean.class ? false
                            : method.getReturnType() == int.class ? 0 : null);
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(46, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                    "png", image.toFile());
            Files.writeString(csv, String.join("\n",
                    "#INFORMATION,8,test,test",
                    "#IMAGE,LR2files\\Theme\\a.png",
                    lr2Button(101, 2, 0, 0), lr2Destination(0, 0, -27),
                    lr2Button(102, 2, 0, 0), lr2Destination(50, 0, -27),
                    lr2Button(140, 23, 0, 2), lr2Destination(100, 0, 400), // backwards only
                    lr2Button(140, 23, 0, 1), lr2Destination(150, 0, 400), // forwards only
                    lr2Button(7, 1, 0, 0), lr2Destination(200, 0, -27), // TEST PLAY: three overlapping buttons
                    lr2Button(101, 1, 0, 0), lr2Destination(200, 0, 0),
                    lr2Button(140, 1, 0, 2), lr2Destination(200, 0, 400),
                    lr2Button(7, 1, 0, 0), lr2Destination(250, 0, 0), // close button
                    lr2Button(102, 2, -1, 0), lr2Destination(300, 0, 0), // only while no panel is open
                    ""));

            var config = view.main.getConfig();
            config.setSkinpath(theme.toString());
            config.setResolution(Resolution.SD);
            var headers = new bms.player.beatoraja.skin.lr2.LR2SkinHeaderLoader(config);
            var header = headers.loadSkin(csv, view, new SkinConfig.Property());
            var loader = new LR2KeyConfigSkinLoader(header.getResolution(), config);
            header.setSourceResolution(Resolution.SD);
            header.setDestinationResolution(Resolution.SD);
            KeyConfigurationSkin skin = loader.loadSkin(view, header, headers.getOption());

            var midi = field(view, "midiinput");
            var keyMap = midi.getClass().getDeclaredField("keyMap");
            keyMap.setAccessible(true);
            keyMap.set(midi, java.lang.reflect.Array.newInstance(keyMap.getType().getComponentType(), 256));
            set(view.main.getInputProcessor(), bms.player.beatoraja.input.BMSPlayerInputProcessor.class, "lastAnalogValue", new float[256]);
            invoke(view, "setMode", new Class<?>[]{int.class}, 1); // 7 KEYS
            set(view, KeyConfiguration.class, "cursorpos", 4);
            set(view, KeyConfiguration.class, "cursorButton", 0);
            view.timer.setMainState(view);
            view.setSkin(skin);
            try {
                skin.prepare(view);
                SkinObject[] objects = skin.getAllSkinObjects();
                eq(objects.length, 9, "objects with -27 survive loading");
                var input = view.main.getInputProcessor();

                click(view, skin, objects, 100);
                eq(view.getCursor(), 3, "plus only 2 moves backwards");
                click(view, skin, objects, 140);
                eq(view.getCursor(), 2, "plus only 2 ignores the clicked half");
                click(view, skin, objects, 150);
                eq(view.getCursor(), 3, "plus only 1 moves forwards");
                click(view, skin, objects, 0);
                eq(view.getCursor(), 0, "key button selects");
                set(view, KeyConfiguration.class, "cursorpos", 3);

                click(view, skin, objects, 200);
                eq(view.getPanelState(), 7, "TEST PLAY reaches the panel button below the others");
                eq(view.getCursor(), 3, "selection kept while the panel opens");
                check(view.timer.isTimerOn(SkinProperty.TIMER_PANEL7_ON), "panel 7 timer");
                check(BooleanPropertyFactory.getBooleanProperty(27).get(view), "option 27 while open");
                check(!BooleanPropertyFactory.getBooleanProperty(-27).get(view), "option -27 while open");
                click(view, skin, objects, 300);
                EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_SLOT1).exec(view);
                view.changeMode(1);
                check(view.getCursor() == 3 && !view.isWaitingInput() && view.getModeIndex() == 1, "no editing while the panel is open");

                input.setKeyState(0, true, 1);
                input.setKeyState(8, true, 1);
                invoke(view, "updateKeyTest");
                check(view.timer.isTimerOn(SkinProperty.TIMER_KEYON_1P_SCRATCH) && view.timer.isTimerOn(101)
                        && !view.timer.isTimerOn(102), "pressed keys light up");
                input.setKeyState(0, false, 2);
                invoke(view, "updateKeyTest");
                check(!view.timer.isTimerOn(101) && view.timer.isTimerOn(121), "released key");

                click(view, skin, objects, 250);
                eq(view.getPanelState(), 0, "panel-0 button closes the panel");
                check(view.timer.isTimerOn(SkinProperty.TIMER_PANEL7_OFF) && !view.timer.isTimerOn(SkinProperty.TIMER_PANEL7_ON)
                        && !view.timer.isTimerOn(SkinProperty.TIMER_KEYON_1P_SCRATCH), "timers after closing");
                click(view, skin, objects, 300);
                eq(view.getCursor(), 1, "panel -1 button works again");
            } finally {
                view.setSkin(null);
            }
        } finally {
            com.badlogic.gdx.Gdx.input = originalInput;
            com.badlogic.gdx.Gdx.files = originalFiles;
            Files.deleteIfExists(image);
            Files.deleteIfExists(csv);
            Files.delete(theme);
        }
    }

    private static String lr2Button(int type, int frames, int panel, int plusOnly) {
        return "#SRC_BUTTON,0,0,0,0,46,4," + frames + ",1,0,0," + type + ",1," + panel + "," + plusOnly;
    }

    private static String lr2Destination(int x, int y, int option) {
        return "#DST_BUTTON,0,0," + x + "," + y + ",46,20,0,255,255,255,255,0,0,0,0,0,0," + option + ",0,0";
    }

    private static void click(KeyConfiguration view, KeyConfigurationSkin skin, SkinObject[] objects, int x) {
        for (var object : objects) object.prepare(0, view);
        skin.mousePressed(view, 0, x + 3, Resolution.SD.height - 10);
    }

    /** Per-key values for graphical skins: they follow the mode's rows and do not scroll. */
    private static void verifyKeyView(KeyConfiguration view) throws Exception {
        invoke(view, "setMode", new Class<?>[]{int.class}, 6); // 24 KEYS DOUBLE: 54 rows
        set(view, KeyConfiguration.class, "cursorpos", 40);
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_KEY1 + 53).get(view), "key 54 exists");
        check(!BooleanPropertyFactory.getBooleanProperty("keyconfig_key55").get(view), "no key 55");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_KEY1_SELECTED + 40).get(view), "key 41 selected");
        check(BooleanPropertyFactory.getBooleanProperty("keyconfig_key41_selected").get(view), "selected by name");
        check(!BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_KEY1_WAITING + 40).get(view), "not waiting");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_KEY1_LABEL + 53).get(view), "SELECT", "key 54 label");
        eq(StringPropertyFactory.getStringProperty("keyconfig_key1_label").get(view), "1P-C1", "key label by name");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_KEY1_LABEL).get(view), "1P-C1",
                "key strings do not scroll");

        invoke(view, "setMode", new Class<?>[]{int.class}, 1); // 7 KEYS
        set(view, KeyConfiguration.class, "cursorpos", 0);
        var keyboard = (PlayModeConfig.KeyboardConfig) field(view, "keyboardConfig");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_KEY1_KEYBOARD + 2).get(view),
                com.badlogic.gdx.Input.Keys.toString(keyboard.getKeyAssign()[2]), "key 3 keyboard");
        eq(StringPropertyFactory.getStringProperty("keyconfig_key3_keyboard").get(view),
                com.badlogic.gdx.Input.Keys.toString(keyboard.getKeyAssign()[2]), "key keyboard by name");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_KEY1_CONTROLLER2 + 2).get(view), "", "no controller 2 in SP");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_KEY1_LABEL + 11).get(view), "", "no key 12 in 7 KEYS");

        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_KEY1 + 7).exec(view);
        eq(view.getCursor(), 7, "key click selects");
        check(!view.isWaitingInput(), "first click only selects");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_KEY1 + 11).exec(view);
        eq(view.getCursor(), 7, "missing key ignored");
        EventFactory.getEvent("keyconfig_key8").exec(view);
        check(view.isWaitingInput() && view.getCaptureSlot() == -1, "second click waits for any device");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_KEY1_WAITING + 7).get(view), "key 8 waiting");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_KEY1 + 2).exec(view);
        eq(view.getCursor(), 7, "keys locked while waiting");
        view.cancel();
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_KEY1_MIDI + 4).exec(view);
        check(view.isWaitingInput() && view.getCaptureSlot() == KeyConfiguration.SLOT_MIDI && view.getCursor() == 4, "key MIDI assign");
        view.cancel();
        EventFactory.getEvent("keyconfig_key2_controller1").exec(view);
        check(view.isWaitingInput() && view.getCaptureSlot() == KeyConfiguration.SLOT_CONTROLLER1 && view.getCursor() == 1,
                "key controller 1 assign by name");
        view.cancel();
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_KEY1_CONTROLLER2).exec(view);
        check(!view.isWaitingInput(), "no controller 2 in SP");
        set(view, KeyConfiguration.class, "cursorpos", 0);
    }

    private static void verifyListView(KeyConfiguration view) throws Exception {
        invoke(view, "setMode", new Class<?>[]{int.class}, 1); // 7 KEYS: 11 rows
        set(view, KeyConfiguration.class, "cursorpos", 0);
        set(view, KeyConfiguration.class, "scrollpos", 0);
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_ROW1 + 10).get(view), "row 11 exists");
        check(!BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_ROW1 + 11).get(view), "row 12 empty");
        check(BooleanPropertyFactory.getBooleanProperty("keyconfig_row1_selected").get(view), "row 1 selected");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_ROW1_LABEL + 7).get(view), "F-SCR", "row 8 label");
        eq(StringPropertyFactory.getStringProperty("keyconfig_row8_label").get(view), "F-SCR", "row label by name");
        var keyboard = (PlayModeConfig.KeyboardConfig) field(view, "keyboardConfig");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_ROW1_KEYBOARD + 2).get(view),
                com.badlogic.gdx.Input.Keys.toString(keyboard.getKeyAssign()[2]), "row 3 keyboard");
        eq(StringPropertyFactory.getStringProperty("keyconfig_row3_controller2").get(view), "", "no controller 2 in SP");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_POSITION).get(view), "1 / 11", "position");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ROW1 + 4).exec(view);
        eq((int) field(view, "cursorpos"), 4, "row click selects");
        check(!(boolean) field(view, "keyinput"), "first click only selects");
        EventFactory.getEvent("keyconfig_row5").exec(view);
        check((boolean) field(view, "keyinput"), "second click assigns");
        eq((int) field(view, "captureSlot"), -1, "row click accepts any device");
        EventFactory.getEvent("keyconfig_cancel").exec(view);
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ROW1_MIDI + 2).exec(view);
        eq((int) field(view, "cursorpos"), 2, "cell click selects row");
        eq((int) field(view, "captureSlot"), KeyConfiguration.SLOT_MIDI, "cell click limits device");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_WAITING_KEYBOARD + 3).get(view), "waiting MIDI option");
        check(!BooleanPropertyFactory.getBooleanProperty("keyconfig_waiting_slot1").get(view), "not waiting keyboard");
        EventFactory.getEvent("keyconfig_cancel").exec(view);
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ROW1_CONTROLLER2).exec(view);
        check(!(boolean) field(view, "keyinput"), "no controller 2 cell in SP");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_ROW1 + 12).exec(view);
        eq((int) field(view, "cursorpos"), 2, "empty row ignored");

        invoke(view, "setMode", new Class<?>[]{int.class}, 6); // 24 KEYS DOUBLE: 54 rows, scrolls
        set(view, KeyConfiguration.class, "cursorpos", 0);
        set(view, KeyConfiguration.class, "scrollpos", 0);
        for (int i = 0; i < 20; i++) EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CURSOR).exec(view, 1, 0);
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_ROW1_SELECTED + 15).get(view), "cursor on last line");
        var keys = (String[][]) staticField(KeyConfiguration.class, "KEYS");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_ROW1_LABEL).get(view), keys[6][5], "list scrolled");
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CURSOR).exec(view, -1, 0);
        EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CURSOR).exec(view, -1, 0);
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_ROW1_LABEL).get(view), keys[6][5], "list keeps position");
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_KEYCONFIG_ROW1_SELECTED + 13).get(view), "cursor line 14");
        for (int i = 0; i < 35; i++) EventFactory.getEvent(SkinProperty.BUTTON_KEYCONFIG_CURSOR).exec(view, 1, 0);
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_ROW1_LABEL + 15).get(view), keys[6][53], "last row on last line");
        eq(StringPropertyFactory.getStringProperty(SkinProperty.STRING_KEYCONFIG_POSITION).get(view), "54 / 54", "last position");
    }

    /** The default key config skin only refers to IDs the key config screen defines. */
    private static void verifyDefaultKeyConfigSkin() throws Exception {
        var globals = org.luaj.vm2.lib.jse.JsePlatform.standardGlobals();
        var module = globals.loadfile("skin/default/keyconfig/keyconfigmain.lua").call();
        var skin = module.get("main").call();
        eq(module.get("header").get("type").toint(), 8, "skin type");
        var texts = skin.get("text");
        check(texts.length() > 0, "texts");
        for (int i = 1; i <= texts.length(); i++) {
            var raw = texts.get(i).get("ref");
            if (raw.tojstring().startsWith("$item.")) continue;
            int ref = raw.optint(0);
            if (ref != 0) check(StringPropertyFactory.getStringProperty(ref) != null, "text ref " + ref);
        }
        var destinations = skin.get("destination");
        var customOptions = new HashSet<Integer>();
        var properties = module.get("header").get("property");
        for (int i = 1; i <= properties.length(); i++) {
            var items = properties.get(i).get("item");
            for (int j = 1; j <= items.length(); j++) customOptions.add(items.get(j).get("op").toint());
        }
        check(customOptions.equals(Set.of(900, 901)), "view options");
        int conditions = 0;
        for (int i = 1; i <= destinations.length(); i++) {
            var op = destinations.get(i).get("op");
            if (op.isnil()) continue;
            for (int j = 1; j <= op.length(); j++) {
                int option = Math.abs(op.get(j).toint());
                check(customOptions.contains(option) || BooleanPropertyFactory.getBooleanProperty(option) != null, "op " + op.get(j));
                conditions++;
            }
        }
        check(conditions > 0, "conditions");
        var list = skin.get("list").get(1);
        eq(list.get("visibleRows").toint(), 16, "default row count");
        eq(list.get("source").tojstring(), "keyconfig.keys", "dynamic list");
        var actions = new HashSet<String>();
        var template = skin.get("rowTemplate").get(1).get("destination");
        for (int i = 1; i <= template.length(); i++)
            if (!template.get(i).get("action").isnil()) actions.add(template.get(i).get("action").tojstring());
        check(actions.equals(Set.of("select","keyboard","controller1","controller2","midi")), "template actions");
        var images = skin.get("image");
        var acts = new HashSet<Integer>();
        for (int i = 1; i <= images.length(); i++) {
            int act = images.get(i).get("act").optint(0);
            if (act != 0) acts.add(act);
        }
        check(destinationsWith(destinations, 3115) > 0 && destinationsWith(destinations, -3115) > 0, "both views");
        check(destinationsWith(destinations, 900) > 0 && destinationsWith(destinations, 901) > 0, "list and controller views");
        // The controller view has one click area for every row of every mode, and none beyond.
        var imageActs = new java.util.HashMap<String, Integer>();
        for (int i = 1; i <= images.length(); i++) {
            imageActs.put(images.get(i).get("id").tojstring(), images.get(i).get("act").optint(0));
        }
        var shapes = skin.get("shape");
        for (int i = 1; i <= shapes.length(); i++) {
            imageActs.put(shapes.get(i).get("id").tojstring(), shapes.get(i).get("act").optint(0));
        }
        var keys = (String[][]) staticField(KeyConfiguration.class, "KEYS");
        for (int mode = 0; mode < keys.length; mode++) {
            int modeOption = SkinProperty.OPTION_KEYCONFIG_MODE_5KEYS + mode;
            var rows = new java.util.TreeSet<Integer>();
            for (int i = 1; i <= destinations.length(); i++) {
                var destination = destinations.get(i);
                Integer act = imageActs.get(destination.get("id").tojstring());
                if (act == null || act < SkinProperty.BUTTON_KEYCONFIG_KEY1 || act >= SkinProperty.BUTTON_KEYCONFIG_KEY1 + KeyConfiguration.KEY_ROWS) continue;
                var op = destination.get("op");
                boolean inMode = false;
                for (int j = 1; !op.isnil() && j <= op.length(); j++) inMode |= op.get(j).toint() == modeOption;
                if (inMode) check(rows.add(act - SkinProperty.BUTTON_KEYCONFIG_KEY1), "key placed twice: mode " + mode + " act " + act);
            }
            eq(rows.size(), keys[mode].length, "controller view keys in mode " + mode);
            eq(rows.last(), keys[mode].length - 1, "controller view last key in mode " + mode);
        }
        for (int act : new int[]{150, 151, 152, 153, 3114, 3115, 3116, 3117, 3118, 3119, 3220, 3229, 143, 3101, 3102, 3103, 3104, 3105, 3106, 3107, 3108, 3109, 3110, 3111, 3112, 3113}) {
            check(acts.contains(act), "act " + act);
        }
    }

    private static int destinationsWith(LuaValue destinations, int option) {
        int count = 0;
        for (int i = 1; i <= destinations.length(); i++) {
            var op = destinations.get(i).get("op");
            for (int j = 1; !op.isnil() && j <= op.length(); j++) if (op.get(j).toint() == option) { count++; break; }
        }
        return count;
    }

    private static int image(KeyConfiguration view, int id) {
        return IntegerPropertyFactory.getImageIndexProperty(id).get(view);
    }

    private static Object staticField(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name); field.setAccessible(true); return field.get(null);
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
        final SkinOffset[] offsets = new SkinOffset[MainController.offsetCount];
        Fixture() throws Exception {
            var config = new Config(); config.setAudioConfig(new AudioConfig());
            var resource = allocate(PlayerResource.class);
            set(resource, PlayerResource.class, "pconfig", player); set(resource, PlayerResource.class, "config", config);
            set(main, MainController.class, "resource", resource); set(main, MainController.class, "config", config);
            set(main, MainController.class, "player", player); set(main, MainController.class, "timer", new TimerManager());
            set(main, MainController.class, "input", input(player.getMode5().getKeyboardConfig()));
            for (int i = 0; i < offsets.length; i++) offsets[i] = new SkinOffset();
            set(main, MainController.class, "offset", offsets);
        }
    }
    private static void check(boolean value, String label) { if (!value) throw new AssertionError(label); }
    private static void eq(int actual, int expected, String label) { check(actual == expected, label + ": " + actual); }
    private static void eq(String actual, String expected, String label) { check(expected.equals(actual), label + ": " + actual); }
    private static void near(double actual, double expected, String label) { check(Math.abs(actual - expected) < .0001, label + ": " + actual); }
}

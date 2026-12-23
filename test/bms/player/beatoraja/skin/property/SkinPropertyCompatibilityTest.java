package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.property.SkinApiCatalog.Kind;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Existing skins refer to properties by the IDs and names in property-names.tsv, so none of its lines may
 * change or go away. SkinApiCatalogTest checks that the catalog agrees with the lookups; this test fixes
 * what the catalog and the lookups offer.
 *
 * <p>After adding a property, run this class with the path of the file to rewrite it, and check that the
 * diff only has added lines.
 */
public final class SkinPropertyCompatibilityTest {
    private static final Path EXPECTED = Path.of("test/resources/skin/property-names.tsv");
    private static final String HEADER = "kind\tid\tname\tflags";

    public static void main(String[] args) throws Exception {
        verifySpellings();
        List<String> actual = describe();
        if (args.length == 1) {
            Path path = Path.of(args[0]);
            Files.createDirectories(path.toAbsolutePath().getParent());
            Files.writeString(path, HEADER + "\n" + String.join("\n", actual) + "\n");
            System.out.println(path);
            return;
        }
        List<String> expected = Files.readAllLines(EXPECTED, StandardCharsets.UTF_8);
        check(expected.get(0).equals(HEADER), "Unexpected header in " + EXPECTED);
        expected = expected.subList(1, expected.size());

        var problems = new ArrayList<String>();
        var found = new HashSet<>(actual);
        for (String line : expected) if (!found.contains(line)) problems.add("Changed or gone, breaks existing skins: " + line);
        var known = new HashSet<>(expected);
        for (String line : actual) if (!known.contains(line)) problems.add("Not in " + EXPECTED + ": " + line);
        if (!problems.isEmpty())
            throw new AssertionError(problems.size() + " difference(s):\n" + String.join("\n", problems));
        System.out.println("SkinPropertyCompatibilityTest passed (" + actual.size() + " IDs and names)");
    }

    private static List<String> describe() throws Exception {
        Map<Character, MainState> screens = screens();
        var lines = new ArrayList<String>();
        for (var entry : SkinApiCatalog.entries()) {
            var flags = new ArrayList<String>();
            if (entry.alias()) flags.add("alias");
            switch (entry.kind()) {
                case OPTION -> flags.add("static=" + staticScreens(BooleanPropertyFactory.getBooleanProperty(entry.name()), screens));
                case RATE -> {
                    if (FloatPropertyFactory.getFloatProperty(entry.name()) == FloatPropertyFactory.getRateProperty(entry.name()))
                        flags.add("float");
                    var writer = FloatPropertyFactory.getRateWriter(entry.name());
                    check(writer == FloatPropertyFactory.getRateWriter(entry.id()), "Different writers for " + entry);
                    if (writer != null) flags.add("writer");
                }
                case TEXT -> {
                    var writer = StringPropertyFactory.getStringWriter(entry.name());
                    check(entry.id() == null || writer == StringPropertyFactory.getStringWriter(entry.id()), "Different writers for " + entry);
                    if (writer != null) flags.add("writer");
                }
                default -> { }
            }
            lines.add(entry.kind() + "\t" + (entry.id() == null ? "" : entry.id()) + "\t" + entry.name() + "\t" + String.join(",", flags));
        }
        return lines;
    }

    /** The screens on which a skin drops or keeps an object once, when it is loaded. */
    private static String staticScreens(BooleanProperty property, Map<Character, MainState> screens) {
        var result = new StringBuilder();
        screens.forEach((letter, screen) -> { if (property.isStatic(screen)) result.append(letter); });
        return result.isEmpty() ? "-" : result.toString();
    }

    /** The types of the screens are enough here, so their constructors are not run. */
    private static Map<Character, MainState> screens() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) field.get(null);
        var screens = new LinkedHashMap<Character, MainState>();
        screens.put('S', (MainState) unsafe.allocateInstance(MusicSelector.class));
        screens.put('D', (MainState) unsafe.allocateInstance(MusicDecide.class));
        screens.put('P', (MainState) unsafe.allocateInstance(BMSPlayer.class));
        // The result screen keeps its objects while the player can switch the scoring rule shown (X).
        Field display = MusicResult.class.getDeclaredField("scoreDisplay");
        display.setAccessible(true);
        Field scores = display.getType().getDeclaredField("secondaries");
        scores.setAccessible(true);
        for (char letter : new char[]{'R', 'X'}) {
            var result = (MusicResult) unsafe.allocateInstance(MusicResult.class);
            Object shown = unsafe.allocateInstance(display.getType());
            display.set(result, shown);
            scores.set(shown, letter == 'R' ? List.of() : Collections.singletonList(null));
            screens.put(letter, result);
        }
        screens.put('C', (MainState) unsafe.allocateInstance(CourseResult.class));
        screens.put('K', (MainState) unsafe.allocateInstance(KeyConfiguration.class));
        screens.put('O', (MainState) unsafe.allocateInstance(SkinConfiguration.class));
        return screens;
    }

    /** Spellings that the lookups accept beyond the listed names. */
    private static void verifySpellings() {
        check(BooleanPropertyFactory.getBooleanProperty("!practice_item1") != null, "A negated name");
        check(BooleanPropertyFactory.getBooleanProperty("!unknown") == null, "A negated unknown name");
        int option = SkinApiCatalog.id(Kind.OPTION, "practice_item1");
        check(BooleanPropertyFactory.getBooleanProperty(-option) != null, "A negative ID negates the option");
        check(BooleanPropertyFactory.getBooleanProperty("practice_item01") == BooleanPropertyFactory.getBooleanProperty(option), "Option 01");
        check(StringPropertyFactory.getStringProperty("key01") == StringPropertyFactory.getStringProperty("key1"), "Text 01");
        check(EventFactory.getEvent("keyassign01") == EventFactory.getEvent("keyassign1"), "Event 01");
        check(EventFactory.getEvent("unknown") == null, "An unknown event name");
        check(EventFactory.getEvent(65000).getEventId() == 65000, "An unknown event ID is passed to the screen");
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}

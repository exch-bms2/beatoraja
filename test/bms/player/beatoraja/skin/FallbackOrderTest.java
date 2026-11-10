package bms.player.beatoraja.skin;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 未知のフォント名も含め、フォルダー順は全順序でなければならない。 / The directory ordering must be a total order, including unknown font names. */
public final class FallbackOrderTest {
    private static int checks;
    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        String[] names = {"NotoSansHK.ttf", "NotoSansIOTA.ttf", "NotoSansKR.ttf",
                "NotoSansJP.ttf", "NotoSansSC.ttf", "NotoSansTC.ttf", "Roboto.ttf",
                "01_Thai.ttf", "02_Korean.ttf", "10_Emoji.ttf", "Z.ttf"};
        for (Locale locale : List.of(Locale.KOREAN, Locale.JAPANESE, Locale.SIMPLIFIED_CHINESE,
                Locale.TRADITIONAL_CHINESE, Locale.forLanguageTag("zh-HK"), Locale.ENGLISH)) {
            Comparator<String> c = FallbackFontPolicy.createFallbackFontComparator(locale);
            for (String a : names) for (String b : names) {
                check(Integer.signum(c.compare(a,b)) == -Integer.signum(c.compare(b,a)), "antisymmetry");
                for (String d : names) if (c.compare(a,b) <= 0 && c.compare(b,d) <= 0)
                    check(c.compare(a,d) <= 0, "transitivity: " + a + ", " + b + ", " + d);
            }
            String[] ordered = FallbackFontPolicy.harmonizeOrder(names, locale);
            check(ordered[0].equals("01_Thai.ttf") && ordered[1].equals("02_Korean.ttf"), "explicit numeric order");
            check(Arrays.equals(ordered, FallbackFontPolicy.harmonizeOrder(ordered, locale)), "idempotent");
        }
        String[] ko = FallbackFontPolicy.harmonizeOrder(new String[]{"NotoSansHK.ttf", "NotoSansKR.ttf"}, Locale.KOREAN);
        check(ko[0].equals("NotoSansKR.ttf"), "Korean locale priority");
        check(FallbackFontPolicy.harmonizeOrder(new String[]{"NotoSansKR.ttf", "NotoSansJP.ttf"}, Locale.JAPANESE)[0]
                .equals("NotoSansJP.ttf"), "Japanese locale priority");
        List<String> merged = Arrays.asList(FallbackFontPolicy.merge(new String[]{"skin/Z.ttf", "skin/A.ttf"},
                List.of("global/NotoSansKR.ttf")));
        check(merged.equals(List.of("skin/Z.ttf", "skin/A.ttf", "global/NotoSansKR.ttf")), "explicit skin chain preserved");
        check(names[0].equals("NotoSansHK.ttf"), "input not mutated");
        String[] skinOrder = {"skin/Z.ttf", null, "skin/A.ttf"};
        SkinFontSource source = new SkinFontSource("skin/main.ttf", skinOrder);
        check(Arrays.equals(Arrays.copyOf(source.getFallbackFontPaths(), skinOrder.length), skinOrder),
                "source preserves explicit skin order and loader-skipped null entries");
        source.dispose();
        System.out.println("FallbackOrderTest: " + checks + " checks passed");
    }
}

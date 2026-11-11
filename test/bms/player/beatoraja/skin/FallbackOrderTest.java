package bms.player.beatoraja.skin;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 共通代替フォントの順序: ファイル名ではなく OS/2 のコードページでロケールに合うものを先にし、残りは見つけた順を保つ。
 * Global fallback order: OS/2 code pages, not file names, put locale-matching fonts first; the rest keep their found order.
 */
public final class FallbackOrderTest {
    private static int checks;
    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    /** OS/2 表だけを持つ最小のフォントファイル(TTC も可)。 / A minimal font file holding only an OS/2 table (optionally as a TTC). */
    private static Path font(Path dir, String name, int codePages, boolean collection) throws Exception {
        int face = collection ? 16 : 0;
        ByteBuffer b = ByteBuffer.allocate(face + 12 + 16 + 86);
        if (collection) {
            b.putInt(0x74746366).putInt(0x00010000).putInt(1).putInt(face);
        }
        b.putInt(0x00010000).putShort((short) 1).putShort((short) 16).putShort((short) 0).putShort((short) 0);
        b.putInt(0x4f532f32).putInt(0).putInt(face + 12 + 16).putInt(86);
        int os2 = b.position();
        b.putShort(os2, (short) 1);
        b.putInt(os2 + 78, codePages);
        Path path = dir.resolve(name);
        Files.write(path, b.array());
        return path;
    }

    private static List<String> names(List<String> paths) {
        List<String> result = new ArrayList<>();
        for (String p : paths) result.add(Path.of(p).getFileName().toString());
        return result;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createDirectories(Path.of("build/fallback-order"));
        try (var old = Files.list(dir)) { for (Path p : old.toList()) Files.delete(p); }
        font(dir, "a_latin.ttf", 1, false);
        font(dir, "b_japanese.ttf", FallbackFontPolicy.JAPANESE, false);
        Path korean = font(dir, "c_korean.ttc", FallbackFontPolicy.KOREAN_WANSUNG, true);
        font(dir, "d_tc.ttf", FallbackFontPolicy.TRADITIONAL_CHINESE, false);
        font(dir, "e_sc.ttf", FallbackFontPolicy.SIMPLIFIED_CHINESE, false);
        Path broken = dir.resolve("f_broken.ttf");
        Files.write(broken, new byte[] { 'a', 'b', 'c' });

        check(FallbackFontPolicy.codePageRange1(korean) == FallbackFontPolicy.KOREAN_WANSUNG, "TTC first face code pages are read");
        check(FallbackFontPolicy.codePageRange1(broken) == 0, "unreadable font has no code pages");
        Path vl = Path.of("font/VL-Gothic-Regular.ttf");
        if (Files.exists(vl)) {
            check((FallbackFontPolicy.codePageRange1(vl) & FallbackFontPolicy.JAPANESE) != 0, "real VL Gothic declares the Japanese code page");
        }

        List<String> all = List.of("a_latin.ttf", "b_japanese.ttf", "c_korean.ttc", "d_tc.ttf", "e_sc.ttf", "f_broken.ttf");
        check(names(FallbackFontPolicy.collect(null, Locale.ENGLISH, dir)).equals(all), "non-CJK locale keeps path order");
        check(names(FallbackFontPolicy.collect(null, Locale.KOREAN, dir)).equals(
                List.of("c_korean.ttc", "a_latin.ttf", "b_japanese.ttf", "d_tc.ttf", "e_sc.ttf", "f_broken.ttf")), "Korean font first, rest in path order");
        check(names(FallbackFontPolicy.collect(null, Locale.JAPANESE, dir)).get(0).equals("b_japanese.ttf"), "Japanese font first");
        check(names(FallbackFontPolicy.collect(null, Locale.TRADITIONAL_CHINESE, dir)).get(0).equals("d_tc.ttf"), "Traditional Chinese first (zh-TW)");
        check(names(FallbackFontPolicy.collect(null, Locale.forLanguageTag("zh-HK"), dir)).get(0).equals("d_tc.ttf"), "Traditional Chinese first (zh-HK)");
        check(names(FallbackFontPolicy.collect(null, Locale.forLanguageTag("zh-Hant"), dir)).get(0).equals("d_tc.ttf"), "Traditional Chinese first (Hant script)");
        check(names(FallbackFontPolicy.collect(null, Locale.SIMPLIFIED_CHINESE, dir)).get(0).equals("e_sc.ttf"), "Simplified Chinese first");
        List<String> ko = FallbackFontPolicy.collect(null, Locale.KOREAN, dir);
        check(FallbackFontPolicy.preferLocale(ko, Locale.KOREAN).equals(ko), "ordering is idempotent");

        String extra = dir.resolve("a_latin.ttf") + ";" + dir.resolve("missing.ttf");
        check(names(FallbackFontPolicy.collect(extra, Locale.ENGLISH, dir)).equals(all), "property entries are de-duplicated and missing files skipped");

        List<String> merged = Arrays.asList(FallbackFontPolicy.merge(new String[]{"skin/Z.ttf", "skin/A.ttf"},
                List.of("global/NotoSansKR.ttf")));
        check(merged.equals(List.of("skin/Z.ttf", "skin/A.ttf", "global/NotoSansKR.ttf")), "explicit skin chain preserved");
        String[] skinOrder = {"skin/Z.ttf", null, "skin/A.ttf"};
        SkinFontSource source = new SkinFontSource("skin/main.ttf", skinOrder);
        check(Arrays.equals(Arrays.copyOf(source.getFallbackFontPaths(), skinOrder.length), skinOrder),
                "source preserves explicit skin order and loader-skipped null entries");
        source.dispose();
        System.out.println("FallbackOrderTest: " + checks + " checks passed");
    }
}

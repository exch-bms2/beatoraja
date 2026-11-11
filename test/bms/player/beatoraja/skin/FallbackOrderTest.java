package bms.player.beatoraja.skin;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 共通代替フォントの順序: ファイル名ではなく、name 表の言語(BCP 47)がロケールに合うものを先にし、残りは見つけた順を保つ。
 * Global fallback order: name table languages (BCP 47), not file names, put locale-matching fonts first; the rest keep their found order.
 */
public final class FallbackOrderTest {
    private static final int SFNT = 0x00010000, COLLECTION = 0x74746366, NAME = 0x6e616d65, PLATFORM_WINDOWS = 3;
    private static int checks;
    private static void check(boolean value, String label) {
        checks++;
        if (!value) throw new AssertionError(label);
    }

    /** Windows 言語 ID と format 1 の言語タグだけを持つ name 表。 / A name table holding only Windows language IDs and format 1 language tags. */
    private static byte[] nameTable(int[] windowsLanguages, String... languageTags) {
        int records = 6 + 12 * windowsLanguages.length;
        int list = languageTags.length > 0 ? 2 + 4 * languageTags.length : 0;
        int strings = records + list;
        List<byte[]> texts = new ArrayList<>();
        for (String tag : languageTags) texts.add(tag.getBytes(StandardCharsets.UTF_16BE));
        ByteBuffer b = ByteBuffer.allocate(strings + texts.stream().mapToInt(x -> x.length).sum());
        b.putShort((short) (languageTags.length > 0 ? 1 : 0)).putShort((short) windowsLanguages.length).putShort((short) strings);
        for (int language : windowsLanguages) {
            b.putShort((short) PLATFORM_WINDOWS).putShort((short) 1).putShort((short) language).putShort((short) 1).putShort((short) 0).putShort((short) 0);
        }
        if (languageTags.length > 0) {
            b.putShort((short) languageTags.length);
            int at = 0;
            for (byte[] text : texts) {
                b.putShort((short) text.length).putShort((short) at);
                at += text.length;
            }
        }
        for (byte[] text : texts) b.put(text);
        return b.array();
    }

    /** name 表一つだけの書体(表がなければ空の書体)。 / A face with only a name table (no tables when null). */
    private static byte[] face(byte[] name, int at) {
        int tables = name == null ? 0 : 1;
        ByteBuffer b = ByteBuffer.allocate(12 + 16 * tables + (name == null ? 0 : name.length));
        b.putInt(SFNT).putShort((short) tables).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        if (name != null) {
            b.putInt(NAME).putInt(0).putInt(at + 12 + 16).putInt(name.length);
            b.put(name);
        }
        return b.array();
    }

    private static byte[] font(byte[] name) {
        return face(name, 0);
    }

    /** 二つの書体を持つ TTC。 / A TTC with two faces. */
    private static byte[] collection(byte[] first, byte[] second) {
        int header = 12 + 4 * 2;
        byte[] a = face(first, header);
        byte[] b = face(second, header + a.length);
        ByteBuffer out = ByteBuffer.allocate(header + a.length + b.length);
        out.putInt(COLLECTION).putInt(0x00010000).putInt(2).putInt(header).putInt(header + a.length);
        out.put(a).put(b);
        return out.array();
    }

    private static Set<String> languages(byte[] bytes, int face) {
        return FontCoverage.read(bytes, face).languages();
    }

    private static boolean matches(Set<String> font, String locale) {
        return FallbackFontPolicy.matchesLocale(font, Locale.forLanguageTag(locale));
    }

    private static List<String> names(List<String> paths) {
        List<String> result = new ArrayList<>();
        for (String p : paths) result.add(Path.of(p).getFileName().toString());
        return result;
    }

    public static void main(String[] args) throws Exception {
        // name 表から BCP 47 タグを読む / reading BCP 47 tags from the name table
        int ko = FontCoverage.LANGUAGE_KOREAN_KOREA, ja = FontCoverage.LANGUAGE_JAPANESE_JAPAN, en = FontCoverage.LANGUAGE_ENGLISH_US;
        check(languages(font(nameTable(new int[] { en, ko })), 0).equals(Set.of("en-US", "ko-KR")), "Windows language IDs become BCP 47 tags");
        check(languages(font(nameTable(new int[] { 0x0419 })), 0).isEmpty(), "unlisted Windows language IDs are ignored");
        check(languages(font(nameTable(new int[] { en }, "zh-Hant", "x")), 0).equals(Set.of("en-US", "zh-Hant")),
                "format 1 language tags are used as written; malformed tags are dropped");
        byte[] ttc = collection(nameTable(new int[] { ko }), nameTable(new int[] { ja }));
        check(languages(ttc, 0).equals(Set.of("ko-KR")) && languages(ttc, 1).equals(Set.of("ja-JP")), "each TTC face has its own languages");
        check(languages(font(null), 0).isEmpty(), "a face without a name table has no languages");
        byte[] whole = font(nameTable(new int[] { ko }));
        check(languages(Arrays.copyOf(whole, whole.length - 4), 0).isEmpty(), "a truncated name table has no languages");
        check(languages(new byte[] { 'a', 'b', 'c' }, 0).isEmpty(), "an unreadable file has no languages");
        Path vl = Path.of("font/VL-Gothic-Regular.ttf");
        if (Files.exists(vl)) {
            check(languages(Files.readAllBytes(vl), 0).contains("ja-JP"), "real VL Gothic declares ja-JP in its name table");
        }

        // BCP 47 の照合 / BCP 47 matching
        check(matches(Set.of("ko-KR"), "ko") && matches(Set.of("ko-KR"), "ko-KR"), "ko and ko-KR match a ko-KR font");
        check(matches(Set.of("ja-JP", "en-US"), "ja-JP") && !matches(Set.of("ja-JP", "en-US"), "ko-KR"), "ja-JP font does not match ko-KR");
        check(matches(Set.of("zh-TW"), "zh-Hant-TW") && matches(Set.of("zh-TW"), "zh-Hant"), "script present on one side only is not compared");
        check(!matches(Set.of("zh-TW"), "zh-CN") && matches(Set.of("zh-CN"), "zh-CN"), "different regions do not match");
        check(!matches(Set.of("zh-Hant"), "zh-Hans-CN"), "different scripts do not match");
        check(!matches(Set.of("en-US"), "und") && !matches(Set.of(), "ko-KR") && !FallbackFontPolicy.matchesLocale(Set.of("ko-KR"), null),
                "undetermined locale, empty languages and null locale never match");

        // ロケールに合うものを先に、残りは元の順(安定) / locale matches first, the rest in original order (stable)
        Map<String, Set<String>> fonts = Map.of("a", Set.of("en-US"), "b", Set.of("ja-JP"), "c", Set.of("ko-KR"),
                "d", Set.of("zh-TW"), "e", Set.of(), "f", Set.of("ko-KR", "en-US"));
        List<String> found = List.of("a", "b", "c", "d", "e", "f");
        List<String> korean = FallbackFontPolicy.preferLocale(found, fonts::get, Locale.KOREA);
        check(korean.equals(List.of("c", "f", "a", "b", "d", "e")), "Korean fonts first, rest in found order");
        check(FallbackFontPolicy.preferLocale(korean, fonts::get, Locale.KOREA).equals(korean), "ordering is idempotent");
        check(FallbackFontPolicy.preferLocale(found, fonts::get, Locale.forLanguageTag("zh-Hant-TW")).get(0).equals("d"), "zh-Hant-TW puts the zh-TW font first");
        check(FallbackFontPolicy.preferLocale(found, fonts::get, Locale.forLanguageTag("fr-FR")).equals(found), "no match keeps found order");

        // 経路は見つけた順のまま、ファイルは読まない / paths stay in found order and no file is read
        Path dir = Files.createDirectories(Path.of("build/fallback-order"));
        try (var old = Files.list(dir)) { for (Path p : old.toList()) Files.delete(p); }
        for (String name : List.of("c_korean.ttc", "a_latin.ttf", "b_japanese.otf", "d_broken.ttf")) {
            Files.write(dir.resolve(name), new byte[] { 'a', 'b', 'c' });
        }
        Files.write(dir.resolve("notes.txt"), new byte[] { 'x' });
        List<String> all = List.of("a_latin.ttf", "b_japanese.otf", "c_korean.ttc", "d_broken.ttf");
        check(names(FallbackFontPolicy.collect(null, dir)).equals(all), "folder fonts in path order, non-fonts skipped");
        String extra = dir.resolve("a_latin.ttf") + ";" + dir.resolve("missing.ttf");
        check(names(FallbackFontPolicy.collect(extra, dir)).equals(all), "property entries are de-duplicated and missing files skipped");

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

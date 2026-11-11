package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * スキン由来ではない代替フォントを供給する。
 *
 * <p>最終的な一覧はスキン自身の代替フォント、続いて共通代替フォントの順。共通代替フォントは {@value #DIRECTORY} フォルダー内の
 * フォントファイル、次にシステムプロパティ {@value #PROPERTY}({@code ;} 区切りのパス)から取る。フォルダーは作業ディレクトリ基準。
 * ここではファイルを読まず、見つけた順(フォルダー内はパス順、続いてプロパティ順)のパスだけを返す。ファイル名で順位は付けない。
 * フォントはすべて読み込んで cmap から収録範囲を得たあと、最後に name 表の言語(BCP 47)が現在のロケール({@link Locale#toLanguageTag()})に
 * 合う共通代替フォントを先にし、残りは見つけた順を保つ({@link #preferLocale})。文字ごとに実際に使うフォントは、その順で収録しているものを探す。
 * スキンが明示した順序は保つ。共通一覧はプロセスごとに一度だけ読むので、変更には再起動が必要。何も設定がなければスキンの一覧をそのまま返す。
 * フォントのない既存フォルダーは info で一度だけ報告し、フォルダーがなければ何も出さない。</p>
 *
 * Supplies fallback fonts that do not come from a skin.
 *
 * <p>The final list is the skin's own fallbacks followed by the global fallbacks. Global fallbacks come from
 * the font files in the {@value #DIRECTORY} folder and then from the system property {@value #PROPERTY}
 * (paths separated by {@code ;}). The folder is relative to the working directory. This class reads no font file
 * and returns the paths in the order they were found (path order within the folder, then property order); file
 * names never rank fonts. After every font is loaded and its cmap coverage is known, global fallbacks whose name
 * table languages (as BCP 47 tags) match the current locale ({@link Locale#toLanguageTag()}) are moved first and the
 * rest keep their found order ({@link #preferLocale}). Per character, the fonts are tried in that order and only
 * fonts whose cmap holds the character are used. Explicit skin fallback order is preserved.
 * The global list is read once per process, so changing it requires a restart. When nothing is configured the
 * skin's list is returned unchanged. A folder that exists but holds no font files is reported once at info level;
 * a missing folder is silent.</p>
 */
public final class FallbackFontPolicy {
	public static final String PROPERTY = "beatoraja.fallbackFonts";
	public static final String DIRECTORY = "font";

	private static final Logger LOGGER = Logger.getGlobal();

	private static List<String> globalFallbacks;

	private FallbackFontPolicy() {
	}

	/**
	 * スキンの代替パスに共通代替パスを続けて返す。null は返さず、引数も変更しない。
	 *
	 * <p>スキン側の項目は null・重複・不正な値も含めて与えられた順のまま残し、扱いは従来どおりフォント読み込み側に任せる。
	 * 重複を除くのは共通側の項目だけで、共通項目同士と、有効なパスであるスキン項目との重複を除く。</p>
	 *
	 * Returns the skin's fallback paths followed by the global fallback paths. Never returns null. The argument is
	 * not modified.
	 *
	 * <p>Skin entries are kept exactly as given, in order, including null, repeated and malformed entries, so the
	 * font loading stage decides what to do with them as it did before global fallbacks existed. Only the global
	 * entries are de-duplicated: against each other and against every skin entry that is a valid path.</p>
	 */
	public static String[] resolve(String[] skinFallbacks) {
		return merge(skinFallbacks, getGlobalFallbacks(), null);
	}

	/**
	 * {@link #resolve(String[])} と同じだが、スキンの主フォント {@code fontPath} と同じファイルの共通項目も除き、同じファイルを二度開かない。
	 * Same as {@link #resolve(String[])}, and additionally leaves out a global entry that is the same file as
	 * {@code fontPath}, the skin's main font, so that file is not opened twice.
	 */
	public static String[] resolve(String fontPath, String[] skinFallbacks) {
		return merge(skinFallbacks, getGlobalFallbacks(), fontPath);
	}

	static String[] merge(String[] skinFallbacks, List<String> globals) {
		return merge(skinFallbacks, globals, null);
	}

	static String[] merge(String[] skinFallbacks, List<String> globals, String mainFontPath) {
		if (globals.isEmpty()) {
			return skinFallbacks == null ? new String[0] : skinFallbacks;
		}
		var merged = new ArrayList<String>();
		var seen = new LinkedHashSet<Path>();
		var mainNormalized = tryNormalize(mainFontPath);
		if (mainNormalized != null) {
			seen.add(mainNormalized);
		}
		if (skinFallbacks != null) {
			for (var path : skinFallbacks) {
				var normalized = tryNormalize(path);
				if (normalized != null) {
					seen.add(normalized);
				}
				merged.add(path);
			}
		}
		for (var path : globals) {
			var normalized = tryNormalize(path);
			if (normalized == null || seen.add(normalized)) {
				merged.add(path);
			}
		}
		return merged.toArray(new String[0]);
	}

	private static synchronized List<String> getGlobalFallbacks() {
		if (globalFallbacks == null) {
			globalFallbacks = collect(System.getProperty(PROPERTY), Path.of(DIRECTORY));
		}
		return globalFallbacks;
	}

	/** キャッシュした共通一覧を捨てる。試験専用。 / Forgets the cached global list. Test use only. */
	static synchronized void reset() {
		globalFallbacks = null;
	}

	/**
	 * フォルダー内のフォント(パス順)、続いてプロパティのフォントを集める。ファイルの中身は読まない。
	 * Collects folder fonts (in path order) then property fonts. File contents are not read.
	 */
	static List<String> collect(String propertyValue, Path... directories) {
		Set<Path> seen = new LinkedHashSet<>();
		var found = new ArrayList<String>();
		if (directories != null) {
			for (Path directory : directories) {
				if (directory != null && Files.isDirectory(directory)) {
					try (Stream<Path> files = Files.list(directory)) {
						var fonts = files.filter(Files::isRegularFile)
								.filter(p -> isFontFile(p.getFileName().toString()))
								.map(Path::toString)
								.sorted()
								.toList();
						if (fonts.isEmpty()) {
							LOGGER.info("Global fallback font folder has no .ttf/.otf/.ttc files: " + directory);
						}
						fonts.forEach(p -> addIfUsable(p, seen, found));
					} catch (IOException e) {
						LOGGER.warning("Global fallback font folder read failed: " + directory + " - " + e.getMessage());
					}
				}
			}
		}
		if (propertyValue != null) {
			for (var entry : propertyValue.split(";")) {
				addIfUsable(entry.trim(), seen, found);
			}
		}
		return List.copyOf(found);
	}

	/**
	 * フォントの言語(BCP 47)のどれかがロケールに合うか。言語が同じで、両方にある下位タグ(文字体系・地域)も同じなら合う。
	 * 片方にしかない下位タグは比べない(例: ko と ko-KR、zh-Hant-TW と zh-TW は合い、zh-CN と zh-TW は合わない)。
	 * Whether any of the font's BCP 47 languages matches the locale: the language is the same and every subtag present
	 * on both sides (script, region) is the same too. A subtag present on one side only is not compared, so ko matches
	 * ko-KR and zh-Hant-TW matches zh-TW, while zh-CN does not match zh-TW.
	 */
	static boolean matchesLocale(Set<String> fontLanguages, Locale locale) {
		if (locale == null) {
			return false;
		}
		Locale wanted = Locale.forLanguageTag(locale.toLanguageTag());
		if (wanted.getLanguage().isEmpty()) {
			return false;
		}
		for (String tag : fontLanguages) {
			Locale font = Locale.forLanguageTag(tag);
			if (font.getLanguage().equals(wanted.getLanguage()) && agrees(font.getScript(), wanted.getScript())
					&& agrees(font.getCountry(), wanted.getCountry())) {
				return true;
			}
		}
		return false;
	}

	private static boolean agrees(String font, String wanted) {
		return font.isEmpty() || wanted.isEmpty() || font.equals(wanted);
	}

	/**
	 * ロケールに合うものを先に、それ以外は元の順のまま並べる(安定)。フォントを読み込んで言語が分かったあとに使う。
	 * Moves the items whose languages match the locale first and keeps everything else in its original order
	 * (stable). Used once the fonts are loaded and their languages are known.
	 */
	static <T> List<T> preferLocale(List<T> items, Function<T, Set<String>> languages, Locale locale) {
		var matching = new ArrayList<T>();
		var others = new ArrayList<T>();
		for (T item : items) {
			(matchesLocale(languages.apply(item), locale) ? matching : others).add(item);
		}
		matching.addAll(others);
		return matching;
	}

	private static void addIfUsable(String path, Set<Path> seen, List<String> result) {
		if (path.isEmpty()) {
			return;
		}
		try {
			if (!Files.isRegularFile(Path.of(path))) {
				LOGGER.warning("Global fallback font not found: " + path);
				return;
			}
			if (seen.add(normalize(path))) {
				result.add(path.replace('\\', '/'));
			}
		} catch (InvalidPathException e) {
			LOGGER.warning("Global fallback font path invalid: " + path + " - " + e.getMessage());
		}
	}

	private static boolean isFontFile(String name) {
		var lower = name.toLowerCase(Locale.ROOT);
		return lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc");
	}

	private static Path normalize(String path) {
		return Path.of(path).toAbsolutePath().normalize();
	}

	/** 正規化したパスを返す。null またはこの環境で不正なパスなら null。 / Returns the normalized path, or null when the string is null or not a valid path on this platform. */
	private static Path tryNormalize(String path) {
		if (path == null) {
			return null;
		}
		try {
			return normalize(path);
		} catch (InvalidPathException e) {
			return null;
		}
	}
}

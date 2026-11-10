package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * スキン由来ではない代替フォントを供給する。
 *
 * <p>最終的な一覧はスキン自身の代替フォント、続いて共通代替フォントの順。共通代替フォントは {@value #DIRECTORY} フォルダー内の
 * フォントファイル、次にシステムプロパティ {@value #PROPERTY}({@code ;} 区切りのパス)から取る。フォルダーは作業ディレクトリ基準。
 * ファイルは明示的な数字接頭辞、ロケールに合う CJK フォント、その他の順に並べ、同じグループ内はパスで決める({@code 10_x} は {@code 2_x} より前)。
 * 順序を制御するには {@code 01_}・{@code 02_} のような固定幅の接頭辞を使う。スキンが明示した順序は保つ。共通一覧はプロセスごとに一度だけ
 * 読むので、変更には再起動が必要。何も設定がなければスキンの一覧をそのまま返す。フォントのない既存フォルダーは info で一度だけ報告し、
 * フォルダーがなければ何も出さない。</p>
 *
 * Supplies fallback fonts that do not come from a skin.
 *
 * <p>The final list is the skin's own fallbacks followed by the global fallbacks. Global fallbacks come from
 * the font files in the {@value #DIRECTORY} folder and then from the system property {@value #PROPERTY}
 * (paths separated by {@code ;}). The folder is relative to the working directory. Its files are ordered by
 * explicit numeric filename prefixes first, then locale-matched CJK fonts, then other fonts. Within a group,
 * paths break ties, so {@code 10_x} precedes {@code 2_x}; use fixed-width prefixes such as {@code 01_} and
 * {@code 02_} to control the order. Explicit skin fallback order is preserved. The global
 * list is read once per process, so changing it requires a restart. When nothing is configured the skin's list
 * is returned unchanged. A folder that exists but holds no font files is reported once at info level; a missing
 * folder is silent.</p>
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

	static List<String> collect(String propertyValue, Path directory) {
		return collect(propertyValue, new Path[] { directory });
	}

	static List<String> collect(String propertyValue, Path... directories) {
		Set<Path> seen = new LinkedHashSet<>();
		var result = new ArrayList<String>();
		if (directories != null) {
			for (Path directory : directories) {
				if (directory != null && Files.isDirectory(directory)) {
					try (Stream<Path> files = Files.list(directory)) {
						var fonts = files.filter(Files::isRegularFile)
								.filter(p -> isFontFile(p.getFileName().toString()))
								.map(Path::toString)
								.sorted(createFallbackFontComparator(Locale.getDefault()))
								.toList();
						if (fonts.isEmpty()) {
							LOGGER.info("Global fallback font folder has no .ttf/.otf/.ttc files: " + directory);
						}
						fonts.forEach(p -> addIfUsable(p, seen, result));
					} catch (IOException e) {
						LOGGER.warning("Global fallback font folder read failed: " + directory + " - " + e.getMessage());
					}
				}
			}
		}
		if (propertyValue != null) {
			for (var entry : propertyValue.split(";")) {
				addIfUsable(entry.trim(), seen, result);
			}
		}
		return List.copyOf(result);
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

	public enum CjkVariant {
		KOREAN,
		JAPANESE,
		SIMPLIFIED_CHINESE,
		TRADITIONAL_CHINESE,
		HONG_KONG,
		OTHER
	}

	static CjkVariant detectCjkVariant(String path) {
		if (path == null) {
			return CjkVariant.OTHER;
		}
		String fileName = Path.of(path).getFileName().toString().toLowerCase(Locale.ROOT);
		if (fileName.contains("korean") || fileName.contains("hangul")) {
			return CjkVariant.KOREAN;
		}
		if (fileName.contains("japanese")) {
			return CjkVariant.JAPANESE;
		}
		if (fileName.contains("simplified")) {
			return CjkVariant.SIMPLIFIED_CHINESE;
		}
		if (fileName.contains("traditional")) {
			return CjkVariant.TRADITIONAL_CHINESE;
		}
		if (matchesVariantTag(fileName, "kr")) {
			return CjkVariant.KOREAN;
		}
		if (matchesVariantTag(fileName, "jp")) {
			return CjkVariant.JAPANESE;
		}
		if (matchesVariantTag(fileName, "sc") || matchesVariantTag(fileName, "cn")) {
			return CjkVariant.SIMPLIFIED_CHINESE;
		}
		if (matchesVariantTag(fileName, "tc") || matchesVariantTag(fileName, "tw")) {
			return CjkVariant.TRADITIONAL_CHINESE;
		}
		if (matchesVariantTag(fileName, "hk")) {
			return CjkVariant.HONG_KONG;
		}
		return CjkVariant.OTHER;
	}

	private static boolean matchesVariantTag(String fileName, String tag) {
		String compact = fileName.replaceAll("[\\-_\\s]+", "");
		if (compact.contains("notosans" + tag) || compact.contains("sourcehansans" + tag) || compact.contains("cjk" + tag)) {
			return true;
		}
		return fileName.matches(".*[\\-_]" + tag + "([\\-_\\.].*)?$");
	}

	static int getCjkRank(CjkVariant variant, Locale locale) {
		if (variant == CjkVariant.OTHER) {
			return 100;
		}
		if (locale == null) {
			locale = Locale.getDefault();
		}
		String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
		String country = locale.getCountry().toLowerCase(Locale.ROOT);

		if ("ko".equals(lang) || "kr".equals(country)) {
			return switch (variant) {
				case KOREAN -> 1;
				case JAPANESE -> 2;
				case SIMPLIFIED_CHINESE -> 3;
				case TRADITIONAL_CHINESE -> 4;
				case HONG_KONG -> 5;
				case OTHER -> 100;
			};
		} else if ("ja".equals(lang) || "jp".equals(country)) {
			return switch (variant) {
				case JAPANESE -> 1;
				case KOREAN -> 2;
				case SIMPLIFIED_CHINESE -> 3;
				case TRADITIONAL_CHINESE -> 4;
				case HONG_KONG -> 5;
				case OTHER -> 100;
			};
		} else if ("zh".equals(lang)) {
			if ("tw".equals(country)) {
				return switch (variant) {
					case TRADITIONAL_CHINESE -> 1;
					case HONG_KONG -> 2;
					case SIMPLIFIED_CHINESE -> 3;
					case JAPANESE -> 4;
					case KOREAN -> 5;
					case OTHER -> 100;
				};
			} else if ("hk".equals(country) || "mo".equals(country)) {
				return switch (variant) {
					case HONG_KONG -> 1;
					case TRADITIONAL_CHINESE -> 2;
					case SIMPLIFIED_CHINESE -> 3;
					case JAPANESE -> 4;
					case KOREAN -> 5;
					case OTHER -> 100;
				};
			} else {
				return switch (variant) {
					case SIMPLIFIED_CHINESE -> 1;
					case TRADITIONAL_CHINESE -> 2;
					case HONG_KONG -> 3;
					case JAPANESE -> 4;
					case KOREAN -> 5;
					case OTHER -> 100;
				};
			}
		} else {
			return switch (variant) {
				case KOREAN -> 1;
				case JAPANESE -> 2;
				case SIMPLIFIED_CHINESE -> 3;
				case TRADITIONAL_CHINESE -> 4;
				case HONG_KONG -> 5;
				case OTHER -> 100;
			};
		}
	}

	static Comparator<String> createFallbackFontComparator(Locale locale) {
		Locale selected = locale != null ? locale : Locale.getDefault();
		// どの組み合わせでも同じキーを使う。OTHER を辞書順、CJK をロケール順で比べると、3 ファイルの順序が循環する。
		// Every pair uses the same key. Mixing alphabetic comparisons for OTHER
		// with locale comparisons for CJK makes three-file ordering cyclic.
		return Comparator.comparingInt(FallbackFontPolicy::orderGroup)
				.thenComparingInt(path -> orderGroup(path) == 1
						? getCjkRank(detectCjkVariant(path), selected) : 0)
				.thenComparing(Comparator.naturalOrder());
	}

	private static int orderGroup(String path) {
		String name = Path.of(path).getFileName().toString();
		if (!name.isEmpty() && Character.isDigit(name.charAt(0))) return 0;
		return detectCjkVariant(path) == CjkVariant.OTHER ? 2 : 1;
	}

	static String[] harmonizeOrder(String[] paths, Locale locale) {
		if (paths == null || paths.length <= 1) {
			return paths == null ? new String[0] : paths.clone();
		}
		String[] result = paths.clone();
		Arrays.sort(result, createFallbackFontComparator(locale));
		return result;
	}
}

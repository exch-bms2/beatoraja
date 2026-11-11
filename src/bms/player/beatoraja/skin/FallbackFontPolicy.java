package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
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
 * ファイル名で順位は付けない。フォントの OS/2 表の対象コードページ(ulCodePageRange1)を読み、現在のロケールに合うフォントを先に、
 * 残りは見つけた順(フォルダー内はパス順)に並べる。文字ごとに実際に使うフォントは、各フォントの cmap を見て持っているものを順に探す。
 * スキンが明示した順序は保つ。共通一覧はプロセスごとに一度だけ読むので、変更には再起動が必要。何も設定がなければスキンの一覧をそのまま返す。
 * フォントのない既存フォルダーは info で一度だけ報告し、フォルダーがなければ何も出さない。</p>
 *
 * Supplies fallback fonts that do not come from a skin.
 *
 * <p>The final list is the skin's own fallbacks followed by the global fallbacks. Global fallbacks come from
 * the font files in the {@value #DIRECTORY} folder and then from the system property {@value #PROPERTY}
 * (paths separated by {@code ;}). The folder is relative to the working directory. File names never rank fonts:
 * each font's OS/2 code page range (ulCodePageRange1) is read, fonts that match the current locale come first and
 * the rest keep the order they were found in (path order within the folder). Per character, the fonts are tried in
 * that order and only fonts whose cmap holds the character are used. Explicit skin fallback order is preserved.
 * The global list is read once per process, so changing it requires a restart. When nothing is configured the
 * skin's list is returned unchanged. A folder that exists but holds no font files is reported once at info level;
 * a missing folder is silent.</p>
 */
public final class FallbackFontPolicy {
	public static final String PROPERTY = "beatoraja.fallbackFonts";
	public static final String DIRECTORY = "font";

	private static final Logger LOGGER = Logger.getGlobal();

	/** OS/2 ulCodePageRange1 のビット。 / Bits of OS/2 ulCodePageRange1. */
	static final int JAPANESE = 1 << 17, SIMPLIFIED_CHINESE = 1 << 18, KOREAN_WANSUNG = 1 << 19,
			TRADITIONAL_CHINESE = 1 << 20, KOREAN_JOHAB = 1 << 21;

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
			globalFallbacks = collect(System.getProperty(PROPERTY), Locale.getDefault(), Path.of(DIRECTORY));
		}
		return globalFallbacks;
	}

	/** キャッシュした共通一覧を捨てる。試験専用。 / Forgets the cached global list. Test use only. */
	static synchronized void reset() {
		globalFallbacks = null;
	}

	/**
	 * フォルダー内のフォント(パス順)、続いてプロパティのフォントを集め、ロケールに合うものを先にする。
	 * Collects folder fonts (in path order) then property fonts, and moves the locale-matching ones first.
	 */
	static List<String> collect(String propertyValue, Locale locale, Path... directories) {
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
		return List.copyOf(preferLocale(found, locale));
	}

	/**
	 * ロケールに合うフォントを先に、それ以外は元の順のまま並べる(安定)。
	 * Moves fonts matching the locale first and keeps everything else in its original order (stable).
	 */
	static List<String> preferLocale(List<String> paths, Locale locale) {
		int wanted = localeCodePages(locale);
		if (wanted == 0) {
			return paths;
		}
		var matching = new ArrayList<String>();
		var others = new ArrayList<String>();
		for (String path : paths) {
			((codePageRange1(Path.of(path)) & wanted) != 0 ? matching : others).add(path);
		}
		matching.addAll(others);
		return matching;
	}

	/**
	 * ロケールが求める OS/2 コードページのビット。CJK 以外は 0(並べ替えない)。
	 * OS/2 code page bits wanted by the locale; 0 (no reordering) outside CJK.
	 */
	static int localeCodePages(Locale locale) {
		if (locale == null) {
			return 0;
		}
		String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
		String country = locale.getCountry().toUpperCase(Locale.ROOT);
		return switch (lang) {
			case "ko" -> KOREAN_WANSUNG | KOREAN_JOHAB;
			case "ja" -> JAPANESE;
			case "zh" -> "Hant".equals(locale.getScript()) || "TW".equals(country) || "HK".equals(country) || "MO".equals(country)
					? TRADITIONAL_CHINESE : SIMPLIFIED_CHINESE;
			default -> 0;
		};
	}

	/**
	 * フォントの OS/2 表から ulCodePageRange1 を読む。TTC は最初の書体を見る。読めない・表がない・版 0 なら 0。ファイルの先頭部分しか読まない。
	 * Reads ulCodePageRange1 from the font's OS/2 table (the first face of a TTC). 0 when unreadable, missing or version 0.
	 * Only the header area of the file is read.
	 */
	static int codePageRange1(Path path) {
		try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
			long face = 0;
			ByteBuffer header = read(channel, 0, 12);
			if (header.getInt(0) == 0x74746366) { // 'ttcf'
				face = read(channel, 12, 4).getInt(0) & 0xffffffffL;
				header = read(channel, face, 12);
			}
			int tables = header.getShort(4) & 0xffff;
			ByteBuffer directory = read(channel, face + 12, tables * 16);
			for (int i = 0; i < tables; i++) {
				if (directory.getInt(i * 16) == 0x4f532f32) { // 'OS/2'
					long offset = directory.getInt(i * 16 + 8) & 0xffffffffL;
					long length = directory.getInt(i * 16 + 12) & 0xffffffffL;
					if (length < 82) {
						return 0;
					}
					ByteBuffer os2 = read(channel, offset, 82);
					return (os2.getShort(0) & 0xffff) >= 1 ? os2.getInt(78) : 0;
				}
			}
			return 0;
		} catch (IOException | RuntimeException e) {
			return 0;
		}
	}

	private static ByteBuffer read(FileChannel channel, long position, int length) throws IOException {
		ByteBuffer buffer = ByteBuffer.allocate(length);
		while (buffer.hasRemaining()) {
			if (channel.read(buffer, position + buffer.position()) < 0) {
				throw new IOException("Truncated font file");
			}
		}
		return buffer.flip();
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

package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.lang.Character.UnicodeScript;
import java.util.function.Function;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * スキン由来ではない代替フォントを供給し、圧縮 cmap 区間に基づく段階的な範囲統合とロケール優先上書きを提供する。
 *
 * <p>最終的な一覧はスキン自身の代替フォント、続いて共通代替フォントの順。共通代替フォントは {@value #DIRECTORY} フォルダー内の
 * フォントファイル、次にシステムプロパティ {@value #PROPERTY}({@code ;} 区切りのパス)から取る。フォルダーは作業ディレクトリ基準。
 * ここではファイルを読まず、見つけた順(フォルダー内はパス順、続いてプロパティ順)のパスだけを返す。ファイル名で順位は付けない。</p>
 *
 * <p>ロケールとの照合はすべて正規 BCP 47 で行う({@link #canonicalBcp47(String)}、{@link #localeMatchScore})。根拠は meta.dlng・meta.slng、
 * なければ cmap の文字体系で、name 表の言語やロケールの表示名は使わない。</p>
 *
 * <p>フォントを読み込んで {@link FontCoverage} を得たあとは、各階層(tier)内で ① 既定順の欠落区間補完({@link IntervalMap#fillMissing})、
 * ② 現在のロケールに適合するフォントの区間上書き({@link IntervalMap#overwrite}、適合度の弱い順→強い順)、③ 隣接する同一所有者の
 * 区間併合({@link IntervalMap#mergeAdjacent})を行い、上位階層から順に最終マップへ統合する({@link #buildCoverageIndex} /
 * {@link #buildTieredCoverageIndex})。{@code UNKNOWN} カバレッジのフォントは {@code EMPTY} として除外せず、実行時の候補として保持する。</p>
 *
 * Supplies fallback fonts that do not come from a skin and builds an interval-based coverage index with
 * locale-aware overlay.
 *
 * <p>The final list is the skin's own fallbacks followed by the global fallbacks. Global fallbacks come from
 * the font files in the {@value #DIRECTORY} folder and then from the system property {@value #PROPERTY}
 * (paths separated by {@code ;}). Locale matching is done in canonical BCP 47 ({@link #canonicalBcp47(String)},
 * {@link #localeMatchScore}) with meta.dlng and meta.slng as evidence, or the cmap's scripts when the font has no meta
 * languages; name table languages and locale display names are not used. Within each priority tier, READY font intervals first populate unowned slices
 * in default order ({@link IntervalMap#fillMissing}) and locale-matching fonts then overwrite their intervals from
 * weakest match to strongest match ({@link IntervalMap#overwrite}), coalescing adjacent identical owners
 * ({@link IntervalMap#mergeAdjacent}). Higher tiers are combined before lower tiers via {@code fillMissing} so
 * lower tiers never overwrite higher tiers. Fonts with {@code UNKNOWN} coverage are preserved as runtime fallback
 * candidates rather than discarded as {@code EMPTY}.</p>
 */
public final class FallbackFontPolicy {
	public static final String PROPERTY = "beatoraja.fallbackFonts";
	public static final String DIRECTORY = "font";

	private static final int MAX_CODE_POINT = 0x10ffff;
	private static final int SURROGATE_START = 0xd800;
	private static final int SURROGATE_END = 0xdfff;

	private static final Logger LOGGER = Logger.getGlobal();

	private static List<String> globalFallbacks;

	private FallbackFontPolicy() {
	}

	/**
	 * 互いに重ならない閉区間 [startInclusive, endInclusive] とその優先フォント所有者。
	 * A disjoint closed interval [startInclusive, endInclusive] and its preferred font owner.
	 */
	record Segment<T>(int startInclusive, int endInclusive, T owner) {
		public Segment {
			if (startInclusive < 0 || endInclusive > MAX_CODE_POINT || startInclusive > endInclusive) {
				throw new IllegalArgumentException("Invalid segment range: [" + startInclusive + ", " + endInclusive + "]");
			}
			Objects.requireNonNull(owner, "owner");
		}

		public boolean contains(int codePoint) {
			return codePoint >= startInclusive && codePoint <= endInclusive;
		}
	}

	/**
	 * 圧縮された Unicode スカラー区間 [startInclusive, endInclusive] を管理する区間マップ。
	 * サロゲート範囲 (U+D800..U+DFFF) は自動的に除外し、U+10FFFF の境界でも整数オーバーフローを起こさない。
	 *
	 * Interval map over compressed Unicode scalar intervals [startInclusive, endInclusive].
	 * Automatically excludes UTF-16 surrogates (U+D800..U+DFFF) and safely handles U+10FFFF without overflow.
	 */
	static final class IntervalMap<T> {
		private final NavigableMap<Integer, Segment<T>> byStart = new TreeMap<>();

		/**
		 * [startInclusive, endInclusive] のうち、まだどの所有者も持たない部分区間だけを {@code owner} で埋める。
		 * Fills only the sub-intervals of [startInclusive, endInclusive] that are not yet owned.
		 */
		public void fillMissing(int startInclusive, int endInclusive, T owner) {
			Objects.requireNonNull(owner, "owner");
			forEachScalarSubrange(startInclusive, endInclusive, (lo, hi) -> fillMissingScalar(lo, hi, owner));
		}

		private void fillMissingScalar(int lo, int hi, T owner) {
			int cursor = lo;
			Map.Entry<Integer, Segment<T>> floor = byStart.floorEntry(lo);
			if (floor != null && floor.getValue().endInclusive() >= cursor) {
				if (floor.getValue().endInclusive() >= hi) {
					return;
				}
				cursor = floor.getValue().endInclusive() + 1;
			}
			var additions = new ArrayList<Segment<T>>();
			for (Segment<T> existing : byStart.subMap(cursor, true, hi, true).values()) {
				if (cursor < existing.startInclusive()) {
					additions.add(new Segment<>(cursor, existing.startInclusive() - 1, owner));
				}
				if (existing.endInclusive() >= hi) {
					cursor = hi + 1;
					break;
				}
				cursor = existing.endInclusive() + 1;
			}
			if (cursor <= hi) {
				additions.add(new Segment<>(cursor, hi, owner));
			}
			for (Segment<T> added : additions) {
				insertAndCoalesce(added);
			}
		}

		/**
		 * [startInclusive, endInclusive] を {@code owner} で上書きする。重なる既存区間は必要に応じて分割・削除し、隣接する同一所有者を併合する。
		 * Overwrites [startInclusive, endInclusive] with {@code owner}, splitting overlapping segments as needed and coalescing adjacent identical owners.
		 */
		public void overwrite(int startInclusive, int endInclusive, T owner) {
			Objects.requireNonNull(owner, "owner");
			forEachScalarSubrange(startInclusive, endInclusive, (lo, hi) -> overwriteScalar(lo, hi, owner));
		}

		private void overwriteScalar(int lo, int hi, T owner) {
			Map.Entry<Integer, Segment<T>> floor = byStart.floorEntry(lo);
			Segment<T> leftRemainder = null;
			Segment<T> rightRemainder = null;
			if (floor != null && floor.getValue().endInclusive() >= lo) {
				Segment<T> prev = floor.getValue();
				byStart.remove(prev.startInclusive());
				if (prev.startInclusive() < lo) {
					leftRemainder = new Segment<>(prev.startInclusive(), lo - 1, prev.owner());
				}
				if (prev.endInclusive() > hi) {
					rightRemainder = new Segment<>(hi + 1, prev.endInclusive(), prev.owner());
				}
			}
			var tail = new ArrayList<>(byStart.subMap(lo, true, hi, true).values());
			for (Segment<T> covered : tail) {
				byStart.remove(covered.startInclusive());
				if (covered.endInclusive() > hi) {
					rightRemainder = new Segment<>(hi + 1, covered.endInclusive(), covered.owner());
				}
			}
			if (leftRemainder != null) {
				byStart.put(leftRemainder.startInclusive(), leftRemainder);
			}
			if (rightRemainder != null) {
				byStart.put(rightRemainder.startInclusive(), rightRemainder);
			}
			insertAndCoalesce(new Segment<>(lo, hi, owner));
		}

		private void insertAndCoalesce(Segment<T> segment) {
			int lo = segment.startInclusive();
			int hi = segment.endInclusive();
			T owner = segment.owner();

			Map.Entry<Integer, Segment<T>> prevEntry = byStart.lowerEntry(lo);
			if (prevEntry != null) {
				Segment<T> prev = prevEntry.getValue();
				if (prev.endInclusive() + 1 == lo && Objects.equals(prev.owner(), owner)) {
					byStart.remove(prev.startInclusive());
					lo = prev.startInclusive();
				}
			}
			if (hi < MAX_CODE_POINT) {
				Segment<T> next = byStart.get(hi + 1);
				if (next != null && Objects.equals(next.owner(), owner)) {
					byStart.remove(next.startInclusive());
					hi = next.endInclusive();
				}
			}
			byStart.put(lo, new Segment<>(lo, hi, owner));
		}

		/**
		 * 隣接する同一所有者の区間をすべて併合する。 / Coalesces all adjacent segments that share the same owner.
		 */
		public void mergeAdjacent() {
			if (byStart.size() <= 1) {
				return;
			}
			var merged = new ArrayList<Segment<T>>(byStart.size());
			for (Segment<T> current : byStart.values()) {
				if (!merged.isEmpty()) {
					Segment<T> last = merged.get(merged.size() - 1);
					if (last.endInclusive() + 1 == current.startInclusive()
							&& Objects.equals(last.owner(), current.owner())) {
						merged.set(merged.size() - 1, new Segment<>(last.startInclusive(), current.endInclusive(), last.owner()));
						continue;
					}
				}
				merged.add(current);
			}
			byStart.clear();
			for (Segment<T> seg : merged) {
				byStart.put(seg.startInclusive(), seg);
			}
		}

		/**
		 * 指定したコードポイントの優先所有者を O(log S) で返す。収録範囲外またはサロゲートなら null。
		 * Returns the preferred owner for {@code codePoint} in O(log S), or null if unmapped or surrogate.
		 */
		public T ownerOf(int codePoint) {
			if (!Character.isValidCodePoint(codePoint) || (codePoint >= SURROGATE_START && codePoint <= SURROGATE_END)) {
				return null;
			}
			Map.Entry<Integer, Segment<T>> floor = byStart.floorEntry(codePoint);
			if (floor != null && floor.getValue().contains(codePoint)) {
				return floor.getValue().owner();
			}
			return null;
		}

		public boolean isEmpty() {
			return byStart.isEmpty();
		}

		public int size() {
			return byStart.size();
		}

		public List<Segment<T>> segments() {
			return List.copyOf(byStart.values());
		}

		private static void forEachScalarSubrange(int startInclusive, int endInclusive, FontCoverage.RangeConsumer consumer) {
			int lo = Math.max(0, startInclusive);
			int hi = Math.min(MAX_CODE_POINT, endInclusive);
			if (lo > hi) {
				return;
			}
			if (hi < SURROGATE_START || lo > SURROGATE_END) {
				consumer.accept(lo, hi);
				return;
			}
			if (lo < SURROGATE_START) {
				consumer.accept(lo, SURROGATE_START - 1);
			}
			if (hi > SURROGATE_END) {
				consumer.accept(SURROGATE_END + 1, hi);
			}
		}
	}

	/**
	 * 統合された不変の区間インデックスと、UNKNOWN フォントおよびラスタ失敗時のフォールバック候補順序。
	 * Immutable compiled interval index along with UNKNOWN font preservation and per-codepoint failover order.
	 */
	static final class CoverageIndex<T> {
		private final List<Segment<T>> segments;
		private final int[] starts;
		private final int[] ends;
		private final List<CandidateEntry<T>> orderedCandidates;
		private final Locale locale;

		private record CandidateEntry<T>(T item, FontCoverage coverage, int tier, int localeScore, int ordinal) {
		}

		private CoverageIndex(List<Segment<T>> segments, List<CandidateEntry<T>> orderedCandidates, Locale locale) {
			this.segments = List.copyOf(segments);
			this.starts = new int[this.segments.size()];
			this.ends = new int[this.segments.size()];
			for (int i = 0; i < this.segments.size(); i++) {
				Segment<T> seg = this.segments.get(i);
				this.starts[i] = seg.startInclusive();
				this.ends[i] = seg.endInclusive();
			}
			this.orderedCandidates = List.copyOf(orderedCandidates);
			this.locale = locale;
		}

		/** O(log S) 二分探索でコードポイントの優先 READY 所有者を返す。 / Returns the preferred READY owner via O(log S) binary search. */
		public T primaryOwner(int codePoint) {
			if (!Character.isValidCodePoint(codePoint) || (codePoint >= SURROGATE_START && codePoint <= SURROGATE_END)) {
				return null;
			}
			int low = 0, high = starts.length - 1;
			while (low <= high) {
				int mid = (low + high) >>> 1;
				if (codePoint < starts[mid]) {
					high = mid - 1;
				} else if (codePoint > ends[mid]) {
					low = mid + 1;
				} else {
					return segments.get(mid).owner();
				}
			}
			return null;
		}

		/**
		 * このコードポイントを試すべき候補一覧を優先順で返す。
		 * 1) 優先所有者より上位の UNKNOWN 候補、2) 区間インデックスの優先所有者、3) 収録範囲に含む次点の READY 候補および残りの UNKNOWN 候補。
		 * Returns the ordered candidate fonts to try for {@code codePoint}:
		 * 1) UNKNOWN candidates ranked ahead of the primary owner, 2) the interval index's primaryOwner,
		 * and 3) remaining READY candidates whose cmap contains {@code codePoint} alongside remaining UNKNOWN candidates.
		 */
		public List<T> candidatesFor(int codePoint) {
			if (!Character.isValidCodePoint(codePoint) || (codePoint >= SURROGATE_START && codePoint <= SURROGATE_END)) {
				return List.of();
			}
			T winner = primaryOwner(codePoint);
			int winnerTier = Integer.MAX_VALUE;
			if (winner != null) {
				for (CandidateEntry<T> entry : orderedCandidates) {
					if (Objects.equals(entry.item, winner)) {
						winnerTier = entry.tier;
						break;
					}
				}
			}
			var result = new ArrayList<T>(4);
			for (CandidateEntry<T> entry : orderedCandidates) {
				if (entry.coverage.state() == FontCoverage.State.UNKNOWN && entry.tier < winnerTier) {
					if (!result.contains(entry.item)) {
						result.add(entry.item);
					}
				}
			}
			if (winner != null && !result.contains(winner)) {
				result.add(winner);
			}
			for (CandidateEntry<T> entry : orderedCandidates) {
				if (Objects.equals(entry.item, winner)) {
					continue;
				}
				FontCoverage.State state = entry.coverage.state();
				if (state == FontCoverage.State.UNKNOWN || (state == FontCoverage.State.READY && entry.coverage.mayContain(codePoint))) {
					if (!result.contains(entry.item)) {
						result.add(entry.item);
					}
				}
			}
			return Collections.unmodifiableList(result);
		}

		public List<Segment<T>> segments() {
			return segments;
		}

		public Locale locale() {
			return locale;
		}
	}

	/**
	 * 単一階層の候補一覧から、2 段階方式(fillMissing → ロケール適合 overwrite → mergeAdjacent)で統合区間インデックスを構築する。
	 * Builds a coverage index for a single tier using the two-step algorithm (fillMissing -> locale overwrite -> mergeAdjacent).
	 */
	static <T> CoverageIndex<T> buildCoverageIndex(List<T> items, Function<T, FontCoverage> coverage, Locale locale) {
		return buildTieredCoverageIndex(List.of(items != null ? items : List.of()), coverage, locale);
	}

	/**
	 * 複数階層(tier)の候補一覧から統合区間インデックスを構築する。上位階層の収録範囲は下位階層のロケール上書きによって侵食されない。
	 * Builds a multi-tier coverage index where higher tiers are merged first via fillMissing and are never overwritten by lower tiers.
	 */
	static <T> CoverageIndex<T> buildTieredCoverageIndex(
			List<? extends List<T>> tiers, Function<T, FontCoverage> coverage, Locale locale) {
		IntervalMap<T> combined = new IntervalMap<>();
		var allOrdered = new ArrayList<CoverageIndex.CandidateEntry<T>>();
		if (tiers != null) {
			int globalOrdinal = 0;
			for (int tierIndex = 0; tierIndex < tiers.size(); tierIndex++) {
				List<T> tierItems = tiers.get(tierIndex);
				if (tierItems == null || tierItems.isEmpty()) {
					continue;
				}
				IntervalMap<T> local = new IntervalMap<>();
				var tierEntries = new ArrayList<CoverageIndex.CandidateEntry<T>>(tierItems.size());
				var symbolEntries = new ArrayList<CoverageIndex.CandidateEntry<T>>();

				for (T item : tierItems) {
					if (item == null) {
						continue;
					}
					FontCoverage cov = coverage != null ? coverage.apply(item) : FontCoverage.UNKNOWN;
					if (cov == null) {
						cov = FontCoverage.UNKNOWN;
					}
					int score = localeMatchScore(cov, locale);
					var entry = new CoverageIndex.CandidateEntry<>(item, cov, tierIndex, score, globalOrdinal++);
					tierEntries.add(entry);
					if (cov.state() == FontCoverage.State.READY) {
						if (isSymbolOnlyFont(cov, locale, score)) {
							symbolEntries.add(entry);
						} else {
							cov.forEachRange((lo, hi) -> local.fillMissing(lo, hi, item));
						}
					}
				}
				for (var sym : symbolEntries) {
					sym.coverage.forEachRange((lo, hi) -> local.fillMissing(lo, hi, sym.item));
				}

				var localeMatches = new ArrayList<CoverageIndex.CandidateEntry<T>>();
				for (var entry : tierEntries) {
					if (entry.coverage.state() == FontCoverage.State.READY
							&& entry.localeScore > 0
							&& !isSymbolOnlyFont(entry.coverage, locale, entry.localeScore)) {
						localeMatches.add(entry);
					}
				}
				// 適合度が弱い順、同点なら元の順序が後ろのものから先に overwrite し、最も強い(かつ同点なら先頭の)候補が最後に勝つようにする。
				// Overwrite from weakest match to strongest match (and higher ordinal to lower ordinal on ties) so the strongest/earliest wins last.
				localeMatches.sort(Comparator
						.<CoverageIndex.CandidateEntry<T>>comparingInt(e -> e.localeScore)
						.thenComparing(Comparator.comparingInt((CoverageIndex.CandidateEntry<T> e) -> e.ordinal).reversed()));
				for (var match : localeMatches) {
					match.coverage.forEachRange((lo, hi) -> local.overwrite(lo, hi, match.item));
				}
				local.mergeAdjacent();
				for (Segment<T> seg : local.segments()) {
					combined.fillMissing(seg.startInclusive(), seg.endInclusive(), seg.owner());
				}

				var tierFailoverOrder = new ArrayList<>(tierEntries);
				tierFailoverOrder.sort((a, b) -> {
					boolean aSym = isSymbolOnlyFont(a.coverage, locale, a.localeScore);
					boolean bSym = isSymbolOnlyFont(b.coverage, locale, b.localeScore);
					if (aSym != bSym) {
						return aSym ? 1 : -1;
					}
					if (a.localeScore != b.localeScore) {
						return Integer.compare(b.localeScore, a.localeScore);
					}
					return Integer.compare(a.ordinal, b.ordinal);
				});
				allOrdered.addAll(tierFailoverOrder);
			}
		}
		combined.mergeAdjacent();
		return new CoverageIndex<>(combined.segments(), allOrdered, locale);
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

	/** 言語(と地域)に既定の文字体系。CLDR likelySubtags の一部で、一行足せば広げられる。 / Default script per language (and region); a CLDR likelySubtags subset, extended one line at a time. */
	private static final Map<String, String> LIKELY_SCRIPTS = Map.ofEntries(
			Map.entry("ja", "Jpan"), Map.entry("ko", "Kore"), Map.entry("zh", "Hans"), Map.entry("zh-TW", "Hant"),
			Map.entry("zh-HK", "Hant"), Map.entry("zh-MO", "Hant"), Map.entry("th", "Thai"), Map.entry("en", "Latn"),
			Map.entry("de", "Latn"), Map.entry("es", "Latn"), Map.entry("fr", "Latn"), Map.entry("it", "Latn"),
			Map.entry("pt", "Latn"), Map.entry("vi", "Latn"), Map.entry("ru", "Cyrl"), Map.entry("uk", "Cyrl"));
	/**
	 * 一つの言語だけが使う文字体系とその言語(und-Jpan → ja-Jpan)。Latn・Hani など複数の言語が使う文字体系は載せず、言語を作り出さない。
	 * Scripts used by a single language, with that language (und-Jpan becomes ja-Jpan). Scripts shared by several
	 * languages (Latn, Hani, ...) are not listed, so no language is invented for them.
	 */
	private static final Map<String, String> SINGLE_LANGUAGE_SCRIPTS = Map.of(
			"Jpan", "ja", "Hira", "ja", "Kana", "ja", "Kore", "ko", "Hang", "ko", "Hans", "zh", "Hant", "zh", "Thai", "th");
	/** 合成文字体系(ISO 15924)の構成。 / Parts of the ISO 15924 composite scripts. */
	private static final Map<String, Set<String>> SCRIPT_PARTS = Map.of(
			"Jpan", Set.of("Hani", "Hira", "Kana"), "Kore", Set.of("Hang", "Hani"), "Hans", Set.of("Hani"), "Hant", Set.of("Hani"));
	/**
	 * cmap だけで判断するとき、その文字体系を他から分ける Unicode 文字体系。漢字の収録数は字形セットごとに大きく違う(同じ地域向けでも
	 * BMP の 3 割から 10 割)ので、合成文字体系は漢字以外の構成で見る。載っていなければ同名の Unicode 文字体系を使う。
	 * The Unicode scripts that set a script apart when only the cmap is available. Han coverage varies widely between
	 * glyph sets (from 30% to 100% of BMP Han), so composite scripts are judged by their non-Han parts. Scripts not listed
	 * use the Unicode script of the same name.
	 */
	private static final Map<String, Set<UnicodeScript>> CMAP_EVIDENCE = Map.of(
			"Jpan", Set.of(UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA), "Kore", Set.of(UnicodeScript.HANGUL),
			"Hans", Set.of(UnicodeScript.HAN), "Hant", Set.of(UnicodeScript.HAN));
	/** 根拠ごとの重み: meta.dlng > meta.slng > cmap。 / Weight per evidence: meta.dlng over meta.slng over cmap. */
	private static final int SCORE_DLNG = 100, SCORE_SLNG = 10, SCORE_CMAP = 1;
	private static final String LATIN = "Latn", UNDETERMINED = "und";

	/**
	 * 言語タグ(BCP 47、または言語を省いた OpenType ScriptLangTag)を language-Script-REGION の正規 BCP 47 にする。
	 * 文字体系だけのタグには und- を付け、一つの言語だけが使う文字体系なら言語を補い、文字体系のない言語には既定の文字体系を補う
	 * (ko-KR → ko-Kore-KR、Kore → ko-Kore、Latn → und-Latn、zh-TW → zh-Hant-TW)。表にないものはそのまま。不正なら null。
	 * Normalizes a language tag (BCP 47, or an OpenType ScriptLangTag without a language) to canonical
	 * language-Script-REGION BCP 47: a script-only tag gains und-, a single-language script gains its language, and a
	 * language without a script gains its default script (ko-KR to ko-Kore-KR, Kore to ko-Kore, Latn to und-Latn,
	 * zh-TW to zh-Hant-TW). Tags not in the tables keep their parts. Null when malformed.
	 */
	static String canonicalBcp47(String rawTag) {
		if (rawTag == null) {
			return null;
		}
		String tag = rawTag.trim().replace('_', '-');
		if (tag.isEmpty() || !tag.chars().allMatch(c -> c > ' ' && c < 0x7f)) {
			return null;
		}
		int dash = tag.indexOf('-');
		String first = dash < 0 ? tag : tag.substring(0, dash);
		if (first.length() == 4 && first.chars().allMatch(Character::isLetter)) {
			tag = UNDETERMINED + "-" + tag;
		}
		Locale parsed = Locale.forLanguageTag(tag);
		// Java は und を空の言語として返す。 / Java reports und as an empty language.
		String language = parsed.getLanguage(), script = parsed.getScript(), region = parsed.getCountry();
		if (language.isEmpty() && script.isEmpty()) {
			return null;
		}
		if (language.isEmpty()) {
			language = SINGLE_LANGUAGE_SCRIPTS.getOrDefault(script, "");
		}
		if (script.isEmpty()) {
			script = LIKELY_SCRIPTS.getOrDefault(language + "-" + region, LIKELY_SCRIPTS.getOrDefault(language, ""));
		}
		return new Locale.Builder().setLanguage(language).setScript(script).setRegion(region).build().toLanguageTag();
	}

	/** ロケールの正規 BCP 47。 / Canonical BCP 47 of a locale. */
	static String canonicalBcp47(Locale locale) {
		return locale != null ? canonicalBcp47(locale.toLanguageTag()) : null;
	}

	/**
	 * 正規化した二つのタグを (language, script, region) で比べ、一致度を 0(不一致)〜4 で返す。und(言語なし)はどの言語とも合い、
	 * 文字体系は同じか合成文字体系の構成なら合い、地域は両方にあるときだけ比べる(ko-KR と ko-Kore、ja-JP と und-Hira、zh-TW と zh-Hant は合い、
	 * zh-TW と zh-Hans、ko-KR と und-Latn は合わない)。
	 * Compares two canonical tags by (language, script, region); 0 means no match, up to 4. und (no language) matches any
	 * language, scripts match when equal or one is a part of the other composite, and regions are compared only when
	 * both have one (ko-KR matches ko-Kore, ja-JP matches und-Hira and zh-TW matches zh-Hant, while zh-TW does not match
	 * zh-Hans and ko-KR does not match und-Latn).
	 */
	static int tagMatchScore(String fontTag, String localeTag) {
		if (fontTag == null || localeTag == null) {
			return 0;
		}
		Locale font = Locale.forLanguageTag(fontTag), wanted = Locale.forLanguageTag(localeTag);
		if (wanted.getLanguage().isEmpty()) {
			return 0;
		}
		boolean anyLanguage = font.getLanguage().isEmpty();
		if (!anyLanguage && !font.getLanguage().equals(wanted.getLanguage())) {
			return 0;
		}
		if (!scriptsAgree(font.getScript(), wanted.getScript())) {
			return 0;
		}
		if (!font.getCountry().isEmpty() && !wanted.getCountry().isEmpty() && !font.getCountry().equals(wanted.getCountry())) {
			return 0;
		}
		int score = 1;
		if (!anyLanguage) {
			score++;
		}
		if (!font.getScript().isEmpty() && font.getScript().equals(wanted.getScript())) {
			score++;
		}
		if (!font.getCountry().isEmpty() && font.getCountry().equals(wanted.getCountry())) {
			score++;
		}
		return score;
	}

	private static boolean scriptsAgree(String a, String b) {
		return a.isEmpty() || b.isEmpty() || a.equals(b) || SCRIPT_PARTS.getOrDefault(a, Set.of()).contains(b)
				|| SCRIPT_PARTS.getOrDefault(b, Set.of()).contains(a);
	}

	private static int bestTagMatchScore(Set<String> fontTags, String localeTag) {
		int best = 0;
		for (String tag : fontTags) {
			best = Math.max(best, tagMatchScore(tag, localeTag));
		}
		return best;
	}

	/**
	 * フォントとロケールの適合度(0 = 不適合)。根拠は meta.dlng(100〜400)> meta.slng(10〜40)> cmap の文字体系(1)の順で、
	 * すべて正規 BCP 47 で比べる。meta に言語があって合わなければ cmap は見ない。cmap はラテン文字体系のロケールでは根拠にしない
	 * (どのフォントもラテン文字を持つため)。name 表の言語やロケールの表示名は根拠にしない。
	 * The locale match score of a font (0 = no match). Evidence, compared as canonical BCP 47: meta.dlng (100..400) over
	 * meta.slng (10..40) over the cmap's scripts (1). When meta lists languages and none matches, the cmap is not
	 * consulted. The cmap is not evidence for a Latin-script locale, since every font holds Latin letters. Name table
	 * languages and locale display names are never evidence.
	 */
	static int localeMatchScore(FontCoverage font, Locale locale) {
		String wanted = canonicalBcp47(locale);
		if (font == null || wanted == null) {
			return 0;
		}
		int dlng = bestTagMatchScore(font.designLanguages(), wanted);
		if (dlng > 0) {
			return SCORE_DLNG * dlng;
		}
		int slng = bestTagMatchScore(font.supportedLanguages(), wanted);
		if (slng > 0) {
			return SCORE_SLNG * slng;
		}
		if (!font.designLanguages().isEmpty() || !font.supportedLanguages().isEmpty()) {
			return 0;
		}
		return providesLocaleScript(font, wanted) ? SCORE_CMAP : 0;
	}

	private static boolean providesLocaleScript(FontCoverage font, String localeTag) {
		String script = Locale.forLanguageTag(localeTag).getScript();
		if (script.isEmpty() || LATIN.equals(script) || font.state() != FontCoverage.State.READY) {
			return false;
		}
		Set<UnicodeScript> evidence = CMAP_EVIDENCE.get(script);
		if (evidence == null) {
			try {
				evidence = Set.of(UnicodeScript.forName(script));
			} catch (IllegalArgumentException unknownScript) {
				return false;
			}
		}
		return font.scripts().containsAll(evidence);
	}

	private static boolean isLatinLocale(Locale locale) {
		String canonical = canonicalBcp47(locale);
		return canonical != null && LATIN.equals(Locale.forLanguageTag(canonical).getScript());
	}

	/** 基本ラテン文字(A-Z・a-z)を一つも収録しないと分かっているフォント。 / A font known to hold no basic Latin letter (A-Z, a-z). */
	static boolean lacksLatinLetters(FontCoverage font) {
		if (font == null || font.state() == FontCoverage.State.UNKNOWN) {
			return false;
		}
		for (int letter = 'A'; letter <= 'z'; letter++) {
			if (Character.isLetter(letter) && font.mayContain(letter)) {
				return false;
			}
		}
		return true;
	}

	private static boolean isSymbolOnlyFont(FontCoverage font, Locale locale, int localeScore) {
		if (!lacksLatinLetters(font)) {
			return false;
		}
		// 非ラテン系ロケール(ja, ko, zh, th 等)に明示一致する CJK/非ラテン専用フォントは、基本ラテン文字を持たなくても記号フォント扱いしない。
		// A font that positively matches a non-Latin locale (e.g. CJK subset font) is not demoted to a symbol font merely for lacking A-Z.
		return localeScore <= 0 || isLatinLocale(locale);
	}

	/**
	 * 共通代替フォントを並べ直す(安定): ロケールに合うもの(適合スコア順)、次に見つけた順のもの、最後に基本ラテン文字を持たない記号・絵文字フォント。
	 * 非ラテン系ロケールに明示一致する CJK フォントは基本ラテン文字を持たなくても先頭群に置く。
	 * Reorders the global fallbacks (stable): locale matches first (ordered by match strength), then the rest in found
	 * order, and last symbol/emoji fonts that hold no basic Latin letter and do not match a non-Latin target locale.
	 */
	static <T> List<T> preferLocale(List<T> items, Function<T, FontCoverage> coverage, Locale locale) {
		record Scored<T>(T item, int score, int index) {
		}
		var matching = new ArrayList<Scored<T>>();
		var others = new ArrayList<T>();
		var symbols = new ArrayList<T>();
		int idx = 0;
		for (T item : items) {
			FontCoverage font = coverage.apply(item);
			int score = localeMatchScore(font, locale);
			if (isSymbolOnlyFont(font, locale, score)) {
				symbols.add(item);
			} else if (score > 0) {
				matching.add(new Scored<>(item, score, idx));
			} else {
				others.add(item);
			}
			idx++;
		}
		matching.sort(Comparator.<Scored<T>>comparingInt(s -> s.score).reversed()
				.thenComparingInt(s -> s.index));
		var result = new ArrayList<T>(items.size());
		for (Scored<T> s : matching) {
			result.add(s.item);
		}
		result.addAll(others);
		result.addAll(symbols);
		return result;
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
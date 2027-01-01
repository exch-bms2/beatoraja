package bms.player.beatoraja.skin.text;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel.MapMode;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import bms.player.beatoraja.skin.SkinPreloader;

import com.badlogic.gdx.Files.FileType;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.GdxRuntimeException;

/**
 * 中身の指紋が一致するものごとに {@link FreeTypeFontGenerator} を一つ共有する。スキンは同じフォントを画面ごとの
 * フォルダーに持つことが多いので、パスは問わない。
 *
 * <p>利用者はそれぞれ {@link Lease} を取る。最後の返却で、描画の区切りにジェネレーターを退役させる。ジェネレーターは
 * 可変状態(ピクセルサイズ)を持つので、描画スレッドからだけ使うこと。</p>
 *
 * Shares one {@link FreeTypeFontGenerator} per snapshot fingerprint. Skins often keep a copy of the same font in the
 * folder of every screen, so the path does not matter.
 *
 * <p>Each user takes a {@link Lease}. The last release retires the generator at a renderer boundary. A generator
 * keeps mutable state (the pixel size), so callers must only use it from the render thread.</p>
 */
public final class FontGeneratorPool {
	private static final Map<String, Entry> ENTRIES = new HashMap<>();
	/** {@link #keepReleased()} の入れ子の数。 / Nesting depth of {@link #keepReleased()}. */
	private static int keeping;
	/** 先に読んだフォント。刻印が同じなら、読み直さずにこれを使う。 / Fonts read ahead, by stamp. */
	private static final Map<String, FontFileSnapshot> PREPARED = new ConcurrentHashMap<>();
	private static long unknownSequence;
	/** FreeType の書体番号で名前付きインスタンスを表す位置。 / Bit position of the named instance in a FreeType face index. */
	private static final int NAMED_INSTANCE_SHIFT = 16;

	private FontGeneratorPool() {
	}

	private static final class Entry {
		private final FreeTypeFontGenerator generator;
		private final FontCoverage coverage;
		private int leases;

		private Entry(FreeTypeFontGenerator generator, FontCoverage coverage) {
			this.generator = generator;
			this.coverage = coverage;
		}
	}

	/** 共有ジェネレーターの持ち分。二度返しても害はない。 / A share of a pooled generator. Releasing twice is harmless. */
	public static final class Lease implements Disposable {
		private final String key;
		private final FreeTypeFontGenerator generator;
		private final FontCoverage coverage;
		private boolean released;

		private Lease(String key, Entry entry) {
			this.key = key;
			this.generator = entry.generator;
			this.coverage = entry.coverage;
		}

		public FreeTypeFontGenerator generator() {
			return released ? null : generator;
		}

		FontCoverage coverage() {
			return released ? FontCoverage.UNKNOWN : coverage;
		}

		@Override
		public void dispose() {
			if (released) {
				return;
			}
			released = true;
			release(key);
		}
	}

	private static String normalizePath(String path) {
		return path != null ? path.replace('\\', '/') : "";
	}

	/** 最初の貸与でフォントを読み込む。読み込みに失敗しても項目は残らない。 / Loads the font on the first lease; a load failure leaves no entry behind. */
	public static synchronized Lease acquire(String path) {
		return acquire(path, 0);
	}

	/**
	 * フォントを先に読んで調べておき、描画スレッドが後で同じファイルを開くときの読み込みと計算を省く。どのスレッドからでも呼べる。
	 * 読んだ内容は {@link #dropPrepared()} まで残る。
	 * Reads and examines a font file ahead, so that the render thread does not have to when it opens the same file. May
	 * be called on any thread. The contents stay in memory until {@link #dropPrepared()}. Returns false if there is no
	 * such file.
	 */
	public static boolean prepare(String recorded) {
		int colon = recorded.indexOf(':');
		if (colon < 0 || Gdx.files == null) return false;
		try {
			FileHandle file = Gdx.files.getFileHandle(recorded.substring(colon + 1), FileType.valueOf(recorded.substring(0, colon)));
			if (!file.exists()) return false;
			final String stamp = FontFileSnapshot.stamp(file, 0);
			if (PREPARED.containsKey(stamp)) return true;
			// 今の画面が同じ中身のフォントを開いていれば、次の画面はそれを引き継ぐので、読んだ内容を残さない。
			// The next screen takes over a font with the same contents that is open now, so nothing needs to be kept.
			final var identity = FontFileSnapshot.identity(stamp);
			if (identity != null && isOpen(identity.fingerprint)) return true;
			final FontFileSnapshot snapshot = FontFileSnapshot.capture(file, 0, false);
			snapshot.coverage();
			if (stamp.equals(snapshot.stamp) && !isOpen(snapshot.fingerprint)) PREPARED.put(stamp, snapshot);
			return true;
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** 先に読んだフォントの内容をメモリから外す。 / Lets go of the fonts read ahead. */
	public static void dropPrepared() {
		PREPARED.clear();
	}

	/** Number of fonts read ahead, for tests */
	public static int preparedCount() {
		return PREPARED.size();
	}

	/** 書体番号(TTC/OTC 用)を指定して共有ジェネレーターを借りる。 / Acquires a pooled generator for the given path and face index. */
	static synchronized Lease acquire(String path, int faceIndex) {
		return acquire(path, faceIndex, 0);
	}

	/**
	 * 太さを指定して借りる。可変フォントなら目標 {@code weight} に最も近い名前付きインスタンスで開き、可変でなければ通常どおり開く。
	 * 0 以下は既定インスタンス。実際に開いた書体番号ごとに共有するので、可変でないフォントは太さ指定なしの借り手と同じジェネレーターを使う。
	 * Acquires with a target weight: a variable font is opened at the named instance nearest to {@code weight},
	 * anything else as usual; 0 or less keeps the default instance. Generators are shared per face actually opened,
	 * so a non-variable font shares the generator of borrowers that asked for no weight.
	 */
	static synchronized Lease acquire(String path, int faceIndex, int weight) {
		if (!SkinFontSource.isScalablePath(path)) {
			throw new GdxRuntimeException("Not a scalable font path: " + path);
		}
		// Skin paths may use Windows separators even on macOS/Linux. Normalize before I/O.
		String portablePath = path.replace('\\', '/');
		return acquire(Gdx.files != null ? Gdx.files.internal(portablePath) : new FileHandle(portablePath), faceIndex, weight);
	}

	static synchronized Lease acquire(FileHandle requested, int faceIndex, int weight) {
		if (faceIndex < 0) {
			throw new GdxRuntimeException("Invalid font face index: " + faceIndex);
		}
		FileHandle file = SkinFontSource.resolveFontFile(requested);
		// 中身が分かっていて、同じ中身のフォントが開いていれば、ファイルを読まずに共有する。
		// Known contents that are open already, possibly from another path, are shared without reading the file.
		var identity = FontFileSnapshot.identity(FontFileSnapshot.stamp(file, faceIndex));
		if (identity != null) {
			String known = key(identity.fingerprint, openedFace(identity.coverage, faceIndex, weight));
			if (ENTRIES.containsKey(known)) {
				if (faceIndex == 0 && weight <= 0) SkinPreloader.fontUsed(file.type() + ":" + file.path());
				return lease(known);
			}
		}
		FontFileSnapshot snapshot = FontFileSnapshot.capture(file, faceIndex);
		FontCoverage coverage = snapshot.coverage();
		int openedFace = openedFace(coverage, faceIndex, weight);
		// 実ファイル読み込みに戻った場合は内容の同一性が保証されないので、古いネイティブ書体を再利用しない。
		// A fallback to the live file has no stable byte identity: never reuse an older native face.
		String key = key("unknown".equals(snapshot.fingerprint()) ? "unidentified-" + ++unknownSequence
				: snapshot.fingerprint(), openedFace);
		if (!ENTRIES.containsKey(key)) {
			FreeTypeFontGenerator generator = openedFace == 0
					? new FreeTypeFontGenerator(snapshot.file())
					: new FreeTypeFontGenerator(snapshot.file(), openedFace);
			ENTRIES.put(key, new Entry(generator, coverage));
		}
		return lease(key);
	}

	private static Lease lease(String key) {
		var entry = ENTRIES.get(key);
		entry.leases++;
		return new Lease(key, entry);
	}

	private static String key(String contents, int openedFace) {
		return contents + "#" + openedFace;
	}

	private static int openedFace(FontCoverage coverage, int faceIndex, int weight) {
		// FreeType は書体番号の上位 16 ビットで名前付きインスタンス(番号 + 1)を選ぶ。
		// FreeType selects a named instance (index + 1) through the upper 16 bits of the face index.
		int instance = weight > 0 ? coverage.namedInstanceNearest(weight) : -1;
		return instance < 0 ? faceIndex : ((instance + 1) << NAMED_INSTANCE_SHIFT) | faceIndex;
	}

	/** この中身のフォントが開いているか。 / Whether a font with these contents is open. */
	private static synchronized boolean isOpen(String fingerprint) {
		return ENTRIES.containsKey(key(fingerprint, 0));
	}

	/** {@link #keepReleased()} の範囲。 / The scope of {@link #keepReleased()}. */
	public static final class Kept implements AutoCloseable {
		private boolean closed;

		private Kept() {
		}

		@Override
		public void close() {
			if (closed) return;
			closed = true;
			retireReleased();
		}
	}

	/**
	 * 閉じるまで、最後の貸与が返されたジェネレーターも残す。画面を切り替える間に使うと、次のスキンが同じ中身のフォントを
	 * 読み直さず、作り直さずに引き継げる。
	 * Keeps generators whose last lease is returned until the result is closed. Around a screen change, the next skin
	 * takes over fonts with the same contents without reading or opening them again.
	 */
	public static synchronized Kept keepReleased() {
		keeping++;
		return new Kept();
	}

	private static synchronized void retireReleased() {
		if (--keeping > 0) return;
		for (var iterator = ENTRIES.values().iterator(); iterator.hasNext();) {
			var entry = iterator.next();
			if (entry.leases > 0) continue;
			iterator.remove();
			FontRenderRetirement.retire(entry.generator);
		}
	}

	private static synchronized void release(String key) {
		var entry = ENTRIES.get(key);
		if (entry == null) {
			return;
		}
		if (--entry.leases > 0 || keeping > 0) {
			return;
		}
		// ネイティブ解放の前に切り離し、失敗しても解放途中のジェネレーターがプールに残らないようにする。
		// Detach before the native cleanup so a failure cannot leave a half-disposed generator pooled.
		ENTRIES.remove(key);
		FontRenderRetirement.retire(entry.generator);
	}

	/**
	 * 終了時にすべての貸与が返されたか確認する。生きている借り手を強制クリアで無効にしてはならない。
	 * 互換性: 以前は使用中の項目を消していた呼び出し側は、先に貸与を返すこと。最後の返却で予約されたネイティブ解放は次の描画の区切りで実行される。
	 * Verifies shutdown has released every lease. Live borrowers may not be invalidated by a force-clear.
	 * Compatibility: callers that previously cleared live entries must release their leases first.
	 * Native cleanup already queued by the last release runs at the next application render boundary.
	 */
	public static synchronized void clear() {
		if (!ENTRIES.isEmpty()) {
			throw new IllegalStateException("Cannot clear generators with active leases");
		}
		FontFileSnapshot.clearIdentities();
	}

	/** 再利用できる項目数。退役待ちのネイティブジェネレーターは含まない。 / Number of reusable pooled entries, excluding native generators already queued for retirement. */
	static synchronized int activeCount() {
		return ENTRIES.size();
	}

	/** ネイティブ書体と CPU 側の判定に、同じ不変のファイル内容を渡す。 / Feeds the native face and its CPU coverage filter the same immutable file contents. */
	static final class FontFileSnapshot {
		private static final int MAX_BYTES = 128 * 1024 * 1024;
		/**
		 * 種別・経路・書体番号・大きさ・更新時刻ごとの指紋と収録範囲。共有が切れた後も残し、スキンを替えるたびに
		 * フォント全体の照合値の計算と cmap 解析をやり直さない(大きさと更新時刻が同じなら内容も同じとみなす)。
		 * Fingerprint and coverage per type/path/face/size/modified time. Kept after the last lease so a skin change does
		 * not hash the whole font and parse its cmap again (same size and time are taken as same contents).
		 */
		private static final int MAX_IDENTITIES = 64;
		private static final Map<String, Identity> IDENTITIES = new java.util.LinkedHashMap<>(16, 0.75f, true) {
			@Override protected boolean removeEldestEntry(Map.Entry<String, Identity> eldest) {
				return size() > MAX_IDENTITIES;
			}
		};

		private record Identity(String fingerprint, FontCoverage coverage) {
		}

		private final FileHandle file;
		private final byte[] bytes;
		private final int faceIndex;
		private final String stamp;
		private final String fingerprint;
		private FontCoverage coverage;

		private FontFileSnapshot(FileHandle file, byte[] bytes, int faceIndex) {
			this(file, bytes, faceIndex, null);
		}

		private FontFileSnapshot(FileHandle file, byte[] bytes, int faceIndex, String stamp) {
			this.file = file;
			this.bytes = bytes;
			this.faceIndex = faceIndex;
			this.stamp = bytes == null ? null : stamp;
			final Identity known = this.stamp != null ? identity(this.stamp) : null;
			if (known != null) {
				this.fingerprint = known.fingerprint;
				this.coverage = known.coverage;
			} else {
				this.fingerprint = bytes == null ? "unknown" : FontCoverage.fingerprint(bytes, faceIndex);
			}
		}

		private static synchronized Identity identity(String stamp) {
			return IDENTITIES.get(stamp);
		}

		private static synchronized void remember(String stamp, Identity identity) {
			IDENTITIES.put(stamp, identity);
		}

		static synchronized void clearIdentities() {
			IDENTITIES.clear();
		}

		static String stamp(FileHandle file, int faceIndex) {
			return file.type() + ":" + normalizePath(file.path()) + "#" + faceIndex + "\n" + file.length() + ":" + file.lastModified();
		}

		static FontFileSnapshot capture(FileHandle original) {
			return capture(original, 0);
		}

		static FontFileSnapshot capture(FileHandle original, int faceIndex) {
			return capture(original, faceIndex, true);
		}

		/** @param record whether a skin opens the font now, rather than ahead of time */
		private static FontFileSnapshot capture(FileHandle original, int faceIndex, boolean record) {
			if (original == null || faceIndex < 0) {
				return new FontFileSnapshot(original, null, Math.max(0, faceIndex));
			}
			// 大きい・未対応のファイルは従来のローダーを使い、「含まれない」の目安は出さない。 / Large/unsupported files keep their existing loader and never supply negative hints.
			if (original.length() > MAX_BYTES) return new FontFileSnapshot(original, null, faceIndex);
			// 読む前に刻印を取る。読んでいる間に差し替わっても、古い刻印に新しい内容の指紋が結び付くだけで、逆にはならない。
			// Take the stamp before reading: a replacement during the read can only tie new contents to an older stamp.
			final String stamp = stamp(original, faceIndex);
			final FontFileSnapshot prepared = record ? PREPARED.get(stamp) : null;
			if (prepared != null) {
				SkinPreloader.fontUsed(original.type() + ":" + original.path());
				return prepared;
			}
			try (InputStream input = original.read()) {
				byte[] bytes = input.readNBytes(MAX_BYTES + 1);
				if (bytes.length > MAX_BYTES) return new FontFileSnapshot(original, null, faceIndex);
				if (record && faceIndex == 0) SkinPreloader.fontUsed(original.type() + ":" + original.path());
				FileHandle snapshot = new FileHandle(original.path()) {
					@Override public InputStream read() { return new ByteArrayInputStream(bytes); }
					@Override public byte[] readBytes() { return bytes.clone(); }
					@Override public long length() { return bytes.length; }
					@Override public boolean exists() { return true; }
					@Override public FileHandle parent() { return original.parent(); }
					// FreeType 1.14 は read() より先に map() を試す。実ファイルのパスを map するとこのスナップショットを迂回し、
					// Windows では差し替え可能なファイルをロックしてしまう。
					// FreeType 1.14 tries map() before read(). Mapping the live path would
					// bypass this snapshot and lock replaceable files on Windows.
					@Override public ByteBuffer map() { throw new GdxRuntimeException("In-memory font snapshot cannot be file-mapped"); }
					@Override public ByteBuffer map(MapMode mode) { return map(); }
				};
				return new FontFileSnapshot(snapshot, bytes, faceIndex, stamp);
			} catch (Exception e) {
				return new FontFileSnapshot(original, null, faceIndex);
			}
		}

		FileHandle file() { return file; }
		String fingerprint() { return fingerprint; }
		FontCoverage coverage() {
			if (coverage == null) {
				coverage = bytes == null ? FontCoverage.UNKNOWN : FontCoverage.read(bytes, faceIndex, fingerprint);
				if (stamp != null) remember(stamp, new Identity(fingerprint, coverage));
			}
			return coverage;
		}
	}
}

package bms.player.beatoraja.skin;

import java.util.HashMap;
import java.util.Map;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.utils.Disposable;

/**
 * 正規化パスと内容の指紋が一致するものごとに {@link FreeTypeFontGenerator} を一つ共有する。
 *
 * <p>利用者はそれぞれ {@link Lease} を取る。最後の返却で、描画の区切りにジェネレーターを退役させる。ジェネレーターは
 * 可変状態(ピクセルサイズ)を持つので、描画スレッドからだけ使うこと。</p>
 *
 * Shares one {@link FreeTypeFontGenerator} per normalized path and exact snapshot fingerprint.
 *
 * <p>Each user takes a {@link Lease}. The last release retires the generator at a renderer boundary. A generator
 * keeps mutable state (the pixel size), so callers must only use it from the render thread.</p>
 */
public final class FontGeneratorPool {
	private static final Map<String, Entry> ENTRIES = new HashMap<>();
	/**
	 * 経路・大きさ・更新時刻から項目の鍵への対応。共有中のフォントを借りるたびにファイル全体を読み直さないための近道。
	 * Path/size/modified-time to entry key; a shortcut so borrowing a pooled font does not re-read the whole file.
	 */
	private static final Map<String, String> STAMPS = new HashMap<>();
	private static long unknownSequence;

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
		private final String path;
		private final FreeTypeFontGenerator generator;
		private final FontCoverage coverage;
		private boolean released;

		private Lease(String path, Entry entry) {
			this.path = path;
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
			release(path);
		}
	}

	private static String normalizePath(String path) {
		return path != null ? path.replace('\\', '/') : "";
	}

	/** 最初の貸与でフォントを読み込む。読み込みに失敗しても項目は残らない。 / Loads the font on the first lease; a load failure leaves no entry behind. */
	public static synchronized Lease acquire(String path) {
		if (!SkinFontSource.isScalablePath(path)) {
			throw new com.badlogic.gdx.utils.GdxRuntimeException("Not a scalable font path: " + path);
		}
		com.badlogic.gdx.files.FileHandle file = SkinFontSource.resolveFontFile(Gdx.files.internal(path));
		String stamp = file.type() + ":" + normalizePath(file.path()) + "\n" + file.length() + ":" + file.lastModified();
		String known = STAMPS.get(stamp);
		if (known != null && ENTRIES.containsKey(known)) {
			var entry = ENTRIES.get(known);
			entry.leases++;
			return new Lease(known, entry);
		}
		FontFileSnapshot snapshot = FontFileSnapshot.capture(file);
		String fingerprint = snapshot.fingerprint();
		// 実ファイル読み込みに戻った場合は内容の同一性が保証されないので、古いネイティブ書体を再利用しない。
		// A fallback to the live file has no stable byte identity: never reuse an older native face.
		String key = file.type() + ":" + normalizePath(file.path()) + "\n" + ("unknown".equals(fingerprint)
				? "unidentified-" + ++unknownSequence : fingerprint);
		var entry = ENTRIES.get(key);
		if (entry == null) {
			FreeTypeFontGenerator generator = new FreeTypeFontGenerator(snapshot.file());
			entry = new Entry(generator, snapshot.coverage());
			ENTRIES.put(key, entry);
		}
		if (!"unknown".equals(fingerprint)) {
			STAMPS.put(stamp, key);
		}
		entry.leases++;
		return new Lease(key, entry);
	}

	private static synchronized void release(String path) {
		String key = path;
		var entry = ENTRIES.get(key);
		if (entry == null) {
			return;
		}
		if (--entry.leases > 0) {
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
	}

	/** 再利用できる項目数。退役待ちのネイティブジェネレーターは含まない。 / Number of reusable pooled entries, excluding native generators already queued for retirement. */
	static synchronized int activeCount() {
		return ENTRIES.size();
	}
}

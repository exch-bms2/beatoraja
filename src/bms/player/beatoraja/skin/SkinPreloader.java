package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import com.badlogic.gdx.graphics.Pixmap;

import bms.player.beatoraja.PixmapResourcePool;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.skin.text.FontGeneratorPool;

/**
 * 次の画面のスキンが使う画像とフォントを、前の画面を表示している間に作業スレッドで用意する。
 * 使うファイルは Lua を実行するまで分からないので、前回の読み込みの記録({@link SkinFileHistory})から選ぶ。
 * 画像は PixmapResourcePool に入り、使われなければ従来どおり世代で解放される。
 * デコードが済んだ画像は、描画スレッドが毎フレーム少しずつ({@link #uploadStep})テクスチャに転送する。
 *
 * Prepares the images and fonts of the next screen's skin on worker threads while the current screen is shown. Which
 * files a skin uses is not known before its Lua code ran, so they are taken from the record of its last load. The
 * images go into the PixmapResourcePool, which frees them by age as before if they are not used. The render thread
 * uploads decoded images to textures, a little every frame ({@link #uploadStep}).
 */
public final class SkinPreloader {

	/** -Dbeatoraja.skinPreload=false disables preloading. */
	public static final String ENABLED_PROPERTY = "beatoraja.skinPreload";

	private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true"));
	/** A skin opens its fonts shortly after it is loaded, so that one write covers both. */
	private static final long SAVE_DELAY_MILLIS = 3000;

	/** スキンは最初の数フレームでフォントを開く。 / A skin opens its fonts within its first frames. */
	static long fontKeepMillis = 5000;
	/** Counts the preparations, so that a delayed cleanup leaves a newer one alone */
	private static final AtomicInteger preparation = new AtomicInteger();

	/** 1 フレームで転送に使う時間はフレーム間隔の 1 割。この範囲に収める。 / Uploads take a tenth of each frame, within these limits. */
	private static final long MIN_UPLOAD_NANOS = 500_000, MAX_UPLOAD_NANOS = 2_000_000;
	private static long lastStep;

	/** 画面は最初の 2 フレームで自分のフォントを開く。 / A screen opens its own fonts within its first two frames. */
	private static final int FIRST_FRAMES = 2;
	/** Prepared once the current screen has drawn its first frames. Render thread only. */
	private static SkinConfig waiting;
	private static int framesToWait;

	/** Images still to be uploaded for the next skin. Render thread only. */
	private static final List<String> uploads = new ArrayList<>();

	private static final SkinFileHistory history = new SkinFileHistory();
	/** Images used by the skin load running on this thread */
	private static final ThreadLocal<Set<String>> loading = new ThreadLocal<>();
	/** The skin that fonts opened from now on belong to */
	private static volatile String currentSkin;
	/** null keeps the history in memory only */
	private static Path file;
	private static boolean savePending;

	private SkinPreloader() {
	}

	/** Reads the history of earlier runs and keeps it up to date in this file. */
	public static synchronized void open(Path historyFile) {
		if (!ENABLED) return;
		file = historyFile;
		history.load(historyFile);
	}

	static void beginLoad(String skin) {
		loading.set(new LinkedHashSet<>());
		currentSkin = skin;
	}

	/** An image was turned into a texture. */
	static void imageUsed(String path) {
		Set<String> images = loading.get();
		if (images != null) images.add(path);
	}

	static void endLoad(String skin, boolean success) {
		Set<String> images = loading.get();
		loading.remove();
		if (success && images != null && history.setImages(skin, images)) saveLater();
	}

	/** A font file was read. */
	public static void fontUsed(String font) {
		String skin = currentSkin;
		if (skin != null && !PreviewGuard.isActive() && history.addFont(skin, font)) saveLater();
	}

	/**
	 * 今の画面が最初のフレームを描いてから用意を始める。画面を開く処理と CPU を奪い合わず、今の画面のために読んだフォントも残る。
	 * {@link #uploadStep} を毎フレーム呼ぶこと。
	 * Like {@link #prepare}, but starts once the screen that is opening has drawn its first frames, so that it neither
	 * competes with them for the CPU nor drops the fonts read for them. Needs {@link #uploadStep} every frame.
	 */
	public static void prepareAfterFirstFrames(SkinConfig skin) {
		waiting = skin;
		framesToWait = FIRST_FRAMES;
	}

	/** Starts preparing the files that this skin used the last time. Returns at once. */
	public static void prepare(SkinConfig skin) {
		waiting = null;
		if (!ENABLED || skin == null || skin.getPath() == null || PreviewGuard.isActive()) return;
		final List<String> images = history.images(skin.getPath());
		SkinImagePrefetcher.start(images, false);
		uploads.clear();
		uploads.addAll(images);
		final int current = preparation.incrementAndGet();
		FontGeneratorPool.dropPrepared();
		List<String> fonts = history.fonts(skin.getPath());
		if (fonts.isEmpty()) return;
		Thread thread = new Thread(() -> {
			for (String font : fonts) {
				if (preparation.get() != current) return;
				if (!FontGeneratorPool.prepare(font)) history.removeFont(skin.getPath(), font);
			}
		}, "skin-font-preloader");
		thread.setDaemon(true);
		thread.start();
	}

	/** Uploads some of the images that are decoded by now. Call every frame while the next skin is being prepared. */
	public static void uploadStep() {
		if (waiting != null && framesToWait-- <= 0) prepare(waiting);
		if (uploads.isEmpty() || PreviewGuard.isActive()) return;
		final long start = System.nanoTime();
		final long budget = Math.max(MIN_UPLOAD_NANOS, Math.min(MAX_UPLOAD_NANOS, (start - lastStep) / 10));
		lastStep = start;
		final PixmapResourcePool pool = SkinLoader.getResource();
		for (Iterator<String> iterator = uploads.iterator(); iterator.hasNext();) {
			final String path = iterator.next();
			// デコード中・読めない画像は待たない。 / Never waits for an image that is being decoded or cannot be read.
			if (!pool.exists(path)) continue;
			final var phase = SkinLoadEvents.begin("texture-prepare");
			final Pixmap pixmap = pool.getPixmap(path);
			boolean done;
			do {
				done = pixmap == null || SkinTextureCache.INSTANCE.prepare(pixmap);
			} while (!done && System.nanoTime() - start < budget);
			SkinLoadEvents.end(phase, path);
			if (!done) return;
			iterator.remove();
			if (System.nanoTime() - start >= budget) return;
		}
	}

	/** A skin was loaded: what was prepared and not used is not needed any more. */
	static void finish() {
		waiting = null;
		uploads.clear();
		SkinTextureCache.INSTANCE.discardPrepared();
		final int current = preparation.get();
		if (current == 0) return;
		CompletableFuture.delayedExecutor(fontKeepMillis, TimeUnit.MILLISECONDS).execute(() -> {
			if (preparation.compareAndSet(current, current + 1)) FontGeneratorPool.dropPrepared();
		});
	}

	private static synchronized void saveLater() {
		if (file == null || savePending) return;
		savePending = true;
		Thread thread = new Thread(() -> {
			try {
				Thread.sleep(SAVE_DELAY_MILLIS);
			} catch (InterruptedException e) {
				return;
			}
			Path target;
			synchronized (SkinPreloader.class) {
				savePending = false;
				target = file;
			}
			try {
				history.save(target);
			} catch (IOException e) {
				Logger.getGlobal().warning("スキンの使用ファイルの記録を保存できません : " + e);
			}
		}, "skin-file-history");
		thread.setDaemon(true);
		thread.start();
	}
}

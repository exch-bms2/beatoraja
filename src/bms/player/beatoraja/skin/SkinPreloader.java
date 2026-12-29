package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.skin.text.FontGeneratorPool;

/**
 * 次の画面のスキンが使う画像とフォントを、前の画面を表示している間に作業スレッドで用意する。
 * 使うファイルは Lua を実行するまで分からないので、前回の読み込みの記録({@link SkinFileHistory})から選ぶ。
 * 画像は PixmapResourcePool に入り、使われなければ従来どおり世代で解放される。
 *
 * Prepares the images and fonts of the next screen's skin on worker threads while the current screen is shown. Which
 * files a skin uses is not known before its Lua code ran, so they are taken from the record of its last load. The
 * images go into the PixmapResourcePool, which frees them by age as before if they are not used.
 */
public final class SkinPreloader {

	/** -Dbeatoraja.skinPreload=false disables preloading. */
	public static final String ENABLED_PROPERTY = "beatoraja.skinPreload";

	private static final boolean ENABLED = Boolean.parseBoolean(System.getProperty(ENABLED_PROPERTY, "true"));
	/** A skin opens its fonts shortly after it is loaded, so that one write covers both. */
	private static final long SAVE_DELAY_MILLIS = 3000;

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

	/** Starts preparing the files that this skin used the last time. Returns at once. */
	public static void prepare(SkinConfig skin) {
		if (!ENABLED || skin == null || skin.getPath() == null || PreviewGuard.isActive()) return;
		SkinImagePrefetcher.start(history.images(skin.getPath()), false);
		List<String> fonts = history.fonts(skin.getPath());
		if (fonts.isEmpty()) return;
		Thread thread = new Thread(() -> {
			for (String font : fonts) {
				if (!FontGeneratorPool.prepareIdentity(font)) history.removeFont(skin.getPath(), font);
			}
		}, "skin-font-preloader");
		thread.setDaemon(true);
		thread.start();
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

package bms.player.beatoraja.video;

import java.util.logging.Logger;

/**
 * 動画再生(JavaCV/FFmpeg)のクラスを、起動直後に別スレッドで読み込んでおく。
 * 初めて動画付きのスキン(プレイ画面の BGA など)を読み込むと、FFmpegProcessor.MovieSeekThread の静的初期化が
 * FFmpegFrameGrabber とそのメソッドの型を巨大な ffmpeg の jar から読み込み、描画スレッドが止まっていた
 * (Rosetta 上の x86_64 JDK で単体約 100 ms、スキン読み込み中は画像デコードと競合してさらに長い)。
 * ネイティブライブラリは読み込まない(従来どおり動画スレッドで初めて読む)。クラスの初期化はスレッド安全なので、
 * 描画スレッドが先に必要になっても、こちらの完了を待つだけで従来より遅くはならない。
 * -Dbeatoraja.videoWarmup=false で無効。
 *
 * Loads the video (JavaCV/FFmpeg) classes on a background thread right after startup. The first skin with a movie
 * (e.g. the play screen's BGA) ran FFmpegProcessor.MovieSeekThread's static initializer on the render thread, which
 * loads FFmpegFrameGrabber and its method signature types from the large ffmpeg jar (~100 ms alone on the x86_64 JDK
 * under Rosetta, longer while skin images decode). Native libraries are not loaded here (the movie thread still loads
 * them on first use). Class initialization is thread-safe, so a render thread that needs a class first only waits for
 * this to finish, never longer than before. Disable with -Dbeatoraja.videoWarmup=false.
 */
public final class VideoClassWarmup {

	public static final String PROPERTY = "beatoraja.videoWarmup";

	private static final String[] CLASSES = {
			"bms.player.beatoraja.video.FFmpegProcessor",
			"bms.player.beatoraja.video.FFmpegProcessor$MovieSeekThread",
			"bms.player.beatoraja.video.BgrFrameConverter",
	};

	private static boolean started;

	private VideoClassWarmup() {
	}

	/** 一度だけ、優先度の低いデーモンスレッドで読み込む。 / Once, on a low-priority daemon thread. */
	public static synchronized void startInBackground() {
		if (started || !Boolean.parseBoolean(System.getProperty(PROPERTY, "true"))) {
			return;
		}
		started = true;
		Thread thread = new Thread(VideoClassWarmup::run, "video-class-warmup");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	static void run() {
		final long start = System.nanoTime();
		final ClassLoader loader = VideoClassWarmup.class.getClassLoader();
		for (String name : CLASSES) {
			try {
				Class.forName(name, true, loader);
			} catch (Throwable e) {
				// 失敗しても従来どおり使うときに読み込まれる。 / On failure the class still loads on first use, as before.
				Logger.getGlobal().fine("Video class warmup skipped " + name + ": " + e);
				return;
			}
		}
		Logger.getGlobal().info(String.format("Video classes preloaded in %.1f ms", (System.nanoTime() - start) / 1e6));
	}
}

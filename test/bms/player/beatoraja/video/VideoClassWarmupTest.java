package bms.player.beatoraja.video;

/** The warmup initializes the movie thread's classes (so the render thread does not) and is safe to run twice. */
public final class VideoClassWarmupTest {

	private VideoClassWarmupTest() {
	}

	public static void main(String[] args) throws Exception {
		VideoClassWarmup.run();
		// 初期化済みなら、もう一度初期化付きで読んでもすぐ返る。 / Already initialized: loading again returns at once.
		long start = System.nanoTime();
		Class.forName("bms.player.beatoraja.video.FFmpegProcessor$MovieSeekThread", true, VideoClassWarmupTest.class.getClassLoader());
		long elapsed = System.nanoTime() - start;
		if (elapsed > 20_000_000L) {
			throw new AssertionError("MovieSeekThread was not initialized by the warmup: " + elapsed / 1e6 + " ms");
		}
		VideoClassWarmup.run();
		System.setProperty(VideoClassWarmup.PROPERTY, "false");
		VideoClassWarmup.startInBackground();
		System.out.println("VideoClassWarmupTest passed");
	}
}

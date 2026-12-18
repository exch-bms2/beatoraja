package bms.player.beatoraja.song;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Checks, in the background, the resources of charts registered before the
 * check existed. Works in small batches and waits while {@code paused} is true
 * (during play or a song database update), so an existing library is filled in
 * without making one update or one screen slow.
 */
public final class ResourceBackfill extends Thread {

	private static final int BATCH_SIZE = 20;
	private static final long PAUSE_MILLIS = 1000;

	private final SongDatabaseAccessor database;
	private final BooleanSupplier paused;
	private final Consumer<String> notifier;
	private volatile boolean stopped;
	private volatile Progress progress;

	/** Charts checked so far, out of those unchecked when the work started. */
	public record Progress(int processed, int total) {
	}

	/**
	 * @param notifier receives a short user-facing summary when work was done; may be null
	 */
	public ResourceBackfill(SongDatabaseAccessor database, BooleanSupplier paused, Consumer<String> notifier) {
		super("resource-backfill");
		this.database = database;
		this.paused = paused;
		this.notifier = notifier;
		setDaemon(true);
		setPriority(Thread.MIN_PRIORITY);
	}

	public void shutdown() {
		stopped = true;
		interrupt();
	}

	/** Null until there is something to check, and once the work has ended. */
	public Progress progress() {
		return isAlive() ? progress : null;
	}

	@Override
	public void run() {
		final long start = System.currentTimeMillis();
		int total = 0;
		int unchecked = -1;
		try {
			while (!stopped) {
				while (paused.getAsBoolean()) {
					if (stopped) {
						return;
					}
					sleep(PAUSE_MILLIS);
				}
				if (unchecked < 0) {
					unchecked = database.countUncheckedResourceSongs();
					if (unchecked > 0) {
						progress = new Progress(0, unchecked);
						Logger.getGlobal().info("リソースチェック(既存譜面)開始 : 未チェック " + unchecked + " 件");
					}
				}
				final int done = database.checkUncheckedResources(BATCH_SIZE, () -> !stopped && paused.getAsBoolean());
				if (done == 0) {
					break;
				}
				total += done;
				// A song update may have added charts since the count.
				progress = new Progress(total, Math.max(total, unchecked));
				if (total % 1000 < BATCH_SIZE) {
					Logger.getGlobal().info("リソースチェック(既存譜面) : " + total + " 件完了");
				}
				// Leave the CPU to rendering between batches.
				sleep(10);
			}
		} catch (InterruptedException e) {
			return;
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("リソースチェック(既存譜面)中の例外 : " + e.getMessage());
			return;
		}
		if (total > 0 && !stopped) {
			final int missing = database.countMissingResourceSongs();
			Logger.getGlobal().info("リソースチェック(既存譜面)完了 : " + total + " 件 / "
					+ (System.currentTimeMillis() - start) + " ms / リソース不足の譜面 " + missing + " 件");
			if (notifier != null) {
				notifier.accept("リソースチェック完了 : " + total + " 譜面 (不足 " + missing + ")");
			}
		}
	}
}

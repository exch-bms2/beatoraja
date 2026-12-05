package bms.player.beatoraja.preview;

import java.util.function.LongSupplier;

/**
 * プレビューの時計(ナノ秒)。一時停止すると止まり、シークすると進む。プレビューのタイマーはこの時計で動く。
 */
final class PreviewClock {

	private final LongSupplier source;
	/** 元の時計に足す値 */
	private long offset;
	/** 一時停止した時の元の時計の値。動いているときは -1 */
	private long pausedAt = -1;

	PreviewClock(LongSupplier source) {
		this.source = source;
	}

	long now() {
		return (pausedAt >= 0 ? pausedAt : source.getAsLong()) + offset;
	}

	boolean isPaused() {
		return pausedAt >= 0;
	}

	void setPaused(boolean paused) {
		if (paused && pausedAt < 0) {
			pausedAt = source.getAsLong();
		} else if (!paused && pausedAt >= 0) {
			offset -= source.getAsLong() - pausedAt;
			pausedAt = -1;
		}
	}

	/** 時計を進める(一時停止中でも進む) */
	void skip(long nanos) {
		offset += nanos;
	}
}

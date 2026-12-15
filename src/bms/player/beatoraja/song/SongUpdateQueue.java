package bms.player.beatoraja.song;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 楽曲データベースの更新を、裏で1件ずつ順に行う。更新中の依頼は取り消さずに待たせる。
 *
 * Runs song database updates one at a time in the background. Requests made during an update wait for their turn.
 */
public final class SongUpdateQueue {

	/** 更新1件の実行。完了したら true。 / Runs one update; true when completed. */
	@FunctionalInterface
	public interface Updater {
		boolean update(SongUpdateTask task) throws Exception;
	}

	private record Entry(SongUpdateTask task, Updater updater) {
	}

	private final BiConsumer<SongUpdateTask, Boolean> finished;
	private final ArrayDeque<Entry> waiting = new ArrayDeque<>();
	private SongUpdateTask current;
	private Thread worker;

	/** @param finished 1件終わるたびに更新スレッドで呼ぶ。引数は依頼と、完了したかどうか / called on the worker after each update */
	public SongUpdateQueue(BiConsumer<SongUpdateTask, Boolean> finished) {
		this.finished = finished;
	}

	/** @return 同じ内容の依頼が既に待っていて、何もしなかったら false / false when an equal request was already waiting */
	public synchronized boolean request(SongUpdateTask task, Updater updater) {
		for (Entry entry : waiting) {
			if (Objects.equals(entry.task.path(), task.path()) && entry.task.isRebuild() == task.isRebuild()) {
				return false;
			}
		}
		waiting.add(new Entry(task, updater));
		if (worker == null) {
			worker = new Thread(this::run, "song database update");
			worker.setDaemon(true);
			worker.setPriority(Thread.MIN_PRIORITY);
			worker.start();
		}
		return true;
	}

	/** 実行中の更新。なければ null。 / The running update, or null. */
	public synchronized SongUpdateTask current() {
		return current;
	}

	public synchronized boolean isBusy() {
		return worker != null;
	}

	/** 実行中の更新を中断し、待っている依頼を捨てる。 / Cancels the running update and drops waiting ones.
	 * @return 終わっていない更新 / the updates that were not finished */
	public synchronized List<SongUpdateTask> cancelAll() {
		final List<SongUpdateTask> unfinished = new ArrayList<>();
		if (current != null) {
			current.cancel();
			unfinished.add(current);
		}
		waiting.forEach(entry -> unfinished.add(entry.task));
		waiting.clear();
		return unfinished;
	}

	/** @return 時間内にすべて終わったら true / true when idle within the time */
	public synchronized boolean awaitIdle(long millis) throws InterruptedException {
		final long end = System.nanoTime() + millis * 1_000_000;
		while (worker != null) {
			final long rest = (end - System.nanoTime()) / 1_000_000;
			if (rest <= 0) {
				return false;
			}
			wait(rest);
		}
		return true;
	}

	private void run() {
		while (true) {
			final Entry entry;
			synchronized (this) {
				entry = waiting.poll();
				current = entry != null ? entry.task : null;
				if (entry == null) {
					worker = null;
					notifyAll();
					return;
				}
			}
			boolean completed = false;
			try {
				completed = entry.updater.update(entry.task);
			} catch (Throwable e) {
				Logger.getGlobal().log(Level.SEVERE, "song.db更新中の予期しない例外", e);
			}
			try {
				finished.accept(entry.task, completed);
			} catch (RuntimeException e) {
				Logger.getGlobal().log(Level.WARNING, "song.db更新後の処理の例外", e);
			}
		}
	}
}

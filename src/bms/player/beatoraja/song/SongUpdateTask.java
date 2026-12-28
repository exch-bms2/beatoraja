package bms.player.beatoraja.song;

import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * 楽曲データベース更新1回分の依頼内容、進捗、中断、書き込みの保留を受け渡す。更新スレッドと画面側のスレッドから使う。
 *
 * One song database update: what to update, its progress, cancellation, and when writes must be held back.
 * Shared between the updating thread and the thread showing progress.
 */
public final class SongUpdateTask {

	/** 全更新ではなく、追加・変更・削除分だけの更新。 / Update only added, changed and removed charts. */
	public static final long DIFFERENTIAL = 0;

	public enum Phase {
		/** 開始前 / not started */
		QUEUED,
		/** フォルダを探索中 / looking for charts; the total is not known yet */
		SCANNING,
		/** 譜面を確認、解析中 / comparing and decoding charts */
		UPDATING,
		/** プレイ終了待ち / waiting until writes are allowed again */
		WAITING,
		/** 不要な行の削除など / final clean-up */
		FINISHING,
		/** 終了(中断、失敗を含む) / ended, also by cancellation or failure */
		ENDED
	}

	/**
	 * @param found     探索で見つかった譜面数 / charts found so far
	 * @param total     確認する譜面数。探索が終わるまでは 0 / charts to check; 0 until the scan ends
	 * @param processed 確認済みの譜面数 / charts checked
	 * @param updated   追加、更新した譜面数 / charts added or rewritten
	 */
	public record Progress(Phase phase, int found, int total, int processed, int updated) {

		/** 0～1。まだ分からない間は負の値。 / 0 to 1, or negative while unknown. */
		public double ratio() {
			if (phase == Phase.ENDED || phase == Phase.FINISHING) {
				return 1;
			}
			return total > 0 ? Math.min(1.0, (double) processed / total) : -1;
		}
	}

	private static final long POLL_MILLIS = 100;

	private final String path;
	private final String[] bmsroot;
	private final long rebuildTime;
	private final BooleanSupplier writeHeld;
	private final boolean listsUnchangedFolders;

	private volatile boolean cancelled;
	private volatile Phase phase = Phase.QUEUED;
	// 更新スレッドだけが書く。 / Written by the updating thread only.
	private volatile int found;
	private volatile int total;
	private volatile int processed;
	private volatile int updated;

	/**
	 * @param path        更新するフォルダ。全ルートなら null / folder to update, or null for every root
	 * @param bmsroot     楽曲ルートフォルダ / song roots
	 * @param rebuildTime {@link #DIFFERENTIAL}、または全更新を始めた時刻(秒)。中断した全更新に同じ値を渡すと、
	 *                    登録し直した譜面を飛ばして続きから行う。 / {@link #DIFFERENTIAL}, or the time in seconds a rebuild
	 *                    began; passing the same value again resumes an interrupted rebuild.
	 * @param writeHeld   true の間はデータベースに書き込まない(プレイ中など) / no database writes while true, e.g. during play
	 */
	public SongUpdateTask(String path, String[] bmsroot, long rebuildTime, BooleanSupplier writeHeld) {
		this(path, bmsroot, rebuildTime, writeHeld, false);
	}

	/**
	 * @param listsUnchangedFolders 差分更新でも、更新日時の変わっていないフォルダの中まで調べる。日時が正しく変わらないドライブ用
	 *                              / list folders whose modification time did not change too, for drives that do not keep it
	 */
	public SongUpdateTask(String path, String[] bmsroot, long rebuildTime, BooleanSupplier writeHeld,
			boolean listsUnchangedFolders) {
		this.path = path;
		this.bmsroot = bmsroot != null ? bmsroot.clone() : new String[0];
		this.rebuildTime = rebuildTime;
		this.writeHeld = Objects.requireNonNull(writeHeld);
		this.listsUnchangedFolders = listsUnchangedFolders;
	}

	/** 今から始める全更新の {@code rebuildTime}。 / {@code rebuildTime} for a rebuild starting now. */
	public static long newRebuildTime() {
		return System.currentTimeMillis() / 1000;
	}

	public String path() {
		return path;
	}

	String[] bmsroot() {
		return bmsroot;
	}

	public boolean isRebuild() {
		return rebuildTime != DIFFERENTIAL;
	}

	public long rebuildTime() {
		return rebuildTime;
	}

	boolean listsUnchangedFolders() {
		return listsUnchangedFolders;
	}

	public Progress progress() {
		return new Progress(phase, found, total, processed, updated);
	}

	/** 区切りのよいところで更新を終える。確定済みの分は残る。 / Stops soon; charts already committed are kept. */
	public void cancel() {
		cancelled = true;
	}

	public boolean isCancelled() {
		return cancelled;
	}

	boolean isWriteHeld() {
		return writeHeld.getAsBoolean();
	}

	void checkCancelled() {
		if (cancelled) {
			throw new CancellationException("song update cancelled");
		}
	}

	/** 書き込めるようになるまで待つ。 / Blocks until writes are allowed. */
	void awaitWritable() {
		checkCancelled();
		if (!isWriteHeld()) {
			return;
		}
		final Phase resumed = phase;
		phase = Phase.WAITING;
		try {
			while (isWriteHeld()) {
				Thread.sleep(POLL_MILLIS);
				checkCancelled();
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			cancel();
			checkCancelled();
		} finally {
			phase = resumed;
		}
	}

	void phase(Phase phase) {
		this.phase = phase;
	}

	void addFound(int count) {
		found += count;
	}

	void total(int total) {
		this.total = total;
	}

	void addProcessed(int count) {
		processed += count;
	}

	void addUpdated(int count) {
		updated += count;
	}
}

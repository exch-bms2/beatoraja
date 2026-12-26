package bms.player.beatoraja.result;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.logging.Logger;

import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.ir.*;

/**
 * リザルト画面からIRへの送信。失敗したスコアは残しておき、次のリザルトで送り直す。
 * 送信中に画面を閉じてもよい。送信は続き、閉じた画面には何も反映しない。
 *
 * Sends scores to IR from a result screen. Failed scores stay queued and are sent again at the next result.
 * The screen may be closed while sending: sending goes on, but no longer touches the screen.
 */
final class IRScoreSender {

	private static final int MAX_REASON_LENGTH = 80;

	private final TimerManager timer;

	/** 今回の結果のスコア / the scores of this result */
	private final List<Submission> added = new ArrayList<>();
	/** 送れずに残っているスコア。送信中のものは含まない。 / Scores to send again, without those being sent now. */
	private final Queue<Submission> retries = new ConcurrentLinkedQueue<>();
	/** 終わっていない送信 / passes that are still sending */
	private final Set<Pass> sending = ConcurrentHashMap.newKeySet();
	/** 開いている画面の送信。閉じたら null / the pass of the open screen, or null once it is closed */
	private Pass open;

	/**
	 * 1回のリザルトで送るスコア / what one result sends
	 *
	 * @param shown スキンに成否を知らせるスコア。今回の結果のうち最初に加えたもの、つまり主 IR へのもの。今回送らないなら null。
	 *              / the score whose outcome the skin shows: the first one of this result, which goes to the primary IR
	 */
	private record Pass(Submission shown, List<Submission> submissions, CountDownLatch sent) {
		@Override public boolean equals(Object other) { return this == other; }
		@Override public int hashCode() { return System.identityHashCode(this); }
	}

	IRScoreSender(TimerManager timer) {
		this.timer = timer;
	}

	/** 今回の結果を加える。主 IR のものから順に加える。 / Adds a score of this result, the primary IR first. */
	void add(Submission submission) {
		added.add(submission);
	}

	/**
	 * 溜まっているスコアを別のスレッドで送り、1つでも送ったら順位を取り直す。
	 * Sends the queued scores on another thread, then reads the ranking again if anything was sent.
	 *
	 * @param retryLimit 送り直す回数の上限 / how often a failed score is sent again
	 * @param ranking    順位の取得 / requests the ranking
	 * @param received   取得した順位を受け取る。画面を閉じた後でも呼ぶ / receives the ranking, even after the screen was closed
	 * @param ranked     順位を画面に反映する。画面を閉じた後は呼ばない / shows the ranking; not called once the screen is closed
	 * @param failed     スキンに出ない失敗(主 IR 以外、送り直し、画面を閉じた後)の説明を受け取る / receives failures the skin does not show
	 * @param finished   失敗しても必ず最後に呼ぶ。画面を閉じた後は呼ばない
	 *                   / called at the end, even after a failure; not called once the screen is closed
	 */
	void start(IntSupplier retryLimit, Supplier<IRResponse<IRScoreData[]>> ranking, Consumer<IRScoreData[]> received,
			Runnable ranked, Consumer<String> failed, Runnable finished) {
		final Submission shown = added.isEmpty() ? null : added.get(0);
		// 今回のスコアを先に送る。 / This result goes first.
		final List<Submission> submissions = new ArrayList<>(added);
		added.clear();
		for (Submission retry; (retry = retries.poll()) != null;) submissions.add(retry);

		final Pass pass = new Pass(shown, submissions, new CountDownLatch(1));
		sending.add(pass);
		synchronized (this) {
			open = pass;
		}
		new Thread(() -> {
			try {
				try {
					sendAll(pass, retryLimit, failed);
				} finally {
					sending.remove(pass);
					pass.sent.countDown();
				}
				if (!submissions.isEmpty()) {
					loadRanking(ranking, scores -> {
						received.accept(scores);
						ifOpen(pass, ranked);
					});
				}
			} finally {
				ifOpen(pass, finished);
			}
		}).start();
	}

	/** 画面を閉じた。以降は画面に反映しない。 / The screen was closed: nothing is shown on it from now on. */
	synchronized void close() {
		open = null;
	}

	/** タイマーは全画面で共有しているので、閉じた後に動かすと別の画面に出る。 / Timers are shared by all screens. */
	private synchronized boolean ifOpen(Pass pass, Runnable action) {
		if (open != pass) return false;
		action.run();
		return true;
	}

	/**
	 * 送信中のスコアを待つ。ゲームの終了時に、送りかけのスコアを失わないためのもの。
	 * Waits for scores being sent, so that leaving the game does not lose them.
	 */
	void awaitSent(long timeoutMillis) {
		final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
		try {
			for (Pass pass : sending) {
				if (!pass.sent.await(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
					Logger.getGlobal().warning("IRへのスコア送信が終わらないまま終了します");
					return;
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private void sendAll(Pass pass, IntSupplier retryLimit, Consumer<String> failed) {
		final Submission shown = pass.shown;
		final Map<String, String> failures = new LinkedHashMap<>();
		// 今回つながらなかった IR。残りのスコアでも同じだけ待つことになるので、次のリザルトまで送らない。 / Each further score would wait just as long.
		final Set<IRConnection> unreachable = new HashSet<>();

		if (shown != null) {
			ifOpen(pass, () -> timer.switchTimer(TIMER_IR_CONNECT_BEGIN, true));
		}
		boolean succeed = false;
		for (Submission submission : pass.submissions) {
			if (unreachable.contains(submission.ir)) {
				retries.add(submission);
				continue;
			}
			boolean accepted = false;
			try {
				accepted = submission.send();
				if (submission.unreachable) unreachable.add(submission.ir);
				if (submission.retry >= 0 && submission.retry <= retryLimit.getAsInt()) {
					retries.add(submission);
				}
			} catch (Exception | LinkageError e) {
				Logger.getGlobal().warning("IR送信時の例外:" + e.getMessage());
				e.printStackTrace();
				// 送り直さない / not sent again
				submission.failure = e.toString();
			}
			if (submission == shown) {
				succeed = accepted;
			} else if (!accepted) {
				failures.put(submission.irName, submission.failure);
			}
		}

		if (shown != null) {
			final int result = succeed ? TIMER_IR_CONNECT_SUCCESS : TIMER_IR_CONNECT_FAIL;
			if (!ifOpen(pass, () -> timer.switchTimer(result, true)) && !succeed) {
				failures.put(shown.irName, shown.failure);
			}
		}
		failures.forEach((ir, reason) -> failed.accept(describe(ir, reason)));
	}

	/** IR から届いた文なので、1行にして長さを抑える。 / The reason comes from the IR: one line, limited length. */
	private static String describe(String ir, String reason) {
		String line = reason != null ? reason.replaceAll("\\s+", " ").trim() : "";
		if (line.length() > MAX_REASON_LENGTH) line = line.substring(0, MAX_REASON_LENGTH) + "...";
		return "IRスコア送信失敗 (" + ir + ")" + (line.isEmpty() ? "" : " : " + line);
	}

	private static void loadRanking(Supplier<IRResponse<IRScoreData[]>> ranking, Consumer<IRScoreData[]> received) {
		try {
			IRResponse<IRScoreData[]> response = ranking.get();
			if (response.isSucceeded()) {
				received.accept(response.getData());
				Logger.getGlobal().info("IRからのスコア取得成功 : " + response.getMessage());
			} else {
				Logger.getGlobal().warning("IRからのスコア取得失敗 : " + response.getMessage());
			}
		} catch (Exception | LinkageError e) {
			Logger.getGlobal().warning("IRからのスコア取得時例外:" + e.getMessage());
			e.printStackTrace();
		}
	}

	/** 1つのIRへ送るスコア1件 / one score for one IR */
	static final class Submission {

		private static final int SENT = -255;
		/** 届いたか分からない。二重に登録しないよう、送り直さない。 / It may have arrived; sending again could register it twice. */
		private static final int UNKNOWN = -1;

		private final String irName;
		private final IRConnection ir;
		private final Supplier<String> title;
		private final Supplier<IRResponse<Object>> request;
		/** 失敗した回数。負の値なら、もう送らない。 / Failures so far; negative means it is not sent again. */
		int retry = 0;
		/** 最後に失敗した理由 / why the last attempt failed */
		private volatile String failure;
		/** 最後の送信で IR につながらなかったか / whether the last attempt could not reach the IR */
		private volatile boolean unreachable;

		private Submission(String irName, IRConnection ir, Supplier<String> title, Supplier<IRResponse<Object>> request) {
			this.irName = irName;
			this.ir = ir;
			this.title = title;
			this.request = request;
		}

		static Submission ofChart(String irName, IRConnection ir, IRChartData chart, ScoreData score) {
			final IRScoreData data = new IRScoreData(score);
			return new Submission(irName, ir, () -> chart.title, () -> ir.sendPlayData(chart, data));
		}

		static Submission ofCourse(String irName, IRConnection ir, CourseData course, int lnmode, ScoreData score) {
			final IRScoreData data = new IRScoreData(score);
			return new Submission(irName, ir, course::getName,
					() -> ir.sendCoursePlayData(new IRCourseData(course, lnmode), data));
		}

		/** @return 送信できたか / whether the score was accepted */
		synchronized boolean send() {
			if (retry < 0) return retry == SENT;
			Logger.getGlobal().info("IRへスコア送信中 : " + title.get());
			IRResponse<Object> response = request.get();
			unreachable = IRSubmissionResponse.isUnreachable(response);
			if (response.isSucceeded()) {
				Logger.getGlobal().info("IRスコア送信完了 : " + title.get());
				retry = SENT;
				return true;
			}
			Logger.getGlobal().warning("IRスコア送信失敗 : " + response.getMessage());
			failure = response.getMessage();
			retry = IRSubmissionResponse.isOutcomeUnknown(response) ? UNKNOWN : retry + 1;
			if (retry == UNKNOWN) Logger.getGlobal().warning("IR送信結果が不明なため自動再送を中止します");
			return false;
		}
	}
}

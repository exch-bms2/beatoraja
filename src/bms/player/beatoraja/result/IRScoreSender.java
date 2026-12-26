package bms.player.beatoraja.result;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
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
 *
 * Sends scores to IR from a result screen. Failed scores stay queued and are sent again at the next result.
 */
final class IRScoreSender {

	private static final int MAX_REASON_LENGTH = 80;

	private final TimerManager timer;

	/** 前の結果の送信が終わる前に次の結果が加わることがある。 / The next result may be added while the previous one is still being sent. */
	private final List<Submission> queue = new CopyOnWriteArrayList<>();
	/**
	 * スキンに成否を知らせるスコア。今回の結果のうち最初に加えたもの、つまり主 IR へのもの。今回送らないなら null。
	 * The score whose outcome the skin shows: the first one added for this result, which goes to the primary IR.
	 */
	private Submission shown;

	IRScoreSender(TimerManager timer) {
		this.timer = timer;
	}

	/** 今回の結果を加える。主 IR のものから順に加える。 / Adds a score of this result, the primary IR first. */
	void add(Submission submission) {
		if (shown == null) shown = submission;
		queue.add(submission);
	}

	/**
	 * 溜まっているスコアを別のスレッドで送り、1つでも送ったら順位を取り直す。
	 * Sends the queued scores on another thread, then reads the ranking again if anything was sent.
	 *
	 * @param retryLimit 送り直す回数の上限 / how often a failed score is sent again
	 * @param ranking    順位の取得 / requests the ranking
	 * @param received   取得した順位を受け取る / receives the ranking
	 * @param failed     スキンに出ない失敗(主 IR 以外、送り直し)の説明を受け取る / receives failures the skin does not show
	 * @param finished   失敗しても必ず最後に呼ぶ / always called at the end, even after a failure
	 */
	void start(IntSupplier retryLimit, Supplier<IRResponse<IRScoreData[]>> ranking, Consumer<IRScoreData[]> received,
			Consumer<String> failed, Runnable finished) {
		final Submission shown = this.shown;
		this.shown = null;
		new Thread(() -> {
			try {
				if (sendAll(shown, retryLimit, failed)) {
					loadRanking(ranking, received);
				}
			} finally {
				finished.run();
			}
		}).start();
	}

	/** @return 送るものがあったか / whether there was anything to send */
	private boolean sendAll(Submission shown, IntSupplier retryLimit, Consumer<String> failed) {
		boolean sent = false;
		List<Submission> done = new ArrayList<>();
		Map<String, String> failures = new LinkedHashMap<>();

		if (shown != null) {
			timer.switchTimer(TIMER_IR_CONNECT_BEGIN, true);
		}
		boolean succeed = false;
		for (Submission submission : queue) {
			sent = true;
			boolean accepted = false;
			try {
				accepted = submission.send();
				if (submission.retry < 0 || submission.retry > retryLimit.getAsInt()) {
					done.add(submission);
				}
			} catch (Exception | LinkageError e) {
				Logger.getGlobal().warning("IR送信時の例外:" + e.getMessage());
				e.printStackTrace();
				submission.failure = e.toString();
				// remove from queue
				done.add(submission);
			}
			if (submission == shown) {
				succeed = accepted;
			} else if (!accepted) {
				failures.put(submission.irName, submission.failure);
			}
		}
		queue.removeAll(done);

		if (shown != null) {
			timer.switchTimer(succeed ? TIMER_IR_CONNECT_SUCCESS : TIMER_IR_CONNECT_FAIL, true);
		}
		failures.forEach((ir, reason) -> failed.accept(describe(ir, reason)));
		return sent;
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
		private final Supplier<String> title;
		private final Supplier<IRResponse<Object>> request;
		/** 失敗した回数。負の値なら、もう送らない。 / Failures so far; negative means it is not sent again. */
		int retry = 0;
		/** 最後に失敗した理由 / why the last attempt failed */
		private volatile String failure;

		private Submission(String irName, Supplier<String> title, Supplier<IRResponse<Object>> request) {
			this.irName = irName;
			this.title = title;
			this.request = request;
		}

		static Submission ofChart(String irName, IRConnection ir, IRChartData chart, ScoreData score) {
			return new Submission(irName, () -> chart.title, () -> ir.sendPlayData(chart, new IRScoreData(score)));
		}

		static Submission ofCourse(String irName, IRConnection ir, CourseData course, int lnmode, ScoreData score) {
			return new Submission(irName, course::getName,
					() -> ir.sendCoursePlayData(new IRCourseData(course, lnmode), new IRScoreData(score)));
		}

		/** @return 送信できたか / whether the score was accepted */
		synchronized boolean send() {
			if (retry < 0) return retry == SENT;
			Logger.getGlobal().info("IRへスコア送信中 : " + title.get());
			IRResponse<Object> response = request.get();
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

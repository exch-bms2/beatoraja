package bms.player.beatoraja.play.keylog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ScoreDatabaseAccessor.KeyPressCount;

/**
 * 打鍵数の累計と今日の分。保存済みの値に、このプレイで打鍵ログが数えた押下を足して返す。
 * プレイの終わりに、まだ保存していない押下をスコアデータベースへ加える。
 * 実際に手で入力したプレイ(PLAY と PRACTICE)だけを数え、オートプレイとリプレイは数えない。
 *
 * Total and today's key presses. Returns the saved counts plus the presses the key press log has
 * counted in this play, and at the end of a play adds the presses not yet saved to the score
 * database. Only plays the player inputs by hand (PLAY and PRACTICE) count; autoplay and replays do not.
 */
public final class KeyPressStats {

	private final Map<Long, Long> savedTotal = new HashMap<>();
	private final Map<Long, Long> savedToday = new HashMap<>();
	private PlayDataAccessor data;
	private boolean counting;

	// 打鍵ログのレーン構成ごとに、保存済みの押下数を覚える / presses already saved, per lane of the log's current layout
	private KeyPressLog trackedLog;
	private int trackedEpoch = Integer.MIN_VALUE;
	private long[] savedFromLog = new long[0];
	private long[] laneKeys = new long[0];

	private static long key(int side, int offset) {
		return ((long) side << 32) | (offset & 0xffffffffL);
	}

	/**
	 * 保存済みの打鍵数を読む。プレイ開始前に描画スレッドから呼ぶ。
	 * Reads the saved counts. Call it from the render thread before the play starts.
	 *
	 * @param data スコアデータの読み書き先。null なら保存しない / where scores are kept; null saves nothing
	 * @param counting このプレイの押下を数えるか / whether this play's presses count
	 */
	public void load(PlayDataAccessor data, boolean counting) {
		this.data = data;
		this.counting = counting;
		savedTotal.clear();
		savedToday.clear();
		if (data == null) {
			return;
		}
		for (KeyPressCount c : data.readKeyPressCounts(false)) {
			savedTotal.merge(key(c.side(), c.offset()), c.count(), Long::sum);
		}
		for (KeyPressCount c : data.readKeyPressCounts(true)) {
			savedToday.merge(key(c.side(), c.offset()), c.count(), Long::sum);
		}
	}

	public boolean isCounting() {
		return counting;
	}

	/**
	 * レーンの打鍵数。保存済みの値に、このプレイでまだ保存していない押下を足す。
	 * Presses on a lane: the saved count plus this play's presses not saved yet.
	 *
	 * @param today 今日の分だけ(0時区切り) / today only (midnight boundary)
	 */
	public long getCount(KeyPressLog log, int side, int offset, boolean today) {
		track(log);
		long count = (today ? savedToday : savedTotal).getOrDefault(key(side, offset), 0L);
		if (counting && log != null) {
			final int lane = log.findLane(side, offset);
			if (lane >= 0) {
				count += log.getPressCount(lane) - savedFromLog[lane];
			}
		}
		return count;
	}

	/**
	 * まだ保存していない押下をスコアデータベースへ加える。判定スレッドを止めた後に描画スレッドから呼ぶ。
	 * 何度呼んでも、同じ押下を二度加えることはない。
	 *
	 * Adds the presses not saved yet to the score database. Call it from the render thread after the
	 * judge thread stops. Calling it again never adds the same presses twice.
	 */
	public void save(KeyPressLog log, long playTimerMicro) {
		if (!counting || log == null) {
			return;
		}
		log.drain(playTimerMicro);
		track(log);
		final List<KeyPressCount> counts = new ArrayList<>();
		for (int lane = 0; lane < savedFromLog.length; lane++) {
			final long delta = log.getPressCount(lane) - savedFromLog[lane];
			if (delta <= 0) {
				continue;
			}
			final int side = log.getLanePlayer(lane);
			final int offset = log.getLaneOffset(lane);
			counts.add(new KeyPressCount(side, offset, delta));
			savedTotal.merge(laneKeys[lane], delta, Long::sum);
			savedToday.merge(laneKeys[lane], delta, Long::sum);
			savedFromLog[lane] += delta;
		}
		if (data != null && !counts.isEmpty()) {
			data.addKeyPressCounts(counts);
		}
	}

	/**
	 * 打鍵ログの記録が空になったら(世代が変わったら)、保存済みの押下数を数え直す。
	 * When the log is cleared (its epoch moves), the saved-from-log counts start over too.
	 */
	private void track(KeyPressLog log) {
		if (log == null || (log == trackedLog && log.getEpoch() == trackedEpoch)) {
			return;
		}
		trackedLog = log;
		trackedEpoch = log.getEpoch();
		savedFromLog = new long[log.getLaneCount()];
		laneKeys = new long[log.getLaneCount()];
		for (int lane = 0; lane < laneKeys.length; lane++) {
			laneKeys[lane] = key(log.getLanePlayer(lane), log.getLaneOffset(lane));
		}
	}
}

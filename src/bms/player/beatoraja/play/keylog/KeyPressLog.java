package bms.player.beatoraja.play.keylog;

import java.util.Arrays;

/**
 * レーンごとの打鍵ログ。判定スレッドが入力イベントの時刻のまま記録し、描画スレッドが1フレームに1回
 * {@link #drain(long)} で取り込んで、スキン向けの表示状態(レーン毎のリングバッファ)に反映する。
 * 表示状態は描画スレッドだけが読み書きするので、同じフレームの描画中はすべての読み出しが一貫する。
 *
 * Per-lane key press log. The judge thread records presses with their input event times, and the
 * render thread takes them in once per frame with {@link #drain(long)}, applying them to the
 * skin-facing state (a ring buffer per lane). Only the render thread touches that state, so every
 * read during one frame's drawing sees the same values.
 */
public final class KeyPressLog {

	/** スロット数(レーン毎に保持する直近の押下数) / Recent presses kept per lane */
	public static final int SLOTS = 16;
	/** 判定なし(空打ち、LN始点など) / No judgement (empty press, LN start, ...) */
	public static final int JUDGE_NONE = -1;

	/** 集計の種類: 押下数 / Count kind: presses */
	public static final int COUNT_PRESS = 0;
	/** 集計の種類: 判定の付かなかった押下 / Count kind: presses without a judgement */
	public static final int COUNT_EMPTY = 1;
	/** 集計の種類: 判定 j の押下は COUNT_JUDGE + j (0:PG ... 5:空POOR) / Count kind: presses judged j are COUNT_JUDGE + j */
	public static final int COUNT_JUDGE = 2;
	/** 集計の種類: PG以外でずれが正(FAST)の押下 / Count kind: non-PG presses with a positive offset (FAST) */
	public static final int COUNT_FAST = 8;
	/** 集計の種類: PG以外でずれが0以下(SLOW)の押下 / Count kind: non-PG presses with an offset of zero or less (SLOW) */
	public static final int COUNT_SLOW = 9;
	/** 集計の種類の数 / Number of count kinds */
	public static final int COUNT_KINDS = 10;
	/** 押下時刻の履歴の容量(秒間打鍵数に使う) / Capacity of the press time history used for hits per window */
	public static final int HISTORY = 4096;

	private static final long OFF = Long.MIN_VALUE;
	private static final int EVENT_CAPACITY = 1024;
	private static final int EVENT_MASK = EVENT_CAPACITY - 1;
	private static final int PRESS = 0;
	private static final int RELEASE = 1;
	private static final int JUDGE = 2;

	// ---- 判定スレッド -> 描画スレッドのイベントキュー(単一書き手・単一読み手) ----
	// ---- Event queue from the judge thread to the render thread (single writer, single reader) ----
	private final int[] eventKind = new int[EVENT_CAPACITY];
	private final int[] eventLane = new int[EVENT_CAPACITY];
	private final long[] eventTime = new long[EVENT_CAPACITY];
	private final int[] eventJudge = new int[EVENT_CAPACITY];
	private final long[] eventFast = new long[EVENT_CAPACITY];
	private volatile long writeSeq;
	private volatile long readSeq;
	private volatile long droppedEvents;

	// 判定スレッド側の状態 / Judge-thread state
	private int[] lastPressKey = new int[0];

	// ---- 描画スレッド側の表示状態 / Render-thread state ----
	private int laneCount;
	private int[] lanePlayer = new int[0];
	private int[] laneOffset = new int[0];
	private long[][] pressTime = new long[0][];
	private long[][] releaseTime = new long[0][];
	private int[][] judge = new int[0][];
	private long[][] fast = new long[0][];
	private long[] pressCount = new long[0];
	private long[] lastInterval = new long[0];
	private long[][] slotInterval = new long[0][];
	private long[][] counts = new long[0][];
	private final long[] history = new long[HISTORY];
	private final int[] historyLane = new int[HISTORY];
	private long totalPressCount;
	private long changeCount;
	private int layoutVersion;
	private int epoch;

	/**
	 * レーン構成を設定し、記録を空にする。判定スレッドが止まっている間に描画スレッドから呼ぶ
	 * ({@link AbstractJudgeManager#init} から)。
	 *
	 * Sets the lane layout and clears the log. Call it from the render thread while the judge
	 * thread is stopped (from {@link AbstractJudgeManager#init}).
	 *
	 * @param players レーン毎のプレイヤー(1P/2P側) / Player side of each lane
	 * @param offsets レーン毎のスキンオフセット(KEYONタイマーと同じ番号) / Skin offset of each lane, as the KEYON timers number it
	 */
	public void configure(int[] players, int[] offsets) {
		if (players.length != offsets.length) {
			throw new IllegalArgumentException("players and offsets differ in length");
		}
		laneCount = players.length;
		lanePlayer = players.clone();
		laneOffset = offsets.clone();
		pressTime = new long[laneCount][SLOTS];
		releaseTime = new long[laneCount][SLOTS];
		judge = new int[laneCount][SLOTS];
		fast = new long[laneCount][SLOTS];
		pressCount = new long[laneCount];
		lastInterval = new long[laneCount];
		slotInterval = new long[laneCount][SLOTS];
		counts = new long[laneCount][COUNT_KINDS];
		lastPressKey = new int[laneCount];
		layoutVersion++;
		clearState();
	}

	/**
	 * レーン構成の版。{@link #configure} のたびに増える。{@link #findLane} の結果をキャッシュする側が、
	 * 作り直しの要否を判断するのに使う。
	 *
	 * Version of the lane layout, bumped by every {@link #configure}. Callers that cache
	 * {@link #findLane} results use it to tell when to look the lane up again.
	 */
	public int getLayoutVersion() {
		return layoutVersion;
	}

	/**
	 * 記録を空にする(レーン構成は保つ)。 Clears the log and keeps the lane layout.
	 */
	public void reset() {
		clearState();
	}

	private void clearState() {
		for (int lane = 0; lane < laneCount; lane++) {
			Arrays.fill(pressTime[lane], OFF);
			Arrays.fill(releaseTime[lane], OFF);
			Arrays.fill(judge[lane], JUDGE_NONE);
			Arrays.fill(fast[lane], 0);
			Arrays.fill(slotInterval[lane], OFF);
			Arrays.fill(counts[lane], 0);
		}
		Arrays.fill(pressCount, 0);
		Arrays.fill(lastInterval, OFF);
		Arrays.fill(lastPressKey, -1);
		totalPressCount = 0;
		changeCount++;
		epoch++;
		readSeq = writeSeq;
		droppedEvents = 0;
	}

	// ---------------------------------------------------------------------
	// 判定スレッドから呼ぶ / Called from the judge thread
	// ---------------------------------------------------------------------

	/**
	 * 押下を記録する。 Records a press.
	 *
	 * @param lane 判定レーン番号 / Judge lane index
	 * @param key 押されたキー(離した時の対応付けに使う。オートプレイなどキーが無ければ -1) /
	 *            The pressed key, used to pair the release; -1 when there is none (autoplay)
	 * @param playMicroTime TIMER_PLAY からの押下時刻(us) / Press time from TIMER_PLAY (us)
	 * @param judgement この押下で出た判定(0:PG ... 5:空POOR)、出なければ {@link #JUDGE_NONE} /
	 *                  The judgement the press produced (0: PG ... 5: empty POOR), or {@link #JUDGE_NONE}
	 * @param fastMicro 判定のずれ(us、正ならFAST) / Timing offset of the judgement (us, positive is FAST)
	 */
	public void recordPress(int lane, int key, long playMicroTime, int judgement, long fastMicro) {
		if (lane < 0 || lane >= lastPressKey.length) {
			return;
		}
		lastPressKey[lane] = key;
		enqueue(PRESS, lane, playMicroTime, judgement, fastMicro);
	}

	/**
	 * 離したことを記録する。直前の押下と同じキーの時だけ、その押下の離し時刻になる。
	 * Records a release. It becomes the release time of the latest press only when the same key made that press.
	 */
	public void recordRelease(int lane, int key, long playMicroTime) {
		if (lane < 0 || lane >= lastPressKey.length || lastPressKey[lane] != key) {
			return;
		}
		lastPressKey[lane] = -1;
		enqueue(RELEASE, lane, playMicroTime, JUDGE_NONE, 0);
	}

	/**
	 * 押下の後で出た判定を、そのレーンの最新の押下に付ける。押下の処理中に判定しない判定方式
	 * (Angolmois など、判定エンジンが後でまとめて判定するもの)が使う。既に判定がある押下は変えない。
	 *
	 * Attaches a judgement made after the press to the lane's latest press. Rules that do not judge
	 * while handling the press (such as Angolmois, whose engine judges later in a batch) use this.
	 * A press that already has a judgement keeps it.
	 */
	public void recordDeferredJudge(int lane, int judgement, long fastMicro) {
		if (lane < 0 || lane >= lastPressKey.length) {
			return;
		}
		enqueue(JUDGE, lane, 0, judgement, fastMicro);
	}

	private void enqueue(int kind, int lane, long time, int judgement, long fastMicro) {
		final long w = writeSeq;
		if (w - readSeq >= EVENT_CAPACITY) {
			droppedEvents = droppedEvents + 1;
			return;
		}
		final int i = (int) (w & EVENT_MASK);
		eventKind[i] = kind;
		eventLane[i] = lane;
		eventTime[i] = time;
		eventJudge[i] = judgement;
		eventFast[i] = fastMicro;
		writeSeq = w + 1; // volatile 書き込みで上の配列書き込みを公開する / the volatile write publishes the slots above
	}

	// ---------------------------------------------------------------------
	// 描画スレッドから呼ぶ / Called from the render thread
	// ---------------------------------------------------------------------

	/**
	 * 溜まったイベントを表示状態へ反映する。1フレームに1回、スキンの描画前に呼ぶ。
	 * Applies the pending events to the skin-facing state. Call it once per frame, before the skin draws.
	 *
	 * @param playTimerMicro TIMER_PLAY の値(us)。押下時刻をスキンのタイマーと同じ基準に換算するのに使う /
	 *                       The TIMER_PLAY value (us), used to put press times on the skin timers' clock
	 * @return 反映したイベント数 / Number of events applied
	 */
	public int drain(long playTimerMicro) {
		final long w = writeSeq;
		long r = readSeq;
		int applied = 0;
		for (; r < w; r++) {
			final int i = (int) (r & EVENT_MASK);
			final int lane = eventLane[i];
			if (lane < 0 || lane >= laneCount) {
				continue;
			}
			final long time = playTimerMicro + eventTime[i];
			if (eventKind[i] == PRESS) {
				final long count = pressCount[lane];
				final int slot = (int) (count % SLOTS);
				final long interval = count > 0 ? time - pressTime[lane][(int) ((count - 1) % SLOTS)] : OFF;
				lastInterval[lane] = interval;
				slotInterval[lane][slot] = interval;
				pressTime[lane][slot] = time;
				releaseTime[lane][slot] = OFF;
				judge[lane][slot] = eventJudge[i];
				fast[lane][slot] = eventFast[i];
				pressCount[lane] = count + 1;
				counts[lane][COUNT_PRESS]++;
				countJudge(lane, eventJudge[i], eventFast[i], 1);
				history[(int) (totalPressCount % HISTORY)] = time;
				historyLane[(int) (totalPressCount % HISTORY)] = lane;
				totalPressCount++;
			} else if (pressCount[lane] > 0) {
				final int slot = (int) ((pressCount[lane] - 1) % SLOTS);
				if (eventKind[i] == RELEASE) {
					releaseTime[lane][slot] = time;
				} else if (judge[lane][slot] == JUDGE_NONE && eventJudge[i] != JUDGE_NONE) {
					countJudge(lane, JUDGE_NONE, 0, -1);
					judge[lane][slot] = eventJudge[i];
					fast[lane][slot] = eventFast[i];
					countJudge(lane, eventJudge[i], eventFast[i], 1);
				}
			}
			applied++;
		}
		readSeq = r;
		if (applied > 0) {
			changeCount++;
		}
		return applied;
	}

	private void countJudge(int lane, int judgement, long fastMicro, int delta) {
		final long[] c = counts[lane];
		if (judgement < 0) {
			c[COUNT_EMPTY] += delta;
			return;
		}
		c[COUNT_JUDGE + judgement] += delta;
		if (judgement > 0) {
			c[fastMicro > 0 ? COUNT_FAST : COUNT_SLOW] += delta;
		}
	}

	/**
	 * 表示状態の変更番号。押下などを反映するたび、またリセットのたびに増える。値をキャッシュする側が、
	 * 計算し直しの要否を判断するのに使う。
	 *
	 * Change number of the skin-facing state, bumped whenever a drain applies something and on every
	 * reset. Callers that cache derived values use it to tell when to recompute.
	 */
	public long getChangeCount() {
		return changeCount;
	}

	/**
	 * レーンの集計値。 A count on the lane.
	 *
	 * @param kind {@link #COUNT_PRESS}, {@link #COUNT_EMPTY}, {@link #COUNT_JUDGE} + 判定, {@link #COUNT_FAST}, {@link #COUNT_SLOW}
	 */
	public long getCount(int lane, int kind) {
		return validLane(lane) && kind >= 0 && kind < COUNT_KINDS ? counts[lane][kind] : 0;
	}

	/** スロットの押下と、その1つ前の押下との間隔(us)。無ければ Long.MIN_VALUE / Interval from the previous press to the slot's press (us), or Long.MIN_VALUE */
	public long getSlotInterval(int lane, int slot) {
		return validSlot(lane, slot) ? slotInterval[lane][slot] : OFF;
	}

	/**
	 * 通し番号 seq の押下の時刻。履歴に残っていなければ Long.MIN_VALUE。
	 * seq は 0 から {@link #getTotalPressCount()} - 1 で、直近 {@link #HISTORY} 件まで読める。
	 * Time of press number seq, or Long.MIN_VALUE once it has left the history. seq runs from 0 to
	 * {@link #getTotalPressCount()} - 1, and the last {@link #HISTORY} presses can be read.
	 */
	public long getHistoryTime(long seq) {
		return inHistory(seq) ? history[(int) (seq % HISTORY)] : OFF;
	}

	/** 通し番号 seq の押下のレーン。履歴に残っていなければ -1 / Lane of press number seq, or -1 once it has left the history */
	public int getHistoryLane(long seq) {
		return inHistory(seq) ? historyLane[(int) (seq % HISTORY)] : -1;
	}

	private boolean inHistory(long seq) {
		return seq >= 0 && seq < totalPressCount && seq >= totalPressCount - HISTORY;
	}

	/**
	 * 指定時刻より後の全レーンの押下数。直近 {@link #HISTORY} 件までを数える。
	 * Presses on all lanes after the given time, counting at most the last {@link #HISTORY}.
	 *
	 * @param timeMicro スキンのタイマーと同じ基準の時刻(us) / A time on the skin timers' clock (us)
	 */
	public int countPressesAfter(long timeMicro) {
		final long available = Math.min(totalPressCount, HISTORY);
		int n = 0;
		for (long k = 1; k <= available; k++) {
			if (history[(int) ((totalPressCount - k) % HISTORY)] <= timeMicro) {
				break;
			}
			n++;
		}
		return n;
	}

	public int getLaneCount() {
		return laneCount;
	}

	/**
	 * プレイヤー側とスキンオフセットからレーン番号を引く。無ければ -1。
	 * Looks up the lane for a player side and skin offset; -1 when there is none.
	 */
	public int findLane(int player, int offset) {
		for (int lane = 0; lane < laneCount; lane++) {
			if (lanePlayer[lane] == player && laneOffset[lane] == offset) {
				return lane;
			}
		}
		return -1;
	}

	/**
	 * 記録の世代。記録が空になるたび({@link #configure} と {@link #reset})に増える。
	 * Generation of the log, bumped whenever it is cleared ({@link #configure} and {@link #reset}).
	 */
	public int getEpoch() {
		return epoch;
	}

	/** レーンのスキンオフセット。無ければ -1 / Skin offset of the lane, or -1 */
	public int getLaneOffset(int lane) {
		return validLane(lane) ? laneOffset[lane] : -1;
	}

	/** レーンのプレイヤー側(1P/2P)。無ければ -1 / Player side of the lane, or -1 */
	public int getLanePlayer(int lane) {
		return validLane(lane) ? lanePlayer[lane] : -1;
	}

	/** レーンの累計押下数 / Presses on the lane so far */
	public long getPressCount(int lane) {
		return validLane(lane) ? pressCount[lane] : 0;
	}

	/** 全レーンの累計押下数 / Presses on all lanes so far */
	public long getTotalPressCount() {
		return totalPressCount;
	}

	/** 最新の押下が入っているスロット。まだ押下が無ければ -1 / Slot holding the latest press, or -1 before any */
	public int getLatestSlot(int lane) {
		return validLane(lane) && pressCount[lane] > 0 ? (int) ((pressCount[lane] - 1) % SLOTS) : -1;
	}

	/** スロットの押下時刻(スキンのタイマーと同じ基準のus)。空なら Long.MIN_VALUE / Press time of the slot on the skin timers' clock (us), or Long.MIN_VALUE */
	public long getPressTime(int lane, int slot) {
		return validSlot(lane, slot) ? pressTime[lane][slot] : OFF;
	}

	/** スロットの離し時刻。押下中や空なら Long.MIN_VALUE / Release time of the slot, or Long.MIN_VALUE while held or empty */
	public long getReleaseTime(int lane, int slot) {
		return validSlot(lane, slot) ? releaseTime[lane][slot] : OFF;
	}

	/** スロットの判定(0:PG ... 5:空POOR)、無ければ {@link #JUDGE_NONE} / Judgement of the slot, or {@link #JUDGE_NONE} */
	public int getJudge(int lane, int slot) {
		return validSlot(lane, slot) ? judge[lane][slot] : JUDGE_NONE;
	}

	/** スロットの判定のずれ(us、正ならFAST) / Timing offset of the slot's judgement (us, positive is FAST) */
	public long getFastMicro(int lane, int slot) {
		return validSlot(lane, slot) ? fast[lane][slot] : 0;
	}

	/** 直前2回の押下の間隔(us)。2回未満なら Long.MIN_VALUE / Interval between the last two presses (us), or Long.MIN_VALUE */
	public long getLastInterval(int lane) {
		return validLane(lane) ? lastInterval[lane] : OFF;
	}

	/** キューが溢れて捨てたイベント数 / Events dropped because the queue was full */
	public long getDroppedEvents() {
		return droppedEvents;
	}

	private boolean validLane(int lane) {
		return lane >= 0 && lane < laneCount;
	}

	private boolean validSlot(int lane, int slot) {
		return validLane(lane) && slot >= 0 && slot < SLOTS;
	}
}

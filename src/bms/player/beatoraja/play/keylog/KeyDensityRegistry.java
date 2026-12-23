package bms.player.beatoraja.play.keylog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 打鍵ログから打鍵密度・密度の推移・連打分布を計算する。スキンが読み込み時に必要な計算を登録し、
 * 描画スレッドが1フレームに1回 {@link #update} で進める。計算は押下の時刻と経過時間だけで決まり、
 * フレームレートやフレームの区切り方に左右されない。
 *
 * Computes key press density, its trend and the press interval distribution from the key press log.
 * Skins register the computations they need while loading, and the render thread advances them once per
 * frame with {@link #update}. The results depend only on press times and elapsed time, not on the frame
 * rate or on where frames fall.
 */
public final class KeyDensityRegistry {

	private static final double MICRO = 1_000_000.0;

	private final List<Density> densities = new ArrayList<>();
	private final List<Trend> trends = new ArrayList<>();
	private final List<Renda> rendas = new ArrayList<>();

	private KeyPressLog trackedLog;
	private int trackedEpoch = Integer.MIN_VALUE;
	private long cursor;
	private long lastTime = Long.MIN_VALUE;

	/** 密度の種類 / Kind of density */
	public enum Kind {
		/** 押すたびに1を足し、時定数で指数的に減る / adds 1 per press and decays exponentially */
		INSTANT,
		/** 2段の減衰。押した瞬間に跳ね上がり、なだらかに下がる / two-stage decay that jumps on a press and eases down */
		SMOOTH,
		/** 押下の間隔に1回分を均等に割り振り、遅らせてから減衰させる / spreads each press over its interval, delayed, then decays */
		CORRECTED
	}

	/** 値を返すもの / Something that yields a value */
	public interface Source {
		double get();
	}

	// ---------------------------------------------------------------------
	// 登録 / Registration
	// ---------------------------------------------------------------------

	/**
	 * 密度の計算を登録する。 Registers a density.
	 *
	 * @param side 1P/2P 側 / lane side
	 * @param offset スキンオフセット。負なら同じ側の全レーンの合計 / skin offset, or negative for all lanes on the side
	 * @param tauMicro 減衰の時定数(us) / decay time constant (us)
	 * @param delayMicro CORRECTED の遅れ幅(us) / delay of CORRECTED (us)
	 */
	public Density density(Kind kind, int side, int offset, long tauMicro, long delayMicro) {
		final Density d = new Density(kind, side, offset, Math.max(1, tauMicro), Math.max(1, delayMicro));
		densities.add(d);
		return d;
	}

	/**
	 * 密度の推移を登録する。一定間隔で密度を記録する。 Registers a trend: the density recorded at a fixed interval.
	 *
	 * @param samples 記録する数 / number of samples kept
	 * @param intervalMicro 記録の間隔(us) / sampling interval (us)
	 */
	public Trend trend(Density source, int samples, long intervalMicro) {
		final Trend t = new Trend(source, Math.max(1, samples), Math.max(1, intervalMicro));
		trends.add(t);
		return t;
	}

	/**
	 * 連打分布を登録する。押下間隔を1秒あたりの連打数に直して区分ごとに数える。
	 * Registers a press interval distribution: intervals converted to presses per second, counted per bin.
	 *
	 * @param side 1P/2P 側 / lane side
	 * @param offset スキンオフセット。負なら同じ側の全レーン / skin offset, or negative for all lanes on the side
	 * @param min 最小の連打数(1秒あたり) / lowest presses per second
	 * @param max 最大の連打数(1秒あたり) / highest presses per second
	 * @param fineness 1打/秒あたりの区分数 / bins per press per second
	 */
	public Renda renda(int side, int offset, int min, int max, int fineness) {
		final Renda r = new Renda(side, offset, min, Math.max(min + 1, max), Math.max(1, fineness));
		rendas.add(r);
		return r;
	}

	// ---------------------------------------------------------------------
	// 更新 / Update
	// ---------------------------------------------------------------------

	/**
	 * 新しい押下を取り込み、現在時刻まで計算を進める。描画スレッドで、打鍵ログを取り込んだ後に呼ぶ。
	 * Takes in new presses and advances every computation to now. Call it on the render thread after the
	 * key press log has been drained.
	 *
	 * @param nowMicro スキンのタイマーと同じ基準の現在時刻(us) / now on the skin timers' clock (us)
	 */
	public void update(KeyPressLog log, long nowMicro) {
		if (log == null) {
			return;
		}
		if (log != trackedLog || log.getEpoch() != trackedEpoch) {
			trackedLog = log;
			trackedEpoch = log.getEpoch();
			// 記録が空になってからの押下はすべて新しい世代のもの / every press since the clear belongs to the new epoch
			cursor = 0;
			for (Density d : densities) d.configure(log);
			for (Trend t : trends) t.reset();
			for (Renda r : rendas) r.configure(log);
		}
		long time = Math.max(nowMicro, lastTime == Long.MIN_VALUE ? nowMicro : lastTime);
		final long total = log.getTotalPressCount();
		cursor = Math.max(cursor, total - KeyPressLog.HISTORY);
		for (; cursor < total; cursor++) {
			final int lane = log.getHistoryLane(cursor);
			// 時刻は戻さない(取り込みが遅れた押下は直前の時刻に寄せる) / time never goes back
			long pressTime = log.getHistoryTime(cursor);
			if (lastTime != Long.MIN_VALUE && pressTime < lastTime) {
				pressTime = lastTime;
			}
			sampleTrends(pressTime);
			for (Density d : densities) d.press(lane, pressTime);
			for (Renda r : rendas) r.press(lane, pressTime);
			lastTime = pressTime;
		}
		time = Math.max(time, lastTime == Long.MIN_VALUE ? time : lastTime);
		sampleTrends(time);
		for (Density d : densities) d.advance(time);
		lastTime = time;
	}

	private void sampleTrends(long time) {
		for (Trend t : trends) t.sampleUntil(time);
	}

	// ---------------------------------------------------------------------
	// 密度 / Density
	// ---------------------------------------------------------------------

	public static final class Density implements Source {
		final Kind kind;
		final int side;
		final int offset;
		final double tau;
		final double delay;
		private boolean[] member = new boolean[0];
		// INSTANT / SMOOTH: レーン毎の状態 / per-lane state
		private double[] value = new double[0];
		private double[] drive = new double[0];
		private long[] stateTime = new long[0];
		// CORRECTED: 1つのフィルタと、入りきっていない区間 / one filter and the segments not fully in yet
		private long[] previousPress = new long[0];
		private double filtered;
		private long filteredTime = Long.MIN_VALUE;
		private final List<double[]> segments = new ArrayList<>();
		private double current;
		private double peak;
		private double afterPress = Double.NaN;
		private double afterPreviousPress = Double.NaN;

		Density(Kind kind, int side, int offset, long tauMicro, long delayMicro) {
			this.kind = kind;
			this.side = side;
			this.offset = offset;
			this.tau = tauMicro / MICRO;
			this.delay = delayMicro / MICRO;
		}

		void configure(KeyPressLog log) {
			final int lanes = log.getLaneCount();
			member = new boolean[lanes];
			for (int lane = 0; lane < lanes; lane++) {
				member[lane] = log.getLanePlayer(lane) == side && (offset < 0 || log.getLaneOffset(lane) == offset);
			}
			value = new double[lanes];
			drive = new double[lanes];
			stateTime = new long[lanes];
			Arrays.fill(stateTime, Long.MIN_VALUE);
			previousPress = new long[lanes];
			Arrays.fill(previousPress, Long.MIN_VALUE);
			filtered = 0;
			filteredTime = Long.MIN_VALUE;
			segments.clear();
			current = 0;
			peak = 0;
			afterPress = Double.NaN;
			afterPreviousPress = Double.NaN;
		}

		void press(int lane, long time) {
			if (lane < 0 || lane >= member.length || !member[lane]) {
				return;
			}
			switch (kind) {
			case INSTANT -> {
				value[lane] = instantAt(lane, time) + 1;
				stateTime[lane] = time;
			}
			case SMOOTH -> {
				smoothTo(lane, time);
				drive[lane] += 1;
				if (value[lane] < drive[lane]) {
					value[lane] = drive[lane];
				}
			}
			case CORRECTED -> {
				advanceFilter(time);
				if (previousPress[lane] != Long.MIN_VALUE) {
					final double gap = (time - previousPress[lane]) / MICRO;
					final double length = Math.min(Math.max(gap, 1e-6), delay);
					final double end = time / MICRO + delay;
					segments.add(new double[]{end - length, end, 1.0 / length});
				}
				previousPress[lane] = time;
			}
			}
			current = valueAt(time);
			peak = Math.max(peak, current);
			afterPreviousPress = afterPress;
			afterPress = current;
		}

		void advance(long time) {
			current = valueAt(time);
			peak = Math.max(peak, current);
		}

		private double valueAt(long time) {
			double sum = 0;
			switch (kind) {
			case INSTANT -> {
				for (int lane = 0; lane < member.length; lane++) {
					if (member[lane]) sum += instantAt(lane, time);
				}
			}
			case SMOOTH -> {
				for (int lane = 0; lane < member.length; lane++) {
					if (member[lane]) {
						smoothTo(lane, time);
						sum += value[lane];
					}
				}
			}
			case CORRECTED -> {
				advanceFilter(time);
				sum = filtered;
			}
			}
			return sum;
		}

		private double instantAt(int lane, long time) {
			if (stateTime[lane] == Long.MIN_VALUE) {
				return 0;
			}
			return value[lane] * Math.exp(-Math.max(0, time - stateTime[lane]) / MICRO / tau);
		}

		/** v' = (d - v) / τ, d' = -d / τ を解析的に進める / advances v' = (d - v) / τ, d' = -d / τ exactly */
		private void smoothTo(int lane, long time) {
			if (stateTime[lane] != Long.MIN_VALUE && time > stateTime[lane]) {
				final double x = (time - stateTime[lane]) / MICRO / tau;
				final double e = Math.exp(-x);
				value[lane] = (value[lane] + drive[lane] * x) * e;
				drive[lane] = drive[lane] * e;
			}
			stateTime[lane] = Math.max(stateTime[lane], time);
		}

		/** 一様な入力の区間を畳み込んで、指数フィルタを進める / advances the exponential filter over the uniform input segments */
		private void advanceFilter(long time) {
			if (filteredTime == Long.MIN_VALUE) {
				filteredTime = time;
				return;
			}
			if (time <= filteredTime) {
				return;
			}
			final double from = filteredTime / MICRO;
			final double to = time / MICRO;
			double v = filtered * Math.exp(-(to - from) / tau);
			for (int i = segments.size() - 1; i >= 0; i--) {
				final double[] seg = segments.get(i);
				final double x = Math.max(seg[0], from);
				final double y = Math.min(seg[1], to);
				if (y > x) {
					v += seg[2] * tau * (Math.exp(-(to - y) / tau) - Math.exp(-(to - x) / tau));
				}
				if (seg[1] <= to) {
					segments.remove(i);
				}
			}
			filtered = v;
			filteredTime = time;
		}

		/** 現在値 / current value */
		@Override
		public double get() {
			return current;
		}

		/** プレイ中の最大値 / largest value so far */
		public double getPeak() {
			return peak;
		}

		/**
		 * 押した直後の値。back = 0 で最新の押下、1 でその前。まだ無ければ NaN。
		 * The value right after a press: back = 0 for the latest, 1 for the one before, or NaN if none yet.
		 */
		public double getAfterPress(int back) {
			return back == 0 ? afterPress : afterPreviousPress;
		}
	}

	// ---------------------------------------------------------------------
	// 推移 / Trend
	// ---------------------------------------------------------------------

	public static final class Trend {
		final Density source;
		final long interval;
		private final double[] samples;
		private int next;
		private double sum;
		private double max;
		private boolean maxUpdated;
		private long nextTime = Long.MIN_VALUE;

		Trend(Density source, int samples, long intervalMicro) {
			this.source = source;
			this.samples = new double[samples];
			this.interval = intervalMicro;
		}

		void reset() {
			Arrays.fill(samples, 0);
			next = 0;
			sum = 0;
			max = 0;
			maxUpdated = false;
			nextTime = Long.MIN_VALUE;
		}

		void sampleUntil(long time) {
			if (nextTime == Long.MIN_VALUE) {
				nextTime = time + interval;
				return;
			}
			// 長く止まっていた時は、残せる数より古い記録を飛ばす / after a long pause, skip samples that would fall out anyway
			final long skip = (time - nextTime) / interval - samples.length;
			if (skip > 0) {
				nextTime += skip * interval;
			}
			while (nextTime <= time) {
				source.advance(nextTime);
				insert(source.get());
				nextTime += interval;
			}
		}

		private void insert(double value) {
			sum += value - samples[next];
			samples[next] = value;
			next = (next + 1) % samples.length;
			if (max < value) {
				max = value;
				maxUpdated = true;
			} else {
				maxUpdated = false;
			}
		}

		public int size() {
			return samples.length;
		}

		/** i 番目の記録(1が最も古い) / sample i (1 is the oldest) */
		public double getSample(int i) {
			if (i < 1 || i > samples.length) {
				return 0;
			}
			return samples[(next + i - 1) % samples.length];
		}

		/** 残している記録の平均(記録前の分は0) / mean of the kept samples (0 before any) */
		public double getAverage() {
			return sum / samples.length;
		}

		/** これまでの最大 / largest sample so far */
		public double getMax() {
			return max;
		}

		/** 最新の記録が最大を更新したか / whether the latest sample set a new maximum */
		public boolean isMaxUpdated() {
			return maxUpdated;
		}
	}

	// ---------------------------------------------------------------------
	// 連打分布 / Press interval distribution
	// ---------------------------------------------------------------------

	public static final class Renda {
		final int side;
		final int offset;
		final int min;
		final int max;
		final int fineness;
		private final long[] bins;
		private long peak = 1;
		private boolean[] member = new boolean[0];
		private long[] previousPress = new long[0];

		Renda(int side, int offset, int min, int max, int fineness) {
			this.side = side;
			this.offset = offset;
			this.min = min;
			this.max = max;
			this.fineness = fineness;
			this.bins = new long[(max - min) * fineness + 1];
		}

		void configure(KeyPressLog log) {
			final int lanes = log.getLaneCount();
			member = new boolean[lanes];
			previousPress = new long[lanes];
			Arrays.fill(previousPress, Long.MIN_VALUE);
			for (int lane = 0; lane < lanes; lane++) {
				member[lane] = log.getLanePlayer(lane) == side && (offset < 0 || log.getLaneOffset(lane) == offset);
			}
			Arrays.fill(bins, 0);
			peak = 1;
		}

		void press(int lane, long time) {
			if (lane < 0 || lane >= member.length || !member[lane]) {
				return;
			}
			final long previous = previousPress[lane];
			previousPress[lane] = time;
			if (previous == Long.MIN_VALUE) {
				return; // 最初の押下には間隔が無い / the first press has no interval
			}
			final int index = binOf(time - previous);
			bins[index]++;
			peak = Math.max(peak, bins[index]);
		}

		/** 押下間隔(us)の区分(0始まり)。ModernChic と同じ区分け / bin (0-based) of an interval, split as ModernChic does */
		int binOf(long intervalMicro) {
			final double interval = Math.max(1, intervalMicro);
			if (interval < MICRO / (max - 0.5 / fineness)) {
				return bins.length - 1;
			}
			if (interval >= MICRO / (min + 0.5 / fineness)) {
				return 0;
			}
			final int index = (int) Math.floor(((MICRO / interval) - min + 1.5 / fineness) * fineness) - 2;
			return Math.max(0, Math.min(bins.length - 1, index));
		}

		public int size() {
			return bins.length;
		}

		/** i 番目の区分の数(1始まり) / count of bin i (1-based) */
		public long getBin(int i) {
			return i >= 1 && i <= bins.length ? bins[i - 1] : 0;
		}

		/** 区分の最大の数(最小1) / largest bin count (at least 1) */
		public long getPeak() {
			return peak;
		}
	}
}

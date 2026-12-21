package bms.player.beatoraja.pattern;

import java.util.Arrays;
import java.util.stream.IntStream;

import bms.model.BMSModel;

/**
 * 9KEY の RANDOM の配置を、両手で押すときの最小の負担で採点する。
 *
 * 打鍵ごとに左右の手の境目を選び、境目より左のボタンを左手、右のボタンを右手で押す。手の広がり、手の移動、
 * 片手での連打、両手のぶつかり、LN の持ち替えを足し、合計が最も小さくなる境目の並びをたどる。
 * 片手は隣り合う 3 ボタンを無理なく押せ、4 ボタンの幅は届くが重い。それより広い手が要る同時押しには大きな負担を付ける。
 * したがって無理押しが少なく、同時押しが隣り合う配置ほど当たりになる。
 *
 * 配置は 362880 通りあるので、決まった {@value #SAMPLES} 通りの配置を基準に順位を付ける。
 */
final class NineKeyLuck extends LaneLuck {

	private static final int KEYS = 9;
	/** 境目の数。境目 b は b より左の b ボタンを左手が受け持つ */
	private static final int BOUNDARIES = KEYS + 1;
	/** 順位の基準にする配置の数 */
	private static final int SAMPLES = 2000;

	/** 片手で押すボタンの両端の差ごとの負担 */
	private static final double[] SPAN = {0, 0.1, 0.3, 4, 20, 25, 30, 35, 40};
	/** 打鍵の速さの基準(ms)。BPM120 の 16 分 */
	private static final double REFERENCE_INTERVAL = 125;
	/** 手の疲れが抜ける時間(ms) */
	private static final double RECOVERY = 1000;

	private final Chart chart;
	/** 直前の打鍵からの時間で決まる、疲れの残り */
	private final double[] decay;

	NineKeyLuck(BMSModel model) {
		chart = new Chart(model, KEYS, -1);
		decay = new double[chart.size];
		for (int i = 1; i < chart.size; i++) {
			decay[i] = Math.exp((chart.time[i - 1] - chart.time[i]) / RECOVERY);
		}
		// 同じ配置の順位がプレイごとに変わらないように、基準の配置は固定する
		final long[] seeds = new java.util.Random(9).longs(SAMPLES, 0, 1 << 24).toArray();
		setReference(Arrays.stream(seeds).parallel().mapToDouble(seed -> cost(shuffle(seed))).toArray());
	}

	@Override
	public int[] shuffle(long seed) {
		return shuffle(KEYS, seed);
	}

	@Override
	public double cost(int[] random) {
		// 元レーンの集合 → 移動先のボタンの集合
		final int[] moved = new int[1 << KEYS];
		for (int i = 0; i < KEYS; i++) {
			moved[1 << random[i]] = 1 << i;
		}
		for (int mask = 1; mask < moved.length; mask++) {
			moved[mask] = moved[mask & mask - 1] | moved[mask & -mask];
		}

		Path[] paths = IntStream.range(0, BOUNDARIES).mapToObj(b -> new Path()).toArray(Path[]::new);
		Path[] next = IntStream.range(0, BOUNDARIES).mapToObj(b -> new Path()).toArray(Path[]::new);
		// 最初は両手とも好きな位置から始められる
		Arrays.stream(paths).forEach(Path::reset);
		paths[KEYS / 2].total = 0;
		final Path candidate = new Path();
		for (int i = 0; i < chart.size; i++) {
			final int pressed = moved[chart.pressed[i]];
			final int held = moved[chart.held[i]] & ~pressed;
			final int buttons = pressed | held;
			for (int b = 0; b < BOUNDARIES; b++) {
				next[b].total = Double.POSITIVE_INFINITY;
				// 押すボタンの分け方が同じ境目は、ボタンのすぐ右のものだけを調べる
				if (b > 0 && (buttons & 1 << b - 1) == 0) {
					continue;
				}
				final int leftSide = (1 << b) - 1;
				for (int from = 0; from < BOUNDARIES; from++) {
					final Path path = paths[from];
					if (path.total >= next[b].total) {
						continue;
					}
					candidate.copy(path);
					// 押し続けている LN が反対の手に移る
					candidate.total += 3 * Integer.bitCount(held & (leftSide ^ (1 << from) - 1));
					candidate.step(pressed, buttons, leftSide, chart.time[i], decay[i]);
					if (candidate.total < next[b].total) {
						next[b].copy(candidate);
					}
				}
			}
			final Path[] swap = paths;
			paths = next;
			next = swap;
		}
		double best = Double.POSITIVE_INFINITY;
		for (Path path : paths) {
			best = Math.min(best, path.total);
		}
		return best;
	}

	/** ある分け方で押してきたときの、負担の合計と両手の状態 */
	private static final class Path {
		private double total;
		private final Hand left = new Hand(), right = new Hand();

		private void reset() {
			total = Double.POSITIVE_INFINITY;
			left.time = right.time = Double.NEGATIVE_INFINITY;
			left.center = right.center = Double.NaN;
			left.load = right.load = 0;
		}

		private void copy(Path path) {
			total = path.total;
			left.copy(path.left);
			right.copy(path.right);
		}

		private void step(int pressed, int buttons, int leftSide, double time, double decay) {
			left.load *= decay;
			right.load *= decay;
			if ((pressed & leftSide) != 0) {
				total += left.press(pressed & leftSide, buttons & leftSide, time);
			}
			if ((pressed & ~leftSide) != 0) {
				total += right.press(pressed & ~leftSide, buttons & ~leftSide, time);
			}
			// 左右の手が続けて近いボタンや交差する位置を押す
			final double interval = Math.abs(left.time - right.time);
			if (interval > 0 && interval < 2 * REFERENCE_INTERVAL) {
				final int gap = right.first - left.last;
				if (gap < 2) {
					total += 0.4 * Math.min(2 - gap, 4) * speed(interval);
				}
			}
		}
	}

	private static final class Hand {
		/** 最後に押した時刻 */
		private double time;
		/** 手の中央の位置 */
		private double center;
		/** 最後に押したボタンの両端 */
		private int first, last;
		/** 残っている疲れ */
		private double load;

		private void copy(Hand hand) {
			time = hand.time;
			center = hand.center;
			first = hand.first;
			last = hand.last;
			load = hand.load;
		}

		/**
		 * @param pressed この手で押すボタン
		 * @param buttons 押し続けているものを含めて、この手が受け持つボタン
		 */
		private double press(int pressed, int buttons, double now) {
			final int low = Integer.numberOfTrailingZeros(buttons);
			final int high = 31 - Integer.numberOfLeadingZeros(buttons);
			double cost = SPAN[high - low];
			// 両端のボタン
			cost += 0.15 * Integer.bitCount(pressed & (1 | 1 << KEYS - 1));

			// 3 ボタンの幅に収まるなら、届く範囲で動きの少ない位置に置く
			final double from = Math.min(high - 1, (low + high) / 2.0);
			final double to = Math.max(low + 1, (low + high) / 2.0);
			if (Double.isNaN(center)) {
				center = (low + high) / 2.0;
			} else {
				final double target = Math.max(from, Math.min(to, center));
				final double interval = now - time;
				cost += 0.6 * Math.abs(target - center) * Math.min(4, 200 / Math.max(interval, 1));
				cost += 0.8 * speed(interval);
				center = target;
			}
			// 疲れが残っているほど重い。密集と片手への偏りが効く
			final double tired = cost * (1 + 0.1 * load);
			load += cost;
			time = now;
			first = Integer.numberOfTrailingZeros(pressed);
			last = 31 - Integer.numberOfLeadingZeros(pressed);
			return tired;
		}
	}

	/** 打鍵の間隔を速さの負担に直す */
	private static double speed(double interval) {
		final double ratio = REFERENCE_INTERVAL / Math.max(interval, 20);
		return ratio * Math.sqrt(ratio);
	}
}

package bms.player.beatoraja.pattern;

import java.util.Arrays;
import java.util.function.LongSupplier;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.MineNote;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.PlaySide;

/**
 * 7KEY の RANDOM の全配置(5040通り)を採点し、当たり外れの順位を付ける。
 *
 * レーンを入れ替えても総密度・同時押しの数・縦連の数は変わらないので、どの手と指に来るかで差が付く負荷を採点する。
 * 片手ごとに、連続する打鍵の間隔と動き、同時押し、LN の拘束、皿との重なりを足し、一定時間ごとの合計を2乗して足す。
 * 2乗するので、密度の高い区間と片手への偏りが重く効く。手をまたぐ項がないため、配置の負荷は左右の手の負荷の和になり、
 * 左手 210 通り・右手 840 通り(2P は逆)の採点から全配置の負荷が求まる。
 *
 * 運指は皿側の手が 3 鍵、反対の手が 4 鍵の固定とみなす。
 */
public final class LaneLuck {

	/** 鍵盤の数 */
	private static final int KEYS = 7;
	/** 片手の負荷を合計する区間の長さ(ms) */
	private static final int WINDOW = 1000;
	/** 皿と鍵盤が干渉するとみなす時間差(ms) */
	private static final double SCRATCH_RANGE = 200;
	/** 打鍵の速さの基準(ms)。BPM120 の 16 分 */
	private static final double REFERENCE_INTERVAL = 125;

	private static final int PERMUTATIONS = 5040;

	/** 左端の鍵盤からの指の弱さ(1P)。2P は左右を逆にして使う */
	private static final double[] FINGER = {1.15, 1.0, 0.95, 1.1, 0.95, 1.0, 1.15};

	/** 配置(先頭のレーンから順に、元のレーンを 7 進で並べた値) → 負荷 */
	private final double[] costs = new double[823543];
	/** 負荷の昇順 */
	private final double[] sorted = new double[PERMUTATIONS];

	/**
	 * LUCK を使える組み合わせか。鍵盤だけを入れ替える 7KEY の RANDOM に限る
	 */
	public static boolean supports(Mode mode, int randomOption) {
		return mode == Mode.BEAT_7K && Random.getRandom(randomOption, mode) == Random.RANDOM;
	}

	public LaneLuck(BMSModel model, PlaySide side) {
		if (model.getMode() != Mode.BEAT_7K) {
			throw new IllegalArgumentException("Unsupported mode: " + model.getMode());
		}
		final Chart chart = new Chart(model);
		final int leftKeys = side == PlaySide.P2 ? 4 : 3;
		final double[] left = handCosts(chart, 0, leftKeys, side);
		final double[] right = handCosts(chart, leftKeys, KEYS - leftKeys, side);
		final int rightSize = power(KEYS - leftKeys);
		Arrays.fill(costs, Double.NaN);
		int count = 0;
		for (int l = 0; l < left.length; l++) {
			if (Double.isNaN(left[l])) {
				continue;
			}
			for (int r = 0; r < right.length; r++) {
				if (!Double.isNaN(right[r]) && (lanes(l, leftKeys) & lanes(r, KEYS - leftKeys)) == 0) {
					final double cost = left[l] + right[r];
					costs[l * rightSize + r] = cost;
					sorted[count++] = cost;
				}
			}
		}
		Arrays.sort(sorted);
	}

	/**
	 * 配置の負荷。小さいほど当たり
	 *
	 * @param random 移動先のレーン番号 → 元のレーン番号
	 */
	public double cost(int[] random) {
		int code = 0;
		for (int i = 0; i < KEYS; i++) {
			code = code * KEYS + random[i];
		}
		return costs[code];
	}

	/**
	 * 配置の順位。0 が最も当たり、1 が最も外れ。負荷の同じ配置は同じ順位(その中央)になる
	 */
	public double rank(int[] random) {
		final double cost = cost(random);
		return (lowerBound(cost) + upperBound(cost)) / 2.0 / PERMUTATIONS;
	}

	/**
	 * 配置の順位を「上位何%か」の 1〜100 で返す
	 */
	public int percent(int[] random) {
		return Math.max(1, Math.min(100, (int) Math.ceil(rank(random) * 100)));
	}

	/**
	 * 負荷の範囲。最も外れた配置の負荷が、最も当たった配置の何倍か。どの配置も変わらない譜面では 1 になる
	 */
	public double spread() {
		return sorted[0] > 0 ? sorted[PERMUTATIONS - 1] / sorted[0] : 1;
	}

	/**
	 * 指定した運の範囲に入る RANDOM のシードを引く。範囲内の配置はどれも同じ確率で出る
	 *
	 * @param seeds RANDOM のシードを返す乱数。通常の RANDOM と同じ範囲の値を返すこと
	 */
	public long draw(RandomLuck luck, LongSupplier seeds) {
		if (luck == RandomLuck.NORMAL) {
			return seeds.getAsLong();
		}
		final double low = sorted[(int) (luck.from() * PERMUTATIONS)];
		final double high = sorted[(int) (luck.to() * PERMUTATIONS) - 1];
		long best = -1;
		double distance = Double.POSITIVE_INFINITY;
		// 範囲は全体の 5% 以上あるので、通常は数十回で見つかる
		for (int i = 0; i < 10000; i++) {
			final long seed = seeds.getAsLong();
			final double cost = cost(shuffle(seed));
			final double d = cost < low ? low - cost : cost > high ? cost - high : 0;
			if (d == 0) {
				return seed;
			}
			if (d < distance) {
				distance = d;
				best = seed;
			}
		}
		return best;
	}

	/**
	 * シードから決まる 7KEY の RANDOM の配置(移動先のレーン番号 → 元のレーン番号)
	 */
	public static int[] shuffle(long seed) {
		return LaneShuffleModifier.LaneRandomShuffleModifier.shuffle(new int[]{0, 1, 2, 3, 4, 5, 6}, KEYS, seed);
	}

	private int lowerBound(double value) {
		int low = 0, high = PERMUTATIONS;
		while (low < high) {
			final int mid = (low + high) >>> 1;
			if (sorted[mid] < value) low = mid + 1; else high = mid;
		}
		return low;
	}

	private int upperBound(double value) {
		int low = 0, high = PERMUTATIONS;
		while (low < high) {
			final int mid = (low + high) >>> 1;
			if (sorted[mid] <= value) low = mid + 1; else high = mid;
		}
		return low;
	}

	private static int power(int n) {
		int result = 1;
		for (int i = 0; i < n; i++) {
			result *= KEYS;
		}
		return result;
	}

	/** 7 進で並べたレーンの集合 */
	private static int lanes(int code, int length) {
		int mask = 0;
		for (int i = 0; i < length; i++, code /= KEYS) {
			mask |= 1 << code % KEYS;
		}
		return mask;
	}

	/**
	 * 片手に割り当てる元レーンの並びごとの負荷。同じレーンを二度使う並びは NaN
	 *
	 * @param first この手が受け持つ左端の鍵盤
	 */
	private static double[] handCosts(Chart chart, int first, int length, PlaySide side) {
		final double[] result = new double[power(length)];
		final double[] finger = new double[length];
		for (int i = 0; i < length; i++) {
			finger[i] = FINGER[side == PlaySide.P2 ? KEYS - 1 - first - i : first + i];
		}
		final boolean scratchHand = side == PlaySide.P2 ? first > 0 : first == 0;
		final int[] source = new int[length];
		for (int code = 0; code < result.length; code++) {
			if (Integer.bitCount(lanes(code, length)) != length) {
				result[code] = Double.NaN;
				continue;
			}
			for (int i = length - 1, c = code; i >= 0; i--, c /= KEYS) {
				source[i] = c % KEYS;
			}
			result[code] = handCost(chart, source, finger, scratchHand);
		}
		return result;
	}

	private static double handCost(Chart chart, int[] source, double[] finger, boolean scratchHand) {
		// 元レーンの集合 → この手の鍵盤の集合
		final int[] hand = new int[1 << KEYS];
		for (int i = 0; i < source.length; i++) {
			final int bit = 1 << source[i];
			for (int mask = bit; mask < hand.length; mask = (mask + 1) | bit) {
				hand[mask] |= 1 << i;
			}
		}

		double total = 0, sum = 0;
		int window = Integer.MIN_VALUE;
		int previous = 0, beforePrevious = 0;
		double previousTime = 0;
		for (int i = 0; i < chart.size; i++) {
			final int keys = hand[chart.pressed[i]];
			if (keys == 0) {
				continue;
			}
			final double time = chart.time[i];
			if ((int) (time / WINDOW) != window) {
				window = (int) (time / WINDOW);
				total += sum * sum;
				sum = 0;
			}

			final int chord = Integer.bitCount(keys);
			double cost = chord + CHORD[chord];
			if (previous != 0) {
				final double ratio = REFERENCE_INTERVAL / Math.max(time - previousTime, 20);
				final double speed = Math.min(ratio * Math.sqrt(ratio), 6);
				if (speed > 0.1) {
					for (int key = 0; key < source.length; key++) {
						if ((keys & 1 << key) != 0) {
							cost += speed * finger[key] * move(previous, beforePrevious, key);
						}
					}
				}
			}
			final int held = Integer.bitCount(hand[chart.held[i]] & ~keys);
			cost += 0.6 * held * chord;
			if (scratchHand && chart.scratch[i] < SCRATCH_RANGE) {
				cost += 1.5 * chord * (1 - chart.scratch[i] / SCRATCH_RANGE);
			}
			sum += cost;

			beforePrevious = previous;
			previous = keys;
			previousTime = time;
		}
		return total + sum * sum;
	}

	/** 片手での同時押しの重さ */
	private static final double[] CHORD = {0, 0, 0.3, 0.9, 1.8};

	/** 直前の打鍵からの動きの重さ。縦連 > 往復(トリル) > 向きの変わらない流れ */
	private static double move(int previous, int beforePrevious, int key) {
		final int bit = 1 << key;
		if ((previous & bit) != 0) {
			return 1.6;
		}
		if ((beforePrevious & bit) != 0) {
			return 1.2;
		}
		// 前の打鍵が単鍵で、その前の打鍵がすべて進む向きの反対側にある
		final boolean flowing = beforePrevious != 0 && Integer.bitCount(previous) == 1
				&& (previous < bit ? beforePrevious < previous : (beforePrevious & (previous << 1) - 1) == 0);
		return flowing ? 0.6 : 0.9;
	}

	/** 採点に使う譜面の打鍵。1 件が 1 つの時刻の打鍵で、レーンはビットで表す */
	private static final class Chart {
		private int size;
		private final double[] time;
		/** 押す鍵盤 */
		private final int[] pressed;
		/** 押し続けている LN の鍵盤(この時刻に押すものは含まない) */
		private final int[] held;
		/** 最も近い皿との時間差(ms) */
		private final double[] scratch;

		private Chart(BMSModel model) {
			final TimeLine[] timelines = model.getAllTimeLines();
			time = new double[timelines.length];
			pressed = new int[timelines.length];
			held = new int[timelines.length];
			scratch = new double[timelines.length];
			final double[] scratches = new double[timelines.length];
			final int scratchLane = Mode.BEAT_7K.scratchKey[0];
			int scratchCount = 0, holding = 0;
			for (TimeLine tl : timelines) {
				if (!tl.existNote()) {
					continue;
				}
				int press = 0, released = 0;
				for (int lane = 0; lane < KEYS; lane++) {
					final Note note = tl.getNote(lane);
					if (note instanceof LongNote ln && ln.isEnd()) {
						released |= 1 << lane;
					} else if (note != null && !(note instanceof MineNote)) {
						press |= 1 << lane;
					}
				}
				holding &= ~released;
				final double now = tl.getMicroTime() / 1000.0;
				if (press != 0) {
					time[size] = now;
					pressed[size] = press;
					held[size++] = holding;
				}
				for (int lane = 0; lane < KEYS; lane++) {
					if ((press & 1 << lane) != 0 && tl.getNote(lane) instanceof LongNote) {
						holding |= 1 << lane;
					}
				}
				final Note note = tl.getNote(scratchLane);
				if (note != null && !(note instanceof MineNote) && !(note instanceof LongNote ln && ln.isEnd())) {
					scratches[scratchCount++] = now;
				}
			}
			for (int i = 0, next = 0; i < size; i++) {
				while (next < scratchCount && scratches[next] < time[i]) {
					next++;
				}
				scratch[i] = Math.min(next < scratchCount ? scratches[next] - time[i] : Double.POSITIVE_INFINITY,
						next > 0 ? time[i] - scratches[next - 1] : Double.POSITIVE_INFINITY);
			}
		}
	}
}

package bms.player.beatoraja.pattern;

import java.util.Arrays;
import java.util.function.LongSupplier;
import java.util.stream.IntStream;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.MineNote;
import bms.model.Mode;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.PlaySide;

/**
 * RANDOM の配置を採点し、当たり外れの順位を付ける。
 *
 * レーンを入れ替えても総密度・同時押しの数・縦連の数は変わらないので、どの手でどう押すかで差が付く負荷を採点する。
 * 採点の中身は {@link SevenKeyLuck} と {@link NineKeyLuck} がキーモードごとに決める。
 */
public abstract class LaneLuck {

	/** 順位の基準にする配置の負荷。昇順 */
	private double[] sorted;

	/**
	 * LUCK を使える組み合わせか。7KEY(鍵盤だけを入れ替えるもの)と 9KEY の RANDOM に限る
	 */
	public static boolean supports(Mode mode, int randomOption) {
		return (mode == Mode.BEAT_7K || mode == Mode.POPN_9K) && Random.getRandom(randomOption, mode) == Random.RANDOM;
	}

	/**
	 * @param side プレイする側。7KEY の皿の位置に使う
	 */
	public static LaneLuck create(BMSModel model, PlaySide side) {
		if (model.getMode() == Mode.BEAT_7K) {
			return new SevenKeyLuck(model, side);
		}
		if (model.getMode() == Mode.POPN_9K) {
			return new NineKeyLuck(model);
		}
		throw new IllegalArgumentException("Unsupported mode: " + model.getMode());
	}

	/** 順位の基準にする配置の負荷を渡す。サブクラスのコンストラクタで呼ぶ */
	final void setReference(double[] costs) {
		Arrays.sort(costs);
		sorted = costs;
	}

	/**
	 * 配置の負荷。小さいほど当たり
	 *
	 * @param random 移動先のレーン番号 → 元のレーン番号
	 */
	public abstract double cost(int[] random);

	/**
	 * シードから決まる RANDOM の配置(移動先のレーン番号 → 元のレーン番号)
	 */
	public abstract int[] shuffle(long seed);

	/**
	 * 配置の順位。0 が最も当たり、1 が最も外れ。負荷の同じ配置は同じ順位(その中央)になる
	 */
	public double rank(int[] random) {
		final double cost = cost(random);
		return (lowerBound(cost) + upperBound(cost)) / 2.0 / sorted.length;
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
		return sorted[0] > 0 ? sorted[sorted.length - 1] / sorted[0] : 1;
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
		// 基準が一部の配置だけのとき、その外側にある配置も端の範囲に含める
		final double low = luck.from() <= 0 ? Double.NEGATIVE_INFINITY : sorted[(int) (luck.from() * sorted.length)];
		final double high = luck.to() >= 1 ? Double.POSITIVE_INFINITY : sorted[(int) (luck.to() * sorted.length) - 1];
		long best = -1;
		double distance = Double.POSITIVE_INFINITY;
		// 範囲は全体の 5% 以上あるので、通常は数十回で見つかる
		for (int i = 0; i < 1000; i++) {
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

	static int[] shuffle(int keys, long seed) {
		return LaneShuffleModifier.LaneRandomShuffleModifier.shuffle(IntStream.range(0, keys).toArray(), keys, seed);
	}

	private int lowerBound(double value) {
		int low = 0, high = sorted.length;
		while (low < high) {
			final int mid = (low + high) >>> 1;
			if (sorted[mid] < value) low = mid + 1; else high = mid;
		}
		return low;
	}

	private int upperBound(double value) {
		int low = 0, high = sorted.length;
		while (low < high) {
			final int mid = (low + high) >>> 1;
			if (sorted[mid] <= value) low = mid + 1; else high = mid;
		}
		return low;
	}

	/** 採点に使う譜面の打鍵。1 件が 1 つの時刻の打鍵で、レーンはビットで表す */
	static final class Chart {
		int size;
		final double[] time;
		/** 押す鍵盤 */
		final int[] pressed;
		/** 押し続けている LN の鍵盤(この時刻に押すものは含まない) */
		final int[] held;
		/** 最も近い皿との時間差(ms) */
		final double[] scratch;

		/**
		 * @param keys 採点する鍵盤の数
		 * @param scratchLane 皿のレーン。無ければ -1
		 */
		Chart(BMSModel model, int keys, int scratchLane) {
			final TimeLine[] timelines = model.getAllTimeLines();
			time = new double[timelines.length];
			pressed = new int[timelines.length];
			held = new int[timelines.length];
			scratch = new double[timelines.length];
			final double[] scratches = new double[timelines.length];
			int scratchCount = 0, holding = 0;
			for (TimeLine tl : timelines) {
				if (!tl.existNote()) {
					continue;
				}
				int press = 0, released = 0;
				for (int lane = 0; lane < keys; lane++) {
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
				for (int lane = 0; lane < keys; lane++) {
					if ((press & 1 << lane) != 0 && tl.getNote(lane) instanceof LongNote) {
						holding |= 1 << lane;
					}
				}
				final Note note = scratchLane >= 0 ? tl.getNote(scratchLane) : null;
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

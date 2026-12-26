package bms.player.beatoraja.pattern;

import bms.model.*;

import java.util.*;
import java.util.logging.Logger;
import java.util.stream.IntStream;

import com.badlogic.gdx.utils.IntArray;

/**
 * レーン単位でノーツを入れ替えるオプション
 *
 * @author exch
 */
public abstract class LaneShuffleModifier extends PatternModifier {

	/**
	 * 各レーンの移動先
	 */
	private int[] random;
	/**
	 * 変更レーンにスクラッチレーンを含むか
	 */
	public final boolean isScratchLaneModify;
	
	public final boolean showShufflePattern;

	public LaneShuffleModifier(int player, boolean isScratchLaneModify, boolean showShufflePattern) {
		super(player);
		this.isScratchLaneModify = isScratchLaneModify;
		this.showShufflePattern = showShufflePattern;
	}
	
	protected abstract int[] makeRandom(int[] keys, BMSModel model);

	@Override
	public void modify(BMSModel model) {
		Mode mode = model.getMode();
		final int[] keys = getKeys(mode, player, isScratchLaneModify);
		if(keys.length == 0) {
			return;
		}
		random = makeRandom(keys, model);
		final int lanes = model.getMode().key;
		final Note[] notes = new Note[lanes];
		final Note[] hnotes = new Note[lanes];
		final boolean[] clone = new boolean[lanes];
		TimeLine[] timelines = model.getAllTimeLines();
		for (int index = 0; index < timelines.length; index++) {
			final TimeLine tl = timelines[index];
			if (tl.existNote() || tl.existHiddenNote()) {
				for (int i = 0; i < lanes; i++) {
					notes[i] = tl.getNote(i);
					hnotes[i] = tl.getHiddenNote(i);
					clone[i] = false;
				}
				for (int i = 0; i < lanes; i++) {
					final int mod = i < random.length ? random[i] : i;
					if (clone[mod]) {
						if (notes[mod] != null) {
							if (notes[mod] instanceof LongNote && ((LongNote) notes[mod]).isEnd()) {
								// 対応する始点が無い終点は複製しない / An end without its start is not copied
								tl.setNote(i, null);
								final LongNote start = ((LongNote) notes[mod]).getPair();
								for (int j = index - 1; start != null && j >= 0; j--) {
									if (start.getSection() == timelines[j].getSection()) {
										if (timelines[j].getNote(i) instanceof LongNote ln && !ln.isEnd()) {
											tl.setNote(i, ln.getPair());
										}
//										System.out.println(ln.toString() + " : " + ln.getPair().toString() + " == "
//												+ ((LongNote) notes[mod]).getPair().toString() + " : "
//												+ notes[mod].toString());
										break;
									}
								}
							} else {
								tl.setNote(i, (Note) notes[mod].clone());
							}
						} else {
							tl.setNote(i, null);
						}
						if (hnotes[mod] != null) {
							tl.setHiddenNote(i, (Note) hnotes[mod].clone());
						} else {
							tl.setHiddenNote(i, null);
						}
					} else {
						tl.setNote(i, notes[mod]);
						tl.setHiddenNote(i, hnotes[mod]);
						clone[mod] = true;
					}
				}
			}
		}
	}

	public boolean isToDisplay() {
		return showShufflePattern;
	}

	public int[] getRandomPattern(Mode mode) {
		int keys = mode.key / mode.player;
		int[] repr = new int[keys];
		if(showShufflePattern) {
			if (mode.scratchKey.length > 0 && !isScratchLaneModify) { // BEAT-*K
				System.arraycopy(random, keys * player, repr, 0, keys - 1);
				repr[keys - 1] = mode.scratchKey[player];
			} else {
				System.arraycopy(random, keys * player, repr, 0, keys);
			}
		}
		return repr;
	}
	
	public static class LaneMirrorShuffleModifier extends LaneShuffleModifier {

		public LaneMirrorShuffleModifier(int player, boolean isScratchLaneModify) {
			super(player, isScratchLaneModify, false);
			setAssistLevel(isScratchLaneModify ? AssistLevel.LIGHT_ASSIST : AssistLevel.NONE);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			int[] result = IntStream.range(0, model.getMode().key).toArray();
			for (int lane = 0; lane < keys.length; lane++) {
				result[keys[lane]] = keys[keys.length - 1 - lane];
			}
			return result;
		}	
	}

	public static class LaneRotateShuffleModifier extends LaneShuffleModifier {

		public LaneRotateShuffleModifier(int player, boolean isScratchLaneModify) {
			super(player, isScratchLaneModify, true);
			setAssistLevel(isScratchLaneModify ? AssistLevel.LIGHT_ASSIST : AssistLevel.NONE);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			java.util.Random rand = new java.util.Random(getSeed());
			final boolean inc = (rand.nextInt(2) == 1);
			final int start = rand.nextInt(keys.length - 1) + (inc ? 1 : 0);
			int[] result = IntStream.range(0, model.getMode().key).toArray();
			for (int lane = 0, rlane = start; lane < keys.length; lane++) {
				result[keys[lane]] = keys[rlane];
				rlane = inc ? (rlane + 1) % keys.length : (rlane + keys.length - 1) % keys.length;
			}
			return result;
		}	
	}

	public static class LaneRandomShuffleModifier extends LaneShuffleModifier {

		public LaneRandomShuffleModifier(int player, boolean isScratchLaneModify) {
			super(player, isScratchLaneModify, true);
			setAssistLevel(isScratchLaneModify ? AssistLevel.LIGHT_ASSIST : AssistLevel.NONE);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			return shuffle(keys, model.getMode().key, getSeed());
		}

		/**
		 * シードから決まる配置(移動先のレーン番号 → 元のレーン番号)
		 */
		static int[] shuffle(int[] keys, int lanes, long seed) {
			java.util.Random rand = new java.util.Random(seed);
			IntArray l = new IntArray(keys);
			int[] result = IntStream.range(0, lanes).toArray();
			for (int lane = 0; lane < keys.length; lane++) {
				int r = rand.nextInt(l.size);
				result[keys[lane]] = l.get(r);
				l.removeIndex(r);
			}
			return result;
		}
	}

	public static class PlayerFlipModifier extends LaneShuffleModifier {

		public PlayerFlipModifier() {
			super(0, true, false);
			setAssistLevel(AssistLevel.NONE);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			int[] result = IntStream.range(0, model.getMode().key).toArray();
			if (model.getMode().player == 2) {
				for (int i = 0; i < result.length; i++) {
					result[i] = (i + result.length / 2) % result.length;
				}
			}
			return result;
		}	
	}

	public static class PlayerBattleModifier extends LaneShuffleModifier {

		public PlayerBattleModifier() {
			super(0, true, false);
			setAssistLevel(AssistLevel.ASSIST);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			if (model.getMode().player == 1) {
				return new int[0];
			} else {
				int[] result = new int[keys.length * 2];
				System.arraycopy(keys, 0, result, 0, keys.length);
				System.arraycopy(keys, 0, result, keys.length, keys.length);
				setAssistLevel(AssistLevel.ASSIST);
				return result;
			}
		}	
	}

	public static class LaneCrossShuffleModifier extends LaneShuffleModifier {

		public LaneCrossShuffleModifier(int player, boolean isScratchLaneModify) {
			super(player, isScratchLaneModify, true);
			setAssistLevel(AssistLevel.LIGHT_ASSIST);
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			int[] result = IntStream.range(0, model.getMode().key).toArray();
			for (int i = 0; i < keys.length / 2 - 1; i += 2) {
				result[keys[i]] = keys[i + 1];
				result[keys[i + 1]] = keys[i];
				result[keys[keys.length - i - 1]] = keys[keys.length - i - 2];
				result[keys[keys.length - i - 2]] = keys[keys.length - i - 1];
			}
			return result;
		}	
	}

	public static class LanePlayableRandomShuffleModifier extends LaneShuffleModifier {

		private static final int LANES = 9;
		/** 両手で押せない3個の組み合わせ(レーンのビット列) / Three lanes that two hands cannot reach, as lane bits. */
		private static final int[] IMPOSSIBLE_CHORDS = { chord(1, 4, 7), chord(1, 4, 8), chord(1, 4, 9), chord(1, 5, 8),
				chord(1, 5, 9), chord(1, 6, 9), chord(2, 5, 8), chord(2, 5, 9), chord(2, 6, 9), chord(3, 6, 9) };

		/** リプレイに記録された配置。なければ null / the arrangement recorded in a replay, or null */
		private int[] recorded;

		public LanePlayableRandomShuffleModifier(int player, boolean isScratchLaneModify) {
			super(player, isScratchLaneModify, true);
			setAssistLevel(AssistLevel.LIGHT_ASSIST);
		}

		/**
		 * リプレイに記録された配置をそのまま使う。シードから配置を決めていなかった頃のリプレイも、記録からは再現できる。
		 * Uses the arrangement recorded in a replay: older replays hold a seed that the arrangement was not drawn from.
		 *
		 * @param pattern 記録された配置。9レーンの並べ替えでなければ無視する / ignored unless it is a permutation of the nine lanes
		 */
		public void restore(int[] pattern) {
			if (pattern == null || pattern.length != LANES) return;
			int used = 0;
			for (int lane : pattern) {
				if (lane < 0 || lane >= LANES) return;
				used |= 1 << lane;
			}
			if (used == (1 << LANES) - 1) recorded = pattern.clone();
		}
		
		protected int[] makeRandom(int[] keys, BMSModel model) {
			if (recorded != null) return recorded.clone();
			// 無理押しが来ないようにLaneShuffleをかける(ただし正規鏡を除く)。無理押しが来ない譜面が存在しない場合は正規か鏡でランダム
			Mode mode = model.getMode();
			int lanes = mode.key;
			int[] ln = new int[lanes];
			int[] endLnNoteTime = new int[lanes];
			boolean isImpossible = false; //7個押し以上が存在するかどうか
			Set<Integer> originalPatternList = new HashSet<>(); //3個押し以上の同時押しパターンのセット
			Arrays.fill(ln, -1);
			Arrays.fill(endLnNoteTime, -1);

			//3個押し以上の同時押しパターンのリストを作る
			for (TimeLine tl : model.getAllTimeLines()) {
				if (tl.existNote()) {
					//LN
					for (int i = 0; i < lanes; i++) {
						Note n = tl.getNote(i);
						if (n instanceof LongNote ln2) {
							if (ln2.isEnd() && tl.getTime() == endLnNoteTime[i]) {
								ln[i] = -1;
								endLnNoteTime[i] = -1;
							} else {
								ln[i] = i;
								if (!ln2.isEnd()) {
									endLnNoteTime[i] = ln2.getPair().getTime();
								}
							}
						}
					}
					//通常ノート
					List<Integer> noteLane = new ArrayList<>(keys.length);
					for (int i = 0; i < lanes; i++) {
						Note n = tl.getNote(i);
						if (n != null && n instanceof NormalNote || ln[i] != -1) {
							noteLane.add(i);
						}
					}
					//7個押し以上が一つでも存在すれば無理押しが来ない譜面は存在しない
					if (noteLane.size() >= 7) {
						isImpossible = true;
						break;
					} else if (noteLane.size() >= 3) {
						int pattern = 0;
						for (int i : noteLane) {
							pattern |= 1 << i;
						}
						originalPatternList.add(pattern);
					}
				}
			}

			// 配置はシードだけで決める。候補の順番を変えると、保存済みのシードが別の配置になる。
			// The seed alone decides the arrangement: reordering the candidates would change what saved seeds mean.
			final java.util.Random rand = new java.util.Random(getSeed());
			final IntArray candidates = isImpossible ? new IntArray() : searchPlayableArrangements(originalPatternList);
			Logger.getGlobal().info("無理押し無し譜面数 : " + candidates.size);

			int[] result = new int[LANES];
			if (candidates.size > 0) {
				int arrangement = candidates.get(rand.nextInt(candidates.size));
				int rest = LANES * (LANES - 1) / 2;
				for (int i = 0; i < LANES - 1; i++, arrangement >>>= 4) {
					result[arrangement & 15] = i;
					rest -= arrangement & 15;
				}
				result[rest] = LANES - 1;
			//無理押しが来ない譜面が存在しない場合は正規か鏡でランダム
			} else {
				final boolean mirror = rand.nextInt(2) == 1;
				for (int i = 0; i < LANES; i++) {
					result[i] = mirror ? LANES - 1 - i : i;
				}
			}
			return result;
		}

		/**
		 * 無理押しが来ない配置を、正規と鏡を除いてすべて探す。
		 * Finds every arrangement without impossible chords, except the original and its mirror.
		 *
		 * @return 元のレーン 0〜7 の移動先を4ビットずつ並べた値。残る1つがレーン 8 の移動先
		 *         / where lanes 0-7 go, four bits each; lane 8 takes the lane left over
		 */
		private static IntArray searchPlayableArrangements(Set<Integer> chords) {
			final int[] patterns = chords.stream().mapToInt(Integer::intValue).toArray();
			final boolean[] impossible = new boolean[1 << LANES];
			for (int lanes = 0; lanes < impossible.length; lanes++) {
				for (int chord : IMPOSSIBLE_CHORDS) {
					impossible[lanes] |= (lanes & chord) == chord;
				}
			}

			final IntArray arrangements = new IntArray();
			final int[] indexes = new int[LANES];
			final int[] laneNumbers = IntStream.range(0, LANES).toArray();
			// Heap のアルゴリズム / Heap's algorithm
			for (int i = 0; i < LANES;) {
				if (indexes[i] < i) {
					swap(laneNumbers, i % 2 == 0 ? 0 : indexes[i], i);
					if (isPlayable(laneNumbers, patterns, impossible) && !isMirror(laneNumbers)) {
						int arrangement = 0;
						for (int lane = LANES - 2; lane >= 0; lane--) {
							arrangement = arrangement << 4 | laneNumbers[lane];
						}
						arrangements.add(arrangement);
					}
					indexes[i]++;
					i = 0;
				} else {
					indexes[i] = 0;
					i++;
				}
			}
			return arrangements;
		}

		private static boolean isPlayable(int[] laneNumbers, int[] patterns, boolean[] impossible) {
			for (int pattern : patterns) {
				int moved = 0;
				for (int rest = pattern; rest != 0; rest &= rest - 1) {
					moved |= 1 << laneNumbers[Integer.numberOfTrailingZeros(rest)];
				}
				if (impossible[moved]) return false;
			}
			return true;
		}

		private static boolean isMirror(int[] laneNumbers) {
			for (int lane = 0; lane < LANES; lane++) {
				if (laneNumbers[lane] != LANES - 1 - lane) return false;
			}
			return true;
		}

		private static int chord(int a, int b, int c) {
			return 1 << a - 1 | 1 << b - 1 | 1 << c - 1;
		}
		
		private static void swap(int[] input, int a, int b) {
			int tmp = input[a];
			input[a] = input[b];
			input[b] = tmp;
		}
	}
}


package bms.player.beatoraja.play;

import bms.model.Mode;

public class LaneProperty {

	/**
	 * 入力キーからレーンへの対応
	 */
	private final int[] keyToLane;

	/**
	 * レーンから入力キー（複数）への対応
	 */
	private final int[][] laneToKey;

	/**
	 * レーンが何個目のスクラッチか
	 */
	private final int[] laneToScratch;

	/**
	 * レーンからスキンに使用する番号への対応
	 */
	private final int[] laneToSkinOffset;

	/**
	 * レーンからプレイヤー番号への対応
	 */
	private final int[] laneToPlayer;

	/**
	 * 各スクラッチを処理する入力キー（2個ずつ）
	 */
	private final int[][] scratchToKey;

	public LaneProperty(Mode mode) {
		switch (mode) {
		case BEAT_5K:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 5 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5,6} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, 0 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 0 };
			scratchToKey = new int[][] { {5,6} };
			break;
		case BEAT_7K:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 7 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5}, {6}, {7,8} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, -1, -1, 0 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 6, 7, 0 };
			scratchToKey = new int[][] { {7,8} };
			break;
		case BEAT_10K:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 5, 6, 7, 8, 9, 10, 11, 11 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5,6}, {7}, {8}, {9}, {10}, {11}, {12,13} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, 0, -1, -1, -1, -1, -1, 1 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 0, 1, 2, 3, 4, 5, 0 };
			scratchToKey = new int[][] { {5,6}, {12,13} };
			break;
		case BEAT_14K:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 7, 8, 9, 10, 11, 12, 13, 14, 15, 15 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5}, {6}, {7,8}, {9}, {10}, {11}, {12}, {13}, {14}, {15}, {16,17} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, -1, -1, 0, -1, -1, -1, -1, -1, -1, -1, 1 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 6, 7, 0, 1, 2, 3, 4, 5, 6, 7, 0 };
			scratchToKey = new int[][] { {7,8}, {16,17} };
			break;
		case POPN_9K:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 8 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5}, {6}, {7}, {8} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, -1, -1, -1, -1 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 };
			scratchToKey = new int[][] { };
			break;
		case KEYBOARD_24K:
			keyToLane = new int[26];
			laneToKey = new int[26][1];
			laneToScratch = new int[26];
			laneToSkinOffset = new int[26];
			for (int i=0; i<26; i++) {
				keyToLane[i] = i;
				laneToKey[i][0] = i;
				laneToScratch[i] = -1;
				laneToSkinOffset[i] = i + 1;
			}
			scratchToKey = new int[][] { };
			break;
		case KEYBOARD_24K_DOUBLE:
			keyToLane = new int[52];
			laneToKey = new int[52][1];
			laneToScratch = new int[52];
			laneToSkinOffset = new int[52];
			for (int i=0; i<52; i++) {
				keyToLane[i] = i;
				laneToKey[i][0] = i;
				laneToScratch[i] = -1;
				laneToSkinOffset[i] = i % 26 + 1;
			}
			scratchToKey = new int[][] { };
			break;
		default:
			keyToLane = new int[] { 0, 1, 2, 3, 4, 5, 6, 7, 7 };
			laneToKey = new int[][] { {0}, {1}, {2}, {3}, {4}, {5}, {6}, {7,8} };
			laneToScratch = new int[] { -1, -1, -1, -1, -1, -1, -1, 0 };
			laneToSkinOffset = new int[] { 1, 2, 3, 4, 5, 6, 7, 0 };
			scratchToKey = new int[][] { {7,8} };
			break;
		}
		laneToPlayer = new int[mode.key];
		for(int i = 0; i < mode.key; i++) {
			laneToPlayer[i] = i / (mode.key / mode.player);
		}
	}

	public int[] getKeyLaneAssign() {
		return keyToLane;
	}

	public int[][] getLaneKeyAssign() {
		return laneToKey;
	}

	public int[] getLaneScratchAssign() {
		return laneToScratch;
	}

	public int[] getLaneSkinOffset() {
		return laneToSkinOffset;
	}

	public int[] getLanePlayer() {
		return laneToPlayer;
	}

	public int[][] getScratchKeyAssign() {
		return scratchToKey;
	}

	/**
	 * 1P と 2P の入力キーを入れ替える(LR2 の #FLIPSIDE)。1P の入力キーで 2P のレーンを、2P の入力キーで 1P のレーンを操作する。
	 * レーン・スキン上の位置・プレイヤー番号は変えない。
	 *
	 * <p>
	 * 入力キーは前半が 1P、後半が 2P で同じ数ずつ並んでいる前提。既に持っている配列の中身を書き換えるので、
	 * このオブジェクトを参照している入力処理にもそのまま反映される。
	 * </p>
	 *
	 * @return 入れ替えたか。2 人用のモードでなければ何もしない
	 */
	public boolean swapPlayerSides() {
		final int keys = keyToLane.length;
		if (keys % 2 != 0 || laneToPlayer.length == 0 || laneToPlayer[laneToPlayer.length - 1] != 1) {
			return false;
		}
		final int half = keys / 2;
		final int[] original = keyToLane.clone();
		for (int key = 0; key < keys; key++) {
			keyToLane[key] = original[swapKey(key, half)];
		}
		for (int[] keysOfLane : laneToKey) {
			for (int i = 0; i < keysOfLane.length; i++) {
				keysOfLane[i] = swapKey(keysOfLane[i], half);
			}
		}
		for (int[] keysOfScratch : scratchToKey) {
			for (int i = 0; i < keysOfScratch.length; i++) {
				keysOfScratch[i] = swapKey(keysOfScratch[i], half);
			}
		}
		return true;
	}

	private static int swapKey(int key, int half) {
		return key < half ? key + half : key - half;
	}
}

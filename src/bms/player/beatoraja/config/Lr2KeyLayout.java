package bms.player.beatoraja.config;

import bms.player.beatoraja.skin.SkinProperty;

/**
 * LR2 のキーコンフィグスキンのページとボタンが、どのモードのどの行を指すか
 */
final class Lr2KeyLayout {

	/** ページ(0: 7KEY, 1: 9KEY, 2: 5KEY)ごとの割り当て対象ボタン。並びは選択中キー画像(140-142)のコマ順(先頭の NONE を除く) */
	private static final int[][] PAGE_BUTTONS = {
			{ 101, 102, 103, 104, 105, 106, 107, 110, 111, 112, 113,
					121, 122, 123, 124, 125, 126, 127, 130, 131, 132, 133 },
			{ 101, 102, 103, 104, 105, 106, 107, 108, 109, 112, 113 },
			{ 101, 102, 103, 104, 105, 110, 111, 112, 113, 121, 122, 123, 124, 125, 130, 131, 132, 133 } };
	/** モードごとの 1 プレイヤーあたりの鍵盤数(24KEYS 系は LR2 に対応ページがないので 0) */
	private static final int[] KEYS = { 5, 7, 9, 5, 7, 0, 0 };

	private Lr2KeyLayout() {
	}

	/**
	 * モード({@link KeyModes#NAMES} の index) に対応する LR2 のページ(0: 7KEY, 1: 9KEY, 2: 5KEY)。対応するページがないとき -1
	 */
	static int page(int mode) {
		return switch (mode) {
			case 1, 4 -> 0;
			case 2 -> 1;
			case 0, 3 -> 2;
			default -> -1;
		};
	}

	/**
	 * LR2 の割り当て対象ボタン(101-113, 121-133)が指す行({@link KeyModes#KEYS} の index)を返す。
	 * 今のモードで使わないボタンは -1。
	 * シングルプレイのモードでは 1P 側のボタンだけを使う。独立した 2P 側を編集中は 2P 側のボタンだけを使う。
	 */
	static int row(int mode, boolean rightSide, int button) {
		final int player, code;
		if (button >= SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 && button <= SkinProperty.BUTTON_KEYCONFIG_1P_SELECT) {
			player = 0;
			code = button - SkinProperty.BUTTON_KEYCONFIG_1P_KEY1 + 1;
		} else if (button >= SkinProperty.BUTTON_KEYCONFIG_2P_KEY1 && button <= SkinProperty.BUTTON_KEYCONFIG_2P_SELECT) {
			player = 1;
			code = button - SkinProperty.BUTTON_KEYCONFIG_2P_KEY1 + 1;
		} else {
			return -1;
		}
		if (mode < 0 || mode >= KEYS.length || KEYS[mode] == 0) return -1;
		final boolean doublePlay = mode == 3 || mode == 4;
		if (!doublePlay && player != (rightSide ? 1 : 0)) return -1;
		final int rows = KeyModes.INDICES[mode].length;
		if (code == 12) return rows - 2;
		if (code == 13) return rows - 1;
		final int keys = KEYS[mode];
		final boolean scratch = mode != 2;
		final int local;
		if (code >= 1 && code <= keys) {
			local = code - 1;
		} else if (scratch && (code == 10 || code == 11)) {
			local = keys + code - 10;
		} else {
			return -1;
		}
		return (doublePlay ? player * (keys + 2) : 0) + local;
	}

	/**
	 * 行を指すボタンを返す。なければ 0
	 *
	 * @param preferred 同じ行に複数のボタンがあるときに優先するボタン(START/SELECT は 1P 側と 2P 側にある)
	 */
	static int buttonOf(int mode, boolean rightSide, int row, int preferred) {
		if (preferred != 0 && row(mode, rightSide, preferred) == row) {
			return preferred;
		}
		int page = page(mode);
		if (page < 0) return 0;
		for (int button : PAGE_BUTTONS[page]) {
			if (row(mode, rightSide, button) == row) return button;
		}
		return 0;
	}

	/** ページのコマ順で current の前後にある、今のモードで使うボタンを返す。なければ 0 */
	static int nextButton(int mode, boolean rightSide, int current, int direction) {
		int[] buttons = PAGE_BUTTONS[page(mode)];
		int position = -1;
		for (int i = 0; i < buttons.length; i++) {
			if (buttons[i] == current) position = i;
		}
		for (int i = 1; i <= buttons.length; i++) {
			int next = Math.floorMod(position + (direction >= 0 ? i : -i), buttons.length);
			if (position < 0 && direction < 0) next = Math.floorMod(-i, buttons.length);
			if (row(mode, rightSide, buttons[next]) >= 0) {
				return buttons[next];
			}
		}
		return 0;
	}

	/** current を選んでいるときの、ページ・選択中キー・割り当て対象ボタンの画像 index。表示しないときは Integer.MIN_VALUE */
	static int imageIndex(int mode, boolean rightSide, int current, int id) {
		int page = page(mode);
		if (id == SkinProperty.BUTTON_KEYCONFIG_MODE) {
			return page >= 0 ? page : Integer.MIN_VALUE;
		}
		if (id >= SkinProperty.BUTTON_KEYCONFIG_CURSOR_7KEY && id <= SkinProperty.BUTTON_KEYCONFIG_CURSOR_5KEY) {
			if (page != id - SkinProperty.BUTTON_KEYCONFIG_CURSOR_7KEY) return Integer.MIN_VALUE;
			int[] buttons = PAGE_BUTTONS[page];
			for (int i = 0; i < buttons.length; i++) {
				if (buttons[i] == current) return i + 1;
			}
			return 0;
		}
		if (row(mode, rightSide, id) < 0) return Integer.MIN_VALUE;
		return id == current ? 1 : 0;
	}
}

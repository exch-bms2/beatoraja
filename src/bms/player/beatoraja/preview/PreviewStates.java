package bms.player.beatoraja.preview;

import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.SkinType;

/**
 * スキン種別ごとのデモ画面。デモ画面は本物の画面クラスを継承する(スキンの値は画面クラスで判定しているため)。
 */
public final class PreviewStates {

	private PreviewStates() {
	}

	/** デモ画面があるか。ない種別は従来どおりスキン選択画面の上で表示する */
	public static boolean supports(SkinType type) {
		return type == SkinType.DECIDE;
	}

	static MainState create(MainController main, PreviewContext context, SkinType type) {
		return switch (type) {
			case DECIDE -> new DemoMusicDecide(main, context);
			default -> throw new IllegalArgumentException("No preview state for " + type);
		};
	}
}

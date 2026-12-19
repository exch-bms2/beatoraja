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
		return switch (type) {
			case KEY_CONFIG, MUSIC_SELECT, DECIDE, RESULT, COURSE_RESULT -> true;
			// BATTLE は SP の譜面を左右に複製して見せる。左右に並べるモードがない 9KEYS BATTLE は従来どおり
			default -> type.isPlay() && type.getMode() != null && (!type.isBattle() || type.getMode() != type.getLaneMode());
		};
	}

	static MainState create(MainController main, PreviewContext context, SkinType type) {
		return switch (type) {
			case KEY_CONFIG -> new DemoKeyConfiguration(main, context);
			case MUSIC_SELECT -> new DemoMusicSelector(main, context);
			case DECIDE -> new DemoMusicDecide(main, context);
			case RESULT -> new DemoMusicResult(main, context, PreviewFixtures.result(context.resource()));
			case COURSE_RESULT -> new DemoCourseResult(main, context, PreviewFixtures.courseResult(context.resource()));
			default -> {
				if (!supports(type)) {
					throw new IllegalArgumentException("No preview state for " + type);
				}
				yield new DemoBMSPlayer(main, context, type);
			}
		};
	}
}

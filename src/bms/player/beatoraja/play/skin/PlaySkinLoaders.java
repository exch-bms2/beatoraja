package bms.player.beatoraja.play.skin;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;

/** プレイ画面のスキンの読み込み処理 */
public final class PlaySkinLoaders implements ScreenSkinLoaders {
	@Override
	public boolean supports(SkinType type) {
		return type.isPlay();
	}

	@Override
	public JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader) {
		return new JsonPlaySkinObjectLoader(loader);
	}

	@Override
	public LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config) {
		return switch (type) {
			case PLAY_5KEYS, PLAY_7KEYS, PLAY_9KEYS, PLAY_10KEYS, PLAY_14KEYS, PLAY_5KEYS_BATTLE, PLAY_7KEYS_BATTLE ->
					new LR2PlaySkinLoader(type, src, config);
			default -> null;
		};
	}
}

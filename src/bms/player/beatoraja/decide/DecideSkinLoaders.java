package bms.player.beatoraja.decide;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;

/** 決定画面のスキンの読み込み処理 */
public final class DecideSkinLoaders implements ScreenSkinLoaders {
	@Override
	public boolean supports(SkinType type) {
		return type == SkinType.DECIDE;
	}

	@Override
	public JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader) {
		return new JsonDecideSkinObjectLoader(loader);
	}

	@Override
	public LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config) {
		return new LR2DecideSkinLoader(src, config);
	}
}

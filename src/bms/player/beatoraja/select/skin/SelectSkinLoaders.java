package bms.player.beatoraja.select.skin;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.json.ListSource;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;
import java.util.Map;

/** 選曲画面のスキンの読み込み処理 */
public final class SelectSkinLoaders implements ScreenSkinLoaders {
	@Override
	public boolean supports(SkinType type) {
		return type == SkinType.MUSIC_SELECT;
	}

	@Override
	public JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader) {
		return new JsonSelectSkinObjectLoader(loader);
	}

	@Override
	public LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config) {
		return new LR2SelectSkinLoader(src, config);
	}

	@Override
	public Map<String, ListSource> listSources() {
		return Map.of("select.bars", new BarListSource());
	}
}

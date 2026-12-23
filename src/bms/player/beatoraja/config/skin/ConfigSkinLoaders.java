package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.skin.ScreenSkinLoaders;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkinObjectLoader;
import bms.player.beatoraja.skin.json.ListSource;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;
import java.util.Map;

/** キー設定画面とスキン選択画面のスキンの読み込み処理。画面のない SOUND SET と THEME も受け持つ */
public final class ConfigSkinLoaders implements ScreenSkinLoaders {
	@Override
	public boolean supports(SkinType type) {
		return switch (type) {
			case KEY_CONFIG, SKIN_SELECT, SOUND_SET, THEME -> true;
			default -> false;
		};
	}

	@Override
	public JsonSkinObjectLoader<?> createJsonLoader(SkinType type, JSONSkinLoader loader) {
		return type == SkinType.SKIN_SELECT ? new JsonSkinConfigurationSkinObjectLoader(loader)
				: new JsonKeyConfigurationSkinObjectLoader(loader);
	}

	@Override
	public LR2SkinCSVLoader<?> createLr2Loader(SkinType type, Resolution src, Config config) {
		return switch (type) {
			case KEY_CONFIG -> new LR2KeyConfigSkinLoader(src, config);
			case SKIN_SELECT -> new LR2SkinSelectSkinLoader(src, config);
			default -> null;
		};
	}

	@Override
	public Map<String, ListSource> listSources() {
		return Map.of("keyconfig.keys", new KeyListSource());
	}
}

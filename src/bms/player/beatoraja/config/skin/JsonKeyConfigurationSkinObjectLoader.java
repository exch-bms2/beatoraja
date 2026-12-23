package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.json.*;

public class JsonKeyConfigurationSkinObjectLoader extends JsonSkinObjectLoader<KeyConfigurationSkin> {

	public JsonKeyConfigurationSkinObjectLoader(JSONSkinLoader loader) {
		super(loader);
	}

	@Override
	public KeyConfigurationSkin getSkin(SkinHeader header) {
		return new KeyConfigurationSkin(header);
	}

}

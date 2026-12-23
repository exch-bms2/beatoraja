package bms.player.beatoraja.result.skin;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.json.*;

public class JsonResultSkinObjectLoader extends JsonSkinObjectLoader<MusicResultSkin> {

	public JsonResultSkinObjectLoader(JSONSkinLoader loader) {
		super(loader);
	}

	@Override
	public MusicResultSkin getSkin(SkinHeader header) {
		return new MusicResultSkin(header);
	}
}

package bms.player.beatoraja.decide;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.json.*;

public class JsonDecideSkinObjectLoader extends JsonSkinObjectLoader<MusicDecideSkin> {

	public JsonDecideSkinObjectLoader(JSONSkinLoader loader) {
		super(loader);
	}

	@Override
	public MusicDecideSkin getSkin(SkinHeader header) {
		return new MusicDecideSkin(header);
	}

}

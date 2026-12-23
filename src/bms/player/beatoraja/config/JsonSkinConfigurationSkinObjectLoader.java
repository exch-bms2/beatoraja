package bms.player.beatoraja.config;

import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.json.*;

import java.nio.file.Path;

public class JsonSkinConfigurationSkinObjectLoader extends JsonSkinObjectLoader<SkinConfigurationSkin> {

	public JsonSkinConfigurationSkinObjectLoader(JSONSkinLoader loader) {
		super(loader);
	}

	@Override
	public SkinConfigurationSkin getSkin(SkinHeader header) {
		return new SkinConfigurationSkin(header);
	}

	@Override
	public SkinObject loadSkinObject(SkinConfigurationSkin skin, JsonSkin.Skin sk, JsonSkin.Destination dst, Path p) {
		SkinObject obj = super.loadSkinObject(skin, sk, dst, p);
		if (obj != null) {
			return obj;
		}
		return sk.skinpreview != null && dst.id.equals(sk.skinpreview.id) ? new SkinPreview() : null;
	}

}

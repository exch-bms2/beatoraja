package bms.player.beatoraja.config.skin;

import bms.player.beatoraja.config.SkinConfiguration;
import bms.player.beatoraja.config.SkinPreview;
import bms.player.beatoraja.skin.property.StringWriter;
import bms.player.beatoraja.skin.SkinPropertyMapper;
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

	@Override
	protected void loadSettings(SkinConfigurationSkin skinSelect, JsonSkin.Skin sk) {
		if (sk.skinSelect == null) return;
		skinSelect.setCustomOffsetStyle(sk.skinSelect.customOffsetStyle);
		skinSelect.setDefaultSkinType(sk.skinSelect.defaultCategory);
		skinSelect.setSampleBMS(sk.skinSelect.customBMS);
		if (sk.skinSelect.customPropertyCount > 0) {
			skinSelect.setCustomPropertyCount(sk.skinSelect.customPropertyCount);
		} else {
			int count = 0;
			for (JsonSkin.Image image : sk.image) {
				if (image.act != null && SkinPropertyMapper.isSkinCustomizeButton(image.act.getEventId())) {
					int index = SkinPropertyMapper.getSkinCustomizeIndex(image.act.getEventId());
					if (count <= index)
						count = index + 1;
				}
			}
			for (JsonSkin.ImageSet imageSet : sk.imageset) {
				if (imageSet.act != null && SkinPropertyMapper.isSkinCustomizeButton(imageSet.act.getEventId())) {
					int index = SkinPropertyMapper.getSkinCustomizeIndex(imageSet.act.getEventId());
					if (count <= index)
						count = index + 1;
				}
			}
			skinSelect.setCustomPropertyCount(count);
		}
	}

	@Override
	protected StringWriter settingWriter(int index) {
		return SkinConfiguration.settingWriter(index);
	}
}

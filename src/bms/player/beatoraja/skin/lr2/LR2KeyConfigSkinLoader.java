package bms.player.beatoraja.skin.lr2;

import java.io.IOException;

import com.badlogic.gdx.utils.IntIntMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfigurationSkin;
import bms.player.beatoraja.skin.SkinHeader;

/**
 * LR2キーコンフィグスキンローダー
 */
public class LR2KeyConfigSkinLoader extends LR2SkinCSVLoader<KeyConfigurationSkin> {

	public LR2KeyConfigSkinLoader(Resolution src, final Config c) {
		super(src, c);
	}

	public KeyConfigurationSkin loadSkin(MainState state, SkinHeader header, IntIntMap option) throws IOException {
		KeyConfigurationSkin skin = new KeyConfigurationSkin(header);
		skin.setLr2Layout(true);
		return this.loadSkin(skin, state, option);
	}
}

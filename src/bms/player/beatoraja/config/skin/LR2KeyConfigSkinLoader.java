package bms.player.beatoraja.config.skin;

import java.io.IOException;

import com.badlogic.gdx.utils.IntIntMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.lr2.*;
import bms.player.beatoraja.util.Resolution;

/**
 * LR2キーコンフィグスキンローダー
 */
public class LR2KeyConfigSkinLoader extends LR2SkinCSVLoader<KeyConfigurationSkin> {

	public LR2KeyConfigSkinLoader(Resolution src, final Config c) {
		super(src, c);
	}

	/**
	 * LR2 の仕様書(button.txt)どおり、-1 はパネルが開いていないときだけ、0 は常に有効とする。
	 * RED_BELT はパネルを閉じるボタンを 0 で定義している。
	 */
	@Override
	protected int panelOfColumn(int column) {
		return column == 0 ? SkinObject.PANEL_ANY : Math.max(column, 0);
	}

	public KeyConfigurationSkin loadSkin(MainState state, SkinHeader header, IntIntMap option) throws IOException {
		KeyConfigurationSkin skin = new KeyConfigurationSkin(header);
		skin.setLr2Layout(true);
		return this.loadSkin(skin, state, option);
	}
}

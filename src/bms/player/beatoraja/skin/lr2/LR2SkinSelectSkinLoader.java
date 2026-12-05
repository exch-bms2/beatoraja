package bms.player.beatoraja.skin.lr2;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.Resolution;
import bms.player.beatoraja.config.SkinConfigurationSkin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinPropertyMapper;

import java.io.IOException;

import com.badlogic.gdx.utils.IntIntMap;

/**
 * LR2スキンセレクトスキン読み込み用クラス
 * 
 * @author exch
 */
public class LR2SkinSelectSkinLoader extends LR2SkinCSVLoader<SkinConfigurationSkin> {

	public LR2SkinSelectSkinLoader(final Resolution src, final Config c) {
		super(src, c);

		addCommandWord(new CommandWord("SAMPLEBMS") {
			@Override
			public void execute(String[] str) {
				skin.setSampleBMS(new String[] {str[1]});
			}
		});
	}

	public SkinConfigurationSkin loadSkin(MainState selector, SkinHeader header, IntIntMap option) throws IOException {
		SkinConfigurationSkin skin = this.loadSkin(new SkinConfigurationSkin(header), selector, option);
		skin.setCustomPropertyCount(countCustomPropertyButtons(skin.getAllSkinObjects()));
		return skin;
	}

	/**
	 * スキンカスタマイズボタンのクリックイベントから、必要なカスタムプロパティ数を求める。
	 * クリックイベントを持たないオブジェクトは無視する。
	 */
	static int countCustomPropertyButtons(SkinObject[] objects) {
		int count = 0;
		for (SkinObject obj : objects) {
			if (obj == null || obj.getClickevent() == null) {
				continue;
			}
			final int id = obj.getClickeventId();
			if (SkinPropertyMapper.isSkinCustomizeButton(id)) {
				count = Math.max(count, SkinPropertyMapper.getSkinCustomizeIndex(id) + 1);
			}
		}
		return count;
	}
}

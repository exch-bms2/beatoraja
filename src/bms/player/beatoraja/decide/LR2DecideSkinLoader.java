package bms.player.beatoraja.decide;

import java.io.IOException;

import com.badlogic.gdx.utils.IntIntMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.lr2.*;
import bms.player.beatoraja.util.Resolution;

/**
 * LR2ディサイドスキンローダー
 * 
 * @author exch
 */
public class LR2DecideSkinLoader extends LR2SkinCSVLoader<MusicDecideSkin> {

	public LR2DecideSkinLoader(Resolution src, final Config c) {
		super(src, c);
	}

	public MusicDecideSkin loadSkin(MainState decide, SkinHeader header, IntIntMap option) throws IOException {
		return this.loadSkin(new MusicDecideSkin(header), decide, option);
	}
}

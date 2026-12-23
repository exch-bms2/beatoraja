package bms.player.beatoraja.skin;

import bms.player.beatoraja.util.DisposableObject;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.util.Validatable;

import com.badlogic.gdx.graphics.g2d.TextureRegion;

/**
 * スキンのソースイメージ
 * 
 * @author exch
 */
public abstract class SkinSource extends DisposableObject implements Validatable {

	public abstract TextureRegion getImage(long time, MainState state);
}

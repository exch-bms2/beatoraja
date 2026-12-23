package bms.player.beatoraja;

import java.util.Map;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinLoader;
import bms.player.beatoraja.skin.property.StringPropertyFactory;

/**
 * FPSの表示。{@link Skin#PROFILE} を有効にしてビルドすると、メモリとスキンの描画時間も出す。
 *
 * Shows the frame rate, and with {@link Skin#PROFILE} also memory use and the time spent on the skin.
 */
final class DebugOverlay {

	private static final boolean DEBUG = Skin.PROFILE;
	private static final int X = 10;

	private boolean visible;
	private final StringBuilder message = new StringBuilder();

	void toggle() {
		visible = !visible;
	}

	/**
	 * @param font       読み込めなかったときは null で、何も出さない / null when it could not be loaded; nothing is shown then
	 * @param height     スキンの座標での画面の高さ / screen height in skin coordinates
	 * @param stagefiles 選曲画面のステージファイルの画像 / the stage file images of music selection
	 */
	void render(SpriteBatch sprite, BitmapFont font, int height, MainState current, PixmapResourcePool stagefiles) {
		if (!visible || font == null) {
			return;
		}
		sprite.begin();
		font.setColor(Color.CYAN);
		message.setLength(0);
		font.draw(sprite, message.append("FPS ").append(Gdx.graphics.getFramesPerSecond()), X,
				height - 2);
		if(DEBUG) {
			message.setLength(0);
			font.draw(sprite, message.append("Skin Pixmap Images ").append(SkinLoader.getResource().size()), X,
					height - 26);
			message.setLength(0);
			font.draw(sprite, message.append("Total Memory Used(MB) ").append(Runtime.getRuntime().totalMemory() / (1024 * 1024)), X,
					height - 50);
			message.setLength(0);
			font.draw(sprite, message.append("Total Free Memory(MB) ").append(Runtime.getRuntime().freeMemory() / (1024 * 1024)), X,
					height - 74);
			message.setLength(0);
			font.draw(sprite, message.append("Max Sprite In Batch ").append(sprite.maxSpritesInBatch), X,
					height - 98);
			message.setLength(0);
			font.draw(sprite, message.append("Skin Pixmap Resource Size ").append(SkinLoader.getResource().size()), X,
					height - 122);
			message.setLength(0);
			font.draw(sprite, message.append("Stagefile Pixmap Resource Size ").append(stagefiles.size()), X,
					height - 146);
			message.setLength(0);
			font.draw(sprite, message.append("Sort ID ").append(StringPropertyFactory.getStringProperty(61).get(current)), X,
					height - 170);
			if (current.getSkin() != null) {
				message.setLength(0);
				font.draw(sprite, message.append("Skin Prepare Time ").append(current.getSkin().pcntPrepare), X,
						height - 194);
				message.setLength(0);
				font.draw(sprite, message.append("Skin Draw Time ").append(current.getSkin().pcntDraw), X,
						height - 218);
				var i = 0;
				var l = current.getSkin().pcntmap.keySet().stream().mapToInt(c->c.getSimpleName().length()).max().orElse(1);
				var f = "%" + l + "s";
				message.setLength(0);
				message.append(String.format(f,"SkinObject")).append(" num // prepare cur/avg/max // draw cur/avg/max");
				font.draw(sprite, message, X, height - 242);
				var entrys = current.getSkin().pcntmap.entrySet().stream()
						.sorted((e1,e2) -> e1.getKey().getSimpleName().compareTo(e2.getKey().getSimpleName()))
						.toList();
				for (Map.Entry<Class, long[]> e : entrys) {
					message.setLength(0);
					message.append(String.format(f,e.getKey().getSimpleName())).append(" ")
							.append(e.getValue()[0]).append(" // ")
							.append(e.getValue()[1]/100).append(" / ")
							.append(e.getValue()[2]/100000).append(" / ")
							.append(e.getValue()[3]/100).append(" // ")
							.append(e.getValue()[4]/100).append(" / ")
							.append(e.getValue()[5]/100000).append(" / ")
							.append(e.getValue()[6]/100);
					font.draw(sprite, message, X, height - (266 + i * 24));
					i++;
				}
			}
		}
		sprite.end();
	}
}

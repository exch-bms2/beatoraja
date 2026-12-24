package bms.player.beatoraja.config;

import java.util.logging.Logger;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer.ShapeType;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.GdxRuntimeException;

import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.controller.BMKeys;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.text.SystemFontFactory;

/**
 * キーコンフィグとショートカット編集の、文字だけの画面。スキンが描かないときに使う
 */
final class PlainKeyConfigView {

	private BitmapFont font;
	private final ShapeRenderer shape;

	/**
	 * キー割り当ての画面に表示する内容
	 *
	 * @param keys 行の名前
	 * @param indices 行が指す割り当て番号
	 * @param cursor 選択中の行
	 * @param top 先頭に表示する行
	 * @param waiting 入力待ちか
	 * @param device 最後に操作した機器
	 * @param result 最後の操作の結果。なければ空文字
	 */
	record KeyList(String mode, String[] keys, int[] indices, int cursor, int top, boolean waiting,
			String musicSelectInput, String device, String result) {
	}

	PlainKeyConfigView(String fontPath, Skin skin) {
		try {
			// 機器名などシステムフォントにない文字は、必要になったとき代替フォントから作る。
			// Characters the system font lacks (device names, ...) are built from the fallback fonts on demand.
			FreeTypeFontParameter parameter = new FreeTypeFontParameter();
			parameter.size = (int) (20 * skin.getScaleY());
			font = SystemFontFactory.createFont(Gdx.files.internal(fontPath), parameter);
		} catch (GdxRuntimeException e) {
			Logger.getGlobal().severe("Font読み込み失敗");
		}
		if (font == null) {
			font = new BitmapFont();
		}
		shape = new ShapeRenderer();
	}

	void drawKeys(SpriteBatch sprite, Skin skin, KeyAssignments assignments, KeyList list) {
		final float scaleX = (float) skin.getScaleX();
		final float scaleY = (float) skin.getScaleY();
		final boolean controller2 = assignments.getControllers().length > 1;
		sprite.begin();
		font.setColor(Color.CYAN);
		font.draw(sprite, "<-- " + list.mode + " -->", 80 * scaleX, 650 * scaleY);
		font.setColor(Color.YELLOW);
		font.draw(sprite, "Keyboard", 180 * scaleX, 620 * scaleY);
		font.draw(sprite, "Controller1", 330 * scaleX, 620 * scaleY);
		font.draw(sprite, "MIDI", 630 * scaleX, 620 * scaleY);
		font.setColor(Color.ORANGE);
		font.draw(sprite, "Music Select Input (press [1] to change) :   ", 750 * scaleX, 620 * scaleY);
		font.draw(sprite, list.musicSelectInput, 780 * scaleX, 590 * scaleY);

		font.draw(sprite, "Controller 1 ([2] Next / [4] Select by press)", 750 * scaleX, 500 * scaleY);
		font.draw(sprite, assignments.getControllers()[0].getName(), 780 * scaleX, 470 * scaleY);
		if (controller2) {
			font.setColor(Color.YELLOW);
			font.draw(sprite, "Controller2", 480 * scaleX, 620 * scaleY);
			font.setColor(Color.ORANGE);
			font.draw(sprite, "Controller 2 ([3] Next / [5] Select by press)", 750 * scaleX, 300 * scaleY);
			font.draw(sprite, assignments.getControllers()[1].getName(), 780 * scaleX, 270 * scaleY);
		}

		font.draw(sprite, "[7] Restore to Default (Keyboard)", 750 * scaleX, 150 * scaleY);
		font.draw(sprite, "[8] Restore to Default (Controller)", 750 * scaleX, 120 * scaleY);
		font.draw(sprite, "[9] Restore to Default (MIDI)", 750 * scaleX, 90 * scaleY);
		font.draw(sprite, "[0] Shortcut Keys", 750 * scaleX, 60 * scaleY);
		if (!list.result.isEmpty()) {
			font.setColor(list.waiting ? Color.YELLOW : Color.WHITE);
			font.draw(sprite, list.device, 750 * scaleX, 420 * scaleY, 0, list.device.length(),
					500 * scaleX, Align.left, false, "...");
			font.draw(sprite, list.result, 750 * scaleX, 390 * scaleY);
			if (list.waiting) font.draw(sprite, "Waiting for input (Esc to cancel)", 750 * scaleX, 360 * scaleY);
		}
		sprite.end();

		for (int i = list.top; i < list.keys.length; i++) {
			final int y = 576 - (i - list.top) * 24;
			if (i == list.cursor) {
				shape.begin(ShapeType.Filled);
				shape.setColor(list.waiting ? Color.RED : Color.BLUE);
				shape.rect(200 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.rect(350 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.rect(650 * scaleX, y * scaleY, 80 * scaleX, 24 * scaleY);
				shape.end();
			}
			final int index = list.indices[i];
			final int key = assignments.getKey(index);
			final float textY = (y + 22) * scaleY;
			sprite.begin();
			font.setColor(Color.WHITE);
			font.draw(sprite, list.keys[i], 50 * scaleX, textY);
			font.draw(sprite, assignments.getMouseScratchText(index, key != -1 ? KeyAssignments.keyName(key) : "----"),
					202 * scaleX, textY);
			font.draw(sprite, buttonText(assignments, 0, index), 352 * scaleX, textY);
			if (controller2) {
				font.draw(sprite, buttonText(assignments, 1, index), 502 * scaleX, textY);
			}
			final var midi = assignments.getMidi(index);
			font.draw(sprite, midi != null ? midi.toString() : "----", 652 * scaleX, textY);
			sprite.end();
		}
	}

	private static String buttonText(KeyAssignments assignments, int device, int index) {
		final int button = assignments.getButton(device, index);
		return button != -1 ? BMKeys.toString(button) : "----";
	}

	void drawShortcuts(SpriteBatch sprite, Skin skin, ShortcutEditor shortcuts, PlayerConfig config) {
		final float scaleX = (float) skin.getScaleX();
		final float scaleY = (float) skin.getScaleY();
		sprite.begin();
		font.setColor(Color.CYAN);
		font.draw(sprite, "Shortcut Keys", 80 * scaleX, 650 * scaleY);
		font.draw(sprite, shortcuts.getPosition(), 1010 * scaleX, 650 * scaleY);
		for (int line = 0; shortcuts.hasRow(line); line++) {
			final float y = (590 - line * 39) * scaleY;
			font.setColor(shortcuts.isSelected(line) ? Color.YELLOW : Color.WHITE);
			font.draw(sprite, (shortcuts.isSelected(line) ? "> " : "   ") + shortcuts.getLabel(line), 80 * scaleX, y);
			font.draw(sprite, shortcuts.getBinding(line, config), 570 * scaleX, y);
			font.draw(sprite, shortcuts.getScope(line), 855 * scaleX, y);
		}
		font.setColor(Color.WHITE);
		font.draw(sprite, shortcuts.getStatus(), 80 * scaleX, 175 * scaleY);
		font.draw(sprite, "[Enter] Assign   [Delete] Disable   [Left] Default   [Right] Reset all   [Esc] Back",
				80 * scaleX, 112 * scaleY);
		font.draw(sprite, "Open KeyConfig: Ctrl+6 (fixed fallback)", 80 * scaleX, 78 * scaleY);
		sprite.end();
	}

	void dispose() {
		font.dispose();
		shape.dispose();
	}
}

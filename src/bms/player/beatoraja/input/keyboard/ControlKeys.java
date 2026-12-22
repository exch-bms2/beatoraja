package bms.player.beatoraja.input.keyboard;

import com.badlogic.gdx.Input.Keys;

/** キーボードの制御キー */
public enum ControlKeys {
	NUM0(0, Keys.NUM_0, true),
	NUM1(1, Keys.NUM_1, true),
	NUM2(2, Keys.NUM_2, true),
	NUM3(3, Keys.NUM_3, true),
	NUM4(4, Keys.NUM_4, true),
	NUM5(5, Keys.NUM_5, true),
	NUM6(6, Keys.NUM_6, true),
	NUM7(7, Keys.NUM_7, true),
	NUM8(8, Keys.NUM_8, true),
	NUM9(9, Keys.NUM_9, true),
	
	F1(10, Keys.F1, false),
	F2(11, Keys.F2, false),
	F3(12, Keys.F3, false),
	F4(13, Keys.F4, false),
	F5(14, Keys.F5, false),
	F6(15, Keys.F6, false),
	F7(16, Keys.F7, false),
	F8(17, Keys.F8, false),
	F9(18, Keys.F9, false),
	F10(19, Keys.F10, false),
	F11(20, Keys.F11, false),
	F12(21, Keys.F12, false),
	
	UP(22, Keys.UP, false),
	DOWN(23, Keys.DOWN, false),
	LEFT(24, Keys.LEFT, false),
	RIGHT(25, Keys.RIGHT, false),
	
	ENTER(26, Keys.ENTER, true),
	DEL(27, Keys.FORWARD_DEL, false),
	ESCAPE(28, Keys.ESCAPE, false),
	;
	
	public final int id;
	
	public final int keycode;
	
	public final boolean text;
	
	private ControlKeys(int id, int keycode, boolean text) {
		this.id = id;
		this.keycode = keycode;
		this.text = text;
	}
}

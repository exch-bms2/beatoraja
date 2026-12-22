package bms.player.beatoraja.input.controller;

/** 専用コントローラーのボタン・軸の番号 */
public class BMKeys {

	public static final int BUTTON_1 = 0;
	public static final int BUTTON_2 = 1;
	public static final int BUTTON_3 = 2;
	public static final int BUTTON_4 = 3;
	public static final int BUTTON_5 = 4;
	public static final int BUTTON_6 = 5;
	public static final int BUTTON_7 = 6;
	public static final int BUTTON_8 = 7;
	public static final int BUTTON_9 = 8;
	public static final int BUTTON_10 = 9;
	public static final int BUTTON_11 = 10;
	public static final int BUTTON_12 = 11;
	public static final int BUTTON_13 = 12;
	public static final int BUTTON_14 = 13;
	public static final int BUTTON_15 = 14;
	public static final int BUTTON_16 = 15;
	public static final int BUTTON_17 = 16;
	public static final int BUTTON_18 = 17;
	public static final int BUTTON_19 = 18;
	public static final int BUTTON_20 = 19;
	public static final int BUTTON_21 = 20;
	public static final int BUTTON_22 = 21;
	public static final int BUTTON_23 = 22;
	public static final int BUTTON_24 = 23;
	public static final int BUTTON_25 = 24;
	public static final int BUTTON_26 = 25;
	public static final int BUTTON_27 = 26;
	public static final int BUTTON_28 = 27;
        public static final int HAT1_LEFT = 28;
        public static final int HAT1_TOP = 29;
        public static final int HAT1_RIGHT = 30;
        public static final int HAT1_BOTTOM = 31;
        public static final int AXIS1_PLUS = 32;
        public static final int AXIS1_MINUS = 33;
        public static final int AXIS2_PLUS = 34;
        public static final int AXIS2_MINUS = 35;
        public static final int AXIS3_PLUS = 36;
        public static final int AXIS3_MINUS = 37;
        public static final int AXIS4_PLUS = 38;
        public static final int AXIS4_MINUS = 39;
        public static final int AXIS5_PLUS = 40;
        public static final int AXIS5_MINUS = 41;
        public static final int AXIS6_PLUS = 42;
        public static final int AXIS6_MINUS = 43;
        public static final int AXIS7_PLUS = 44;
        public static final int AXIS7_MINUS = 45;
        public static final int AXIS8_PLUS = 46;
        public static final int AXIS8_MINUS = 47;
	
	public static final int MAXID = 48;

	/**
	 * 専コンのキーコードに対応したテキスト
	 */
        private static final String[] BMCODE = { "BUTTON 1", "BUTTON 2", "BUTTON 3", "BUTTON 4", "BUTTON 5", "BUTTON 6",
                "BUTTON 7", "BUTTON 8", "BUTTON 9", "BUTTON 10", "BUTTON 11", "BUTTON 12", "BUTTON 13", "BUTTON 14",
                "BUTTON 15", "BUTTON 16", "BUTTON 17", "BUTTON 18", "BUTTON 19", "BUTTON 20", "BUTTON 21", "BUTTON 22",
                "BUTTON 23", "BUTTON 24", "BUTTON 25", "BUTTON 26", "BUTTON 27", "BUTTON 28",
                "HAT 1 LEFT", "HAT 1 TOP", "HAT 1 RIGHT", "HAT 1 BOTTOM",
                "UP (AXIS 1 +)", "DOWN (AXIS 1 -)", "RIGHT (AXIS 2 +)", "LEFT (AXIS 2 -)",
                "AXIS 3 +", "AXIS 3 -", "AXIS 4 +", "AXIS 4 -", "AXIS 5 +", "AXIS 5 -", "AXIS 6 +", "AXIS 6 -", "AXIS 7 +", "AXIS 7 -", "AXIS 8 +", "AXIS 8 -" };

	public static final String toString(int keycode) {
		if (keycode >= 0 && keycode < BMCODE.length) {
			return BMCODE[keycode];
		}
		return "Unknown";
	}
}

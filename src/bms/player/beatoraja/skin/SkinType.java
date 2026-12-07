package bms.player.beatoraja.skin;

import bms.model.Mode;

/**
 * スキンタイプ
 * 
 * @author exch
 */
public enum SkinType {
	
	PLAY_7KEYS(0, "7KEYS", Mode.BEAT_7K),
	PLAY_5KEYS(1, "5KEYS", Mode.BEAT_5K),
	PLAY_14KEYS(2, "14KEYS", Mode.BEAT_14K),
	PLAY_10KEYS(3, "10KEYS", Mode.BEAT_10K),
	PLAY_9KEYS(4, "9KEYS", Mode.POPN_9K),
	MUSIC_SELECT(5, "MUSIC SELECT"),
	DECIDE(6, "DECIDE"),
	RESULT(7, "RESULT"),
	KEY_CONFIG(8, "KEY CONFIG"),
	SKIN_SELECT(9, "SKIN SELECT"),
	SOUND_SET(10, "SOUND SET"),
	THEME(11, "THEME"),
	PLAY_7KEYS_BATTLE(12, "7KEYS BATTLE", Mode.BEAT_7K, Mode.BEAT_14K),
	PLAY_5KEYS_BATTLE(13, "5KEYS BATTLE", Mode.BEAT_5K, Mode.BEAT_10K),
	// 9KEYS を左右に並べたモードはないので、レーンは 9KEYS のまま(プレイでは使わない)
	PLAY_9KEYS_BATTLE(14, "9KEYS BATTLE", Mode.POPN_9K, Mode.POPN_9K),
	COURSE_RESULT(15, "COURSE RESULT"),
	PLAY_24KEYS(16, "24KEYS", Mode.KEYBOARD_24K),
	PLAY_24KEYS_DOUBLE(17, "24KEYS DOUBLE", Mode.KEYBOARD_24K_DOUBLE),
	PLAY_24KEYS_BATTLE(18, "24KEYS BATTLE", Mode.KEYBOARD_24K, Mode.KEYBOARD_24K_DOUBLE),
	;

	/**
	 * スキンタイプのID
	 */
	private final int id;
	/**
	 * 名称
	 */
	private final String name;
	/**
	 * プレイ可能なスキンかどうか
	 */
	private final boolean play;
	/**
	 * プレイモード(譜面のキーモード)。BATTLE では変換前の SP のモード
	 */
	private final Mode mode;
	/**
	 * スキンのレーン配置のモード。BATTLE では 1P/2P を左右に並べたモード、それ以外は {@link #mode} と同じ
	 */
	private final Mode laneMode;
	/**
	 * バトルモードかどうか
	 */
	private final boolean battle;

	private SkinType(int id, String name) {
		this.id = id;
		this.name = name;
		this.play = false;
		this.mode = null;
		this.laneMode = null;
		this.battle = false;
	}

	private SkinType(int id, String name, Mode mode) {
		this(id, name, mode, mode, false);
	}

	private SkinType(int id, String name, Mode mode, Mode laneMode) {
		this(id, name, mode, laneMode, true);
	}

	private SkinType(int id, String name, Mode mode, Mode laneMode, boolean battle) {
		this.id = id;
		this.name = name;
		this.play = true;
		this.mode = mode;
		this.laneMode = laneMode;
		this.battle = battle;
	}

	public int getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public boolean isPlay() {
		return play;
	}

	public Mode getMode() {
		return mode;
	}

	/**
	 * スキンのレーン配置のモード。プレイ中の譜面(変換後)のモードと一致する
	 */
	public Mode getLaneMode() {
		return laneMode;
	}

	public boolean isBattle() {
		return battle;
	}

	/**
	 * プレイ中の譜面のモードに合うプレイスキンの種類を返す。
	 *
	 * @param laneMode プレイ中の譜面(変換後)のモード
	 * @param battle BATTLE でプレイしているか
	 * @return 合う種類。なければ null
	 */
	public static SkinType getPlaySkinType(Mode laneMode, boolean battle) {
		for (SkinType type : values()) {
			if (type.play && type.battle == battle && type.laneMode == laneMode
					&& (!battle || type.mode != type.laneMode)) {
				return type;
			}
		}
		return null;
	}

	/**
	 * BATTLE スキンが無い場合に代わりに使うスキンの種類(同じレーン配置の通常のプレイスキン)。
	 * BATTLE 以外は null
	 */
	public SkinType getBattleFallback() {
		return battle ? getPlaySkinType(laneMode, false) : null;
	}
	
	public static SkinType getSkinTypeById(int id) {
		for(SkinType type : values()) {
			if(type.id == id) {
				return type;
			}
		}
		return null;
	}

	public static int getMaxSkinTypeID() {
		int max = -1;
		for(SkinType type : values()) {
			max = Math.max(max, type.id);
		}
		return max;
	}
}

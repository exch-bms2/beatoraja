package bms.player.beatoraja.pattern;

import bms.model.Mode;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ReplayData;
import bms.player.beatoraja.pattern.PatternModifier.AssistLevel;

/**
 * KEY MODE CONVERT: 譜面のキーモードを別のモードに変換してプレイする機能の種類。
 *
 * <p>
 * 変換は {@link ModeModifier} が行う。各変換は変換元/変換先のモード、譜面オプション(RANDOM)を
 * 変換の前後どちらで掛けるか、アシストレベルを持つ。
 * </p>
 */
public enum KeyModeConvert {

	/** 変換しない */
	OFF(RandomStage.BEFORE_CONVERT),
	/** 7KEYS を 9KEYS(PMS) に並べ直す。RANDOM は 7KEYS で掛けてから変換する */
	SEVEN_TO_NINE(RandomStage.BEFORE_CONVERT),
	/** SP 譜面を左右に複製して DP にする。RANDOM は変換後の DP として 1P/2P 別に掛ける */
	DOUBLE_MIRROR(RandomStage.AFTER_CONVERT),
	/**
	 * SP 譜面を左右に複製し、1P と 2P で対戦する(BATTLE スキンでプレイする)。
	 * 譜面の作り方は DOUBLE MIRROR と同じで、RANDOM は変換後に 1P/2P 別に掛ける
	 */
	BATTLE(RandomStage.AFTER_CONVERT),
	;

	/**
	 * 譜面オプション(RANDOM)を掛ける位置
	 */
	public enum RandomStage {
		/** 変換元のモードで RANDOM を掛けてから変換する */
		BEFORE_CONVERT,
		/** 変換してから変換先のモードで RANDOM を掛ける */
		AFTER_CONVERT;
	}

	private final RandomStage randomStage;

	private KeyModeConvert(RandomStage randomStage) {
		this.randomStage = randomStage;
	}

	public int id() {
		return ordinal();
	}

	public RandomStage randomStage() {
		return randomStage;
	}

	/**
	 * 指定 ID の変換を返す。範囲外は OFF
	 */
	public static KeyModeConvert get(int id) {
		final KeyModeConvert[] values = values();
		return id >= 0 && id < values.length ? values[id] : OFF;
	}

	/**
	 * 変換先のモードを返す。
	 *
	 * @param source 変換元(譜面)のモード
	 * @return 変換先のモード。この変換を掛けられないモードなら null
	 */
	public Mode target(Mode source) {
		if (source == null) {
			return null;
		}
		return switch (this) {
			case OFF -> null;
			case SEVEN_TO_NINE -> source == Mode.BEAT_7K ? Mode.POPN_9K : null;
			case DOUBLE_MIRROR, BATTLE -> switch (source) {
				case BEAT_5K -> Mode.BEAT_10K;
				case BEAT_7K -> Mode.BEAT_14K;
				case KEYBOARD_24K -> Mode.KEYBOARD_24K_DOUBLE;
				default -> null;
			};
		};
	}

	/**
	 * 変換の設定一式。変換の種類と、変換ごとの追加設定を持つ。
	 *
	 * @param convert 変換の種類
	 * @param sevenToNinePattern 7to9 の皿位置 1:SC1KEY2~8 2:SC1KEY3~9 3:SC2KEY3~9 4:SC8KEY1~7 5:SC9KEY1~7 6:SC9KEY2~8
	 * @param sevenToNineType 7to9 の皿の処理 0:そのまま 1:連打回避 2:交互
	 * @param doubleMirrorScratch DOUBLE MIRROR / BATTLE の皿 0:手動 1:AUTO
	 */
	public record Setting(KeyModeConvert convert, int sevenToNinePattern, int sevenToNineType, int doubleMirrorScratch) {

		/** 7to9 の皿位置の既定値 (SC2KEY3~9) */
		public static final int DEFAULT_SEVEN_TO_NINE_PATTERN = 3;

		public static final Setting NONE = new Setting(OFF, DEFAULT_SEVEN_TO_NINE_PATTERN, 0, 0);

		public Setting {
			convert = convert != null ? convert : OFF;
			sevenToNinePattern = sevenToNinePattern >= 1 && sevenToNinePattern <= 6 ? sevenToNinePattern
					: DEFAULT_SEVEN_TO_NINE_PATTERN;
			sevenToNineType = Math.max(0, Math.min(2, sevenToNineType));
			doubleMirrorScratch = Math.max(0, Math.min(1, doubleMirrorScratch));
		}

		/**
		 * プレイヤー設定から変換設定を作る
		 */
		public static Setting of(PlayerConfig config) {
			return new Setting(get(config.getKeyModeConvert()), config.getSevenToNinePattern(),
					config.getSevenToNineType(), config.getDoubleMirrorScratch());
		}

		/**
		 * リプレイ(または譜面再現用のオプション)から変換設定を読む。
		 *
		 * <p>
		 * 変換が記録されていない旧形式は次の規則で読み替える。
		 * doubleoption 2/3 (旧 BATTLE / BATTLE AS) は DOUBLE MIRROR (手動/AUTO)、
		 * sevenToNinePattern が 1 以上なら 7to9。
		 * どちらでもなければ unspecified を返す。
		 * 皿の処理を記録していない旧形式では unspecified の皿の処理を使う。
		 * </p>
		 *
		 * @param replay 読み込むリプレイ
		 * @param unspecified 旧形式で変換の指定がない場合に返す設定
		 */
		public static Setting fromReplay(ReplayData replay, Setting unspecified) {
			final int type = replay.sevenToNineType != null ? replay.sevenToNineType : unspecified.sevenToNineType();
			if (replay.keyModeConvert >= 0) {
				return new Setting(get(replay.keyModeConvert), replay.sevenToNinePattern, type,
						replay.doubleMirrorScratch);
			}
			if (replay.doubleoption >= 2) {
				return new Setting(DOUBLE_MIRROR, replay.sevenToNinePattern, type,
						replay.doubleoption == 3 ? 1 : 0);
			}
			if (replay.sevenToNinePattern > 0) {
				return new Setting(SEVEN_TO_NINE, replay.sevenToNinePattern, type, 0);
			}
			return unspecified;
		}

		/**
		 * 変換設定をリプレイに書き込む。旧形式の doubleoption 2/3 は 0 に戻す
		 */
		public void writeTo(ReplayData replay) {
			replay.keyModeConvert = convert.id();
			replay.sevenToNinePattern = convert == SEVEN_TO_NINE ? sevenToNinePattern : 0;
			replay.sevenToNineType = sevenToNineType;
			replay.doubleMirrorScratch = doubleMirrorScratch;
			replay.doubleoption = normalizeDoubleOption(replay.doubleoption);
		}

		/**
		 * 指定モードの譜面に実際に掛かる設定を返す。掛けられない変換は OFF にする
		 */
		public Setting effective(Mode source) {
			return convert.target(source) != null ? this : withoutConvert();
		}

		/**
		 * 変換を OFF にした設定。皿位置などの値は残す
		 */
		public Setting withoutConvert() {
			return convert == OFF ? this : new Setting(OFF, sevenToNinePattern, sevenToNineType, doubleMirrorScratch);
		}

		public Mode target(Mode source) {
			return convert.target(source);
		}

		/**
		 * この変換のアシストレベル
		 */
		public AssistLevel assist() {
			return switch (convert) {
				case OFF -> AssistLevel.NONE;
				case SEVEN_TO_NINE -> AssistLevel.LIGHT_ASSIST;
				// BATTLE は 1P/2P のスコアを分けるまでは DOUBLE MIRROR と同じ扱いにして、通常のスコアとして残さない
				case DOUBLE_MIRROR, BATTLE -> doubleMirrorScratch == 1 ? AssistLevel.ASSIST : AssistLevel.LIGHT_ASSIST;
			};
		}

		/**
		 * 旧 DP オプション(スキン ID 54)の値。DOUBLE MIRROR なら 2(手動)/3(AUTO)、それ以外は doubleoption
		 */
		public int legacyDoubleOption(int doubleoption) {
			return convert == DOUBLE_MIRROR ? 2 + doubleMirrorScratch : normalizeDoubleOption(doubleoption);
		}

		/**
		 * 旧 7to9 皿位置(スキン ID 360)の値。7to9 なら皿位置、それ以外は 0(OFF)
		 */
		public int legacySevenToNinePattern() {
			return convert == SEVEN_TO_NINE ? sevenToNinePattern : 0;
		}
	}

	/**
	 * BATTLE でプレイした(またはする)リプレイ・プレイ情報か
	 */
	public static boolean isBattle(ReplayData replay) {
		return replay != null && get(replay.keyModeConvert) == BATTLE;
	}

	/**
	 * DP オプションを 0(OFF)/1(FLIP) に正規化する。旧 BATTLE の 2/3 は 0
	 */
	public static int normalizeDoubleOption(int doubleoption) {
		return doubleoption == 1 ? 1 : 0;
	}
}

package bms.player.beatoraja;

import bms.player.beatoraja.input.controller.ControllerBackend;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.logging.Logger;

import bms.player.beatoraja.ir.IRConnectionManager;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.select.BarSorter;
import bms.player.beatoraja.select.DifficultyFilter;
import bms.player.beatoraja.select.ModeFilter;
import bms.player.beatoraja.skin.SkinType;

import bms.model.Mode;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.util.SafeFiles;
import bms.player.beatoraja.util.Validatable;

import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.SerializationException;

/**
 * プレイヤー毎の設定項目
 *
 * @author exch
 */
public final class PlayerConfig {
	private transient java.util.concurrent.ConcurrentHashMap<String, bms.player.beatoraja.play.ChartScoringPlan> chartScoringPlans = new java.util.concurrent.ConcurrentHashMap<>();
	public bms.player.beatoraja.play.ChartScoringPlan getChartScoringPlan(String chart) {
		if (chartScoringPlans == null) chartScoringPlans = new java.util.concurrent.ConcurrentHashMap<>();
		return chartScoringPlans.computeIfAbsent(chart, key -> new bms.player.beatoraja.play.ChartScoringPlan());
	}
	public void refreshChartScoringPlan(String chart) { if (chartScoringPlans != null) chartScoringPlans.remove(chart); }
	public static final int MISS_LAYER_DURATION_MIN = 0;
	public static final int MISS_LAYER_DURATION_MAX = 5000;
	public static final int HRAN_THRESHOLD_BPM_MIN = 1;
	public static final int HRAN_THRESHOLD_BPM_MAX = 1000;
	public static final int EXIT_PRESS_DURATION_MIN = 0;
	public static final int EXIT_PRESS_DURATION_MAX = 100000;
	public static final int EXTRA_NOTE_DEPTH_MIN = 0;
	public static final int EXTRA_NOTE_DEPTH_MAX = 100;
	public static final int MAX_REQUEST_COUNT_MIN = 0;
	public static final int MAX_REQUEST_COUNT_MAX = 100;
	// 書き込む側に上限はない。スキン履歴だけで 1MB を超えうるので、実際の設定が届かない大きさにする。
	// Saving has no limit and the skin histories alone can pass 1 MB, so stay far above any real config.
	private static final long MAX_PLAYER_CONFIG_FILE_SIZE = 16 * 1024 * 1024;
	private static final int MAX_SKIN_HISTORY_ENTRIES = 256;
	private static final int MAX_TARGET_LIST_ENTRIES = 64;
	private static final int MAX_PLAYER_NAME_LENGTH = 64;

	/**
	 * 旧コンフィグパス。そのうち削除
	 */
	static final Path configpath_old = Paths.get("config.json");
	/**
	 * コンフィグパス(UTF-8)
	 */
	static final Path configpath = Paths.get("config_player.json");	

	private String id;
	private String[] secondaryScoringRuleIds = new String[0];
	private HashMap<String, String> primaryScoringRuleIds = new HashMap<>();
	// Keep the existing JSON field and unmodified key codes for older profiles.
	private HashMap<String, Integer> selectShortcuts = new HashMap<>();
    /**
     * プレイヤーネーム
     */
    private String name = "NO NAME";

	/**
	 * ゲージの種類
	 */
	private int gauge = 0;
	/**
	 * BATTLE の 2P のゲージの種類。-1 は 1P と同じ
	 */
	private int gauge2P = -1;
	/**
	 * 譜面オプション
	 */
	private int random;
	/**
	 * 譜面オプション(2P)
	 */
	private int random2;
	/**
	 * RANDOM で引く配置の運。{@link RandomLuck} の番号
	 */
	private int randomLuck = RandomLuck.NORMAL.id();
	/**
	 * DP用オプション
	 */
	private int doubleoption;
	
	private String chartReplicationMode = "RIVALCHART";

	/**
	 * スコアターゲット
	 */
	private String targetid = "MAX";
	
	private String[] targetlist = new String[] {"RATE_A-","RATE_A", "RATE_A+","RATE_AA-","RATE_AA", "RATE_AA+", "RATE_AAA-", "RATE_AAA", "RATE_AAA+", "RATE_MAX-", "MAX"
			,"RANK_NEXT", "IR_NEXT_1", "IR_NEXT_2", "IR_NEXT_3", "IR_NEXT_4", "IR_NEXT_5", "IR_NEXT_10"
			, "IR_RANK_1", "IR_RANK_5", "IR_RANK_10", "IR_RANK_20", "IR_RANK_30", "IR_RANK_40", "IR_RANK_50"
			, "IR_RANKRATE_5", "IR_RANKRATE_10", "IR_RANKRATE_15", "IR_RANKRATE_20", "IR_RANKRATE_25", "IR_RANKRATE_30", "IR_RANKRATE_35", "IR_RANKRATE_40", "IR_RANKRATE_45","IR_RANKRATE_50"
			,"RIVAL_RANK_1","RIVAL_RANK_2","RIVAL_RANK_3","RIVAL_NEXT_1","RIVAL_NEXT_2","RIVAL_NEXT_3"};
	/**
	 * 判定タイミング
	 */
	private int judgetiming = 0;
	
	public static final int JUDGETIMING_MAX = 500;
	public static final int JUDGETIMING_MIN = -500;
	
	/**
	 * ディスプレイ表示タイミング自動調整
	 */
	private boolean notesDisplayTimingAutoAdjust = false;

	/** 自動調整の速さ: 約 10 ノーツ分の統計で合わせる / Auto adjust follows about 10 notes */
	public static final int AUTOADJUST_FAST = 0;
	/** 約 30 ノーツ分。以前の自動調整と同じくらい / About 30 notes, close to the earlier auto adjust */
	public static final int AUTOADJUST_STANDARD = 1;
	/** 約 100 ノーツ分 / About 100 notes */
	public static final int AUTOADJUST_SLOW = 2;
	/** 曲の終わりに、1 曲分のずれの中央値でまとめて合わせる / Once per song, by the median of its timing */
	public static final int AUTOADJUST_SONG = 3;
	/**
	 * ディスプレイ表示タイミング自動調整の速さ。{@link #AUTOADJUST_FAST} から {@link #AUTOADJUST_SONG}
	 */
	private int notesDisplayTimingAutoAdjustSpeed = AUTOADJUST_STANDARD;

    /**
     * 選曲時のモードフィルター
     */
	private Mode mode = null;
	private ModeFilter modeFilter = ModeFilter.ALL;
	/**
	 * 選曲時に切り替え可能なMODEフィルター。複合フィルターはデフォルトでは含めない。
	 */
	private ModeFilter[] enabledModeFilters = ModeFilter.defaultFilters();
	/**
	 * 選曲時の難易度フィルター
	 */
	private DifficultyFilter difficultyFilter = DifficultyFilter.ALL;
	/**
	 * 指定がない場合のミスレイヤー表示時間(ms)
	 */
	private int misslayerDuration = 500;

	/**
	 * LNモード
	 */
	private int lnmode = 0;
	/**
	 * スクロール追加/削除モード
	 */
    private int scrollMode = 0;
    private int scrollSection = 4;
    private double scrollRate = 0.5;
	/**
	 * ロングノート追加/削除モード
	 */
    private int longnoteMode = 0;
    private double longnoteRate = 1.0;
	/**
	 * アシストオプション:カスタムジャッジ
	 */
	private boolean customJudge = false;
	private int keyJudgeWindowRatePerfectGreat = 400;
	private int keyJudgeWindowRateGreat = 400;
	private int keyJudgeWindowRateGood = 100;
	private int scratchJudgeWindowRatePerfectGreat = 400;
	private int scratchJudgeWindowRateGreat = 400;
	private int scratchJudgeWindowRateGood = 100;
	private int longnoteMarginRate = 100;

	/**
	 * 地雷モード
	 */
	private int mineMode = 0;
	/**
	 * アシストオプション:BPMガイド
	 */
	private boolean bpmguide = false;

	private int extranoteType = 0;
	private int extranoteDepth = 0;
	private boolean extranoteScratch = false;

	private boolean showjudgearea = false;

	private boolean markprocessednote = false;

	/**
	 * H-RANDOM連打しきい値BPM
	 */
	private int hranThresholdBPM = 120;
	/**
	 * プレイ中のゲージ切替
	 */
	private int gaugeAutoShift = GAUGEAUTOSHIFT_NONE;
	/**
	 * GASで遷移可能なゲージの下限  ASSIST EASY, EASY, NORMALから選択
	 */
	private int bottomShiftableGauge = GrooveGauge.ASSISTEASY;

	public static final int GAUGEAUTOSHIFT_NONE = 0;
	public static final int GAUGEAUTOSHIFT_CONTINUE = 1;
	public static final int GAUGEAUTOSHIFT_SURVIVAL_TO_GROOVE = 2;
	public static final int GAUGEAUTOSHIFT_BESTCLEAR = 3;
	public static final int GAUGEAUTOSHIFT_SELECT_TO_UNDER = 4;

	private int autosavereplay[];

	/**
	 * プレイごとにリプレイ履歴を保存するか
	 */
	private boolean saveReplayLog = false;

	/**
	 * KEY MODE CONVERT 0:OFF 1:7to9 2:DOUBLE MIRROR ({@link KeyModeConvert})。
	 * -1 は旧設定 (未指定)。その間は sevenToNinePattern が 1 以上なら 7to9 とみなす ({@link #getKeyModeConvert()})。
	 * コンストラクタでも validate() が呼ばれるため、ここでは -1 を確定させず、変換を明示的に設定したときに確定する
	 */
	private int keyModeConvert = -1;

	/**
	 * 7to9 スクラッチ鍵盤位置関係 1:SC1KEY2~8 2:SC1KEY3~9 3:SC2KEY3~9 4:SC8KEY1~7 5:SC9KEY1~7 6:SC9KEY2~8。
	 * 旧設定では 0 が 7to9 OFF を表していた
	 */
	private int sevenToNinePattern = 0;

	/**
	 * DOUBLE MIRROR の皿 0:手動 1:AUTO
	 */
	private int doubleMirrorScratch = 0;

	/**
	 * 7to9 スクラッチ処理タイプ 0:そのまま 1:連打回避 2:交互
	 */
	private int sevenToNineType = 0;

	/**
	 * START+SELECTを押すと終了するまでの時間
	 */
	private int exitPressDuration = 1000;

	/**
	 * Guide SE
	 */
	private boolean isGuideSE = false;
	private boolean guideSEAtLNStart;

	/**
	 * Window Hold
	 */
	private boolean isWindowHold = false;
	
	/**
	 * Enable folder random select bar
	 */
	private boolean isRandomSelect = false;

	private SkinConfig[] skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
	private SkinConfig[] skinHistory;
	private boolean independentPlaySides;
	private PlayModeConfig[] rightSideInput;
	private SkinConfig[] rightSideSkin;
	private SkinConfig[] rightSideSkinHistory;

	private static final Mode[] SIDE_MODES = {Mode.BEAT_5K, Mode.BEAT_7K, Mode.KEYBOARD_24K};
	private static final SkinType[] SIDE_SKINS = {SkinType.PLAY_5KEYS, SkinType.PLAY_7KEYS, SkinType.PLAY_24KEYS};

	public boolean isIndependentPlaySides() { return independentPlaySides; }

	public void setIndependentPlaySides(boolean enabled) {
		independentPlaySides = enabled;
		if (enabled) ensureRightSideSettings();
	}

	private void ensureRightSideSettings() {
		if (rightSideInput == null || rightSideInput.length != SIDE_MODES.length)
			rightSideInput = rightSideInput == null ? new PlayModeConfig[SIDE_MODES.length] : Arrays.copyOf(rightSideInput, SIDE_MODES.length);
		if (rightSideSkin == null || rightSideSkin.length != SIDE_SKINS.length)
			rightSideSkin = rightSideSkin == null ? new SkinConfig[SIDE_SKINS.length] : Arrays.copyOf(rightSideSkin, SIDE_SKINS.length);
		for (int i = 0; i < SIDE_MODES.length; i++) {
			if (rightSideInput[i] == null) {
				rightSideInput[i] = getPlayConfig(SIDE_MODES[i]).copyInputs();
				rightSideInput[i].selectControllerBackend(controllerBackend, SIDE_MODES[i]);
			}
			if (rightSideSkin[i] == null || !rightSideSkin[i].validate()) {
				SkinConfig left = getSkin()[SIDE_SKINS[i].getId()];
				var json = new Json();
				rightSideSkin[i] = left == null ? SkinConfig.getDefault(SIDE_SKINS[i].getId())
						: json.fromJson(SkinConfig.class, json.toJson(left));
			}
		}
	}

	public PlayModeConfig getPlayInputConfig(Mode mode, PlaySide side) {
		int index = PlaySide.index(mode);
		if (!independentPlaySides || side != PlaySide.P2 || index < 0) return getPlayConfig(mode);
		ensureRightSideSettings();
		return rightSideInput[index];
	}

	public PlayModeConfig getMusicSelectInputConfig(PlaySide side) {
		return switch (getMusicselectinput()) {
			case 1 -> getMode9();
			case 2 -> getMode14();
			default -> getPlayInputConfig(Mode.BEAT_7K, side);
		};
	}

	public SkinConfig getSkinConfig(SkinType type, PlaySide side) {
		if (!independentPlaySides || side != PlaySide.P2 || !PlaySide.supports(type)) return getSkin()[type.getId()];
		ensureRightSideSettings();
		return rightSideSkin[PlaySide.index(type.getMode())];
	}

	public void setSkinConfig(SkinType type, PlaySide side, SkinConfig config) {
		if (independentPlaySides && side == PlaySide.P2 && PlaySide.supports(type)) {
			ensureRightSideSettings();
			rightSideSkin[PlaySide.index(type.getMode())] = config;
		} else getSkin()[type.getId()] = config;
	}

	public SkinConfig[] getSkinHistory(PlaySide side) {
		return side == PlaySide.P2 ? (rightSideSkinHistory == null ? new SkinConfig[0] : rightSideSkinHistory) : getSkinHistory();
	}

	public void setSkinHistory(PlaySide side, SkinConfig[] history) {
		if (side == PlaySide.P2) rightSideSkinHistory = history;
		else setSkinHistory(history);
	}

	private PlayModeConfig mode5 = new PlayModeConfig(Mode.BEAT_5K);

	private PlayModeConfig mode7 = new PlayModeConfig(Mode.BEAT_7K);

	private PlayModeConfig mode10 = new PlayModeConfig(Mode.BEAT_10K);

	private PlayModeConfig mode14 = new PlayModeConfig(Mode.BEAT_14K);

	private PlayModeConfig mode9 = new PlayModeConfig(Mode.POPN_9K);

	private PlayModeConfig mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);

	private PlayModeConfig mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
	/**
	 * HIDDENノートを表示するかどうか
	 */
	private boolean showhiddennote = false;
	/**
	 * 通過ノートを表示するかどうか
	 */
	private boolean showpastnote = false;
	
	/**
	 * チャートプレビューを使用するかどうか
	 */
	private boolean chartPreview = true;
	
	/**
	 * 選択中の選曲時ソート
	 */
	private int sort;
	/**
	 * 選択中の選曲時ソート
	 */
	private String sortid;

	/**
	 * Sort choices in cycling order. Numeric skin IDs remain unchanged.
	 */
	private BarSorter[] enabledBarSorters = BarSorter.defaultSorter.clone();

	/**
	 * 選曲時でのキー入力方式
	 */
	private int musicselectinput = 0;

	private IRConfig[] irconfig;
	
	// -- Stream
	private boolean enableRequest = false;
	private boolean notifyRequest = false;
	private int maxRequestCount = 30;

	public PlayerConfig() {
		validate();
	}

    private transient ControllerBackend controllerBackend = ControllerBackend.JINPUT;

    public void selectControllerBackend(ControllerBackend backend) {
        controllerBackend = backend != null ? backend : ControllerBackend.JINPUT;
        if (mode5 != null) mode5.selectControllerBackend(controllerBackend, Mode.BEAT_5K);
        if (mode7 != null) mode7.selectControllerBackend(controllerBackend, Mode.BEAT_7K);
        if (mode10 != null) mode10.selectControllerBackend(controllerBackend, Mode.BEAT_10K);
        if (mode14 != null) mode14.selectControllerBackend(controllerBackend, Mode.BEAT_14K);
        if (mode9 != null) mode9.selectControllerBackend(controllerBackend, Mode.POPN_9K);
        if (mode24 != null) mode24.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K);
        if (mode24double != null) mode24double.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K_DOUBLE);
		if (rightSideInput != null) {
			for (int i = 0; i < Math.min(rightSideInput.length, SIDE_MODES.length); i++)
				if (rightSideInput[i] != null) rightSideInput[i].selectControllerBackend(controllerBackend, SIDE_MODES[i]);
		}
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

	public int getGauge() {
		return gauge;
	}

	public void setGauge(int gauge) {
		this.gauge = gauge;
	}

	/**
	 * BATTLE の 2P のゲージの種類。未設定なら 1P と同じ
	 */
	public int getGauge2P() {
		return gauge2P >= 0 ? gauge2P : gauge;
	}

	public void setGauge2P(int gauge2P) {
		this.gauge2P = MathUtils.clamp(gauge2P, 0, 5);
	}

	public int getRandom() {
		return random;
	}

	public void setRandom(int random) {
		this.random = random;
	}

	public int getJudgetiming() {
		return judgetiming;
	}

	public void setJudgetiming(int judgetiming) {
		this.judgetiming = judgetiming;
	}

	public boolean isNotesDisplayTimingAutoAdjust() {
		return notesDisplayTimingAutoAdjust;
	}

	public void setNotesDisplayTimingAutoAdjust(boolean notesDisplayTimingAutoAdjust) {
		this.notesDisplayTimingAutoAdjust = notesDisplayTimingAutoAdjust;
	}

	public int getNotesDisplayTimingAutoAdjustSpeed() {
		return notesDisplayTimingAutoAdjustSpeed;
	}

	public void setNotesDisplayTimingAutoAdjustSpeed(int speed) {
		this.notesDisplayTimingAutoAdjustSpeed = MathUtils.clamp(speed, AUTOADJUST_FAST, AUTOADJUST_SONG);
	}

	/**
	 * 自動調整の設定を 1 つの値で返す。0 は OFF、1 から 4 は速い・標準・ゆっくり・曲の終わりにまとめて。
	 * The auto adjust setting as one value: 0 is off, 1 to 4 are fast, standard, slow and once per song.
	 */
	public int getNotesDisplayTimingAutoAdjustMode() {
		return notesDisplayTimingAutoAdjust ? notesDisplayTimingAutoAdjustSpeed + 1 : 0;
	}

	/** @see #getNotesDisplayTimingAutoAdjustMode() */
	public void setNotesDisplayTimingAutoAdjustMode(int mode) {
		notesDisplayTimingAutoAdjust = mode > 0;
		if (mode > 0) {
			setNotesDisplayTimingAutoAdjustSpeed(mode - 1);
		}
	}

	public boolean isBpmguide() {
		return bpmguide;
	}

	public void setBpmguide(boolean bpmguide) {
		this.bpmguide = bpmguide;
	}

	public int getGaugeAutoShift() {
		return gaugeAutoShift;
	}

	public void setGaugeAutoShift(int gaugeAutoShift) {
		this.gaugeAutoShift = gaugeAutoShift;
	}

	public int getBottomShiftableGauge() {
		return bottomShiftableGauge;
	}

	public void setBottomShiftableGauge(int bottomShiftableGauge) {
		this.bottomShiftableGauge = bottomShiftableGauge;
	}

	public int getLnmode() {
		return lnmode;
	}

	public void setLnmode(int lnmode) {
		this.lnmode = lnmode;
	}

	public int getRandomLuck() {
		return randomLuck;
	}

	public void setRandomLuck(int randomLuck) {
		this.randomLuck = RandomLuck.get(randomLuck).id();
	}

	public int getRandom2() {
		return random2;
	}

	public void setRandom2(int random2) {
		this.random2 = random2;
	}

	public int getDoubleoption() {
		return doubleoption;
	}

	/**
	 * DP オプション 0:OFF 1:FLIP を設定する。
	 * 旧設定の 2(BATTLE)/3(BATTLE AS) は KEY MODE CONVERT の DOUBLE MIRROR (手動/AUTO) として設定する
	 */
	public void setDoubleoption(int doubleoption) {
		resolveKeyModeConvert();
		if (doubleoption >= 2) {
			keyModeConvert = KeyModeConvert.DOUBLE_MIRROR.id();
			doubleMirrorScratch = doubleoption == 3 ? 1 : 0;
			this.doubleoption = 0;
		} else {
			this.doubleoption = KeyModeConvert.normalizeDoubleOption(doubleoption);
		}
	}

	/**
	 * KEY MODE CONVERT の ID ({@link KeyModeConvert#id()})
	 */
	public int getKeyModeConvert() {
		if (keyModeConvert >= 0) {
			return keyModeConvert;
		}
		return sevenToNinePattern > 0 ? KeyModeConvert.SEVEN_TO_NINE.id() : KeyModeConvert.OFF.id();
	}

	public void setKeyModeConvert(int keyModeConvert) {
		this.keyModeConvert = KeyModeConvert.get(keyModeConvert).id();
	}

	public int getDoubleMirrorScratch() {
		return doubleMirrorScratch;
	}

	public void setDoubleMirrorScratch(int doubleMirrorScratch) {
		this.doubleMirrorScratch = MathUtils.clamp(doubleMirrorScratch, 0, 1);
	}

	public int getExtranoteDepth() {
		return extranoteDepth;
	}

	public void setExtranoteDepth(int extranoteDepth) {
		this.extranoteDepth = extranoteDepth;
	}

	public int getExtranoteType() {
		return extranoteType;
	}

	public void setExtranoteType(int extranoteType) {
		this.extranoteType = extranoteType;
	}

	public boolean isExtranoteScratch() {
		return extranoteScratch;
	}

	public void setExtranoteScratch(boolean extranoteScratch) {
		this.extranoteScratch = extranoteScratch;
	}

	public boolean isShowjudgearea() {
		return showjudgearea;
	}

	public void setShowjudgearea(boolean showjudgearea) {
		this.showjudgearea = showjudgearea;
	}

	public boolean isMarkprocessednote() {
		return markprocessednote;
	}

	public void setMarkprocessednote(boolean markprocessednote) {
		this.markprocessednote = markprocessednote;
	}

	public PlayModeConfig getPlayConfig(Mode modeId) {
		switch (modeId != null ? modeId : Mode.BEAT_7K) {
		case BEAT_5K:
			return getMode5();
		case BEAT_7K:
			return getMode7();
		case BEAT_10K:
			return getMode10();
		case BEAT_14K:
			return getMode14();
		case POPN_9K:
			return getMode9();
		case KEYBOARD_24K:
			return getMode24();
		case KEYBOARD_24K_DOUBLE:
			return getMode24double();
		default:
			return getMode7();
		}
	}

	public PlayModeConfig getPlayConfig(int modeId) {
		switch (modeId) {
		case 7:
			return getMode7();
		case 5:
			return getMode5();
		case 14:
			return getMode14();
		case 10:
			return getMode10();
		case 9:
			return getMode9();
		case 25:
			return getMode24();
		case 50:
			return getMode24double();
		default:
			return getMode7();
		}
	}

	public PlayModeConfig getMode5() {
		if (mode5 == null) {
			mode5 = new PlayModeConfig(Mode.BEAT_5K);
			mode5.selectControllerBackend(controllerBackend, Mode.BEAT_5K);
		}
		return mode5;
	}

	public void setMode5(PlayModeConfig mode5) {
		this.mode5 = mode5;
		if (mode5 != null) mode5.selectControllerBackend(controllerBackend, Mode.BEAT_5K);
	}

	public PlayModeConfig getMode7() {
		if (mode7 == null) {
			mode7 = new PlayModeConfig(Mode.BEAT_7K);
			mode7.selectControllerBackend(controllerBackend, Mode.BEAT_7K);
		}
		return mode7;
	}

	public void setMode7(PlayModeConfig mode7) {
		this.mode7 = mode7;
		if (mode7 != null) mode7.selectControllerBackend(controllerBackend, Mode.BEAT_7K);
	}

	public PlayModeConfig getMode10() {
		if(mode10 == null || mode10.getController() == null || mode10.getController().length < 2) {
			mode10 = new PlayModeConfig(Mode.BEAT_10K);
			mode10.selectControllerBackend(controllerBackend, Mode.BEAT_10K);
			Logger.getGlobal().warning("mode10のPlayConfigを再構成");
		}
		return mode10;
	}

	public void setMode10(PlayModeConfig mode10) {
		this.mode10 = mode10;
		if (mode10 != null) mode10.selectControllerBackend(controllerBackend, Mode.BEAT_10K);
	}

	public PlayModeConfig getMode14() {
		if(mode14 == null || mode14.getController() == null || mode14.getController().length < 2) {
			mode14 = new PlayModeConfig(Mode.BEAT_14K);
			mode14.selectControllerBackend(controllerBackend, Mode.BEAT_14K);
			Logger.getGlobal().warning("mode14のPlayConfigを再構成");
		}
		return mode14;
	}

	public void setMode14(PlayModeConfig mode14) {
		this.mode14 = mode14;
		if (mode14 != null) mode14.selectControllerBackend(controllerBackend, Mode.BEAT_14K);
	}

	public PlayModeConfig getMode9() {
		if (mode9 == null) {
			mode9 = new PlayModeConfig(Mode.POPN_9K);
			mode9.selectControllerBackend(controllerBackend, Mode.POPN_9K);
		}
		return mode9;
	}

	public void setMode9(PlayModeConfig mode9) {
		this.mode9 = mode9;
		if (mode9 != null) mode9.selectControllerBackend(controllerBackend, Mode.POPN_9K);
	}

	public PlayModeConfig getMode24() {
		if (mode24 == null) {
			mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);
			mode24.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K);
		}
		return mode24;
	}

	public void setMode24(PlayModeConfig mode24) {
		this.mode24 = mode24;
		if (mode24 != null) mode24.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K);
	}

	public PlayModeConfig getMode24double() {
		if(mode24double == null || mode24double.getController() == null || mode24double.getController().length < 2) {
			mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
			mode24double.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K_DOUBLE);
			Logger.getGlobal().warning("mode24doubleのPlayConfigを再構成");
		}
		return mode24double;
	}

	public void setMode24double(PlayModeConfig mode24double) {
		this.mode24double = mode24double;
		if (mode24double != null) mode24double.selectControllerBackend(controllerBackend, Mode.KEYBOARD_24K_DOUBLE);
	}

	public void setMode(Mode m)  {
		setModeFilter(ModeFilter.fromMode(m));
	}

	public Mode getMode()  {
		return getModeFilter().getPrimaryMode();
	}

	public void setModeFilter(ModeFilter modeFilter) {
		this.modeFilter = modeFilter != null ? modeFilter : ModeFilter.ALL;
		this.mode = this.modeFilter.getPrimaryMode();
	}

	public ModeFilter getModeFilter() {
		if (modeFilter == null) {
			modeFilter = ModeFilter.fromMode(mode);
		}
		return modeFilter;
	}

	public ModeFilter[] getEnabledModeFilters() {
		return enabledModeFilters.clone();
	}

	public void setEnabledModeFilters(ModeFilter[] enabledModeFilters) {
		this.enabledModeFilters = sanitizeModeFilters(enabledModeFilters);
	}

	public boolean isModeFilterEnabled(ModeFilter filter) {
		for (ModeFilter enabledFilter : enabledModeFilters) {
			if (enabledFilter == filter) {
				return true;
			}
		}
		return false;
	}

	public void setDifficultyFilter(DifficultyFilter difficultyFilter) {
		this.difficultyFilter = difficultyFilter != null ? difficultyFilter : DifficultyFilter.ALL;
	}

	public DifficultyFilter getDifficultyFilter() {
		if (difficultyFilter == null) {
			difficultyFilter = DifficultyFilter.ALL;
		}
		return difficultyFilter;
	}
	
	public int getSort() {
		return this.sort ;
	}

	public void setSort(int sort) {
		this.sort = sort;
	}

	public String getSortid() {
		return sortid;
	}

	public void setSortid(String sortid) {
		this.sortid = sortid;
	}

	public BarSorter[] getEnabledBarSorters() {
		return enabledBarSorters.clone();
	}

	public void setEnabledBarSorters(BarSorter[] sorters) {
		enabledBarSorters = sanitizeBarSorters(sorters);
	}

	public void cycleBarSorter(int direction) {
		int index = -1;
		for (int i = 0; i < enabledBarSorters.length; i++) {
			if (enabledBarSorters[i].name().equals(sortid)) {
				index = i;
				break;
			}
		}
		int next = index < 0 ? (direction >= 0 ? 0 : enabledBarSorters.length - 1)
				: Math.floorMod(index + (direction >= 0 ? 1 : -1), enabledBarSorters.length);
		BarSorter selected = enabledBarSorters[next];
		sortid = selected.name();
		// Keep the legacy eight-choice numeric property independent of array order.
		for (int i = 0; i < BarSorter.defaultSorter.length; i++) {
			if (BarSorter.defaultSorter[i] == selected) {
				sort = i;
				break;
			}
		}
	}


	public int getMusicselectinput() {
		return musicselectinput;
	}

	public void setMusicselectinput(int musicselectinput) {
		this.musicselectinput = musicselectinput;
	}

	public SkinConfig[] getSkin() {
		if(skin == null || skin.length != SkinType.getMaxSkinTypeID() + 1) {
			if (skin == null) {
				skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
			} else {
			skin = Arrays.copyOf(skin, SkinType.getMaxSkinTypeID() + 1);
			}
			for (int i = 0; i < skin.length; i++) {
				if (skin[i] == null || !skin[i].validate()) {
					skin[i] = getDefaultSkinConfig(i);
				}
			}
			Logger.getGlobal().warning("skinを再構成");
		}
		return skin;
	}

	public void setSkin(SkinConfig[] skin) {
		this.skin = skin;
	}

	public SkinConfig[] getSkinHistory() {
		return skinHistory;
	}

	public void setSkinHistory(SkinConfig[] skinHistory) {
		this.skinHistory = skinHistory;
	}

	public IRConfig[] getIrconfig() {
		return irconfig;
	}

	public void setIrconfig(IRConfig[] irconfig) {
		this.irconfig = irconfig;
	}

	public String getTargetid() {
		return targetid;
	}

	public void setTargetid(String targetid) {
		this.targetid = targetid;
	}

	public String[] getTargetlist() {
		return targetlist;
	}

	public void setTargetlist(String[] targetlist) {
		this.targetlist = targetlist;
	}

	public int getMisslayerDuration() {
		if(misslayerDuration < 0) {
			misslayerDuration = 0;
		}
		return misslayerDuration;
	}

	public void setMisslayerDuration(int misslayerTime) {
		this.misslayerDuration = misslayerTime;
	}

	public boolean isCustomJudge() {
		return customJudge;
	}

	public void setCustomJudge(boolean customJudge) {
		this.customJudge = customJudge;
	}

	public int getKeyJudgeWindowRatePerfectGreat() {
		return keyJudgeWindowRatePerfectGreat;
	}

	public void setKeyJudgeWindowRatePerfectGreat(int judgeWindowRatePerfectGreat) {
		this.keyJudgeWindowRatePerfectGreat = judgeWindowRatePerfectGreat;
	}

	public int getKeyJudgeWindowRateGreat() {
		return keyJudgeWindowRateGreat;
	}

	public void setKeyJudgeWindowRateGreat(int judgeWindowRateGreat) {
		this.keyJudgeWindowRateGreat = judgeWindowRateGreat;
	}

	public int getKeyJudgeWindowRateGood() {
		return keyJudgeWindowRateGood;
	}

	public void setKeyJudgeWindowRateGood(int judgeWindowRateGood) {
		this.keyJudgeWindowRateGood = judgeWindowRateGood;
	}

	public int getScratchJudgeWindowRatePerfectGreat() {
		return scratchJudgeWindowRatePerfectGreat;
	}

	public void setScratchJudgeWindowRatePerfectGreat(int judgeWindowRatePerfectGreat) {
		this.scratchJudgeWindowRatePerfectGreat = judgeWindowRatePerfectGreat;
	}

	public int getScratchJudgeWindowRateGreat() {
		return scratchJudgeWindowRateGreat;
	}

	public void setScratchJudgeWindowRateGreat(int judgeWindowRateGreat) {
		this.scratchJudgeWindowRateGreat = judgeWindowRateGreat;
	}

	public int getScratchJudgeWindowRateGood() {
		return scratchJudgeWindowRateGood;
	}

	public void setScratchJudgeWindowRateGood(int judgeWindowRateGood) {
		this.scratchJudgeWindowRateGood = judgeWindowRateGood;
	}

	public int getLongnoteMarginRate() {
		return longnoteMarginRate;
	}

	public void setLongnoteMarginRate(int longnoteMarginRate) {
		this.longnoteMarginRate = longnoteMarginRate;
	}

	public int getHranThresholdBPM() {
		return hranThresholdBPM;
	}

	public void setHranThresholdBPM(int hranThresholdBPM) {
		this.hranThresholdBPM = hranThresholdBPM;
	}

	/**
	 * 7to9 の皿位置 1〜6。旧設定の 0(OFF) は既定値 (SC2KEY3~9) を返す
	 */
	public int getSevenToNinePattern() {
		return sevenToNinePattern >= 1 && sevenToNinePattern <= 6 ? sevenToNinePattern
				: KeyModeConvert.Setting.DEFAULT_SEVEN_TO_NINE_PATTERN;
	}

	/**
	 * 7to9 の皿位置 1〜6 を設定する。変換の種類は変えない
	 */
	public void setSevenToNinePattern(int sevenToNinePattern) {
		resolveKeyModeConvert();
		this.sevenToNinePattern = MathUtils.clamp(sevenToNinePattern, 1, 6);
	}

	public int getSevenToNineType() {
		return sevenToNineType;
	}

	public void setSevenToNineType(int sevenToNineType) {
		this.sevenToNineType = sevenToNineType;
	}

	public int getExitPressDuration() {
		return exitPressDuration;
	}

	public void setExitPressDuration(int exitPressDuration) {
		this.exitPressDuration = exitPressDuration;
	}

	public boolean isGuideSE() {
		return isGuideSE;
	}

	public void setGuideSE(boolean isGuideSE) {
		this.isGuideSE = isGuideSE;
	}

	public boolean isGuideSEAtLNStart() {
		return guideSEAtLNStart;
	}

	public void setGuideSEAtLNStart(boolean guideSEAtLNStart) {
		this.guideSEAtLNStart = guideSEAtLNStart;
	}

	public boolean isWindowHold() {
		return isWindowHold;
	}

	public void setWindowHold(boolean isWindowHold) {
		this.isWindowHold = isWindowHold;
	}
	
	public boolean isRandomSelect() {
		return isRandomSelect;
	}
	
	public void setRandomSelect(boolean isRandomSelect) {
		this.isRandomSelect = isRandomSelect;
	}

	public boolean isChartPreview() {
		return chartPreview;
	}

	public void setChartPreview(boolean chartPreview) {
		this.chartPreview = chartPreview;
	}

	public String getId() {
		return id;
	}

	public void setId(String id) {
		this.id = id;
	}

	public void setAutoSaveReplay(int autoSaveReplay[]){
		this.autosavereplay = autoSaveReplay;
	}

	public int[] getAutoSaveReplay(){
		return autosavereplay;
	}

	public boolean isSaveReplayLog() {
		return saveReplayLog;
	}

	public void setSaveReplayLog(boolean saveReplayLog) {
		this.saveReplayLog = saveReplayLog;
	}

	public boolean isShowhiddennote() {
		return showhiddennote;
	}

	public void setShowhiddennote(boolean showhiddennote) {
		this.showhiddennote = showhiddennote;
	}

	public boolean isShowpastnote() {
		return showpastnote;
	}

	public void setShowpastnote(boolean showpastnote) {
		this.showpastnote = showpastnote;
	}

	
	// --Stream
	public boolean getRequestEnable() {
        return enableRequest;
    }

	public boolean getRequestNotify() {
        return notifyRequest;
    }

    public void setRequestEnable(boolean requestEnable) {
        this.enableRequest = requestEnable;
    }

    public void setRequestNotify(boolean notifyEnable) {
        this.notifyRequest = notifyEnable;
    }

    public int getMaxRequestCount() {
        return maxRequestCount;
    }

    public void setMaxRequestCount(int maxRequestCount) {
        this.maxRequestCount = maxRequestCount;
    }

	public int getShortcutBinding(KeyboardShortcut action) {
		return selectShortcuts.getOrDefault(action.name(), action.defaultBinding());
	}

	public KeyboardShortcut getShortcutConflict(KeyboardShortcut action, int binding) {
		if (binding != KeyboardShortcut.DISABLED) for (var other : KeyboardShortcut.values())
			if (other != action && action.overlaps(other) && getShortcutBinding(other) == binding) return other;
		return null;
	}

	public boolean setShortcutBinding(KeyboardShortcut action, int key) {
		if (!action.isAssignable(key) || getShortcutConflict(action, key) != null) return false;
		if (key == action.defaultBinding()) selectShortcuts.remove(action.name());
		else selectShortcuts.put(action.name(), key);
		return true;
	}

	public void resetShortcuts() {
		selectShortcuts.clear();
	}

	private void validateShortcuts() {
		var overrides = new HashMap<String, Integer>();
		if (selectShortcuts != null) for (var action : KeyboardShortcut.values()) {
			Integer key = selectShortcuts.get(action.name());
			if (key != null && key != action.defaultBinding() && action.isAssignable(key))
				overrides.put(action.name(), key);
		}
		selectShortcuts = overrides;
		// Restore invalid collisions without rejecting intentional swaps of defaults.
		while (true) {
			var collisions = EnumSet.noneOf(KeyboardShortcut.class);
			for (var action : KeyboardShortcut.values())
				if (overrides.containsKey(action.name())
						&& getShortcutConflict(action, getShortcutBinding(action)) != null)
					collisions.add(action);
			if (collisions.isEmpty()) break;
			for (var action : collisions) overrides.remove(action.name());
		}
	}

	public String[] getSecondaryScoringRuleIds() {
		return secondaryScoringRuleIds.clone();
	}

	public SecondaryScoringRule getPrimaryScoringRule(Mode mode) {
		var rule = primaryScoringRuleIds != null && mode != null ? SecondaryScoringRule.byId(primaryScoringRuleIds.get(mode.name())) : null;
		return rule != null ? rule : SecondaryScoringRule.BEATORAJA;
	}

	public void setPrimaryScoringRule(Mode mode, SecondaryScoringRule rule) {
		if (mode == null) return;
		if (primaryScoringRuleIds == null) primaryScoringRuleIds = new HashMap<>();
		primaryScoringRuleIds.put(mode.name(), (rule != null ? rule : SecondaryScoringRule.BEATORAJA).id());
	}

	public void setSecondaryScoringRuleIds(String[] ids) {
		var rules = new LinkedHashSet<String>();
		if (ids != null) for (String id : ids) {
			var rule = SecondaryScoringRule.byId(id);
			if (rule != null && rule != SecondaryScoringRule.BEATORAJA) rules.add(rule.id());
		}
		secondaryScoringRuleIds = rules.toArray(String[]::new);
	}

	/**
	 * 旧設定の 7to9 (sevenToNinePattern 1〜6) と DP オプションの BATTLE (doubleoption 2/3) を
	 * KEY MODE CONVERT に移す。両方有効だった場合は、7KEYS で実際に効いていた BATTLE を優先する
	 */
	private void migrateKeyModeConvert() {
		if (doubleoption >= 2) {
			keyModeConvert = KeyModeConvert.DOUBLE_MIRROR.id();
			doubleMirrorScratch = doubleoption == 3 ? 1 : 0;
		}
		doubleoption = KeyModeConvert.normalizeDoubleOption(doubleoption);
		if (keyModeConvert >= 0) {
			keyModeConvert = KeyModeConvert.get(keyModeConvert).id();
		}
		doubleMirrorScratch = MathUtils.clamp(doubleMirrorScratch, 0, 1);
		sevenToNinePattern = MathUtils.clamp(sevenToNinePattern, 0, 6);
	}

	/**
	 * 未指定 (旧設定) の KEY MODE CONVERT を、旧設定から読み取った値で確定する
	 */
	private void resolveKeyModeConvert() {
		if (keyModeConvert < 0) {
			keyModeConvert = getKeyModeConvert();
		}
	}

	public void validate() {
		setSecondaryScoringRuleIds(secondaryScoringRuleIds);
		validateShortcuts();
		if(skin == null) {
			skin = new SkinConfig[SkinType.getMaxSkinTypeID() + 1];
		}
		if(skinHistory == null) {
			skinHistory = new SkinConfig[0];
		}
		if(skin.length != SkinType.getMaxSkinTypeID() + 1) {
			skin = Arrays.copyOf(skin, SkinType.getMaxSkinTypeID() + 1);
		}
		for(int i = 0;i < skin.length;i++) {
			if(skin[i] == null || !skin[i].validate()) {
				skin[i] = getDefaultSkinConfig(i);
			}
		}
		if (skinHistory.length > MAX_SKIN_HISTORY_ENTRIES) {
			skinHistory = Arrays.copyOf(skinHistory, MAX_SKIN_HISTORY_ENTRIES);
		}
		skinHistory = Validatable.removeInvalidElements(skinHistory);

		if(mode5 == null) {
			mode5 = new PlayModeConfig(Mode.BEAT_5K);
		}

		if(mode7 == null) {
			mode7 = new PlayModeConfig(Mode.BEAT_7K);
		}
		if(mode14 == null) {
			mode14 = new PlayModeConfig(Mode.BEAT_14K);
		}
		if(mode10 == null) {
			mode10 = new PlayModeConfig(Mode.BEAT_10K);
		}
		if(mode9 == null) {
			mode9 = new PlayModeConfig(Mode.POPN_9K);
		}
		if(mode24 == null) {
			mode24 = new PlayModeConfig(Mode.KEYBOARD_24K);
		}
		if(mode24double == null) {
			mode24double = new PlayModeConfig(Mode.KEYBOARD_24K_DOUBLE);
		}
		selectControllerBackend(controllerBackend);
		mode5.validate(Mode.BEAT_5K);
		mode7.validate(Mode.BEAT_7K);
		mode10.validate(Mode.BEAT_10K);
		mode14.validate(Mode.BEAT_14K);
		mode9.validate(Mode.POPN_9K);
		mode24.validate(Mode.KEYBOARD_24K);
		mode24double.validate(Mode.KEYBOARD_24K_DOUBLE);
		if (independentPlaySides || rightSideInput != null || rightSideSkin != null) {
			ensureRightSideSettings();
			for (int i = 0; i < SIDE_MODES.length; i++) {
				rightSideInput[i].setPlayconfig(null);
				rightSideInput[i].validateInputs(SIDE_MODES[i]);
			}
		}
		if (rightSideSkinHistory != null) {
			if (rightSideSkinHistory.length > MAX_SKIN_HISTORY_ENTRIES)
				rightSideSkinHistory = Arrays.copyOf(rightSideSkinHistory, MAX_SKIN_HISTORY_ENTRIES);
			rightSideSkinHistory = Validatable.removeInvalidElements(rightSideSkinHistory);
		}

		sort = MathUtils.clamp(sort, 0 , BarSorter.defaultSorter.length - 1);
		enabledBarSorters = sanitizeBarSorters(enabledBarSorters);
		if(!isKnownBarSorter(sortid)) {
			sortid = BarSorter.defaultSorter[sort].name();
		}

		gauge = MathUtils.clamp(gauge, 0, 5);
		gauge2P = gauge2P < 0 ? -1 : MathUtils.clamp(gauge2P, 0, 5);
		gaugeAutoShift = MathUtils.clamp(gaugeAutoShift, GAUGEAUTOSHIFT_NONE, GAUGEAUTOSHIFT_SELECT_TO_UNDER);
		bottomShiftableGauge = MathUtils.clamp(bottomShiftableGauge, GrooveGauge.ASSISTEASY, GrooveGauge.NORMAL);
		random = MathUtils.clamp(random, 0, 9);
		random2 = MathUtils.clamp(random2, 0, 9);
		setRandomLuck(randomLuck);
		migrateKeyModeConvert();
		name = sanitizePlayerName(name);
		chartReplicationMode = chartReplicationMode != null && !chartReplicationMode.isBlank() ? chartReplicationMode : "NONE";
		targetid = targetid != null && !targetid.isBlank() ? targetid : "MAX";
		targetlist = sanitizeTargetList(targetlist);
		judgetiming = MathUtils.clamp(judgetiming, JUDGETIMING_MIN, JUDGETIMING_MAX);
		notesDisplayTimingAutoAdjustSpeed = MathUtils.clamp(notesDisplayTimingAutoAdjustSpeed, AUTOADJUST_FAST, AUTOADJUST_SONG);
		misslayerDuration = MathUtils.clamp(misslayerDuration, MISS_LAYER_DURATION_MIN, MISS_LAYER_DURATION_MAX);
		if (modeFilter == null || (mode != null && modeFilter == ModeFilter.ALL)) {
			setModeFilter(ModeFilter.fromMode(mode));
		} else {
			setModeFilter(modeFilter);
		}
		enabledModeFilters = sanitizeModeFilters(enabledModeFilters);
		setDifficultyFilter(difficultyFilter);
		musicselectinput = MathUtils.clamp(musicselectinput, 0, 2);
		lnmode = MathUtils.clamp(lnmode, 0, 2);
		keyJudgeWindowRatePerfectGreat = MathUtils.clamp(keyJudgeWindowRatePerfectGreat, 25, 400);
		keyJudgeWindowRateGreat = MathUtils.clamp(keyJudgeWindowRateGreat, 0, 400);
		keyJudgeWindowRateGood = MathUtils.clamp(keyJudgeWindowRateGood, 0, 400);
		scratchJudgeWindowRatePerfectGreat = MathUtils.clamp(scratchJudgeWindowRatePerfectGreat, 25, 400);
		scratchJudgeWindowRateGreat = MathUtils.clamp(scratchJudgeWindowRateGreat, 0, 400);
		scratchJudgeWindowRateGood = MathUtils.clamp(scratchJudgeWindowRateGood, 0, 400);
		longnoteMarginRate = MathUtils.clamp(longnoteMarginRate, 0, 400);
		hranThresholdBPM = MathUtils.clamp(hranThresholdBPM, HRAN_THRESHOLD_BPM_MIN, HRAN_THRESHOLD_BPM_MAX);
		
		if(autosavereplay == null) {
			autosavereplay = new int[4];
		}
		if(autosavereplay.length != 4) {
			autosavereplay = Arrays.copyOf(autosavereplay, 4);
		}
		sevenToNineType = MathUtils.clamp(sevenToNineType, 0, 2);
		exitPressDuration = MathUtils.clamp(exitPressDuration, EXIT_PRESS_DURATION_MIN, EXIT_PRESS_DURATION_MAX);

		scrollMode = MathUtils.clamp(scrollMode, 0, ScrollSpeedModifier.Mode.values().length);
		scrollSection = MathUtils.clamp(scrollSection, 1, 1024);
		scrollRate = clampFinite(scrollRate, 0, 1.0, 0.5);
		longnoteMode = MathUtils.clamp(longnoteMode, 0, LongNoteModifier.Mode.values().length);
		longnoteRate = clampFinite(longnoteRate, 0.0, 1.0, 1.0);
		mineMode = MathUtils.clamp(mineMode, 0, MineNoteModifier.Mode.values().length);
		extranoteDepth = MathUtils.clamp(extranoteDepth, EXTRA_NOTE_DEPTH_MIN, EXTRA_NOTE_DEPTH_MAX);

		if(irconfig == null || irconfig.length == 0) {
			String[] irnames = IRConnectionManager.getAllAvailableIRConnectionName();
			irconfig = new IRConfig[irnames.length];
			for(int i = 0;i < irnames.length;i++) {
				irconfig[i] = new IRConfig();
				irconfig[i].setIrname(irnames[i]);
			}
		}
		
		for(int i = 0;i < irconfig.length;i++) {
			if(irconfig[i] == null || irconfig[i].getIrname() == null) {
				continue;
			}
			for(int j = i + 1;j < irconfig.length;j++) {
				if(irconfig[j] != null && irconfig[i].getIrname().equals(irconfig[j].getIrname())) {
					irconfig[j].setIrname(null);
				}				
			}
		}
		irconfig = Validatable.removeInvalidElements(irconfig);

		// --Stream
		maxRequestCount = MathUtils.clamp(maxRequestCount, MAX_REQUEST_COUNT_MIN, MAX_REQUEST_COUNT_MAX);
	}

	/** KEY MODE CONVERT の設定 */
	public KeyModeConvert.Setting getKeyModeConvertSetting() {
		return new KeyModeConvert.Setting(KeyModeConvert.get(getKeyModeConvert()), getSevenToNinePattern(),
				getSevenToNineType(), getDoubleMirrorScratch());
	}

	/** The options that change how a play is scored, as a replay records them. */
	public ReplayData.ScoringSettings captureScoringSettings() {
		var settings = new ReplayData.ScoringSettings();
		settings.customJudge = isCustomJudge();
		settings.keyPerfectGreat = getKeyJudgeWindowRatePerfectGreat();
		settings.keyGreat = getKeyJudgeWindowRateGreat(); settings.keyGood = getKeyJudgeWindowRateGood();
		settings.scratchPerfectGreat = getScratchJudgeWindowRatePerfectGreat();
		settings.scratchGreat = getScratchJudgeWindowRateGreat(); settings.scratchGood = getScratchJudgeWindowRateGood();
		settings.longnoteMargin = getLongnoteMarginRate();
		settings.gaugeAutoShift = getGaugeAutoShift(); settings.bottomShiftableGauge = getBottomShiftableGauge();
		return settings;
	}

	/** The options that change the chart itself, as a replay records them. The seed is that of the chart's plan. */
	public ReplayData.ChartModifiers captureChartModifiers(long seed) {
		var settings = new ReplayData.ChartModifiers();
		settings.seed = seed;
		settings.scrollMode = getScrollMode(); settings.scrollSection = getScrollSection();
		settings.scrollRate = getScrollRate(); settings.longnoteMode = getLongnoteMode();
		settings.longnoteRate = getLongnoteRate(); settings.mineMode = getMineMode();
		settings.extranoteType = getExtranoteType(); settings.extranoteDepth = getExtranoteDepth();
		settings.extranoteScratch = isExtranoteScratch();
		return settings;
	}

	/** A separate config limits restoration to scoring options and leaves the user profile intact. */
	public static PlayerConfig ofScoringSettings(ReplayData.ScoringSettings settings, int gauge) {
		var config = new PlayerConfig(); config.setGauge(gauge);
		config.setCustomJudge(settings.customJudge);
		config.setKeyJudgeWindowRatePerfectGreat(settings.keyPerfectGreat);
		config.setKeyJudgeWindowRateGreat(settings.keyGreat); config.setKeyJudgeWindowRateGood(settings.keyGood);
		config.setScratchJudgeWindowRatePerfectGreat(settings.scratchPerfectGreat);
		config.setScratchJudgeWindowRateGreat(settings.scratchGreat); config.setScratchJudgeWindowRateGood(settings.scratchGood);
		config.setLongnoteMarginRate(settings.longnoteMargin);
		config.setGaugeAutoShift(settings.gaugeAutoShift); config.setBottomShiftableGauge(settings.bottomShiftableGauge);
		return config;
	}

	private static BarSorter[] sanitizeBarSorters(BarSorter[] sorters) {
		if (sorters == null || sorters.length == 0) {
			return BarSorter.defaultSorter.clone();
		}
		Set<BarSorter> uniqueSorters = new LinkedHashSet<>();
		for (BarSorter sorter : sorters) {
			if (sorter != null) {
				uniqueSorters.add(sorter);
			}
		}
		return uniqueSorters.isEmpty() ? BarSorter.defaultSorter.clone() : uniqueSorters.toArray(BarSorter[]::new);
	}

	private static boolean isKnownBarSorter(String sorterName) {
		if (sorterName == null) {
			return false;
		}
		for (BarSorter sorter : BarSorter.allSorter) {
			if (sorter.name().equals(sorterName)) {
				return true;
			}
		}
		return false;
	}

	private static String sanitizePlayerName(String value) {
		if (value == null || value.isBlank()) {
			return "NO NAME";
		}
		return value.substring(0, Math.min(value.length(), MAX_PLAYER_NAME_LENGTH));
	}

	private static SkinConfig getDefaultSkinConfig(int skinTypeId) {
		SkinConfig defaultConfig = SkinConfig.getDefault(skinTypeId);
		return defaultConfig.validate() ? defaultConfig : null;
	}

	private static String[] sanitizeTargetList(String[] values) {
		if (values == null) {
			return new String[0];
		}
		return Arrays.stream(values)
				.limit(MAX_TARGET_LIST_ENTRIES)
				.filter(value -> value != null && !value.isBlank() && value.length() <= 128)
				.toArray(String[]::new);
	}

	private static ModeFilter[] sanitizeModeFilters(ModeFilter[] filters) {
		if (filters == null || filters.length == 0) {
			return ModeFilter.defaultFilters();
		}
		EnumSet<ModeFilter> uniqueFilters = EnumSet.noneOf(ModeFilter.class);
		for (ModeFilter filter : filters) {
			if (filter != null) {
				uniqueFilters.add(filter);
			}
		}
		return uniqueFilters.isEmpty() ? ModeFilter.defaultFilters() : uniqueFilters.toArray(ModeFilter[]::new);
	}

	private static double clampFinite(double value, double min, double max, double defaultValue) {
		return Double.isFinite(value) ? MathUtils.clamp(value, min, max) : defaultValue;
	}

	public static boolean isValidPlayerId(String playerId) {
		if (playerId == null || playerId.isBlank() || playerId.length() > MAX_PLAYER_NAME_LENGTH
				|| playerId.equals(".") || playerId.equals("..")) {
			return false;
		}
		return playerId.codePoints().noneMatch(codePoint -> codePoint == '/' || codePoint == '\\'
				|| Character.isISOControl(codePoint));
	}

	private static Path getPlayerDirectory(String playerpath, String playerid) {
		if (!Config.isUsablePath(playerpath) || !isValidPlayerId(playerid)) {
			return null;
		}
		try {
			Path root = Paths.get(playerpath).toAbsolutePath().normalize();
			Path directory = root.resolve(playerid).normalize();
			return directory.getParent().equals(root) ? directory : null;
		} catch (InvalidPathException e) {
			return null;
		}
	}

	public static void init(Config config) {
		// TODO プレイヤーアカウント検証
		try {
			if (!Config.isUsablePath(config.getPlayerpath())) {
				Logger.getGlobal().warning("Invalid player directory in system config");
				return;
			}
			Files.createDirectories(Paths.get(config.getPlayerpath()));
			if(readAllPlayerID(config.getPlayerpath()).length == 0 || readPlayerConfig(config.getPlayerpath(), config.getPlayername()) == null) {
				PlayerConfig pc = new PlayerConfig();
				create(config.getPlayerpath(), "player1");
				// スコアデータコピー
				if(Files.exists(Paths.get("playerscore.db"))) {
					Files.copy(Paths.get("playerscore.db"), Paths.get(config.getPlayerpath() + "/player1/score.db"));
				}
				// リプレイデータコピー
				Files.createDirectory(Paths.get(config.getPlayerpath() + "/player1/replay"));
				if(Files.exists(Paths.get("replay"))) {
					try (DirectoryStream<Path> paths = Files.newDirectoryStream(Paths.get("replay"))) {
						for (Path p : paths) {
							Files.copy(p, Paths.get(config.getPlayerpath() + "/player1/replay").resolve(p.getFileName()));
						}
					} catch(Throwable e) {
						e.printStackTrace();
					}
				}

				config.setPlayername("player1");
			}
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	public static void create(String playerpath, String playerid) {
		try {
			Path p = getPlayerDirectory(playerpath, playerid);
			if (p == null) {
				Logger.getGlobal().warning("Refusing to create player with an invalid id");
				return;
			}
			if(Files.exists(p)) {
				return;
			}
			Files.createDirectories(p);
			PlayerConfig player = new PlayerConfig();
			player.setId(playerid);
			write(playerpath, player);
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	public static String[] readAllPlayerID(String playerpath) {
		List<String> l = new ArrayList<>();
		try (DirectoryStream<Path> paths = Files.newDirectoryStream(Paths.get(playerpath))) {
			for (Path p : paths) {
				if(Files.isDirectory(p) && isValidPlayerId(p.getFileName().toString())) {
					l.add(p.getFileName().toString());
				}
			}
		} catch(Throwable e) {
			e.printStackTrace();
		}
		return l.toArray(new String[l.size()]);
	}

	public static PlayerConfig readPlayerConfig(String playerpath, String playerid) {
        return readPlayerConfig(playerpath, playerid, ControllerBackend.JINPUT);
    }

    public static PlayerConfig readPlayerConfig(String playerpath, String playerid, ControllerBackend backend) {
		Path directory = getPlayerDirectory(playerpath, playerid);
		if (directory == null) {
			Logger.getGlobal().warning("Refusing to load player config with an invalid path or id");
			return null;
		}
		PlayerConfig player = new PlayerConfig();
		final Path path = directory.resolve(configpath);
		final Path path_old = directory.resolve(configpath_old);
		if (Files.exists(path)) {
			try {
				if (!Files.isRegularFile(path) || Files.size(path) > MAX_PLAYER_CONFIG_FILE_SIZE) {
					throw new SerializationException("file is not regular or exceeds " + MAX_PLAYER_CONFIG_FILE_SIZE + " bytes");
				}
				try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				Json json = new Json();
				json.setIgnoreUnknownFields(true);
				PlayerConfig loaded = json.fromJson(PlayerConfig.class, reader);
				if (loaded == null) {
					throw new SerializationException("root value is null");
				}
				player = loaded;
				}
			} catch (IOException | RuntimeException e) {
				Logger.getGlobal().warning("PlayerConfigの読み込み失敗 - Path : " + path.toString() + " , Log : " + e.getMessage());
				SafeFiles.keepCopy(path, "config_backup");
			}
		} else if(Files.exists(path_old)) {
			// 旧コンフィグ読み込み。そのうち削除
			try {
				if (!Files.isRegularFile(path_old) || Files.size(path_old) > MAX_PLAYER_CONFIG_FILE_SIZE) {
					throw new SerializationException("file is not regular or exceeds " + MAX_PLAYER_CONFIG_FILE_SIZE + " bytes");
				}
				try (Reader reader = Files.newBufferedReader(path_old, StandardCharsets.UTF_8)) {
				Json json = new Json();
				json.setIgnoreUnknownFields(true);
				PlayerConfig loaded = json.fromJson(PlayerConfig.class, reader);
				if (loaded == null) {
					throw new SerializationException("root value is null");
				}
				player = loaded;
				}
			} catch(Throwable e) {
				e.printStackTrace();
			}
		}
		player.setId(playerid);
		player.selectControllerBackend(backend);
		player.validate();
		return player;
	}

	public static void write(String playerpath, PlayerConfig player) {
		writeWithResult(playerpath, player);
	}

	public static boolean writeWithResult(String playerpath, PlayerConfig player) {
		if (player == null || bms.player.beatoraja.preview.PreviewGuard.blocks("player config write")) {
			return false;
		}
		Path directory = getPlayerDirectory(playerpath, player.getId());
		if (directory == null) {
			Logger.getGlobal().warning("Refusing to write player config with an invalid path or id");
			return false;
		}
		player.validate();
		try {
			Json json = new Json();
			json.setOutputType(JsonWriter.OutputType.json);
			json.setUsePrototypes(false);
			SafeFiles.write(directory.resolve(configpath), json.prettyPrint(player).getBytes(StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().severe("プレイヤー設定の保存失敗 : " + e);
			e.printStackTrace();
			return false;
		}
		return true;
	}

	public int getMineMode() {
		return mineMode;
	}

	public void setMineMode(int mineMode) {
		this.mineMode = mineMode;
	}

    public int getScrollMode() {
        return scrollMode;
    }

    public void setScrollMode(int scrollMode) {
        this.scrollMode = scrollMode;
    }
    
	public int getScrollSection() {
		return scrollSection;
	}

	public void setScrollSection(int scrollSection) {
		this.scrollSection = scrollSection;
	}

	public double getScrollRate() {
		return scrollRate;
	}

	public void setScrollRate(double scrollRate) {
		this.scrollRate = scrollRate;
	}

    public int getLongnoteMode() {
        return longnoteMode;
    }

    public void setLongnoteMode(int longnoteMode) {
        this.longnoteMode = longnoteMode;
    }

    public double getLongnoteRate() {
        return longnoteRate;
    }

    public void setLongnoteRate(double longnoteRate) {
        this.longnoteRate = longnoteRate;
    }

    private boolean eventMode = false;

	public boolean isEventMode() {
		return eventMode;
	}

	public void setEventMode(boolean eventMode) {
		this.eventMode = eventMode;
	}

	public String getChartReplicationMode() {
		return chartReplicationMode;
	}

	public void setChartReplicationMode(String chartReplicationMode) {
		this.chartReplicationMode = chartReplicationMode;
	}
}

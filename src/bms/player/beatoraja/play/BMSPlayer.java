package bms.player.beatoraja.play;

import static bms.player.beatoraja.CourseData.CourseDataConstraint.*;
import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;

import java.nio.file.Path;
import java.util.*;
import java.util.function.BiFunction;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.AudioConfig.FrequencyType;
import bms.player.beatoraja.input.*;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.pattern.LaneShuffleModifier.*;
import bms.player.beatoraja.play.PracticeConfiguration.PracticeProperty;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry;
import bms.player.beatoraja.play.keylog.KeyPressLog;
import bms.player.beatoraja.play.keylog.KeyPressStats;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.play.skin.SkinAdjustmentOverlay;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreTrophies;
import bms.player.beatoraja.skin.SkinLoader;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinCatalog;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinType;

/**
 * BMSプレイヤー本体
 *
 * @author exch
 */
public class BMSPlayer extends MainState {

	private BMSModel model;

	private final PlayerProperty[] players = new PlayerProperty[1];
	/**
	 * BATTLE の 2P のゲージ。判定・レーン描画は 1P と共有する({@link AbstractJudgeManager} が 1P/2P を分けて数える)。
	 * BATTLE でなければ null
	 */
	private BattleGauge battle2P;
	/**
	 * 1P/2P が最後にコンボを切った時間(TIMER_PLAY 基準の ms)。POOR BGA の表示時間の判定(LR2 の OPTION 247/248, 267/268)に使う。
	 * Long.MIN_VALUE はまだ切っていない
	 */
	private final long[] poorLayerTime = { Long.MIN_VALUE, Long.MIN_VALUE };

	/**
	 * BATTLE の 2P のゲージとゲージログ
	 *
	 * @param type 開始時のゲージの種類
	 */
	private record BattleGauge(AbstractGrooveGauge gauge, FloatArray[] gaugelog, int type) {
	}
	/** 打鍵密度などの計算。スキンが読み込み時に登録するので、プレイヤー登録より前から使える / density computations, registered by the skin while it loads, so it exists before the players */
	private final KeyDensityRegistry keyDensity = new KeyDensityRegistry();
	private LaneProperty laneProperty;

	private BGAProcessor bga;


	private int playtime;
	private final PlayTimeTracker playTimeTracker = new PlayTimeTracker();
	private boolean obsPlayEndNotified;

	/**
	 * キー入力用スレッド
	 */
	private KeyInputProccessor keyinput;
	private ControlInputProcessor control;

	private KeySoundProcessor keysound;

	private int assist = 0;

	private ReplayData playinfo = new ReplayData();
	/**
	 * リプレイデータ
	 */
	private ReplayData replay = null;
	private ReplayData chartReplay;

	private int playspeed = 100;

	/**
	 * リプレイHS保存用 STATE READY時に保存
	 */
	private PlayConfig replayConfig;
    private PlayConfig replayConfig2P;
    private PlayConfig restoredBattle2PConfig;
    private LaneRenderer battleLaneRenderer;

	static final int TIME_MARGIN = 5000;

	private int state = STATE_PRELOAD;

	public static final int STATE_PRELOAD = 0;
	public static final int STATE_PRACTICE = 1;
	public static final int STATE_PRACTICE_FINISHED = 2;
	public static final int STATE_READY = 3;
	public static final int STATE_PLAY = 4;
	public static final int STATE_FAILED = 5;
	public static final int STATE_FINISHED = 6;

	private long prevtime;

	private PracticeConfiguration practice = new PracticeConfiguration();
	private long starttimeoffset;

	private RhythmTimerProcessor rhythm;
	private boolean preparingSkinPreview;
	private final BMSPlayerRule playRule;
	private long startpressedtime;
	/** 判定のキー音・ガイド SE の出力先。null なら本体のオーディオ(スキンプレビューのデモ画面では無音のもの) */
	private AudioDriver keysoundDriver;

	/**
	 * スキンプレビューのデモ画面用。PlayerResource の譜面({@link PlayerResource#getBMSModel()})をそのまま使い、
	 * 譜面オプション・リプレイ・スコアの読み込みは行わない。レーン・判定・ゲージは、スキンを設定した後で
	 * {@link #prepareDemoPlay()} で用意する。
	 *
	 * @param keysound 判定のキー音・ガイド SE の出力先
	 */
	protected BMSPlayer(GameContext main, TimerManager timer, PlayerResource resource, AudioDriver keysound) {
		super(main, MainStateType.PLAY, timer, resource);
		this.model = resource.getBMSModel();
		this.keysoundDriver = keysound;
		playtime = model.getLastTime() + TIME_MARGIN;
		playRule = BMSPlayerRule.getBMSPlayerRule(model.getMode());
	}

	AudioDriver getKeysoundDriver() {
		return keysoundDriver != null ? keysoundDriver : main.getAudioProcessor();
	}

	public BMSPlayer(GameContext main, PlayerResource resource) {
		super(main, MainStateType.PLAY);
		this.model = resource.getBMSModel();
		BMSPlayerMode autoplay = resource.getPlayMode();
		final PlayerConfig config = resource.getPlayerConfig();

		playinfo.randomoption = config.getRandom();
		playinfo.randomLuck = config.getRandomLuck();
		playinfo.randomoption2 = config.getRandom2();
		playinfo.doubleoption = config.getDoubleoption();
		// KEY MODE CONVERT。譜面再現・リプレイの指定があれば以下で置き換える
		KeyModeConvert.Setting convertSetting = config.getKeyModeConvertSetting();

		ReplayData HSReplay = null;

		if(resource.getChartOption() != null) {
			ReplayData chartOption = resource.getChartOption();
			restoreReplayChart(chartOption);
			// ライバルのオプション再現では変換が記録されていないので、旧 BATTLE 以外はプレイヤー設定のまま
			convertSetting = KeyModeConvert.Setting.fromReplay(chartOption, convertSetting);
			Logger.getGlobal().info("譜面再現 : op1 - " + playinfo.randomoption + " seed1 - " + playinfo.randomoptionseed
					 + " op2 - " + playinfo.randomoption2 + " seed2 - " + playinfo.randomoption2seed + " opdp - "+ playinfo.doubleoption
					 + " random - " + Arrays.toString(playinfo.rand));
		}

		if (autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
			if (resource.getCourseBMSModels() != null) {
				// コースモードのリプレイ読み込み
				if (resource.getCourseReplay().length == 0) {
					// コースモード1曲目の処理
					ReplayData[] replays = main.getPlayDataAccessor().readReplayData(resource.getCourseBMSModels(),
							config.getLnmode(), autoplay.id, resource.getConstraint());
					if (replays != null) {
						for (ReplayData rd : replays) {
							resource.addCourseReplay(rd);
						}
						replay = resource.getCurrentCourseReplay();
					} else {
						Logger.getGlobal().info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
						autoplay = BMSPlayerMode.PLAY;
						resource.setPlayMode(autoplay);
					}
				} else {
					// 2曲目以降の処理
					replay = resource.getCurrentCourseReplay();
				}
			} else {
				// 1曲モードのリプレイ読み込み
				replay = main.getPlayDataAccessor().readReplayData(model, config.getLnmode(), autoplay.id);
				if (replay != null) {
					boolean isReplayPatternPlay = false;
					if(main.getInputProcessor().getKeyState(1)) {
						//保存された譜面オプション/Random Seedから譜面再現
						Logger.getGlobal().info("リプレイ再現モード : 譜面");
						restoreReplayChart(replay);
						convertSetting = KeyModeConvert.Setting.fromReplay(replay, config.getKeyModeConvertSetting().withoutConvert());
						isReplayPatternPlay = true;
					} else if(main.getInputProcessor().getKeyState(2)) {
						//保存された譜面オプションログから譜面オプション再現
						Logger.getGlobal().info("リプレイ再現モード : オプション");
						playinfo.randomoption = replay.randomoption;
						playinfo.randomoption2 = replay.randomoption2;
						playinfo.doubleoption = KeyModeConvert.normalizeDoubleOption(replay.doubleoption);
						convertSetting = KeyModeConvert.Setting.fromReplay(replay, config.getKeyModeConvertSetting().withoutConvert());
						isReplayPatternPlay = true;
					}
					if(main.getInputProcessor().getKeyState(4)) {
						//保存されたHSオプションログからHSオプション再現
						Logger.getGlobal().info("リプレイ再現モード : ハイスピード");
						HSReplay = replay;
						isReplayPatternPlay = true;
					}
					if(isReplayPatternPlay) {
						replay = null;
						autoplay = BMSPlayerMode.PLAY;
						resource.setPlayMode(autoplay);
					}
				} else {
					Logger.getGlobal().info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
					autoplay = BMSPlayerMode.PLAY;
					resource.setPlayMode(autoplay);
				}
			}
		}

		boolean score = true;

		// RANDOM構文処理
		if (model.getRandom() != null && model.getRandom().length > 0) {
			if (autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
				playinfo.rand = replay.rand;
			} else if (resource.getReplayData().randomoptionseed != -1) {
				// この処理はMusicResult、QuickRetry時にのみ通る
				playinfo.rand = resource.getReplayData().rand;
			}

			if(playinfo.rand != null && playinfo.rand.length > 0) {
				final BMSModel selected = resource.loadBMSModel(playinfo.rand);
				if (selected != null) {
					model = selected;
					// 暫定処置
					BMSModelUtils.setStartNoteTime(model, 1000);
					BMSPlayerRule.validate(model);
				}
			}
			playinfo.rand = model.getRandom();
			Logger.getGlobal().info("譜面分岐 : " + Arrays.toString(playinfo.rand));
		}
		// 通常プレイの場合は最後のノーツ、オートプレイの場合はBG/BGAを含めた最後のノーツ
		playtime = (autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY ? model.getLastTime() : model.getLastNoteTime()) + TIME_MARGIN;

		if (autoplay.mode == BMSPlayerMode.Mode.REPLAY) applyChartModifiers(autoplay, config);

		if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY) {
			if (config.isBpmguide() && (model.getMinBPM() < model.getMaxBPM())) {
				// BPM変化がなければBPMガイドなし
				assist = Math.max(assist, 1);
				score = false;
			}

			applyChartModifiers(autoplay, config);
			if (assist > 0) score = false;
		}

		Logger.getGlobal().info("譜面オプション設定");
		if (replay != null && replay.pattern != null) {
			// リプレイ譜面再現(PatternModifyLog使用。旧verとの互換性維持用)
			final KeyModeConvert.Setting legacyConvert = KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE)
					.effective(model.getMode());
			if(legacyConvert.convert() == KeyModeConvert.SEVEN_TO_NINE) {
				model.setMode(Mode.POPN_9K);
			}
			legacyConvert.writeTo(playinfo);
			PatternModifier.modify(model, Arrays.asList(replay.pattern));
			Logger.getGlobal().info("リプレイデータから譜面再現 : PatternModifyLog");
		} else if (autoplay.mode != BMSPlayerMode.Mode.PRACTICE) {

			// リプレイデータからのoption/seed再現
			ReplayData rd = null;
			if(replay != null) {
				rd = replay;
				Logger.getGlobal().info("リプレイデータから譜面再現 : option/seed");
			} else if(resource.getReplayData().randomoptionseed != -1) {
				rd = resource.getReplayData();
				Logger.getGlobal().info("前回プレイ時の譜面再現");
			}
			if (rd != null) {
				playinfo.randomoption = rd.randomoption;
				playinfo.randomoptionseed = rd.randomoptionseed;
				playinfo.randomLuck = rd.randomLuck;
				playinfo.randomLuckPercent = rd.randomLuckPercent;
				playinfo.randomoption2 = rd.randomoption2;
				playinfo.randomoption2seed = rd.randomoption2seed;
				playinfo.doubleoption = KeyModeConvert.normalizeDoubleOption(rd.doubleoption);
				convertSetting = KeyModeConvert.Setting.fromReplay(rd, config.getKeyModeConvertSetting().withoutConvert());
			}

			// KEY MODE CONVERT。譜面オプション(RANDOM)は変換の種類に応じて変換の前か後に掛ける
			final Mode sourceMode = model.getMode();
			final KeyModeConvert.Setting convert = convertSetting.effective(sourceMode);
			final Mode targetMode = convert.target(sourceMode);
			final boolean randomAfterConvert = targetMode != null
					&& convert.convert().randomStage() == KeyModeConvert.RandomStage.AFTER_CONVERT;
			final Mode randomMode = randomAfterConvert ? targetMode : sourceMode;
			final ModeModifier convertModifier = keyModeConvertModifier(convert, config, rd != null ? rd : chartReplay);

			Array<PatternModifier> mods = new Array<PatternModifier>();
			if (randomAfterConvert) {
				mods.add(convertModifier);
			}
			// DP譜面オプション
			if(randomMode.player == 2) {
				if (playinfo.doubleoption == 1) {
					mods.add(new PlayerFlipModifier());
				}
				Logger.getGlobal().info("譜面オプション(DP) :  " + playinfo.doubleoption);

				PatternModifier pm = PatternModifier.create(playinfo.randomoption2, 1, randomMode, config.getHranThresholdBPM());
				if(playinfo.randomoption2seed != -1) {
					pm.setSeed(playinfo.randomoption2seed);
				} else {
					playinfo.randomoption2seed = pm.getSeed();
				}
				mods.add(pm);
				Logger.getGlobal().info("譜面オプション(2P) :  " + playinfo.randomoption2 + ", Seed : " + playinfo.randomoption2seed);
			}

			// SP譜面オプション
			PatternModifier pm = PatternModifier.create(playinfo.randomoption, 0, randomMode, config.getHranThresholdBPM());
			applyRandomLuck(targetMode == null ? sourceMode : null);
			if(playinfo.randomoptionseed != -1) {
				pm.setSeed(playinfo.randomoptionseed);
			} else {
				playinfo.randomoptionseed = pm.getSeed();
			}
			mods.add(pm);
			Logger.getGlobal().info("譜面オプション(1P) :  " + playinfo.randomoption + ", Seed : " + playinfo.randomoptionseed);

			if (convertModifier != null && !randomAfterConvert) {
				mods.add(convertModifier);
			}
			if (convertModifier != null) {
				Logger.getGlobal().info("KEY MODE CONVERT : " + convert.convert() + " (" + sourceMode + " -> " + targetMode + ")");
			}

			int[][] patternArray = new int[randomMode.player][];

			for(PatternModifier mod : mods) {
				mod.modify(model);
				if(mod.getAssistLevel() != PatternModifier.AssistLevel.NONE) {
					Logger.getGlobal().info("アシスト譜面オプションが選択されました");
					assist = Math.max(assist, mod.getAssistLevel() == PatternModifier.AssistLevel.ASSIST ? 2 : 1);
					score = false;
				}

				if (mod instanceof LaneShuffleModifier lmod){
					if(lmod.isToDisplay()){
						patternArray[lmod.player] = lmod.getRandomPattern(model.getMode());
					}
				}
			}
//			playinfo.pattern = pattern.toArray(new PatternModifyLog[pattern.size()]);
			playinfo.laneShufflePattern = patternArray;

		}

		if(HSReplay != null && HSReplay.config != null) {
			//保存されたHSオプションログからHSオプション再現
			config.getPlayConfig(model.getMode()).setPlayconfig(HSReplay.config);
            restoredBattle2PConfig = HSReplay.config2P != null ? HSReplay.config2P.clone() : HSReplay.config.clone();
		}

		Logger.getGlobal().info("ゲージ設定");
		if(replay != null) {
			for(int count = (main.getInputProcessor().getKeyState(5) ? 1 : 0) + (main.getInputProcessor().getKeyState(3) ? 2 : 0);count > 0; count--) {
				if (replay.gauge != GrooveGauge.HAZARD && replay.gauge != GrooveGauge.EXHARDCLASS) {
					replay.gauge++;
				}
			}
		}
		if(replay != null && main.getInputProcessor().getKeyState(5)) {
		}
		var selection = replay != null ? PrimaryScoringSelection.resolveReplay(replay, model, resource)
				: PrimaryScoringSelection.resolve(config.getPrimaryScoringRule(resource.getOriginalMode()), model, resource, config.getGauge());
		resource.setPrimaryScoringSelection(selection);
		Logger.getGlobal().info("Primary scoring: " + selection.requested().id() + " -> " + selection.effective().id()
				+ (selection.reason().isEmpty() ? "" : " (" + selection.reason() + ")"));
		playRule = selection.isStandard() ? BMSPlayerRule.getBMSPlayerRule(model.getMode()) : selection.effective().scoreRule();
		prepareScoringSettings(config);
		for (var rule : SecondaryScoringRule.values()) resource.setScoringEligibility(rule,
				ScoringEligibility.resolve(rule, resource.getScoringConfig(), score, assist,
						autoplay.mode != BMSPlayerMode.Mode.PRACTICE));
		var eligibility = resource.getScoringEligibility(selection.effective());
		assist = eligibility.assist();
		score = eligibility.updateScore();
		Logger.getGlobal().info("アシストレベル : " + assist + " - スコア保存 : " + score);

		resource.setUpdateScore(score);
		resource.setUpdateCourseScore(resource.isUpdateCourseScore() && score);
		final int difficulty = resource.getSongdata() != null ? resource.getSongdata().getDifficulty() : 0;
		resource.getSongdata().setBMSModel(model);
		resource.getSongdata().setDifficulty(difficulty);
	}

	/**
	 * 7KEY・9KEY の RANDOM の配置を採点する。シードが決まっていなければ、LUCK の範囲に入る配置のシードを引く。
	 * 引いた結果は通常の RANDOM と同じシードなので、リプレイや譜面再現は LUCK を知らなくても同じ配置になる。
	 *
	 * @param mode RANDOM を掛ける譜面のモード。KEY MODE CONVERT で変換するなら null
	 */
	private void applyRandomLuck(Mode mode) {
		// 段位・コースでは配置を選ばせない
		if (!LaneLuck.supports(mode, playinfo.randomoption) || resource.getCourseBMSModels() != null) {
			playinfo.randomLuck = RandomLuck.NORMAL.id();
			playinfo.randomLuckPercent = -1;
			return;
		}
		// リプレイはプレイ時の採点を使う。運指の側がわからないため、採点のない旧リプレイは採点しない
		if (resource.getPlayMode().mode == BMSPlayerMode.Mode.REPLAY) {
			return;
		}
		final RandomLuck luck = RandomLuck.get(playinfo.randomLuck);
		final long start = System.nanoTime();
		final LaneLuck laneLuck = LaneLuck.create(model, resource.getPlaySide());
		if (playinfo.randomoptionseed == -1) {
			playinfo.randomoptionseed = laneLuck.draw(luck, PatternModifier::newSeed);
		}
		playinfo.randomLuckPercent = laneLuck.percent(laneLuck.shuffle(playinfo.randomoptionseed));
		Logger.getGlobal().info(String.format("RANDOM LUCK : %s - 上位%d%% (配置による負荷の差 %.2f倍, 採点 %dms)",
				luck, playinfo.randomLuckPercent, laneLuck.spread(), (System.nanoTime() - start) / 1000000));
	}

	/** Replay modifiers are restored without changing the user's current configuration. */
	private void restoreReplayChart(ReplayData source) {
		chartReplay = source;
		playinfo.randomoption = source.randomoption;
		playinfo.randomoptionseed = source.randomoptionseed;
		if (source.randomoptionseed != -1) playinfo.randomLuck = source.randomLuck;
		playinfo.randomoption2 = source.randomoption2;
		playinfo.randomoption2seed = source.randomoption2seed;
		playinfo.doubleoption = KeyModeConvert.normalizeDoubleOption(source.doubleoption);
		playinfo.rand = source.rand;
		playinfo.chartModifiers = source.chartModifiers;
	}

	private void prepareScoringSettings(PlayerConfig config) {
		String algorithm = config.getPlayConfig(resource.getOriginalMode()).getPlayconfig().getJudgetype();
		if (replay != null) {
			if (JudgeAlgorithm.isKnown(replay.judgeAlgorithm)) algorithm = replay.judgeAlgorithm;
			else if (replay.config != null && JudgeAlgorithm.isKnown(replay.config.getJudgetype())) algorithm = replay.config.getJudgetype();
		}
		playinfo.judgeAlgorithm = algorithm;
		resource.setScoringJudgeAlgorithm(resource.getPlayMode().mode == BMSPlayerMode.Mode.PRACTICE
				? null : JudgeAlgorithm.valueOf(algorithm));
		playinfo.scoringSettings = replay != null && replay.scoringSettings != null
				? replay.scoringSettings : config.captureScoringSettings();
		resource.setScoringSettings(resource.getPlayMode().mode == BMSPlayerMode.Mode.PRACTICE ? null : playinfo.scoringSettings,
				replay != null ? replay.gauge : config.getGauge());
	}

	/**
	 * KEY MODE CONVERT の設定を playinfo に記録し、変換を掛ける場合はその modifier を返す。
	 * 変換は元のキーモードでのレーンオプションの後に掛ける(RandomStage による)。
	 * 7to9 連打回避のしきい値は保存された値があればそれを使い、プレイヤー設定は変更しない
	 *
	 * @param setting 掛ける変換。譜面のモードで掛けられない場合は OFF にする
	 * @param saved 再現元のリプレイ。なければ null
	 */
	private ModeModifier keyModeConvertModifier(KeyModeConvert.Setting setting, PlayerConfig config, ReplayData saved) {
		final KeyModeConvert.Setting effective = setting.effective(model.getMode());
		effective.writeTo(playinfo);
		playinfo.sevenToNineHranThresholdBPM = saved != null && saved.sevenToNineHranThresholdBPM != null
				? saved.sevenToNineHranThresholdBPM : config.getHranThresholdBPM();
		return effective.target(model.getMode()) != null
				? new ModeModifier(effective, playinfo.sevenToNineHranThresholdBPM) : null;
	}

	private void applyChartModifiers(BMSPlayerMode mode, PlayerConfig config) {
		if (mode.mode == BMSPlayerMode.Mode.PRACTICE) return;
		playinfo.chartModifiers = replay != null ? replay.chartModifiers : playinfo.chartModifiers != null
				? playinfo.chartModifiers : config.captureChartModifiers(config.getChartScoringPlan(model.getSHA256()).seed());
		for (var modifier : ChartScoringPlan.modifiers(playinfo.chartModifiers)) {
			modifier.modify(model);
			if (modifier.getAssistLevel() != PatternModifier.AssistLevel.NONE)
				assist = Math.max(assist, modifier.getAssistLevel() == PatternModifier.AssistLevel.ASSIST ? 2 : 1);
		}
	}

	/**
	 * プレイのゲージを作る。BATTLE では片側(SP 譜面 1 つ分)のノーツ数で増減を決める
	 *
	 * @param player 0:1P 1:2P
	 */
	private AbstractGrooveGauge createPlayGauge(int player, int type) {
		return isBattlePlay()
				? AbstractGrooveGauge.create(BattleSides.gaugeModel(model, player, resource.getOriginalMode()), type, resource.getGaugeConditions(), playRule)
				: AbstractGrooveGauge.create(model, type, resource.getGaugeConditions(), playRule);
	}

	private FloatArray[] createGaugeLog(AbstractGrooveGauge gauge) {
		final FloatArray[] gaugelog = new FloatArray[gauge.getGaugeTypeLength()];
		for (int i = 0; i < gaugelog.length; i++) {
			gaugelog[i] = new FloatArray(playtime / 500 + 2);
		}
		return gaugelog;
	}

	/**
	 * BATTLE なら 2P のゲージを作る。BATTLE でなければ 2P のゲージは無し
	 */
	private void createBattleGauge(int type) {
		poorLayerTime[0] = poorLayerTime[1] = Long.MIN_VALUE;
		if (isBattlePlay()) {
			final AbstractGrooveGauge gauge = createPlayGauge(1, type);
			battle2P = new BattleGauge(gauge, createGaugeLog(gauge), type);
		} else {
			battle2P = null;
		}
	}

	/**
	 * BATTLE でスキンが #FLIPSIDE を指定していれば、1P と 2P の入力を入れ替える。
	 * 判定の初期化({@link AbstractJudgeManager#init})より前に呼ぶ
	 */
	private void applyFlipSide() {
		if (isBattlePlay() && getSkin() instanceof PlaySkin skin && skin.isFlipSide()) {
			laneProperty.swapPlayerSides();
		}
	}

	/**
	 * BATTLE で 1P/2P を分けてプレイするか(譜面が左右に複製されている)
	 */
	private boolean isBattlePlay() {
		return isBattle() && model.getMode().player == 2;
	}

	public SkinType getSkinType() {
		return SkinType.getPlaySkinType(model.getMode(), isBattle());
	}

	@Override
	public SkinOffset getOffsetAll() {
		return Skin.supportsAllOffset(getSkinType()) ? getOffsetValue(SkinProperty.OFFSET_ALL) : null;
	}

	@Override
	public PlaySide getSkinPlaySide() {
		return resource.getPlaySide();
	}

	@Override
	public boolean appliesPendingSkinSettings() {
		var mode = resource.getPlayMode();
		return mode != null && (mode.mode == BMSPlayerMode.Mode.PRACTICE || mode.mode == BMSPlayerMode.Mode.AUTOPLAY);
	}

	/**
	 * KEY MODE CONVERT の BATTLE でプレイしているか(1P/2P 対戦。BATTLE スキンを使う)
	 */
	public boolean isBattle() {
		return KeyModeConvert.isBattle(playinfo);
	}

	public void create() {
		getScoreDataProperty().clearChartRecords();
		resource.setAlternateResultScores(List.of());
		final BMSPlayerMode autoplay = resource.getPlayMode();
		final PlayerConfig config = resource.getPlayerConfig();
		laneProperty = new LaneProperty(model.getMode());
		keysound = new KeySoundProcessor(this);
		// プレイゲージ、初期値設定
		final AbstractGrooveGauge gauge = createPlayGauge(0, replay != null ? replay.gauge : config.getGauge());
		// ゲージログ初期化
		final FloatArray[] gaugelog = createGaugeLog(gauge);
		createBattleGauge(replay != null ? (replay.gauge2P >= 0 ? replay.gauge2P : replay.gauge) : config.getGauge2P());

		final AbstractJudgeManager judge = AbstractJudgeManager.create(this, playRule);
		control = new ControlInputProcessor(this, autoplay);
		keyinput = new KeyInputProccessor(this, laneProperty);

		loadSkin(getSkinType());
		applyFlipSide();

		final SystemSoundManager.SoundType[] guideses = {GUIDESE_PG,GUIDESE_GR,GUIDESE_GD,GUIDESE_BD,GUIDESE_PR,GUIDESE_MS};
		for(int i = 0;i < 6;i++) {
			if(config.isGuideSE()) {
				Path[] paths = main.getSoundManager().getSoundPaths(guideses[i]);
				if(paths.length > 0) {
					main.getAudioProcessor().setAdditionalKeySound(i, true, paths[0].toString());
					main.getAudioProcessor().setAdditionalKeySound(i, false, paths[0].toString());
				}
			} else {
				main.getAudioProcessor().setAdditionalKeySound(i, true, null);
				main.getAudioProcessor().setAdditionalKeySound(i, false, null);
			}
		}

		final BMSPlayerInputProcessor input = main.getInputProcessor();
		if(autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
			input.setPlayConfig(config.getPlayInputConfig(model.getMode(), resource.getPlaySide()));
		} else if (autoplay.mode == BMSPlayerMode.Mode.AUTOPLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
			input.setEnable(false);
		}
		final LaneRenderer lanerender = new LaneRenderer(this, model);
        initBattleLaneRenderer();
		for (CourseData.CourseDataConstraint i : resource.getConstraint()) {
			if (i == NO_SPEED) {
				control.setEnableControl(false);
				break;
			}
		}
		
		players[0] = new PlayerProperty(lanerender, judge, gauge, gaugelog);
		// 手で入力するプレイだけ打鍵数を数える / only plays input by hand count key presses
		players[0].keyPressStats.load(main.getPlayDataAccessor(),
				autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.PRACTICE);

		judge.init(model, resource);
		// BATTLE は 1P/2P を分けて数えるので、全レーンを 1 人分として数える副判定は行わない
		keyinput.setSecondaryJudging(battle2P != null ? null : SecondaryJudgingGroup.create(this, model, resource, playtime * 1_000L,
				replay != null ? replay.gauge : config.getGauge()));

		rhythm = new RhythmTimerProcessor(model,
				(getSkin() instanceof PlaySkin) ? ((PlaySkin) getSkin()).getNoteExpansionRate()[0] != 100 || ((PlaySkin) getSkin()).getNoteExpansionRate()[1] != 100 : false);

		bga = resource.getBGAManager();

		ScoreData score = resource.getPrimaryScoringSelection().isStandard()
				? main.getPlayDataAccessor().readScoreData(model, config.getLnmode())
				: main.getPlayDataAccessor().readRuleBest(resource.getPrimaryScoringSelection().effective(), model.getSHA256(),
						model.containsUndefinedLongNote() ? model.getLntype() : 0);
		Logger.getGlobal().info("スコアデータベースからスコア取得");
		getScoreDataProperty().setChartRecords(score);
		if (score == null) {
			score = new ScoreData();
		}

		if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
			getScoreDataProperty().setTargetScore(0, null, 0, null, model.getTotalNotes());
			practice.create(model, main.getConfig());
			state = STATE_PRACTICE;
		} else {
			
			if(resource.getRivalScoreData() == null || resource.getCourseBMSModels() != null || !resource.getPrimaryScoringSelection().isStandard()) {
				ScoreData targetScore = TargetProperty.getTargetProperty(config.getTargetid()).getTarget(main, judge.getScoreData());
				resource.setTargetScoreData(targetScore);
			} else {
				resource.setTargetScoreData(resource.getRivalScoreData());
			}
			if (battle2P != null) {
				// BATTLE: ターゲットは 2P。スキンのターゲットの値に 2P の現在のスコアを出す
				resource.setTargetScoreData(judge.getScoreData(1));
			}
			getScoreDataProperty().setTargetScore(score.getRuleScore(), score.decodeGhost(),
					resource.getTargetScoreData() != null ? resource.getTargetScoreData().getRuleScore() : 0, null,
					judge.getScoreData().getNotes(), judge.getScoreData().getRuleMaxScore());
			if (battle2P != null) {
				getScoreDataProperty().updateLiveRivalScore(0);
			}
		}
	}

	@Override
	public void render() {
		final PlaySkin skin = (PlaySkin) getSkin();
		if(skin == null) {
			main.changeState(MainStateType.MUSICSELECT);
			return;
		}
		final BMSPlayerMode autoplay = resource.getPlayMode();
		final BMSPlayerInputProcessor input = main.getInputProcessor();
		final PlayerConfig config = resource.getPlayerConfig();

		final long micronow = timer.getNowMicroTime();
		drainKeyPressLogs();

		if(micronow > skin.getInput() * 1000){
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		if(input.startPressed() || input.isSelectPressed()){
			startpressedtime = micronow;
		}
		

		switch (state) {
		// 楽曲ロード
			case STATE_PRELOAD -> {
				if(config.isChartPreview()) {
					if(timer.isTimerOn(141) && micronow > startpressedtime) {
						timer.setTimerOff(141);
						for(PlayerProperty p : players) {
							p.lanerender.init(model);							
						}
					} else if(!timer.isTimerOn(141) && micronow == startpressedtime){
						long  starttime = 0;
						for(TimeLine tl : model.getAllTimeLines()) {
							if(tl.existNote()) {
								starttime = tl.getMicroTime();
								break;
							}
						}
						timer.setMicroTimer(141, micronow - starttime + 1000000);				
					}				
				}
				
				if (resource.mediaLoadFinished() && micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000
						&& micronow - startpressedtime > 1000000) {
					if(config.isChartPreview()) {
						timer.setTimerOff(141);
						for(PlayerProperty p : players) {
							p.lanerender.init(model);							
						}
					}
					bga.prepare(this);
					final long mem = Runtime.getRuntime().freeMemory();
					System.gc();
					final long cmem = Runtime.getRuntime().freeMemory();
					Logger.getGlobal().info("current free memory : " + (cmem / (1024 * 1024)) + "MB , disposed : "
							+ ((cmem - mem) / (1024 * 1024)) + "MB");
					state = STATE_READY;
					timer.setTimerOn(TIMER_READY);
					play(PLAY_READY);
					Logger.getGlobal().info("STATE_READYに移行");
				}
				if(!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)){
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
			}
			// practice mode
			case STATE_PRACTICE -> {
				if (timer.isTimerOn(TIMER_PLAY)) {
					resource.reloadBMSFile();
					if (resource.getBMSModel() == null) {
						// プレイ中に譜面ファイルがなくなった。PLAY への遷移は選曲画面に置き換わる。 / The chart file is gone; this leads to selection.
						main.changeState(MainStateType.PLAY);
						return;
					}
					model = resource.getBMSModel();
					resource.getSongdata().setBMSModel(model);
					for(PlayerProperty p : players) {
						p.lanerender.init(model);							
					}
					keyinput.setKeyBeamStop(false);
					timer.setTimerOff(TIMER_PLAY);
					timer.setTimerOff(TIMER_RHYTHM);
					timer.setTimerOff(TIMER_FAILED);
					timer.setTimerOff(TIMER_FADEOUT);
					timer.setTimerOff(TIMER_ENDOFNOTE_1P);

					for(int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_DANCE; i++) timer.setTimerOff(i);
				}
				if(!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)){
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
				control.setEnableControl(false);
				control.setEnableCursor(false);
				practice.processInput(input);

				if (input.getKeyState(0) && resource.mediaLoadFinished() &&  micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000
						&& micronow - startpressedtime > 1000000) {
					PracticeProperty property = practice.getPracticeProperty();
					control.setEnableControl(true);
					control.setEnableCursor(true);
					final FrequencyType freqOption = main.getConfig().getAudioConfig().getFreqOption();
					final AudioDriver audio = main.getAudioProcessor();
					final float freqRate = property.freq / 100f;
					if (property.freq != 100) {
						BMSModelUtils.changeFrequency(model, freqRate);
					}
					if (freqOption == FrequencyType.SPEED) {
						audio.setGlobalPitch(1f);
						audio.setModel(model, freqRate);
					} else if (freqOption == FrequencyType.FREQUENCY) {
						audio.setGlobalPitch(freqRate);
					}
					model.setTotal(property.total);
					PracticeModifier pm = new PracticeModifier(property.starttime * 100 / property.freq,
							property.endtime * 100 / property.freq, property.gaugetype);
					pm.modify(model);
					if (model.getMode().player == 2) {
						if (property.doubleop == 1) {
							new PlayerFlipModifier().modify(model);
						}
						PatternModifier.create(property.random2, 1, model.getMode(), config.getHranThresholdBPM()).modify(model);
					}
					PatternModifier.create(property.random, 0, model.getMode(), config.getHranThresholdBPM()).modify(model);

					preparePracticePlayers(property);
					skin.pomyu.init();
					starttimeoffset = (property.starttime > 1000 ? property.starttime - 1000 : 0) * 100 / property.freq;
					playtime = (property.endtime + 1000) * 100 / property.freq + TIME_MARGIN;
					bga.prepare(this);
					state = STATE_READY;
					// setModel等の同期処理で時間が経過しているため、タイマーを更新してからREADYタイマーを設定
					timer.update();
					timer.setTimerOn(TIMER_READY);
					play(PLAY_READY);
					Logger.getGlobal().info("STATE_READYに移行");
				}
			}
			// practice終了
			case STATE_PRACTICE_FINISHED -> {
				if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
					input.setEnable(true);
					input.setStartTime(0);
					main.changeState(MainStateType.MUSICSELECT);
				}
			}
			// GET READY
			case STATE_READY -> {
				if (timer.getNowTime(TIMER_READY) > skin.getPlaystart()) {
					replayConfig = players[0].lanerender.getPlayConfig().clone();
                    replayConfig2P = battleLaneRenderer != null ? battleLaneRenderer.getPlayConfig().clone() : null;
					state = STATE_PLAY;
					obsPlayEndNotified = false;
					timer.setMicroTimer(TIMER_PLAY, micronow - starttimeoffset * 1000);
					playTimeTracker.start(micronow, starttimeoffset * 1000, (long) (playtime - TIME_MARGIN) * 1000);
					timer.setMicroTimer(TIMER_RHYTHM, micronow - starttimeoffset * 1000);

					// Change the clock origin and start the stream before another device poll can run.
					synchronized (input.getKeyBoardInputProcesseor()) {
						input.setStartTime(micronow + timer.getStartMicroTime() - starttimeoffset * 1000);
						input.setKeyLogMarginTime(resource.getMarginTime());
						keyinput.startJudge(model, replay != null ? replay.keylog : null, resource.getMarginTime(),
								replay != null ? replay.keyboardEventKeys : null,
                                replay != null ? replay.controllerEventKeys : null,
                                replay != null ? replay.mouseScratchEventKeys : null);
					}
					keysound.startBGPlay(model, starttimeoffset * 1000);
					Logger.getGlobal().info("STATE_PLAYに移行");
				}
			}
			// プレイ
			case STATE_PLAY -> {
				final long deltatime = micronow - prevtime;
				final long deltaplay = deltatime * (100 - playspeed) / 100;
				PracticeProperty property = practice.getPracticeProperty();
				timer.setMicroTimer(TIMER_PLAY, timer.getMicroTimer(TIMER_PLAY) + deltaplay);
				final long ptime = timer.getNowTime(TIMER_PLAY);
				playTimeTracker.update(micronow, timer.getNowMicroTime(TIMER_PLAY));
				final var judgeEnd = players[0].judge.playEnd(ptime, playtime);
				final boolean judgementSettlesEnd = judgeEnd != AbstractJudgeManager.PlayEnd.UNSYNCHRONIZED;

				for(PlayerProperty p : players) {
					rhythm.update(this, deltatime, p.lanerender.getNowBPM(), property.freq);

					final boolean gaugeFailed = judgementSettlesEnd ? judgeEnd == AbstractJudgeManager.PlayEnd.FAILED
							: p.gauge.isFailed();
					for(int i = 0; i < p.gaugelog.length; i++) {
						if (p.gaugelog[i].size <= ptime / 500) {
							p.gaugelog[i].add(p.gauge.getValue(i));
						}
					}
					timer.switchTimer(TIMER_GAUGE_MAX_1P, p.gauge.getGauge().isMax());
					
					// BATTLE は 1P と 2P の両方が落ちたら閉店する。片方だけ落ちたらそのまま続ける
					final boolean battleFailed = updateBattleGauge(ptime);
					if (updateGaugeAutoShift(p.gauge, resource.getScoringConfig(), gaugeFailed) && battleFailed) {
						state = STATE_FAILED;
						playTimeTracker.stop(micronow, timer.getNowMicroTime(TIMER_PLAY));
						timer.setTimerOn(TIMER_FAILED);
						if (resource.mediaLoadFinished()) {
							main.getAudioProcessor().stop((Note) null);
						}
						play(PLAY_STOP);
						Logger.getGlobal().info("STATE_FAILEDに移行");
					}

				}

				skin.pomyu.updateTimer(this);

				// 判定が壊れたときは、判定側の終了を待たずに曲の時間で終える / A broken judge never reports its end; finish by time
				if (shouldFinishSong(state, judgingFailed && judgeEnd == AbstractJudgeManager.PlayEnd.PLAYING
						? AbstractJudgeManager.PlayEnd.UNSYNCHRONIZED : judgeEnd, ptime, playtime)) {
					state = STATE_FINISHED;
					playTimeTracker.stop(micronow, timer.getNowMicroTime(TIMER_PLAY));
					timer.setTimerOn(TIMER_MUSIC_END);
					for(int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_2P_BAD; i++) {
						timer.setTimerOff(i);
					}
					timer.setTimerOff(TIMER_PM_CHARA_DANCE);

					Logger.getGlobal().info("STATE_FINISHEDに移行");
				} else if(playtime - TIME_MARGIN < ptime) {
					timer.switchTimer(TIMER_ENDOFNOTE_1P, true);
				}
			}
			// 閉店処理
			case STATE_FAILED -> {
				notifyObsPlayEnd();
				stopJudging();
				keysound.stopBGPlay();
				if ((input.startPressed() ^ input.isSelectPressed()) && resource.getCourseBMSModels() == null
						&& autoplay.mode == BMSPlayerMode.Mode.PLAY) {
					// BATTLE はスコアを保存しないので、アシスト扱いでも同じ譜面でリプレイできる
					if (!resource.isUpdateScore() && !isBattle()) {
						resource.getReplayData().randomoptionseed = -1;
						Logger.getGlobal().info("アシストモード時は同じ譜面でリプレイできません");
					} else if (input.startPressed()) {
						resource.getReplayData().randomoptionseed = -1;
						Logger.getGlobal().info("オプションを変更せずリプレイ");
					} else {
						resource.setScoreData(createScoreData());
						Logger.getGlobal().info("同じ譜面でリプレイ");
					}
					saveConfig();
					resource.reloadBMSFile();
					main.changeState(MainStateType.PLAY);
				} else if (timer.getNowTime(TIMER_FAILED) > skin.getClose()) {
					main.getAudioProcessor().setGlobalPitch(1f);
					if (resource.mediaLoadFinished()) {
						resource.getBGAManager().stop();
					}
					if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
						resource.setScoreData(createScoreData());
					}
					final PlayerProperty player = players[0];
					resource.setCombo(player.judge.getCourseCombo());
					resource.setMaxcombo(player.judge.getCourseMaxcombo());
					saveConfig();
					if (timer.isTimerOn(TIMER_PLAY)) {
						for (long l = timer.getTimer(TIMER_FAILED) - timer.getTimer(TIMER_PLAY); l < playtime + 500; l += 500) {
							for(int i = 0; i < player.gaugelog.length; i++) {
								player.gaugelog[i].add(0f);
							}
							if (battle2P != null) {
								for (FloatArray log : battle2P.gaugelog) {
									log.add(0f);
								}
							}
						}
					}
					resource.setGauge(player.gaugelog);
					resource.setGrooveGauge(player.gauge);
					setBattleGaugeResult();
					resource.setAssist(assist);
					input.setEnable(true);
					input.setStartTime(0);
					if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
						state = STATE_PRACTICE;
					} else if (resource.getScoreData() != null) {
						main.changeState(MainStateType.RESULT);
					} else {
						main.changeState(MainStateType.MUSICSELECT);
					}
				}
			}
			// 完奏処理
			case STATE_FINISHED -> {
				notifyObsPlayEnd();
				stopJudging();
				keysound.stopBGPlay();
				if (timer.getNowTime(TIMER_MUSIC_END) > skin.getFinishMargin()) {
					timer.switchTimer(TIMER_FADEOUT, true);
				}
				if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
					main.getAudioProcessor().setGlobalPitch(1f);
					resource.getBGAManager().stop();

					if (autoplay.mode == BMSPlayerMode.Mode.PLAY || autoplay.mode == BMSPlayerMode.Mode.REPLAY) {
						resource.setScoreData(createScoreData());
					}
					final PlayerProperty player = players[0];
					resource.setCombo(player.judge.getCourseCombo());
					resource.setMaxcombo(player.judge.getCourseMaxcombo());
					saveConfig();
					resource.setGauge(player.gaugelog);
					resource.setGrooveGauge(player.gauge);
					setBattleGaugeResult();
					resource.setAssist(assist);
					input.setEnable(true);
					input.setStartTime(0);
					if (autoplay.mode == BMSPlayerMode.Mode.PRACTICE) {
						state = STATE_PRACTICE;
					} else if (resource.getScoreData() != null) {
						Logger.getGlobal().info("\"score\": " + resource.getScoreData());
						main.changeState(MainStateType.RESULT);
					} else {
						if (resource.mediaLoadFinished()) {
							main.getAudioProcessor().stop((Note) null);
						}
						if (resource.getCourseBMSModels() != null && resource.nextCourse()) {
							main.changeState(MainStateType.PLAY);
						} else if(resource.nextSong()){
							main.changeState(MainStateType.DECIDE);
						} else {
							main.changeState(MainStateType.MUSICSELECT);
						}
					}
				}
			}
		}

		prevtime = micronow;
	}

	/**
	 * スキンプレビューのデモ画面用。譜面の最初から、レーン・判定・ゲージを用意し直す(オートプレイ)。
	 * 入力・音・BGA・スコアの読み込みは行わない。2回目以降はノーツの判定を消してやり直す
	 *
	 * @param gaugeType ゲージの種類
	 */
	protected final void prepareDemoPlay(int gaugeType) {
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = 0; lane < model.getMode().key; lane++) {
				for (Note note : new Note[] { tl.getNote(lane), tl.getHiddenNote(lane) }) {
					if (note != null) {
						note.setState(0);
						note.setMicroPlayTime(0);
					}
				}
			}
		}
		laneProperty = new LaneProperty(model.getMode());
		applyFlipSide();
		final AbstractGrooveGauge gauge = createPlayGauge(0, gaugeType);
		final FloatArray[] gaugelog = createGaugeLog(gauge);
		createBattleGauge(gaugeType);
		final AbstractJudgeManager judge = AbstractJudgeManager.create(this, playRule);
		keyinput = new KeyInputProccessor(this, laneProperty);
		final LaneRenderer lanerender;
		if (players[0] != null) {
			lanerender = players[0].lanerender;
			lanerender.init(model);
		} else {
			lanerender = new LaneRenderer(this, model);
		}
		players[0] = new PlayerProperty(lanerender, judge, gauge, gaugelog);
        initBattleLaneRenderer();
		judge.init(model, resource);
		rhythm = new RhythmTimerProcessor(model, getSkin() instanceof PlaySkin skin
				&& (skin.getNoteExpansionRate()[0] != 100 || skin.getNoteExpansionRate()[1] != 100));
		bga = resource.getBGAManager();
		if (getSkin() instanceof PlaySkin skin) {
			skin.pomyu.init();
		}
		state = STATE_PRELOAD;
		prevtime = 0;
	}

	/**
	 * オートプレイで、このノーツを押すか。スキンプレビューのデモ画面が、ミスや閉店を見せるときに false を返す
	 * (押さなかったノーツは、本物と同じように見逃し POOR になる)
	 */
	protected boolean autoplayPresses(Note note) {
		return true;
	}

	/**
	 * スキンプレビューのデモ画面用。本物のオートプレイと同じ順(ロード → READY → プレイ → 完奏 → フェードアウト)に
	 * 1フレーム進める。ゲージが尽きたら閉店(FAILED)して、スキンの close 時間の後に終わる。
	 * 判定はこのスレッドで行い、入力・音・BGA・スコアの保存・画面遷移は行わない。
	 *
	 * @return フェードアウト(閉店なら close 時間)が終わったら true
	 */
	protected final boolean advanceDemoPlay() {
		final PlaySkin skin = (PlaySkin) getSkin();
		final long micronow = timer.getNowMicroTime();
		if (micronow > skin.getInput() * 1000L) {
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		final PlayerProperty p = players[0];
		boolean finished = false;
		switch (state) {
			case STATE_PRELOAD -> {
				if (micronow > (skin.getLoadstart() + skin.getLoadend()) * 1000L) {
					state = STATE_READY;
					timer.setTimerOn(TIMER_READY);
				}
				if (!timer.isTimerOn(TIMER_PM_CHARA_1P_NEUTRAL) || !timer.isTimerOn(TIMER_PM_CHARA_2P_NEUTRAL)) {
					timer.setTimerOn(TIMER_PM_CHARA_1P_NEUTRAL);
					timer.setTimerOn(TIMER_PM_CHARA_2P_NEUTRAL);
				}
			}
			case STATE_READY -> {
				if (timer.getNowTime(TIMER_READY) > skin.getPlaystart()) {
					state = STATE_PLAY;
					timer.setMicroTimer(TIMER_PLAY, micronow);
					timer.setMicroTimer(TIMER_RHYTHM, micronow);
				}
			}
			case STATE_PLAY -> {
				final long ptime = timer.getNowTime(TIMER_PLAY);
				p.judge.updateAutoplay(timer.getNowMicroTime(TIMER_PLAY));
				rhythm.update(this, micronow - prevtime, p.lanerender.getNowBPM(), practice.getPracticeProperty().freq);
				for (int i = 0; i < p.gaugelog.length; i++) {
					if (p.gaugelog[i].size <= ptime / 500) {
						p.gaugelog[i].add(p.gauge.getValue(i));
					}
				}
				timer.switchTimer(TIMER_GAUGE_MAX_1P, p.gauge.getGauge().isMax());
				skin.pomyu.updateTimer(this);
				final boolean battleFailed = updateBattleGauge(ptime);
				if (p.gauge.isFailed() && battleFailed) {
					state = STATE_FAILED;
					timer.setTimerOn(TIMER_FAILED);
				} else if (ptime > playtime) {
					state = STATE_FINISHED;
					timer.setTimerOn(TIMER_MUSIC_END);
					for (int i = TIMER_PM_CHARA_1P_NEUTRAL; i <= TIMER_PM_CHARA_2P_BAD; i++) {
						timer.setTimerOff(i);
					}
					timer.setTimerOff(TIMER_PM_CHARA_DANCE);
				} else if (playtime - TIME_MARGIN < ptime) {
					timer.switchTimer(TIMER_ENDOFNOTE_1P, true);
				}
			}
			case STATE_FINISHED -> {
				if (timer.getNowTime(TIMER_MUSIC_END) > skin.getFinishMargin()) {
					timer.switchTimer(TIMER_FADEOUT, true);
				}
				finished = timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout();
			}
			case STATE_FAILED -> finished = timer.getNowTime(TIMER_FAILED) > skin.getClose();
			default -> {
			}
		}
		keyinput.input();
		prevtime = micronow;
		return finished;
	}

	public void setPlaySpeed(int playspeed) {
		this.playspeed = playspeed;
		if (main.getConfig().getAudioConfig().getFastForward() == FrequencyType.FREQUENCY) {
			main.getAudioProcessor().setGlobalPitch(playspeed / 100f);
		}
	}

	public int getPlaySpeed() {
		return playspeed;
	}

	public void input() {
		control.input();
		keyinput.input();
	}

	public boolean canAdjustSkin() {
		return SkinAdjustmentOverlay.allows(resource.getPlayMode().mode)
				&& getSkin() instanceof PlaySkin skin && skin.getEditableNoteProperties() != null;
	}

	static boolean allowsSkinPreview(BMSPlayerMode.Mode mode, int state, boolean playTimerOn) {
		return mode == BMSPlayerMode.Mode.PRACTICE && state == STATE_PRACTICE && !playTimerOn;
	}

	public boolean canPreviewSkin() {
		return allowsSkinPreview(resource.getPlayMode().mode, state, timer.isTimerOn(TIMER_PLAY))
				&& canAdjustSkin() && !getSkin().isTextInputActive();
	}

	public List<SkinHeader> previewSkinChoices() {
		if (!canPreviewSkin()) return List.of();
		return SkinCatalog.discover(resource.getConfig(), Path.of(resource.getConfig().getSkinpath()), getSkinType());
	}

	public boolean applySkinPreview(SkinHeader target, SkinConfig.Property draft) {
		return applySkinPreview(target, draft, (type, candidate) -> SkinLoader.loadPracticePreview(this, type, candidate));
	}

	boolean applySkinPreview(SkinConfig.Property draft, BiFunction<SkinType, SkinConfig, Skin> loader) {
		return applySkinPreview(null, draft, loader);
	}

	boolean applySkinPreview(SkinHeader target, SkinConfig.Property draft, BiFunction<SkinType, SkinConfig, Skin> loader) {
		if (preparingSkinPreview || !canPreviewSkin()) return false;
		preparingSkinPreview = true;
		try {
			return replacePracticeSkin(target, draft, loader);
		} finally {
			preparingSkinPreview = false;
		}
	}

	public boolean isPreparingSkinPreview() { return preparingSkinPreview; }

	private boolean replacePracticeSkin(SkinHeader target, SkinConfig.Property draft, BiFunction<SkinType, SkinConfig, Skin> loader) {
		var previous = (PlaySkin) getSkin();
		var saved = previous.getEditableNoteProperties();
		var type = getSkinType();
		if (type == null) return false;
		var profile = resource.getPlayerConfig();
		var side = resource.getPlaySide();
		var configured = profile.getSkinConfig(type, side);
		if (configured == null || configured.getProperties() != saved) return false;
		if (target != null && (!SkinCatalog.supports(target, type) || target.getPath() == null)) return false;
		String path = target == null ? configured.getPath() : target.getPath().toString();
		boolean switching = !SkinCatalog.samePath(path, configured.getPath());
		if (switching) {
			var settings = historicalSkinProperties(profile, side, path);
			draft = settings.candidateFor(settings.getPendingSelection());
		}
		var candidateConfig = new SkinConfig(path);
		candidateConfig.setProperties(draft);
		var loaded = loader.apply(type, candidateConfig);
		if (!(loaded instanceof PlaySkin candidate) || (switching && !SkinCatalog.supports(candidate.header, type))) {
			if (loaded != null) loaded.dispose();
			Logger.getGlobal().warning("Practice skin preview could not load: " + path);
			return false;
		}
		RhythmTimerProcessor nextRhythm;
		try {
			var expansion = candidate.getNoteExpansionRate();
			nextRhythm = new RhythmTimerProcessor(model, expansion[0] != 100 || expansion[1] != 100);
		} catch (RuntimeException failure) {
			candidate.dispose();
			Logger.getGlobal().log(java.util.logging.Level.WARNING, "Practice skin preview rhythm preparation failed", failure);
			return false;
		}
		if (!tryReplaceSkin(candidate)) return false;

		rhythm = nextRhythm;
		if (switching) {
			var selected = new SkinConfig(path);
			selected.setProperties(draft.candidateFor(null));
			rememberPracticeSkins(profile, side, configured, selected);
			profile.setSkinConfig(type, side, selected);
			candidate.setEditableNoteProperties(selected.getProperties());
			return true;
		}
		saved.setOption(draft.getOption());
		saved.setFile(draft.getFile());
		saved.setOffset(draft.getOffset());
		saved.setNumber(draft.getNumber());
		saved.setPendingSelection(null);
		candidate.setEditableNoteProperties(saved);
		return true;
	}

	private static SkinConfig.Property historicalSkinProperties(PlayerConfig profile, PlaySide side, String path) {
		var history = profile.getSkinHistory(side);
		if (history != null) {
			for (var skin : history)
				if (skin != null && skin.getProperties() != null && SkinCatalog.samePath(skin.getPath(), path))
					return skin.getProperties();
		}
		return new SkinConfig.Property();
	}

	private static void rememberPracticeSkins(PlayerConfig profile, PlaySide side, SkinConfig previous, SkinConfig selected) {
		var history = new ArrayList<SkinConfig>();
		history.add(selected);
		history.add(previous);
		if (profile.getSkinHistory(side) != null) {
			for (var item : profile.getSkinHistory(side))
				if (item != null && !SkinCatalog.samePath(item.getPath(), previous.getPath())
						&& !SkinCatalog.samePath(item.getPath(), selected.getPath())) history.add(item);
		}
		profile.setSkinHistory(side, history.toArray(SkinConfig[]::new));
	}

	public KeyInputProccessor getKeyinput() {
		return keyinput;
	}

	public int getState() {
		return state;
	}

	public LaneRenderer getLanerender() {
		return getLanerender(0);
	}

    public LaneRenderer getLanerender(int player) {
        if (player == 1 && battleLaneRenderer != null) return battleLaneRenderer;
        final int index = player >= 0 && player < players.length ? player : 0;
        return players[index] != null ? players[index].lanerender : null;
    }

    private void initBattleLaneRenderer() {
        if (!isBattlePlay()) return;
        if (battleLaneRenderer == null) battleLaneRenderer = new LaneRenderer(this, model, 1);
        else battleLaneRenderer.init(model);
    }

    PlayConfig battle2PDisplayConfig() {
        final PlayModeConfig mode = resource.getPlayerConfig().getPlayConfig(model.getMode());
        final PlayConfig base = mode.getPlayconfig().clone();
        final PlayConfig saved = restoredBattle2PConfig != null ? restoredBattle2PConfig : mode.getBattle2PPlayconfig();
        // HS-FIX and other modifiers remain common.
        base.setHispeed(saved.getHispeed());
        base.setDuration(saved.getDuration());
        base.setLanecover(saved.getLanecover());
        base.setEnablelanecover(saved.isEnablelanecover());
        base.setNoteVisibility(saved.getNoteVisibility());
        return base;
    }

	public LaneProperty getLaneProperty() {
		return laneProperty;
	}

	private void saveConfig() {
		// 曲の終わり(完奏・途中終了・リトライ・練習)はすべてここを通る / Every end of a song comes here
		players[0].judge.finishTimingAutoAdjust();
		saveConfig(0);
        if (battleLaneRenderer != null) saveConfig(1);
	}

	private void saveConfig(int player) {
		final LaneRenderer lanerender = getLanerender(player);
		for (CourseData.CourseDataConstraint c : resource.getConstraint()) {
			if (c == NO_SPEED) {
				return;
			}
		}
        final PlayModeConfig mode = resource.getPlayerConfig().getPlayConfig(model.getMode());
        PlayConfig pc = player == 1 ? mode.getBattle2PPlayconfig() : mode.getPlayconfig();
		if (lanerender.getPlayConfig().getFixhispeed() != PlayConfig.FIX_HISPEED_OFF) {
			pc.setDuration(lanerender.getDuration());
		} else {
			pc.setHispeed(lanerender.getHispeed());
		}
		pc.setLanecover(lanerender.getLanecover());
        if (isBattle()) pc.setEnablelanecover(lanerender.isEnableLanecover());
		pc.setLift(lanerender.getLiftRegion());
		pc.setHidden(lanerender.getHiddenCover());
        pc.setNoteVisibility(lanerender.getPlayConfig().getNoteVisibility());
	}

	public ScoreData createScoreData() {
		return createScoreData(0);
	}
	private static boolean hasJudgedNotes(ScoreData score) {
		return score != null && score.getJudgeCount(0) + score.getJudgeCount(1)
				+ score.getJudgeCount(2) + score.getJudgeCount(3) > 0;
	}
	private boolean hasIndependentBeatorajaJudgments() {
		return !resource.getPrimaryScoringSelection().isStandard() && resource.getAlternateResultScores().stream()
				.anyMatch(result -> result.ruleId().equals(SecondaryScoringRule.BEATORAJA.id())
						&& result.score() != null && Objects.equals(result.score().getSha256(), model.getSHA256()) && hasJudgedNotes(result.score()));
	}

	public ScoreData createScoreData(int player) {
		final AbstractJudgeManager judge = players[player].judge;
		final AbstractGrooveGauge gauge = players[player].gauge;
		final PlayerConfig config = resource.getPlayerConfig();
		ScoreData score = judge.getScoreData();
		resource.setScoringTiming(resource.getPrimaryScoringSelection().effective().id(), judge.getTimingData());
		score.setPlaytime(playTimeTracker.getPlaytime());
		if (resource.getCourseBMSModels() == null
				&& !hasJudgedNotes(score) && !hasIndependentBeatorajaJudgments()) {
			return null;
		}

		ClearType comboClear = state == STATE_FINISHED && assist == 0 && resource.getCourseBMSModels() == null
				? judge.getCompletedComboClear() : null;
		ClearType clear = comboClear != null ? comboClear : ClearType.Failed;
		if (comboClear == null && state != STATE_FAILED && gauge.isQualified()) {
			if (assist > 0) {
				if(resource.getCourseBMSModels() == null) clear = assist == 1 ? ClearType.LightAssistEasy : ClearType.AssistEasy;
			} else {
				if (judge.getPastNotes() == judge.getCombo()) {
					if (judge.getJudgeCount(2) == 0) {
						if (judge.getJudgeCount(1) == 0) {
							clear = ClearType.Max;
						} else {
							clear = ClearType.Perfect;
						}
					} else {
						clear = ClearType.FullCombo;
					}
				} else if (resource.getCourseBMSModels() == null) {
					clear = gauge.getClearType();
				}
			}
		}
		score.setClear(clear.id);
		score.setGauge(gauge.isTypeChanged() ? -1 : gauge.getType());
		score.setOption(playinfo.randomoption + (model.getMode().player == 2
				? (playinfo.randomoption2 * 10 + playinfo.doubleoption * 100) : 0));
		score.setSeed((model.getMode().player == 2 ? playinfo.randomoption2seed * 65536 * 256 : 0) + playinfo.randomoptionseed);
		score.encodeGhost(judge.getGhost());
		// リプレイデータ保存。スコア保存されない場合はリプレイ保存しない
		final ReplayData replay = resource.getReplayData();
		replay.player = main.getPlayerConfig().getName();
		replay.sha256 = model.getSHA256();
		replay.mode = config.getLnmode();
		replay.date = Calendar.getInstance().getTimeInMillis() / 1000;
		replay.keylog = main.getInputProcessor().getKeyInputLog();
		replay.keyinput = null;
		replay.keyboardEventKeys = main.getInputProcessor().getKeyboardReplayKeys();
        replay.controllerEventKeys = main.getInputProcessor().getControllerReplayKeys();
        replay.mouseScratchEventKeys = main.getInputProcessor().getMouseScratchReplayKeys();
//		replay.pattern = playinfo.pattern;
		replay.laneShufflePattern = playinfo.laneShufflePattern;
		replay.rand = playinfo.rand;
		replay.gauge = config.getGauge();
		replay.gauge2P = battle2P != null ? battle2P.type : -1;
		replay.primaryScoringRuleId = resource.getPrimaryScoringSelection().effective().id();
		replay.requestedPrimaryScoringRuleId = resource.getPrimaryScoringSelection().requested().id();
		replay.primaryScoringFallbackReason = resource.getPrimaryScoringSelection().reason();
		replay.scoringFrameUs = playRule == BMSPlayerRule.Angolmois ? AngolmoisEngine.FRAME_US : 0;
		replay.chartModifiers = playinfo.chartModifiers;
		replay.scoringSettings = playinfo.scoringSettings;
		replay.judgeAlgorithm = playinfo.judgeAlgorithm;
		replay.sevenToNineHranThresholdBPM = playinfo.sevenToNineHranThresholdBPM;
		replay.randomoption = playinfo.randomoption;
		replay.randomoptionseed = playinfo.randomoptionseed;
		replay.randomLuck = playinfo.randomLuck;
		replay.randomLuckPercent = playinfo.randomLuckPercent;
		replay.randomoption2 = playinfo.randomoption2;
		replay.randomoption2seed = playinfo.randomoption2seed;
		replay.doubleoption = playinfo.doubleoption;
		KeyModeConvert.Setting.fromReplay(playinfo, KeyModeConvert.Setting.NONE).writeTo(replay);
		replay.config = replayConfig;
        replay.config2P = replayConfig2P;

		score.setPassnotes(judge.getPastNotes());
		score.setMinbp(score.getEbd() + score.getLbd() + score.getEpr() + score.getLpr() + score.getEms() + score.getLms() + score.getNotes() - judge.getPastNotes());
		
		judge.completeScoreStatistics();

		fillSharedScoreMetadata(score);
		return score;
	}

	private void fillSharedScoreMetadata(ScoreData score) {
		fillSharedScoreMetadata(score, assist);
	}
	private void fillSharedScoreMetadata(ScoreData score, int scoringAssist) {
		score.setPlaytime(playTimeTracker.getPlaytime());
		score.setOption(playinfo.randomoption + (model.getMode().player == 2
				? playinfo.randomoption2 * 10 + playinfo.doubleoption * 100 : 0));
		score.setSeed((model.getMode().player == 2 ? playinfo.randomoption2seed * 65536 * 256 : 0) + playinfo.randomoptionseed);
		score.setAssist(scoringAssist);
		score.setDeviceType(main.getInputProcessor().getDeviceType());
		score.setSkin(getSkin().header.getName());
		if (score.getClear() != ClearType.Failed.id && scoringAssist > 0)
			score.setClear(scoringAssist == 1 ? ClearType.LightAssistEasy.id : ClearType.AssistEasy.id);
	}

	private volatile boolean judgingFailed;

	/**
	 * 判定スレッドで例外が起きたときに呼ぶ。プレイは続けるが、正しくないスコアは保存しない。
	 * Called from the judge thread after an exception. Play goes on, but the unreliable score is not saved.
	 */
	void judgingFailed() {
		judgingFailed = true;
		resource.setUpdateScore(false);
		resource.setUpdateCourseScore(false);
		for (var rule : SecondaryScoringRule.values()) {
			final var eligibility = resource.getScoringEligibility(rule);
			if (eligibility != null) resource.setScoringEligibility(rule, new ScoringEligibility(false, eligibility.assist()));
		}
		final var messages = main.getMessageRenderer();
		if (messages != null) {
			messages.addMessage("判定処理でエラーが発生したため、このスコアは保存されません", 10000, com.badlogic.gdx.graphics.Color.RED, 0);
		}
	}

	private void notifyObsPlayEnd() {
		if (!obsPlayEndNotified) {
			obsPlayEndNotified = true;
			main.obsPlayEnded();
		}
	}

	private void stopJudging() {
		if (keyinput == null) return;
		var results = keyinput.stopJudge(state == STATE_FINISHED);
		saveKeyPressStats();
		if (results.isEmpty()) return;
		var display = new ArrayList<PlayerResource.AlternateResultScore>(results.size());
		for (var result : results) {
			var rule = result.rule();
			var secondary = result.judgment();
			Logger.getGlobal().info(rule.displayName() + " secondary result: " + secondary.outcome());
			try {
				var data = main.getPlayDataAccessor();
				var attempt = secondary.toLocalAttempt(model);
				var score = attempt.toScoreData(model.getMode());
				var eligibility = resource.getScoringEligibility(rule);
				fillSharedScoreMetadata(score, eligibility.assist());
				score.setTrophy(ScoreTrophies.merge(null, eligibility.updateScore()
						&& (secondary.outcome() == SecondaryJudgingGroup.Outcome.FINISHED || secondary.outcome() == SecondaryJudgingGroup.Outcome.FAILED)
						? ScoreTrophies.forAttempt(score) : Set.of()));
				attempt = attempt.withMetadata(score);
				if (secondary.outcome() != SecondaryJudgingGroup.Outcome.ERROR
						&& secondary.outcome() != SecondaryJudgingGroup.Outcome.INPUT_LOST) {
					var previous = rule == SecondaryScoringRule.BEATORAJA ? data.readScoreData(model, resource.getPlayerConfig().getLnmode())
							: data.readRuleBest(rule, attempt.sha256(), attempt.mode());
					score.setRule(rule == SecondaryScoringRule.BEATORAJA
							? BMSPlayerRule.getBMSPlayerRule(resource.getOriginalMode()) : rule.scoreRule());
					display.add(new PlayerResource.AlternateResultScore(rule.id(), rule.displayName(),
							score, previous, secondary.gaugeHistory(), secondary.outcome() == SecondaryJudgingGroup.Outcome.FINISHED));
				}
				if (rule != SecondaryScoringRule.BEATORAJA) data.writeRuleAttempt(rule, attempt, eligibility.updateScore());
			} catch (RuntimeException e) {
				// ここで落ちると、主スコアの保存まで届かない。 / Crashing here would lose the primary score too.
				Logger.getGlobal().warning("Could not save the local " + rule.displayName() + " score: " + e);
			}
		}
		resource.setAlternateResultScores(display);
	}

	static boolean shouldFinishSong(int state, AbstractJudgeManager.PlayEnd judgeEnd, long playMs, long endMs) {
		return state == STATE_PLAY && switch (judgeEnd) {
			case UNSYNCHRONIZED -> playMs > endMs;
			case FINISHED -> true;
			case PLAYING, FAILED -> false;
		};
	}

	/**
	 * BATTLE の 2P のゲージログとタイマーを更新する
	 *
	 * @return 2P が閉店しているか。BATTLE でなければ常に true(1P だけで閉店を決める)
	 */
	private boolean updateBattleGauge(long ptime) {
		if (battle2P == null) {
			return true;
		}
		for (int i = 0; i < battle2P.gaugelog.length; i++) {
			if (battle2P.gaugelog[i].size <= ptime / 500) {
				battle2P.gaugelog[i].add(battle2P.gauge.getValue(i));
			}
		}
		timer.switchTimer(TIMER_GAUGE_MAX_2P, battle2P.gauge.getGauge().isMax());
		return battle2P.gauge.isFailed();
	}

	static boolean updateGaugeAutoShift(AbstractGrooveGauge gauge, PlayerConfig config, boolean failureForClosure) {
		if (gauge instanceof AngolmoisGrooveGauge) return failureForClosure;
		final int autoShift = config.getGaugeAutoShift();
		switch (autoShift) {
			case PlayerConfig.GAUGEAUTOSHIFT_NONE:
				return failureForClosure;
			case PlayerConfig.GAUGEAUTOSHIFT_SURVIVAL_TO_GROOVE:
				if (!gauge.isCourseGauge() && gauge.isFailed()) {
					gauge.setType(GrooveGauge.NORMAL);
				}
				break;
			case PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR:
			case PlayerConfig.GAUGEAUTOSHIFT_SELECT_TO_UNDER:
				gauge.selectAutoShiftGauge(config.getGauge(), config.getBottomShiftableGauge(),
						autoShift == PlayerConfig.GAUGEAUTOSHIFT_BESTCLEAR);
				break;
			default:
				break;
		}
		return false;
	}

	public void stopPlay() {
		if (state == STATE_PRACTICE) {
			practice.saveProperty();
			timer.setTimerOn(TIMER_FADEOUT);
			state = STATE_PRACTICE_FINISHED;
			return;
		}
		if (state == STATE_PRELOAD || state == STATE_READY) {
			timer.setTimerOn(TIMER_FADEOUT);
			state = STATE_PRACTICE_FINISHED;
			return;
		}
		if (timer.isTimerOn(TIMER_FAILED) || timer.isTimerOn(TIMER_FADEOUT)) {
			return;
		}
		playTimeTracker.stop(timer.getNowMicroTime(), timer.getNowMicroTime(TIMER_PLAY));
		if (state != STATE_FINISHED && 
				(isNoteEnd()
				|| resource.getPlayMode().mode == BMSPlayerMode.Mode.AUTOPLAY)) {
			state = STATE_FINISHED;
			timer.setTimerOn(TIMER_FADEOUT);
			Logger.getGlobal().info("STATE_FINISHEDに移行");
		} else if(state == STATE_FINISHED && !timer.isTimerOn(TIMER_FADEOUT)) {
			timer.setTimerOn(TIMER_FADEOUT);
		} else if(state != STATE_FINISHED) {
			state = STATE_FAILED;
			timer.setTimerOn(TIMER_FAILED);
			if (resource.mediaLoadFinished()) {
				main.getAudioProcessor().stop((Note) null);
			}
			play(PLAY_STOP);
			Logger.getGlobal().info("STATE_FAILEDに移行");
		}
	}

	@Override
	public void dispose() {
        if (battleLaneRenderer != null) battleLaneRenderer.dispose();
		stopJudging();
		super.dispose();
		for(PlayerProperty p : players) {
			if (p != null) {
				p.lanerender.dispose();
			}
		}
		Logger.getGlobal().info("システム描画のリソース解放");
	}

	public PracticeConfiguration getPracticeConfiguration() {
		return practice;
	}

	@Override
	public void executeEvent(int id, int arg1, int arg2) {
		super.executeEvent(id, arg1, arg2);
		if (state == STATE_PRACTICE && id >= BUTTON_PRACTICE_ITEM1 && id <= BUTTON_PRACTICE_ITEM16) {
			practice.changeVisibleItem(id - BUTTON_PRACTICE_ITEM1, arg1 >= 0);
		}
	}

	// TODO 廃止予定
	public int getJudgeCount(int judge, boolean fast) {
		return getJudgeCount(0, judge, fast);
	}

	public int getJudgeCount(int player, int judge, boolean fast) {
		final AbstractJudgeManager manager = getJudgeManager(player);
		return manager != null ? manager.getJudgeCount(judge, fast) : 0;
	}

	/**
	 * プレイヤーの判定・ゲージ・レーン描画が使えるかどうか。スキン読み込み中(create() で players が登録される前)は false。
	 * Whether the player's judge, gauge and lane renderer are available; false while the skin loads, before create() registers them.
	 */
	/**
	 * 判定スレッドが記録した打鍵を、スキンの描画前に表示状態へ取り込む。
	 * Takes the presses the judge thread recorded into the skin-facing state before the skin draws.
	 */
	private void drainKeyPressLogs() {
		final long playTimer = timer.getMicroTimer(TIMER_PLAY);
		if (playTimer == Long.MIN_VALUE) {
			return;
		}
		for (PlayerProperty player : players) {
			if (player != null) {
				player.keyPressLog.drain(playTimer);
			}
		}
		if (players[0] != null) {
			keyDensity.update(players[0].keyPressLog, timer.getNowMicroTime());
		}
	}

	/** 打鍵密度などの計算(1P)。スキンの読み込み中から使える / density computations (1P), usable while the skin loads */
	public KeyDensityRegistry getKeyDensity() {
		return keyDensity;
	}

	/** 判定スレッドを止めた後、このプレイの打鍵数を保存する / Saves this play's key presses after the judge thread stops */
	private void saveKeyPressStats() {
		for (PlayerProperty player : players) {
			if (player != null) {
				player.keyPressStats.save(player.keyPressLog, timer.getMicroTimer(TIMER_PLAY));
			}
		}
	}

	/** 打鍵数の累計と今日の分。プレイヤー登録前は null / Total and today's key presses, or null before the player is registered */
	public KeyPressStats getKeyPressStats(int player) {
		return isPlayerReady(player) ? players[player].keyPressStats : null;
	}

	/** 打鍵ログ。プレイヤー登録前は null / Key press log, or null before the player is registered */
	public KeyPressLog getKeyPressLog(int player) {
		return isPlayerReady(player) ? players[player].keyPressLog : null;
	}

	public boolean isPlayerReady(int player) {
		return player >= 0 && player < players.length && players[player] != null;
	}

	public boolean isPlayerReady() {
		return isPlayerReady(0);
	}

	// TODO 廃止予定
	public AbstractJudgeManager getJudgeManager() {
		return getJudgeManager(0);
	}
	
	public AbstractJudgeManager getJudgeManager(int player) {
		return players[player] != null ? players[player].judge : null;
	}

	public JudgeAlgorithm getJudgeAlgorithm() {
		final AbstractJudgeManager judge = players[0] != null ? players[0].judge : null;
		if (judge != null && judge.getScoreData() != null && judge.getScoreData().getJudgeAlgorithm() != null) {
			return judge.getScoreData().getJudgeAlgorithm();
		}
		if (playRule == BMSPlayerRule.LunaticRave2) {
			return JudgeAlgorithm.Lowest;
		}
		final Mode originalMode = resource.getOriginalMode() != null ? resource.getOriginalMode() : getMode();
		return JudgeAlgorithm.valueOf(resource.getPlayerConfig().getPlayConfig(originalMode).getPlayconfig().getJudgetype());
	}
	
	public ReplayData getOptionInformation() {
		return playinfo;
	}

	public void update(int judge, long time) {
		update(0, judge, time);
	}

	public void update(int player, int judge, long time) {
		final AbstractJudgeManager judgem = players[player].judge;
		if (judgem.getCombo() == 0) {
			bga.setMisslayerTme(time);
			if (player == 0) {
				poorLayerTime[0] = time;
			}
		}
		players[player].gauge.updateJudgment(judge, judgem.lastJudgmentDelta());
		// System.out.println("Now count : " + notes + " - " + totalnotes);

		//フルコン判定
		timer.switchTimer(TIMER_FULLCOMBO_1P, judgem.getPastNotes() == judgem.getScoreData().getNotes()
				&& judgem.getPastNotes() == judgem.getCombo());

		getScoreDataProperty().update(judgem.getScoreData(), judgem.getPastNotes());

		timer.switchTimer(TIMER_SCORE_A, getScoreDataProperty().qualifyRank(18));
		timer.switchTimer(TIMER_SCORE_AA, getScoreDataProperty().qualifyRank(21));
		timer.switchTimer(TIMER_SCORE_AAA, getScoreDataProperty().qualifyRank(24));
		timer.switchTimer(TIMER_SCORE_BEST, judgem.getScoreData().getRuleScore() >= getScoreDataProperty().getBestScore());
		timer.switchTimer(TIMER_SCORE_TARGET, resource.getTargetScoreData() != null
				&& judgem.getScoreData().getRuleScore() >= getScoreDataProperty().getRivalScore());

		((PlaySkin)getSkin()).pomyu.PMcharaJudge = judge + 1;
	}

	public AbstractGrooveGauge getGauge() {
		return getGauge(0);
	}

	/**
	 * 指定プレイヤー側のゲージ。BATTLE の 2P は 2P のゲージ、それ以外の 2P 以降は 1P のゲージ(左右で共有)
	 *
	 * @param player 0:1P 1:2P
	 */
	public AbstractGrooveGauge getGauge(int player) {
		if (player == 1 && battle2P != null) {
			return battle2P.gauge;
		}
		final int index = player >= 0 && player < players.length ? player : 0;
		return players[index] != null ? players[index].gauge : null;
	}

	/**
	 * リザルトに渡す BATTLE の 2P のゲージ。BATTLE でなければ null にする
	 */
	private void setBattleGaugeResult() {
		resource.setBattleGauge(battle2P != null ? battle2P.gauge : null, battle2P != null ? battle2P.gaugelog : null);
	}

	/**
	 * BATTLE の 2P のゲージログ。BATTLE でなければ null
	 */
	public FloatArray[] getBattleGaugeLog() {
		return battle2P != null ? battle2P.gaugelog : null;
	}

	/**
	 * BATTLE の 2P の判定を反映する(ゲージ・フルコンボ・ライバル(ターゲット)としての 2P のスコア)
	 */
	void updateBattle2P(int judge, long time) {
		final AbstractJudgeManager judgem = players[0].judge;
		battle2P.gauge.updateJudgment(judge, judgem.lastJudgmentDelta());
		final ScoreData score = judgem.getScoreData(1);
		timer.switchTimer(TIMER_FULLCOMBO_2P, judgem.getPastNotes(1) == score.getNotes()
				&& judgem.getPastNotes(1) == judgem.getCombo(1));
		getScoreDataProperty().updateLiveRivalScore(score.getRuleScore());
		if (judgem.getCombo(1) == 0) {
			poorLayerTime[1] = time;
		}
	}

	/**
	 * POOR BGA の表示時間中か(LR2 の OPTION 248/268)。コンボを切ってから POOR BGA の表示時間
	 * ({@link PlayerConfig#getMisslayerDuration()})の間を表示時間中とする。POOR BGA の画像の有無は問わない
	 *
	 * @param player 0:1P 1:2P(BATTLE のみ)
	 */
	public boolean isPoorLayerShowing(int player) {
		if (player < 0 || player >= poorLayerTime.length || (player == 1 && battle2P == null)) {
			return false;
		}
		final long start = poorLayerTime[player];
		if (start == Long.MIN_VALUE || !timer.isTimerOn(TIMER_PLAY)) {
			return false;
		}
		final long now = timer.getNowTime(TIMER_PLAY);
		return now >= start && now < start + resource.getPlayerConfig().getMisslayerDuration();
	}

	public boolean isNoteEnd() {
		return isNoteEnd(0);
	}

	public boolean isNoteEnd(int player) {
		var judge = players[player].judge;
		if (judge.isBattle()) {
			return judge.getPastNotes(0) == judge.getScoreData(0).getNotes()
					&& judge.getPastNotes(1) == judge.getScoreData(1).getNotes();
		}
		return judge.getPastNotes() == judge.getScoreData().getNotes();
	}

	public int getPastNotes() {
		return getPastNotes(0);
	}

	public int getPastNotes(int player) {
		return players[player].judge.getPastNotes();
	}

	public int getPlaytime() {
		return playtime;
	}

	public Mode getLaneModeIfReady() {
		return model == null ? null : model.getMode();
	}

	public FloatArray[] getGaugeSamples(int side) {
		if (side == 1) return getBattleGaugeLog();
		return players[0] == null ? null : players[0].gaugelog;
	}

	public Mode getMode() {
		return model.getMode();
	}

	public long getNowQuarterNoteTime() {
		return rhythm != null ? rhythm.getNowQuarterNoteTime() : 0;
	}
	
	/** Measures real elapsed microseconds, independently of the speed-adjusted chart timer. */
	static final class PlayTimeTracker {
		private long startedAt = -1;
		private long previousTime;
		private long previousChartTime;
		private long chartEnd;
		private long elapsed = -1;

		void start(long now, long chartTime, long chartEnd) {
			startedAt = now;
			previousTime = now;
			previousChartTime = chartTime;
			this.chartEnd = chartEnd;
			elapsed = chartTime >= chartEnd ? 0 : -1;
		}

		void update(long now, long chartTime) {
			if (startedAt < 0 || elapsed >= 0) return;
			if (chartTime >= chartEnd) {
				// Interpolate a frame crossing the final note; do not charge its margin portion.
				double fraction = chartTime > previousChartTime
						? (double) (chartEnd - previousChartTime) / (chartTime - previousChartTime) : 0;
				long endedAt = previousTime + (long) ((now - previousTime) * Math.max(0, Math.min(1, fraction)));
				elapsed = Math.max(0, endedAt - startedAt);
			}
			previousTime = now;
			previousChartTime = chartTime;
		}

		void stop(long now, long chartTime) {
			update(now, chartTime);
			if (startedAt >= 0 && elapsed < 0) elapsed = Math.max(0, now - startedAt);
		}

		/** Milliseconds; -1 means playback has not started. */
		long getPlaytime() {
			return startedAt < 0 ? -1 : (elapsed >= 0 ? elapsed : Math.max(0, previousTime - startedAt)) / 1000;
		}
	}

	/**
	 * 練習の設定で各プレイヤーのゲージ・レーン・判定を作り直す。
	 * Rebuilds each player's gauge, lane and judge with the practice settings.
	 */
	void preparePracticePlayers(PracticeProperty property) {
		// 判定幅は judge.init が譜面の判定ランクから作るので、その前に設定する。
		// The judge builds its windows from the chart's rank in init, so the practice rank goes in first.
		model.setJudgerank(property.judgerank);
		for(PlayerProperty player : players) {
			player.gauge = practice.getGauge(model);
			player.lanerender.init(model);
			player.judge.init(model, resource);
		}
	}

	public static class PlayerProperty {
		
		public final  LaneRenderer lanerender;
		public final  AbstractJudgeManager judge;
		public AbstractGrooveGauge gauge;
		public final FloatArray[] gaugelog;
		/** 打鍵ログ。判定が記録し、描画スレッドが毎フレーム取り込む / Key press log: the judge records it and the render thread takes it in each frame */
		public final KeyPressLog keyPressLog = new KeyPressLog();
		/** 打鍵数の累計と今日の分 / Total and today's key presses */
		public final KeyPressStats keyPressStats = new KeyPressStats();
		
		public PlayerProperty(LaneRenderer lanerender, AbstractJudgeManager judge, AbstractGrooveGauge gauge, FloatArray[] gaugelog) {
			this.lanerender = lanerender;
			this.judge = judge;
			this.gauge = gauge;
			this.gaugelog = gaugelog;
			if (judge != null) {
				judge.setKeyPressLog(keyPressLog);
			}
		}
	}
}

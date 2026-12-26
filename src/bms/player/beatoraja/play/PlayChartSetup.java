package bms.player.beatoraja.play;

import java.util.Arrays;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.Array;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.pattern.*;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;

/**
 * プレイを始める前に、リプレイと譜面オプションを読んで、演奏する譜面と判定方式を決める。
 * 決めた結果のうち、ほかの画面も使うもの(スコアを保存するか、判定方式など)は {@link PlayerResource} にも入れる。
 *
 * Reads the replay and the chart options before play, and decides the chart to play and the scoring rule.
 */
final class PlayChartSetup {

	/**
	 * 決めた結果 / what was decided
	 *
	 * @param playinfo          実際に使った譜面オプション / the chart options in effect
	 * @param replay            再生するリプレイ。なければ null / the replay to play back, or null
	 * @param assist            アシストの段階 / assist level
	 * @param playtime          プレイの長さ(ms)。終わりの余白を含む / length of the play in ms, with the margin at the end
	 * @param battle2PConfig    リプレイから再現する 2P の表示設定。なければ null / 2P display settings from the replay, or null
	 */
	record Result(BMSModel model, ReplayData playinfo, ReplayData replay, int assist, BMSPlayerRule playRule, int playtime,
			PlayConfig battle2PConfig) {
	}

	private final PlayerResource resource;
	private final PlayerConfig config;
	private final PlayDataAccessor records;
	private final BMSPlayerInputProcessor input;

	private BMSModel model;
	private BMSPlayerMode mode;
	private final ReplayData playinfo = new ReplayData();
	private ReplayData replay;
	private ReplayData chartReplay;
	/** ハイスピードの設定だけを使うリプレイ / a replay used only for its hi-speed settings */
	private ReplayData hispeedReplay;
	private PlayConfig restoredBattle2PConfig;
	private KeyModeConvert.Setting convertSetting;
	private int assist = 0;
	private boolean updateScore = true;

	PlayChartSetup(PlayerResource resource, PlayDataAccessor records, BMSPlayerInputProcessor input) {
		this.resource = resource;
		this.config = resource.getPlayerConfig();
		this.records = records;
		this.input = input;
		this.model = resource.getBMSModel();
		this.mode = resource.getPlayMode();
	}

	Result prepare() {
		playinfo.randomoption = config.getRandom();
		playinfo.randomLuck = config.getRandomLuck();
		playinfo.randomoption2 = config.getRandom2();
		playinfo.doubleoption = config.getDoubleoption();
		// KEY MODE CONVERT。譜面再現・リプレイの指定があれば以下で置き換える
		convertSetting = config.getKeyModeConvertSetting();

		restoreChartOption();
		if (mode.mode == BMSPlayerMode.Mode.REPLAY) {
			loadReplay();
		}
		selectRandomBranch();
		final int playtime = playtime();
		applyModifiers();

		Logger.getGlobal().info("譜面オプション設定");
		if (replay != null && replay.pattern != null) {
			applyLegacyPattern();
		} else if (mode.mode != BMSPlayerMode.Mode.PRACTICE) {
			applyPatternOptions();
		}
		restoreHispeed();

		Logger.getGlobal().info("ゲージ設定");
		shiftReplayGauge();
		final BMSPlayerRule playRule = selectScoringRule();
		final int difficulty = resource.getSongdata() != null ? resource.getSongdata().getDifficulty() : 0;
		resource.getSongdata().setBMSModel(model);
		resource.getSongdata().setDifficulty(difficulty);
		return new Result(model, playinfo, replay, assist, playRule, playtime, restoredBattle2PConfig);
	}

	/** 選曲画面などから指定された譜面の再現 / Restores the chart requested by the previous screen. */
	private void restoreChartOption() {
		if(resource.getChartOption() != null) {
			ReplayData chartOption = resource.getChartOption();
			restoreReplayChart(chartOption);
			// ライバルのオプション再現では変換が記録されていないので、旧 BATTLE 以外はプレイヤー設定のまま
			convertSetting = KeyModeConvert.Setting.fromReplay(chartOption, convertSetting);
			Logger.getGlobal().info("譜面再現 : op1 - " + playinfo.randomoption + " seed1 - " + playinfo.randomoptionseed
					 + " op2 - " + playinfo.randomoption2 + " seed2 - " + playinfo.randomoption2seed + " opdp - "+ playinfo.doubleoption
					 + " random - " + Arrays.toString(playinfo.rand));
		}
	}

	/** リプレイを読む。読めなければ通常のプレイにする。 / Loads the replay, or falls back to normal play. */
	private void loadReplay() {
		if (resource.getCourseBMSModels() != null) {
			// コースモードのリプレイ読み込み
			if (resource.getCourseReplay().length == 0) {
				// コースモード1曲目の処理
				ReplayData[] replays = records.readReplayData(resource.getCourseBMSModels(),
						config.getLnmode(), mode.id, resource.getConstraint());
				if (replays != null) {
					for (ReplayData rd : replays) {
						resource.addCourseReplay(rd);
					}
					replay = resource.getCurrentCourseReplay();
				} else {
					Logger.getGlobal().info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
					mode = BMSPlayerMode.PLAY;
					resource.setPlayMode(mode);
				}
			} else {
				// 2曲目以降の処理
				replay = resource.getCurrentCourseReplay();
			}
		} else {
			// 1曲モードのリプレイ読み込み
			replay = records.readReplayData(model, config.getLnmode(), mode.id);
			if (replay != null) {
				boolean isReplayPatternPlay = false;
				if(input.getKeyState(1)) {
					//保存された譜面オプション/Random Seedから譜面再現
					Logger.getGlobal().info("リプレイ再現モード : 譜面");
					restoreReplayChart(replay);
					convertSetting = KeyModeConvert.Setting.fromReplay(replay, config.getKeyModeConvertSetting().withoutConvert());
					isReplayPatternPlay = true;
				} else if(input.getKeyState(2)) {
					//保存された譜面オプションログから譜面オプション再現
					Logger.getGlobal().info("リプレイ再現モード : オプション");
					playinfo.randomoption = replay.randomoption;
					playinfo.randomoption2 = replay.randomoption2;
					playinfo.doubleoption = KeyModeConvert.normalizeDoubleOption(replay.doubleoption);
					convertSetting = KeyModeConvert.Setting.fromReplay(replay, config.getKeyModeConvertSetting().withoutConvert());
					isReplayPatternPlay = true;
				}
				if(input.getKeyState(4)) {
					//保存されたHSオプションログからHSオプション再現
					Logger.getGlobal().info("リプレイ再現モード : ハイスピード");
					hispeedReplay = replay;
					isReplayPatternPlay = true;
				}
				if(isReplayPatternPlay) {
					replay = null;
					mode = BMSPlayerMode.PLAY;
					resource.setPlayMode(mode);
				}
			} else {
				Logger.getGlobal().info("リプレイデータを読み込めなかったため、通常プレイモードに移行");
				mode = BMSPlayerMode.PLAY;
				resource.setPlayMode(mode);
			}
		}
	}

	/** RANDOM構文処理 / Chooses the #RANDOM branches. */
	private void selectRandomBranch() {
		if (model.getRandom() != null && model.getRandom().length > 0) {
			if (mode.mode == BMSPlayerMode.Mode.REPLAY) {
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
	}

	private int playtime() {
		// 通常プレイの場合は最後のノーツ、オートプレイの場合はBG/BGAを含めた最後のノーツ
		return (mode.mode == BMSPlayerMode.Mode.AUTOPLAY ? model.getLastTime() : model.getLastNoteTime()) + BMSPlayer.TIME_MARGIN;
	}

	private void applyModifiers() {
		if (mode.mode == BMSPlayerMode.Mode.REPLAY) applyChartModifiers();

		if (mode.mode == BMSPlayerMode.Mode.PLAY || mode.mode == BMSPlayerMode.Mode.AUTOPLAY) {
			if (config.isBpmguide() && (model.getMinBPM() < model.getMaxBPM())) {
				// BPM変化がなければBPMガイドなし
				assist = Math.max(assist, 1);
				updateScore = false;
			}

			applyChartModifiers();
			if (assist > 0) updateScore = false;
		}
	}

	/** リプレイ譜面再現(PatternModifyLog使用。旧verとの互換性維持用) / Restores the lanes recorded by old versions. */
	private void applyLegacyPattern() {
		final KeyModeConvert.Setting legacyConvert = KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE)
				.effective(model.getMode());
		if(legacyConvert.convert() == KeyModeConvert.SEVEN_TO_NINE) {
			model.setMode(Mode.POPN_9K);
		}
		legacyConvert.writeTo(playinfo);
		PatternModifier.modify(model, Arrays.asList(replay.pattern));
		Logger.getGlobal().info("リプレイデータから譜面再現 : PatternModifyLog");
	}

	/** RANDOM などの配置と KEY MODE CONVERT を譜面に掛ける。 / Applies the lane options and the key mode conversion. */
	private void applyPatternOptions() {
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
		final ModeModifier convertModifier = keyModeConvertModifier(convert, rd != null ? rd : chartReplay);

		Array<PatternModifier> mods = new Array<PatternModifier>();
		if (randomAfterConvert) {
			mods.add(convertModifier);
		}
		// DP譜面オプション
		if(randomMode.player == 2) {
			if (playinfo.doubleoption == 1) {
				mods.add(new LaneShuffleModifier.PlayerFlipModifier());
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
		final ReplayData source = rd != null ? rd : chartReplay;
		if (pm instanceof LaneShuffleModifier.LanePlayableRandomShuffleModifier playable && source != null
				&& source.laneShufflePattern != null && source.laneShufflePattern.length > 0) {
			playable.restore(source.laneShufflePattern[0]);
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
				updateScore = false;
			}

			if (mod instanceof LaneShuffleModifier lmod){
				if(lmod.isToDisplay()){
					patternArray[lmod.player] = lmod.getRandomPattern(model.getMode());
				}
			}
		}
		playinfo.laneShufflePattern = patternArray;
	}

	/** 保存されたHSオプションログからHSオプション再現 / Restores the hi-speed settings saved in the replay. */
	private void restoreHispeed() {
		if (hispeedReplay == null || hispeedReplay.config == null) return;
		config.getPlayConfig(model.getMode()).setPlayconfig(hispeedReplay.config);
		restoredBattle2PConfig = hispeedReplay.config2P != null ? hispeedReplay.config2P.clone() : hispeedReplay.config.clone();
	}

	/** リプレイのゲージを、押しているキーの分だけ上げる。 / Raises the replay's gauge by the keys held. */
	private void shiftReplayGauge() {
		if (replay == null) return;
		for(int count = (input.getKeyState(5) ? 1 : 0) + (input.getKeyState(3) ? 2 : 0);count > 0; count--) {
			if (replay.gauge != GrooveGauge.HAZARD && replay.gauge != GrooveGauge.EXHARDCLASS) {
				replay.gauge++;
			}
		}
	}

	/** 判定方式と、スコアを保存するかどうかを決める。 / Decides the scoring rule and whether the score is saved. */
	private BMSPlayerRule selectScoringRule() {
		var selection = replay != null ? PrimaryScoringSelection.resolveReplay(replay, model, resource)
				: PrimaryScoringSelection.resolve(config.getPrimaryScoringRule(resource.getOriginalMode()), model, resource, config.getGauge());
		resource.setPrimaryScoringSelection(selection);
		Logger.getGlobal().info("Primary scoring: " + selection.requested().id() + " -> " + selection.effective().id()
				+ (selection.reason().isEmpty() ? "" : " (" + selection.reason() + ")"));
		final BMSPlayerRule playRule = selection.isStandard() ? BMSPlayerRule.getBMSPlayerRule(model.getMode()) : selection.effective().scoreRule();
		prepareScoringSettings();
		for (var rule : SecondaryScoringRule.values()) resource.setScoringEligibility(rule,
				ScoringEligibility.resolve(rule, resource.getScoringConfig(), updateScore, assist,
						mode.mode != BMSPlayerMode.Mode.PRACTICE));
		var eligibility = resource.getScoringEligibility(selection.effective());
		assist = eligibility.assist();
		updateScore = eligibility.updateScore();
		Logger.getGlobal().info("アシストレベル : " + assist + " - スコア保存 : " + updateScore);

		resource.setUpdateScore(updateScore);
		resource.setUpdateCourseScore(resource.isUpdateCourseScore() && updateScore);
		return playRule;
	}

	/**
	 * 7KEY・9KEY の RANDOM の配置を採点する。シードが決まっていなければ、LUCK の範囲に入る配置のシードを引く。
	 * 引いた結果は通常の RANDOM と同じシードなので、リプレイや譜面再現は LUCK を知らなくても同じ配置になる。
	 *
	 * @param randomMode RANDOM を掛ける譜面のモード。KEY MODE CONVERT で変換するなら null
	 */
	private void applyRandomLuck(Mode randomMode) {
		// 段位・コースでは配置を選ばせない
		if (!LaneLuck.supports(randomMode, playinfo.randomoption) || resource.getCourseBMSModels() != null) {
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

	private void prepareScoringSettings() {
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
	private ModeModifier keyModeConvertModifier(KeyModeConvert.Setting setting, ReplayData saved) {
		final KeyModeConvert.Setting effective = setting.effective(model.getMode());
		effective.writeTo(playinfo);
		playinfo.sevenToNineHranThresholdBPM = saved != null && saved.sevenToNineHranThresholdBPM != null
				? saved.sevenToNineHranThresholdBPM : config.getHranThresholdBPM();
		return effective.target(model.getMode()) != null
				? new ModeModifier(effective, playinfo.sevenToNineHranThresholdBPM) : null;
	}

	private void applyChartModifiers() {
		if (mode.mode == BMSPlayerMode.Mode.PRACTICE) return;
		playinfo.chartModifiers = replay != null ? replay.chartModifiers : playinfo.chartModifiers != null
				? playinfo.chartModifiers : config.captureChartModifiers(config.getChartScoringPlan(model.getSHA256()).seed());
		for (var modifier : ChartScoringPlan.modifiers(playinfo.chartModifiers)) {
			modifier.modify(model);
			if (modifier.getAssistLevel() != PatternModifier.AssistLevel.NONE)
				assist = Math.max(assist, modifier.getAssistLevel() == PatternModifier.AssistLevel.ASSIST ? 2 : 1);
		}
	}
}

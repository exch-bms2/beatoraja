package bms.player.beatoraja.result;

import static bms.player.beatoraja.ClearType.*;
import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;

import java.util.*;
import java.util.logging.Logger;

import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.graphics.Color;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.skin.SkinPreloader;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.property.EventDefinitions.EventType;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.result.skin.MusicResultSkin;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.score.ScoreTrophies;

/**
 * リザルト
 *
 * @author exch
 */
public class MusicResult extends AbstractResult {

	private ResultKeyProperty property;
	private LevelReviewTarget levelReviewTarget;
	private IRChartData resultChart;
	/** 判定方式の ID ごとの、次に狙うランプ / The lamp to aim for next, by rule ID */
	protected final java.util.Map<String, NextClear> nextClears = new java.util.HashMap<>();
	private final ResultScoreDisplay scoreDisplay = new ResultScoreDisplay(resource, distRange);
	private final IRScoreSender irSender = new IRScoreSender(timer);
	private MessageBoard.Notice scoreRuleNotice;

	public record LevelReviewTarget(SongData song, int lnmode) {}

	public MusicResult(GameContext main) {
		super(main, MainStateType.RESULT);
	}

	/** タイマーと PlayerResource を指定して作る(スキンプレビューのデモ画面用) */
	protected MusicResult(GameContext main, TimerManager timer, PlayerResource resource) {
		super(main, MainStateType.RESULT, timer, resource);
	}

	public void create() {
		prepareScoreDisplay();
		for(int i = 0;i < REPLAY_SIZE;i++) {
			saveReplay[i] = main.getPlayDataAccessor().existsReplayData(resource.getBMSModel(),
					resource.getPlayerConfig().getLnmode(), i) ? ReplayStatus.EXIST : ReplayStatus.NOT_EXIST ;			
		}

		property = ResultKeyProperty.get(resource.getBMSModel().getMode());
		if (property == null) {
			property = ResultKeyProperty.BEAT_7K;
		}

		saveReplayLog();
		updateScoreDatabase();
		readNextClears();
		// リプレイの自動保存。BATTLE は自己ベストと比べる条件が意味を持たず、通常のリプレイを上書きしうるので自動保存しない
		// 自己ベストを読めなかったときも、良いリプレイを上書きしうるので自動保存しない
		if (resource.getScoreData() != null && resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY && !isBattleResult()
				&& previousBestKnown) {
			for (int i = 0; i < REPLAY_SIZE; i++) {
				if (ReplayAutoSaveConstraint.get(resource.getPlayerConfig().getAutoSaveReplay()[i]).isQualified(oldscore,
						resource.getScoreData())) {
					saveReplayData(i);
				}
			}
		}
		// コースモードの場合はリプレイデータをストックする
		if (resource.getCourseBMSModels() != null) {
			if (resource.getPlayMode().mode != BMSPlayerMode.Mode.REPLAY) {
				// 再生中のコースリプレイに足すと、以降の曲が別の曲のリプレイを引く。 / Appending while replaying would shift later songs.
				resource.addCourseReplay(resource.getReplayData());
			}
			resource.addCourseGauge(resource.getGauge());
		}
		
		gaugeType = resource.getGrooveGauge().getType();

		resultChart = createResultChart(resource.getSongdata(), resource.getBMSModel());
		prepareLevelReview();
		loadSkin(SkinType.RESULT);
		// コースでは次が選曲画面とは限らない。 / In a course, song select is usually not next.
		if (resource.getCourseBMSModels() == null) prepareSelectSkin();
		updateScoreRuleNotice();
	}

	void prepareScoreDisplay() {
		scoreDisplay.prepare();
	}

	public boolean canSwitchScoreDisplay() {
		return scoreDisplay.canSwitch();
	}

	public void changeScoreDisplay(int direction) {
		if (!canSwitchScoreDisplay() || getSkin() == null || getSkin().isTextInputActive()
				|| timer.isTimerOn(TIMER_FADEOUT) || !timer.isTimerOn(TIMER_STARTINPUT)
				|| timer.getNowTime() <= getSkin().getInput()) return;
		scoreDisplay.change(direction);
		updateScoreRuleNotice();
	}

	public boolean isShowingSecondaryScore() {
		return scoreDisplay.isSecondary();
	}

	public boolean isShowingLr2Score() {
		return SecondaryScoringRule.LR2.id().equals(scoreDisplay.ruleId());
	}

	public String getDisplayScoringRuleName() {
		return scoreDisplay.ruleName();
	}

	public String getPrimaryScoringDetails() {
		return scoreDisplay.primaryDetails();
	}

	public String getDisplayScoringSummary() {
		return scoreDisplay.summary(getGaugeType(), getDisplayScore());
	}

	public boolean isDisplayScoreUpdateAllowed() {
		return scoreDisplay.isScoreUpdateAllowed();
	}

	public int[] getDisplayTimingJudgeArea() {
		return scoreDisplay.timingJudgeArea();
	}

	@Override
	public TimingDistribution getTimingDistribution() {
		return scoreDisplay.timingDistribution(super.getTimingDistribution());
	}

	/** BATTLE の 2P のスコア。BATTLE でなければ null / The score of 2P in BATTLE, or null */
	public ScoreData getBattleScore() {
		return isBattleResult() ? resource.getTargetScoreData() : null;
	}

	/** BATTLE の 2P のタイミング分布。BATTLE でなければ null / The timing distribution of 2P in BATTLE, or null */
	public TimingDistribution getBattleTimingDistribution() {
		return isBattleResult() ? scoreDisplay.battleTimingDistribution() : null;
	}

	/** BATTLE の 2P の分布に重ねる判定幅 / The judge area drawn behind the distribution of 2P */
	public int[] getBattleTimingJudgeArea() {
		return resource.getBattleTiming().judgeArea();
	}

	private void updateScoreRuleNotice() {
		var renderer = main.getMessageRenderer();
		if (renderer == null) return;
		clearScoreRuleNotice();
		scoreRuleNotice = renderer.addMessage(getDisplayScoringSummary(), Color.CYAN, 1);
	}

	public PlayerResource.GaugeHistory getDisplayGaugeHistory() {
		return scoreDisplay.gaugeHistory();
	}
	@Override public bms.player.beatoraja.play.judge.AbstractGrooveGauge getDisplayGauge() {
		var history = getDisplayGaugeHistory();
		return history != null ? history.gauge() : super.getDisplayGauge();
	}
	@Override public FloatArray[] getDisplayGaugeSamples() {
		var history = getDisplayGaugeHistory();
		return history != null ? history.values() : super.getDisplayGaugeSamples();
	}

	@Override
	public int getGaugeType() {
		var display = scoreDisplay.secondary();
		return display != null && display.result.gaugeHistory() != null ? display.gaugeType : super.getGaugeType();
	}

	@Override
	public float getDisplayGaugeValue() {
		var history = getDisplayGaugeHistory();
		if (history == null) return super.getDisplayGaugeValue();
		return getGaugeHistoryValue(history.values(), getGaugeType());
	}

	private void changeGaugeGraph() {
		var rule = SecondaryScoringRule.byId(scoreDisplay.ruleId());
		if (rule == SecondaryScoringRule.ANGOLMOIS) return;
		int type = getGaugeType();
		int next = type;
		int length = getDisplayGaugeSamples().length;
		for (int i = 0; i < 6; i++) {
			next = next >= GrooveGauge.ASSISTEASY && next <= GrooveGauge.HAZARD
					? (next + 1) % 6 : (next - 5) % 3 + 6;
			if (next < length && (rule == null || rule.supportsGaugeGraph(next))) break;
		}
		if (next >= length || rule != null && !rule.supportsGaugeGraph(next)) return;
		var display = scoreDisplay.secondary();
		if (display != null) {
			var history = display.result.gaugeHistory();
			if (history != null) display.gaugeType = next < history.values().length ? next : 0;
		} else {
			gaugeType = next < getDisplayGaugeSamples().length ? next : 0;
		}
		updateScoreRuleNotice();
	}

	public ScoreDataProperty getPrimaryScoreDataProperty() {
		return super.getScoreDataProperty();
	}

	@Override
	public ScoreDataProperty getScoreDataProperty() {
		var display = scoreDisplay.secondary();
		return display != null ? display.properties : getPrimaryScoreDataProperty();
	}

	@Override
	public ScoreData getDisplayScore() {
		var display = scoreDisplay.secondary();
		return display != null ? display.result.score() : getNewScore();
	}

	@Override public long getAverageDuration() {
		var score = getDisplayScore();
		return score != null ? score.getAvgjudge() : Long.MAX_VALUE;
	}

	@Override
	public ScoreData getDisplayOldScore() {
		var display = scoreDisplay.secondary();
		return display != null ? display.previousBest : getOldScore();
	}

	/** 表示中の判定方式で、今回のプレイを含めた自己最高から次に狙うランプ。なければ null / The lamp to aim for after this play, or null */
	public NextClear getDisplayNextClear() {
		return nextClears.get(scoreDisplay.ruleId());
	}

	/** 保存後の自己最高を判定方式ごとに読む。自己最高を更新しないプレイでは出さない。 / Reads the bests after saving, for plays that can update them. */
	private void readNextClears() {
		nextClears.clear();
		var data = main.getPlayDataAccessor();
		var model = resource.getBMSModel();
		if (data == null || model == null || resource.getScoreData() == null || resource.getPlayMode().mode != BMSPlayerMode.Mode.PLAY
				|| resource.getCourseBMSModels() != null || isBattleResult()) return;
		var rules = new java.util.ArrayList<SecondaryScoringRule>();
		rules.add(resource.getPrimaryScoringSelection().effective());
		for (var alternate : resource.getAlternateResultScores()) rules.add(SecondaryScoringRule.byId(alternate.ruleId()));
		int mode = model.containsUndefinedLongNote() ? model.getLntype() : 0;
		for (var rule : rules) {
			if (rule == null) continue;
			var best = rule == SecondaryScoringRule.BEATORAJA
					? data.readScoreData(model, resource.getPlayerConfig().getLnmode()) : data.readRuleBest(rule, model.getSHA256(), mode);
			// 鍵盤数を変換したプレイでも、自己最高は元の譜面のもの。 / The best is of the original chart even after a key conversion.
			nextClears.put(rule.id(), NextClear.of(best, resource.getOriginalMode(), rule));
		}
	}

	void prepareLevelReview() {
		levelReviewTarget = null;
		if (resource.getPlayMode() == null || resource.getPlayMode().mode != BMSPlayerMode.Mode.PLAY
				|| resource.getCourseBMSModels() != null || resource.getScoreData() == null
				|| resource.getScoreData().getRule() == BMSPlayerRule.LunaticRave2) {
			return;
		}
		var song = resource.getSongdata();
		var model = resource.getBMSModel();
		var database = main.getSongDatabase();
		if (song == null || model == null || database == null || song.getSha256().isEmpty()
				|| !song.getSha256().equals(model.getSHA256())) {
			return;
		}
		IRChartData chart = resultChart != null && song.getSha256().equals(resultChart.sha256)
				? resultChart : createResultChart(song, model);
		int lnmode = chart.hasUndefinedLN ? chart.lntype : 0;
		if (lnmode < 0 || lnmode > 2) return;
		song.setSongReview(database.getSongReview(song.getSha256()));
		levelReviewTarget = new LevelReviewTarget(song, lnmode);
	}

	static IRChartData createResultChart(SongData song, BMSModel model) {
		if (song == null) return null;
		// A random branch can replace the model in SongData for this play.
		BMSModel played = song.getBMSModel() != null ? song.getBMSModel() : model;
		return new IRChartData(song, played != null ? played.getLntype() : 0);
	}

	public LevelReviewTarget getEditableLevelReview() {
		return state != STATE_IR_PROCESSING && !timer.isTimerOn(TIMER_FADEOUT) ? levelReviewTarget : null;
	}

	/** IR always uses the independently judged beatoraja result and its own previous best. */
	record IRScoreSelection(ScoreData score, ScoreData previousBest, boolean completed) {
		boolean shouldSend(int policy) {
			return switch (policy) {
				case IRConfig.IR_SEND_COMPLETE_SONG -> completed;
				case IRConfig.IR_SEND_UPDATE_SCORE -> score.getExscore() > previousBest.getExscore()
						|| score.getClear() > previousBest.getClear() || score.getCombo() > previousBest.getCombo()
						|| score.getMinbp() < previousBest.getMinbp();
				default -> true;
			};
		}
	}

	boolean shouldSendIRScore(IRScoreSelection score, int policy) {
		return score != null && resource.getScoringEligibility(SecondaryScoringRule.BEATORAJA).updateScore()
				&& score.shouldSend(policy);
	}

	IRScoreSelection selectIRScore() {
		ScoreData score = getNewScore();
		ScoreData previous = oldscore;
		FloatArray[] gauges = resource.getGauge();
		int gauge = resource.getGrooveGauge().getType();
		boolean completed = true;
		if (!resource.getPrimaryScoringSelection().isStandard()) {
			var standard = resource.getAlternateResultScores().stream()
					.filter(candidate -> SecondaryScoringRule.BEATORAJA.id().equals(candidate.ruleId()))
					.filter(candidate -> candidate.score() != null && Objects.equals(candidate.score().getSha256(), resource.getBMSModel().getSHA256()))
					.findFirst().orElse(null);
			if (standard == null) return null;
			score = standard.score();
			previous = standard.previousBest();
			gauges = standard.gaugeHistory() != null ? standard.gaugeHistory().values() : null;
			gauge = standard.gaugeHistory() != null && standard.gaugeHistory().gauge() != null
					? standard.gaugeHistory().gauge().getType() : score.getGauge();
			completed = standard.completed();
		}
		if (score == null || isBattleResult()) return null;
		FloatArray history = gauges != null && gauge >= 0 && gauge < gauges.length ? gauges[gauge] : null;
		return new IRScoreSelection(score, previous != null ? previous : new ScoreData(),
				completed && history != null && history.size > 0 && history.peek() > 0);
	}
	
	public void prepare() {
		state = STATE_OFFLINE;
		final ScoreData newscore = getNewScore();
		final IRScoreSelection irScore = selectIRScore();

		ranking = resource.getRankingData() != null
				&& resource.getCourseBMSModels() == null ? resource.getRankingData() : new RankingData();
		rankingOffset = 0;
		// TODO スコアハッシュがあり、有効期限が切れていないものを送信する？
		final IRStatus[] ir = main.getIRStatus();
		if (ir.length > 0 && resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY && irScore != null) {
			state = STATE_IR_PROCESSING;
			for (IRStatus irc : ir) {
				if (shouldSendIRScore(irScore, irc.config.getIrsend())) {
					irSender.add(IRScoreSender.Submission.ofChart(irc.config.getIrname(), irc.connection, resultChart, irScore.score()));
				}
			}
			// 送信中に閉じて次の曲へ進めるので、この結果の譜面と順位を渡す。 / The next result may replace the fields before this one is sent.
			final IRChartData chart = resultChart;
			final RankingData ranking = this.ranking;
			irSender.start(() -> main.getConfig().getIrSendCount(), () -> ir[0].connection.getPlayData(null, chart),
					scores -> ranking.updateScore(ir[0], main.getRivalDataAccessor(), scores,
							irScore.score().getExscore() > irScore.previousBest().getExscore() ? irScore.score() : irScore.previousBest()),
					() -> rankingOffset = ranking.getRank() > 10 ? ranking.getRank() - 5 : 0,
					this::noticeIRFailure, () -> state = STATE_IR_FINISHED);
		}

		final ScoreData cscore = resource.getCourseScoreData();
		if (newscore != null) play(newscore.getClear() != Failed.id && (cscore == null || cscore.getClear() != Failed.id) ? RESULT_CLEAR : RESULT_FAIL
				,resource.getConfig().getAudioConfig().isLoopResultSound());
	}

	public void shutdown() {
		irSender.close();
		stop(RESULT_CLEAR);
		stop(RESULT_FAIL);
		stop(RESULT_CLOSE);
		scoreDisplay.clear();
		resource.setAlternateResultScores(List.of());
		clearScoreRuleNotice();
	}

	public void render() {
		SkinPreloader.uploadStep();
		long time = timer.getNowTime();
		timer.switchTimer(TIMER_RESULTGRAPH_BEGIN, true);
		timer.switchTimer(TIMER_RESULTGRAPH_END, true);

		if (((MusicResultSkin) getSkin()).getRankTime() == 0) {
			timer.switchTimer(TIMER_RESULT_UPDATESCORE, true);
		}
		if (time > getSkin().getInput()) {
			timer.switchTimer(TIMER_STARTINPUT, true);
		}

		if (timer.isTimerOn(TIMER_FADEOUT)) {
			if (timer.getNowTime(TIMER_FADEOUT) > getSkin().getFadeout()) {
				main.getAudioProcessor().stop((Note) null);

				final BMSPlayerInputProcessor input = main.getInputProcessor();
				main.getInputProcessor().resetAllKeyChangedTime();

				if (resource.getCourseBMSModels() != null) {
					if (resource.getGauge()[resource.getGrooveGauge().getType()]
							.get(resource.getGauge()[resource.getGrooveGauge().getType()].size - 1) <= 0) {
						if (resource.getCourseScoreData() != null) {
									CourseScoreAccumulator.addUnplayedCharts(resource);
							// 不合格リザルト
							main.changeState(MainStateType.COURSERESULT);
						} else {
							// コーススコアがない場合は選曲画面へ
							main.changeState(MainStateType.MUSICSELECT);
						}
					} else if (resource.nextCourse()) {
						RankingData songrank = main.getRankingDataCache().get(resource.getSongdata(), main.getPlayerConfig().getLnmode());
						if(main.getIRStatus().length > 0 && songrank == null) {
							songrank = new RankingData();
							main.getRankingDataCache().put(resource.getSongdata(), main.getPlayerConfig().getLnmode(), songrank);
						}
						resource.setRankingData(songrank);

						main.changeState(MainStateType.PLAY);
					} else {
						// 合格リザルト
						main.changeState(MainStateType.COURSERESULT);
					}
				} else {
					resource.getPlayerConfig().setGauge(resource.getOrgGaugeOption());
					ResultKeyProperty.ResultKey key = null;
					for (int i = 0; i < property.getAssignLength(); i++) {
						if (property.getAssign(i) == ResultKeyProperty.ResultKey.REPLAY_DIFFERENT && input.getKeyState(i)) {
							key = ResultKeyProperty.ResultKey.REPLAY_DIFFERENT;
							break;
						}
						if (property.getAssign(i) == ResultKeyProperty.ResultKey.REPLAY_SAME && input.getKeyState(i)) {
							key = ResultKeyProperty.ResultKey.REPLAY_SAME;
							break;
						}
					}
					if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY
							&& key == ResultKeyProperty.ResultKey.REPLAY_DIFFERENT) {
						Logger.getGlobal().info("オプションを変更せずリプレイ");
						// オプションを変更せず同じ譜面でリプレイ
						resource.getReplayData().randomoptionseed = -1;
						resource.reloadBMSFile();
						main.changeState(MainStateType.PLAY);
					} else if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY
							&& key == ResultKeyProperty.ResultKey.REPLAY_SAME) {
						// 同じ譜面でリプレイ。BATTLE はスコアを保存しないので、アシスト扱いでも同じ譜面でリプレイできる
						if(resource.isUpdateScore() || isBattleResult()) {
							Logger.getGlobal().info("同じ譜面でリプレイ");							
						} else {
							Logger.getGlobal().info("アシストモード時は同じ譜面でリプレイできません");
							resource.getReplayData().randomoptionseed = -1;
						}
						resource.reloadBMSFile();
						main.changeState(MainStateType.PLAY);
					} else {
						main.changeState(MainStateType.MUSICSELECT);
					}
				}
			}
		} else {
			if (time > getSkin().getScene()) {
				timer.switchTimer(TIMER_FADEOUT, true);
				if (getSound(RESULT_CLOSE) != null) {
					stop(RESULT_CLEAR);
					stop(RESULT_FAIL);
					play(RESULT_CLOSE);
				}
			}
		}

	}

	public void input() {
		final BMSPlayerInputProcessor inputProcessor = main.getInputProcessor();
		final boolean switchPressed = canSwitchScoreDisplay() && inputProcessor.isActivated(KeyboardShortcut.SWITCH_RESULT_SCORE);
		if (getSkin() != null && getSkin().isTextInputActive()) return;
		super.input();
		long time = timer.getNowTime();

		if (!timer.isTimerOn(TIMER_FADEOUT) && timer.isTimerOn(TIMER_STARTINPUT)) {
			if (time > getSkin().getInput()) {
				if (switchPressed) {
					changeScoreDisplay(1);
				}
				boolean ok = false;
				for (int i = 0; i < property.getAssignLength(); i++) {
					if (property.getAssign(i) == ResultKeyProperty.ResultKey.CHANGE_GRAPH && inputProcessor.getKeyState(i) && inputProcessor.resetKeyChangedTime(i)) {
						changeGaugeGraph();
					} else if (property.getAssign(i) != null && inputProcessor.getKeyState(i) && inputProcessor.resetKeyChangedTime(i)) {
						ok = true;
					}
				}

				if (inputProcessor.isControlKeyPressed(ControlKeys.ESCAPE) || inputProcessor.isControlKeyPressed(ControlKeys.ENTER)) {
					ok = true;
				}

				if (resource.getScoreData() == null || ok) {
					if (((MusicResultSkin) getSkin()).getRankTime() != 0
							&& !timer.isTimerOn(TIMER_RESULT_UPDATESCORE)) {
						timer.switchTimer(TIMER_RESULT_UPDATESCORE, true);
					} else {
						timer.switchTimer(TIMER_FADEOUT, true);
						if (getSound(RESULT_CLOSE) != null) {
							stop(RESULT_CLEAR);
							stop(RESULT_FAIL);
							play(RESULT_CLOSE);
						}
					}
				}

				if(inputProcessor.isControlKeyPressed(ControlKeys.NUM1)) {
					saveReplayData(0);				
				} else if(inputProcessor.isControlKeyPressed(ControlKeys.NUM2)) {
					saveReplayData(1);				
				} else if(inputProcessor.isControlKeyPressed(ControlKeys.NUM3)) {
					saveReplayData(2);				
				} else if(inputProcessor.isControlKeyPressed(ControlKeys.NUM4)) {
					saveReplayData(3);				
				}

				if(inputProcessor.isActivated(KeyboardShortcut.OPEN_IR)) {
					this.executeEvent(EventType.open_ir);
				}
			}
		}
	}

	/**
	 * BATTLE(KEY MODE CONVERT)のプレイの結果か。BATTLE のスコアは保存・IR 送信せず、リプレイは手動でだけ保存する
	 */
	public boolean isBattleResult() {
		return KeyModeConvert.isBattle(resource.getReplayData());
	}

	/** スキンを読み込んだ後に BATTLE かどうかが変わるか。スキンプレビューだけが true */
	public boolean canSwitchPlayStyle() {
		return false;
	}

	public void saveReplayData(int index) {
		if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY && resource.getCourseBMSModels() == null
				&& resource.getScoreData() != null) {
			// BATTLE はアシスト扱いだがスコアを残さないので、リプレイだけは保存できる
			if (saveReplay[index] != ReplayStatus.SAVED && (resource.isUpdateScore() || isBattleResult())) {
				ReplayData rd = resource.getReplayData();
				if (main.getPlayDataAccessor().wrireReplayData(rd, resource.getBMSModel(),
						resource.getPlayerConfig().getLnmode(), index)) {
					saveReplay[index] = ReplayStatus.SAVED;
					main.obsReplaySaved();
				}
			}
		}
	}

	void saveReplayLog() {
		ScoreData score = resource.getScoreData();
		if (score == null || resource.getPlayMode() == null || resource.getPlayMode().mode != BMSPlayerMode.Mode.PLAY
				|| isBattleResult() || !resource.getPlayerConfig().isSaveReplayLog()) {
			return;
		}
		String replayFile = main.getPlayDataAccessor().writeReplayLog(resource.getReplayData());
		score.setReplayFile(replayFile);
	}

	private void updateScoreDatabase() {
		resetResultScore();
		ScoreData newscore = resource.getScoreData();
		if (newscore == null) {
			scoreDisplay.clear();
			CourseScoreAccumulator.addUnscoredChart(resource);
		} else if (!resource.getPrimaryScoringSelection().isStandard()) {
			savePrimaryRuleScore(newscore);
		} else {
			saveStandardScore(newscore);
		}
	}

	/** beatoraja 以外の主の判定方式。その方式の自己ベストへ保存し、同時に判定した beatoraja の結果も保存する。 / Saves a primary result of another rule, and the beatoraja result judged alongside it. */
	private void savePrimaryRuleScore(ScoreData newscore) {
		var data = main.getPlayDataAccessor();
		var model = resource.getBMSModel();
		int mode = model.containsUndefinedLongNote() ? model.getLntype() : 0;
		var rule = resource.getPrimaryScoringSelection().effective();
		oldscore = readPreviousBest(() -> data.findRuleBest(rule, model.getSHA256(), mode));
		getPrimaryScoreDataProperty().setTargetScore(oldscore.getRuleScore(), null,
				resource.getTargetScoreData() != null ? resource.getTargetScoreData().getRuleScore() : 0, null,
				newscore.getNotes(), newscore.getRuleMaxScore());
		getPrimaryScoreDataProperty().update(newscore);
		final boolean course = resource.getCourseBMSModels() != null;
		boolean failed = newscore.getClear() == Failed.id;
		if (course) {
			calculateTimingDistribution(newscore);
			resource.setCourseTimingDistribution(timingDistribution.getTimingDistribution());
			failed = CourseScoreAccumulator.add(resource, newscore).getClear() == Failed.id;
		}
		if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY) {
			newscore.setTrophy(ScoreTrophies.merge(null, resource.isUpdateScore() ? ScoreTrophies.forAttempt(newscore) : Set.of()));
			boolean saved = data.writeRuleAttempt(rule, new PlayDataAccessor.ScoreAttempt(model.getSHA256(), mode,
					failed ? PlayDataAccessor.ScoreOutcome.FAILED : PlayDataAccessor.ScoreOutcome.FINISHED,
					newscore.getNotes(), newscore.getPassnotes(), newscore.getCombo(), newscore.getMinbp(),
					ClearType.getClearTypeByID(newscore.getClear()), newscore.getGauge(),
					resource.getGrooveGauge().getValue(), PlayDataAccessor.judgeCounts(newscore), newscore.getNativeScore(), newscore.getNativeMaxScore()).withMetadata(newscore), resource.isUpdateScore());
			for (var alternate : resource.getAlternateResultScores()) {
				if (alternate.ruleId().equals(SecondaryScoringRule.BEATORAJA.id())) {
					alternate.score().setPlaytime(newscore.getPlaytime());
					alternate.score().setOption(newscore.getOption());
					alternate.score().setSeed(newscore.getSeed());
					alternate.score().setDeviceType(newscore.getDeviceType());
					alternate.score().setSkin(newscore.getSkin());
					alternate.score().setReplayFile(newscore.getReplayFile());
					var eligibility = resource.getScoringEligibility(SecondaryScoringRule.BEATORAJA);
					alternate.score().setAssist(eligibility.assist());
					if (alternate.score().getJudgeAlgorithm() == null)
						alternate.score().setJudgeAlgorithm(resource.getScoringJudgeAlgorithm());
					if (alternate.score().getClear() != Failed.id && eligibility.assist() > 0) {
						alternate.score().setClear(eligibility.assist() == 1 ? LightAssistEasy.id : AssistEasy.id);
					}
					// 1曲用のゲージで別に判定した結果なので、コースの曲にはフルコンボ以外のランプを付けない
					if (course && alternate.score().getClear() < FullCombo.id) alternate.score().setClear(NoPlay.id);
					saved &= data.writeScoreData(alternate.score(), model, resource.getPlayerConfig().getLnmode(), eligibility.updateScore());
				}
			}
			if (!saved) noticeScoreNotSaved();
		}
	}

	/** beatoraja の判定方式の結果を保存する。コースの曲なら、コースのスコアにも足す。 / Saves a beatoraja result, and adds it to the course score during a course. */
	private void saveStandardScore(ScoreData newscore) {
		oldscore = readPreviousBest(() -> main.getPlayDataAccessor().findScoreData(resource.getBMSModel(),
				resource.getPlayerConfig().getLnmode()));

		// BATTLE のターゲットは 2P。ノーツ数は片側の数
		getScoreDataProperty().setTargetScore(oldscore.getExscore(), resource.getTargetScoreData() != null ? resource.getTargetScoreData().getExscore() : 0,
				isBattleResult() ? newscore.getNotes() : resource.getBMSModel().getTotalNotes());
		getScoreDataProperty().update(newscore);
		calculateTimingDistribution(newscore);

		// コースモードの場合はコーススコアに加算・累積する
		if (resource.getCourseBMSModels() != null) {
			resource.setCourseTimingDistribution(timingDistribution.getTimingDistribution());
			newscore = CourseScoreAccumulator.add(resource, newscore);
		}

		if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY && isBattleResult()) {
			// BATTLE は 1P/2P の対戦なので、SP 譜面のスコア(ランプ・プレイ回数を含む)には残さない
			Logger.getGlobal().info("BATTLE のため、スコア登録はされません");
		} else if (resource.getPlayMode().mode == BMSPlayerMode.Mode.PLAY
				&& newscore.getRule() != BMSPlayerRule.LunaticRave2) {
			if (!main.getPlayDataAccessor().writeScoreData(resource.getScoreData(), resource.getBMSModel(),
					resource.getPlayerConfig().getLnmode(), resource.isUpdateScore())) {
				noticeScoreNotSaved();
			}
		} else if (resource.getPlayMode().mode != BMSPlayerMode.Mode.PLAY) {
			Logger.getGlobal().info("プレイモードが" + resource.getPlayMode().mode.name() + "のため、スコア登録はされません");
		}
	}

	private void calculateTimingDistribution(ScoreData newscore) {
		avgduration = newscore.getAvgjudge();
		timingDistribution.init();
		BMSModel model = resource.getBMSModel();
		// BATTLE は 1P のレーンだけを数える / In BATTLE, count the lanes of 1P only
		final int lanes = isBattleResult() ? model.getMode().key / model.getMode().player : model.getMode().key;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < lanes; i++) {
				Note n = tl.getNote(i);
				if (n != null && !((model.getLnmode() == 1 || (model.getLnmode() == 0 && model.getLntype() == BMSModel.LNTYPE_LONGNOTE))
						&& n instanceof LongNote && ((LongNote) n).isEnd())) {
					int state = n.getState();
					int time = n.getPlayTime();
					if (state >= 1) {
						timingDistribution.add(time);
					}
				}
			}
		}
		timingDistribution.statisticValueCalcuate();
	}

	public int getJudgeCount(int judge, boolean fast) {
		final ScoreData score = getDisplayScore();
		return score != null ? score.getJudgeCount(judge, fast) : 0;
	}

	@Override
	public void dispose() {
		irSender.awaitSent(IR_SEND_WAIT_MILLIS);
		clearScoreRuleNotice();
		super.dispose();
	}

	private void clearScoreRuleNotice() {
		if (scoreRuleNotice != null) {
			scoreRuleNotice.stop();
			scoreRuleNotice = null;
		}
	}

	public int getTotalNotes() {
		var score = getDisplayScore();
		if (score != null) return score.getNotes();
		var model = resource.getBMSModel();
		return model != null ? model.getTotalNotes() : Integer.MIN_VALUE;
	}

	public ScoreData getNewScore() {
		return resource.getScoreData();
	}
}

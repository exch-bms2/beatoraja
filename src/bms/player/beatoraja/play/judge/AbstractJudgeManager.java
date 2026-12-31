package bms.player.beatoraja.play.judge;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.Arrays;
import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.JudgeEventQueue;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.JudgeAlgorithm;
import bms.player.beatoraja.play.LaneProperty;
import bms.player.beatoraja.play.judge.JudgeProperty.JudgeWindow;
import bms.player.beatoraja.play.keylog.KeyPressLog;
import bms.player.beatoraja.skin.SkinPropertyMapper;

/**
 * ノーツ判定管理用クラス
 *
 * @author exch
 */
public abstract class AbstractJudgeManager {

	final JudgeHost host;
	final AudioDriver keysound;
	private final AbstractGrooveGauge scoringGauge;
	/**
	 * 現在の判定カウント内訳。BATTLE では 1P の分
	 */
	private ScoreData score = new ScoreData();
	/**
	 * BATTLE の 2P のスコア・コンボ・ゴースト。BATTLE でなければ null
	 */
	private BattleSide battle2P;

	/**
	 * BATTLE の 2P 側の判定の記録。1P 側はこのクラスの score などをそのまま使う
	 */
	static final class BattleSide {
		final ScoreData score;
		int combo;
		final int[] ghostJudge;
		final int[] ghostDuration;
		final com.badlogic.gdx.utils.IntArray timingHistory = new com.badlogic.gdx.utils.IntArray();
		final RecentTimings recent = new RecentTimings();

		BattleSide(ScoreData score, int notes) {
			this.score = score;
			ghostJudge = new int[notes];
			ghostDuration = new int[notes];
			Arrays.fill(ghostJudge, 4);
			Arrays.fill(ghostDuration, 1000000);
		}
	}

	/** 直近 100 ノーツの判定のズレ。判定ごとに次の位置へ書き、一周したら古いものから上書きする */
	static final class RecentTimings {
		final long[] millis = new long[100];
		final long[] micros = new long[100];
		int index;

		void add(long mfast) {
			index = (index + 1) % millis.length;
			millis[index] = mfast / 1000;
			micros[index] = mfast;
		}

		void clear() {
			Arrays.fill(millis, Long.MIN_VALUE);
			index = 0;
		}
	}

	/**
	 * 現在のコンボ数
	 */
	private int combo;
	/**
	 * コース時の現在のコンボ数
	 */
	private int coursecombo;
	/**
	 * コース時の最大コンボ数
	 */
	private int coursemaxcombo;
	/**
	 * 判定連動レーザーの色
	 */
	private int[][] judge;
	/**
	 * 現在表示中の判定
	 */
	private int[] judgenow;
	private int[] judgecombo;
	private static final int SPLIT_JUDGE_REGIONS = 3;
	private final DisplayJudgement[] splitJudgements = new DisplayJudgement[SPLIT_JUDGE_REGIONS * 2];

	public record DisplayJudgement(int rank, int timingMs) {}
	/**
	 * ゴースト記録用の判定ログ
	 */
	private int[] ghostJudge;
	private int[] ghostDuration;
	/**
	 * 判定差時間(ms , +は早押しで-は遅押し)
	 */
	private long[] judgefast;

	private long[] mjudgefast;

	private LaneState[] states;
	int[] keyassign;
	private boolean[] combocond;
	private JudgeWindow window;
	long prevmtime;
	final JudgeEventQueue.Batch eventBatch = new JudgeEventQueue.Batch();
	private long[] auto_presstime;
	/**
	 * 直近100ノーツの判定差時間。BATTLE では 1P の分
	 */
	private final RecentTimings recent = new RecentTimings();
	private final com.badlogic.gdx.utils.IntArray timingHistory = new com.badlogic.gdx.utils.IntArray();
	public int[] getTimingJudgeArea() {
		int[] area = new int[10];
		for (int i = 0; i < area.length; i++) area[i] = (int) (window.getTime(JudgeProperty.NoteType.NOTE, i / 2, i % 2 == 1) / 1000);
		return area;
	}
	public PlayerResource.TimingData getTimingData() { return new PlayerResource.TimingData(timingHistory.toArray(), getTimingJudgeArea()); }
	/** BATTLE の 2P の判定のズレ。BATTLE でなければ null / Timings of 2P in BATTLE, or null */
	public PlayerResource.TimingData getBattleTimingData() {
		return battle2P != null ? new PlayerResource.TimingData(battle2P.timingHistory.toArray(), getTimingJudgeArea()) : null;
	}
	public void completeScoreStatistics() {
		completeScoreStatistics(score, ghostJudge, ghostDuration);
		if (battle2P != null) {
			completeScoreStatistics(battle2P.score, battle2P.ghostJudge, battle2P.ghostDuration);
		}
	}

	private static void completeScoreStatistics(ScoreData score, int[] ghostJudge, int[] ghostDuration) {
		long total = 0;
		for (int i = 0; i < ghostJudge.length; i++) total += ghostJudge[i] < 4 ? ghostDuration[i] : 1_000_000;
		score.setTotalDuration(total);
		score.setAvgjudge(ghostJudge.length > 0 ? total / ghostJudge.length : Long.MAX_VALUE);
		score.encodeGhost(ghostJudge);
	}
	/** 打鍵ログ(表示用の判定だけが持つ) / Key press log, held only by the displayed judge */
	private KeyPressLog keyPressLog;
	/** 処理中の押下のレーン。押下で出た判定を打鍵ログに付けるのに使う / Lane of the press being processed, for tagging its judgement */
	private int pendingPressLane = -1;
	/** 処理中の押下のレーン。その押下の最初の判定だけを自動調整に数える / Lane of the press being processed; only its first judgment feeds auto adjust */
	private int adjustPressLane = -1;
	/** ノーツ表示タイミングの自動調整。使わないときは null / Notes display timing auto adjust, or null */
	private NotesDisplayTimingAutoAdjuster timingAdjuster;
	private int pendingPressJudge = KeyPressLog.JUDGE_NONE;
	private long pendingPressFast;
	AbstractJudgeManager(JudgeHost host) {
		this(host, null);
	}

	AbstractJudgeManager(JudgeHost host, AbstractGrooveGauge scoringGauge) {
		this.host = host;
		this.scoringGauge = scoringGauge;
		this.keysound = scoringGauge == null ? host.getKeysoundDriver() : null;
	}

	final boolean isHeadless() {
		return scoringGauge != null;
	}

	final AbstractGrooveGauge gauge() {
		return isHeadless() ? scoringGauge : host.getGauge();
	}

	/**
	 * レーンのプレイヤー側のゲージ。BATTLE の 2P のレーンは 2P のゲージ
	 */
	final AbstractGrooveGauge gauge(LaneState state) {
		return battle2P != null && state.player == 1 ? host.getGauge(1) : gauge();
	}

	public static AbstractJudgeManager create(JudgeHost host, BMSPlayerRule rule, BMSPlayerRule.ChartParameters chart) {
		if (rule == BMSPlayerRule.LunaticRave2) return new LunaticRave2JudgeManager(host);
		if (rule == BMSPlayerRule.Angolmois) return new AngolmoisJudgeManager(host);
		if (rule == BMSPlayerRule.Pulsus) return new JudgeManager(host, null, rule,
				PulsusNoteRules.forRank(chart.rank()));
		if (rule == BMSPlayerRule.Raindrop || rule == BMSPlayerRule.Bemuse) return new JudgeManager(host, null, rule, null);
		return new JudgeManager(host);
	}
	boolean usesChartJudgeRank() { return !isHeadless(); }

	private volatile SkinJudgments skinJudgments;
	public final SkinJudgments getSkinJudgments() { return skinJudgments; }

	public final void init(BMSModel model, PlayerResource resource) {
		final Mode orgmode = resource.getOriginalMode();
		final BMSPlayerRule playerRule = ruleFor(orgmode);
		prevmtime = 0;
		final int judgeregion = isHeadless() ? 0 : host.getJudgeRegions();
		judgenow = new int[judgeregion];
		judgecombo = new int[judgeregion];
		judgefast = new long[judgeregion];
		mjudgefast = new long[judgeregion];
		Arrays.fill(splitJudgements, null);
		if (!isHeadless()) {
			for (int id = TIMER_JUDGE_1P_KEYS; id <= TIMER_JUDGE_3P_SCRATCH; id++) {
				host.getTimer().setTimerOff(id);
			}
		}
		score = new ScoreData(orgmode);
		// BATTLE は 1P/2P で判定を分ける(表示用の判定だけ。副判定は全レーンを 1 人分として数える)
		final boolean battle = !isHeadless() && host.isBattle() && model.getMode().player == 2;
		int scoringNotes = battle ? BattleSides.notes(model, 0) : scoringNoteCount(model);
		score.setNotes(scoringNotes);
		score.setSha256(model.getSHA256());
		battle2P = null;
		if (battle) {
			final ScoreData score2P = new ScoreData(orgmode);
			score2P.setNotes(BattleSides.notes(model, 1));
			score2P.setSha256(model.getSHA256());
			battle2P = new BattleSide(score2P, score2P.getNotes());
			battle2P.recent.clear();
		}
		if (gauge() != null) gauge().trackDepletion(this::getPastNotes);
		ghostJudge = new int[scoringNotes];
		ghostDuration = new int[scoringNotes];
		Arrays.fill(ghostJudge, 4);
		Arrays.fill(ghostDuration, 1000000);

		final JudgeProperty rule = playerRule.judge;
		score.setJudgeAlgorithm(judgeAlgorithm(resource));
		score.setRule(playerRule);
		if (battle2P != null) {
			battle2P.score.setJudgeAlgorithm(score.getJudgeAlgorithm());
			battle2P.score.setRule(playerRule);
		}
		combocond = rule.combo;
		final LaneProperty lanes = host.getLaneProperty();
		keyassign = lanes.getKeyLaneAssign();
		judge = new int[model.getMode().player][model.getMode().key / model.getMode().player + 1];
		auto_presstime = new long[keyassign.length];
		Arrays.fill(auto_presstime, Long.MIN_VALUE);
		Lane[] chartLanes = model.getLanes();
		states = initLanes(lanes, chartLanes);
		skinJudgments = isHeadless() ? null : new SkinJudgments(chartLanes, model.getLntype());
		if (keyPressLog != null) {
			final int[] players = new int[states.length];
			final int[] offsets = new int[states.length];
			for (int i = 0; i < states.length; i++) {
				players[i] = states[i].player;
				offsets[i] = states[i].offset;
			}
			keyPressLog.configure(players, offsets);
		}
		pendingPressLane = -1;
		adjustPressLane = -1;
		final PlayerConfig displayConfig = resource.getPlayerConfig();
		final BMSPlayerMode.Mode playMode = resource.getPlayMode() != null ? resource.getPlayMode().mode : null;
		timingAdjuster = !isHeadless() && displayConfig != null && displayConfig.isNotesDisplayTimingAutoAdjust()
				&& (playMode == BMSPlayerMode.Mode.PLAY || playMode == BMSPlayerMode.Mode.PRACTICE)
				? new NotesDisplayTimingAutoAdjuster(displayConfig) : null;
		final int judgerank = usesChartJudgeRank() ? model.getJudgerank() : 100;
		final PlayerConfig config = resource.getScoringConfig();
		final int[] keyJudgeWindowRate = usesChartJudgeRank() && config.isCustomJudge()
				? new int[]{config.getKeyJudgeWindowRatePerfectGreat(), config.getKeyJudgeWindowRateGreat(), config.getKeyJudgeWindowRateGood()}
				: new int[]{100, 100, 100};
		final int[] scratchJudgeWindowRate = usesChartJudgeRank() && config.isCustomJudge()
				? new int[]{config.getScratchJudgeWindowRatePerfectGreat(), config.getScratchJudgeWindowRateGreat(), config.getScratchJudgeWindowRateGood()}
				: new int[]{100, 100, 100};
		for (CourseData.CourseDataConstraint mode : resource.getConstraint()) {
			if (mode == CourseData.CourseDataConstraint.NO_GREAT) {
				keyJudgeWindowRate[1] = keyJudgeWindowRate[2] = 0;
				scratchJudgeWindowRate[1] = scratchJudgeWindowRate[2] = 0;
			} else if (mode == CourseData.CourseDataConstraint.NO_GOOD) {
				keyJudgeWindowRate[2] = 0;
				scratchJudgeWindowRate[2] = 0;
			}
		}

		window = new JudgeWindow(rule, judgerank, keyJudgeWindowRate);
		initRule(model, resource, rule, judgerank, keyJudgeWindowRate, scratchJudgeWindowRate);

		FloatArray[] f = resource.getGauge();
		if (f != null) {
			setCourseCombo(resource.getCombo());
			setCourseMaxcombo(resource.getMaxcombo());
		}

		recent.clear();
		timingHistory.clear();
	}
	abstract BMSPlayerRule ruleFor(Mode mode);
	int scoringNoteCount(BMSModel model) {
		return model.getTotalNotes();
	}

	abstract JudgeAlgorithm judgeAlgorithm(PlayerResource resource);
	abstract LaneState[] initLanes(LaneProperty property, Lane[] lanes);
	abstract void initRule(BMSModel model, PlayerResource resource, JudgeProperty rule,
			int judgerank, int[] keyRates, int[] scratchRates);

	public final void update(long mtime) {
		update(mtime, null);
	}

	public final void update(long mtime, SecondaryJudgingGroup secondary) {
		final BMSPlayerInputProcessor input = host.getInputProcessor();
		final JudgeEventQueue queue = input.getJudgeEventQueue();
		queue.drain(eventBatch);
		if (secondary != null && secondary.isRunning()) {
			for (int key = 0; key < keyassign.length; key++) {
				if (!queue.isQueued(key) && keyassign[key] >= 0 && input.getKeyChangedTime(key) != Long.MIN_VALUE)
					secondary.addLegacyEvent(key, input.getKeyChangedTime(key), input.getKeyState(key));
			}
			processInput(mtime, input, queue);
			secondary.advance(mtime, eventBatch, queue.isOverflowed());
		} else {
			processInput(mtime, input, queue);
		}
	}

	/** オートプレイで、キー入力なしに mtime まで判定を進める(スキンプレビューのデモ画面用。入力キューは触らない) */
	public final void updateAutoplay(long mtime) {
		advancePassing(mtime);
		finishTime(mtime);
	}

	void processInput(long mtime, BMSPlayerInputProcessor input, JudgeEventQueue queue) {
		updateFifo(mtime, input, queue);
	}

	final void updateFifo(long mtime, BMSPlayerInputProcessor input, JudgeEventQueue queue) {
		updateFifo(mtime, input, queue, null);
	}

	private void updateFifo(long mtime, BMSPlayerInputProcessor input, JudgeEventQueue queue, SecondaryJudgingGroup secondary) {
		processFifoEvents(mtime, eventBatch, input, queue);
		for (int key = 0; key < keyassign.length; key++) {
			if (queue.isQueued(key)) continue;
			long pmtime = input.getKeyChangedTime(key);
			if (pmtime == Long.MIN_VALUE || keyassign[key] == -1) continue;
			boolean pressed = input.getKeyState(key);
			dispatchKeyEvent(key, pmtime, pressed, mtime);
			if (secondary != null) secondary.addLegacyEvent(key, pmtime, pressed);
			input.resetKeyChangedTime(key);
		}
		finishTime(mtime);
	}

	final void processFifoEvents(long mtime, JudgeEventQueue.Batch batch,
			BMSPlayerInputProcessor input, JudgeEventQueue queue) {
		for (int from = 0; from < batch.size;) {
			int to = from + 1;
			while (to < batch.size && batch.times[to] == batch.times[from]) to++;
			if (queue != null) {
				for (int i = from; i < to; i++) queue.apply(batch.keys[i], batch.pressed[i]);
			} else if (this instanceof JudgeManager) {
				for (int i = from; i < to; i++) captureHeldState(batch.keys[i], batch.pressed[i]);
			}
			long checkpoint = Math.min(mtime, Math.max(prevmtime, batch.times[from]));
			beforeFifoCheckpoint(checkpoint);
			advancePassing(checkpoint);
			for (int i = from; i < to; i++) {
				if (input != null) batch.traceKeyboardDispatch(i);
				dispatchKeyEvent(batch.keys[i], batch.times[i], batch.pressed[i], checkpoint);
				if (input != null) input.clearQueuedInputTime(batch.keys[i], batch.times[i], batch.pressed[i]);
			}
			finishTime(checkpoint);
			from = to;
		}
		advancePassing(mtime);
	}
	void beforeFifoCheckpoint(long checkpoint) {}
	void captureHeldState(int key, boolean pressed) {}

	void advancePassing(long mtime) {
		prevmtime = mtime;
	}

	abstract void processKeyEvent(int key, long pmtime, boolean pressed, long mtime);

	/**
	 * 打鍵ログを付けて {@link #processKeyEvent} を呼ぶ。入力イベントはすべてここを通す。
	 * Calls {@link #processKeyEvent} and records it in the key press log. Every input event goes through here.
	 */
	final void dispatchKeyEvent(int key, long pmtime, boolean pressed, long mtime) {
		beginKeyLog(key, pressed);
		processKeyEvent(key, pmtime, pressed, mtime);
		endKeyLog(key, pmtime, pressed);
	}

	/** 入力イベントの処理前に呼ぶ / Call before processing an input event */
	final void beginKeyLog(int key, boolean pressed) {
		pendingPressLane = keyPressLog != null && pressed ? laneOfKey(key) : -1;
		adjustPressLane = pressed ? laneOfKey(key) : -1;
		pendingPressJudge = KeyPressLog.JUDGE_NONE;
		pendingPressFast = 0;
	}

	/** 入力イベントの処理後に呼ぶ / Call after processing an input event */
	final void endKeyLog(int key, long pmtime, boolean pressed) {
		adjustPressLane = -1;
		if (keyPressLog == null) {
			return;
		}
		final int lane = laneOfKey(key);
		if (lane >= 0) {
			if (pressed) {
				keyPressLog.recordPress(lane, key, pmtime, pendingPressJudge, pendingPressFast);
			} else {
				keyPressLog.recordRelease(lane, key, pmtime);
			}
		}
		pendingPressLane = -1;
	}

	/**
	 * オートプレイの押下を記録する。 Records an autoplay press.
	 *
	 * @param judgement 押下で出た判定、無ければ {@link KeyPressLog#JUDGE_NONE} / The judgement, or {@link KeyPressLog#JUDGE_NONE}
	 */
	final void recordAutoPress(LaneState state, long mtime, int judgement) {
		if (keyPressLog != null) {
			keyPressLog.recordPress(state.lane, -1, mtime, judgement, 0);
		}
	}

	/**
	 * 押下の処理後に判定エンジンが出した判定を、そのレーンの最新の押下に付ける。
	 * Attaches a judgement the engine made after handling the press to the lane's latest press.
	 */
	final void recordDeferredPressJudge(LaneState state, int judgement, long fastMicro) {
		if (keyPressLog != null) {
			keyPressLog.recordDeferredJudge(state.lane, judgement, fastMicro);
		}
	}

	private int laneOfKey(int key) {
		return keyassign != null && key >= 0 && key < keyassign.length ? keyassign[key] : -1;
	}

	/**
	 * 打鍵ログを設定する。表示用の判定だけに設定し、副判定には設定しない。
	 * Sets the key press log. Only the displayed judge gets one, never a secondary judge.
	 */
	public final void setKeyPressLog(KeyPressLog log) {
		keyPressLog = isHeadless() ? null : log;
	}

	public final KeyPressLog getKeyPressLog() {
		return keyPressLog;
	}
	abstract void finishTime(long mtime);

	public enum PlayEnd { UNSYNCHRONIZED, PLAYING, FAILED, FINISHED }

	public PlayEnd playEnd(long playMs, long endMs) {
		return PlayEnd.UNSYNCHRONIZED;
	}

	/** Optional full-combo lamp override for a completed, unassisted single song. */
	public ClearType getCompletedComboClear() {
		return null;
	}

	final void setLaneJudgement(LaneState state, int value) {
		judge[state.player][state.offset] = value;
	}

	final void setAutoPresstime(int key, long time) {
		auto_presstime[key] = time;
	}

	boolean suppressMiss(Note note, int judgement) {
		return false;
	}

	private final int[] JUDGE_TIMER = { TIMER_JUDGE_1P, TIMER_JUDGE_2P, TIMER_JUDGE_3P };
	private final int[] COMBO_TIMER = { TIMER_COMBO_1P, TIMER_COMBO_2P, TIMER_COMBO_3P };

	final void updateMicro(LaneState state, Note n, long mtime, int judge, long mfast, boolean judgeVanish) {
		updateMicro(state, n, mtime, judge, mfast, judgeVanish, true);
	}

	boolean keepsCombo(Note note, int judge) {
		return combocond[judge];
	}
	boolean incrementsCombo(Note note, int judge) { return keepsCombo(note, judge) && judge < 5; }
	private long lastJudgmentDelta;
	public final long lastJudgmentDelta() { return lastJudgmentDelta; }

	final void updateMicro(LaneState state, Note n, long mtime, int judge, long mfast, boolean judgeVanish,
			boolean playGuideSE) {
		// BATTLE の 2P のレーンなら 2P のスコア・コンボ・ゴーストに記録する
		final BattleSide side2P = battle2P != null && state.player == 1 ? battle2P : null;
		final ScoreData score = side2P != null ? side2P.score : this.score;
		final int[] ghostJudge = side2P != null ? side2P.ghostJudge : this.ghostJudge;
		final int[] ghostDuration = side2P != null ? side2P.ghostDuration : this.ghostDuration;
		if (judgeVanish) {
			if (score.getPassnotes() < ghostJudge.length) {
				ghostJudge[score.getPassnotes()] = judge;
				ghostDuration[score.getPassnotes()] = (int) Math.abs(mfast);
			}
			n.setState(judge + 1);
			score.setPassnotes(score.getPassnotes() + 1);
		}
		if (suppressMiss(n, judge)) {
			return;
		}
		n.setMicroPlayTime(mfast);
		score.addJudgeCount(judge, mfast >= 0, 1);
		var history = skinJudgments;
		if (history != null) history.record(state.lane, state.player, judge, mtime, mfast);
		if (state.lane == pendingPressLane && pendingPressJudge == KeyPressLog.JUDGE_NONE) {
			pendingPressJudge = judge;
			pendingPressFast = mfast;
		}

		if (judge < 4) {
			(side2P != null ? side2P.timingHistory : timingHistory).add((int) (mfast / 1000));
			(side2P != null ? side2P.recent : recent).add(mfast);
		}

		boolean keepCombo = keepsCombo(n, judge);
		if (side2P != null) {
			if (incrementsCombo(n, judge)) {
				side2P.combo++;
				score.setCombo(Math.max(score.getCombo(), side2P.combo));
			}
			if (!keepCombo) {
				side2P.combo = 0;
			}
		} else {
			if (incrementsCombo(n, judge)) {
				combo++;
				score.setCombo(Math.max(score.getCombo(), combo));
				coursecombo++;
				coursemaxcombo = coursemaxcombo > coursecombo ? coursemaxcombo : coursecombo;
			}
			if (!keepCombo) {
				combo = 0;
				coursecombo = 0;
			}
		}

		if (isHeadless()) {
			gauge().updateJudgment(judge, mfast);
			return;
		}

		if (judge != 4)
			this.judge[state.player][state.offset] = judge == 0 ? 1 : judge * 2 + (mfast > 0 ? 0 : 1);
		if (judge <= host.getBombJudge()) {
			host.getTimer().setTimerOn(state.timerBomb);
		}

		final int lanelength = states.length;
		int splitRegion = 0;
		if (judgenow.length > 0) {
			// 割り切れないレーン数でも範囲内に収める(7KEY に 3 領域のスキンなど)。 / Stay in range when the lanes do not divide evenly.
			final int judgeindex = Math.min(state.lane * judgenow.length / lanelength, JUDGE_TIMER.length - 1);
			splitRegion = judgeindex;
			host.getTimer().setTimerOn(JUDGE_TIMER[judgeindex]);
			if (judgenow.length >= 3) {
				for (int i = 0; i < COMBO_TIMER.length; i++) {
					if (i != judgeindex)
						host.getTimer().setTimerOff(COMBO_TIMER[i]);
				}
			}
			host.getTimer().setTimerOn(COMBO_TIMER[judgeindex]);
			judgenow[judgeindex] = judge + 1;
			judgecombo[judgeindex] = side2P != null ? side2P.combo : coursecombo;
			judgefast[judgeindex] = mfast / 1000;
			mjudgefast[judgeindex] = mfast;
		}
		// Without a judge image, split properties still have one shared region.
		if (splitRegion < SPLIT_JUDGE_REGIONS) {
			final int slot = splitJudgeSlot(splitRegion, state.sckey >= 0);
			splitJudgements[slot] = new DisplayJudgement(judge + 1, (int) (mfast / 1000));
			host.getTimer().setTimerOn(TIMER_JUDGE_1P_KEYS + slot);
		}
		lastJudgmentDelta = mfast;
		if (side2P != null) {
			host.updateBattle2P(judge, mtime / 1000);
		} else {
			host.update(judge, mtime / 1000);
		}
		if (playGuideSE) {
			keysound.play(judge, mfast >= 0);
		}

		// ノーツ表示タイミングの自動調整は、1P が押したときの最初の判定だけを数える。LN の終端(BSS 終端を含む)と BATTLE の 2P は数えない。
		// Auto adjust counts only the first judgment of a 1P press: never LN ends (BSS ends included) or BATTLE 2P.
		if (timingAdjuster != null && state.lane == adjustPressLane) {
			adjustPressLane = -1;
			if (side2P == null && !(n instanceof LongNote ln && ln.isEnd())) {
				timingAdjuster.add(judge, mfast);
			}
		}
	}

	/**
	 * 曲が終わったときに呼ぶ。自動調整が「曲の終わりにまとめて」なら、ここでノーツ表示タイミングを動かす。
	 * Call when the song ends; the once-per-song auto adjust moves the notes display timing here.
	 */
	public final void finishTimingAutoAdjust() {
		if (timingAdjuster != null) {
			timingAdjuster.finish();
		}
	}
	public long[] getRecentJudges() {
		return recent.millis;
	}

	/**
	 * @param player 0:1P 1:BATTLE の 2P
	 * @return その側の直近のズレ(ms)。1P は BATTLE でなければ全レーン。BATTLE でないときの 2P は null
	 */
	public long[] getRecentJudges(int player) {
		final RecentTimings timings = recentTimings(player);
		return timings != null ? timings.millis : null;
	}

	public long[] getMicroRecentJudges() {
		return recent.micros;
	}

	public int getRecentJudgesIndex() {
		return recent.index;
	}

	/** {@link #getRecentJudges(int)} の最後の判定の位置 */
	public int getRecentJudgesIndex(int player) {
		final RecentTimings timings = recentTimings(player);
		return timings != null ? timings.index : 0;
	}

	private RecentTimings recentTimings(int player) {
		return player == 0 ? recent : battle2P != null ? battle2P.recent : null;
	}

	public long getRecentJudgeTiming(int player) {
		return player >= 0 && player < judgefast.length ? judgefast[player] : 0;
	}

	public long getRecentJudgeMicroTiming(int player) {
		return player >= 0 && player < mjudgefast.length ? mjudgefast[player] : 0;
	}

	private static int splitJudgeSlot(int region, boolean scratch) {
		return region + (scratch ? SPLIT_JUDGE_REGIONS : 0);
	}

	public DisplayJudgement getSplitJudgement(int region, boolean scratch) {
		return region >= 0 && region < SPLIT_JUDGE_REGIONS
				? splitJudgements[splitJudgeSlot(region, scratch)] : null;
	}

	public LongNote getProcessingLongNote(int lane) {
		return states[lane].processing;
	}
	public LongNote getPassingLongNote(int lane) {
		return null;
	}

	public boolean getHellChargeJudge(int lane) {
		return false;
	}

	public long[] getAutoPresstime() {
		return auto_presstime;
	}

	/**
	 * 現在の1曲内のコンボ数を取得する
	 *
	 * @return 現在のコンボ数
	 */
	public int getCombo() {
		return combo;
	}

	/**
	 * 現在のコース内のコンボ数を取得する
	 *
	 * @return 現在のコンボ数
	 */
	public int getCourseCombo() {
		return coursecombo;
	}

	public void setCourseCombo(int combo) {
		this.coursecombo = combo;
	}

	public int getCourseMaxcombo() {
		return coursemaxcombo;
	}

	public void setCourseMaxcombo(int combo) {
		this.coursemaxcombo = combo;
	}

	public boolean isScratch(int lane) {
		return states[lane].sckey >= 0;
	}

	public ScoreData getScoreData() {
		return score;
	}

	/**
	 * BATTLE で 1P/2P の判定を分けているか
	 */
	public boolean isBattle() {
		return battle2P != null;
	}

	/**
	 * 指定プレイヤー側のスコア。BATTLE 以外、または 1P は {@link #getScoreData()}
	 *
	 * @param player 0:1P 1:2P
	 */
	public ScoreData getScoreData(int player) {
		return player == 1 && battle2P != null ? battle2P.score : score;
	}

	/**
	 * 指定プレイヤー側の現在のコンボ数。BATTLE 以外、または 1P は {@link #getCombo()}
	 */
	public int getCombo(int player) {
		return player == 1 && battle2P != null ? battle2P.combo : combo;
	}

	/**
	 * 指定プレイヤー側の処理済みノーツ数。BATTLE 以外、または 1P は {@link #getPastNotes()}
	 */
	public int getPastNotes(int player) {
		return getScoreData(player).getPassnotes();
	}

	/**
	 * 指定プレイヤー側のゴースト(判定ログ)
	 */
	public int[] getGhost(int player) {
		return player == 1 && battle2P != null ? battle2P.ghostJudge : ghostJudge;
	}

	/**
	 * 指定の判定のカウント数を返す
	 *
	 * @param judge
	 *            0:PG, 1:GR, 2:GD, 3:BD, 4:PR, 5:MS
	 * @return 判定のカウント数
	 */
	public int getJudgeCount(int judge) {
		return score.getJudgeCount(judge);
	}

	/**
	 * 指定の判定のカウント数を返す
	 *
	 * @param judge
	 *            0:PG, 1:GR, 2:GD, 3:BD, 4:PR, 5:MS
	 * @param fast
	 *            true:FAST, flase:SLOW
	 * @return 判定のカウント数
	 */
	public int getJudgeCount(int judge, boolean fast) {
		return score.getJudgeCount(judge, fast);
	}

	public int getJudge(int timerId) {
		int player = SkinPropertyMapper.getKeyJudgeValuePlayer(timerId);
		int offset = SkinPropertyMapper.getKeyJudgeValueOffset(timerId);
		if (player >= judge.length || offset >= judge[player].length)
			return -1;
		return judge[player][offset];
	}

	public int getNowJudge(int player) {
		return player >= 0 && player < judgenow.length ? judgenow[player] : 0;
	}

	public int getNowCombo(int player) {
		return player >= 0 && player < judgecombo.length ? judgecombo[player] : 0;
	}

	public final JudgeWindow getJudgeWindow() {
		return window;
	}

	public int getPastNotes() {
		return score.getPassnotes();
	}

	public int[] getGhost() {
		return ghostJudge;
	}
	static class LaneState {
		final int lane;
		final int player;
		final int offset;
		final int sckey;
		final int[] laneassign;
		final int timerBomb;
		final int timerHold;
		final Lane lanemodel;
		LongNote processing;
		int lnstartJudge;
		long lnstartDuration;
		long releasetime = Long.MIN_VALUE;

		public LaneState(int lane, LaneProperty property, Lane lanemodel) {
			this.lane = lane;
			this.lanemodel = lanemodel;
			this.player = property.getLanePlayer()[lane];
			this.offset = property.getLaneSkinOffset()[lane];
			this.sckey = property.getLaneScratchAssign()[lane];
			this.laneassign = property.getLaneKeyAssign()[lane];
			this.timerBomb = SkinPropertyMapper.bombTimerId(player, offset);
			this.timerHold = SkinPropertyMapper.holdTimerId(player, offset);
		}
	}
}

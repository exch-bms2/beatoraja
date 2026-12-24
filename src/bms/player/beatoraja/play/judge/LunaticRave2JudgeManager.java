package bms.player.beatoraja.play.judge;

import java.util.Arrays;
import java.util.Comparator;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.JudgeEventQueue;
import bms.player.beatoraja.input.JudgeEventQueue.Batch;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.JudgeAlgorithm;
import bms.player.beatoraja.play.LaneProperty;

/**
 * The experimental LunaticRave2 judgment engine for eligible single-song play.
 * It advances in chart milliseconds as LR2 polls: each millisecond visits the lanes in a fixed order,
 * and a lane settles at most one note per visit. Milliseconds in which nothing is due are skipped.
 */
final class LunaticRave2JudgeManager extends AbstractJudgeManager {
	private static final int EVENT_BITS = 14;
	private static final int EVENT_MASK = (1 << EVENT_BITS) - 1;
	private Lr2Lane[] pollLanes;
	private long[] events;
	private long[] legacyTimes;
	private boolean[] legacyPressed;
	private volatile long processedMs;
	private volatile boolean failed;
	private Lr2Lane[] states;
	private LunaticRave2Rules rules;
	@Override public int[] getTimingJudgeArea() { return rules.judgeArea(); }

	LunaticRave2JudgeManager(JudgeHost host) {
		super(host);
	}

	LunaticRave2JudgeManager(JudgeHost host, AbstractGrooveGauge scoringGauge) {
		super(host, scoringGauge);
	}

	@Override
	BMSPlayerRule ruleFor(Mode mode) {
		return BMSPlayerRule.LunaticRave2;
	}

	@Override
	JudgeAlgorithm judgeAlgorithm(PlayerResource resource) {
		return JudgeAlgorithm.Lowest;
	}

	@Override
	LaneState[] initLanes(LaneProperty property, Lane[] lanes) {
		states = new Lr2Lane[lanes.length];
		for (int i = 0; i < lanes.length; i++) states[i] = new Lr2Lane(i, property, lanes[i]);
		return states;
	}

	@Override
	void initRule(BMSModel model, PlayerResource resource, JudgeProperty rule,
			int judgerank, int[] keyRates, int[] scratchRates) {
		rules = new LunaticRave2Rules(resource.getChartRuleParameters(), model.getTotalNotes());
		long marginUs = resource.getMarginTime() * 1_000;
		for (Lr2Lane state : states) {
			Note[] notes = state.lanemodel.getNotes();
			state.noteTimes = new long[notes.length];
			for (int i = 0; i < notes.length; i++) {
				state.noteTimes[i] = resource.getChartRuleParameters().noteTimes().get(notes[i].getMicroTime(), marginUs);
			}
		}
		processedMs = -1;
		failed = false;
		pollLanes = states.clone();
		Arrays.sort(pollLanes, Comparator.comparingInt(lane -> lane.player * 10 + lane.offset));
		events = new long[eventBatch.keys.length + keyassign.length];
		legacyTimes = new long[keyassign.length];
		legacyPressed = new boolean[keyassign.length];
	}

	@Override
	void processInput(long mtime, BMSPlayerInputProcessor input, JudgeEventQueue queue) {
		if (failed) return;
		long nowMs = mtime / 1_000;
		int count = packQueue(nowMs, eventBatch);
		for (int key = 0; key < keyassign.length; key++) {
			if (queue.isQueued(key) || keyassign[key] < 0) continue;
			long time = input.getKeyChangedTime(key);
			if (time == Long.MIN_VALUE) continue;
			events[count++] = packLegacy(nowMs, key, time, input.getKeyState(key));
		}
		processBatch(nowMs, eventBatch, count, input, queue);
	}

	void processCapturedInput(long mtime, Batch batch, int[] keys, long[] times, boolean[] pressed, int size) {
		if (failed) return;
		long nowMs = mtime / 1_000;
		int count = packQueue(nowMs, batch);
		for (int i = 0; i < size; i++) {
			int key = keys[i];
			if (keyassign[key] >= 0) events[count++] = packLegacy(nowMs, key, times[i], pressed[i]);
		}
		processBatch(nowMs, batch, count, null, null);
	}

	long processedThroughUs(long mtime) {
		return failed ? processedMs * 1_000 : mtime;
	}

	@Override
	public ClearType getCompletedComboClear() {
		var score = getScoreData();
		if (score.getNotes() <= 0 || score.getCombo() != score.getNotes()) return null;
		if (!gauge().isQualified() || score.getJudgeCount(2) > 0) return ClearType.FullCombo;
		return score.getJudgeCount(1) == 0 ? ClearType.Max : ClearType.Perfect;
	}

	@Override
	void processKeyEvent(int key, long pmtime, boolean pressed, long mtime) {
		if (key >= 0 && key < keyassign.length && keyassign[key] >= 0) {
			processLunaticRave2Event(states[keyassign[key]], key, pressed, pmtime, mtime,
					host.getKeyVolume());
		}
	}

	@Override
	void finishTime(long mtime) {
		if (!failed) advanceThrough(mtime / 1_000, host.getKeyVolume());
	}

	@Override
	public PlayEnd playEnd(long playMs, long endMs) {
		long processed = processedMs;
		if (failed) return PlayEnd.FAILED;
		return playMs > endMs && processed > endMs ? PlayEnd.FINISHED : PlayEnd.PLAYING;
	}

	private int packQueue(long nowMs, Batch batch) {
		int count = 0;
		// Pack the chart millisecond and source index to retain FIFO order within each lane.
		for (int i = 0; i < batch.size; i++) {
			int key = batch.keys[i];
			if (key >= keyassign.length || keyassign[key] < 0) continue;
			events[count++] = (Math.min(nowMs, batch.times[i] / 1_000) << EVENT_BITS) | i;
		}
		return count;
	}

	private long packLegacy(long nowMs, int key, long time, boolean pressed) {
		legacyTimes[key] = time;
		legacyPressed[key] = pressed;
		return (Math.min(nowMs, time / 1_000) << EVENT_BITS) | (eventBatch.keys.length + key);
	}

	private void processBatch(long nowMs, Batch batch, int count, BMSPlayerInputProcessor input, JudgeEventQueue queue) {
		Arrays.sort(events, 0, count);
		float volume = host.getKeyVolume();
		for (int from = 0; from < count && !failed;) {
			long tick = events[from] >> EVENT_BITS;
			int to = from + 1;
			while (to < count && (events[to] >> EVENT_BITS) == tick) to++;
			advanceThrough(tick - 1, volume);
			if (failed) return;
			for (Lr2Lane lane : pollLanes) {
				boolean visited = false;
				for (int i = from; i < to; i++) {
					int index = (int) events[i] & EVENT_MASK;
					boolean queued = index < batch.keys.length;
					int key = queued ? batch.keys[index] : index - batch.keys.length;
					if (keyassign[key] != lane.lane) continue;
					boolean pressed = queued ? batch.pressed[index] : legacyPressed[key];
					if (queued && queue != null) queue.apply(key, pressed);
					// A press, or the release of a held LN, uses up this visit to the lane.
					visited |= pressed || lane.processing != null && lane.sckey < 0;
					beginKeyLog(key, pressed);
					processLunaticRave2Event(lane, key, pressed, tick * 1_000, tick * 1_000, volume);
					endKeyLog(key, tick * 1_000, pressed);
					if (input != null) input.clearQueuedInputTime(key, queued ? batch.times[index] : legacyTimes[key], pressed);
				}
				if (!visited) settleLunaticRave2Lane(lane, tick, volume);
			}
			completeTick(tick);
			from = to;
		}
		advanceThrough(nowMs, volume);
	}

	private void advanceThrough(long throughMs, float volume) {
		while (!failed && processedMs < throughMs) {
			long nextMs = Long.MAX_VALUE;
			for (Lr2Lane lane : pollLanes) {
				if (lane.processing != null) {
					nextMs = Math.min(nextMs, (lane.releasetime != Long.MIN_VALUE ? lane.releasetime
							: lane.processingEndUs) / 1_000 + 1);
					continue;
				}
				Note[] notes = lane.lanemodel.getNotes();
				if (lane.nextLunaticRave2Note < notes.length) {
					Note note = notes[lane.nextLunaticRave2Note];
					long noteUs = lane.noteTimes[lane.nextLunaticRave2Note];
					long due = note instanceof MineNote ? noteUs / 1_000 + 1
							: rules.missAtMs(noteUs, note instanceof LongNote);
					nextMs = Math.min(nextMs, due);
				}
			}
			// Notes left over from an earlier visit are settled one millisecond at a time.
			nextMs = Math.max(nextMs, processedMs + 1);
			if (nextMs > throughMs) {
				processedMs = throughMs;
				return;
			}
			for (Lr2Lane lane : pollLanes) settleLunaticRave2Lane(lane, nextMs, volume);
			completeTick(nextMs);
		}
	}

	private void completeTick(long tick) {
		// Only latch a terminal failure when auto shift cannot keep the song running.
		failed = host.getScoringConfig().getGaugeAutoShift() == PlayerConfig.GAUGEAUTOSHIFT_NONE
				&& gauge().isFailed();
		processedMs = Math.max(processedMs, tick);
	}
	private void processLunaticRave2Event(Lr2Lane state, int key, boolean pressed, long inputUs, long nowUs, float volume) {
		int direction = key == state.laneassign[0] ? 1 : 2;
		boolean wasHeld = (state.lr2Held & direction) != 0;
		if (pressed) state.lr2Held |= direction;
		else state.lr2Held &= ~direction;
		if (state.sckey >= 0) {
			// Both scratch directions feed one lane. Resolve a same-timestamp handoff before releasing the LN.
			if (state.releasetime != Long.MIN_VALUE && state.releasetime != inputUs) {
				releaseLunaticRave2LongNote(state, state.releasetime / 1_000, nowUs);
			}
			if (pressed) {
				state.releasetime = Long.MIN_VALUE;
			} else {
				if (wasHeld && state.lr2Held == 0 && state.processing != null) state.releasetime = inputUs;
			}
		}
		long inputMs = inputUs / 1_000;
		if (pressed) {
			boolean wasProcessing = state.processing != null;
			if (wasProcessing && inputMs > state.processingEndUs / 1_000) {
				finishLunaticRave2LongNote(state, nowUs, false);
			}
			if (state.processing == null) {
				if (!wasProcessing || state.nextLunaticRave2Note < state.lanemodel.getNotes().length) {
					processLunaticRave2Press(state, inputMs, nowUs, volume);
				}
			}
			if (!isHeadless()) host.lightKeyBeam(state.lane);
		} else if (state.sckey < 0 && state.processing != null) {
			releaseLunaticRave2LongNote(state, inputMs, nowUs);
		}
	}

	private void processLunaticRave2Press(Lr2Lane state, long inputMs, long nowUs, float volume) {
		Note[] notes = state.lanemodel.getNotes();
		if (state.nextLunaticRave2Note < notes.length) {
			// After a BAD, LR2 judges the next note as a single note even when it is an LN.
			boolean chained = false;
			do {
				Note note = notes[state.nextLunaticRave2Note];
				long noteUs = state.noteTimes[state.nextLunaticRave2Note];
				if (note instanceof MineNote mine) {
					if (rules.isMinePress(inputMs, noteUs)) hitLunaticRave2Mine(state, mine, volume, inputMs * 1000);
					return;
				}
				long earlyMs = noteUs / 1_000 - inputMs;
				boolean longNoteHead = !chained && note instanceof LongNote;
				if (rules.isLate(inputMs, noteUs, longNoteHead)) {
					advanceLunaticRave2Note(state);
					state.lastLunaticRave2Keysound = note;
					updateMicro(state, note, nowUs, 4, noteUs - inputMs * 1_000, true);
					return;
				}
				int result = rules.judge(earlyMs);
				if (result < 0) {
					playKeySound(state.lastLunaticRave2Keysound, volume);
					return;
				}
				boolean consumed = result < 4;
				state.lastLunaticRave2Keysound = note;
				playKeySound(note, volume);
				if (consumed && longNoteHead) {
					state.processing = ((LongNote) note).getPair();
					int end = state.nextLunaticRave2Note + 1;
					while (notes[end] != state.processing) end++;
					state.processingEndUs = state.noteTimes[end];
					state.lnstartJudge = result;
					state.lnstartDuration = earlyMs * 1_000;
					setLaneJudgement(state, 8);
					if (!isHeadless()) host.getTimer().setTimerOn(state.timerHold);
					return;
				}
				if (consumed) advanceLunaticRave2Note(state);
				updateMicro(state, note, nowUs, result, earlyMs * 1_000, consumed);
				if (result != 3) return;
				chained = true;
			} while (state.nextLunaticRave2Note < notes.length && LunaticRave2Rules.canChainBad(
					state.noteTimes[state.nextLunaticRave2Note] / 1_000 - inputMs));
			return;
		}
		playKeySound(state.lastLunaticRave2Keysound, volume);
	}

	private void playKeySound(Note note, float volume) {
		if (!isHeadless() && note != null) keysound.play(note, volume, 0);
	}

	private static void advanceLunaticRave2Note(Lr2Lane state) {
		Note[] notes = state.lanemodel.getNotes();
		do {
			state.nextLunaticRave2Note++;
		} while (state.nextLunaticRave2Note < notes.length
				&& notes[state.nextLunaticRave2Note] instanceof LongNote ln && ln.isEnd());
	}

	private void releaseLunaticRave2LongNote(Lr2Lane state, long releaseMs, long nowUs) {
		finishLunaticRave2LongNote(state, nowUs,
				rules.isEarlyLongNoteRelease(state.processingEndUs / 1_000, releaseMs));
	}

	private void finishLunaticRave2LongNote(Lr2Lane state, long nowUs, boolean earlyRelease) {
		LongNote head = state.processing.getPair();
		state.processing = null;
		state.releasetime = Long.MIN_VALUE;
		if (!isHeadless()) host.getTimer().setTimerOff(state.timerHold);
		advanceLunaticRave2Note(state);
		if (earlyRelease && !isHeadless()) keysound.stop(head);
		updateMicro(state, head, nowUs, earlyRelease ? 3 : state.lnstartJudge, state.lnstartDuration, true);
	}

	private void hitLunaticRave2Mine(Lr2Lane state, MineNote mine, float volume, long timeUs) {
		advanceLunaticRave2Note(state);
		mine.setState(1);
		// One POOR without consuming a scorable note, breaking combo, or applying the empty-POOR gauge delta.
		getScoreData().addJudgeCount(5, true, 1);
		var history = getSkinJudgments();
		if (history != null) history.record(state.lane, state.player, 5, timeUs, 0);
		gauge().applyMine(mine.getDamage());
		playKeySound(mine, volume);
	}

	/** Visits a lane without a new press: ends a held LN, or settles the first note if it is due. */
	private void settleLunaticRave2Lane(Lr2Lane state, long nowMs, float volume) {
		long nowUs = nowMs * 1_000;
		if (state.processing != null) {
			if (state.releasetime != Long.MIN_VALUE) {
				releaseLunaticRave2LongNote(state, state.releasetime / 1_000, nowUs);
			} else if (nowMs > state.processingEndUs / 1_000) {
				finishLunaticRave2LongNote(state, nowUs, false);
			}
			return;
		}
		Note[] notes = state.lanemodel.getNotes();
		if (state.nextLunaticRave2Note >= notes.length) return;
		Note note = notes[state.nextLunaticRave2Note];
		long noteUs = state.noteTimes[state.nextLunaticRave2Note];
		if (note instanceof MineNote mine) {
			if (nowUs <= noteUs) return;
			if (state.lr2Held != 0) hitLunaticRave2Mine(state, mine, volume, noteUs);
			else advanceLunaticRave2Note(state);
		} else if (rules.isLate(nowMs, noteUs, note instanceof LongNote)) {
			advanceLunaticRave2Note(state);
			state.lastLunaticRave2Keysound = note;
			updateMicro(state, note, nowUs, 4, noteUs - nowUs, true);
		}
	}

	private static final class Lr2Lane extends LaneState {
		/** Times of the notes as LR2 judges them, by index. */
		long[] noteTimes;
		long processingEndUs;
		int nextLunaticRave2Note;
		int lr2Held;
		Note lastLunaticRave2Keysound;

		Lr2Lane(int lane, LaneProperty property, Lane lanemodel) {
			super(lane, property, lanemodel);
		}
	}
}

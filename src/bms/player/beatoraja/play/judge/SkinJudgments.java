package bms.player.beatoraja.play.judge;

import bms.model.Lane;

/** Per-attempt display data. The judge thread writes only to preallocated storage. */
public final class SkinJudgments {
	public static final int CAPACITY = 256;
	public record Event(int lane, int side, int judge, long time, long timing) {}
	public record LaneStats(int notes, int hits, int misses, int fast, int slow, double mean, double deviation, Event last) {}

	private static final class Slot {
		int lane, side, judge = -1;
		long time, timing;

		void write(int lane, int side, int judge, long time, long timing) {
			this.lane = lane;
			this.side = side;
			this.judge = judge;
			this.time = time;
			this.timing = timing;
		}

		Event copy() { return judge < 0 ? null : new Event(lane, side, judge, time, timing); }
	}

	private static final class Stats {
		final Slot last = new Slot();
		int notes, hits, misses, fast, slow, samples;
		double mean, m2;

		void add(int lane, int side, int judge, long time, long timing) {
			last.write(lane, side, judge, time, timing);
			if (judge < 3) hits++;
			else if (judge < 5) misses++;
			if (judge >= 4) return;
			if (timing > 0) fast++;
			if (timing < 0) slow++;
			double delta = timing - mean;
			mean += delta / ++samples;
			m2 += delta * (timing - mean);
		}
	}

	private final Stats[] lanes;
	private final Slot[] events = new Slot[CAPACITY];
	private int next, size;

	SkinJudgments(Lane[] chart, int lnType) {
		lanes = new Stats[chart.length];
		for (int i = 0; i < lanes.length; i++) {
			lanes[i] = new Stats();
			for (var note : chart[i].getNotes()) {
				if (BattleSides.countsNote(note, lnType)) lanes[i].notes++;
			}
		}
		for (int i = 0; i < events.length; i++) events[i] = new Slot();
	}

	synchronized void record(int lane, int side, int judge, long time, long timing) {
		lanes[lane].add(lane, side, judge, time, timing);
		events[next].write(lane, side, judge, time, timing);
		next = (next + 1) % CAPACITY;
		if (size < CAPACITY) size++;
	}

	public synchronized LaneStats lane(int index) {
		if (index < 0 || index >= lanes.length) return null;
		Stats s = lanes[index];
		return new LaneStats(s.notes, s.hits, s.misses, s.fast, s.slow, s.mean,
				s.samples == 0 ? 0 : Math.sqrt(s.m2 / s.samples), s.last.copy());
	}

	public synchronized Event[] recent(int limit) {
		Event[] copy = new Event[Math.max(0, Math.min(size, limit))];
		for (int i = 0; i < copy.length; i++) copy[i] = events[(next + CAPACITY - 1 - i) % CAPACITY].copy();
		return copy;
	}
}

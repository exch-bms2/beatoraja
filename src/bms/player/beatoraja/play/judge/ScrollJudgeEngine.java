package bms.player.beatoraja.play.judge;

import java.util.Arrays;
import java.util.List;

/**
 * Judges taps by the scroll distance between a note and the judgment line, as players with "pixel" judgment do.
 *
 * <p>Distances are expressed as the milliseconds the note needs to reach the line at a certain BPM. With
 * {@link Scroll#BPM_LINKED} that is the BPM at the moment of judging (nanasigroove, ruv-it!). With
 * {@link Scroll#FIXED} it is a constant BPM, so faster songs are judged more strictly (older players).
 *
 * <p>Not selectable as a scoring rule yet: no window of those players has been measured. Long notes, mines, empty
 * presses and gauges are left out until then as well. See docs/judge-sweep-measurement.md.
 */
final class ScrollJudgeEngine {
    static final long FRAME_US = 1_000;

    enum Scroll { BPM_LINKED, FIXED }
    /** Which note a press takes when several notes of the lane are within the widest window. */
    enum Pick { EARLIEST, NEAREST }

    /**
     * @param fixedBpm    BPM at which the windows apply with {@link Scroll#FIXED}; unused otherwise
     * @param earlyMs     window of each grade for presses before the note, best grade first, at a judge rank of 100%
     * @param lateMs      the same for presses after the note
     * @param rankPercent window size for #RANK 0, 1, ...
     */
    record Profile(Scroll scroll, double fixedBpm, double[] earlyMs, double[] lateMs, double[] rankPercent, Pick pick) {
        Profile {
            earlyMs = earlyMs.clone();
            lateMs = lateMs.clone();
            rankPercent = rankPercent.clone();
            if (earlyMs.length == 0 || earlyMs.length != lateMs.length || !ascending(earlyMs) || !ascending(lateMs)) {
                throw new IllegalArgumentException("Judge windows must grow from the best grade");
            }
            if (scroll == Scroll.FIXED && !(fixedBpm > 0)) throw new IllegalArgumentException("Missing fixed BPM");
        }

        /** The grade reported for a note that nothing hit. */
        int miss() { return earlyMs.length; }

        private static boolean ascending(double[] values) {
            double previous = 0;
            for (double value : values) {
                if (!(value >= previous)) return false;
                previous = value;
            }
            return true;
        }
    }

    /** Scroll position over time, in measures of 4/4. The position stands still during a #STOP. */
    static final class ScrollClock {
        private final long[] times, stops;
        private final double[] positions, bpms;

        ScrollClock(long[] times, long[] stops, double[] positions, double[] bpms) {
            if (times.length == 0 || stops.length != times.length || positions.length != times.length
                    || bpms.length != times.length) throw new IllegalArgumentException("Invalid scroll clock");
            this.times = times.clone();
            this.stops = stops.clone();
            this.positions = positions.clone();
            this.bpms = bpms.clone();
        }

        private int segment(long us) {
            int index = Arrays.binarySearch(times, us);
            return index >= 0 ? index : Math.max(0, -index - 2);
        }

        double position(long us) {
            int i = segment(us);
            long elapsed = us - times[i];
            // Negative before the first timeline, where the first BPM applies.
            if (elapsed > 0) elapsed = Math.max(0, elapsed - stops[i]);
            return positions[i] + elapsed * bpms[i] / 240_000_000;
        }

        double bpm(long us) { return bpms[segment(us)]; }
    }

    /** The judge rank from this position on. */
    record RankChange(double position, double percent) {}

    interface Listener {
        /** @param distanceMs distance to the line; positive when the note had not reached it yet */
        void judge(int lane, int index, int grade, double distanceMs, long us);
    }

    private final ScrollClock clock;
    private final double[][] notes;
    private final boolean[][] judged;
    private final int[] next;
    private final List<RankChange> ranks;
    private final Profile profile;
    private final Listener listener;
    private int rank = -1;
    private double percent;
    private long nextFrameUs;

    /**
     * @param notes       note positions for each lane in ascending order
     * @param rankPercent judge rank at the start
     * @param ranks       later changes in ascending order
     */
    ScrollJudgeEngine(ScrollClock clock, double[][] notes, double rankPercent, List<RankChange> ranks, Profile profile,
                      Listener listener) {
        this.clock = clock;
        this.notes = Arrays.stream(notes).map(double[]::clone).toArray(double[][]::new);
        this.judged = Arrays.stream(notes).map(lane -> new boolean[lane.length]).toArray(boolean[][]::new);
        this.next = new int[notes.length];
        this.percent = rankPercent;
        this.ranks = List.copyOf(ranks);
        this.profile = profile;
        this.listener = listener;
    }

    /** Presses have to arrive in order of time, and before {@link #advance} passes them. */
    void press(int lane, long us) {
        if (us < nextFrameUs - FRAME_US) throw new IllegalArgumentException("Late input");
        advance(us);
        if (lane < 0 || lane >= notes.length) return;
        double position = clock.position(us), bpm = judgeBpm(us), scale = scale(position);
        int widest = profile.miss() - 1;
        int picked = -1;
        double pickedMs = 0;
        for (int i = next[lane]; i < notes[lane].length; i++) {
            double distance = distanceMs(notes[lane][i], position, bpm);
            if (distance > profile.earlyMs[widest] * scale) break;
            if (judged[lane][i] || distance < -profile.lateMs[widest] * scale) continue;
            if (picked < 0 || Math.abs(distance) < Math.abs(pickedMs)) {
                picked = i;
                pickedMs = distance;
            }
            if (profile.pick == Pick.EARLIEST) break;
        }
        if (picked < 0) return;
        double[] windows = pickedMs >= 0 ? profile.earlyMs : profile.lateMs;
        int grade = 0;
        while (Math.abs(pickedMs) > windows[grade] * scale) grade++;
        settle(lane, picked, grade, pickedMs, us);
    }

    /** Settles the notes that went past the widest window, in fixed frames so that the result does not depend on the caller. */
    void advance(long nowUs) {
        for (; nextFrameUs <= nowUs; nextFrameUs += FRAME_US) {
            double position = clock.position(nextFrameUs), bpm = judgeBpm(nextFrameUs);
            double limit = profile.lateMs[profile.miss() - 1] * scale(position);
            for (int lane = 0; lane < notes.length; lane++) {
                for (int i = next[lane]; i < notes[lane].length; i++) {
                    double distance = distanceMs(notes[lane][i], position, bpm);
                    if (distance >= -limit) break;
                    if (!judged[lane][i]) settle(lane, i, profile.miss(), distance, nextFrameUs);
                }
            }
        }
    }

    private void settle(int lane, int index, int grade, double distanceMs, long us) {
        judged[lane][index] = true;
        while (next[lane] < notes[lane].length && judged[lane][next[lane]]) next[lane]++;
        listener.judge(lane, index, grade, distanceMs, us);
    }

    private double judgeBpm(long us) {
        return profile.scroll == Scroll.FIXED ? profile.fixedBpm : clock.bpm(us);
    }

    private static double distanceMs(double note, double position, double bpm) {
        return (note - position) * 240_000 / bpm;
    }

    private double scale(double position) {
        while (rank + 1 < ranks.size() && ranks.get(rank + 1).position <= position) percent = ranks.get(++rank).percent;
        return percent / 100;
    }
}

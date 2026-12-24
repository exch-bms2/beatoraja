package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.NormalNote;
import bms.model.TimeLine;

import java.util.HashMap;
import java.util.Map;

/**
 * The notes that LR2 places in another millisecond than beatoraja.
 * LR2 rounds the position within a measure to single precision and adds up milliseconds in double precision, while
 * beatoraja keeps whole microseconds. Both are within a microsecond or so, but LR2 judges by the truncated millisecond.
 */
public final class LunaticRave2NoteTimes {
    public static final LunaticRave2NoteTimes NONE = new LunaticRave2NoteTimes(Map.of(), 0);
    private static final double STOP_UNIT_US = 240_000_000 / 192.0;

    /** Time in the chart as decoded -> a time in the millisecond that LR2 uses. */
    private final Map<Long, Long> moved;

    private final long leadMs;

    private LunaticRave2NoteTimes(Map<Long, Long> moved, long leadMs) {
        this.moved = moved;
        this.leadMs = leadMs;
    }

    /** Needs the chart as decoded, before a margin is added at its start. */
    public static LunaticRave2NoteTimes of(BMSModel model) {
        TimeLine[] timelines = model.getAllTimeLines();
        var moved = new HashMap<Long, Long>();
        int measure = -1;
        double start = 0;
        double length = 1;
        double position = 0;
        // LR2 puts an empty measure before a note at the very start. Its whole milliseconds only move the chart, but
        // the fraction decides when the notes reach the next millisecond.
        double lead = startsWithNote(model) ? 240.0 / model.getBpm() * measureLength(timelines, 0) * 1000.0 : 0;
        if (!Double.isFinite(lead)) return NONE;
        long leadMs = (long) lead;
        double timeMs = lead;
        double stopMs = 0;
        double bpm = 0;
        for (int i = 0; i < timelines.length; i++) {
            TimeLine timeline = timelines[i];
            double previousLength = length;
            if (timeline.getSectionLine()) {
                measure++;
                start = timeline.getSection();
                length = measureLength(timelines, i);
            }
            if (measure < 0) return NONE;
            double next = measure + (double) (float) ((timeline.getSection() - start) / length);
            // The order of operations is LR2's: the last bit decides whether a whole millisecond is reached.
            if (i > 0) timeMs += 240.0 / bpm * previousLength * (next - position) * 1000.0 + stopMs;
            position = next;
            bpm = timeline.getBPM();
            if (!(bpm > 0) || !Double.isFinite(timeMs)) return NONE;
            stopMs = stopMs(timeline.getMicroStop(), bpm);

            long us = timeline.getMicroTime();
            long ms = (long) timeMs - leadMs;
            // Anything larger than rounding would separate the judging from the sound and the display.
            if (ms != us / 1_000 && Math.abs((timeMs - lead) * 1_000 - us) < 1_000) {
                moved.put(us, ms < us / 1_000 ? ms * 1_000 + 999 : ms * 1_000);
            }
        }
        return new LunaticRave2NoteTimes(moved, leadMs);
    }

    /** LR2 counts playable notes, #LNOBJ heads and invisible notes, but neither mines nor LNs of the LN channels. */
    private static boolean startsWithNote(BMSModel model) {
        TimeLine first = model.getAllTimeLines()[0];
        for (int lane = 0; lane < first.getLaneCount(); lane++) {
            if (first.getHiddenNote(lane) != null || first.getNote(lane) instanceof NormalNote
                    || first.getNote(lane) instanceof LongNote && model.getLnobj() > 0) return true;
        }
        return false;
    }

    /** The model only has the start of each measure. The length of the last one is unknown, and rarely anything but 1. */
    private static double measureLength(TimeLine[] timelines, int index) {
        for (int i = index + 1; i < timelines.length; i++) {
            if (timelines[i].getSectionLine()) {
                double length = timelines[i].getSection() - timelines[index].getSection();
                // Drop the error of the subtraction to get the number written in the chart.
                double written = Math.rint(length * 1e9) / 1e9;
                return Math.abs(written - length) < 1e-10 ? written : length;
            }
        }
        return 1;
    }

    /** LR2 calculates with the #STOP value; beatoraja only keeps the resulting whole microseconds. */
    private static double stopMs(long stopUs, double bpm) {
        double units = Math.rint(stopUs * bpm / STOP_UNIT_US);
        return Math.abs(units * STOP_UNIT_US / bpm - stopUs) <= 1 ? units / 192.0 * (240000.0 / bpm) : stopUs / 1_000.0;
    }

    /** Whole milliseconds by which LR2 starts the chart later because of an empty first measure. */
    long leadMs() {
        return leadMs;
    }

    /** @param marginUs time that was added at the start of the chart after decoding, in whole milliseconds */
    long get(long noteUs, long marginUs) {
        Long time = moved.get(noteUs - marginUs);
        return time != null ? time + marginUs : noteUs;
    }
}

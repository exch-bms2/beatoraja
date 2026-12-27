package bms.player.beatoraja.play.judge;

import bms.player.beatoraja.play.BMSPlayerRule;

/** Timing and gauge parameters for the experimental LunaticRave2 rule. */
final class LunaticRave2Rules {
    private static final int BAD_MS = 200;
    private static final int EMPTY_POOR_MS = 1_000;
    private static final int[][] HIT_WINDOWS_MS = {{8, 24, 40}, {15, 30, 60}, {18, 40, 100}, {21, 60, 120}};
    private static final int[] DAMAGE_BREAKS = {20, 30, 45, 60, 125, 250, 500, 1_000};
    private static final int[] DAMAGE_AT_START = {10, 7, 6, 5, 4, 3, 2};
    private static final int[] DAMAGE_DROP = {2, 1, 1, 1, 1, 1, 1};

    private final int[] hitWindows;
    private final int total;

    LunaticRave2Rules(BMSPlayerRule.ChartParameters chart, int notes) {
        int rank = chart.rank();
        hitWindows = HIT_WINDOWS_MS[rank >= 0 && rank < HIT_WINDOWS_MS.length ? rank : 2];
        total = chart.total() >= 1 ? (int) chart.total() : defaultTotal(notes);
    }

    /** LR2 keeps TOTAL as an integer, including the value it derives when the chart has none. */
    private static int defaultTotal(int notes) {
        double base;
        if (notes < 400) base = notes / 5.0 + 200;
        else if (notes < 600) base = (notes - 400) / 2.5 + 280;
        else base = (notes - 600) / 5.0 + 360;
        return (int) (base * 0.8);
    }

    boolean isLate(long timeMs, long noteUs, boolean longNoteHead) {
        int lateWindowMs = longNoteHead ? hitWindows[2] : BAD_MS;
        return timeMs * 1_000 - noteUs > lateWindowMs * 1_000L;
    }

    int[] judgeArea() {
        return new int[]{-hitWindows[0], hitWindows[0], -hitWindows[1], hitWindows[1],
                -hitWindows[2], hitWindows[2], -BAD_MS, BAD_MS, -BAD_MS, EMPTY_POOR_MS};
    }

    long missAtMs(long noteUs, boolean longNoteHead) {
        return noteUs / 1_000 + (longNoteHead ? hitWindows[2] : BAD_MS) + 1;
    }

    int judge(long earlyMs) {
        long gap = Math.abs(earlyMs);
        for (int i = 0; i < hitWindows.length; i++) {
            if (gap <= hitWindows[i]) return i;
        }
        if (gap <= BAD_MS) return 3;
        return earlyMs < EMPTY_POOR_MS ? 5 : -1;
    }

    static boolean canChainBad(long earlyMs) {
        return Math.abs(earlyMs) <= BAD_MS;
    }

    boolean isEarlyLongNoteRelease(long endMs, long releaseMs) {
        return endMs - releaseMs > hitWindows[2];
    }

    boolean isMinePress(long timeMs, long noteUs) {
        return noteUs - timeMs * 1_000 < hitWindows[1] * 1_000L;
    }

    double[] gaugeChanges(int type, int notes) {
        double recovery = total / (double) Math.max(notes, 1);
        return switch (type) {
            case GrooveGauge.NORMAL -> new double[]{recovery, recovery, recovery / 2, -4, -6, -2};
            case GrooveGauge.EASY -> new double[]{recovery * 1.2, recovery * 1.2, recovery / 2 * 1.2, -3.2, -4.800000000000001, -1.6};
            case GrooveGauge.HARD -> hardChanges(notes, 0.05);
            case GrooveGauge.HAZARD -> new double[]{0, 0, 0, -100, -100, 0};
            default -> null;
        };
    }

    /**
     * Gauges of a course, where neither TOTAL nor the number of notes changes GROOVE and EASY.
     *
     * @param type  the gauge as chosen for a single song
     * @param grade whether the course is a dan, which has no EASY
     */
    double[] courseGaugeChanges(int type, int notes, boolean grade) {
        return switch (type) {
            case GrooveGauge.EASY -> grade ? courseGaugeChanges(GrooveGauge.NORMAL, notes, true)
                    : new double[]{0.12, 0.12, 0.048, -1.2, -1.6, -1.2};
            case GrooveGauge.NORMAL -> grade ? new double[]{0.1, 0.1, 0.04, -2, -3, -2}
                    : new double[]{0.1, 0.1, 0.04, -1.5, -2, -1.5};
            case GrooveGauge.HARD -> hardChanges(notes, grade ? 0.04 : 0.05);
            case GrooveGauge.HAZARD -> gaugeChanges(type, notes);
            default -> throw new IllegalArgumentException("No LR2 course gauge for " + type);
        };
    }

    private double[] hardChanges(int notes, double good) {
        double damage = Math.max(noteDamage(notes) * 10, 100.0 / Math.max(1, (total - 80) / 16)) / 10;
        return new double[]{0.1, 0.1, good, -6 * damage, -10 * damage, -2 * damage};
    }

    private static double noteDamage(int notes) {
        if (notes < DAMAGE_BREAKS[0]) return 10;
        for (int i = 0; i < DAMAGE_AT_START.length; i++) {
            if (notes < DAMAGE_BREAKS[i + 1]) {
                return DAMAGE_AT_START[i] - DAMAGE_DROP[i] * (notes - DAMAGE_BREAKS[i])
                        / (double) (DAMAGE_BREAKS[i + 1] - DAMAGE_BREAKS[i]);
            }
        }
        return 1;
    }
}

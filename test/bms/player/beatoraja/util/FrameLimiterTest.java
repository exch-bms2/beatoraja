package bms.player.beatoraja.util;

import java.util.function.LongUnaryOperator;

/** Simulated clock: pacing, and how much of the waiting time is spent spinning. */
public final class FrameLimiterTest {
    private static final long MS = 1_000_000;

    private static final class Clock implements FrameLimiter.Time {
        long now = Long.MAX_VALUE - 700 * MS; // nanoTime may overflow
        long spun;
        int sleeps;
        LongUnaryOperator actual;
        Clock(LongUnaryOperator actual) { this.actual = actual; }
        @Override public long now() { return now; }
        @Override public void sleep(long nanos) { sleeps++; now += actual.applyAsLong(nanos); }
        @Override public void pause() { now += 1000; spun += 1000; }
    }

    private record Result(double spin, double meanMs, double maxMs, int late, int sleeps) {}

    private static Result run(FrameLimiter limiter, Clock clock, int fps, int frames, long work) {
        long period = 1_000_000_000L / fps, start = clock.now, previous = start, max = 0;
        int late = 0, sleeps = clock.sleeps;
        clock.spun = 0;
        for (int i = 0; i < frames; i++) {
            clock.now += work;
            limiter.await();
            long interval = clock.now - previous;
            max = Math.max(max, interval);
            if (interval > period + period / 10) late++;
            previous = clock.now;
        }
        double total = clock.now - start;
        return new Result(clock.spun / total, total / frames / MS, max / 1e6, late, clock.sleeps - sleeps);
    }

    public static void main(String[] args) {
        LongUnaryOperator mac = n -> n + n * 27 / 100;
        for (int fps : new int[] {60, 120, 240, 500, 1000}) {
            var clock = new Clock(mac);
            var limiter = new FrameLimiter(fps, clock, 1);
            run(limiter, clock, fps, 50, 300_000);
            var r = run(limiter, clock, fps, 2000, 300_000);
            check(Math.abs(r.meanMs - 1000.0 / fps) < 0.01 && r.late == 0, "Pacing at " + fps + ": " + r);
            check(r.sleeps == 2000 && r.spin < 0.08, "Mostly sleeping at " + fps + ": " + r);

            // One slow sleep: one late frame, no lasting change
            boolean[] slow = {true};
            clock.actual = n -> { if (slow[0]) { slow[0] = false; return 15 * MS; } return mac.applyAsLong(n); };
            r = run(limiter, clock, fps, 2000, 300_000);
            check(r.late <= 1 && r.sleeps >= 1980 && r.spin < 0.08, "One slow sleep at " + fps + ": " + r);

            // Many slow sleeps: stop sleeping so frames are on time, then recover within a few seconds
            clock.actual = n -> n + 15 * MS;
            r = run(limiter, clock, fps, 10 * fps, 300_000);
            check(r.late <= 9 + 11 || fps == 60, "Coarse timer avoided at " + fps + ": " + r);
            clock.actual = mac;
            run(limiter, clock, fps, 2 * fps, 300_000);
            r = run(limiter, clock, fps, 2000, 300_000);
            check(r.sleeps == 2000 && r.spin < 0.08 && r.late == 0, "Recovered at " + fps + ": " + r);
        }
        windows();
        slowFrames();
        interrupted();
        System.out.println("FrameLimiterTest passed");
    }

    /** Whole milliseconds that end at the next timer tick */
    private static void windows() {
        for (int fps : new int[] {60, 120, 240, 500}) {
            var clock = new Clock(null);
            clock.actual = n -> {
                check(n % MS == 0, "Whole milliseconds: " + n);
                long tick = MS - Math.floorMod(clock.now, MS);
                return n / MS * MS + tick;
            };
            var limiter = new FrameLimiter(fps, clock, MS);
            var r = run(limiter, clock, fps, 5000, 300_000);
            check(Math.abs(r.meanMs - 1000.0 / fps) < 0.02, "Windows pacing at " + fps + ": " + r);
            // A coarse timer must not stop the limiter from sleeping for good
            clock.actual = n -> 15 * MS;
            run(limiter, clock, fps, 5 * fps, 300_000);
            clock.actual = n -> n + 100_000;
            run(limiter, clock, fps, 2 * fps, 300_000);
            r = run(limiter, clock, fps, 1000, 300_000);
            check(r.sleeps == 1000, "Windows recovered at " + fps + ": " + r);
        }
    }

    private static void slowFrames() {
        var clock = new Clock(n -> n + 60_000);
        var limiter = new FrameLimiter(500, clock, 1);
        run(limiter, clock, 500, 100, 300_000);
        var r = run(limiter, clock, 500, 1000, 5 * MS);
        check(r.sleeps == 0 && r.meanMs < 5.001, "No wait when frames take too long: " + r);
        r = run(limiter, clock, 500, 1000, 300_000);
        check(r.meanMs > 1.99, "No catching up after slow frames: " + r);
        // Frames that use nearly the whole period: no pointless retries that delay them
        run(limiter, clock, 500, 1, 1_950_000);
        r = run(limiter, clock, 500, 3000, 1_950_000);
        check(r.sleeps == 0 && r.late == 0, "Short waits only spin: " + r);
    }

    private static void interrupted() {
        var clock = new Clock(n -> 0);
        var limiter = new FrameLimiter(500, clock, 1);
        var r = run(limiter, clock, 500, 1000, 300_000);
        check(Math.abs(r.meanMs - 2) < 0.01 && r.late == 0, "Sleeps that return at once: " + r);
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

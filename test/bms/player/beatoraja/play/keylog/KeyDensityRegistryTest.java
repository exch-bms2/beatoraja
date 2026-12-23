package bms.player.beatoraja.play.keylog;

import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Density;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Kind;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Renda;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Trend;

/**
 * 打鍵密度・推移・連打分布の計算を確かめる。式の値、フレームの区切り方に依らないこと、
 * ModernChic の毎フレームの計算(細かい刻みで再現)と一致することを見る。
 *
 * Checks the density, trend and interval distribution: the formulas, independence from where frames fall,
 * and agreement with ModernChic's per-frame computation (reproduced with fine steps).
 */
public final class KeyDensityRegistryTest {
    private static final long SEC = 1_000_000;

    public static void main(String[] args) {
        instant();
        frameIndependence();
        smoothMatchesSkin();
        correctedMatchesSkin();
        trend();
        renda();
        laneSelectionAndReset();
        System.out.println("KeyDensityRegistryTest passed");
    }

    private static KeyPressLog log(int lanes) {
        var log = new KeyPressLog();
        var sides = new int[lanes];
        var offsets = new int[lanes];
        for (int i = 0; i < lanes; i++) offsets[i] = i;
        log.configure(sides, offsets);
        return log;
    }

    /** 押下列を、frame 間隔の更新で流す / plays presses through updates every frame micros */
    private static void play(KeyDensityRegistry registry, KeyPressLog log, long[][] presses, long until, long frame) {
        int next = 0;
        for (long now = 0; now <= until; now += frame) {
            while (next < presses.length && presses[next][1] <= now) {
                log.recordPress((int) presses[next][0], 0, presses[next][1], KeyPressLog.JUDGE_NONE, 0);
                next++;
            }
            log.drain(0);
            registry.update(log, now);
        }
    }

    private static void instant() {
        var log = log(1);
        var registry = new KeyDensityRegistry();
        Density d = registry.density(Kind.INSTANT, 0, 0, SEC, 2 * SEC);
        play(registry, log, new long[][]{{0, 0}, {0, SEC / 2}}, SEC, SEC / 1000);
        double expected = Math.exp(-1) + Math.exp(-0.5);
        check(close(d.get(), expected, 1e-9), "Instant density decays exponentially, got " + d.get());
        check(close(d.getPeak(), 1 + Math.exp(-0.5), 1e-9), "Peak is the value right after the second press");
        check(close(d.getAfterPress(0), 1 + Math.exp(-0.5), 1e-9) && close(d.getAfterPress(1), 1, 1e-9),
                "Values right after the latest and the previous press");
    }

    private static long[][] pattern() {
        // 2レーン、速さの変わる押下 / two lanes, presses at changing speeds
        var list = new java.util.ArrayList<long[]>();
        long t = 10_000;
        for (int i = 0; i < 120; i++) {
            list.add(new long[]{i % 2, t});
            t += i < 40 ? 125_000 : i < 80 ? 55_000 : 260_000;
        }
        return list.toArray(new long[0][]);
    }

    private static void frameIndependence() {
        double[][] results = new double[3][];
        long[] frames = {1_000, 4_167, 37_000};
        long until = 25 * SEC;
        for (int f = 0; f < frames.length; f++) {
            var log = log(2);
            var registry = new KeyDensityRegistry();
            Density instant = registry.density(Kind.INSTANT, 0, -1, SEC, 2 * SEC);
            Density smooth = registry.density(Kind.SMOOTH, 0, 0, SEC, 2 * SEC);
            Density corrected = registry.density(Kind.CORRECTED, 0, -1, SEC, 2 * SEC);
            Trend trend = registry.trend(corrected, 50, 16_666);
            play(registry, log, pattern(), until - until % frames[f], frames[f]);
            registry.update(log, until);
            results[f] = new double[]{instant.get(), smooth.get(), corrected.get(), instant.getPeak(), trend.getSample(50), trend.getAverage()};
        }
        for (int f = 1; f < frames.length; f++) {
            for (int k = 0; k < results[0].length; k++) {
                check(close(results[f][k], results[0][k], 1e-6), "Frame step " + frames[f] + " changes value " + k
                        + ": " + results[f][k] + " vs " + results[0][k]);
            }
        }
    }

    /** ModernChic の looseDecayer を細かい刻みで回す / runs ModernChic's looseDecayer with fine steps */
    private static void smoothMatchesSkin() {
        var log = log(1);
        var registry = new KeyDensityRegistry();
        Density d = registry.density(Kind.SMOOTH, 0, 0, SEC, 2 * SEC);
        long[][] presses = {{0, 0}, {0, 200_000}, {0, 300_000}, {0, 350_000}, {0, 1_500_000}};
        play(registry, log, presses, 3 * SEC, 1_000);
        double vel = 0, dvel = 0, prev = 0;
        int next = 0;
        long step = 10;
        for (long now = 0; now <= 3 * SEC; now += step) {
            double dt = (now - prev) / 1e6;
            prev = now;
            vel = (1 - dt) * vel + dt * dvel;
            dvel = (1 - dt) * dvel;
            while (next < presses.length && presses[next][1] <= now) {
                dvel += 1;
                if (vel < dvel) vel = dvel;
                next++;
            }
        }
        check(close(d.get(), vel, 2e-3), "Smooth density follows ModernChic's looseDecayer: " + d.get() + " vs " + vel);
    }

    /**
     * ModernChic の delayedDecayer を時間の刻みで回す(1刻み = 1ms、遅れ = 2000刻み)。
     * Runs ModernChic's delayedDecayer in time steps (1 step = 1 ms, delay = 2000 steps).
     */
    private static void correctedMatchesSkin() {
        var log = log(1);
        var registry = new KeyDensityRegistry();
        Density d = registry.density(Kind.CORRECTED, 0, 0, SEC, 2 * SEC);
        long[][] presses = new long[60][];
        for (int i = 0; i < presses.length; i++) presses[i] = new long[]{0, 5_000 + i * (i < 30 ? 100_000L : 180_000L)};
        long until = 12 * SEC;
        play(registry, log, presses, until, 1_000);

        int size = 2000;
        double[] delta = new double[size];
        double vel = 0;
        int dn = 1, start = 1, next = 0;
        boolean flag = false;
        for (long now = 0; now <= until; now += 1_000) {
            // decay を先、increment を後(スキンの1フレームの順) / decay first, then increment, as one skin frame does
            vel = (1 - 0.001) * vel + delta[dn % size];
            delta[dn % size] = 0;
            if (flag && dn - start > size) {
                java.util.Arrays.fill(delta, 1.0 / size);
                flag = false;
            }
            dn++;
            while (next < presses.length && presses[next][1] <= now) {
                if (flag) {
                    if (dn != start) {
                        double share = 1.0 / (dn - start);
                        for (int i = start; i < dn; i++) delta[(i - 1) % size] += share;
                    } else {
                        delta[(start - 1) % size] += 1;
                    }
                } else {
                    flag = true;
                }
                start = dn;
                next++;
            }
        }
        check(close(d.get(), vel, 0.05 * Math.max(1, vel)), "Corrected density follows ModernChic's delayedDecayer: " + d.get() + " vs " + vel);

        // 一定の速さ r なら、遅れの後は r に近づく / at a steady rate r it settles near r after the delay
        var steady = log(1);
        var reg2 = new KeyDensityRegistry();
        Density c = reg2.density(Kind.CORRECTED, 0, 0, SEC, 2 * SEC);
        long[][] even = new long[200][];
        for (int i = 0; i < even.length; i++) even[i] = new long[]{0, i * 100_000L};
        int fed = 0;
        for (long now = 0; now <= 15 * SEC; now += 1_000) {
            while (fed < even.length && even[fed][1] <= now) {
                steady.recordPress(0, 0, even[fed][1], KeyPressLog.JUDGE_NONE, 0);
                fed++;
            }
            steady.drain(0);
            reg2.update(steady, now);
            if (now == 2 * SEC - 1_000) {
                check(c.get() < 1e-9, "Nothing comes through before the delay has passed, got " + c.get());
            }
        }
        check(close(c.get(), 10, 0.2), "A steady 10 presses per second settles near 10, got " + c.get());
    }

    private static void trend() {
        var log = log(1);
        var registry = new KeyDensityRegistry();
        Density d = registry.density(Kind.INSTANT, 0, 0, SEC, 2 * SEC);
        Trend t = registry.trend(d, 5, 10_000);
        registry.update(log, 0); // 最初の記録は 10ms 後 / the first sample is 10 ms later
        log.recordPress(0, 0, 0, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        registry.update(log, 55_000);
        for (int i = 1; i <= 5; i++) {
            double expected = Math.exp(-(i * 10_000) / 1e6);
            check(close(t.getSample(i), expected, 1e-9), "Sample " + i + " is the density at its own time");
        }
        check(close(t.getAverage(), (Math.exp(-0.01) + Math.exp(-0.02) + Math.exp(-0.03) + Math.exp(-0.04) + Math.exp(-0.05)) / 5, 1e-9),
                "Average over the kept samples");
        check(close(t.getMax(), Math.exp(-0.01), 1e-9) && !t.isMaxUpdated(), "Max is kept; a falling sample does not update it");
        log.recordPress(0, 0, 58_000, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        registry.update(log, 60_000);
        check(t.isMaxUpdated() && t.getMax() > 1.5, "A rising sample updates the max");
        registry.update(log, 600 * SEC);
        check(t.getSample(5) < 1e-6 && t.getMax() > 1.5, "A long pause fills the samples without losing the max");
        check(t.getSample(0) == 0 && t.getSample(6) == 0 && t.size() == 5, "Out-of-range samples are 0");
    }

    private static void renda() {
        var log = log(1);
        var registry = new KeyDensityRegistry();
        Renda r = registry.renda(0, 0, 1, 10, 5);
        check(r.size() == 46 && r.getPeak() == 1, "1-10 presses/s at 5 bins each gives 46 bins; the peak starts at 1");
        check(r.binOf(100_000) == 45 && r.binOf(50_000) == 45, "10 presses/s or faster go to the last bin");
        check(r.binOf(1_000_000) == 0 && r.binOf(3_000_000) == 0, "1 press/s or slower go to the first bin");
        check(r.binOf(500_000) == 4, "2 presses/s land where ModernChic puts them");
        log.recordPress(0, 0, 0, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 0, 500_000, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 0, 1_000_000, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 0, 1_100_000, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        registry.update(log, 2 * SEC);
        check(r.getBin(5) == 2 && r.getBin(46) == 1 && r.getPeak() == 2, "The first press has no interval; the rest are counted");
        long sum = 0;
        for (int i = 1; i <= r.size(); i++) sum += r.getBin(i);
        check(sum == 3, "Every interval lands in exactly one bin");
    }

    private static void laneSelectionAndReset() {
        var log = new KeyPressLog();
        log.configure(new int[]{0, 0, 1}, new int[]{0, 1, 1});
        var registry = new KeyDensityRegistry();
        Density all = registry.density(Kind.INSTANT, 0, -1, SEC, 2 * SEC);
        Density one = registry.density(Kind.INSTANT, 0, 1, SEC, 2 * SEC);
        Density other = registry.density(Kind.INSTANT, 1, 1, SEC, 2 * SEC);
        registry.update(log, 0);
        log.recordPress(0, 0, 0, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(1, 1, 0, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(2, 2, 0, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        registry.update(log, 0);
        check(close(all.get(), 2, 1e-9) && close(one.get(), 1, 1e-9) && close(other.get(), 1, 1e-9),
                "Densities count only their own side and lane");

        // 取り込みの遅れた押下は直前の時刻に寄せる / a press taken in late is moved up to the last time
        registry.update(log, SEC);
        log.recordPress(1, 1, SEC / 2, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        registry.update(log, SEC);
        check(close(one.get(), Math.exp(-1) + 1, 1e-9), "Time never runs backwards");

        log.reset();
        registry.update(log, 2 * SEC);
        check(all.get() == 0 && all.getPeak() == 0, "A cleared log starts the densities over");
    }

    private static boolean close(double a, double b, double tolerance) {
        return Math.abs(a - b) <= tolerance;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package bms.player.beatoraja.util;

import java.util.Arrays;
import java.util.concurrent.locks.LockSupport;

import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Window;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3WindowAdapter;

/**
 * Keeps the frame rate at its limit by sleeping, with a short spin for the last part of each wait.
 *
 * libGDX's own limiter sleeps only while the time left exceeds the average of its recent sleeps, and that average
 * only changes when it sleeps. At a high limit one slow sleep therefore makes it spin on a full CPU core, possibly for
 * the rest of the session. Here a single slow sleep does not count, and sleeping is always tried again after a while.
 */
public final class FrameLimiter {

    interface Time {
        long now();
        void sleep(long nanos);
        void pause();
    }

    /** Spin at least this long, since sleeps vary a little */
    static final long SLACK = 50_000;
    /** Shorter sleeps are not worth it */
    static final long MIN_SLEEP = 50_000;
    /** Time without a sleep after which one is tried again */
    static final long RETRY = 1_000_000_000;
    private static final int HISTORY = 9;

    private final Time time;
    private final long period;
    private final long step;
    /** How much longer than requested the last sleeps took */
    private final long[] overshoots = new long[HISTORY];
    private final long[] sorted = new long[HISTORY];
    private int index;
    private long margin;
    private long next;
    private long lastSleep;

    /** @param step sleeps are requested in multiples of this many nanoseconds */
    FrameLimiter(int fps, Time time, long step) {
        this.time = time;
        this.period = 1_000_000_000L / fps;
        this.step = step;
        next = lastSleep = time.now();
        Arrays.fill(overshoots, 300_000);
        updateMargin();
    }

    /**
     * Sets the frame rate limit of the game window; 0 means no limit. -Dbeatoraja.frameLimiter=false selects libGDX's
     * own limiter.
     */
    public static void configure(Lwjgl3ApplicationConfiguration config, int fps) {
        if (fps <= 0 || !Boolean.parseBoolean(System.getProperty("beatoraja.frameLimiter", "true"))) {
            config.setForegroundFPS(fps);
            return;
        }
        config.setForegroundFPS(0);
        config.setWindowListener(new Lwjgl3WindowAdapter() {
            @Override
            public void created(Lwjgl3Window window) {
                boolean windows = System.getProperty("os.name").startsWith("Win");
                if (windows) keepTimerPrecise();
                // Java on Windows sleeps in whole milliseconds
                FrameLimiter limiter = new FrameLimiter(fps, new SystemTime(), windows ? 1_000_000 : 1);
                // Runs at the start of every frame, after the events were polled and before input is published:
                // the same place in the frame as libGDX's limiter
                window.postRunnable(new Runnable() {
                    @Override
                    public void run() {
                        window.postRunnable(this);
                        limiter.await();
                    }
                });
            }
        });
    }

    /** Waits until the next frame is due. */
    void await() {
        long now = time.now();
        long left = next - now;
        if (left >= SLACK + Math.max(step, MIN_SLEEP)) {
            long request = (left - margin) / step * step;
            boolean retry = request < MIN_SLEEP && now - lastSleep >= RETRY;
            if (retry) request = Math.max(left / 2 / step * step, Math.max(step, MIN_SLEEP));
            if (request >= MIN_SLEEP) sleep(now, request, retry);
        }
        while (time.now() - next < 0) time.pause();
        // After a slow frame, continue from now instead of catching up
        now = time.now();
        next += period;
        if (next - now < 0) next = now;
    }

    private void sleep(long start, long request, boolean retry) {
        time.sleep(request);
        lastSleep = time.now();
        long overshoot = lastSleep - start - request;
        // An early return, such as after an interrupt, says nothing about the timer
        if (overshoot < 0) return;
        if (retry && overshoot < margin) {
            Arrays.fill(overshoots, overshoot);
        } else {
            overshoots[index] = overshoot;
            index = (index + 1) % HISTORY;
        }
        updateMargin();
    }

    private void updateMargin() {
        System.arraycopy(overshoots, 0, sorted, 0, HISTORY);
        Arrays.sort(sorted);
        margin = sorted[HISTORY / 2] + SLACK;
    }

    /** Windows uses its precise timer while a thread sleeps for a time that is not a multiple of 10 ms. */
    private static void keepTimerPrecise() {
        Thread timer = new Thread(() -> {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "Frame limiter timer");
        timer.setDaemon(true);
        timer.start();
    }

    private static final class SystemTime implements Time {
        @Override public long now() { return System.nanoTime(); }
        @Override public void sleep(long nanos) { LockSupport.parkNanos(nanos); }
        @Override public void pause() { Thread.yield(); }
    }
}

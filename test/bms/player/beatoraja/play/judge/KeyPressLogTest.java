package bms.player.beatoraja.play.judge;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.keylog.KeyPressLog;

import java.nio.charset.StandardCharsets;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.NORMAL;

/**
 * 打鍵ログの記録、描画スレッドへの受け渡し、判定の対応付けを確かめる。
 *
 * Checks the key press log: recording, the hand-off to the render thread, and tagging presses with judgements.
 */
public final class KeyPressLogTest {
    private static final long OFF = Long.MIN_VALUE;

    public static void main(String[] args) throws Exception {
        ringBuffer();
        releasePairing();
        overflowAndReset();
        concurrentHandOff();
        totals();
        judgedPresses(BMSPlayerRule.Beatoraja_7);
        judgedPresses(BMSPlayerRule.LunaticRave2);
        judgedPresses(BMSPlayerRule.Angolmois);
        autoplayPresses();
        secondaryJudgeHasNoLog();
        System.out.println("KeyPressLogTest passed");
    }

    private static KeyPressLog log(int lanes) {
        var log = new KeyPressLog();
        var players = new int[lanes];
        var offsets = new int[lanes];
        for (int i = 0; i < lanes; i++) offsets[i] = i;
        log.configure(players, offsets);
        return log;
    }

    private static void ringBuffer() {
        var log = log(2);
        check(log.getLatestSlot(0) == -1 && log.getPressTime(0, 0) == OFF, "Empty before any press");
        int presses = KeyPressLog.SLOTS + 4;
        for (int i = 0; i < presses; i++) log.recordPress(0, 3, 1_000L * i, i % 3 == 0 ? 0 : KeyPressLog.JUDGE_NONE, 0);
        check(log.getPressCount(0) == 0, "Nothing is visible before the render thread drains");
        check(log.drain(5_000_000) == presses, "Drain applies every pending press");
        check(log.getPressCount(0) == presses && log.getTotalPressCount() == presses && log.getPressCount(1) == 0,
                "Press counts per lane and in total");
        check(log.getLatestSlot(0) == (presses - 1) % KeyPressLog.SLOTS, "Latest slot follows the press count");
        for (int slot = 0; slot < KeyPressLog.SLOTS; slot++) {
            int press = slot < presses % KeyPressLog.SLOTS ? KeyPressLog.SLOTS + slot : slot;
            check(log.getPressTime(0, slot) == 5_000_000 + 1_000L * press, "Slot " + slot + " holds press " + press + " on the timer clock");
            check(log.getJudge(0, slot) == (press % 3 == 0 ? 0 : KeyPressLog.JUDGE_NONE), "Slot " + slot + " keeps its judgement");
        }
        check(log.getLastInterval(0) == 1_000, "Interval between the last two presses");
        check(log.getLastInterval(1) == OFF, "No interval before two presses");
        check(log.getPressTime(5, 0) == OFF && log.getPressTime(0, KeyPressLog.SLOTS) == OFF, "Out-of-range reads are empty");
        log.recordPress(9, 0, 0, 0, 0);
        check(log.drain(0) == 0, "Presses on unknown lanes are ignored");
    }

    private static void releasePairing() {
        var log = log(1);
        log.recordPress(0, 1, 100, KeyPressLog.JUDGE_NONE, 0);
        log.recordRelease(0, 2, 150); // 別のキーを離しても押下は続く / releasing another key keeps the press held
        log.drain(0);
        check(log.getReleaseTime(0, 0) == OFF, "A different key's release does not end the press");
        log.recordRelease(0, 1, 200);
        log.drain(0);
        check(log.getReleaseTime(0, 0) == 200, "The pressing key's release ends the press");
        log.recordRelease(0, 1, 300);
        log.drain(0);
        check(log.getReleaseTime(0, 0) == 200, "A second release changes nothing");
    }

    private static void overflowAndReset() {
        var log = log(1);
        for (int i = 0; i < 1100; i++) log.recordPress(0, 0, i, KeyPressLog.JUDGE_NONE, 0);
        check(log.getDroppedEvents() == 1100 - 1024, "Presses beyond the queue capacity are counted as dropped");
        check(log.drain(0) == 1024 && log.getPressCount(0) == 1024, "The queued presses survive the overflow");
        log.recordPress(0, 0, 5, KeyPressLog.JUDGE_NONE, 0);
        log.reset();
        check(log.drain(0) == 0 && log.getPressCount(0) == 0 && log.getDroppedEvents() == 0
                && log.getLatestSlot(0) == -1, "Reset discards pending presses and clears the log");
    }

    private static void concurrentHandOff() throws Exception {
        var log = log(4);
        final int total = 200_000;
        var writer = new Thread(() -> {
            for (int i = 0; i < total; i++) {
                log.recordPress(i % 4, i % 4, i, i % 6, i);
                if ((i & 255) == 0) Thread.yield();
            }
        });
        writer.start();
        long[] lastTime = {OFF, OFF, OFF, OFF};
        while (writer.isAlive() || log.getTotalPressCount() + log.getDroppedEvents() < total) {
            log.drain(0);
            for (int lane = 0; lane < 4; lane++) {
                int slot = log.getLatestSlot(lane);
                if (slot < 0) continue;
                long time = log.getPressTime(lane, slot);
                check(time % 4 == lane && time >= lastTime[lane], "Lane " + lane + " sees its own presses in order");
                check(log.getJudge(lane, slot) == time % 6 && log.getFastMicro(lane, slot) == time,
                        "Each press arrives whole across threads");
                lastTime[lane] = time;
            }
        }
        writer.join();
        check(log.getTotalPressCount() + log.getDroppedEvents() == total, "Every press is applied or counted as dropped");
    }

    private static void totals() {
        var log = log(2);
        long change = log.getChangeCount();
        log.recordPress(0, 0, 1_000, KeyPressLog.JUDGE_NONE, 0);   // 空打ち / empty
        log.recordPress(0, 0, 3_000, 0, 2_000);                    // PG
        log.recordPress(0, 0, 3_500, 1, 4_000);                    // GR FAST
        log.recordPress(0, 0, 9_000, 3, -1_000);                   // BD SLOW
        log.recordPress(0, 0, 9_200, 2, 0);                        // GD, ずれ0はSLOW / zero offset is SLOW
        log.recordPress(1, 1, 9_100, 5, 1);                        // 空POOR FAST / empty POOR FAST
        check(log.getChangeCount() == change, "Recording alone does not change the visible state");
        log.drain(0);
        check(log.getChangeCount() != change, "A drain that applies presses moves the change number");
        long afterDrain = log.getChangeCount();
        log.drain(0);
        check(log.getChangeCount() == afterDrain, "An empty drain keeps the change number");

        check(log.getCount(0, KeyPressLog.COUNT_PRESS) == 5 && log.getCount(0, KeyPressLog.COUNT_EMPTY) == 1, "Presses and empty presses");
        check(log.getCount(0, KeyPressLog.COUNT_JUDGE) == 1 && log.getCount(0, KeyPressLog.COUNT_JUDGE + 1) == 1
                && log.getCount(0, KeyPressLog.COUNT_JUDGE + 2) == 1 && log.getCount(0, KeyPressLog.COUNT_JUDGE + 3) == 1,
                "Judgement counts per lane");
        check(log.getCount(0, KeyPressLog.COUNT_FAST) == 1 && log.getCount(0, KeyPressLog.COUNT_SLOW) == 2,
                "FAST/SLOW leave out PG and count a zero offset as SLOW");
        check(log.getCount(1, KeyPressLog.COUNT_JUDGE + 5) == 1 && log.getCount(1, KeyPressLog.COUNT_FAST) == 1,
                "Empty POOR counts with its FAST/SLOW");
        check(log.getCount(0, KeyPressLog.COUNT_KINDS) == 0 && log.getCount(7, 0) == 0, "Unknown kinds and lanes count 0");

        check(log.getSlotInterval(0, 0) == Long.MIN_VALUE && log.getSlotInterval(0, 1) == 2_000
                && log.getSlotInterval(0, 2) == 500 && log.getSlotInterval(0, 4) == 200, "Each slot keeps its interval");

        check(log.countPressesAfter(8_999) == 3, "Presses after a time count every lane");
        check(log.countPressesAfter(9_200) == 0 && log.countPressesAfter(0) == 6, "Window edges");

        // 後から付く判定は空打ちの数を判定の数へ移す / a deferred judgement moves the press from empty to judged
        log.recordPress(1, 1, 9_500, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
        check(log.getCount(1, KeyPressLog.COUNT_EMPTY) == 1, "Pressed without a judgement yet");
        log.recordDeferredJudge(1, 1, -3_000);
        log.recordDeferredJudge(1, 2, 3_000); // 既に判定のある押下は変えない / a judged press keeps its judgement
        log.drain(0);
        check(log.getCount(1, KeyPressLog.COUNT_EMPTY) == 0 && log.getCount(1, KeyPressLog.COUNT_JUDGE + 1) == 1
                && log.getCount(1, KeyPressLog.COUNT_JUDGE + 2) == 0 && log.getCount(1, KeyPressLog.COUNT_SLOW) == 1,
                "A deferred judgement updates the counts once");

        long beforeReset = log.getChangeCount();
        log.reset();
        check(log.getChangeCount() != beforeReset && log.getCount(0, KeyPressLog.COUNT_PRESS) == 0
                && log.countPressesAfter(Long.MIN_VALUE + 1) == 0, "Reset clears the totals and moves the change number");

        var many = log(1);
        for (int i = 0; i < KeyPressLog.HISTORY + 100; i++) {
            many.recordPress(0, 0, i, KeyPressLog.JUDGE_NONE, 0);
            if (i % 500 == 0) many.drain(0);
        }
        many.drain(0);
        check(many.getTotalPressCount() == KeyPressLog.HISTORY + 100, "Every press arrives when drained in time");
        check(many.countPressesAfter(-1) == KeyPressLog.HISTORY, "The window counts at most what the history holds");
        check(many.countPressesAfter(KeyPressLog.HISTORY + 89) == 10, "The newest presses survive the history wrapping");
    }

    private static BMSModel chart() {
        return new BMSDecoder().decode(("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 tap.wav\n#00119:01\n#00219:01\n")
                .getBytes(StandardCharsets.UTF_8), "keylog.bme", false, new int[0]);
    }

    private static KeyboardJudgeCompatibilityTest.Fixture fixture(BMSPlayerRule rule) throws Exception {
        var model = chart();
        var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true, rule,
                BMSPlayerRule.ChartParameters.fromBms(model), NORMAL);
        new BMSPlayer.PlayerProperty(null, f.judge, f.gauge, null); // 本番と同じく判定へ打鍵ログを渡す / hands the log to the judge as BMSPlayer does
        f.judge.init(model, f.resource);
        return f;
    }

    private static void judgedPresses(BMSPlayerRule rule) throws Exception {
        var f = fixture(rule);
        var log = f.judge.getKeyPressLog();
        check(log != null && log.getLaneCount() > 0, "The displayed judge gets a configured log: " + rule);
        final int key = 6;
        final int lane = f.judge.keyassign[key];
        check(log.findLane(0, 7) == lane, "Lanes are found by player side and skin offset: " + rule);

        f.input.setKeyState(key, true, 1_000_000); f.judge.update(1_000_001);
        f.input.setKeyState(key, false, 1_050_000); f.judge.update(1_050_001);
        f.input.setKeyState(key, true, 2_003_000); f.judge.update(2_003_001);
        f.input.setKeyState(key, false, 2_060_000); f.judge.update(2_060_001);
        log.drain(10_000_000);

        check(log.getPressCount(lane) == 2, "Both presses are logged: " + rule);
        check(log.getPressTime(lane, 0) == 11_000_000 && log.getReleaseTime(lane, 0) == 11_050_000,
                "Times are the input event times on the timer clock: " + rule);
        check(log.getJudge(lane, 0) == KeyPressLog.JUDGE_NONE,
                "An empty press has no judgement, not the previous one: " + rule);
        check(log.getJudge(lane, 1) >= 0 && log.getJudge(lane, 1) <= 2,
                "A press that hits a note carries that judgement: " + rule + " got " + log.getJudge(lane, 1));
        check(log.getFastMicro(lane, 1) == -3_000 || rule == BMSPlayerRule.LunaticRave2 || rule == BMSPlayerRule.Angolmois,
                "The judgement keeps its timing offset: " + rule);
        check(log.getPressTime(lane, 1) == 12_003_000 && log.getReleaseTime(lane, 1) == 12_060_000,
                "Second press times: " + rule);
    }

    private static void autoplayPresses() throws Exception {
        var model = chart();
        var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true, BMSPlayerRule.Beatoraja_7,
                BMSPlayerRule.ChartParameters.fromBms(model), NORMAL);
        KeyboardQueueTestSupportAccess.setMode(f.resource, BMSPlayerMode.AUTOPLAY);
        new BMSPlayer.PlayerProperty(null, f.judge, f.gauge, null);
        f.judge.init(model, f.resource);
        var log = f.judge.getKeyPressLog();
        final int lane = f.judge.keyassign[6];
        for (long t = 0; t <= 4_500_000; t += 16_000) f.judge.update(t);
        log.drain(0);
        check(log.getPressCount(lane) == 2, "Autoplay presses are logged without key events, got " + log.getPressCount(lane));
        check(log.getJudge(lane, 0) == 0 && log.getJudge(lane, 1) == 0, "Autoplay presses carry their PGREAT");
    }

    private static void secondaryJudgeHasNoLog() throws Exception {
        var f = fixture(BMSPlayerRule.Beatoraja_7);
        var headless = new JudgeManager(f.player, f.gauge, BMSPlayerRule.Beatoraja_7, null);
        headless.setKeyPressLog(new KeyPressLog());
        check(headless.getKeyPressLog() == null, "A secondary judge never records into a log");
    }

    /** PlayerResource の再生モードをテスト用に差し替える / Swaps the play mode on a test resource */
    private static final class KeyboardQueueTestSupportAccess {
        static void setMode(PlayerResource resource, BMSPlayerMode mode) throws Exception {
            bms.player.beatoraja.input.KeyboardQueueTestSupport.set(resource, PlayerResource.class, "mode", mode);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

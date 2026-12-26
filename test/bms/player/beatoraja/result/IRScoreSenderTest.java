package bms.player.beatoraja.result;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.song.SongData;

/** No server: the skin's send status follows this result's score on the primary IR only. */
public final class IRScoreSenderTest {

    /** What one IR answers: null accepts, a text rejects with that reason. */
    private static final class FakeIR extends TestIRConnectionBase {
        String rejection;
        boolean broken;
        int sent;

        @Override public IRResponse<Object> sendPlayData(IRChartData chart, IRScoreData score) {
            sent++;
            if (broken) throw new IllegalStateException("broken plugin");
            String reason = rejection;
            return new IRResponse<>() {
                public boolean isSucceeded() { return reason == null; }
                public String getMessage() { return reason; }
                public Object getData() { return null; }
            };
        }
    }

    /** One result screen after another on the same sender. */
    private static final class Screen {
        TimerManager timer = new TimerManager();
        IRScoreSender sender = new IRScoreSender(timer);
        final List<String> notices = new CopyOnWriteArrayList<>();
        int rankings;

        void result(FakeIR... irs) throws Exception {
            for (int id : new int[] {TIMER_IR_CONNECT_BEGIN, TIMER_IR_CONNECT_SUCCESS, TIMER_IR_CONNECT_FAIL}) timer.setTimerOff(id);
            notices.clear();
            rankings = 0;
            var song = new SongData();
            song.setTitle("fixture");
            for (int i = 0; i < irs.length; i++) {
                if (irs[i] != null) sender.add(IRScoreSender.Submission.ofChart("IR" + i, irs[i], new IRChartData(song), new ScoreData()));
            }
            var finished = new CountDownLatch(1);
            sender.start(() -> 5, () -> {
                rankings++;
                return new IRResponse<>() {
                    public boolean isSucceeded() { return true; }
                    public String getMessage() { return ""; }
                    public IRScoreData[] getData() { return new IRScoreData[0]; }
                };
            }, scores -> { }, notices::add, finished::countDown);
            check(finished.await(10, TimeUnit.SECONDS), "Sending finishes");
        }

        void shows(Boolean success, String message) {
            var state = new ArrayList<Boolean>();
            for (int id : new int[] {TIMER_IR_CONNECT_BEGIN, TIMER_IR_CONNECT_SUCCESS, TIMER_IR_CONNECT_FAIL}) state.add(timer.isTimerOn(id));
            check(state.equals(success == null ? List.of(false, false, false) : List.of(true, success, !success)), message + ": " + state);
        }
    }

    public static void main(String[] args) throws Exception {
        var primary = new FakeIR();
        var other = new FakeIR();

        var screen = new Screen();
        screen.result(primary, other);
        screen.shows(true, "Both accepted");
        check(screen.notices.isEmpty() && screen.rankings == 1, "Nothing to report");

        other.rejection = "not\n  supported " + "x".repeat(200);
        screen.result(primary, other);
        screen.shows(true, "Another IR's failure is not the primary's");
        check(screen.notices.size() == 1 && screen.notices.get(0).startsWith("IRスコア送信失敗 (IR1) : not supported x")
                && screen.notices.get(0).length() < 120, "The other IR is named, with a short reason: " + screen.notices);

        // The rejected score stays queued. Its next failure must not make the new score look rejected.
        screen.result(primary);
        screen.shows(true, "A failed resend is not this result's failure");
        check(other.sent == 3 && screen.notices.size() == 1, "The resend is reported: " + screen.notices);

        screen.result();
        screen.shows(null, "Only a resend: this result sent nothing");
        other.rejection = null;
        screen.result();
        check(screen.notices.isEmpty() && other.sent == 5, "The resend succeeds at last");
        screen.result();
        check(other.sent == 5 && screen.rankings == 0, "Nothing is left to send");

        screen = new Screen();
        primary.rejection = "rejected";
        screen.result(primary, other);
        screen.shows(false, "The primary's failure is shown");
        check(screen.notices.isEmpty(), "Not reported twice");

        screen = new Screen();
        screen.result(null, other);
        screen.shows(true, "The first IR that takes this score stands in for the primary");

        screen = new Screen();
        primary.rejection = null;
        primary.broken = true;
        screen.result(primary);
        screen.shows(false, "An exception is a failure");

        System.out.println("IRScoreSenderTest passed (primary IR status, other IRs, resends, exceptions)");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

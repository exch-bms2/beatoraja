package bms.player.beatoraja.ir;

import bms.player.beatoraja.IRConfig;
import com.badlogic.gdx.utils.Json;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class IRReviewSyncTest {
    public static void main(String[] args) throws Exception {
        var json = IsolatedIRConnection.createJson();
        var primary = json.fromJson(IRConfig.class, "{irname:primary}");
        var secondary = new IRConfig();
        secondary.setIrname("secondary");
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new LinkedBlockingQueue<IRReview>();
        Thread caller = Thread.currentThread();
        String a = "a".repeat(64);
        String b = "b".repeat(64);
        var connection = new TestIRConnectionBase() {
            @Override public IRResponse<Object> setReview(IRReview review) {
                check(Thread.currentThread() != caller, "Review never runs on the game thread");
                calls.add(review);
                if (entered.getCount() != 0) {
                    entered.countDown();
                    try {
                        check(release.await(5, TimeUnit.SECONDS), "Fixture release timed out");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return IRSubmissionResponse.unknown("fixture timeout");
                }
                return new SimpleIRResponse<>(true, "", null);
            }
        };
        var secondaryCalls = new LinkedBlockingQueue<IRReview>();
        var other = new IRStatus(secondary, new TestIRConnectionBase() {
            @Override public IRResponse<Object> setReview(IRReview review) {
                check(secondary.isSyncReviewLevel(), "Never upload to an IR that did not opt in");
                secondaryCalls.add(review);
                return new SimpleIRResponse<>(true, "", null);
            }
        }, null);
        var right = new IRStatus(primary, connection, null);
        check(!primary.isSyncReviewLevel() && IRReviewSync.forEnabled(new IRStatus[]{right, other}) == null,
                "Older configurations default to opt-out");
        primary.setSyncReviewLevel(true);
        check(new Json().fromJson(IRConfig.class, json.toJson(primary)).isSyncReviewLevel(), "Opt-in is persisted");
        check(IRReviewSync.forEnabled(new IRStatus[]{other}) == null, "Only IRs that opted in synchronize");
        var sync = IRReviewSync.forEnabled(new IRStatus[]{other, right});
        try (sync) {
            sync.offerLevel(a.toUpperCase(java.util.Locale.ROOT), 1.0, 0);
            check(entered.await(5, TimeUnit.SECONDS), "First review entered the sender");
            check(take(calls).equals(new IRReview(a, 1.0, null, null, 0)), "Only level and score mode are sent");
            sync.offerLevel(a, 2.0, 0);
            sync.offerLevel(b, 4.5, 0);
            sync.offerLevel(a, 6.0, 2);
            sync.offerLevel(a, 0.0, 0);
            check(calls.isEmpty(), "No parallel review request");
            release.countDown();
            check(take(calls).equals(new IRReview(a, 0.0, null, null, 0)), "Only the latest pending value per score mode is sent");
            check(take(calls).equals(new IRReview(b, 4.5, null, null, 0)), "Other pending charts are retained");
            check(take(calls).equals(new IRReview(a, 6.0, null, null, 2)), "Other modes of the same chart are retained");
        }
        sync.offerLevel(a, 10, 0);
        check(calls.isEmpty(), "Closed synchronizer cannot accept edits");
        severalIRs(other, secondary, secondaryCalls, primary, a);
        System.out.println("IRReviewSyncTest passed (opt-in, every enabled IR, async ordering, latest pending value, no retry)");
    }

    /** A stuck or unsupported IR does not keep the level from the others. */
    private static void severalIRs(IRStatus working, IRConfig workingConfig, LinkedBlockingQueue<IRReview> received,
            IRConfig stuckConfig, String sha256) throws Exception {
        workingConfig.setSyncReviewLevel(true);
        var release = new CountDownLatch(1);
        var stuck = new IRStatus(stuckConfig, new TestIRConnectionBase() {
            @Override public IRResponse<Object> setReview(IRReview review) {
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                return IRReview.UNSUPPORTED;
            }
        }, null);
        try (var sync = IRReviewSync.forEnabled(new IRStatus[]{stuck, working})) {
            sync.offerLevel(sha256, 3.0, 0);
            check(take(received).level() == 3.0, "The other IR receives the level at once");
            release.countDown();
            sync.offerLevel(sha256, 4.0, 0);
            check(take(received).level() == 4.0, "An unsupported IR does not stop the others");
        } finally { release.countDown(); }
    }

    private static IRReview take(LinkedBlockingQueue<IRReview> calls) throws InterruptedException {
        IRReview review = calls.poll(5, TimeUnit.SECONDS);
        check(review != null, "Expected an IR review request");
        return review;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

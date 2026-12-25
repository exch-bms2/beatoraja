package bms.player.beatoraja.ir;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Logger;

/** Best-effort upload of locally committed review levels to every IR that opted in. Never replays a request. */
public final class IRReviewSync implements AutoCloseable {
    private static final int MAX_PENDING = 128;
    private final List<Sender> senders;

    private IRReviewSync(List<Sender> senders) {
        this.senders = senders;
    }

    /** @return null if no logged-in IR synchronizes review levels */
    public static IRReviewSync forEnabled(IRStatus[] loggedIn) {
        List<Sender> senders = Arrays.stream(loggedIn).filter(status -> status.config.isSyncReviewLevel())
                .map(status -> new Sender(status.config.getIrname(), status.connection)).toList();
        return senders.isEmpty() ? null : new IRReviewSync(senders);
    }

    public void offerLevel(String sha256, double level, int lnmode) {
        senders.forEach(sender -> sender.offerLevel(sha256, level, lnmode));
    }

    @Override
    public void close() {
        senders.forEach(Sender::close);
    }

    /** Serial queue of one IR. A slow, failing or unsupported IR does not affect the others. */
    private static final class Sender {
        private final String irname;
        private final IRConnection connection;
        private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "ir-review-sync");
            thread.setDaemon(true);
            return thread;
        });
        private record ScoreKey(String sha256, int lnmode) {}

        private final LinkedHashMap<ScoreKey, IRReview> pending = new LinkedHashMap<>();
        private boolean draining, closed, unsupported;

        Sender(String irname, IRConnection connection) {
            this.irname = irname;
            this.connection = connection;
        }

        synchronized void offerLevel(String sha256, double level, int lnmode) {
            if (closed || unsupported) return;
            IRReview update;
            try {
                update = new IRReview(sha256, level, null, null, lnmode);
            } catch (IllegalArgumentException invalid) {
                Logger.getGlobal().warning("IR review level not queued: " + invalid.getMessage());
                return;
            }
            var key = new ScoreKey(update.sha256(), lnmode);
            if (pending.size() >= MAX_PENDING && !pending.containsKey(key)) {
                Logger.getGlobal().warning("IR review queue is full - " + irname + "; review remains saved locally");
                return;
            }
            pending.put(key, update);
            if (!draining) {
                draining = true;
                executor.execute(this::drain);
            }
        }

        private void drain() {
            while (true) {
                IRReview update;
                synchronized (this) {
                    if (closed || pending.isEmpty()) {
                        draining = false;
                        return;
                    }
                    var next = pending.values().iterator();
                    update = next.next();
                    next.remove();
                }
                try {
                    IRResponse<Object> response = connection.setReview(update);
                    if (response == IRReview.UNSUPPORTED) {
                        synchronized (this) {
                            unsupported = true;
                            pending.clear();
                            draining = false;
                        }
                        Logger.getGlobal().info(irname + " does not support review updates; reviews remain local");
                        return;
                    }
                    if (response == null || !response.isSucceeded()) {
                        String reason = IRSubmissionResponse.isOutcomeUnknown(response)
                                ? "result unknown; not retrying" : "request failed";
                        Logger.getGlobal().warning("IR review sync - " + irname + ": " + reason + "; review remains saved locally");
                    }
                } catch (RuntimeException | LinkageError failure) {
                    Logger.getGlobal().warning("IR review sync failed - " + irname + "; review remains saved locally: "
                            + failure.getClass().getSimpleName());
                }
            }
        }

        synchronized void close() {
            closed = true;
            pending.clear();
            executor.shutdownNow();
        }
    }
}

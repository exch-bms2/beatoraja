package bms.player.beatoraja.ir;

import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.MainController.IRStatus;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import java.util.*;
import java.util.concurrent.*;

/** Primary-only, account-scoped reaction requests; never replays an uncertain write. */
public final class IRFavoriteSync implements AutoCloseable {
    private record Target(String sha256, int lnmode) { }
    private record Operation(Target target, int flag) { }
    private record Cached(IRReviewState state, long fetched) { }
    private static final class Pending {
        IRFavoriteUpdate update;
        final List<CompletableFuture<IRResponse<IRReviewState>>> listeners = new ArrayList<>();
    }
    private final IRConnection connection;
    private final SongDatabaseAccessor database;
    private final String account;
    private final long spacingMillis;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ir-favorite-sync"); thread.setDaemon(true); return thread;
    });
    private final LinkedHashMap<Operation, Pending> pending = new LinkedHashMap<>();
    private final Map<Target, Cached> cache = new HashMap<>();
    private boolean draining, closed;
    private long lastRequest;

    public static IRFavoriteSync forPrimary(IRConfig[] configured, IRStatus[] loggedIn, SongDatabaseAccessor database) {
        if (configured == null || configured.length == 0 || configured[0] == null || !configured[0].isSyncFavorite()) return null;
        for (var status : loggedIn) {
            if (status.config == configured[0] && status.player != null) {
                String endpoint = status.connection.getPlayerURL(status.player);
                String account = status.config.getIrname() + "|" + (endpoint != null ? endpoint : status.player.id);
                return new IRFavoriteSync(status.connection, database, account, 1000);
            }
        }
        return null;
    }

    IRFavoriteSync(IRConnection connection, SongDatabaseAccessor database, String account, long spacingMillis) {
        this.connection = connection; this.database = database; this.account = account; this.spacingMillis = spacingMillis;
    }

    public synchronized CompletableFuture<IRResponse<IRReviewState>> query(String sha256, int lnmode, boolean force) {
        Target target = new Target(IRReview.validateChart(sha256, lnmode), lnmode);
        Cached cached = cache.get(target);
        if (!closed && !force && cached != null && System.nanoTime() - cached.fetched < TimeUnit.SECONDS.toNanos(60))
            return CompletableFuture.completedFuture(new SimpleIRResponse<>(true, "", cached.state));
        return enqueue(target, null);
    }

    public synchronized CompletableFuture<IRResponse<IRReviewState>> update(String sha256, int lnmode, IRFavoriteUpdate update) {
        Objects.requireNonNull(update);
        Target target = new Target(IRReview.validateChart(sha256, lnmode), lnmode);
        if (!cache.containsKey(target)) return CompletableFuture.completedFuture(failure("Fetch the played chart review before updating"));
        return enqueue(target, update);
    }

    private synchronized CompletableFuture<IRResponse<IRReviewState>> enqueue(Target target, IRFavoriteUpdate update) {
        var future = new CompletableFuture<IRResponse<IRReviewState>>();
        var key = new Operation(target, update != null ? update.flag() : 0);
        if (closed || (pending.size() >= 128 && !pending.containsKey(key))) {
            future.complete(failure(closed ? "Review sync closed" : "Review queue is full")); return future;
        }
        var request = pending.computeIfAbsent(key, ignored -> new Pending());
        request.update = update; request.listeners.add(future);
        if (!draining) { draining = true; executor.execute(this::drain); }
        return future;
    }

    private void pace() throws InterruptedException {
        long wait = spacingMillis - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - lastRequest);
        if (wait > 0) Thread.sleep(wait);
        lastRequest = System.nanoTime();
    }

    private void drain() {
        while (true) {
            Operation operation; Pending request;
            synchronized (this) {
                if (closed || pending.isEmpty()) { draining = false; return; }
                var next = pending.entrySet().iterator(); var entry = next.next();
                operation = entry.getKey(); request = entry.getValue(); next.remove();
            }
            var target = operation.target;
            IRResponse<IRReviewState> response;
            try {
                pace();
                if (request.update == null) response = connection.getReview(target.sha256, target.lnmode);
                else {
                    var result = connection.setReview(new IRReview(target.sha256, null, null, request.update, target.lnmode));
                    if (result != null && result.isSucceeded()) {
                        if (result.getData() instanceof IRReviewState state) response = new SimpleIRResponse<>(true, "", state);
                        else { pace(); response = connection.getReview(target.sha256, target.lnmode); }
                    } else response = failure(result != null ? result.getMessage() : "Missing review response");
                }
                IRReviewState state = response != null ? response.getData() : null;
                if (response == null || !response.isSucceeded() || state == null
                        || !state.sha256().equals(target.sha256) || state.lnmode() != target.lnmode
                        || (request.update != null && ((state.favorite() & request.update.flag()) != 0) != request.update.selected())) {
                    response = failure(response != null && !response.getMessage().isBlank() ? response.getMessage() : "Invalid review response");
                    synchronized (this) { cache.remove(target); }
                } else {
                    synchronized (this) { if (!closed) cache.put(target, new Cached(state, System.nanoTime())); }
                    if (database != null) database.setIRReview(account, state);
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt(); response = failure("Review sync interrupted");
            } catch (RuntimeException | LinkageError error) {
                synchronized (this) { cache.remove(target); }
                response = failure("Review request failed: " + error.getClass().getSimpleName());
            }
            for (var listener : request.listeners) listener.complete(response);
        }
    }

    public IRReviewState cached(String sha256, int lnmode) {
        return database != null ? database.getIRReview(account, IRReview.validateChart(sha256, lnmode), lnmode) : null;
    }

    private static IRResponse<IRReviewState> failure(String message) { return new SimpleIRResponse<>(false, message, null); }

    @Override public synchronized void close() {
        closed = true;
        for (var request : pending.values()) for (var listener : request.listeners) listener.complete(failure("Review sync closed"));
        pending.clear(); cache.clear(); executor.shutdownNow();
    }
}

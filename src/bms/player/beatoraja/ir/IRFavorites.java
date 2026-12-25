package bms.player.beatoraja.ir;

import bms.player.beatoraja.song.SongDatabaseAccessor;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

/**
 * The player's reactions to a chart on every IR that opted in. Each IR keeps its own state, which may differ:
 * the player may have reacted on the web, or an IR may have been unavailable for an earlier change.
 */
public final class IRFavorites implements AutoCloseable {
    /** How long the other IRs may still take once one has answered, so that a stuck IR does not block the panel. */
    private static final long GRACE_MILLIS = 5000;

    private final Map<String, IRFavoriteSync> irs;
    private final long graceMillis;

    /**
     * What is known about one chart. An IR that does not support reactions is in neither map.
     *
     * @param confirmed the state each IR reported, by IR name
     * @param failures  why the state of an IR is unknown, by IR name
     */
    public record State(String sha256, int lnmode, Map<String, IRReviewState> confirmed, Map<String, String> failures) {
        /** Flags selected on every IR whose state is known. */
        public int selectedEverywhere() { return combine((a, b) -> a & b); }

        /** Flags selected on at least one of them. */
        public int selectedAnywhere() { return combine((a, b) -> a | b); }

        private int combine(BinaryOperator<Integer> operator) {
            return confirmed.values().stream().map(IRReviewState::favorite).reduce(operator).orElse(0);
        }
    }

    /** @return null if no logged-in IR synchronizes reactions */
    public static IRFavorites forEnabled(IRStatus[] loggedIn, SongDatabaseAccessor database) {
        var irs = new LinkedHashMap<String, IRFavoriteSync>();
        for (var status : loggedIn) {
            if (!status.config.isSyncFavorite() || status.player == null) continue;
            String endpoint = status.connection.getPlayerURL(status.player);
            String account = status.config.getIrname() + "|" + (endpoint != null ? endpoint : status.player.id);
            irs.put(status.config.getIrname(), new IRFavoriteSync(status.connection, database, account, 1000));
        }
        return irs.isEmpty() ? null : new IRFavorites(irs, GRACE_MILLIS);
    }

    IRFavorites(Map<String, IRFavoriteSync> irs, long graceMillis) {
        this.irs = new LinkedHashMap<>(irs); this.graceMillis = graceMillis;
    }

    /** Never waits: the states stored by earlier sessions, not confirmed ones. */
    public State cached(String sha256, int lnmode) {
        var stored = new LinkedHashMap<String, IRReviewState>();
        irs.forEach((name, sync) -> {
            var state = sync.cached(sha256, lnmode);
            if (state != null) stored.put(name, state);
        });
        return new State(sha256, lnmode, stored, Map.of());
    }

    public CompletableFuture<State> query(String sha256, int lnmode, boolean force) {
        var requests = new LinkedHashMap<String, CompletableFuture<IRResponse<IRReviewState>>>();
        irs.forEach((name, sync) -> requests.put(name, sync.query(sha256, lnmode, force)));
        return collect(new State(sha256, lnmode, Map.of(), Map.of()), requests);
    }

    /** Asks only the IRs known to differ; one whose state is unknown must be looked up first. */
    public CompletableFuture<State> update(State current, IRFavoriteUpdate update) {
        var requests = new LinkedHashMap<String, CompletableFuture<IRResponse<IRReviewState>>>();
        current.confirmed.forEach((name, state) -> {
            if (((state.favorite() & update.flag()) != 0) != update.selected())
                requests.put(name, irs.get(name).update(current.sha256, current.lnmode, update));
        });
        return collect(current, requests);
    }

    private record Outcome(IRReviewState state, String failure) {
        static final Outcome UNSUPPORTED = new Outcome(null, null);

        static Outcome of(IRResponse<IRReviewState> response, Throwable error) {
            if (response == IRReviewState.UNSUPPORTED) return UNSUPPORTED;
            if (error == null && response != null && response.isSucceeded() && response.getData() != null)
                return new Outcome(response.getData(), null);
            return new Outcome(null, response != null && response.getMessage() != null ? response.getMessage() : "Request failed");
        }
    }

    /** Applies the answers to the current state; IRs that were not asked keep theirs. */
    private CompletableFuture<State> collect(State current, Map<String, CompletableFuture<IRResponse<IRReviewState>>> requests) {
        // Separate futures: giving up on one here does not touch the request itself.
        Map<String, CompletableFuture<Outcome>> outcomes = requests.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey, request -> request.getValue().handle(Outcome::of), (a, b) -> a, LinkedHashMap::new));
        for (var outcome : outcomes.values()) outcome.thenAccept(result -> {
            if (result.state != null) outcomes.values().forEach(other ->
                    other.completeOnTimeout(new Outcome(null, "No answer yet"), graceMillis, TimeUnit.MILLISECONDS));
        });
        return CompletableFuture.allOf(outcomes.values().toArray(CompletableFuture[]::new)).thenApply(done -> {
            var confirmed = new LinkedHashMap<String, IRReviewState>();
            var failures = new LinkedHashMap<String, String>();
            for (String name : irs.keySet()) {
                var outcome = outcomes.containsKey(name) ? outcomes.get(name).join()
                        : new Outcome(current.confirmed.get(name), current.failures.get(name));
                if (outcome.state != null) confirmed.put(name, outcome.state);
                else if (outcome.failure != null) failures.put(name, outcome.failure);
            }
            return new State(current.sha256, current.lnmode, confirmed, failures);
        });
    }

    @Override public void close() { irs.values().forEach(IRFavoriteSync::close); }
}

package bms.player.beatoraja.ir;

/**
 * Failed submission that says how far it got. The legacy IRResponse ABI remains unchanged.
 * An unknown outcome may have been delivered, so callers must not automatically retry it:
 * even an IR JAR's negative response may represent an HTTP timeout after commit.
 * An unreachable IR was never given the submission, so it can be sent again later.
 */
public final class IRSubmissionResponse implements IRResponse<Object> {
    private final String message;
    private final boolean unreachable;
    private IRSubmissionResponse(String message, boolean unreachable) { this.message = message; this.unreachable = unreachable; }
    public static IRSubmissionResponse unknown(String message) { return new IRSubmissionResponse(message, false); }
    public static IRSubmissionResponse unreachable(String message) { return new IRSubmissionResponse(message, true); }
    public static boolean isOutcomeUnknown(IRResponse<?> response) {
        return response instanceof IRSubmissionResponse submission && !submission.unreachable;
    }
    public static boolean isUnreachable(IRResponse<?> response) {
        return response instanceof IRSubmissionResponse submission && submission.unreachable;
    }
    @Override public boolean isSucceeded() { return false; }
    @Override public String getMessage() { return message; }
    @Override public Object getData() { return null; }
}

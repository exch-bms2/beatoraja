package bms.player.beatoraja.ir;

/** Confirmed server state; a failed/unavailable lookup must never be represented by favorite=0. */
public record IRReviewState(String sha256, int lnmode, int favorite) {
    public static final IRResponse<IRReviewState> UNSUPPORTED =
            new SimpleIRResponse<>(false, "Review lookup not supported", null);

    public IRReviewState {
        sha256 = IRReview.validateChart(sha256, lnmode);
        if (favorite < 0 || favorite > 255) throw new IllegalArgumentException("Invalid favorite state");
    }
}

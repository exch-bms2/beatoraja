package bms.player.beatoraja.ir;

/** Worker-side fixture that records only the received review payload. */
public final class ReviewRecoveryIRConnection extends RecoveryIRConnection {
    public static final String NAME = "Recovery fixture review";

    private int favorite;
    @Override public IRResponse<IRReviewState> getReview(String sha256, int lnmode) {
        return new SimpleIRResponse<>(true, "", new IRReviewState(sha256, lnmode, favorite));
    }

    @Override
    public IRResponse<Object> setReview(IRReview review) {
        if (review.favorite() != null) {
            var change = review.favorite(); favorite = change.selected() ? favorite | change.flag() : favorite & ~change.flag();
            return new SimpleIRResponse<>(true, "", new IRReviewState(review.sha256(), review.lnmode(), favorite));
        }
        return submission("review:" + review.sha256() + ":" + review.level() + ":" + review.comment() + ":" + review.favorite()
                + ":" + review.lnmode());
    }
}

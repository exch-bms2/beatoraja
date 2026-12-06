package bms.player.beatoraja.ir;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Partial update to the authenticated player's review of a chart.
 * Null leaves a field unchanged. Zero level and empty comment clear their fields.
 * Favorite selects or removes one reaction, independently of local bookmarks and visibility.
 * LN mode is the score bucket (0=LN, 1=CN, 2=HCN); null means unspecified.
 */
public record IRReview(String sha256, Double level, String comment, IRFavoriteUpdate favorite, Integer lnmode) {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");
    static final IRResponse<Object> UNSUPPORTED = new SimpleIRResponse<>(false, "Review updates not supported", null);

    public IRReview(String sha256, Double level, String comment, IRFavoriteUpdate favorite) {
        this(sha256, level, comment, favorite, null);
    }

    static String validateChart(String sha256, int lnmode) {
        if (sha256 == null || !SHA256.matcher(sha256).matches() || lnmode < 0 || lnmode > 2)
            throw new IllegalArgumentException("Invalid review chart or LN mode");
        return sha256.toLowerCase(Locale.ROOT);
    }

    public IRReview {
        if (sha256 == null || !SHA256.matcher(sha256).matches())
            throw new IllegalArgumentException("Invalid review chart SHA-256");
        sha256 = sha256.toLowerCase(Locale.ROOT);
        if (level != null && (!Double.isFinite(level) || level < 0))
            throw new IllegalArgumentException("Invalid review level");
        if (comment != null && comment.length() > 4096)
            throw new IllegalArgumentException("Review comment too long");
        if (lnmode != null && (lnmode < 0 || lnmode > 2))
            throw new IllegalArgumentException("Invalid review LN mode");
        if (favorite != null && (lnmode == null || level != null || comment != null))
            throw new IllegalArgumentException("Favorite updates require an LN mode and cannot mix review fields");
        if (level == null && comment == null && favorite == null)
            throw new IllegalArgumentException("Review update has no fields");
    }
}

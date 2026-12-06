package bms.player.beatoraja.ir;

/** One idempotent change to the authenticated player's six chart reactions. */
public record IRFavoriteUpdate(int flag, boolean selected) {
    public static final int MUSIC = 1, PLAYABILITY = 2, VISUALS = 4,
            IDEA = 8, MOVED = 16, REPLAY = 32;

    public IRFavoriteUpdate {
        if (flag <= 0 || flag > REPLAY || Integer.bitCount(flag) != 1)
            throw new IllegalArgumentException("Invalid favorite reaction flag");
    }
}

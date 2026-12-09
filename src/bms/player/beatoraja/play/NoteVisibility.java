package bms.player.beatoraja.play;

/** LR2 HIDDEN/SUDDEN button values. These are note masks, not the movable HIDDEN cover. */
public enum NoteVisibility {
    OFF("OFF", 0f, 1f),
    HIDDEN("HIDDEN", .4f, 1f),
    SUDDEN("SUDDEN", 0f, .4f),
    HIDDEN_SUDDEN("HIDDEN+SUDDEN", .35f, .45f);

    private final String label;
    private final float bottom, top;

    NoteVisibility(String label, float bottom, float top) {
        this.label = label;
        this.bottom = bottom;
        this.top = top;
    }

    public String label() { return label; }
    public float bottom(float origin, float height) { return origin + height * bottom; }
    public float top(float origin, float height) { return origin + height * top; }

    public static NoteVisibility of(int value) {
        return switch (value) {
            case 1 -> HIDDEN;
            case 2 -> SUDDEN;
            case 3 -> HIDDEN_SUDDEN;
            default -> OFF;
        };
    }
}

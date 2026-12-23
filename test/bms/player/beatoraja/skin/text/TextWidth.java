package bms.player.beatoraja.skin.text;

/** Lets tests of other packages read the measured width of a text. */
public final class TextWidth {
	private TextWidth() {
	}

	public static float natural(SkinText text) {
		return text.naturalWidth();
	}
}

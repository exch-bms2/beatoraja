package bms.player.beatoraja.skin;

import bms.player.beatoraja.skin.text.SkinText;
import bms.player.beatoraja.skin.text.SkinTextFont;
import bms.player.beatoraja.skin.text.TextWidth;
import bms.player.beatoraja.util.Resolution;
import com.badlogic.gdx.math.Rectangle;
import static bms.player.beatoraja.skin.SkinObjectOffsetCenterTest.near;

/** Run from SkinUiTest. Check the same anchor across a sequence of window resizes. */
public final class SkinAnchorTest {
	public static void verify() {
		var header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		var skin = new Skin(header);
		var anchor = new SkinAnchor(skin, "top-right", null, null, true);
		for (int[] size : new int[][]{{1280,720},{2560,1080},{640,480},{720,1280},{3840,1080}}) {
			var r = new Rectangle(0,0,80,80);
			anchor.place(r, size[0], size[1], 0);
			near(r.x+r.width,1280);
			near(r.y+r.height,720);
			near(r.width*size[0]/1280,r.height*size[1]/720);
		}
		var text = new SkinTextFont("font/VL-Gothic-Regular.ttf", 0, 20, 0);
		try {
			verifyShape(text);
		} finally {
			text.dispose();
		}
	}

	/** Anchored text keeps the shape of its glyphs in a window of another ratio, like the boxes around it. */
	public static void verifyShape(SkinText text) {
		var header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		var anchor = new SkinAnchor(new Skin(header), "center", null, null, true);
		text.setText("ASASAS");
		float expected = 0;
		for (int[] size : new int[][]{{1280,720},{960,720},{720,1280},{3840,1080}}) {
			text.region.set(0, 0, 400, 24);
			text.setAnchor(anchor);
			anchor.place(text.region, size[0], size[1], 0);
			float shape = TextWidth.natural(text) * size[0] / 1280 / (text.region.height * size[1] / 720);
			if (expected == 0) expected = shape;
			if (shape < 1 || Math.abs(shape - expected) > .02f * expected)
				throw new AssertionError("Text shape at " + size[0] + "x" + size[1] + ": " + shape + ", not " + expected);
		}
		text.setAnchor(null);
		text.region.set(0, 0, 0, 0);
	}
}

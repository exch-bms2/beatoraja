package bms.player.beatoraja.skin;

import com.badlogic.gdx.graphics.g2d.BitmapFont.BitmapFontData;

/**
 * 同梱の BitmapFontData.setScale が変える公開フィールドだけを正確に戻す(逆算による丸めをしない)。
 * Restores exactly the public fields mutated by the bundled BitmapFontData.setScale (no inverse rounding).
 */
final class FontScaleSnapshot implements AutoCloseable {
    private final BitmapFontData data;
    private final float scaleX, scaleY, lineHeight, spaceXadvance, xHeight, capHeight, ascent, descent, down;
    private final float padTop, padLeft, padBottom, padRight;

    FontScaleSnapshot(BitmapFontData d) {
        data = d;
        scaleX = d.scaleX; scaleY = d.scaleY; lineHeight = d.lineHeight; spaceXadvance = d.spaceXadvance;
        xHeight = d.xHeight; capHeight = d.capHeight; ascent = d.ascent; descent = d.descent; down = d.down;
        padTop = d.padTop; padLeft = d.padLeft; padBottom = d.padBottom; padRight = d.padRight;
    }

    @Override public void close() {
        data.scaleX = scaleX; data.scaleY = scaleY; data.lineHeight = lineHeight; data.spaceXadvance = spaceXadvance;
        data.xHeight = xHeight; data.capHeight = capHeight; data.ascent = ascent; data.descent = descent; data.down = down;
        data.padTop = padTop; data.padLeft = padLeft; data.padBottom = padBottom; data.padRight = padRight;
    }
}

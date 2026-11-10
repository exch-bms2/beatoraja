package bms.player.beatoraja.skin;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.TextureRegion;

/**
 * 変更可能な計測値とグリフを複製する。テクスチャページは所有者から借りたまま。
 * Copies mutable metrics and glyphs; texture pages remain borrowed from their owner.
 */
final class BitmapFontDataCopy {

	private BitmapFontDataCopy() {
	}

	/**
	 * UV・カーニングを含むグリフの深いコピー。null なら null。 / Deep copy of a glyph including UVs and kerning; null for null.
	 */
	static Glyph copyGlyph(Glyph src) {
		if (src == null) {
			return null;
		}
		Glyph dst = new Glyph();
		dst.id = src.id;
		dst.srcX = src.srcX;
		dst.srcY = src.srcY;
		dst.width = src.width;
		dst.height = src.height;
		dst.u = src.u;
		dst.v = src.v;
		dst.u2 = src.u2;
		dst.v2 = src.v2;
		dst.xoffset = src.xoffset;
		dst.yoffset = src.yoffset;
		dst.xadvance = src.xadvance;
		dst.page = src.page;
		dst.fixedWidth = src.fixedWidth;
		if (src.kerning != null) {
			dst.kerning = new byte[src.kerning.length][];
			for (int k = 0; k < src.kerning.length; k++) {
				if (src.kerning[k] != null) {
					dst.kerning[k] = src.kerning[k].clone();
				}
			}
		}
		return dst;
	}

	/**
	 * 作業用の BitmapFontData を作る。テクスチャのない領域では UV 設定を無視し、元データは変更しない。
	 * Creates a working BitmapFontData copy that ignores UV binding to texture-less regions; the source is unchanged.
	 */
	static BitmapFont.BitmapFontData copyFontData(BitmapFont.BitmapFontData src) {
		if (src == null) {
			return null;
		}
		BitmapFont.BitmapFontData dst = new BitmapFont.BitmapFontData() {
			@Override
			public void setGlyphRegion(Glyph glyph, TextureRegion region) {
				if (glyph == null || region == null || region.getTexture() == null) {
					return;
				}
				super.setGlyphRegion(glyph, region);
			}
		};
		dst.imagePaths = src.imagePaths != null ? src.imagePaths.clone() : null;
		dst.fontFile = src.fontFile;
		dst.flipped = src.flipped;
		dst.padTop = src.padTop;
		dst.padRight = src.padRight;
		dst.padBottom = src.padBottom;
		dst.padLeft = src.padLeft;
		dst.lineHeight = src.lineHeight;
		dst.capHeight = src.capHeight;
		dst.ascent = src.ascent;
		dst.descent = src.descent;
		dst.down = src.down;
		dst.blankLineScale = src.blankLineScale;
		dst.scaleX = src.scaleX;
		dst.scaleY = src.scaleY;
		dst.markupEnabled = src.markupEnabled;
		dst.cursorX = src.cursorX;
		dst.spaceXadvance = src.spaceXadvance;
		dst.xHeight = src.xHeight;
		dst.breakChars = src.breakChars != null ? src.breakChars.clone() : null;
		dst.xChars = src.xChars != null ? src.xChars.clone() : null;
		dst.capChars = src.capChars != null ? src.capChars.clone() : null;

		// libGDX の missingGlyph があると欠落文字がすべて豆腐として扱われ、代替フォント探索に進まない。
		// 作業用コピーでだけ null にする(元データの方針は変えない)。
		// libGDX's missingGlyph turns every missing character into tofu and hides it from fallback lookup.
		// Clear it on the working copy only; the source keeps its own policy.
		dst.missingGlyph = null;

		if (src.glyphs != null) {
			for (int pageIdx = 0; pageIdx < src.glyphs.length; pageIdx++) {
				Glyph[] srcPage = src.glyphs[pageIdx];
				if (srcPage != null) {
					Glyph[] dstPage = new Glyph[srcPage.length];
					for (int glyphIdx = 0; glyphIdx < srcPage.length; glyphIdx++) {
						if (srcPage[glyphIdx] != null) {
							dstPage[glyphIdx] = copyGlyph(srcPage[glyphIdx]);
						}
					}
					dst.glyphs[pageIdx] = dstPage;
				} else {
					dst.glyphs[pageIdx] = null;
				}
			}
		}
		return dst;
	}
}

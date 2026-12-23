package bms.player.beatoraja.skin.text;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.utils.GdxNativesLoader;

/**
 * Session pages are sized to their characters: real glyphs (CJK and Latin, with border/shadow allowance) fit one page
 * of the estimated size, pages stay powers of two within [64, max], and the estimate grows with the text.
 * Uses FreeType rasterization and PixmapPacker on the CPU only; no GL.
 */
public final class FontSessionPageSizeTest {

	private FontSessionPageSizeTest() {
	}

	private static final String TITLE = "ネクストステージへ ～Sky High Version～ [ANOTHER] 夜明けの空に響く旋律 ABCxyz 0123456789 !?";

	public static void main(String[] args) {
		GdxNativesLoader.load();
		Gdx.files = new Lwjgl3Files();
		final int max = FreeTypeFontGenerator.getMaxTextureSize();
		bounds(max);
		for (String font : new String[] { "font/VL-Gothic-Regular.ttf", "skin/ModernChic/Select/font/ttf/mgenplus-1c-black.ttf" }) {
			if (!new java.io.File(font).isFile()) {
				System.out.println("skip missing " + font);
				continue;
			}
			FreeTypeFontGenerator generator = new FreeTypeFontGenerator(new FileHandle(font));
			try {
				for (int size : new int[] { 12, 18, 24, 32, 48, 72 }) {
					fitsOnePage(generator, size, 0, 0, max);
					fitsOnePage(generator, size, 2, 2, max);
				}
			} finally {
				generator.dispose();
			}
		}
		System.out.println("FontSessionPageSizeTest passed");
	}

	private static void bounds(int max) {
		FreeTypeFontParameter p = new FreeTypeFontParameter();
		p.size = 24;
		p.characters = "";
		int empty = FontSession.sessionPageSize(p, max);
		check(empty >= 64 && Integer.bitCount(empty) == 1, "empty text gets a small power-of-two page: " + empty);
		p.characters = TITLE;
		int title = FontSession.sessionPageSize(p, max);
		check(title > empty && title < max && Integer.bitCount(title) == 1, "a title gets a page smaller than the maximum: " + title);
		p.characters = TITLE + TITLE + TITLE;
		check(FontSession.sessionPageSize(p, max) == title, "repeated characters do not grow the page");
		StringBuilder many = new StringBuilder();
		for (char c = 0x4E00; c < 0x4E00 + 3000; c++) many.append(c);
		p.characters = many.toString();
		check(FontSession.sessionPageSize(p, max) == max, "thousands of characters are capped at the maximum page");
		p.characters = null;
		check(FontSession.sessionPageSize(p, max) >= 64, "null characters use the default set");
		p.characters = "A";
		p.size = 400;
		int huge = FontSession.sessionPageSize(p, max);
		check(huge == max || huge >= 2 * 400, "a very large size still leaves room for one glyph: " + huge);
	}

	private static void fitsOnePage(FreeTypeFontGenerator generator, int size, int border, int shadow, int max) {
		FreeTypeFontParameter p = new FreeTypeFontParameter();
		p.size = size;
		p.borderWidth = border;
		p.shadowOffsetX = shadow;
		p.shadowOffsetY = shadow;
		p.characters = TITLE;
		int page = FontSession.sessionPageSize(p, max);
		PixmapPacker packer = new PixmapPacker(page, page, Pixmap.Format.RGBA8888, 1, false, new PixmapPacker.GuillotineStrategy());
		try {
			int[] seen = TITLE.codePoints().distinct().toArray();
			for (int cp : seen) {
				FreeTypeFontGenerator.GlyphAndBitmap g = generator.generateGlyphAndBitmap(cp, size, false);
				if (g == null || g.bitmap == null) continue;
				Pixmap glyph = g.bitmap.getPixmap(Pixmap.Format.RGBA8888, com.badlogic.gdx.graphics.Color.WHITE, 1f);
				// 縁取りと影の分だけ大きい字形として詰める。 / Pack as a glyph enlarged by the border and shadow.
				int w = glyph.getWidth() + 2 * border + shadow, h = glyph.getHeight() + 2 * border + shadow;
				Pixmap padded = new Pixmap(Math.max(1, w), Math.max(1, h), Pixmap.Format.RGBA8888);
				padded.drawPixmap(glyph, border, border);
				packer.pack(padded);
				padded.dispose();
				glyph.dispose();
			}
			check(packer.getPages().size == 1, "size " + size + " border " + border + " fits one " + page + " page in "
					+ generator + " (pages=" + packer.getPages().size + ")");
		} finally {
			packer.dispose();
		}
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

package bms.player.beatoraja.skin;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.BitmapFont.BitmapFontData;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.GlyphLayout.GlyphRun;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Array;

/** 元と代替の両方をまとめて計測し、その共通位置を別々の描画 run に保つ。 / Measures both sources together, then retains their common positions in separate draw runs. */
final class BitmapTextRuns {

    static final class Run {
        final boolean fallback;
        final GlyphLayout layout = new GlyphLayout();

        Run(boolean fallback) {
            this.fallback = fallback;
        }
    }

    final List<Run> runs = new ArrayList<>();

    BitmapTextRuns(GlyphLayout measured, BitmapFontData original) {
        this(measured, glyph -> original.getGlyph((char) glyph.id) != glyph);
    }

    BitmapTextRuns(GlyphLayout measured, Predicate<Glyph> isFallback) {
        int glyphIndex = 0;
        int colorIndex = 0;
        int packedColor = measured.colors.size > 1 ? measured.colors.get(1)
                : com.badlogic.gdx.graphics.Color.WHITE.toIntBits();
        for (GlyphRun line : measured.runs) {
            float pen = line.x;
            Run part = null;
            GlyphRun target = null;
            for (int i = 0; i < line.glyphs.size; i++) {
                while (colorIndex + 3 < measured.colors.size
                        && measured.colors.get(colorIndex + 2) <= glyphIndex) {
                    colorIndex += 2;
                    packedColor = measured.colors.get(colorIndex + 1);
                }
                Glyph glyph = line.glyphs.get(i);
                pen += line.xAdvances.get(i);
                boolean fallback = isFallback.test(glyph);
                if (part == null || part.fallback != fallback
                        || (fallback && target.glyphs.peek().page != glyph.page)) {
                    if (target != null) target.xAdvances.add(0);
                    part = new Run(fallback);
                    runs.add(part);
                    target = new GlyphRun();
                    target.x = pen;
                    target.y = line.y;
                    part.layout.runs.add(target);
                    // libGDX 1.14 では色の情報は GlyphRun ではなく GlyphLayout が持つ。 / libGDX 1.14 stores packed colours on the layout, not GlyphRun.
                    part.layout.colors.add(0, packedColor);
                    part.layout.width = measured.width;
                    part.layout.height = measured.height;
                    target.xAdvances.add(0);
                } else {
                    target.xAdvances.add(line.xAdvances.get(i));
                    if (part.layout.colors.peek() != packedColor)
                        part.layout.colors.add(part.layout.glyphCount, packedColor);
                }
                target.glyphs.add(glyph);
                part.layout.glyphCount++;
                glyphIndex++;
            }
            if (target != null) target.xAdvances.add(line.xAdvances.peek());
        }
    }

    /** 配置計算専用。元フォントにグリフやページを追加しない。このフォントで描画しないこと。 / Layout-only lookup: no glyphs or pages are inserted into the original font. Never draw this font. */
    static BitmapFont measurementFont(BitmapFontData original, BitmapFontData fallback) {
        return measurementFont(original, fallback, glyph -> original.getGlyph((char) glyph.id) != glyph);
    }

    static BitmapFont measurementFont(BitmapFontData original, BitmapFontData fallback, Predicate<Glyph> isFallback) {
        BitmapFontData data = new BitmapFontData() {
            @Override
            public Glyph getGlyph(char ch) {
                Glyph glyph = original.getGlyph(ch);
                return glyph != null ? glyph : fallback.getGlyph(ch);
            }

            @Override
            public void getGlyphs(GlyphRun run, CharSequence text, int start, int end, Glyph lastGlyph) {
                super.getGlyphs(run, text, start, end, lastGlyph);
                // カーニング表は書体ごとのもの。異なる供給元の境界をまたいで適用しない。 / Kerning tables belong to a face; never apply one across source boundaries.
                Glyph previous = lastGlyph;
                for (int i = 0; i < run.glyphs.size; i++) {
                    Glyph glyph = run.glyphs.get(i);
                    if (previous != null && isOriginal(previous) != isOriginal(glyph)) {
                        run.xAdvances.set(i, previous.xadvance * scaleX);
                    }
                    previous = glyph;
                }
            }

            private boolean isOriginal(Glyph glyph) {
                return !isFallback.test(glyph);
            }
        };
        copyMetrics(original, data);
        Array<TextureRegion> unused = new Array<>();
        unused.add(new TextureRegion());
        return new BitmapFont(data, unused, false);
    }

    static void copyMetrics(BitmapFontData from, BitmapFontData to) {
        to.flipped = from.flipped;
        to.padTop = from.padTop;
        to.padRight = from.padRight;
        to.padBottom = from.padBottom;
        to.padLeft = from.padLeft;
        to.lineHeight = from.lineHeight;
        to.capHeight = from.capHeight;
        to.ascent = from.ascent;
        to.descent = from.descent;
        to.down = from.down;
        to.blankLineScale = from.blankLineScale;
        to.scaleX = from.scaleX;
        to.scaleY = from.scaleY;
        to.markupEnabled = from.markupEnabled;
        to.cursorX = from.cursorX;
        to.spaceXadvance = from.spaceXadvance;
        to.xHeight = from.xHeight;
        to.breakChars = from.breakChars;
    }
}

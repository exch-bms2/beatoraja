package bms.player.beatoraja.skin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntMap;

/**
 * 代替フォントのグリフを、スタイル(大きさ・縁取り・影など)と供給元の組ごとに一度だけラスタ化して共有するページ置き場。描画スレッド専用。
 * <ul>
 * <li>共通代替フォントの組はスキンを替えても消さない。使われていない組は、数かページ数が上限を超えたときに古い順に捨てる。使用中の組は捨てない。</li>
 * <li>スキンが指定した供給元(TTF など)の組は、借り手がいなくなった時点で捨てる。</li>
 * <li>GL 文脈を失ったときはすべて捨てる。借り手は {@link #isLive()} で気づいて作り直す。</li>
 * </ul>
 * グリフは基準線補正前・アトラス内ページ番号のまま持つ。借り手ごとの補正とページ番号の付け替えは {@link Cached#toGlyph} で行う。
 * {@link FallbackAtlas} は FreeType 文字のセッションごとのページで、こちらとは別物。
 *
 * Shared pages that rasterize each fallback glyph only once per (style, source) pair, where the style is size, outline, shadow
 * and so on. Render thread only.
 * <ul>
 * <li>Pairs for the global fallback fonts survive skin changes. Unused pairs are dropped oldest first once their count or page
 * total exceeds the cap; pairs in use are never dropped.</li>
 * <li>Pairs for a skin-specified source (a TTF and so on) are dropped as soon as no borrower is left.</li>
 * <li>Losing the GL context drops everything; borrowers notice through {@link #isLive()} and rebuild.</li>
 * </ul>
 * Glyphs are kept before baseline correction and with atlas-local page numbers; {@link Cached#toGlyph} applies each borrower's
 * correction and page numbering. {@link FallbackAtlas} holds the per-session pages of FreeType text and is a different thing.
 */
final class SystemFallbackAtlas {
    /** 使われていない組を残す数の上限(調整用)。 / Cap on unused pairs kept for reuse (tuning knob). */
    static final int MAX_IDLE = 8;
    /** 使われていない組のページ合計の上限(調整用)。 / Cap on the total pages of unused pairs (tuning knob). */
    static final int MAX_IDLE_PAGES = 16;

    private static final Map<Key, SystemFallbackAtlas> LIVE = new HashMap<>();
    /** 使われていない組。古い順。 / Unused pairs, oldest first. */
    private static final LinkedHashMap<Key, SystemFallbackAtlas> IDLE = new LinkedHashMap<>();

    /** 供給元は同一性で比べる。 / The source is compared by identity. */
    private record Key(FallbackAtlas.Key style, SkinFontSource source) {
    }

    /**
     * ラスタ化したグリフ(基準線補正前、アトラス内ページ番号)と、それを作った生成器。
     * A rasterized glyph (before baseline correction, atlas-local page) and the generator that produced it.
     */
    static final class Cached {
        final Glyph glyph;
        final FreeTypeFontGenerator generator;
        /** ページに詰めたか(空白などは詰めない)。 / Whether it was packed into a page (blank glyphs are not). */
        final boolean packed;
        /** FreeType がグリフ情報を返したか。 / Whether FreeType returned glyph metrics. */
        final boolean hasMetrics;

        private Cached(Glyph glyph, FreeTypeFontGenerator generator, boolean packed, boolean hasMetrics) {
            this.glyph = glyph;
            this.generator = generator;
            this.packed = packed;
            this.hasMetrics = hasMetrics;
        }

        /**
         * 借り手用の複製。基準線補正を足し、ページ番号を借り手のページ表上の番号にする。
         * A copy for one borrower, with its baseline correction added and the page moved into its page table.
         */
        Glyph toGlyph(int mappedCodePoint, int baselineOffset, int pageOffset, float textSize) {
            Glyph copy = BitmapFontDataCopy.copyGlyph(glyph);
            copy.id = mappedCodePoint;
            copy.yoffset += baselineOffset;
            copy.page = packed ? pageOffset + glyph.page : 0;
            if (!hasMetrics) {
                copy.xadvance = (int) Math.round(textSize * 0.35f);
            }
            return copy;
        }
    }

    private final Key key;
    private final boolean keepWhenIdle;
    final PixmapPacker packer;
    private final Array<TextureRegion> regions = new Array<>();
    private final IntMap<Cached> glyphs = new IntMap<>();
    private int borrowers;
    private int sequence;
    private boolean dirty;
    private long version;
    private boolean retired;
    private boolean disposed;

    private SystemFallbackAtlas(Key key, FreeTypeFontParameter style, boolean keepWhenIdle) {
        this.key = key;
        this.keepWhenIdle = keepWhenIdle;
        this.packer = FontSession.createPacker(style);
    }

    /**
     * スタイルと供給元の組を借りる。なければ作る。
     * Borrows the pair for a style and source, creating it when missing.
     *
     * @param keepWhenIdle 借り手がいなくなっても残すか(共通代替フォントの組だけ true) / keep it when unused (true only for the global fallback fonts)
     */
    static SystemFallbackAtlas acquire(FreeTypeFontParameter style, SkinFontSource source, boolean keepWhenIdle) {
        Key key = new Key(FallbackAtlas.Key.of(style), source);
        SystemFallbackAtlas atlas = LIVE.get(key);
        if (atlas == null) {
            atlas = new SystemFallbackAtlas(key, style, keepWhenIdle);
            LIVE.put(key, atlas);
        }
        IDLE.remove(key);
        atlas.borrowers++;
        return atlas;
    }

    void release() {
        if (borrowers <= 0) throw new IllegalStateException("Unbalanced atlas release");
        if (--borrowers > 0) {
            return;
        }
        if (keepWhenIdle && !retired) {
            IDLE.put(key, this);
            trimIdle();
        } else {
            LIVE.remove(key, this);
            dispose();
        }
    }

    boolean isLive() { return !retired; }
    int borrowerCount() { return borrowers; }
    int glyphCount() { return glyphs.size; }
    static int idleCount() { return IDLE.size(); }

    /**
     * 文字のグリフを返す。まだなければ provider でラスタ化して詰める。どの代替フォントにもなければ null。
     * Returns the glyph for a code point, rasterizing and packing it with the provider when missing. Null when no fallback has it.
     */
    Cached glyph(int codePoint, GlyphProvider provider, boolean fallbackOnly, FreeTypeFontParameter style) {
        if (retired) {
            return null;
        }
        Cached cached = glyphs.get(codePoint);
        if (cached != null) {
            return cached;
        }
        FreeTypeFontGenerator[] used = new FreeTypeFontGenerator[1];
        boolean[] info = new boolean[2]; // [0] packed, [1] hasMetrics
        GlyphProvider.Result res = provider.resolvePrepared(codePoint, fallbackOnly, generator -> {
            used[0] = generator;
            return (raster, renderedCodePoint) -> pack(raster, style, info);
        });
        if (res == null || res.glyph == null) {
            return null;
        }
        cached = new Cached(res.glyph, used[0], info[0], info[1]);
        glyphs.put(codePoint, cached);
        return cached;
    }

    /**
     * 詰めたグリフをテクスチャへ反映する。反映したら版が上がる。GL がなければ何もしない。
     * Uploads packed glyphs; the version goes up when something was uploaded. No-op without a GL context.
     */
    void upload() {
        if (!dirty || retired || Gdx.gl == null) {
            return;
        }
        packer.updateTextureRegions(regions, Texture.TextureFilter.Linear, Texture.TextureFilter.Linear, false);
        dirty = false;
        version++;
    }

    long version() { return version; }

    Array<TextureRegion> regions() { return regions; }

    /** GL 文脈を失ったときに呼ぶ。すべての組を捨てる。 / Called when the GL context is lost; drops every pair. */
    static void invalidateAll() {
        for (SystemFallbackAtlas atlas : new ArrayList<>(LIVE.values())) {
            atlas.retired = true;
            if (atlas.borrowers == 0) {
                atlas.dispose();
            }
        }
        LIVE.clear();
        IDLE.clear();
    }

    private static void trimIdle() {
        int pages = 0;
        for (SystemFallbackAtlas atlas : IDLE.values()) {
            pages += atlas.packer.getPages().size;
        }
        Iterator<SystemFallbackAtlas> oldestFirst = IDLE.values().iterator();
        while (oldestFirst.hasNext() && (IDLE.size() > MAX_IDLE || pages > MAX_IDLE_PAGES)) {
            SystemFallbackAtlas oldest = oldestFirst.next();
            oldestFirst.remove();
            pages -= oldest.packer.getPages().size;
            LIVE.remove(oldest.key, oldest);
            oldest.retired = true;
            oldest.dispose();
        }
    }

    private void dispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        retired = true;
        glyphs.clear();
        FontRenderRetirement.retire(() -> FontResourceDisposer.disposeAll(FontSession.resources(null, packer), null));
    }

    /**
     * FreeType のラスタを詰め、基準線補正前・アトラス内ページ番号のグリフを返す。空白などはページに詰めない。
     * Packs a FreeType raster and returns a glyph before baseline correction with an atlas-local page. Blank glyphs are not packed.
     */
    private Glyph pack(FreeTypeFontGenerator.GlyphAndBitmap raster, FreeTypeFontParameter style, boolean[] info) {
        info[0] = false;
        info[1] = raster.glyph != null;
        if (raster.bitmap == null || raster.bitmap.getWidth() == 0 || raster.bitmap.getRows() == 0) {
            // 空白文字または不可視グリフ（全角スペース等）の処理 / Handle whitespace or zero-bitmap invisible glyphs
            info[0] = false;
            Glyph glyph = new Glyph();
            glyph.width = 0;
            glyph.height = 0;
            glyph.xoffset = raster.glyph != null ? raster.glyph.xoffset : 0;
            glyph.yoffset = raster.glyph != null ? raster.glyph.yoffset : 0;
            glyph.xadvance = raster.glyph != null ? raster.glyph.xadvance : 0;
            return glyph;
        }

        int b = (style != null && style.borderWidth > 0) ? Math.max(1, Math.round(style.borderWidth)) : 0;
        Pixmap srcPixmap = raster.bitmap.getPixmap(Pixmap.Format.RGBA8888, Color.WHITE, 1.0f);
        Pixmap pixmap;
        if (b > 0) {
            Color borderC = (style != null && style.borderColor != null) ? style.borderColor : Color.BLACK;
            pixmap = createOutlineBakedPixmap(srcPixmap, b, borderC);
            srcPixmap.dispose();
        } else {
            pixmap = srcPixmap;
        }

        try {
            String glyphName = "system-fallback-" + sequence++;
            var packed = packer.pack(glyphName, pixmap);
            int packerPage = packer.getPageIndex(glyphName);
            if (packerPage < 0) {
                return null;
            }
            dirty = true;
            info[0] = true;

            Glyph glyph = new Glyph();
            glyph.srcX = packed.getX();
            glyph.srcY = packed.getY();
            glyph.width = packed.getWidth();
            glyph.height = packed.getHeight();
            glyph.xoffset = raster.glyph.xoffset - b;
            glyph.yoffset = raster.glyph.yoffset - b;
            glyph.xadvance = raster.glyph.xadvance;
            glyph.page = packerPage;
            return glyph;
        } finally {
            pixmap.dispose();
        }
    }

    /**
     * 半径 b の円形で縁取りを焼き込んだ新しい Pixmap を返す。元の Pixmap は変更しない。
     * Returns a new pixmap with a circular outline of radius b baked in; the source pixmap is unchanged.
     */
    private static Pixmap createOutlineBakedPixmap(Pixmap srcPixmap, int b, Color borderC) {
        int srcWidth = srcPixmap.getWidth();
        int srcHeight = srcPixmap.getHeight();
        int dstWidth = srcWidth + 2 * b;
        int dstHeight = srcHeight + 2 * b;
        Pixmap baked = new Pixmap(dstWidth, dstHeight, Pixmap.Format.RGBA8888);

        int borderR = (int) (borderC.r * 255) & 0xff;
        int borderG = (int) (borderC.g * 255) & 0xff;
        int borderB = (int) (borderC.b * 255) & 0xff;
        float baseBorderA = borderC.a;

        int bSq = b * b;
        for (int y = 0; y < srcHeight; y++) {
            for (int x = 0; x < srcWidth; x++) {
                int pixel = srcPixmap.getPixel(x, y);
                int a = pixel & 0xff;
                if (a <= 0) {
                    continue;
                }
                int targetA = Math.round(a * baseBorderA);
                int borderPixel = (borderR << 24) | (borderG << 16) | (borderB << 8) | targetA;

                for (int dy = -b; dy <= b; dy++) {
                    for (int dx = -b; dx <= b; dx++) {
                        if (dx * dx + dy * dy <= bSq) {
                            int tx = x + b + dx;
                            int ty = y + b + dy;
                            int existing = baked.getPixel(tx, ty);
                            if ((existing & 0xff) < targetA) {
                                baked.drawPixel(tx, ty, borderPixel);
                            }
                        }
                    }
                }
            }
        }

        baked.drawPixmap(srcPixmap, b, b);
        return baked;
    }
}

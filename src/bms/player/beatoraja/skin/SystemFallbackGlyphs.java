package bms.player.beatoraja.skin;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * プログラム全体の代替フォント(スキンが指定していない FreeType の代替)で、ビットマップ文字に足りないグリフを作る。
 * 供給元の選択、スタイル、ラスタ化、縁取りの焼き込み、アトラスへの詰め込み、テクスチャ反映をここにまとめる。
 * スキン文字に合わせる部分(スタイルの元になる設定・基準線の補正・作ったグリフの破棄)は {@link Owner} が受け持つ。
 * Builds glyphs missing from bitmap skin text with the program-wide fallback fonts (FreeType fallbacks the skin did not specify).
 * Source selection, style, rasterization, outline baking, atlas packing and texture upload live here;
 * the {@link Owner} supplies what depends on the skin text (style inputs, baseline alignment, dropping built glyphs).
 */
final class SystemFallbackGlyphs {

    /**
     * スキン文字側の処理。 / The skin-text side.
     */
    interface Owner {
        /** スキン文字の設定から代替のスタイル(大きさ・縁取り・影)を埋める。 / Fills the fallback style (size, outline, shadow) from the skin text settings. */
        void fillStyle(FreeTypeFontParameter style);

        /** この代替フォントのグリフをスキン文字の基準線にそろえる縦ずれ。 / Vertical offset that aligns this fallback font with the skin text baseline. */
        int baselineOffset(FreeTypeFontGenerator generator, FreeTypeFontParameter style);

        /** ここで作ったグリフをすべて捨てる(供給元・スタイル・アトラスが変わったとき)。 / Drops every glyph built here (source, style or atlas changed). */
        void invalidate();
    }

    private final Owner owner;
    /** アトラスのページを置く、スキン文字のページ表上の開始番号。 / First page number of the atlas pages in the skin text's page table. */
    private final int pageOffset;
    /** グリフ情報がないときの送り幅の基準。 / Basis for the advance when the raster has no glyph metrics. */
    private final float textSize;
    private final GlyphProvider.FailureSink failures;

    private SkinFontSource source;
    private boolean ownsSource;
    private FreeTypeFontParameter style;
    private final FreeTypeFontParameter styleProbe = new FreeTypeFontParameter();
    private GlyphProvider provider;
    private final Map<FreeTypeFontGenerator, Integer> baselineOffsets = new IdentityHashMap<>();

    private FallbackAtlas atlas;
    private FallbackAtlas excludedAtlas;
    private long atlasGeneration;
    private final Array<TextureRegion> atlasRegions = new Array<>();
    private boolean dirty;

    /** 共通代替フォントの供給元。プログラム全体で一つだけ持ち、スキンとともには解放しない。 / The global fallback source: one per program, never released with a skin. */
    private static SkinFontSource globalSource;
    private static boolean globalSourceResolved;

    /**
     * 共通代替フォント({@link FallbackFontPolicy} の一覧)の供給元を返す。一覧は起動中に変わらないので一度だけ作る。
     * 主フォントを持たず、生成器はすべて {@link FontGeneratorPool} の共有分を借りる。共通代替フォントがなければ null。
     * Returns the source for the global fallback fonts ({@link FallbackFontPolicy}). The list does not change while running,
     * so it is built once. It has no primary font and borrows every generator from {@link FontGeneratorPool}. Null when there are none.
     */
    static synchronized SkinFontSource globalSource() {
        if (!globalSourceResolved) {
            globalSourceResolved = true;
            if (FallbackFontPolicy.resolve(new String[0]).length > 0) {
                globalSource = new SkinFontSource((String) null, new String[0]);
            }
        }
        return globalSource;
    }

    SystemFallbackGlyphs(Owner owner, int pageOffset, float textSize, GlyphProvider.FailureSink failures) {
        this.owner = owner;
        this.pageOffset = pageOffset;
        this.textSize = textSize;
        this.failures = failures;
    }

    SkinFontSource source() {
        return source;
    }

    GlyphProvider provider() {
        return provider;
    }

    FreeTypeFontParameter style() {
        return style;
    }

    /**
     * 供給元がなければ共通代替フォントの供給元を借りる(所有しない)。 / Borrows the global fallback source when none is set (not owned).
     */
    SkinFontSource sourceOrDefault() {
        if (provider == null) {
            SkinFontSource global = globalSource();
            if (global != null) {
                setSource(global, false);
            }
        }
        return source;
    }

    /**
     * 代替の供給元を差し替える。違う供給元なら作ったグリフを捨て、所有していた供給元を解放する。
     * Replaces the fallback source. A different source drops the built glyphs and releases an owned previous source.
     */
    void setSource(SkinFontSource newSource, boolean owns) {
        if (source != newSource) {
            owner.invalidate();
            if (source != null && ownsSource) {
                source.dispose();
            }
        } else if (newSource != null) {
            ownsSource = owns;
            refresh();
            return;
        }
        source = newSource;
        ownsSource = owns;
        if (newSource != null) {
            style = createStyle();
            provider = new GlyphProvider(newSource, style, failures);
        } else {
            style = null;
            provider = null;
        }
    }

    /**
     * アトラスが生きているか、スタイルが変わっていないかを確かめ、変わっていれば作り直す。
     * Checks that the atlas is live and the style is unchanged, rebuilding when either changed.
     */
    void refresh() {
        ensureLive();
        if (source != null) {
            owner.fillStyle(styleProbe);
            if (isStyleChanged(style, styleProbe)) {
                owner.invalidate();
                style = createStyle();
                provider = new GlyphProvider(source, style, failures);
            }
        }
    }

    /** アトラスが破棄・世代交代していたら作ったグリフを捨てる。 / Drops built glyphs when the atlas was retired or replaced. */
    void ensureLive() {
        if (atlas != null && (!atlas.isLive() || atlas.generation != atlasGeneration)) {
            owner.invalidate();
        }
    }

    /**
     * 代替フォントでグリフを作る。アトラスに詰めたグリフのページはスキン文字のページ表上の番号になる。見つからなければ null。
     * Builds a glyph with the fallback fonts; packed glyphs are addressed to the skin text's page table. Null when none is found.
     */
    Glyph create(int codePoint, int mappedCodePoint, boolean fallbackOnly) {
        sourceOrDefault();
        if (provider == null) {
            return null;
        }
        GlyphProvider.Result res = provider.resolvePrepared(codePoint, fallbackOnly, generator -> {
            int offset = baselineOffsets.computeIfAbsent(generator, g -> owner.baselineOffset(g, style));
            return (raster, renderedCp) -> pack(raster, mappedCodePoint, offset);
        });
        return res != null ? res.glyph : null;
    }

    /**
     * 詰めたグリフをテクスチャへ反映し、アトラスのページ領域を返す。反映するものがない、または GL がなければ null。
     * Uploads packed glyphs and returns the atlas page regions; null when nothing is pending or there is no GL context.
     */
    Array<TextureRegion> flush() {
        ensureLive();
        if (!dirty || atlas == null || Gdx.gl == null) {
            return null;
        }
        atlas.packer.updateTextureRegions(atlasRegions, Texture.TextureFilter.Linear, Texture.TextureFilter.Linear, false);
        dirty = false;
        return atlasRegions;
    }

    /**
     * アトラスへの参照を切り離し、後で返却すべき貸与を返す。次の取得では同じアトラスを避ける。
     * Detaches the atlas and returns the lease to release afterwards; the next acquisition avoids the same atlas.
     */
    List<Disposable> detach() {
        FallbackAtlas ownedAtlas = atlas;
        atlas = null;
        atlasGeneration = 0;
        List<Disposable> resources = new ArrayList<>();
        if (ownedAtlas != null) {
            excludedAtlas = ownedAtlas;
            resources.add(ownedAtlas::release);
        }
        atlasRegions.clear();
        dirty = false;
        baselineOffsets.clear();
        return resources;
    }

    /**
     * 供給元を手放し、所有していれば解放対象として返す。アトラスは先に {@link #detach()} で返しておく。
     * Lets go of the source and returns it for release when owned; detach the atlas with {@link #detach()} first.
     */
    List<Disposable> close() {
        SkinFontSource ownedSource = ownsSource ? source : null;
        source = null;
        provider = null;
        excludedAtlas = null;
        List<Disposable> resources = new ArrayList<>();
        if (ownedSource != null) {
            resources.add(ownedSource);
        }
        return resources;
    }

    /**
     * FreeType のラスタを代替アトラスに詰め、スキン文字のページ番号を付けたグリフを返す。
     * Packs a FreeType raster into the fallback atlas and returns a glyph addressed to the skin text's page table.
     */
    private Glyph pack(FreeTypeFontGenerator.GlyphAndBitmap raster, int mappedCodePoint, int baselineOffset) {
        if (raster.bitmap == null || raster.bitmap.getWidth() == 0 || raster.bitmap.getRows() == 0) {
            // 空白文字または不可視グリフ（全角スペース等）の処理 / Handle whitespace or zero-bitmap invisible glyphs
            Glyph glyph = new Glyph();
            glyph.id = mappedCodePoint;
            glyph.width = 0;
            glyph.height = 0;
            glyph.xoffset = raster.glyph != null ? raster.glyph.xoffset : 0;
            glyph.yoffset = (raster.glyph != null ? raster.glyph.yoffset : 0) + baselineOffset;
            glyph.xadvance = (raster.glyph != null ? raster.glyph.xadvance : (int) Math.round(textSize * 0.35f));
            glyph.page = 0;
            return glyph;
        }
        if (atlas == null) {
            atlas = FallbackAtlas.acquire(style, excludedAtlas);
            excludedAtlas = null;
            atlasGeneration = atlas.generation;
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
            String glyphName = atlas.nextName();
            var packed = atlas.packer.pack(glyphName, pixmap);
            int packerPage = atlas.packer.getPageIndex(glyphName);
            if (packerPage < 0) {
                return null;
            }
            dirty = true;

            Glyph glyph = new Glyph();
            glyph.id = mappedCodePoint;
            glyph.srcX = packed.getX();
            glyph.srcY = packed.getY();
            glyph.width = packed.getWidth();
            glyph.height = packed.getHeight();
            glyph.xoffset = raster.glyph.xoffset - b;
            glyph.yoffset = raster.glyph.yoffset - b + baselineOffset;
            glyph.xadvance = raster.glyph.xadvance;
            glyph.page = pageOffset + packerPage;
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

    /** スタイルの複製。色は共有しない。 / Copies the style without sharing color instances. */
    private FreeTypeFontParameter createStyle() {
        FreeTypeFontParameter param = new FreeTypeFontParameter();
        owner.fillStyle(param);
        param.borderColor = new Color(param.borderColor);
        param.shadowColor = new Color(param.shadowColor);
        return param;
    }

    private static boolean isStyleChanged(FreeTypeFontParameter p1, FreeTypeFontParameter p2) {
        if (p1 == null || p2 == null) {
            return p1 != p2;
        }
        if (p1.size != p2.size || p1.flip != p2.flip) return true;
        if (Float.compare(p1.borderWidth, p2.borderWidth) != 0) return true;
        if (p1.shadowOffsetX != p2.shadowOffsetX || p1.shadowOffsetY != p2.shadowOffsetY) return true;
        if (!Objects.equals(p1.borderColor, p2.borderColor)) return true;
        if (!Objects.equals(p1.shadowColor, p2.shadowColor)) return true;
        return false;
    }
}

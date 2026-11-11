package bms.player.beatoraja.skin;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

/**
 * プログラム全体の代替フォント(スキンが指定していない FreeType の代替)で、ビットマップ文字に足りないグリフを作る。
 * 供給元の選択とスタイルをここで持ち、ラスタ化・縁取り・ページはスタイルと供給元ごとに共有する {@link SystemFallbackAtlas} から借りる。
 * スキン文字に合わせる部分(スタイルの元になる設定・基準線の補正・作ったグリフの破棄)は {@link Owner} が受け持つ。
 * Builds glyphs missing from bitmap skin text with the program-wide fallback fonts (FreeType fallbacks the skin did not specify).
 * Source selection and style live here; rasterization, outlines and pages are borrowed from {@link SystemFallbackAtlas},
 * shared per style and source. The {@link Owner} supplies what depends on the skin text (style inputs, baseline alignment,
 * dropping built glyphs).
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

    private SystemFallbackAtlas atlas;
    /** スキン文字のページ表へ最後に写したアトラスの版。 / Atlas version last copied into the skin text's page table. */
    private long attachedVersion = -1;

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

    /** 共通代替フォントの供給元を手放し、次に使うとき作り直す。試験専用。 / Releases the global source so it is rebuilt on next use. Test use only. */
    static synchronized void resetGlobalSource() {
        SkinFontSource released = globalSource;
        globalSource = null;
        globalSourceResolved = false;
        if (released != null) {
            released.dispose();
        }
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

    /** アトラスが捨てられていたら(GL 文脈の喪失など)作ったグリフを捨てる。 / Drops built glyphs when the atlas was dropped (e.g. GL context loss). */
    void ensureLive() {
        if (atlas != null && !atlas.isLive()) {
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
        if (atlas == null) {
            // 共通代替フォントの組だけはスキンを替えても残す。 / Only the global fallback pair outlives skin changes.
            atlas = SystemFallbackAtlas.acquire(style, source, source == globalSource);
        }
        SystemFallbackAtlas.Cached cached = atlas.glyph(codePoint, provider, fallbackOnly, style);
        if (cached == null) {
            return null;
        }
        int offset = baselineOffsets.computeIfAbsent(cached.generator, g -> owner.baselineOffset(g, style));
        return cached.toGlyph(mappedCodePoint, offset, pageOffset, textSize);
    }

    /**
     * 詰めたグリフをテクスチャへ反映し、前回写してから変わっていればアトラスのページ領域を返す。変わっていない、または GL がなければ null。
     * Uploads packed glyphs and returns the atlas page regions when they changed since the last copy; null otherwise or without GL.
     */
    Array<TextureRegion> flush() {
        ensureLive();
        if (atlas == null || Gdx.gl == null) {
            return null;
        }
        atlas.upload();
        if (atlas.version() == attachedVersion) {
            return null;
        }
        attachedVersion = atlas.version();
        return atlas.regions();
    }

    /**
     * アトラスへの参照を切り離し、後で返却すべき貸与を返す。共通代替フォントの組は返却後も共有され、次に借りたときに使い回す。
     * Detaches the atlas and returns the lease to release afterwards. A global fallback pair stays shared and is reused next time.
     */
    List<Disposable> detach() {
        SystemFallbackAtlas ownedAtlas = atlas;
        atlas = null;
        attachedVersion = -1;
        List<Disposable> resources = new ArrayList<>();
        if (ownedAtlas != null) {
            resources.add(ownedAtlas::release);
        }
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
        List<Disposable> resources = new ArrayList<>();
        if (ownedSource != null) {
            resources.add(ownedSource);
        }
        return resources;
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

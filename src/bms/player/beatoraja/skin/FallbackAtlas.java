package bms.player.beatoraja.skin;

import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;

/**
 * 共有する代替ページだけを持つ。フォントデータ・グリフ表・PUA 枠は借り手ごとに持つ。描画スレッド専用。
 * Shared owned fallback pages only. Font data, glyph tables and PUA slots remain borrower-local. Render thread only.
 */
final class FallbackAtlas {
    private static final Map<Key, FallbackAtlas> LIVE = new HashMap<>();
    // 他の借り手がまだ借りている置換済みの所有者も含む(コンテキスト無効化と寿命管理のため)。
    // Includes displaced owners still leased by other borrowers, for context invalidation and lifetime accounting.
    private static final Set<FallbackAtlas> OWNERS = new HashSet<>();
    private static long nextGeneration;
    private final Key key;
    final PixmapPacker packer;
    final long generation = ++nextGeneration;
    private int borrowers;
    private int sequence;
    private boolean retired;

    private FallbackAtlas(Key key, FreeTypeFontParameter p) {
        this.key = key;
        packer = FontSession.createPacker(p);
    }

    static FallbackAtlas acquire(FreeTypeFontParameter p) {
        return acquire(p, null);
    }

    /** 置き換え時に元の所有者を再取得して、前の借り手のラスタ履歴を引き継いではならない。 / Replacement must not retain the old borrower's raster history by reacquiring its own owner. */
    static FallbackAtlas acquire(FreeTypeFontParameter p, FallbackAtlas excluded) {
        Key key = Key.of(p);
        FallbackAtlas atlas = LIVE.get(key);
        if (atlas == null || atlas == excluded) {
            atlas = new FallbackAtlas(key, p);
            OWNERS.add(atlas);
            LIVE.put(key, atlas);
        }
        atlas.borrowers++;
        return atlas;
    }

    String nextName() {
        if (retired) throw new IllegalStateException("Retired fallback atlas");
        return "fallback-" + sequence++;
    }

    void release() {
        if (borrowers <= 0) throw new IllegalStateException("Unbalanced atlas release");
        // 一人でも抜けたら、残る貸与は使えるままにして、新しい借り手はそのラスタ履歴につながない。
        // 一時的な利用の繰り返しで履歴が際限なく増えないようにする。
        // Once a member leaves, keep surviving leases usable but stop attaching new
        // borrowers to their raster history. Repeated temporary users must not grow it forever.
        LIVE.remove(key, this);
        if (--borrowers == 0) {
            retired = true;
            OWNERS.remove(this);
            FontRenderRetirement.retire(() -> FontResourceDisposer.disposeAll(FontSession.resources(null, packer), null));
        }
    }

    boolean isLive() { return !retired; }
    int borrowerCount() { return borrowers; }
    static int liveOwnerCount() { return OWNERS.size(); }

    /** 描画・コンテキストの所有者がコンテキスト喪失時、置き換えセッションを準備する前に呼ぶ。 / The render/context owner calls this on context loss, before preparing replacement sessions. */
    static void invalidateAll() {
        for (FallbackAtlas atlas : OWNERS) atlas.retired = true;
        LIVE.clear();
    }

    // 文字集合・incremental・外部 packer を除く描画設定をすべて写し取る。
    // プールは借り手のグリフ・コードポイント対応を持たないので、異なる書体が同じページに詰められても安全。
    // Snapshot every public rendering option, excluding characters, incremental mode and external packer.
    // The pool stores no borrowed glyph/CP mappings, so different faces may safely pack into the same pages.
    private record Key(int size, boolean mono, Object hinting, String color, float gamma, int renderCount,
            float borderWidth, String borderColor, boolean borderStraight, float borderGamma,
            int shadowX, int shadowY, String shadowColor, int spaceX, int spaceY, boolean kerning,
            boolean flip, boolean mipMaps, Object minFilter, Object magFilter, int pageSize) {
        static Key of(FreeTypeFontParameter p) {
            return new Key(p.size, p.mono, p.hinting, colorKey(p.color), p.gamma, p.renderCount,
                    p.borderWidth, colorKey(p.borderColor), p.borderStraight, p.borderGamma,
                    p.shadowOffsetX, p.shadowOffsetY, colorKey(p.shadowColor), p.spaceX, p.spaceY,
                    p.kerning, p.flip, p.genMipMaps, p.minFilter, p.magFilter,
                    com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.getMaxTextureSize());
        }

        private static String colorKey(com.badlogic.gdx.graphics.Color c) {
            return c == null ? "null" : Float.floatToRawIntBits(c.r) + ":" + Float.floatToRawIntBits(c.g)
                    + ":" + Float.floatToRawIntBits(c.b) + ":" + Float.floatToRawIntBits(c.a);
        }
    }
}

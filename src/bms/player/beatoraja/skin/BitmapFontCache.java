package bms.player.beatoraja.skin;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Array;

public class BitmapFontCache {
    static private final Map<CacheKey, CacheableBitmapFont> _cacheStore = new HashMap<>();
    /**
     * 参照が 0 になったフォントを、スキンの読み込み何回分まで残すか(0 なら従来どおりすぐ解放)。画像の
     * PixmapResourcePool と同じ世代数を使い、選曲→決定→プレイ→リザルトと回っても .fnt の解析・ページの転送・
     * ミップマップ生成をやり直さない(WMII のリザルトで 1 回約 50 ms)。描画スレッド専用。
     * How many skin loads a font with no references survives (0 = free at once, as before). Uses the same
     * generation count as the image PixmapResourcePool, so going select, decide, play and result does not parse
     * the .fnt, upload its pages and build mipmaps again (~50 ms per WMII result load). Render thread only.
     */
    static private int maxIdleGenerations;

    /** Point-in-time estimate for bitmap-font texture pages owned by the cache. */
    public record Statistics(int entryCount, int referenceCount, long estimatedTextureBytes) {
    }

    static public class CacheableBitmapFont {
        public BitmapFont.BitmapFontData fontData;
        public Array<TextureRegion> regions;
        public BitmapFont font;
        public float originalSize;
        public int type;
        public float pageWidth;
        public float pageHeight;
        public int base;
        public int glyphYOffset;
        public Map<Integer, BitmapFont.Glyph> supplementaryGlyphs;
        private int references;
        /** 参照が 0 になってからのスキン読み込み回数。 / Skin loads since references reached 0. */
        private int idleGenerations;
    }

    /** 0 以下で、参照のなくなったフォントをすぐ解放する。 / 0 or less frees unreferenced fonts at once. */
    static public void setMaxIdleGenerations(int generations) {
        maxIdleGenerations = Math.max(0, generations);
        if (maxIdleGenerations == 0) {
            disposeIdle(0);
        }
    }

    /**
     * スキンを読み込むたびに呼ぶ。参照のないフォントの世代を進め、上限を過ぎたものを解放する(PixmapResourcePool.disposeOld と同じ規則)。
     * Call after every skin load: ages unreferenced fonts and frees those past the limit (same rule as PixmapResourcePool.disposeOld).
     */
    static public void ageIdle() {
        disposeIdle(maxIdleGenerations);
    }

    private static void disposeIdle(int keepGenerations) {
        var iterator = _cacheStore.values().iterator();
        while (iterator.hasNext()) {
            CacheableBitmapFont font = iterator.next();
            if (font.references > 0) {
                continue;
            }
            if (font.idleGenerations >= keepGenerations) {
                iterator.remove();
                if (font.font != null) {
                    font.font.dispose();
                }
            } else {
                font.idleGenerations++;
            }
        }
    }

    static public boolean Has(Path path) {
        return Has(path, 0);
    }

    static public boolean Has(Path path, int type) {
        if (path == null)
            return false;

        return _cacheStore.containsKey(new CacheKey(path, type));
    }

    static public void Set(Path path, CacheableBitmapFont font) {
        Set(path, font != null ? font.type : 0, font);
    }

    static public void Set(Path path, int type, CacheableBitmapFont font) {
        _cacheStore.put(new CacheKey(path, type), font);
    }

    static public CacheableBitmapFont acquire(Path path, int type, Supplier<CacheableBitmapFont> factory) {
        CacheKey key = new CacheKey(path, type);
        CacheableBitmapFont font = _cacheStore.get(key);
        if (font == null) {
            font = factory.get();
            // Fonts constructed with supplied regions do not own their textures by default.
            if (font.font != null) {
                font.font.setOwnsTexture(true);
            }
            _cacheStore.put(key, font);
        }
        font.references++;
        font.idleGenerations = 0;
        return font;
    }

    static public void release(Path path, int type) {
        CacheKey key = new CacheKey(path, type);
        CacheableBitmapFont font = _cacheStore.get(key);
        if (font == null || --font.references > 0) {
            return;
        }
        if (maxIdleGenerations > 0) {
            // 次に読み込むスキンが使うかもしれないので残す。ageIdle が世代を数えて解放する。
            // Keep it for a skin loaded soon after; ageIdle counts generations and frees it.
            font.idleGenerations = 0;
            return;
        }
        _cacheStore.remove(key);
        if (font.font != null) {
            font.font.dispose();
        }
    }

    static public CacheableBitmapFont Get(Path path) {
        return Get(path, 0);
    }

    static public CacheableBitmapFont Get(Path path, int type) {
        return _cacheStore.get(new CacheKey(path, type));
    }

    public static Statistics getStatistics() {
        int references = 0;
        long bytes = 0;
        for (CacheableBitmapFont font : _cacheStore.values()) {
            references += font.references;
            if (font.regions == null) {
                continue;
            }
            for (TextureRegion region : font.regions) {
                bytes += (long) region.getRegionWidth() * region.getRegionHeight() * Integer.BYTES;
            }
        }
        return new Statistics(_cacheStore.size(), references, bytes);
    }

    static private final class CacheKey {
        private final Path path;
        private final int type;

        private CacheKey(Path path, int type) {
            this.path = path;
            this.type = type;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof CacheKey)) {
                return false;
            }
            CacheKey other = (CacheKey) obj;
            return type == other.type && path.equals(other.path);
        }

        @Override
        public int hashCode() {
            return 31 * path.hashCode() + type;
        }
    }
}

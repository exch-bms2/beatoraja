package bms.player.beatoraja.skin;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.Set;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.graphics.g2d.TextureRegion;

import bms.player.beatoraja.util.Resolution;

/** Handle ownership, limit and lifetime of the kept skin textures, without a window. */
public final class SkinTextureCacheTest {
    private static final int BYTES = 16 * 16 * 4;
    private static final Set<Integer> live = new HashSet<>();
    private static int next = 1, uploads, parts, rows;

    public static void main(String[] args) {
        com.badlogic.gdx.utils.GdxNativesLoader.load();
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        var graphics = Gdx.graphics;
        Gdx.gl = Gdx.gl20 = (GL20) Proxy.newProxyInstance(GL20.class.getClassLoader(), new Class<?>[] {GL20.class},
                (proxy, method, a) -> {
                    switch (method.getName()) {
                        case "glGenTexture" -> { live.add(next); return next++; }
                        case "glDeleteTexture" -> check(live.remove(a[0]), "A handle is deleted once: " + a[0]);
                        case "glTexImage2D" -> uploads++;
                        case "glTexSubImage2D" -> {
                            check((int) a[3] == rows, "Parts follow each other");
                            rows += (int) a[5];
                            check(((java.nio.ByteBuffer) a[8]).remaining() == (int) a[4] * (int) a[5] * 4, "Exactly the rows of the part");
                            parts++;
                        }
                        default -> { }
                    }
                    return method.getReturnType() == int.class ? 0 : null;
                });
        Gdx.graphics = MockTextureEnvironment.graphicsWithoutExtensions();
        try {
            reuse();
            exclusive();
            limit();
            pixmapLifetime();
            skinDisposal();
            prepared(0);
            prepared(64L * 1024 * 1024);
            loaderDefault();
        } finally {
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Gdx.graphics = graphics;
        }
        System.out.println("SkinTextureCacheTest passed");
    }

    private static void reuse() {
        var cache = new SkinTextureCache(BYTES * 4);
        var a = pixmap();
        var b = pixmap();
        check(cache.reuse(a, false) == null, "Nothing kept at first");
        var first = cache.upload(a, false);
        int handle = first.getTextureObjectHandle(), before = uploads;
        first.setFilter(TextureFilter.Linear, TextureFilter.Linear);
        first.dispose();
        first.dispose();
        check(first.getTextureObjectHandle() == 0 && live.contains(handle), "Disposal hands the texture over");
        check(cache.statistics().idleCount() == 1 && cache.statistics().idleBytes() == BYTES, "Kept once");
        check(cache.reuse(b, false) == null, "Another image does not match");
        check(cache.reuse(a, true) == null, "A mipmapped request does not match");
        var second = cache.reuse(a, false);
        check(second.getTextureObjectHandle() == handle && uploads == before, "Reused without an upload");
        check(second.getMinFilter() == TextureFilter.Nearest && second.getMagFilter() == TextureFilter.Nearest,
                "The previous owner's filter does not leak");
        check(second.getWidth() == 16 && second.getHeight() == 16, "Size");
        // PomyuCharaLoader が画素を読む / PomyuCharaLoader reads the pixels back
        var data = second.getTextureData();
        check(data.isPrepared() && data.consumePixmap() == a && !data.disposePixmap(), "The source image is readable");
        first.dispose();
        check(live.contains(handle) && cache.statistics().idleCount() == 0, "The old owner cannot release it again");
        try {
            second.draw(b, 0, 0);
            throw new AssertionError("Drawing into a kept texture must be refused");
        } catch (UnsupportedOperationException expected) {
        }
        second.dispose();
        cache.clear();
        check(live.isEmpty() && cache.statistics().idleBytes() == 0, "Clear deletes everything");
        a.dispose();
        b.dispose();
    }

    private static void exclusive() {
        var cache = new SkinTextureCache(BYTES * 4);
        var a = pixmap();
        cache.upload(a, false).dispose();
        var first = cache.reuse(a, false);
        check(cache.reuse(a, false) == null, "A texture has one owner at a time");
        var second = cache.upload(a, false);
        check(first.getTextureObjectHandle() != second.getTextureObjectHandle(), "Owners get separate textures");
        first.dispose();
        check(live.contains(second.getTextureObjectHandle()), "The other owner is unaffected");
        second.dispose();
        cache.clear();
        a.dispose();
    }

    private static void limit() {
        var cache = new SkinTextureCache(BYTES * 2);
        var pixmaps = new Pixmap[] {pixmap(), pixmap(), pixmap()};
        var textures = new Texture[3];
        for (int i = 0; i < 3; i++) textures[i] = cache.upload(pixmaps[i], false);
        check(cache.statistics().idleCount() == 0, "Textures in use do not count");
        for (var texture : textures) texture.dispose();
        check(live.size() == 2 && cache.statistics().idleBytes() == BYTES * 2, "The limit holds");
        check(cache.reuse(pixmaps[0], false) == null, "The oldest release goes first");
        cache.clear();
        var large = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
        cache.upload(pixmaps[0], false).dispose();
        cache.upload(large, false).dispose();
        check(live.size() == 1 && cache.reuse(large, false) == null, "An oversized image evicts nothing");
        cache.clear();
        large.dispose();
        for (var p : pixmaps) p.dispose();
    }

    private static void pixmapLifetime() {
        var cache = new SkinTextureCache(BYTES * 4);
        var a = pixmap();
        var used = cache.upload(a, false);
        cache.upload(a, false).dispose();
        a.dispose();
        cache.trim();
        check(live.size() == 1 && cache.statistics().idleBytes() == 0, "Trim drops textures whose image is gone");
        used.dispose();
        check(live.isEmpty(), "A texture whose image is gone is not kept");
    }

    /** Unused and shared textures of a skin come back exactly once, like SkinResourceLifecycleTest. */
    private static void skinDisposal() {
        var cache = new SkinTextureCache(BYTES * 4);
        var a = pixmap();
        var b = pixmap();
        for (int round = 0; round < 2; round++) {
            var header = new SkinHeader();
            header.setSourceResolution(Resolution.HD);
            header.setDestinationResolution(Resolution.HD);
            var skin = new Skin(header);
            for (var p : new Pixmap[] {a, b}) {
                var texture = round == 0 ? cache.upload(p, false) : cache.reuse(p, false);
                check(texture != null, "The second skin reuses the first one's textures");
                skin.addResource(texture);
                if (p == b) {
                    var regions = new TextureRegion[] {new TextureRegion(texture), new TextureRegion(texture)};
                    skin.add(new SkinImage(regions, 0, 0));
                }
            }
            skin.dispose();
            skin.dispose();
            check(cache.statistics().idleCount() == 2 && live.size() == 2, "Each texture is kept once");
        }
        cache.clear();
        a.dispose();
        b.dispose();
    }

    private static void prepared(long limit) {
        var cache = new SkinTextureCache(limit);
        // 3 MB: 転送は 1 MB ずつ / uploaded in parts of 1 MB
        var large = new Pixmap(1024, 768, Pixmap.Format.RGBA8888);
        var small = pixmap();
        parts = rows = 0;
        check(!cache.prepare(large) && rows == 256, "One part at a time: " + rows);
        int before = uploads;
        var partial = cache.reuse(large, false);
        check(rows == 768 && parts == 2 && uploads == before, "The load uploads only the rest");
        check(partial.getWidth() == 1024 && partial.getHeight() == 768 && cache.preparedCount() == 0, "Taken");
        check(cache.reuse(large, false) == null, "Taken once");
        partial.dispose();
        partial.dispose();
        check(live.isEmpty() == (limit == 0), "Disposal deletes it, or keeps it if the cache is on");
        cache.clear();

        parts = rows = 0;
        while (!cache.prepare(large)) check(parts < 3, "Finishes after three parts");
        check(parts == 3 && rows == 768, "Complete");
        check(cache.reuse(large, true) == null, "A mipmapped request does not match");
        var complete = cache.reuse(large, false);
        check(parts == 3, "Nothing left to upload");
        rows = 0;
        if (limit == 0) complete.draw(small, 0, 0);
        complete.dispose();
        cache.clear();

        rows = 0;
        check(cache.prepare(small), "A small image takes one part");
        rows = 0;
        cache.prepare(large);
        cache.discardPrepared();
        check(live.isEmpty() && cache.reuse(small, false) == null && cache.reuse(large, false) == null, "Unused ones are deleted");
        if (limit > 0) {
            cache.upload(small, false).dispose();
            check(cache.prepare(small) && cache.preparedCount() == 0, "A kept texture needs no preparation");
            cache.clear();
        }
        large.dispose();
        small.dispose();
        check(cache.prepare(small) && live.isEmpty(), "A released image is skipped");
    }

    private static void loaderDefault() {
        check(!SkinTextureCache.INSTANCE.isEnabled(), "Off unless requested");
    }

    private static Pixmap pixmap() {
        return new Pixmap(16, 16, Pixmap.Format.RGBA8888);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

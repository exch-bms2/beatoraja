package bms.player.beatoraja.skin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.ScreenUtils;

/**
 * SkinLoader.getTexture がキャッシュから返すテクスチャは、転送し直したものと同じ絵になること(実 GL)。
 * 引数に画像のフォルダーを並べると、それぞれを 1 つのスキンとみなして順に読み込み、転送時間も測る。
 *
 * Real GL: a texture from the cache must draw exactly like a fresh upload, through SkinLoader.getTexture.
 * With image folders as arguments, treats each as one skin, loads them in rotation and prints load times.
 */
public final class Lwjgl3SkinTextureCacheTest {
    private static final int SIZE = 128, ROUNDS = 12;

    public static void main(String[] args) {
        var cfg = new Lwjgl3ApplicationConfiguration();
        cfg.setTitle("beatoraja skin texture cache test");
        cfg.setWindowedMode(SIZE, SIZE);
        cfg.setInitialVisible(false);
        cfg.disableAudio(true);
        new Lwjgl3Application(bms.player.beatoraja.build.GlTestDiagnostics.wrap("skin-texture-cache", new ApplicationAdapter() {
            boolean done;
            @Override public void render() {
                if (done) return;
                done = true;
                try {
                    if (args.length == 0) test(); else measure(args);
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                Gdx.app.exit();
            }
        }), cfg);
        System.out.println("Lwjgl3SkinTextureCacheTest passed");
    }

    private static void test() throws java.io.IOException {
        check(SkinTextureCache.INSTANCE.isEnabled(), "Run with -D" + SkinTextureCache.LIMIT_PROPERTY);
        Path directory = Files.createTempDirectory("skin-texture-cache");
        var batch = new SpriteBatch();
        var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, SIZE, SIZE, false);
        try {
            SkinLoader.initPixmapResourcePool(4);
            for (boolean mipMaps : new boolean[] {false, true}) {
                String[] paths = {image(directory, "a" + mipMaps, 0x3366ccff), image(directory, "b" + mipMaps, 0xcc6633ff)};
                byte[][] expected = new byte[2][];
                int[] handles = new int[2];
                for (int round = 0; round < 3; round++) {
                    for (int i = 0; i < 2; i++) {
                        var texture = SkinLoader.getTexture(paths[i], false, mipMaps);
                        if (round == 0) handles[i] = texture.getTextureObjectHandle();
                        check(handles[i] == texture.getTextureObjectHandle(), "The GL texture is reused");
                        if (mipMaps) texture.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear);
                        byte[] drawn = draw(batch, fbo, texture);
                        if (round == 0) expected[i] = drawn;
                        check(Arrays.equals(expected[i], drawn), "Same pixels in round " + round);
                        texture.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat);
                        texture.dispose();
                    }
                }
                check(!Arrays.equals(expected[0], expected[1]), "The images differ");
            }
            check(SkinTextureCache.getStatistics().idleCount() == 4, "All kept");
            preparedDrawsSame(directory, batch, fbo);
            check(Gdx.gl.glGetError() == GL20.GL_NO_ERROR, "No GL error");
            SkinLoader.initPixmapResourcePool(4);
            check(SkinTextureCache.getStatistics().idleCount() == 0, "A new pool drops the kept textures");
        } finally {
            fbo.dispose();
            batch.dispose();
            SkinLoader.getResource().dispose();
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(directory);
        }
    }

    /** Textures uploaded in parts, completely or not when they are taken, against one ordinary upload. */
    private static void preparedDrawsSame(Path directory, SpriteBatch batch, FrameBuffer fbo) throws java.io.IOException {
        for (var format : new Pixmap.Format[] {Pixmap.Format.RGBA8888, Pixmap.Format.RGB888, Pixmap.Format.RGB565}) {
            // 幅を奇数にして、行の詰め方の違いも見る。 / An odd width also shows a wrong row alignment.
            var pixmap = new Pixmap(1021, 1100, format);
            for (int y = 0; y < pixmap.getHeight(); y++) {
                pixmap.setColor(y / 1100f, (y * 7 % 256) / 255f, 1 - y / 1100f, 1);
                pixmap.drawLine(0, y, 1020, y);
                pixmap.drawPixel(y % 1021, y, 0xffffffff);
            }
            var ordinary = new Texture(pixmap);
            byte[] expected = draw(batch, fbo, ordinary);
            ordinary.dispose();
            for (long limit : new long[] {0, 64L * 1024 * 1024}) {
                for (int parts : new int[] {1, 2, 100}) {
                    var cache = new SkinTextureCache(limit);
                    for (int i = 0; i < parts && !cache.prepare(pixmap); i++) { }
                    var texture = cache.reuse(pixmap, false);
                    check(Arrays.equals(expected, draw(batch, fbo, texture)), format + " in parts draws the same, " + parts);
                    texture.dispose();
                    cache.clear();
                }
            }
            pixmap.dispose();
        }
    }

    private static void measure(String[] folders) throws java.io.IOException {
        SkinLoader.initPixmapResourcePool(100);
        var skins = new ArrayList<List<String>>();
        for (String folder : folders) {
            try (var files = Files.walk(Path.of(folder))) {
                skins.add(files.map(Path::toString).filter(p -> p.endsWith(".png")).sorted().toList());
            }
        }
        var batch = new SpriteBatch();
        double[][] ms = new double[folders.length][ROUNDS];
        long[] bytes = new long[folders.length];
        List<Texture> previous = List.of();
        for (int round = 0; round < ROUNDS; round++) {
            for (int s = 0; s < folders.length; s++) {
                for (String path : skins.get(s)) SkinLoader.getResource().getPixmap(path);
                Gdx.gl.glFinish();
                var textures = new ArrayList<Texture>();
                long start = System.nanoTime();
                for (String path : skins.get(s)) {
                    var texture = SkinLoader.getTexture(path, false);
                    if (texture != null) textures.add(texture);
                }
                // ゲームと同じく、新しいスキンを作ってから古いスキンを解放する / as in the game: load, then dispose the old skin
                for (Texture texture : previous) texture.dispose();
                batch.begin();
                for (Texture texture : textures) batch.draw(texture, 0, 0, SIZE, SIZE);
                batch.end();
                Gdx.gl.glFinish();
                ms[s][round] = (System.nanoTime() - start) / 1e6;
                bytes[s] = textures.stream().mapToLong(t -> 4L * t.getWidth() * t.getHeight()).sum();
                previous = textures;
            }
        }
        printGpuMemory();
        for (Texture texture : previous) texture.dispose();
        for (int s = 0; s < folders.length; s++) {
            double[] warm = Arrays.copyOfRange(ms[s], 2, ROUNDS);
            Arrays.sort(warm);
            System.out.printf("cache=%-5s %-34s images=%d %.0fMB first=%.1fms revisit median=%.1f max=%.1f ms%n",
                    SkinTextureCache.INSTANCE.isEnabled(), folders[s], skins.get(s).size(), bytes[s] / 1048576.0,
                    ms[s][0], warm[warm.length / 2], warm[warm.length - 1]);
        }
        System.out.println("idle at end: " + SkinTextureCache.getStatistics());
        batch.dispose();
        SkinTextureCache.disposeIdle();
        SkinLoader.getResource().dispose();
    }

    /** macOS only: GPU memory of this process, as the system counts it. */
    private static void printGpuMemory() throws java.io.IOException {
        if (!System.getProperty("os.name").startsWith("Mac")) return;
        var process = new ProcessBuilder("/usr/bin/footprint", String.valueOf(ProcessHandle.current().pid()))
                .redirectErrorStream(true).start();
        try (var reader = process.inputReader()) {
            reader.lines().filter(l -> l.contains("IOAccelerator") || l.contains("Footprint:"))
                    .forEach(l -> System.out.println("  " + l.strip()));
        }
    }

    private static String image(Path directory, String name, int color) {
        var pixmap = new Pixmap(200, 90, Pixmap.Format.RGBA8888);
        pixmap.setColor(color);
        pixmap.fill();
        pixmap.setColor(1, 1, 1, 0.5f);
        for (int i = 0; i < 200; i += 7) pixmap.drawLine(i, 0, 199 - i, 89);
        Path file = directory.resolve(name + ".png");
        PixmapIO.writePNG(Gdx.files.absolute(file.toString()), pixmap);
        pixmap.dispose();
        return file.toString();
    }

    private static byte[] draw(SpriteBatch batch, FrameBuffer fbo, Texture texture) {
        fbo.begin();
        try {
            ScreenUtils.clear(0, 0, 0, 1);
            batch.getProjectionMatrix().setToOrtho2D(0, 0, SIZE, SIZE);
            batch.begin();
            batch.draw(texture, 3, 5, 101, 77);
            batch.end();
            return ScreenUtils.getFrameBufferPixels(0, 0, SIZE, SIZE, false);
        } finally {
            fbo.end();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

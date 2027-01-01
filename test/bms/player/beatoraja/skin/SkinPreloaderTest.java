package bms.player.beatoraja.skin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.utils.GdxNativesLoader;

import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.text.FontGeneratorPool;

/** The record of the files a skin used, and preparing them before the next load of that skin. */
public final class SkinPreloaderTest {
    private static final Path IMAGE = Path.of("skin", "default", "system.png");

    public static void main(String[] args) throws Exception {
        GdxNativesLoader.load();
        Gdx.files = new Lwjgl3Files();
        Path directory = Files.createTempDirectory("skin-preloader");
        try (var gl = new MockTextureEnvironment()) {
            historyRoundTrip(directory);
            historyLimits();
            damagedHistory(directory);
            preparesRecordedImages(directory);
            failedLoadKeepsRecord(directory);
            uploadsPreparedImages(directory);
            fonts(directory);
            keepsFontsUntilOpened(directory);
            waitsForFirstFrames(directory);
            savesForNextRun(directory);
        } finally {
            SkinLoader.initPixmapResourcePool(1);
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("SkinPreloaderTest passed");
    }

    private static void historyRoundTrip(Path directory) throws Exception {
        Path file = directory.resolve("new-folder").resolve("history.txt");
        var history = new SkinFileHistory();
        check(history.setImages("a/日本語.luaskin", List.of("a/1 .png", "a/#2\t.png")), "first images are a change");
        check(!history.setImages("a/日本語.luaskin", List.of("a/1 .png", "a/#2\t.png")), "same images are no change");
        check(history.addFont("a/日本語.luaskin", "Internal:font/x.ttf"), "new font");
        check(!history.addFont("a/日本語.luaskin", "Internal:font/x.ttf"), "known font");
        history.setImages("b.json", List.of("b.png", "broken\nline.png"));
        history.save(file);
        history.save(file);
        try (var files = Files.list(file.getParent())) {
            check(files.count() == 1, "no temporary file is left");
        }
        var read = new SkinFileHistory();
        read.load(file);
        check(read.images("a/日本語.luaskin").equals(List.of("a/1 .png", "a/#2\t.png")), "images survive");
        check(read.fonts("a/日本語.luaskin").equals(List.of("Internal:font/x.ttf")), "fonts survive");
        check(read.images("b.json").equals(List.of("b.png")), "a path with a line break is left out");
        check(read.images("unknown").isEmpty() && read.fonts("unknown").isEmpty(), "unknown skin");
        read.setImages("b.json", List.of("c.png"));
        check(read.images("b.json").equals(List.of("c.png")), "a new load replaces the images");
    }

    private static void historyLimits() {
        var history = new SkinFileHistory();
        for (int i = 0; i <= SkinFileHistory.MAX_SKINS; i++) {
            history.setImages("skin" + i, List.of("x.png"));
            history.images("skin0");
        }
        check(!history.images("skin0").isEmpty() && history.images("skin1").isEmpty(), "the skin unused for longest goes");
        history.setImages("many", IntStream.range(0, SkinFileHistory.MAX_FILES + 5).mapToObj(i -> i + ".png").toList());
        check(history.images("many").size() == SkinFileHistory.MAX_FILES, "image limit");
        for (int i = 0; i < SkinFileHistory.MAX_FONTS + 5; i++) history.addFont("many", "f" + i);
        check(history.fonts("many").size() == SkinFileHistory.MAX_FONTS, "font limit");
    }

    private static void damagedHistory(Path directory) throws Exception {
        Path file = directory.resolve("damaged.txt");
        var history = new SkinFileHistory();
        history.load(file);
        Files.write(file, new byte[] {(byte) 0xff, (byte) 0xfe, 0, 10, 13});
        history.load(file);
        Files.writeString(file, "another format\nskin\ta\nimage\tb\n");
        history.load(file);
        check(history.images("a").isEmpty(), "an unknown format is ignored");
        Files.writeString(file, "beatoraja skin files 1\nimage\tlost\nnonsense\nfont\tlost\nskin\ta\nimage\tb\nother\tc\n");
        history.load(file);
        check(history.images("a").equals(List.of("b")) && history.fonts("a").isEmpty(), "unknown lines are skipped");
    }

    private static void preparesRecordedImages(Path directory) throws Exception {
        String used = copyImage(directory, "used.png"), missing = copyImage(directory, "missing.png");
        SkinLoader.initPixmapResourcePool(1);
        var skin = new SkinConfig(directory.resolve("play.luaskin").toString());
        SkinPreloader.prepare(skin);
        SkinPreloader.prepare(null);

        SkinPreloader.beginLoad(skin.getPath());
        SkinLoader.getTexture(used, false).dispose();
        SkinLoader.getTexture(missing, false).dispose();
        check(SkinLoader.getTexture(directory.resolve("none.png").toString(), false) == null, "no such image");
        SkinPreloader.endLoad(skin.getPath(), true);
        // Outside a skin load nothing is recorded.
        SkinLoader.getTexture(copyImage(directory, "outside.png"), false).dispose();

        Files.delete(Path.of(missing));
        SkinLoader.initPixmapResourcePool(1);
        SkinPreloader.prepare(skin);
        await(() -> SkinLoader.getResource().exists(used), "the recorded image is decoded ahead of the load");
        check(SkinLoader.getResource().size() == 1, "only existing recorded images: " + SkinLoader.getResource().size());
        var prepared = SkinLoader.getResource().getPixmap(used);
        SkinLoader.getTexture(used, false).dispose();
        check(SkinLoader.getResource().getPixmap(used) == prepared, "the load uses the prepared image");
        SkinLoader.getResource().disposeOld();
        SkinLoader.getResource().disposeOld();
        check(SkinLoader.getResource().size() == 0, "an unused prepared image is freed by age");
    }

    private static void failedLoadKeepsRecord(Path directory) throws Exception {
        String used = directory.resolve("used.png").toString();
        var skin = new SkinConfig(directory.resolve("play.luaskin").toString());
        SkinPreloader.beginLoad(skin.getPath());
        SkinPreloader.endLoad(skin.getPath(), false);
        SkinLoader.initPixmapResourcePool(1);
        SkinPreloader.prepare(skin);
        await(() -> SkinLoader.getResource().exists(used), "a failed load does not replace the record");
    }

    private static void uploadsPreparedImages(Path directory) throws Exception {
        String used = directory.resolve("used.png").toString();
        var skin = new SkinConfig(directory.resolve("play.luaskin").toString());
        SkinLoader.initPixmapResourcePool(1);
        SkinPreloader.uploadStep();
        check(SkinTextureCache.INSTANCE.preparedCount() == 0, "nothing to upload before the preparation");
        SkinPreloader.prepare(skin);
        await(() -> SkinLoader.getResource().exists(used), "decoded");
        await(() -> {
            SkinPreloader.uploadStep();
            return SkinTextureCache.INSTANCE.preparedCount() == 1;
        }, "uploaded in steps");
        var texture = SkinLoader.getTexture(used, false);
        check(SkinTextureCache.INSTANCE.preparedCount() == 0 && texture.getTextureObjectHandle() != 0, "the load takes it");
        texture.dispose();
        SkinPreloader.prepare(skin);
        for (int i = 0; i < 50; i++) SkinPreloader.uploadStep();
        check(SkinTextureCache.INSTANCE.preparedCount() == 1, "prepared again");
        SkinPreloader.finish();
        SkinPreloader.uploadStep();
        check(SkinTextureCache.INSTANCE.preparedCount() == 0, "dropped after a load that did not use it");
    }

    private static void fonts(Path directory) throws Exception {
        String font = "Internal:font/VL-Gothic-Regular.ttf";
        check(FontGeneratorPool.prepare(font) && FontGeneratorPool.prepare(font), "existing font");
        check(!FontGeneratorPool.prepare("Internal:font/none.ttf"), "missing font");
        check(!FontGeneratorPool.prepare("Nowhere:font") && !FontGeneratorPool.prepare("font"), "damaged entry");
    }

    private static void keepsFontsUntilOpened(Path directory) throws Exception {
        Path font = directory.resolve("kept.ttf");
        Files.copy(Path.of("font", "VL-Gothic-Regular.ttf"), font);
        String recorded = "Absolute:" + font;
        var first = new SkinConfig("first.luaskin");
        SkinPreloader.beginLoad(first.getPath());
        SkinPreloader.fontUsed(recorded);
        SkinPreloader.fontUsed("Absolute:" + directory.resolve("gone.ttf"));
        SkinPreloader.endLoad(first.getPath(), true);
        FontGeneratorPool.dropPrepared();
        SkinPreloader.prepare(first);
        await(() -> preparedFonts() == 1, "the existing font is read ahead");

        FontGeneratorPool.dropPrepared();
        SkinPreloader.beginLoad("open.luaskin");
        SkinPreloader.endLoad("open.luaskin", false);
        var open = FontGeneratorPool.acquire("font/VL-Gothic-Regular.ttf");
        check(FontGeneratorPool.prepare(recorded) && preparedFonts() == 0, "contents that are open now are not kept twice");
        open.dispose();

        SkinPreloader.fontKeepMillis = 100;
        SkinPreloader.finish();
        SkinPreloader.prepare(first);
        await(() -> preparedFonts() == 1, "read again for the next preparation");
        Thread.sleep(300);
        check(preparedFonts() == 1, "the cleanup of an earlier load leaves a newer preparation alone");
        SkinPreloader.finish();
        check(preparedFonts() == 1, "fonts are opened after the load, so they are kept for a moment");
        await(() -> preparedFonts() == 0, "and let go afterwards");
    }

    private static void waitsForFirstFrames(Path directory) throws Exception {
        SkinPreloader.fontKeepMillis = 60_000;
        var opening = new SkinConfig("first.luaskin");
        String used = directory.resolve("used.png").toString();
        var next = new SkinConfig(directory.resolve("play.luaskin").toString());
        SkinLoader.initPixmapResourcePool(1);
        SkinPreloader.prepare(opening);
        await(() -> preparedFonts() == 1, "the opening screen's font");
        SkinPreloader.finish();
        SkinPreloader.prepareAfterFirstFrames(next);
        SkinPreloader.uploadStep();
        SkinPreloader.uploadStep();
        Thread.sleep(100);
        check(preparedFonts() == 1, "the opening screen can still take its fonts");
        check(!SkinLoader.getResource().exists(used), "nothing is decoded during the first frames");
        SkinPreloader.uploadStep();
        check(preparedFonts() == 0, "then the next skin is prepared");
        await(() -> SkinLoader.getResource().exists(used), "and its images are decoded");

        SkinLoader.initPixmapResourcePool(1);
        SkinPreloader.prepareAfterFirstFrames(next);
        SkinPreloader.finish();
        for (int i = 0; i < 5; i++) SkinPreloader.uploadStep();
        Thread.sleep(100);
        check(!SkinLoader.getResource().exists(used), "a screen left at once prepares nothing");
    }

    private static int preparedFonts() {
        return FontGeneratorPool.preparedCount();
    }

    private static void savesForNextRun(Path directory) throws Exception {
        Path file = directory.resolve("saved.txt");
        SkinPreloader.open(file);
        SkinPreloader.beginLoad("next.luaskin");
        SkinPreloader.imageUsed("next.png");
        SkinPreloader.endLoad("next.luaskin", true);
        FontGeneratorPool.acquire("font/VL-Gothic-Regular.ttf").dispose();
        await(() -> Files.exists(file), "the record is saved");
        var read = new SkinFileHistory();
        read.load(file);
        check(read.images("next.luaskin").equals(List.of("next.png")), "saved images");
        check(read.fonts("next.luaskin").equals(List.of("Internal:font/VL-Gothic-Regular.ttf")),
                "a font opened after the load belongs to that skin: " + new ArrayList<>(read.fonts("next.luaskin")));
    }

    private static String copyImage(Path directory, String name) throws Exception {
        Path copy = directory.resolve(name);
        Files.copy(IMAGE, copy);
        return copy.toString();
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError(message);
            Thread.sleep(5);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

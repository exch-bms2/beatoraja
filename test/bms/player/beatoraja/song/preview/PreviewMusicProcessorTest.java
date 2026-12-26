package bms.player.beatoraja.song.preview;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.lang.reflect.Proxy;
import java.util.HashMap;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.song.archive.SongArchives;
import bms.player.beatoraja.audio.Mp3CompatibilityTest;

/** Preview resolution tests using real local, ZIP and RAR4 resources, without audio hardware. */
public final class PreviewMusicProcessorTest {
    private PreviewMusicProcessorTest() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("beatoraja-preview-test-");
        try {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            for (String name : new String[] {"chart.bms", "exact.wav", "exact.ogg", "ogg/preview.ogg",
                    "mp3/preview.mp3", "flac/preview.flac", "wav/preview.wav", "order/preview.flac",
                    "order/preview.ogg", "order/preview.mp3", "extensionless/preview.ogg",
                    "sounds.v1/preview space.ogg", "PREVIEW.OGG"}) {
                entries.put("set/" + name, name.getBytes(StandardCharsets.UTF_8));
            }
            entries.put("set/mp3/preview.mp3", Mp3CompatibilityTest.fixture("tone-48000-2.mp3"));
            for (var entry : entries.entrySet()) {
                Path path = root.resolve("local").resolve(entry.getKey());
                Files.createDirectories(path.getParent());
                Files.write(path, entry.getValue());
            }
            verify(root.resolve("local/set/chart.bms"), entries, false);
            Path zip = root.resolve("song.zip");
            writeZip(zip, entries);
            Path rar = root.resolve("song.rar");
            writeRar(rar, entries);
            for (Path archive : new Path[] {zip, rar}) {
                verify(SongArchives.virtualPath(archive, "set/chart.bms"), entries, true);
                verify(SongArchives.virtualPath(archive, "set/chart.bms", "set"), entries, true);
            }
            ignoresCaseInArchive(root.resolve("case.zip"));
            extractsChartAudio(root);
            stopsEverySound(root.resolve("local/set/chart.bms"));
            keepsPreviewOnDecision(root.resolve("local/set"));
            keepsFolderPreview(root.resolve("local/set"), Config.SongPreview.LOOP);
            keepsFolderPreview(root.resolve("local/set"), Config.SongPreview.ONCE);
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
        System.out.println("PreviewMusicProcessorTest passed (local/ZIP/RAR4, exact/fallback/missing, no extraction)");
    }

    private static void verify(Path chart, Map<String, byte[]> entries, boolean archived) throws Exception {
        assertPreview(chart, "exact.wav", "exact.wav", entries, archived);
        assertPreview(chart, "exact.ogg", "exact.ogg", entries, archived);
        assertPreview(chart, "ogg/preview.wav", "ogg/preview.ogg", entries, archived);
        assertPreview(chart, "mp3/preview.wav", "mp3/preview.mp3", entries, archived);
        assertPreview(chart, "flac/preview.wav", "flac/preview.flac", entries, archived);
        assertPreview(chart, "wav/preview.ogg", "wav/preview.wav", entries, archived);
        assertPreview(chart, "order/preview.wav", "order/preview.flac", entries, archived);
        assertPreview(chart, "extensionless/preview", "extensionless/preview.ogg", entries, archived);
        assertPreview(chart, "sounds.v1/preview space.wav", "sounds.v1/preview space.ogg", entries, archived);
        assertPreview(chart, "PREVIEW.OGG", "PREVIEW.OGG", entries, archived);
        for (String missing : new String[] {"missing.wav", "", null}) {
            SongData song = song(chart, missing);
            check(PreviewMusicProcessor.resolvePreviewResource(song) == null, "No preview: " + missing);
        }
        check(PreviewMusicProcessor.resolvePreviewResource(null) == null, "No selected song");
    }

    /** Generators receive only the chart and the audio around it, within a size limit and until cancelled. */
    private static void ignoresCaseInArchive(Path zip) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (String name : new String[] {"chart.bms", "Fx/Kick.OGG"}) entries.put(name, new byte[] {1});
        writeZip(zip, entries);
        SongData song = new SongData();
        song.setPath(SongArchives.virtualPath(zip, "chart.bms").toString());
        song.setPreview("fx/kick.ogg");
        check("Kick.OGG".equals(PreviewMusicProcessor.resolvePreviewResource(song).name()), "Name case in archive");
    }

    private static void extractsChartAudio(Path root) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (String name : new String[] {"set/chart.bms", "set/other.bms", "set/a.wav", "set/sub/b.OGG", "set/movie.mp4",
                "set/jacket.png", "set2/c.wav", "top.wav"})
            entries.put(name, name.getBytes(StandardCharsets.UTF_8));
        Path zip = root.resolve("audio.zip"), rar = root.resolve("audio.rar");
        writeZip(zip, entries);
        writeRar(rar, entries);
        for (Path archive : new Path[] {zip, rar}) {
            for (Path chart : new Path[] {SongArchives.virtualPath(archive, "set/chart.bms"),
                    SongArchives.virtualPath(archive, "set/chart.bms", "set")}) {
                Path target = Files.createTempDirectory(root, "extracted-");
                Path extracted = SongArchives.extractChartWithAudio(chart, target, 1 << 20, () -> true);
                check(extracted.equals(target.resolve("set/chart.bms")), "Extracted chart location");
                try (var files = Files.walk(target)) {
                    var names = files.filter(Files::isRegularFile)
                            .map(file -> target.relativize(file).toString().replace('\\', '/')).sorted().toList();
                    check(names.equals(java.util.List.of("set/a.wav", "set/chart.bms", "set/sub/b.OGG")), "Extracted: " + names);
                    for (String name : names)
                        check(Arrays.equals(Files.readAllBytes(target.resolve(name)), entries.get(name)), "Bytes: " + name);
                }
            }
            Path chart = SongArchives.virtualPath(archive, "set/chart.bms");
            fails("too large", () -> SongArchives.extractChartWithAudio(chart, Files.createTempDirectory(root, "limit-"), 20, () -> true));
            fails("cancelled", () -> SongArchives.extractChartWithAudio(chart, Files.createTempDirectory(root, "cancel-"), 1 << 20, () -> false));
            fails("does not exist", () -> SongArchives.extractChartWithAudio(SongArchives.virtualPath(archive, "set/none.bms"),
                    Files.createTempDirectory(root, "missing-"), 1 << 20, () -> true));
        }
    }

    private static void fails(String reason, java.util.concurrent.Callable<?> action) throws Exception {
        try {
            action.call();
        } catch (IOException e) {
            check(String.valueOf(e.getMessage()).contains(reason), "Expected " + reason + ": " + e);
            return;
        }
        throw new AssertionError("Expected failure: " + reason);
    }

    /** The select music loops silently behind a preview, so leaving during a preview must stop both. */
    private static void stopsEverySound(Path chart) throws Exception {
        Map<String, Integer> playing = new HashMap<>();
        var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(), new Class<?>[] {AudioDriver.class},
                (proxy, method, args) -> {
                    synchronized (playing) {
                        String name = args == null ? "" : args[0] instanceof String path ? path : "preview";
                        switch (method.getName()) {
                            case "play" -> playing.merge(name, 1, Integer::sum);
                            case "stop" -> playing.remove(name);
                            case "isPlaying" -> {
                                return playing.containsKey(name);
                            }
                            case "setVolume", "dispose" -> { }
                            default -> throw new AssertionError("Unexpected audio call: " + method.getName());
                        }
                        return null;
                    }
                });
        var config = new Config();
        config.setAudioConfig(new AudioConfig());
        var preview = new PreviewMusicProcessor(driver, config);
        preview.setDefault("select.wav");
        preview.stop(); // Leaving before anything was started is harmless.
        for (SongData song : new SongData[] {song(chart, "exact.wav"), song(chart, "exact.wav"), null}) {
            preview.start(null);
            preview.start(song);
            await(playing, song != null ? Map.of("select.wav", 1, "preview", 1) : Map.of("select.wav", 1));
            preview.stop();
            await(playing, Map.of());
        }
    }

    /** Choosing a song keeps what is audible until the screen changes, and starts nothing new. */
    private static void keepsPreviewOnDecision(Path folder) throws Exception {
        var calls = new java.util.concurrent.LinkedBlockingQueue<String>();
        var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(), new Class<?>[] {AudioDriver.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("isPlaying")) return true;
                    calls.add(method.getName() + (args[0] instanceof String ? " select" : " preview"));
                    return null;
                });
        var config = new Config();
        config.setAudioConfig(new AudioConfig());
        var song = song(folder.resolve("a.bms"), "exact.wav");
        var preview = new PreviewMusicProcessor(driver, config);
        preview.setDefault("select.wav");
        preview.selectionChanged(song);
        awaitCall(calls, "play preview");
        Thread.sleep(100);
        calls.clear();
        preview.songDecided();
        Thread.sleep(700);
        check(calls.isEmpty(), "the preview goes on after the decision: " + calls);
        preview.selectionChanged(song);
        Thread.sleep(700);
        check(calls.isEmpty(), "a chart that failed to load keeps its preview: " + calls);
        preview.songDecided();
        preview.leave();
        awaitCall(calls, "stop preview");
        awaitCall(calls, "stop select");

        calls.clear();
        var early = new PreviewMusicProcessor(driver, config);
        early.setDefault("select.wav");
        early.selectionChanged(song);
        awaitCall(calls, "play select");
        early.songDecided();
        Thread.sleep(700);
        check(!calls.contains("play preview"), "a preview still being prepared does not start: " + calls);
        early.selectionChanged(song);
        awaitCall(calls, "play preview");
        early.leave();
        early.selectionChanged(song);
        awaitCall(calls, "stop select");
        Thread.sleep(700);
        check(calls.isEmpty(), "nothing plays after leaving: " + calls);
    }

    private static void awaitCall(java.util.concurrent.BlockingQueue<String> calls, String expected) throws InterruptedException {
        long end = System.nanoTime() + 5_000_000_000L;
        for (String call; ; ) {
            call = calls.poll(Math.max(0, end - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
            check(call != null, "Expected audio call: " + expected);
            if (call.equals(expected)) return;
        }
    }

    /** Moving between charts of one song neither stops nor restarts its preview. */
    private static void keepsFolderPreview(Path folder, Config.SongPreview mode) throws Exception {
        var calls = new java.util.concurrent.LinkedBlockingQueue<String>();
        var playing = new java.util.concurrent.atomic.AtomicBoolean();
        var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(), new Class<?>[] {AudioDriver.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("isPlaying")) return playing.get();
                    boolean play = method.getName().equals("play");
                    if ((play || method.getName().equals("stop")) && !(args[0] instanceof String)) {
                        playing.set(play);
                        calls.add(method.getName());
                    }
                    return null;
                });
        var config = new Config();
        config.setAudioConfig(new AudioConfig());
        config.setSongPreview(mode);
        var preview = new PreviewMusicProcessor(driver, config);
        try {
            preview.selectionChanged(song(folder.resolve("a.bms"), "exact.wav"));
            check("play".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "first chart plays");
            Thread.sleep(100);
            for (String chart : new String[] {"b.bms", "a.bms", "c.bms"}) {
                var next = song(folder.resolve(chart), "exact.wav");
                preview.selectionChanged(next);
                Thread.sleep(500);
                check(calls.isEmpty() && preview.getSongData() == next, mode + ": " + chart + " continues: " + calls);
            }
            if (mode == Config.SongPreview.ONCE) {
                playing.set(false);
                check("stop".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "back to the select music");
                preview.selectionChanged(song(folder.resolve("a.bms"), "exact.wav"));
                check(calls.poll(700, java.util.concurrent.TimeUnit.MILLISECONDS) == null, "a finished preview does not restart");
            }
            preview.selectionChanged(song(folder.resolve("other.bms"), "exact.ogg"));
            if (mode == Config.SongPreview.LOOP)
                check("stop".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "a chart with its own preview stops it");
            check("play".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "a chart with its own preview plays");
            Thread.sleep(100);
            preview.selectionChanged(song(folder.resolve("none.bms"), ""));
            check(calls.poll(500, java.util.concurrent.TimeUnit.MILLISECONDS) == null, "a chart without a preview keeps it");
            preview.selectionChanged(song(folder.resolve("wav/d.bms"), "preview.wav"));
            check("stop".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "another song stops it");
            check("play".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "another song plays");
            preview.selectionChanged(song(folder.resolve("a.bms"), "exact.wav"));
            check("stop".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS))
                    && "play".equals(calls.poll(5, java.util.concurrent.TimeUnit.SECONDS)), "coming back plays again");
        } finally {
            preview.stop();
        }
    }

    private static void await(Map<String, Integer> playing, Map<String, Integer> expected) throws InterruptedException {
        long end = System.nanoTime() + 20_000_000_000L;
        while (true) {
            synchronized (playing) {
                if (playing.equals(expected)) return;
                check(System.nanoTime() < end, "Expected sounds " + expected + ", still playing " + playing);
            }
            Thread.sleep(5);
        }
    }

    private static void assertPreview(Path chart, String requested, String expected,
            Map<String, byte[]> entries, boolean archived) throws Exception {
        long materialized = SongResources.getMaterializedStatistics().fileCount();
        SongData song = song(chart, requested);
        var resource = PreviewMusicProcessor.resolvePreviewResource(song);
        check(resource != null, "Preview missing: " + chart + " -> " + requested);
        var expectedResource = SongResources.fromPath(chart).parent().resolve(expected);
        check(resource.cacheKey().equals(expectedResource.cacheKey()), "Preview priority/path: " + requested);
        check(resource.localPath().isEmpty() == archived, "Preserve resource kind: " + requested);
        try (var input = resource.openStream()) {
            check(Arrays.equals(input.readAllBytes(), entries.get("set/" + expected)), "Preview bytes: " + requested);
        }
        if (expected.equals("mp3/preview.mp3")) Mp3CompatibilityTest.verifyResource(resource);
        check(materialized == SongResources.getMaterializedStatistics().fileCount(), "No materialization");
        check(requested.equals(song.getPreview()), "Do not modify song metadata");
    }

    private static SongData song(Path chart, String preview) {
        var song = new SongData();
        song.setPath(chart.toString());
        song.setPreview(preview);
        return song;
    }

    static void writeZip(Path path, Map<String, byte[]> entries) throws IOException {
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (var entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }

    static void writeRar(Path path, Map<String, byte[]> entries) throws IOException {
        var out = new ByteArrayOutputStream();
        out.write(new byte[] {0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00});
        out.write(header(0x73, 0, 13).array());
        for (var entry : entries.entrySet()) {
            byte[] filename = entry.getKey().replace('/', '\\').getBytes(StandardCharsets.US_ASCII);
            byte[] data = entry.getValue();
            var block = header(0x74, 0x8000, 32 + filename.length);
            block.position(7);
            block.putInt(data.length).putInt(data.length).put((byte) 3);
            var crc = new CRC32();
            crc.update(data);
            block.putInt((int) crc.getValue()).putInt(0).put((byte) 20).put((byte) 0x30);
            block.putShort((short) filename.length).putInt(0100644).put(filename);
            updateHeaderCrc(block);
            out.write(block.array());
            out.write(data);
        }
        out.write(header(0x7b, 0x4000, 7).array());
        Files.write(path, out.toByteArray());
    }

    private static ByteBuffer header(int type, int flags, int size) {
        var block = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        block.position(2);
        block.put((byte) type).putShort((short) flags).putShort((short) size);
        updateHeaderCrc(block);
        return block;
    }

    private static void updateHeaderCrc(ByteBuffer block) {
        var crc = new CRC32();
        crc.update(block.array(), 2, block.capacity() - 2);
        block.putShort(0, (short) crc.getValue());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}

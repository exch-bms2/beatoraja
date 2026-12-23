package bms.player.beatoraja.song.preview;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.build.ExternalToolsFixture;
import bms.player.beatoraja.download.*;
import bms.player.beatoraja.song.*;
import bms.player.beatoraja.tool.*;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static bms.player.beatoraja.song.preview.BrewerIntegrationTest.*;

/** Opt-in test. All installations, fault injection, songs and state belong to this run. */
public final class ExternalToolsIntegrationTest {
    private final Path root, music, sample, cache, brewer, dripper;
    private final Config config = new Config();
    private final AtomicReference<Path> playing = new AtomicReference<>();
    private final PreviewMusicProcessor preview;
    private final String[] roots;

    private ExternalToolsIntegrationTest(Path root) throws Exception {
        this.root = root;
        // A single-JAR host has no lib directory. Each plugin must bring its dependencies.
        music = Files.createDirectory(root.resolve("music"));
        roots = new String[]{music.toString()};
        sample = root.resolve("a.wav");
        sample(sample, (byte)5);
        cache = root.resolve("cache");
        brewer = root.resolve("tools/bmsbrewer");
        dripper = root.resolve("tools/bmsdripper");
        config.setAudioConfig(new AudioConfig());
        ExternalToolsFixture.enable(config);
        var audio = (AudioDriver)Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                new Class<?>[]{AudioDriver.class}, (proxy, method, params) -> {
                    if (params != null && params[0] instanceof SongResource resource) {
                        Path file = resource.localPath().orElseThrow();
                        switch (method.getName()) {
                            case "play" -> playing.set(file);
                            case "stop" -> playing.set(null);
                            case "isPlaying" -> { return file.equals(playing.get()); }
                        }
                    }
                    return null;
                });
        preview = new PreviewMusicProcessor(audio, config, root.resolve("tools"), cache);
    }

    private static void await(BooleanSupplier condition, String message) throws Exception {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!condition.getAsBoolean()) {
            check(System.nanoTime() < limit, message);
            Thread.sleep(25);
        }
    }

    private SongData chart(String title) throws IOException {
        var song = new SongData();
        // Charts in one folder would share the first preview.
        Path folder = Files.createDirectories(root.resolve("charts").resolve(title));
        Files.write(folder.resolve("a.wav"), Files.readAllBytes(root.resolve("a.wav")));
        song.setPath(Files.writeString(folder.resolve("chart.bms"),
                "#TITLE " + title + "\n#BPM 120\n#WAV01 a.wav\n#00001:01\n").toString());
        return song;
    }

    private Path listen(SongData song) throws Exception {
        preview.selectionChanged(song);
        preview.start(song);
        await(() -> playing.get() != null, "No playback for " + song.getPath());
        Path file = playing.get();
        check(file.startsWith(cache) && Files.size(file) > 44, "Expected generated WAV");
        preview.selectionChanged(null);
        await(() -> playing.get() == null && BrewerCache.playing.isEmpty(), "Playback did not stop");
        return file;
    }

    private void scan(boolean download, boolean generate) throws Exception {
        var entries = new ToolRegistry().discover(root);
        check(entries.size() == (download ? 1 : 0) + (generate ? 1 : 0), "Discovery " + entries);
        check(ToolSettings.download(root, config).isPresent() == download, "Downloader selection");
        for (var entry : entries) {
            boolean isPreview = ToolSettings.compatible(entry.tool(),true);
            check(isPreview ? generate : download, "Unexpected " + entry);
            ToolSettings.check(entry.tool(), isPreview, roots, "fast");
        }
    }

    private SongDownloadService start() {
        var manifest = new DownloaderManifest(ToolSettings.download(root, config).orElseThrow());
        var service = new SongDownloadService(manifest, () -> roots, "0.9.0");
        service.start();
        return service;
    }

    private static void request(SongDownloadService service, ExternalToolsFixture source) throws Exception {
        var request = DownloadRequest.of(source.song, null);
        check(service.submit(request) == SongDownloadService.SubmitResult.QUEUED, "Submit");
        check(service.submit(request) == SongDownloadService.SubmitResult.ALREADY_QUEUED, "Duplicate accepted");
        if (!source.requested.await(15, TimeUnit.SECONDS))
            throw new AssertionError("Missing HTTP request " + service.drainEvents());
    }

    private static SongDownloadService.Event result(SongDownloadService service) throws Exception {
        var events = new ArrayList<SongDownloadService.Event>();
        await(() -> {
            for (var event : service.drainEvents()) {
                if (event instanceof SongDownloadService.Notice) continue;
                events.add(event);
            }
            return !events.isEmpty();
        }, "No terminal event");
        check(events.size() == 1, "Duplicate notifications " + events);
        return events.get(0);
    }

    private void crashAndRecover() throws Exception {
        try (var service = start(); var first = new ExternalToolsFixture(sample, "Interrupted", null);
                var next = new ExternalToolsFixture(sample, "Recovered", null)) {
            request(service, first);
            var listener = root.resolve("dripper-home/library-listener.json");
            long pid = BrewerClient.JSON.readTree(listener.toFile()).path("pid").asLong();
            var child = ProcessHandle.current().children().filter(p -> p.pid() == pid).findFirst().orElseThrow();
            check(child.destroyForcibly(), "Cannot stop test Dripper");
            var event = result(service);
            check(event instanceof SongDownloadService.Failed failure
                    && failure.error().code == DownloaderException.HOST_CRASHED, "Crash " + event);
            first.release();
            listen(chart("after-crash"));
            request(service, next);
            listen(chart("while-downloading"));
            check(service.isActive(next.song), "Download ended early");
            next.release();
            var completed = result(service);
            check(completed instanceof SongDownloadService.Completed, "Recovery " + completed);
            var folders = ((SongDownloadService.Completed)completed).folders();
            check(folders.size() == 1 && first.requests.get() == 1 && next.requests.get() == 1, "Unexpected retry");
            var db = new SQLiteSongDatabaseAccessor(root.resolve("songdata.db").toString(), roots);
            db.updateSongDatas(folders.get(0), roots, false, null);
            var rows = db.getSongDatas(new String[]{next.song.getSha256()});
            check(rows.length == 1, "DB registration");
            listen(rows[0]);
        }
        System.out.println("PASS Dripper crash, restart, concurrent playback, downloaded chart playback");
    }

    private void faults() throws Exception {
        for (String mode : List.of("exit", "hang")) {
            Path manifest = brewer.resolve("tool.json");
            byte[] original = Files.readAllBytes(manifest);
            try (var service = start(); var source = new ExternalToolsFixture(sample, mode, null)) {
                Path marker = ExternalToolsFixture.inject(brewer, mode, root.resolve(mode));
                request(service, source);
                preview.start(chart(mode));
                await(() -> Files.exists(marker), "Brewer fault not triggered");
                source.release();
                check(result(service) instanceof SongDownloadService.Completed, "Brewer blocked download");
                preview.selectionChanged(null);
                check(playing.get() == null, "Unexpected playback");
            } finally {
                Files.write(manifest, original);
            }
            await(ExternalToolsIntegrationTest::noChildren, "Leaked " + mode);
            listen(chart(mode));
        }
        Path manifest = dripper.resolve("tool.json");
        byte[] original = Files.readAllBytes(manifest);
        try {
            Path marker = ExternalToolsFixture.inject(dripper, "hang", root.resolve("dripper-hang"));
            try (var service = start()) {
                await(() -> Files.exists(marker), "Dripper fault not triggered");
                listen(chart("dripper-hung"));
                check(service.isAvailable(), "Service unexpectedly disabled");
            }
        } finally {
            Files.write(manifest, original);
        }
        preview.stop();
        await(ExternalToolsIntegrationTest::noChildren, "Leaked downloader or preview after screen exit");
        System.out.println("PASS Brewer exit/hang, Dripper hang and recovery");
    }

    private static boolean noChildren() {
        return ProcessHandle.current().children().noneMatch(ProcessHandle::isAlive);
    }

    private void install(String id) throws Exception {
        ExternalToolsFixture.install(root, id, Path.of(System.getProperty(id + "Zip")));
    }

    private void legacy(SongData song, Path cached) throws Exception {
        Path oldDripper = root.resolve("downloader/bmsdripper");
        Files.move(brewer, root.resolve("v1"));
        Files.move(dripper, root.resolve("plugin"));
        ExternalToolsFixture.install(root, "bmsbrewer", Path.of(System.getProperty("legacyBrewerZip")),
                "bmsbrewer-0.9.1/", true);
        ExternalToolsFixture.install(root, "bmsdripper", Path.of(System.getProperty("legacyDripperZip")),
                "bmsdripper/", true);
        check(ToolSettings.download(root, config).isEmpty(), "Unexpected legacy selection");
        config.setDownloader("bmsdripper");
        scan(false, true);
        Path previous = listen(song);
        check(!previous.equals(cached), "Version cache collision");
        Files.move(brewer, root.resolve("v0"));
        Files.move(root.resolve("v1"), brewer);
        Files.move(root.resolve("plugin"), dripper);
        check(ToolSettings.download(root, config).isPresent(), "Selected plugin missing");
        Files.move(oldDripper, root.resolve("old-dripper"));
        ExternalToolsFixture.enable(config);
        scan(true, true);
        check(cached.equals(listen(song)), "Upgrade cache");
        Files.move(brewer, root.resolve("v1"));
        Files.move(dripper, root.resolve("plugin"));
        Files.move(root.resolve("old-dripper"), oldDripper);
        Files.move(root.resolve("v0"), brewer);
        config.setDownloader("bmsdripper");
        scan(false, true);
        check(previous.equals(listen(song)), "Rollback cache");
        System.out.println("PASS Brewer rollback and ignored legacy downloader");
    }

    private long installation(SongData song) throws Exception {
        Path history = root.resolve("dripper-home/history.db");
        check(Files.isRegularFile(history), "Missing history");
        try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + history);
                var query = db.prepareStatement("SELECT installation_id, directory, relative_path FROM charts "
                        + "JOIN installations ON installations.id = installation_id WHERE sha256 = ?")) {
            query.setString(1, song.getSha256());
            try (var rows = query.executeQuery()) {
                check(rows.next(), "Missing download");
                long id = rows.getLong(1);
                Path chart = Path.of(rows.getString(2)).resolve(rows.getString(3)).toRealPath();
                check(chart.startsWith(music) && Files.isRegularFile(chart) && !rows.next(), "Invalid installation");
                return id;
            }
        }
    }

    private void alternateProvider(SongData song, Path original) throws Exception {
        Path alternate = root.resolve("tools/alternate");
        Path manifest = alternate.resolve("tool.json");
        preview.stop();
        await(ExternalToolsIntegrationTest::noChildren, "Provider still active before relocation");
        Files.move(brewer, alternate);
        byte[] saved = Files.readAllBytes(manifest);
        var data = (com.fasterxml.jackson.databind.node.ObjectNode) BrewerClient.JSON.readTree(saved);
        data.put("id","alternate").put("name","Alternate").put("lifecycle","on-demand");
        Files.write(manifest,BrewerClient.JSON.writeValueAsBytes(data));
        scan(false,true);
        config.selectPreview("alternate",config.getPreviewMode());
        check(config.isPreviewGenerationEnabled(),"Selected provider disabled");
        Path other = listen(song);
        check(other.startsWith(cache.resolve("alternate")) && original.startsWith(cache.resolve("bmsbrewer")),
                "Provider cache collision");
        BrewerCache.clear(cache.resolve("alternate"));
        check(!Files.exists(other) && Files.exists(original),"Cache clear crossed providers");
        config.selectPreview("bmsbrewer",config.getPreviewMode());
        preview.selectionChanged(null);
        await(ExternalToolsIntegrationTest::noChildren, "Alternate provider still active after switch");
        Files.write(manifest,saved);
        Files.move(alternate,brewer);
        check(original.equals(listen(song)),"Cache not reused after switch");
        System.out.println("PASS alternate preview provider, selections and isolated cache");
    }

    private void run() throws Exception {
        scan(false, false);
        install("bmsbrewer");
        scan(false, true);
        var song = chart("local");
        Path cached = listen(song);
        var modified = Files.getLastModifiedTime(cached);
        alternateProvider(song,cached);
        install("bmsdripper");
        scan(true, true);
        config.setDownloader("");
        check(ToolSettings.download(root, config).isEmpty(), "Downloader disabled");
        listen(chart("preview-only"));
        ExternalToolsFixture.enable(config);
        config.setBmsBrewerEnabled(false);
        try (var service = start(); var source = new ExternalToolsFixture(sample, "Download only", null)) {
            request(service, source);
            preview.start(chart("disabled"));
            source.release();
            check(result(service) instanceof SongDownloadService.Completed && playing.get() == null, "Preview disabled");
            preview.selectionChanged(null);
        }
        ExternalToolsFixture.enable(config);
        System.out.println("PASS discovery and independent selection");
        crashAndRecover();
        faults();
        Files.move(brewer, root.resolve("saved-brewer"));
        scan(true, false);
        SongData saved;
        try (var service = start(); var source = new ExternalToolsFixture(sample, "Standalone", null)) {
            request(service, source);
            source.release();
            check(result(service) instanceof SongDownloadService.Completed, "Standalone download");
            saved = source.song;
        }
        long id = installation(saved);
        Files.move(dripper, root.resolve("saved-dripper"));
        scan(false, false);
        install("bmsdripper");
        install("bmsbrewer");
        scan(true, true);
        check(cached.equals(listen(song)), "Reinstall lost cache");
        Files.move(brewer, root.resolve("replacement-brewer"));
        Files.move(dripper, root.resolve("replacement-dripper"));
        Files.move(root.resolve("saved-brewer"), brewer);
        Files.move(root.resolve("saved-dripper"), dripper);
        scan(true, true);
        check(cached.equals(listen(song)), "Restore lost cache");
        if (System.getProperty("legacyBrewerZip") != null) legacy(song, cached);
        check(installation(saved) == id, "Reinstall changed download history");
        check(modified.equals(Files.getLastModifiedTime(cached)), "Unexpected WAV rewrite");
        System.out.println("PASS removal, reinstall, restore and cache reuse");
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("external tools ").toRealPath();
        System.out.println("Temporary host " + root);
        var test = new ExternalToolsIntegrationTest(root);
        try { test.run(); }
        finally { test.preview.stop(); }
        await(ExternalToolsIntegrationTest::noChildren, "Leaked tool processes");
        try (var files = Files.walk(root)) {
            for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
        }
    }
}

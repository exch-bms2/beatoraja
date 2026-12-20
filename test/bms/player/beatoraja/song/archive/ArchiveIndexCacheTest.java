package bms.player.beatoraja.song.archive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.song.ResourceCheck;
import bms.player.beatoraja.song.ResourceChecker;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.TestFiles;

/** Existence checks in an archive share one index read without changing their results. */
public final class ArchiveIndexCacheTest {
    private static final int SOUNDS = 200;

    private ArchiveIndexCacheTest() {
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("beatoraja-archive-index-");
        try {
            verifyCache(Files.createDirectory(root.resolve("cache")));
            for (String extension : List.of("ZIP", "RAR")) {
                verifyExistence(Files.createDirectory(root.resolve(extension + "-exists")), extension);
                for (boolean collapsed : new boolean[] {false, true}) {
                    verifyUpdate(Files.createDirectory(root.resolve(extension + "-" + collapsed)), extension, collapsed);
                }
            }
        } finally {
            TestFiles.deleteTree(root);
        }
        System.out.println("ArchiveIndexCacheTest passed");
    }

    private static void verifyCache(Path root) throws Exception {
        var reads = new AtomicInteger();
        // The "index" of these files is their own text, one name per line.
        var cache = new ArchiveIndexCache(2, archive -> {
            reads.incrementAndGet();
            return Files.readAllLines(archive);
        });
        Path a = Files.writeString(root.resolve("a"), "one");
        Path b = Files.writeString(root.resolve("b"), "two");
        Path c = Files.writeString(root.resolve("c"), "three");

        var failures = new ConcurrentLinkedQueue<Throwable>();
        List<Thread> threads = IntStream.range(0, 16).mapToObj(i -> new Thread(() -> {
            try {
                check(cache.entries(a).equals(Set.of("one")), "Concurrent lookup");
            } catch (Throwable e) {
                failures.add(e);
            }
        })).toList();
        threads.forEach(Thread::start);
        for (Thread thread : threads) thread.join();
        check(failures.isEmpty(), "Concurrent lookups: " + failures);
        check(reads.get() == 1, "Concurrent first lookups share one read: " + reads);

        FileTime modified = Files.getLastModifiedTime(a);
        Files.writeString(a, "longer");
        Files.setLastModifiedTime(a, modified);
        check(cache.entries(a).equals(Set.of("longer")), "Another size is read again");
        Files.writeString(a, "LONGER");
        Files.setLastModifiedTime(a, FileTime.fromMillis(modified.toMillis() + 2000));
        check(cache.entries(a).equals(Set.of("LONGER")), "Another modification time is read again");
        check(reads.get() == 3, "One read per version: " + reads);

        cache.entries(b);
        cache.entries(a);
        cache.entries(c);
        check(reads.get() == 5, "Least recently used archive is dropped: " + reads);
        cache.entries(a);
        check(reads.get() == 5, "Recently used archive is kept: " + reads);
        cache.entries(b);
        check(reads.get() == 6, "Dropped archive is read again: " + reads);

        Files.delete(a);
        expectIOException(() -> cache.entries(a), "Deleted archive is not answered from the cache");
    }

    private static void verifyExistence(Path root, String extension) throws Exception {
        Path archive = root.resolve("song." + extension);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("set/chart.bms", bytes("x"));
        entries.put("set/Key.wav", bytes("x"));
        entries.put("set/se/kick.ogg", bytes("x"));
        SongArchiveDepthTest.writeArchive(archive, entries);

        for (Path chart : List.of(SongArchives.virtualPath(archive, "set/chart.bms"),
                SongArchives.virtualPath(archive, "set/chart.bms", "set"))) {
            SongResource directory = SongResources.fromPath(chart).parent();
            check(directory.resolve("Key.wav").exists(), "Entry: " + chart);
            check(!directory.resolve("key.wav").exists(), "Names stay case sensitive: " + chart);
            check(directory.resolve("se/kick.ogg").exists() && directory.resolve("se\\kick.ogg").exists(),
                    "Subfolder with either separator: " + chart);
            check(!directory.resolve("se").exists() && !directory.resolve("kick.ogg").exists(),
                    "Folders and other folders' files are not entries: " + chart);
            check(directory.exists() && directory.resolve("se/kick.ogg").parent().exists(), "Folder: " + chart);
        }

        SongResource directory = SongResources.fromPath(SongArchives.virtualPath(archive, "set/chart.bms")).parent();
        entries.remove("set/Key.wav");
        entries.put("set/new.wav", bytes("x"));
        SongArchiveDepthTest.writeArchive(archive, entries);
        Files.setLastModifiedTime(archive, FileTime.fromMillis(1_000_000_000_000L));
        check(!directory.resolve("Key.wav").exists() && directory.resolve("new.wav").exists(),
                "Replaced archive is read again");
        Files.delete(archive);
        expectIOException(() -> directory.resolve("new.wav").exists(), "Deleted archive");
    }

    private static void verifyUpdate(Path root, String extension, boolean collapsed) throws Exception {
        Path songs = Files.createDirectory(root.resolve("songs"));
        Path archive = songs.resolve("song." + extension);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Map<String, byte[]> charts = new LinkedHashMap<>();
        for (int i = 0; i < 6; i++) charts.put("set/chart" + i + ".bms", chart("Chart " + i));
        if (!collapsed) charts.put("root.bms", chart("Root chart"));
        entries.putAll(charts);
        // Every third sound is missing, the others are found through a fallback extension.
        for (int i = 1; i <= SOUNDS; i++) {
            if (i % 3 != 0) entries.put("set/se/" + i + ".ogg", bytes("x"));
        }
        entries.put("set/BGA.png", bytes("x"));
        entries.put("set/movie.mp4", bytes("x"));
        SongArchiveDepthTest.writeArchive(archive, entries);
        Files.setLastModifiedTime(archive, FileTime.fromMillis(1_000_000_000_000L));

        String[] roots = {songs.toString()};
        var db = new SQLiteSongDatabaseAccessor(root.resolve("songdata.db").toString(), roots, null,
                SQLiteSongDatabaseAccessor.SongUpdaterType.BATCHED, true);
        long before = SongArchives.indexReadCount();
        db.updateSongDatas(null, roots, true, null);
        long reads = SongArchives.indexReadCount() - before;
        check(reads == 2, "Full update reads the index once to scan and once to check: " + reads);
        verifyChecks(db, archive, charts, collapsed);

        before = SongArchives.indexReadCount();
        db.updateSongDatas(null, roots, false, null);
        reads = SongArchives.indexReadCount() - before;
        check(reads == 1, "Unchanged archive is only scanned: " + reads);

        // A replaced archive must not be checked against the old index.
        for (int i = 1; i <= SOUNDS; i++) entries.put("set/se/" + i + ".ogg", bytes("x"));
        SongArchiveDepthTest.writeArchive(archive, entries);
        Files.setLastModifiedTime(archive, FileTime.fromMillis(1_000_000_010_000L));
        before = SongArchives.indexReadCount();
        db.updateSongDatas(null, roots, false, null);
        reads = SongArchives.indexReadCount() - before;
        check(reads == 2, "Replaced archive is read again once: " + reads);
        verifyChecks(db, archive, charts, collapsed);
        check(!song(db, archive, "set/chart0.bms", collapsed).hasMissingSound(), "Added sounds are found");
    }

    /** Compares the stored results with checks that read the index for every candidate name. */
    private static void verifyChecks(SQLiteSongDatabaseAccessor db, Path archive, Map<String, byte[]> charts,
            boolean collapsed) throws Exception {
        for (var chart : charts.entrySet()) {
            String folder = chart.getKey().contains("/") ? "set/" : "";
            Set<String> names = Set.copyOf(SongArchives.listEntries(archive));
            ResourceResolver.Lookup uncached = name -> names.stream()
                    .anyMatch(entry -> entry.equalsIgnoreCase(folder + name.replace('\\', '/')));
            BMSModel model = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(chart.getValue(), false, null);
            ResourceCheck expected = ResourceChecker.check(model, uncached);
            SongData song = song(db, archive, chart.getKey(), collapsed);
            check(song.getContent() == expected.applyContent(song.getContent()), "Content: " + chart.getKey());
            // Both BGA.bmp and bga.bmp resolve to set/BGA.png. The root chart has no images.
            check(song.isResourceChecked() && song.hasMissingBGA() == folder.isEmpty(),
                    "Case-insensitive BGA fallback: " + chart.getKey());
            ResourceCheck actual = db.getResourceCheck(song.getPath());
            if (expected.isComplete()) {
                check(actual == null, "Complete charts have no missing-file row: " + chart.getKey());
                continue;
            }
            check(actual != null && actual.getSoundEvents() == expected.getSoundEvents()
                    && actual.getSoundMissingEvents() == expected.getSoundMissingEvents()
                    && actual.getBgaRefs() == expected.getBgaRefs() && actual.getBgaMissing() == expected.getBgaMissing()
                    && actual.toJson().equals(expected.toJson()), "Stored check: " + chart.getKey());
        }
    }

    private static SongData song(SQLiteSongDatabaseAccessor db, Path archive, String entry, boolean collapsed) {
        SongData[] songs = db.getSongDatas("path",
                SongArchives.virtualPath(archive, entry, collapsed ? "set" : null).toString());
        check(songs.length == 1, "Registered chart: " + entry);
        return songs[0];
    }

    private static byte[] chart(String title) {
        var text = new StringBuilder("#PLAYER 1\n#TITLE " + title + "\n#ARTIST Test\n#BPM 120\n#PLAYLEVEL 1\n#TOTAL 100\n"
                + "#BMP01 BGA.bmp\n#BMP02 bga.bmp\n#BMP03 movie.mpg\n#00104:010203\n");
        for (int i = 1; i <= SOUNDS; i++) {
            String id = (Integer.toString(36 + i, 36)).toUpperCase(java.util.Locale.ROOT);
            text.append("#WAV").append(id).append(" se\\").append(i).append(".wav\n");
            text.append(String.format("#%03d01:%s\n", i, id));
        }
        return bytes(text.toString());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void expectIOException(Action action, String message) throws Exception {
        try {
            action.run();
        } catch (IOException expected) {
            return;
        }
        throw new AssertionError(message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

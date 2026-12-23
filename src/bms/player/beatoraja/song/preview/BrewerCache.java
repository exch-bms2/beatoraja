package bms.player.beatoraja.song.preview;

import bms.player.beatoraja.song.archive.SongArchives;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.*;
import static bms.player.beatoraja.song.preview.BrewerClient.*;

/** Owned by the single preview worker. Cache records are published only after WAV and inputs pass validation. */
public final class BrewerCache {
    private static final long MAX_SOURCE = 1L<<30, KEEP_FREE = 256L<<20, STALE_SOURCE = 3_600_000;
    private final long budget;
    static final Set<Path> playing = ConcurrentHashMap.newKeySet();
    private final Path root;
    /** Covers the 400 ms playback deadline of a preview generated ahead of it. */
    private static final long RECENT = 500_000_000L;
    /** File checks mostly wait for the file system, one call at a time. */
    private static final int CHECKS = Math.max(1,Math.min(4,Runtime.getRuntime().availableProcessors()-1));
    private static final ThreadPoolExecutor checker = new ThreadPoolExecutor(CHECKS,CHECKS,10,TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(),job -> {
                Thread thread = new Thread(job,"Preview check");
                thread.setPriority(Thread.MIN_PRIORITY);
                thread.setDaemon(true);
                return thread;
            });
    static { checker.allowCoreThreadTimeOut(true); }
    private Path generated;
    private long validatedAt;

    BrewerCache(Path directory) throws IOException {
        this(directory,512);
    }

    BrewerCache(Path directory, int cacheMiB) throws IOException {
        budget = (long)cacheMiB << 20;
        Path path = directory.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(path) || Files.isSymbolicLink(path.getParent()))
            throw new IOException("Linked preview cache: " + path);
        root = Files.createDirectories(path).toRealPath();
    }

    /** Only remove complete generated entries and folder records, never jobs, user files or playing audio. */
    public static void clear(Path directory) throws IOException {
        if (!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(directory.getParent())) return;
        var cache = new BrewerCache(directory,0);
        cache.prune(0,null);
        if (Files.isDirectory(cache.folders(),LinkOption.NOFOLLOW_LINKS)) removeTree(cache.folders());
    }

    private Path folders() {
        return root.resolve("folders");
    }

    /** Names the chart whose preview all charts in the folder share. The preview itself is validated as usual. */
    private Path folderRecord(Path chart) throws IOException, GeneralSecurityException {
        String folder;
        if (SongArchives.isVirtualPath(chart)) {
            String entry = SongArchives.entryName(chart);
            folder = SongArchives.archivePath(chart).toRealPath() + "!/" + entry.substring(0,entry.lastIndexOf('/')+1);
        } else folder = chart.toRealPath().getParent().toString();
        return folders().resolve(digest(folder.getBytes(StandardCharsets.UTF_8)));
    }

    /** Another chart in the same folder which already has a preview, or null. */
    Path sibling(Path chart) throws IOException, GeneralSecurityException {
        Path record = folderRecord(chart);
        if (!Files.isRegularFile(record,LinkOption.NOFOLLOW_LINKS) || Files.size(record)>LIMIT) return null;
        try {
            Path sibling = Path.of(Files.readString(record));
            boolean exists = SongArchives.isVirtualPath(sibling) || Files.isRegularFile(sibling);
            return exists && !sibling.equals(chart) && record.equals(folderRecord(sibling)) ? sibling : null;
        } catch (IOException | InvalidPathException broken) {
            return null;
        }
    }

    void remember(Path chart) throws IOException, GeneralSecurityException {
        if (!Files.exists(folderRecord(chart),LinkOption.NOFOLLOW_LINKS)) replace(chart);
    }

    void replace(Path chart) throws IOException, GeneralSecurityException {
        Path record = folderRecord(chart);
        Files.createDirectories(folders());
        Path next = Files.createTempFile(folders(),"new-",null);
        try {
            Files.writeString(next,chart.toString());
            Files.move(next,record,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(next);
        }
    }

    private static String digest(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    record Entry(Path audio, String mode) {}
    /** The archive file stands in for every dependency of a chart inside it. */
    private record Archived(Path archive, String entry, long size, long mtimeMillis) {
        static Archived read(Path chart) throws IOException {
            Path archive = SongArchives.archivePath(chart).toRealPath();
            require(Files.isRegularFile(archive),"Invalid archive");
            return new Archived(archive,SongArchives.entryName(chart),Files.size(archive),
                    Files.getLastModifiedTime(archive).toMillis());
        }

        boolean matches(JsonNode stamp) {
            return archive.toString().equals(stamp.path("path").textValue()) && entry.equals(stamp.path("entry").textValue())
                    && size==stamp.path("size").asLong(-1) && mtimeMillis==stamp.path("mtimeMillis").asLong(-1);
        }
    }

    /** For an archived chart, hash is null until it is extracted: cache hits only compare the archive stamp. */
    private record Input(Path chart, String hash, String version, int seconds, Archived archived) {
        String key(String mode) throws GeneralSecurityException {
            if (archived!=null) return digest(("archive\n"+archived.archive+"\n"+archived.entry+"\n"+version+"\n"
                    +mode+":auto:"+seconds+":wav").getBytes(StandardCharsets.UTF_8));
            return digest((chart+"\n"+hash+"\n"+version+"\n"+mode+":auto:"+seconds+":wav").getBytes(StandardCharsets.UTF_8));
        }
    }

    private Input input(Path input, BrewerClient client) throws Exception {
        if (SongArchives.isVirtualPath(input))
            return new Input(input,null,client.version,client.seconds,Archived.read(input));
        Path chart = input.toRealPath();
        require(Files.isRegularFile(chart) && Files.size(chart)<=8L<<20, "Invalid chart");
        return new Input(chart,digest(Files.readAllBytes(chart)),client.version,client.seconds,null);
    }

    Entry best(Path chart, BrewerClient client) throws Exception {
        return best(chart,client,"fast");
    }

    Entry best(Path chart, BrewerClient client, String minimum) throws Exception {
        Input input = input(chart,client);
        for (String mode : List.of("quality","standard","fast")) {
            Path path = lookup(input,mode);
            if (path != null) return new Entry(path,mode);
            if (mode.equals(minimum)) break;
        }
        return null;
    }

    /** This cache just generated and validated the preview, so another full check would only repeat the work. */
    boolean justValidated(Entry entry) {
        return entry.audio.equals(generated) && System.nanoTime()-validatedAt<RECENT
                && Files.isRegularFile(entry.audio,LinkOption.NOFOLLOW_LINKS);
    }

    private Path lookup(Input input, String mode) throws Exception {
        Path entry = root.resolve(input.key(mode));
        Path meta = entry.resolve("result.json");
        Path wav = entry.resolve("preview.wav");
        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
            try {
                require(Files.isRegularFile(meta, LinkOption.NOFOLLOW_LINKS) && Files.size(meta)<=LIMIT,"Invalid metadata");
                validate(input,mode,wav,JSON.readTree(meta.toFile()));
                Files.setLastModifiedTime(entry, FileTime.fromMillis(System.currentTimeMillis()));
                return wav;
            } catch (Exception stale) {
                require(!playing.contains(wav),"Stale preview still in use");
                remove(entry);
            }
        }
        return null;
    }

    Path get(Path input, BrewerClient client, BooleanSupplier active) throws Exception {
        return get(input,client,"fast",active);
    }

    private record Shared(Path audio, String sha256) {}

    private Map<String,Shared> candidates(Input input, String mode, BooleanSupplier active) throws IOException {
        var options = new LinkedHashMap<String,Shared>();
        try (var dirs = Files.newDirectoryStream(root)) {
            for (Path dir : dirs) {
                if (!active.getAsBoolean()) throw new IOException("Selection changed");
                if (options.size()>=256) break;
                if (!dir.getFileName().toString().matches("[a-f0-9]{64}") || !Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)) continue;
                Path meta=dir.resolve("result.json");
                try {
                    if (!Files.isRegularFile(meta,LinkOption.NOFOLLOW_LINKS) || Files.size(meta)>LIMIT) continue;
                    JsonNode result=JSON.readTree(meta.toFile());
                    if (!input.version.equals(result.path("generatorVersion").textValue())
                            || !mode.equals(result.path("mode").textValue())) continue;
                    String key=result.path("audioKey").asText();
                    if (key.matches("[a-f0-9]{64}"))
                        options.put(key,new Shared(dir.resolve("preview.wav"),result.path("wavSha256").asText()));
                } catch (IOException ignored) { /* A broken record cannot provide shared audio. */ }
            }
        }
        return options;
    }

    Path get(Path chart, BrewerClient client, String mode, BooleanSupplier active) throws Exception {
        Input input=input(chart,client);
        Path existing=lookup(input,mode);
        if (existing!=null) return existing;
        Path entry=root.resolve(input.key(mode));
        Path wav=entry.resolve("preview.wav");
        if (!active.getAsBoolean()) throw new IOException("Selection changed");
        var options=candidates(input,mode,active);
        Path job = Files.createTempDirectory(root,"job-");
        Path source = null;
        try {
            Input local=input;
            if (input.archived!=null) {
                client.timing.mark("extract");
                removeStaleSources();
                source=Files.createTempDirectory(root,"source-");
                long limit=Math.min(MAX_SOURCE,Files.getFileStore(root).getUsableSpace()-KEEP_FREE);
                require(limit>0,"Not enough disk space to extract the archive");
                local=input(SongArchives.extractChartWithAudio(chart,source,limit,active),client);
                client.timing.mark("extracted");
            }
            Path audio=job.resolve("preview.wav");
            var result = client.generate(local.chart,local.hash,job,mode,options.keySet(),active);
            client.timing.mark("verify");
            require(result.isObject(),"Missing result");
            if (result.path("reused").asBoolean()) {
                Shared shared=options.get(result.path("audioKey").textValue());
                require(shared!=null && !result.has("file"),"Unknown shared preview");
                if (validAudio(shared.audio,shared.sha256)) {
                    try { Files.createLink(audio,shared.audio); }
                    catch (IOException | UnsupportedOperationException unsupported) { Files.copy(shared.audio,audio); }
                    ((ObjectNode)result).put("file","preview.wav");
                } else {
                    result=client.generate(local.chart,local.hash,job,mode,Set.of(),active);
                }
            }
            require(Files.isRegularFile(audio,LinkOption.NOFOLLOW_LINKS) && Files.size(audio)<=30L*192000+44,"Invalid WAV");
            ((ObjectNode)result).put("wavSha256",digest(Files.readAllBytes(audio)));
            validate(local,mode,audio,result);
            long validated=System.nanoTime();
            if (input.archived!=null) {
                // The extracted copy disappears below. Revalidate later hits against the archive itself.
                require(input.archived.equals(Archived.read(chart)),"Archive changed");
                ((ObjectNode)result).remove(List.of("dependencies","absentDependencies"));
                ((ObjectNode)result).set("archive",JSON.valueToTree(Map.of("path",input.archived.archive.toString(),
                        "entry",input.archived.entry,"size",input.archived.size,"mtimeMillis",input.archived.mtimeMillis)));
            }
            client.timing.mark("store");
            byte[] metadata=JSON.writeValueAsBytes(result);
            require(metadata.length<=LIMIT,"Oversize metadata");
            Files.write(job.resolve("result.json"), metadata, StandardOpenOption.CREATE_NEW);
            if (!active.getAsBoolean()) throw new IOException("Selection changed");
            prune(Files.size(audio)+metadata.length,root.resolve(input.key("fast")));
            Files.move(job,entry);
            generated=wav;
            validatedAt=validated;
            client.timing.mark("stored");
            return wav;
        } finally {
            try {
                if (source!=null) removeTree(source);
            } catch (IOException | UncheckedIOException ignored) {
                // Retried by removeStaleSources. The finished preview stays usable.
            } finally {
                if (Files.isDirectory(job,LinkOption.NOFOLLOW_LINKS)) removeTree(job);
            }
        }
    }

    private static void removeTree(Path directory) throws IOException {
        try (var files = Files.walk(directory)) {
            for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    /** A killed process cannot remove its extracted songs. Leave recent ones: another instance may be using them. */
    private void removeStaleSources() throws IOException {
        long limit = System.currentTimeMillis()-STALE_SOURCE;
        try (var dirs = Files.newDirectoryStream(root,"source-*")) {
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS) || Files.getLastModifiedTime(dir).toMillis()>limit) continue;
                try { removeTree(dir); } catch (IOException | UncheckedIOException ignored) { /* Retry on the next extraction. */ }
            }
        }
    }

    private static boolean validAudio(Path audio, String hash) throws Exception {
        return Files.isRegularFile(audio,LinkOption.NOFOLLOW_LINKS) && Files.size(audio)<=30L*192000+44
                && hash.equals(digest(Files.readAllBytes(audio)));
    }

    private static void validate(Input input, String mode, Path wav, JsonNode result) throws Exception {
        Path chart=input.chart;
        require("preview.wav".equals(result.path("file").textValue()) && mode.equals(result.path("mode").textValue())
                && input.version.equals(result.path("generatorVersion").textValue()), "Unexpected preview result");
        var checks = new ArrayList<Callable<Void>>();
        checks.add(() -> { validateAudio(input,wav,result); return null; });
        if (input.archived==null) {
            require(result.path("dependencies").isArray(),"Missing dependencies");
            split(result.get("dependencies"),checks,dep -> validateDependency(chart,dep));
            // A newly added preferred sample supersedes the extension fallback.
            split(result.path("absentDependencies"),checks,missing -> {
                Path path = Path.of(missing.asText());
                require(path.isAbsolute() && path.normalize().equals(path) && path.startsWith(chart.getParent())
                        && Files.notExists(path, LinkOption.NOFOLLOW_LINKS), "Sample resolution changed");
            });
        }
        for (var check : checker.invokeAll(checks)) {
            try { check.get(); }
            catch (ExecutionException e) {
                if (e.getCause() instanceof Exception cause) throw cause;
                throw e;
            }
        }
        if (input.archived!=null) {
            require(input.archived.matches(result.path("archive")),"Archive changed");
            return;
        }
        boolean found = false;
        for (JsonNode dep : result.get("dependencies")) found |= Path.of(dep.path("path").asText()).equals(chart);
        require(found && Files.size(chart)<=8L<<20 && input.hash.equals(digest(Files.readAllBytes(chart))),"Chart changed");
    }

    private interface Check {
        void run(JsonNode item) throws Exception;
    }

    private static void split(JsonNode items, List<Callable<Void>> checks, Check check) {
        int step = Math.max(32,(items.size()+CHECKS*4-1)/(CHECKS*4));
        for (int from=0; from<items.size(); from+=step) {
            int start = from, end = Math.min(items.size(),from+step);
            checks.add(() -> {
                for (int i=start; i<end; i++) check.run(items.get(i));
                return null;
            });
        }
    }

    private static void validateDependency(Path chart, JsonNode dep) throws IOException {
        Path path = Path.of(dep.path("path").asText());
        require(path.isAbsolute() && path.startsWith(chart.getParent()) && path.equals(path.toRealPath()),"Stale dependency");
        var file = Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        require(file.isRegularFile() && file.size()==dep.path("size").asLong(-1)
                && file.lastModifiedTime().toMillis()==dep.path("mtimeMillis").asLong(-1),"Stale dependency");
    }

    private static void validateAudio(Input input, Path wav, JsonNode result) throws Exception {
        require(validAudio(wav,result.path("wavSha256").asText()),"Invalid WAV");
        try (var audio = AudioSystem.getAudioInputStream(wav.toFile())) {
            long frames = audio.getFrameLength();
            require(AudioSystem.getAudioFileFormat(wav.toFile()).getType().equals(AudioFileFormat.Type.WAVE)
                    && audio.getFormat().matches(new AudioFormat(48000,16,2,true,false))
                    && frames>0 && frames<=input.seconds*48000 && frames==Math.round(result.path("duration").asDouble()*48000)
                    && audio.transferTo(OutputStream.nullOutputStream())==frames*4,"Malformed WAV");
        }
    }

    private static void remove(Path entry) throws IOException {
        Files.deleteIfExists(entry.resolve("preview.wav"));
        Files.deleteIfExists(entry.resolve("result.json"));
        Files.deleteIfExists(entry);
    }

    private void prune(long bytes, Path keep) throws IOException {
        record Item(Path dir, long time, long size) {}
        var items = new ArrayList<Item>();
        try (var dirs = Files.newDirectoryStream(root)) {
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS) || !dir.getFileName().toString().matches("[a-f0-9]{64}")) continue;
                Path audio = dir.resolve("preview.wav"), meta = dir.resolve("result.json");
                if (!Files.isRegularFile(audio,LinkOption.NOFOLLOW_LINKS) || !Files.isRegularFile(meta,LinkOption.NOFOLLOW_LINKS)) continue;
                long size = Files.size(audio)+Files.size(meta);
                items.add(new Item(dir,Files.getLastModifiedTime(dir).toMillis(),size));
                bytes += size;
            }
        }
        items.sort(Comparator.comparingLong(Item::time));
        for (Item item : items) {
            if (bytes<=budget) return;
            if (item.dir.equals(keep) || playing.contains(item.dir.resolve("preview.wav"))) continue;
            remove(item.dir);
            bytes -= item.size;
        }
        require(bytes<=budget,"Preview cache full");
    }
}

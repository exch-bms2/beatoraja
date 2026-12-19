package bms.player.beatoraja.select;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.*;
import static bms.player.beatoraja.select.BrewerClient.*;

/** Owned by the single preview worker. Cache records are published only after WAV and inputs pass validation. */
public final class BrewerCache {
    private final long budget;
    static final Set<Path> playing = ConcurrentHashMap.newKeySet();
    private final Path root;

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

    /** Only remove complete generated entries, never jobs, user files or playing audio. */
    public static void clear(Path directory) throws IOException {
        if (!Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(directory.getParent())) return;
        new BrewerCache(directory,0).prune(0,null);
    }

    private static String digest(byte[] bytes) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    record Entry(Path audio, String mode) {}
    private record Input(Path chart, String hash, String version, int seconds) {
        String key(String mode) throws GeneralSecurityException {
            return digest((chart+"\n"+hash+"\n"+version+"\n"+mode+":auto:"+seconds+":wav").getBytes(StandardCharsets.UTF_8));
        }
    }

    private Input input(Path input, BrewerClient client) throws Exception {
        Path chart = input.toRealPath();
        require(Files.isRegularFile(chart) && Files.size(chart)<=8L<<20, "Invalid chart");
        return new Input(chart,digest(Files.readAllBytes(chart)),client.version,client.seconds);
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
        try {
            Path audio=job.resolve("preview.wav");
            var result = client.generate(input.chart,input.hash,job,mode,options.keySet(),active);
            require(result.isObject(),"Missing result");
            if (result.path("reused").asBoolean()) {
                Shared source=options.get(result.path("audioKey").textValue());
                require(source!=null && !result.has("file"),"Unknown shared preview");
                if (validAudio(source.audio,source.sha256)) {
                    try { Files.createLink(audio,source.audio); }
                    catch (IOException | UnsupportedOperationException unsupported) { Files.copy(source.audio,audio); }
                    ((com.fasterxml.jackson.databind.node.ObjectNode)result).put("file","preview.wav");
                } else {
                    result=client.generate(input.chart,input.hash,job,mode,Set.of(),active);
                }
            }
            require(Files.isRegularFile(audio,LinkOption.NOFOLLOW_LINKS) && Files.size(audio)<=30L*192000+44,"Invalid WAV");
            ((com.fasterxml.jackson.databind.node.ObjectNode)result).put("wavSha256",digest(Files.readAllBytes(audio)));
            validate(input,mode,audio,result);
            byte[] metadata=JSON.writeValueAsBytes(result);
            require(metadata.length<=LIMIT,"Oversize metadata");
            Files.write(job.resolve("result.json"), metadata, StandardOpenOption.CREATE_NEW);
            if (!active.getAsBoolean()) throw new IOException("Selection changed");
            prune(Files.size(audio)+metadata.length,root.resolve(input.key("fast")));
            Files.move(job,entry);
            return wav;
        } finally {
            if (Files.isDirectory(job,LinkOption.NOFOLLOW_LINKS)) {
                try (var files = Files.walk(job)) {
                    for (Path path : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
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
        require(validAudio(wav,result.path("wavSha256").asText()),"Invalid WAV");
        try (var audio = AudioSystem.getAudioInputStream(wav.toFile())) {
            long frames = audio.getFrameLength();
            require(AudioSystem.getAudioFileFormat(wav.toFile()).getType().equals(AudioFileFormat.Type.WAVE)
                    && audio.getFormat().matches(new AudioFormat(48000,16,2,true,false))
                    && frames>0 && frames<=input.seconds*48000 && frames==Math.round(result.path("duration").asDouble()*48000)
                    && audio.transferTo(OutputStream.nullOutputStream())==frames*4,"Malformed WAV");
        }
        boolean found = false;
        require(result.path("dependencies").isArray(),"Missing dependencies");
        for (JsonNode dep : result.get("dependencies")) {
            Path path = Path.of(dep.path("path").asText());
            require(path.isAbsolute() && path.startsWith(chart.getParent()) && path.equals(path.toRealPath())
                    && Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) && Files.size(path)==dep.path("size").asLong(-1)
                    && Files.getLastModifiedTime(path).toMillis()==dep.path("mtimeMillis").asLong(-1),"Stale dependency");
            found |= path.equals(chart);
        }
        // A newly added preferred sample supersedes the extension fallback.
        for (JsonNode missing : result.path("absentDependencies")) {
            Path path = Path.of(missing.asText());
            require(path.isAbsolute() && path.normalize().equals(path) && path.startsWith(chart.getParent())
                    && Files.notExists(path, LinkOption.NOFOLLOW_LINKS), "Sample resolution changed");
        }
        require(found && Files.size(chart)<=8L<<20 && input.hash.equals(digest(Files.readAllBytes(chart))),"Chart changed");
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

package bms.player.beatoraja.select;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.sound.sampled.*;

/** Pass a BMSBrewer installDist directory. No sound device, library DB or IR credentials required. */
public final class BrewerIntegrationTest {
    static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    static void sample(Path file, byte value) throws Exception {
        byte[] pcm = new byte[16000];
        Arrays.fill(pcm, value);
        try (var in = new AudioInputStream(new ByteArrayInputStream(pcm),new AudioFormat(8000,16,1,true,false),8000)) {
            AudioSystem.write(in,AudioFileFormat.Type.WAVE,file.toFile());
        }
    }

    private static boolean jobInProgress(Path cache) throws IOException {
        try (var files=Files.list(cache)) {
            return files.anyMatch(path -> path.getFileName().toString().startsWith("job-"));
        }
    }

    public static void main(String[] args) throws Exception {
        Path installation = Path.of(args[0]).toRealPath();
        Path root = Files.createTempDirectory("brewer-host-").toRealPath();
        Path tool = Files.createDirectories(root.resolve("tools/bmsbrewer"));
        Files.copy(installation.resolve("tool.json"),tool.resolve("tool.json"));
        var libraries = BrewerClient.JSON.readTree(tool.resolve("tool.json").toFile()).path("hostLibraries");
        if (libraries.isObject()) {
            Path hostLib = Files.createDirectory(root.resolve("lib"));
            for (String name : List.of("jbms-parser.jar","jflac-codec-1.5.3.jar"))
                Files.copy(installation.resolve("../../lib").normalize().resolve(name),hostLib.resolve(name));
        }
        Files.createDirectory(tool.resolve("lib"));
        try (var libs = Files.list(installation.resolve("lib"))) {
            for (Path lib : libs.filter(f -> f.toString().endsWith(".jar")).toList())
                Files.copy(lib,tool.resolve("lib").resolve(lib.getFileName()));
        }
        Path chart = root.resolve("main.bme"), sample = root.resolve("a.wav"), cache = root.resolve("cache/bmsbrewer");
        var events = new LinkedBlockingQueue<Path>();
        var playing = new AtomicReference<Path>();
        var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                new Class<?>[]{AudioDriver.class}, (proxy,method,params) -> {
                    if (params[0] instanceof SongResource resource) {
                        Path file = resource.localPath().orElseThrow();
                        if (method.getName().equals("play")) {
                            playing.set(file);
                            events.add(file);
                        }
                        if (method.getName().equals("stop")) playing.set(null);
                        if (method.getName().equals("isPlaying")) return file.equals(playing.get());
                    }
                    return null;
                });
        Config config = new Config();
        config.setAudioConfig(new AudioConfig());
        var processor = new PreviewMusicProcessor(driver,config,tool.toAbsolutePath().getParent(),cache.getParent());
        try {
            Files.writeString(chart,"#BPM 120\n#WAV01 a.wav\n#00001:01");
            sample(sample,(byte)5);
            SongData song = new SongData();
            song.setPath(chart.toString());
            processor.start(song);
            check(events.poll(250,TimeUnit.MILLISECONDS)==null && !Files.exists(cache),"default disabled");
            config.setBmsBrewerEnabled(true);
            config.setSongPreview(Config.SongPreview.NONE);
            processor.start(song);
            check(events.poll(250,TimeUnit.MILLISECONDS)==null && !Files.exists(cache),"NONE");
            config.setSongPreview(Config.SongPreview.LOOP);
            song.setPreview("a.wav");
            processor.start(song);
            check(sample.equals(events.poll(5,TimeUnit.SECONDS)) && !Files.exists(cache),"bundled first");
            processor.start(null);
            song.setPreview("");
            processor.start(song);
            Path first = events.poll(10,TimeUnit.SECONDS);
            check(first!=null && first.startsWith(cache),"RPC playback");
            byte[] original = Files.readAllBytes(first);
            processor.start(null);
            for (int i=0; i<100 && BrewerCache.playing.contains(first); i++) Thread.sleep(20);
            var client = new BrewerClient(tool);
            var store = new BrewerCache(cache);
            check(first.equals(store.get(chart,client,()->false)),"cache hit without launching tool");
            check(store.best(chart,client,"standard")==null,"fast cache cannot satisfy standard");
            var shorter = new BrewerClient(tool,10);
            check(store.best(chart,shorter)==null,"duration separates cache entries");
            Path shortPreview = store.get(chart,shorter,"standard",()->true);
            check(!first.equals(shortPreview) && Files.size(shortPreview)<=10L*192000+44
                    && store.best(chart,shorter,"standard").audio().equals(shortPreview),"short standard preview");
            sample(sample,(byte)10);
            Files.setLastModifiedTime(sample,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()+5000));
            check(!Arrays.equals(original, Files.readAllBytes(store.get(chart,client,()->true))),"source invalidation");
            Files.write(first,new byte[]{1,2,3});
            check(Files.size(store.get(chart,client,()->true))>44,"corrupt cache invalidation");
            if (client.version.startsWith("0.8.") || client.version.startsWith("1.")) {
                Path fallback = root.resolve("fallback.bms");
                Files.writeString(fallback, "#BPM 120\n#WAV01 a.ogg\n#00001:01");
                store.get(fallback,client,()->true);
                check(store.best(fallback,client)!=null,"fallback cache hit");
                Path preferred = Files.createFile(root.resolve("a.ogg"));
                check(store.best(fallback,client)==null,"new preferred sample invalidates fallback");
                Files.delete(preferred);
            }
            var other = new SongData();
            Path second = root.resolve("second.bms");
            Files.copy(chart,second);
            other.setPath(second.toString());
            processor.start(other);
            Thread.sleep(50);
            processor.start(song);
            check(first.equals(events.poll(8,TimeUnit.SECONDS)),"stale selection");
            check(events.poll(300,TimeUnit.MILLISECONDS)==null,"no late preview");
            processor.start(other);
            processor.stop();
            check(events.poll(500,TimeUnit.MILLISECONDS)==null,"shutdown");
            // A Java launcher with a missing main class exits before the initialization reply.
            Path broken = Files.createDirectories(root.resolve("broken/tools/bmsbrewer"));
            var manifest = BrewerClient.JSON.readTree(tool.resolve("tool.json").toFile());
            var commands = (com.fasterxml.jackson.databind.node.ObjectNode)manifest.at("/rpc/command");
            for (String os : List.of("windows","linux","macos"))
                commands.putArray(os).add("java").add("MissingBrewerTestMain");
            Files.write(broken.resolve("tool.json"),BrewerClient.JSON.writeValueAsBytes(manifest));
            try {
                store.get(second,new BrewerClient(broken),()->true);
                throw new AssertionError("unexpected success after disconnect");
            } catch (ExecutionException expected) {
                check(expected.getCause() instanceof EOFException,"abnormal exit");
            }
            try (var paths = Files.list(cache)) {
                check(paths.noneMatch(path -> path.getFileName().toString().startsWith("job-")),"job cleanup");
            }
            check(first.equals(store.get(chart,client,()->false)),"old cache survived disconnect");
            // Never replace a LOOP which is already playing. A later selection prefers QUALITY.
            var looping = new PreviewMusicProcessor(driver,config,tool.toAbsolutePath().getParent(),cache.getParent());
            try {
                looping.start(song);
                check(first.equals(events.poll(5,TimeUnit.SECONDS)),"initial FAST playback");
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12);
                BrewerCache.Entry best;
                do {
                    Thread.sleep(150);
                    best=store.best(chart,client);
                } while (!best.mode().equals("quality") && System.nanoTime()<deadline);
                check(best.mode().equals("quality") && !first.equals(best.audio()),"idle upgrade");
                check(events.isEmpty() && first.equals(playing.get()),"no mid-loop switch");
                looping.start(null);
                Thread.sleep(200);
                looping.start(song);
                check(best.audio().equals(events.poll(5,TimeUnit.SECONDS)),"prefer quality on reselection");
                Files.writeString(second,"#TITLE Different difficulty\n#BPM 120\n#WAV01 a.wav\n#00011:01");
                Path alias=store.get(second,client,"quality",()->true);
                check(BrewerClient.JSON.readTree(alias.resolveSibling("result.json").toFile())
                        .path("reused").asBoolean(),"equivalent lane variant reused");
                check(Arrays.equals(Files.readAllBytes(alias),Files.readAllBytes(best.audio())),"shared WAV");
                looping.selectionChanged(other);
                looping.start(other);
                check(alias.equals(events.poll(5,TimeUnit.SECONDS)),"first selection of variant");
                looping.selectionChanged(song);
                looping.start(song);
                check(events.poll(500,TimeUnit.MILLISECONDS)==null && alias.equals(playing.get()),"shared playback continuity");
                Files.writeString(second,"#BPM 120\n#WAV01 a.wav\n#00111:01");
                Path different=store.get(second,client,"quality",()->true);
                check(!BrewerClient.JSON.readTree(different.resolveSibling("result.json").toFile())
                        .path("reused").asBoolean(),"different timing must not share");
                check(store.best(chart,client).audio().equals(best.audio()),"independent dependencies");
            } finally { looping.stop(); }
            Thread.sleep(150);
            Path third=root.resolve("third.bms");
            Files.writeString(third,"#BPM 120\n#WAV01 a.wav\n#00211:01");
            Path backup=store.get(third,client,()->true);
            try {
                store.get(third,new BrewerClient(broken),"quality",()->true);
                throw new AssertionError("bad tool accepted");
            } catch (ExecutionException expected) {
                check(backup.equals(store.get(third,client,()->false)),"FAST preserved on failure");
            }
            var interruptible = new PreviewMusicProcessor(driver,config,tool.toAbsolutePath().getParent(),cache.getParent());
            var thirdSong = new SongData();
            thirdSong.setPath(third.toString());
            try {
                interruptible.start(thirdSong);
                check(backup.equals(events.poll(5,TimeUnit.SECONDS)),"FAST after failed quality");
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
                while (!jobInProgress(cache) && System.nanoTime()<deadline) Thread.sleep(10);
                check(jobInProgress(cache),"quality upgrade started");
                interruptible.selectionChanged(song);
                interruptible.start(song);
                check(store.best(chart,client).audio().equals(events.poll(5,TimeUnit.SECONDS)),"new selection priority");
                check(store.best(third,client).mode().equals("fast") && !jobInProgress(cache),"cancelled upgrade");
                interruptible.start(thirdSong);
                check(backup.equals(events.poll(5,TimeUnit.SECONDS)),"resume FAST");
                deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
                while (!jobInProgress(cache) && System.nanoTime()<deadline) Thread.sleep(10);
                check(jobInProgress(cache),"quality upgrade restarted");
                interruptible.selectionChanged(null);
                interruptible.stop();
                deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                while (jobInProgress(cache) && System.nanoTime()<deadline) Thread.sleep(10);
                check(!jobInProgress(cache) && store.best(third,client).mode().equals("fast"),"play interruption");
            } finally { interruptible.stop(); }
            Path standard = store.get(third,client,"standard",()->true);
            check(store.best(third,client).audio().equals(standard),"STANDARD before FAST");
            System.out.println("BrewerIntegrationTest passed");
        } finally {
            processor.stop();
            try (var paths=Files.walk(root)) {
                for (Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}

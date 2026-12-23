package bms.player.beatoraja.song.preview;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.archive.SongArchives;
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

    static boolean jobInProgress(Path cache) throws IOException {
        try (var files=Files.list(cache)) {
            return files.anyMatch(path -> path.getFileName().toString().startsWith("job-"));
        }
    }

    private static boolean sourceLeft(Path cache) throws IOException {
        try (var files=Files.list(cache)) {
            return files.anyMatch(path -> path.getFileName().toString().startsWith("source-"));
        }
    }

    /** ZIP and RAR songs sound exactly like the same folder, and hits need neither the tool nor an extraction. */
    private static void archives(Path root, Path cache, BrewerClient client, PreviewMusicProcessor processor,
                                 BlockingQueue<Path> events) throws Exception {
        var store = new BrewerCache(cache);
        Path folder = Files.createDirectories(root.resolve("archived/set"));
        Files.writeString(folder.resolve("chart.bms"),"#TITLE Archived\n#BPM 140\n#WAV01 a.wav\n#WAV02 sub/b.ogg\n#00001:0102");
        sample(folder.resolve("a.wav"),(byte)21);
        // The chart names an Ogg file. Extension fallback has to survive extraction.
        sample(Files.createDirectory(folder.resolve("sub")).resolve("b.wav"),(byte)33);
        byte[] expected = Files.readAllBytes(store.get(folder.resolve("chart.bms"),client,()->true));
        var entries = new LinkedHashMap<String,byte[]>();
        for (String name : List.of("chart.bms","a.wav","sub/b.wav"))
            entries.put("set/"+name,Files.readAllBytes(folder.resolve(name)));
        entries.put("set/movie.mp4",new byte[100_000]);
        Path zip = root.resolve("archived/song.zip"), rar = root.resolve("archived/song.rar");
        PreviewMusicProcessorTest.writeZip(zip,entries);
        PreviewMusicProcessorTest.writeRar(rar,entries);
        for (Path archive : List.of(zip,rar)) {
            Path chart = SongArchives.virtualPath(archive,"set/chart.bms","set");
            check(store.best(chart,client)==null,"no archived cache yet");
            Path audio = store.get(chart,client,()->true);
            check(Arrays.equals(expected,Files.readAllBytes(audio)),"archive renders like the folder: "+archive);
            check(!sourceLeft(cache) && !jobInProgress(cache),"extracted song removed");
            check(audio.equals(store.get(chart,client,()->false)) && audio.equals(store.best(chart,client).audio()),"archive cache hit");
            check(audio.equals(store.best(SongArchives.virtualPath(archive,"set/chart.bms"),client).audio()),"same entry, either path form");
            String metadata = Files.readString(audio.resolveSibling("result.json"));
            check(!metadata.contains("source-"),"no temporary paths in metadata");
            Files.setLastModifiedTime(archive,java.nio.file.attribute.FileTime.fromMillis(Files.getLastModifiedTime(archive).toMillis()+5000));
            check(store.best(chart,client)==null,"changed archive invalidates");
            Path stale = Files.createDirectories(cache.resolve("source-stale/set"));
            Files.setLastModifiedTime(stale.getParent(),java.nio.file.attribute.FileTime.fromMillis(0));
            Path recent = Files.createDirectory(cache.resolve("source-recent"));
            // Cancel once extraction has started.
            try {
                store.get(chart,client,() -> !extracting(cache));
                throw new AssertionError("cancelled extraction completed");
            } catch (IOException cancelled) { }
            check(!jobInProgress(cache) && !Files.exists(stale.getParent()) && Files.exists(recent),"cancel and stale cleanup");
            Files.delete(recent);
            check(!sourceLeft(cache),"cancelled extraction removed");
            var song = new SongData();
            song.setPath(chart.toString());
            events.clear();
            processor.start(null);
            processor.selectionChanged(song);
            Path played = events.poll(15,TimeUnit.SECONDS);
            check(played!=null && played.startsWith(cache) && Arrays.equals(expected,Files.readAllBytes(played)),"archived selection plays");
            processor.start(null);
        }
        entries.remove("set/a.wav");
        Path incomplete = root.resolve("archived/incomplete.zip");
        PreviewMusicProcessorTest.writeZip(incomplete,entries);
        Path partial = store.get(SongArchives.virtualPath(incomplete,"set/chart.bms"),client,()->true);
        check(!Arrays.equals(expected,Files.readAllBytes(partial)),"missing sample skipped");
        // The same song in a folder regenerates once the sample appears. An empty file stays silent.
        Files.delete(folder.resolve("a.wav"));
        check(store.best(folder.resolve("chart.bms"),client)==null,"removed sample invalidates");
        Path local = store.get(folder.resolve("chart.bms"),client,()->true);
        check(Arrays.equals(Files.readAllBytes(partial),Files.readAllBytes(local)),"folder skips the same sample");
        Files.createFile(folder.resolve("a.wav"));
        check(store.best(folder.resolve("chart.bms"),client)==null,"added sample invalidates");
        local = store.get(folder.resolve("chart.bms"),client,()->true);
        check(Arrays.equals(Files.readAllBytes(partial),Files.readAllBytes(local)),"empty sample skipped");
        sample(folder.resolve("a.wav"),(byte)21);
        check(Arrays.equals(expected,Files.readAllBytes(store.get(folder.resolve("chart.bms"),client,()->true))),"restored sample");
        entries.put("set/a.wav","broken".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path corrupt = root.resolve("archived/corrupt.zip");
        PreviewMusicProcessorTest.writeZip(corrupt,entries);
        try {
            store.get(SongArchives.virtualPath(corrupt,"set/chart.bms"),client,()->true);
            throw new AssertionError("corrupt sample accepted");
        } catch (ExecutionException expectedFailure) {
            check(!sourceLeft(cache) && !jobInProgress(cache),"failed generation cleanup");
        }
    }

    /** One recent directory is always present, so a second one means the extraction has begun. */
    private static Path songFolder(Path root, String name) throws Exception {
        Path folder = Files.createDirectory(root.resolve(name));
        sample(folder.resolve("a.wav"),(byte)5);
        return folder;
    }

    private static SongData song(Path chart) {
        var song = new SongData();
        song.setPath(chart.toString());
        return song;
    }

    /** All charts of a song share the preview that was generated first. */
    private static void folders(Path root, Path cache, BrewerClient client, PreviewMusicProcessor processor,
                                BlockingQueue<Path> events, AtomicReference<Path> playing) throws Exception {
        var store = new BrewerCache(cache);
        Path folder = songFolder(root,"shared");
        var charts = new LinkedHashMap<String,byte[]>();
        for (int i=1; i<=3; i++) {
            String text = "#TITLE Shared "+i+"\n#BPM 120\n#WAV01 a.wav\n#00"+i+"11:01";
            charts.put("set/"+i+".bms",text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.writeString(folder.resolve(i+".bms"),text);
        }
        charts.put("set/a.wav",Files.readAllBytes(folder.resolve("a.wav")));
        Path zip = root.resolve("shared.zip");
        PreviewMusicProcessorTest.writeZip(zip,charts);
        for (var chart : List.<java.util.function.IntFunction<Path>>of(i -> folder.resolve(i+".bms"),
                i -> SongArchives.virtualPath(zip,"set/"+i+".bms","set"))) {
            processor.start(null);
            events.clear();
            processor.selectionChanged(song(chart.apply(1)));
            Path first = events.poll(15,TimeUnit.SECONDS);
            check(first!=null,"first chart generates");
            for (int i : new int[]{2,1,3}) {
                processor.selectionChanged(song(chart.apply(i)));
                Thread.sleep(150);
            }
            check(events.poll(700,TimeUnit.MILLISECONDS)==null && first.equals(playing.get()),"preview continues in the folder");
            check(store.best(chart.apply(3),client)==null,"no generation while it continues");
            // Coming from elsewhere, another chart starts the same preview without generating.
            processor.selectionChanged(null);
            processor.selectionChanged(song(chart.apply(2)));
            check(first.equals(events.poll(5,TimeUnit.SECONDS)) && store.best(chart.apply(2),client)==null,"folder cache hit");
        }
        // Once the shared preview is stale, the selected chart replaces it.
        processor.selectionChanged(null);
        for (int i=0; i<100 && playing.get()!=null; i++) Thread.sleep(20);
        Files.writeString(folder.resolve("1.bms"),"#TITLE Changed\n#BPM 120\n#WAV01 a.wav\n#00511:01");
        processor.selectionChanged(song(folder.resolve("2.bms")));
        Path second = events.poll(15,TimeUnit.SECONDS);
        check(second!=null && second.equals(store.best(folder.resolve("2.bms"),client).audio()),"stale folder preview replaced");
        check(folder.resolve("2.bms").equals(store.sibling(folder.resolve("3.bms"))),"folder record replaced");
        processor.selectionChanged(null);
        for (int i=0; i<100 && playing.get()!=null; i++) Thread.sleep(20);
        BrewerCache.clear(cache);
        check(!Files.exists(cache.resolve("folders")),"clear removes folder records");
    }

    private static boolean extracting(Path cache) {
        try (var files=Files.list(cache)) {
            return files.filter(path -> path.getFileName().toString().startsWith("source-") && !path.endsWith("source-stale")).count()>1;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Only the cache object which generated a preview may skip the check before playback, and only briefly. */
    private static void justValidated(Path root, BrewerClient client) throws Exception {
        Path chart=Files.writeString(songFolder(root,"validated").resolve("chart.bms"),"#BPM 120\n#WAV01 a.wav\n#00711:01");
        Path directory=root.resolve("validated-cache");
        var cache=new BrewerCache(directory);
        var entry=new BrewerCache.Entry(cache.get(chart,client,()->true),"fast");
        check(cache.justValidated(entry),"generated preview is checked twice");
        var other=new BrewerCache(directory);
        check(entry.audio().equals(other.get(chart,client,()->false)) && !other.justValidated(entry),"cache hit skips the check");
        Thread.sleep(550);
        check(!cache.justValidated(entry),"old validation reused");
        Files.delete(entry.audio());
        entry=new BrewerCache.Entry(cache.get(chart,client,()->true),"fast");
        Files.delete(entry.audio());
        check(!cache.justValidated(entry),"missing audio accepted");
    }

    /** Checks run in parallel. Any single stale file still invalidates the preview. */
    private static void manySamples(Path root, BrewerClient client) throws Exception {
        Path folder=songFolder(root,"many");
        var text=new StringBuilder("#BPM 120\n#00111:01\n");
        for (int i=1; i<=200; i++) {
            String id=Integer.toString(36+i,36).toUpperCase(Locale.ROOT);
            sample(folder.resolve(id+".wav"),(byte)i);
            text.append("#WAV").append(id).append(' ').append(id).append(i%2==0 ? ".wav\n" : ".ogg\n")
                    .append(String.format("#%03d01:%s\n",i/50,id));
        }
        text.append("#WAV01 11.wav\n");
        Path chart=Files.writeString(folder.resolve("chart.bms"),text);
        var cache=new BrewerCache(root.resolve("many-cache"));
        Path wav=cache.get(chart,client,()->true);
        var record=BrewerClient.JSON.readTree(wav.resolveSibling("result.json").toFile());
        var files=record.get("dependencies");
        var absent=record.get("absentDependencies");
        check(files.size()>=200 && absent.size()>=100,"sample count "+files.size()+" "+absent.size());
        for (int at : new int[]{0,files.size()/2,files.size()-1}) {
            Path file=Path.of(files.get(at).get("path").asText());
            if (file.equals(chart)) continue;
            check(cache.best(chart,client)!=null,"valid preview rejected");
            Files.setLastModifiedTime(file,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()+9000));
            check(cache.best(chart,client)==null,"stale sample accepted "+at);
            cache.get(chart,client,()->true);
        }
        for (int at : new int[]{0,absent.size()-1}) {
            check(cache.best(chart,client)!=null,"valid preview rejected");
            Path file=Files.createFile(Path.of(absent.get(at).asText()));
            check(cache.best(chart,client)==null,"new preferred sample accepted "+at);
            Files.delete(file);
            cache.get(chart,client,()->true);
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
        var loop = new AtomicReference<Boolean>();
        var driver = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
                new Class<?>[]{AudioDriver.class}, (proxy,method,params) -> {
                    if (params[0] instanceof SongResource resource) {
                        Path file = resource.localPath().orElseThrow();
                        if (method.getName().equals("play")) {
                            loop.set((Boolean) params[2]);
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
            check(ProcessHandle.current().children().noneMatch(ProcessHandle::isAlive),"included preview started generator");
            song.setPreview("");
            config.setBrewerOptions(30,512,"fast",false);
            processor.start(song);
            Path first = events.poll(10,TimeUnit.SECONDS);
            check(first!=null && first.startsWith(cache),"RPC playback");
            byte[] original = Files.readAllBytes(first);
            var child = ProcessHandle.current().children().filter(ProcessHandle::isAlive).findFirst();
            boolean longIdle = "1".equals(System.getenv("BMS_TEST_PREVIEW_IDLE"));
            if (longIdle) {
                check(child.isPresent(),"idle test requires a sessionReuse provider");
                Thread.sleep(62000);
                check(child.get().isAlive(),"expired after 60 seconds");
            }
            processor.selectionChanged(null);
            for (int i=0; i<100 && playing.get()!=null; i++) Thread.sleep(20);
            check(playing.get()==null,"folder stops audio");
            var folder = Files.createDirectory(root.resolve("other-folder"));
            Files.copy(sample,folder.resolve("a.wav"));
            Path warmChart = Files.writeString(folder.resolve("warm.bms"),
                    "#BPM 120\n#WAV01 a.wav\n#00311:01");
            var warm = new SongData();
            warm.setPath(warmChart.toString());
            processor.selectionChanged(warm);
            var refreshed = new SongData();
            refreshed.setPath(warmChart.toString());
            processor.selectionChanged(refreshed);
            check(processor.getSongData()==refreshed,"bar refresh");
            Path secondPreview = events.poll(8,TimeUnit.SECONDS);
            check(secondPreview!=null && !secondPreview.equals(first),"second miss");
            if (child.isPresent()) {
                check(child.get().isAlive() && ProcessHandle.current().children().count()==1,"reuse across folders");
                System.out.println("PASS folder reuse pid="+child.get().pid()+" longIdle="+longIdle);
            }
            processor.stop();
            if (child.isPresent()) child.get().onExit().get(3,TimeUnit.SECONDS);
            for (int i=0; i<100 && playing.get()!=null; i++) Thread.sleep(20);
            check(playing.get()==null,"screen exit stops audio");
            Path cold = new BrewerCache(root.resolve("cold")).get(warmChart,new BrewerClient(tool),()->true);
            check(Files.mismatch(cold,secondPreview)==-1,"WAV after folder move");
            var reference = BrewerClient.JSON.readTree(cold.resolveSibling("result.json").toFile());
            var actual = BrewerClient.JSON.readTree(secondPreview.resolveSibling("result.json").toFile());
            for (String field : List.of("start","duration"))
                check(reference.required(field).equals(actual.required(field)),"selection parity "+field);

            if (child.isPresent()) {
                for (String setting : List.of("OFF","NONE")) {
                    var probe = new SongData();
                    probe.setPath(Files.writeString(songFolder(root,setting).resolve("chart.bms"),
                            "#TITLE "+setting+"\n#BPM 120\n#WAV01 a.wav\n#00201:01").toString());
                    processor.start(probe);
                    check(events.poll(8,TimeUnit.SECONDS)!=null,"generated before "+setting);
                    var running = ProcessHandle.current().children().filter(ProcessHandle::isAlive).findFirst().orElseThrow();
                    if (setting.equals("OFF")) config.setBmsBrewerEnabled(false);
                    else config.setSongPreview(Config.SongPreview.NONE);
                    processor.selectionChanged(null);
                    running.onExit().get(3,TimeUnit.SECONDS);
                    config.setBmsBrewerEnabled(true);
                    config.setSongPreview(Config.SongPreview.LOOP);
                }
                processor.start(song);
                check(first.equals(events.poll(5,TimeUnit.SECONDS)),"cache after disabling");
                check(ProcessHandle.current().children().noneMatch(ProcessHandle::isAlive),"cache started generator");
                processor.start(null);
                for (int i=0; i<100 && playing.get()!=null; i++) Thread.sleep(20);
            }
            // Bar events and repeated render ticks must share one deadline per selection.
            config.setBmsBrewerEnabled(false);
            config.setSongPreview(Config.SongPreview.ONCE);
            song.setPreview("a.wav");
            processor.selectionChanged(song);
            Thread.sleep(180);
            processor.selectionChanged(warm);
            Thread.sleep(15);
            long selected = System.nanoTime();
            processor.selectionChanged(song);
            for (int i=0; i<10; i++) {
                Thread.sleep(10);
                processor.selectionChanged(song);
            }
            check(sample.equals(events.poll(3,TimeUnit.SECONDS)) && !loop.get()
                    && System.nanoTime()-selected >= 400_000_000L,"A-B-A OFF included ONCE deadline");
            config.setSongPreview(Config.SongPreview.NONE);
            processor.selectionChanged(song);
            Thread.sleep(450);
            check(playing.get()==null && events.isEmpty(),"NONE suppresses included preview");
            config.setSongPreview(Config.SongPreview.LOOP);
            config.setBmsBrewerEnabled(true);
            song.setPreview("late.wav");
            processor.selectionChanged(song);
            Thread.sleep(200);
            Path late = Files.copy(sample,root.resolve("late.wav"));
            check(late.equals(events.poll(3,TimeUnit.SECONDS)) && loop.get(),"late included beats cache");
            song.setPreview("");
            processor.selectionChanged(null);
            selected = System.nanoTime();
            processor.selectionChanged(song);
            check(first.equals(events.poll(3,TimeUnit.SECONDS)) && System.nanoTime()-selected >= 400_000_000L,
                    "cache deadline");
            processor.selectionChanged(null);
            var scroll = new SongData();
            scroll.setPath(Files.writeString(songFolder(root,"scroll").resolve("chart.bms"),"#TITLE scroll\n#BPM 120\n#WAV01 a.wav\n#00611:01").toString());
            processor.selectionChanged(scroll);
            Thread.sleep(75);
            processor.selectionChanged(null);
            check(events.poll(500,TimeUnit.MILLISECONDS)==null &&
                    ProcessHandle.current().children().noneMatch(ProcessHandle::isAlive),"scroll launched provider");
            processor.stop();

            config.setBrewerOptions(30,512,"fast",true);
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
            var passing = song(Files.copy(chart,songFolder(root,"passing").resolve("chart.bms")));
            processor.start(passing);
            Thread.sleep(50);
            processor.start(song);
            check(first.equals(events.poll(8,TimeUnit.SECONDS)),"stale selection");
            check(events.poll(300,TimeUnit.MILLISECONDS)==null,"no late preview");
            processor.start(passing);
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
                looping.selectionChanged(song);
                looping.selectionChanged(other);
                check(events.poll(700,TimeUnit.MILLISECONDS)==null && best.audio().equals(playing.get()),"shared playback continuity");
                Files.writeString(second,"#BPM 120\n#WAV01 a.wav\n#00111:01");
                Path different=store.get(second,client,"quality",()->true);
                check(!BrewerClient.JSON.readTree(different.resolveSibling("result.json").toFile())
                        .path("reused").asBoolean(),"different timing must not share");
                check(store.best(chart,client).audio().equals(best.audio()),"independent dependencies");
            } finally { looping.stop(); }
            Thread.sleep(150);
            Path third=songFolder(root,"third").resolve("chart.bms");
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
                interruptible.selectionChanged(thirdSong);
                check(backup.equals(events.poll(5,TimeUnit.SECONDS)),"FAST after failed quality");
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
                while (!jobInProgress(cache) && System.nanoTime()<deadline) Thread.sleep(10);
                check(jobInProgress(cache),"quality upgrade started");
                interruptible.selectionChanged(song);
                check(store.best(chart,client).audio().equals(events.poll(5,TimeUnit.SECONDS)),"new selection priority");
                check(store.best(third,client).mode().equals("fast") && !jobInProgress(cache),"cancelled upgrade");
                interruptible.selectionChanged(thirdSong);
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
            archives(root,cache,client,processor,events);
            folders(root,cache,client,processor,events,playing);
            justValidated(root,client);
            manySamples(root,client);
            processor.stop();
            PreviewSessionTest.verify(root);
            PreviewSessionTest.startup(root,client.version);
            PreviewSessionTest.transitions(root,driver,client,events);
            System.out.println("BrewerIntegrationTest passed");
        } finally {
            processor.stop();
            try (var paths=Files.walk(root)) {
                for (Path p:paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
    }
}

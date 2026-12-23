package bms.player.beatoraja.song.preview;

import bms.player.beatoraja.tool.ToolRegistry;
import bms.player.beatoraja.tool.PreviewSetting;
import java.io.*;
import java.nio.file.*;
import java.util.Set;
import java.util.concurrent.*;
import static bms.player.beatoraja.song.preview.BrewerIntegrationTest.check;
import static bms.player.beatoraja.song.preview.BrewerClient.JSON;

/** Deterministic stdio peer for session negotiation, cancellation and transport failures. */
public final class PreviewSessionTest {
    public static void main(String[] args) throws Exception {
        var in = new BufferedReader(new InputStreamReader(System.in));
        long pid = ProcessHandle.current().pid();
        long next = 1;
        long pending = 0;
        for (String line; (line=in.readLine())!=null;) {
            var request = JSON.readTree(line);
            String method = request.path("method").asText();
            var reply = JSON.createObjectNode().put("jsonrpc","2.0");
            if (method.equals("$/cancelRequest")) {
                if (request.at("/params/id").asLong()!=pending) throw new AssertionError();
                Files.writeString(Path.of("cancel"),"sent");
                if (Files.exists(Path.of("hang"))) continue;
                reply.put("id",pending).putObject("error").put("code",-32800).put("message","Cancelled");
                pending = 0;
            } else {
                long id = request.path("id").asLong();
                if (id!=next++ || pending!=0 || (id==1)!=method.equals("initialize")) throw new AssertionError();
                reply.put("id",id);
                if (method.equals("shutdown")) {
                    System.out.println(reply.putNull("result"));
                    return;
                }
                var result = reply.putObject("result");
                if (method.equals("initialize")) {
                    if (args[0].equals("slow")) Thread.sleep(1200);
                    result.put("protocolVersion",1).put("maxConcurrent",1);
                    result.putObject("capabilities").putArray("preview.generate").add(1);
                    result.putArray("generationModes").add("fast").add("quality");
                    result.putArray("audioFormats").add("wav");
                    result.put("audioReuse",true);
                    if (args[0].equals("play") || args[0].equals("slow")) result.put("sessionReuse",true);
                    else if (args[0].equals("text")) result.put("sessionReuse","true");
                    else if (!args[0].equals("missing")) result.set("sessionReuse",JSON.readTree(args[0]));
                } else {
                    String action = request.at("/params/chart/sha256").asText();
                    if (action.equals("exit")) return;
                    if (action.equals("bad")) reply.put("id",999);
                    if (action.equals("cancel") || args[0].equals("play")) {
                        pending = id;
                        Files.writeString(Path.of("pending"),pid+":"+request.at("/params/mode").asText());
                        continue;
                    }
                    result.put("pid",pid);
                }
            }
            System.out.println(reply);
        }
    }

    private static String classPath() throws Exception {
        var paths = new java.util.StringJoiner(File.pathSeparator);
        for (var type : new Class<?>[]{PreviewSessionTest.class, BrewerClient.class, JSON.getClass(),
                com.fasterxml.jackson.core.JsonFactory.class, com.fasterxml.jackson.annotation.JsonProperty.class}) {
            paths.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        }
        return paths.toString();
    }

    private static long run(BrewerClient client, Path dir, String action) throws Exception {
        var marker = dir.resolve("pending");
        try {
            return client.generate(dir,action,Files.createTempDirectory(dir,"work"),"fast",Set.of(),
                    () -> !Files.exists(marker)).required("pid").asLong();
        } finally {
            Files.deleteIfExists(marker);
        }
    }

    // Drive a real screen transition while the peer holds FAST, then the delayed QUALITY job.
    static void transitions(Path root, bms.player.beatoraja.audio.AudioDriver audio, BrewerClient real,
                            BlockingQueue<Path> events) throws Exception {
        var dir = root.resolve("tools/session-test");
        Path marker = dir.resolve("pending"), cancel = dir.resolve("cancel");
        var spec = JSON.createObjectNode().put("manifestVersion",1).put("id","session-test")
                .put("name","Test").put("version",real.version).put("lifecycle","on-demand");
        spec.putObject("capabilities").putArray("preview.generate").add(1);
        var rpc = spec.putObject("rpc");
        rpc.putArray("protocol").add(1);
        rpc.putObject("command").putArray(ToolRegistry.currentOs()).add("java").add("-cp")
                .add(classPath()).add(PreviewSessionTest.class.getName()).add("play");
        Files.writeString(dir.resolve("tool.json"),spec.toString());
        Files.deleteIfExists(dir.resolve("hang"));
        var config = new bms.player.beatoraja.Config();
        config.setAudioConfig(new bms.player.beatoraja.AudioConfig());
        config.selectPreview("session-test",PreviewSetting.ON);
        config.setBrewerOptions(30,512,"fast",true);
        var cache = root.resolve("transition-cache");
        var store = new BrewerCache(cache.resolve("session-test"));
        var song = new bms.player.beatoraja.song.SongData();
        Path chart = root.resolve("main.bme");
        song.setPath(chart.toString());
        events.clear();
        ProcessHandle worker = null;
        try (var game = new PreviewMusicProcessor.GameSession()) {
            for (String mode : new String[]{"fast","quality","hang","restart"}) {
                if (mode.equals("quality")) store.get(chart,real,()->true);
                if (mode.equals("hang")) Files.createFile(dir.resolve("hang"));
                Files.deleteIfExists(marker);
                Files.deleteIfExists(cancel);
                var screen = game.enter(audio,config,dir.getParent(),cache);
                screen.start(song);
                if (!mode.equals("fast")) check(events.poll(4,TimeUnit.SECONDS)!=null,"expected cached FAST");
                long until = System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
                while ((!Files.exists(marker) || !Files.readString(marker).contains(":")) && System.nanoTime()<until)
                    Thread.sleep(10);
                var message = Files.readString(marker).split(":");
                check(message[1].equals(mode.equals("fast") ? "fast" : "quality"),"wrong held job");
                long pid = Long.parseLong(message[0]);
                if (worker != null) check((worker.pid()==pid)!=mode.equals("restart"),"unexpected PID after "+mode);
                worker = ProcessHandle.of(pid).orElseThrow();
                long begin = System.nanoTime();
                screen.leave();
                check(System.nanoTime()-begin < TimeUnit.MILLISECONDS.toNanos(200),"transition blocked");
                screen.start(song); // delayed callback on an obsolete selection
                until = System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
                while ((!Files.exists(cancel) || BrewerIntegrationTest.jobInProgress(cache.resolve("session-test")))
                        && System.nanoTime()<until) Thread.sleep(10);
                check(Files.exists(cancel) && !BrewerIntegrationTest.jobInProgress(cache.resolve("session-test")),"cancel cleanup");
                if (mode.equals("hang")) {
                    worker.onExit().get(2,TimeUnit.SECONDS);
                    Files.delete(dir.resolve("hang"));
                } else check(worker.isAlive(),"healthy worker lost");
                check(events.poll(150,TimeUnit.MILLISECONDS)==null && screen.getSongData()==null,"stale playback");
                System.out.println("PASS screen exit during "+mode);
            }
        }
        check(worker != null && !worker.isAlive(),"process survived game disposal");
    }

    private static java.util.List<ProcessHandle> children() {
        return ProcessHandle.current().children().filter(ProcessHandle::isAlive).toList();
    }

    /** Scrolling on while the process starts keeps it for the next song, except for one-shot clients. */
    static void startup(Path root, String version) throws Exception {
        var dir = Files.createDirectories(root.resolve("tools/slow-test"));
        var spec = JSON.createObjectNode().put("manifestVersion",1).put("id","slow-test")
                .put("name","Test").put("version",version).put("lifecycle","on-demand");
        spec.putObject("capabilities").putArray("preview.generate").add(1);
        var rpc = spec.putObject("rpc");
        rpc.putArray("protocol").add(1);
        rpc.putObject("command").putArray(ToolRegistry.currentOs()).add("java").add("-cp")
                .add(classPath()).add(PreviewSessionTest.class.getName()).add("slow");
        Files.writeString(dir.resolve("tool.json"),spec.toString());
        var before = children();
        for (boolean reuse : new boolean[]{true,false}) {
            var session = new BrewerClient.Session(reuse);
            ProcessHandle first = null;
            try {
                for (int song=0; song<3; song++) {
                    var client = new BrewerClient(dir,30,PreviewTiming.OFF,session);
                    long end = System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(150);
                    try {
                        client.generate(dir,"ok",dir,"fast",Set.of(),() -> System.nanoTime()<end);
                        throw new AssertionError("generated for an old selection");
                    } catch (IOException expected) { }
                    var added = new java.util.ArrayList<>(children());
                    added.removeAll(before);
                    if (!reuse) {
                        for (var child : added) child.onExit().get(3,TimeUnit.SECONDS);
                        continue;
                    }
                    check(added.size()==1 && (first==null || first.equals(added.get(0))),"process restarted while scrolling");
                    first = added.get(0);
                }
                if (reuse) check(run(new BrewerClient(dir,30,PreviewTiming.OFF,session),dir,"ok")==first.pid(),"startup discarded");
            } finally { session.close(); }
            if (first!=null) first.onExit().get(3,TimeUnit.SECONDS);
        }
        System.out.println("PASS startup survives scrolling");
    }

    static void verify(Path root) throws Exception {
        var dir = Files.createDirectories(root.resolve("tools/session-test"));
        var owner = Executors.newSingleThreadExecutor();
        var session = new BrewerClient.Session(true);
        try {
            ProcessHandle child = owner.submit(() -> {
                for (String flag : new String[]{"missing","false","text","true"}) {
                    var spec = JSON.createObjectNode().put("manifestVersion",1).put("id","session-test")
                            .put("name","Test").put("version","1").put("lifecycle","on-demand");
                    spec.putObject("capabilities").putArray("preview.generate").add(1);
                    var rpc = spec.putObject("rpc");
                    rpc.putArray("protocol").add(1);
                    rpc.putObject("command").putArray(ToolRegistry.currentOs()).add("java").add("-cp")
                            .add(classPath()).add(PreviewSessionTest.class.getName()).add(flag);
                    Files.writeString(dir.resolve("tool.json"),spec.toString());
                    var client = new BrewerClient(dir,30,PreviewTiming.OFF,session);
                    long pid = run(client,dir,"ok");
                    check((pid==run(client,dir,"ok"))==flag.equals("true"),"reuse capability "+flag);
                    if (!flag.equals("true")) continue;
                    for (String action : new String[]{"cancel","hang","exit","bad"}) {
                        boolean hang = action.equals("hang");
                        if (hang) Files.createFile(dir.resolve("hang"));
                        Files.deleteIfExists(dir.resolve("cancel"));
                        long start = System.nanoTime();
                        try {
                            run(client,dir,hang ? "cancel" : action);
                            throw new AssertionError("Unexpected success: "+action);
                        } catch (IOException | ExecutionException | TimeoutException expected) {
                            if (hang || action.equals("cancel")) check(Files.exists(dir.resolve("cancel")),"cancel sent");
                        }
                        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
                        if (hang) check(elapsed>=490 && elapsed<2000,"unresponsive cancellation "+elapsed);
                        long recovered = run(client,dir,"ok");
                        check((pid==recovered)==(action.equals("cancel")),"recovery "+action);
                        pid = recovered;
                        System.out.println("PASS session "+action+" hang="+hang+" elapsedMs="+elapsed);
                    }
                    var childBeforeChange = ProcessHandle.of(pid).orElseThrow();
                    Files.writeString(dir.resolve("tool.json"),spec.put("version","2").toString());
                    var updated = new BrewerClient(dir,30,PreviewTiming.OFF,session);
                    childBeforeChange.onExit().get(3,TimeUnit.SECONDS);
                    var replacement = ProcessHandle.of(run(updated,dir,"ok")).orElseThrow();
                    Files.delete(dir.resolve("tool.json"));
                    try {
                        run(updated,dir,"ok");
                        throw new AssertionError("unregistered provider reused");
                    } catch (IOException expected) { }
                    return replacement;
                }
                throw new AssertionError();
            }).get(40,TimeUnit.SECONDS);
            child.onExit().get(4,TimeUnit.SECONDS);
        } finally {
            owner.submit(session::close).get(3,TimeUnit.SECONDS);
            owner.shutdownNow();
        }
    }
}

package bms.player.beatoraja.build;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.tool.ExternalToolManager.PreviewSetting;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;

/** Only use with trusted distribution archives and a fresh temporary host. */
public final class ExternalToolsFixture implements AutoCloseable {
    private final HttpServer server;
    private final CountDownLatch release = new CountDownLatch(1);
    public final CountDownLatch requested = new CountDownLatch(1);
    public final AtomicInteger requests = new AtomicInteger();
    public final SongData song = new SongData();

    public static void install(Path root, String id, Path zip) throws Exception {
        install(root, id, zip, "tools/" + id + "/", false);
    }

    public static void install(Path root, String id, Path zip, String prefix, boolean legacy) throws Exception {
        Path directory = root.resolve(legacy && id.equals("bmsdripper") ? "downloader" : "tools").resolve(id);
        Files.createDirectories(directory.getParent());
        Files.createDirectory(directory);
        try (var in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry entry; (entry = in.getNextEntry()) != null;) {
                if (entry.isDirectory()) continue;
                if (!entry.getName().startsWith(prefix)) throw new IOException("Unexpected entry " + entry);
                Path file = directory.resolve(entry.getName().substring(prefix.length())).normalize();
                if (!file.startsWith(directory)) throw new IOException("Unexpected entry " + entry);
                Files.createDirectories(file.getParent());
                Files.copy(in, file);
            }
        }
        System.out.println(id + " " + digest("SHA-256", Files.readAllBytes(zip)));
        if (id.equals("bmsdripper")) {
            Path home = Files.createDirectories(root.resolve("dripper-home"));
            var json = new ObjectMapper();
            File manifest = directory.resolve(legacy ? "downloader.json" : "tool.json").toFile();
            var data = json.readTree(manifest);
            for (var command : data.at(legacy ? "/command" : "/rpc/command")) {
                var args = (ArrayNode)command;
                args.insert(1, "-Dbmsdripper.home=" + home);
                args.insert(2, "-Dbmsdripper.allowLocalHosts=true");
                args.insert(3, "-Dbmsdripper.fallbackSources=off");
                args.insert(4, "-Duser.home=" + home);
            }
            json.writeValue(manifest, data);
        }
    }

    /** A child that exits or never answers initialize. */
    public static final class Fault {
        public static void main(String[] args) throws Exception {
            if (System.in.read() < 0) throw new EOFException();
            Files.writeString(Path.of(args[0]), Long.toString(ProcessHandle.current().pid()));
            if (args[1].equals("exit")) System.exit(13);
            Thread.sleep(60000);
        }
    }

    public static Path inject(Path tool, String mode, Path marker) throws Exception {
        var json = new ObjectMapper();
        Path manifest = tool.resolve("tool.json");
        var tree = json.readTree(manifest.toFile());
        var command = (com.fasterxml.jackson.databind.node.ArrayNode)tree.at("/rpc/command/" + bms.player.beatoraja.tool.ToolRegistry.currentOs());
        var classes = Path.of(Fault.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        command.removeAll().add("${java}").add("-cp").add(classes.toString()).add(Fault.class.getName())
                .add(marker.toString()).add(mode);
        json.writeValue(manifest.toFile(), tree);
        return marker;
    }

    public static void enable(Config config) {
        config.selectDownloader("bmsdripper", "tools/bmsdripper");
        config.setSongPreview(Config.SongPreview.LOOP);
        config.setPreviewPolicy(PreviewSetting.AUTO, true);
        config.setBrewerOptions(5, 64, "fast", false);
    }

    private static String digest(String algorithm, byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
    }

    public ExternalToolsFixture(Path sample, String title, Path evidence) throws Exception {
        byte[] chart = ("#PLAYER 1\n#TITLE " + title + "\n#ARTIST Test\n#BPM 120\n#PLAYLEVEL 1\n"
                + "#RANK 2\n#TOTAL 100\n#WAV01 sound.wav\n#00111:0100\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("normal.bms"));
            zip.write(chart);
            zip.putNextEntry(new ZipEntry("sound.wav"));
            Files.copy(sample, zip);
        }
        song.setTitle(title);
        song.setSha256(digest("SHA-256", chart));
        song.setMd5(digest("MD5", chart));
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        song.setUrl("http://localhost:" + server.getAddress().getPort() + "/song.zip");
        server.createContext("/song.zip", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                requested.countDown();
                if (evidence != null) Files.writeString(evidence.resolve("http-start"), title);
                for (int i = 0; i < 600; i++) {
                    if (release.await(100, TimeUnit.MILLISECONDS)
                            || evidence != null && Files.exists(evidence.resolve("play-start"))) {
                        exchange.sendResponseHeaders(200, bytes.size());
                        bytes.writeTo(exchange.getResponseBody());
                        return;
                    }
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
    }

    public void release() { release.countDown(); }
    public void close() { release(); server.stop(0); }
}

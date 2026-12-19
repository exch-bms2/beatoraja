package bms.player.beatoraja.tool;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.tool.ToolRegistry.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Shared by the launcher and game. Approval belongs to a registration, not just an ID. */
public final class ToolSettings {
    private ToolSettings() {}

    public static String registration(Tool tool) {
        return (tool.source()==Source.TOOL ? "tools/" : "downloader/") + tool.id();
    }

    public static boolean compatible(Tool tool, boolean preview) {
        if (tool == null || tool.selectProtocol(1)!=1) return false;
        if (preview) return tool.source()==Source.TOOL && tool.id().equals("bmsbrewer")
                && tool.name().equals("BMSBrewer") && tool.lifecycle()==Lifecycle.ON_DEMAND
                && tool.supports("preview.generate",1);
        return tool.lifecycle()==Lifecycle.PERSISTENT && tool.supports("song.download",1);
    }

    public static void warnIfUnavailable(Path root, Config config) {
        try {
            if (!config.isBrewerApproved()) throw new IOException("Approval required");
            ExternalToolManager.preview(root.resolve("tools/bmsbrewer"));
        } catch (IOException ex) {
            Logger.getGlobal().warning("BMSBrewer: "+ex.getMessage());
        }
    }

    public static Optional<Tool> download(Path root, Config config) {
        if (config.getDownloader().isEmpty()) return Optional.empty();
        try {
            return new ToolRegistry().discover(root).stream()
                    .filter(e -> config.getDownloader().equals(e.id()) && compatible(e.tool(),false))
                    .map(Entry::tool).filter(t -> registration(t).equals(config.getDownloaderApproval()))
                    .findFirst();
        } catch (IOException | DirectoryIteratorException ex) {
            Logger.getGlobal().warning("External tools: "+ex.getMessage());
            return Optional.empty();
        }
    }

    /** Explicit, short diagnostic. Do not subscribe to library updates or submit jobs. */
    public static void check(Tool tool, boolean preview, String[] roots, String mode) throws Exception {
        if (!compatible(tool,preview)) throw new IOException("Incompatible tool");
        var params = new ObjectMapper().createObjectNode().put("protocolVersion",1);
        params.putObject("host").put("name","beatoraja");
        if (!preview) {
            var paths = params.putArray("bmsRoots");
            if (roots!=null) for (String root : roots) {
                if (root!=null && !root.isBlank()) paths.add(Path.of(root).toAbsolutePath().normalize().toString());
            }
        }
        var timeout = Duration.ofSeconds(10);
        try (var process = ExternalToolManager.start(tool, preview ? "preview.generate" : "song.download",
                tool.lifecycle(),preview ? Map.of() : Map.of("BEATORAJA_DOWNLOADER_PROTOCOL","1"),(method,data)->{})) {
            var result = process.call("initialize",params,timeout).result().get(11,TimeUnit.SECONDS);
            if (result.path("maxConcurrent").asInt()<=0 || preview && (result.path("protocolVersion").asInt()!=1
                    || result.at("/capabilities/preview.generate/0").asInt()!=1
                    || !contains(result.path("audioFormats"),"wav") || !contains(result.path("generationModes"),mode)))
                throw new IOException("Incompatible initialize response");
            process.shutdown(timeout);
        }
    }

    private static boolean contains(com.fasterxml.jackson.databind.JsonNode list, String value) {
        for (var item : list) if (value.equals(item.textValue())) return true;
        return false;
    }
}

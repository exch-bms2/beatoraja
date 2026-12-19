package bms.player.beatoraja.tool;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.tool.ToolRegistry.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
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
        return ToolRegistry.DIRECTORY + "/" + tool.id();
    }

    public static boolean compatible(Tool tool, boolean preview) {
        if (tool == null || tool.selectProtocol(1)!=1) return false;
        if (preview) return tool.lifecycle()==Lifecycle.ON_DEMAND
                && tool.supports("preview.generate",1);
        return tool.lifecycle()==Lifecycle.PERSISTENT && tool.supports("song.download",1);
    }

    public static void warnIfUnavailable(Path root, Config config) {
        try {
            if (!config.isPreviewApproved()) throw new IOException("Approval required");
            ExternalToolManager.preview(root.resolve(ToolRegistry.DIRECTORY).resolve(config.getPreviewProvider()));
        } catch (IOException ex) {
            Logger.getGlobal().warning("Preview "+config.getPreviewProvider()+": "+ex.getMessage());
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
            if (preview ? !supportsPreview(result,mode) : result.path("maxConcurrent").asInt()<=0)
                throw new IOException("Incompatible initialize response");
            process.shutdown(timeout);
        }
    }

    /** Diagnostics and playback must negotiate the same version, format and mode. */
    public static boolean supportsPreview(JsonNode result, String mode) {
        JsonNode versions = result.at("/capabilities/preview.generate");
        if (!versions.isArray() || result.path("protocolVersion").asInt()!=1
                || result.path("maxConcurrent").asInt()<=0 || !contains(result.path("audioFormats"),"wav")
                || !contains(result.path("generationModes"),mode)) return false;
        for (var version : versions) if (version.isInt() && version.intValue()==1) return true;
        return false;
    }

    private static boolean contains(JsonNode list, String value) {
        if (!list.isArray()) return false;
        for (var item : list) if (value.equals(item.textValue())) return true;
        return false;
    }
}

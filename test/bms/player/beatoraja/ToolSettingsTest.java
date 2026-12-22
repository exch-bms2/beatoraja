package bms.player.beatoraja;

import bms.player.beatoraja.tool.*;
import bms.player.beatoraja.tool.ExternalToolManager.PreviewSetting;
import bms.player.beatoraja.select.BrewerCache;
import com.badlogic.gdx.utils.Json;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;

public final class ToolSettingsTest {
    private static Config load(Path root, String data) throws Exception {
        Path file = Files.writeString(root.resolve("config.json"),data);
        Config config = Config.read(file,StandardCharsets.UTF_8);
        if (config==null) throw new AssertionError("Config failed to load");
        config.validate();
        return config;
    }

    private static Config roundTrip(Path root, Config config) throws Exception {
        Json json = new Json();
        json.setUsePrototypes(false);
        json.setOutputType(com.badlogic.gdx.utils.JsonWriter.OutputType.json);
        String saved = json.prettyPrint(config);
        assert !saved.contains("downloaderApproval") && !saved.contains("previewApprovals")
                && !saved.contains("brewerApproved") && !saved.contains("bmsBrewerEnabled");
        return load(root,saved);
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tool selection ");
        try {
            var response = new com.fasterxml.jackson.databind.ObjectMapper().readTree("""
                    {"protocolVersion":1,"maxConcurrent":1,"capabilities":{"preview.generate":[2,1]},
                     "audioFormats":["wav"],"generationModes":["fast"]}
                    """);
            assert ToolSettings.supportsPreview(response,"fast") && !ToolSettings.supportsPreview(response,"quality");
            ((com.fasterxml.jackson.databind.node.ArrayNode)response.at("/capabilities/preview.generate")).remove(1);
            assert !ToolSettings.supportsPreview(response,"fast");
            Config config = roundTrip(root,load(root,"{}"));
            assert config.getPreviewMode()==PreviewSetting.AUTO && !config.isBmsBrewerEnabled();
            config = roundTrip(root,load(root,"{\"bmsBrewerEnabled\":false,\"downloader\":\"\"}"));
            assert config.getPreviewMode()==PreviewSetting.OFF && config.getPreviewProvider().isEmpty();
            assert config.getDownloader().isEmpty();
            config = roundTrip(root,load(root,"{\"bmsBrewerEnabled\":true,\"downloader\":\"demo\"}"));
            assert config.getPreviewMode()==PreviewSetting.ON && config.isBmsBrewerEnabled();
            assert config.getDownloader().equals("demo") && ToolSettings.download(root,config).isEmpty();
            config.selectPreview("",PreviewSetting.ON);
            config.setBrewerOptions(15,256,"standard",false);
            config = roundTrip(root,config);
            assert !config.isBmsBrewerEnabled() && config.getPreviewMode()==PreviewSetting.ON;
            assert config.getBrewerSeconds()==15 && config.getBrewerCacheMiB()==256
                    && config.getBrewerQuality().equals("standard") && !config.isBrewerUpgrade();
            config.selectPreview("bmsbrewer",PreviewSetting.AUTO);
            config = roundTrip(root,config);
            assert config.isBmsBrewerEnabled() && config.getPreviewMode()==PreviewSetting.AUTO;
            Config migrated = roundTrip(root,load(root,"{\"previewMode\":\"AUTO\",\"brewerApproved\":true}"));
            assert migrated.getPreviewProvider().equals("bmsbrewer") && migrated.isPreviewGenerationEnabled();
            migrated.selectPreview("other",PreviewSetting.ON);
            migrated = roundTrip(root,migrated);
            assert migrated.getPreviewProvider().equals("other") && migrated.isPreviewGenerationEnabled();
            assert !migrated.isBmsBrewerEnabled();
            migrated = roundTrip(root,load(root,"""
                    {"downloader":"demo","downloaderApproval":"","previewProvider":"other",
                     "previewApprovals":["bmsbrewer"],"brewerApproved":true}
                    """));
            assert migrated.getDownloader().isEmpty() && migrated.getPreviewProvider().isEmpty();
            migrated = roundTrip(root,load(root,"""
                    {"downloader":"demo","downloaderApproval":"tools/demo","previewProvider":"other",
                     "previewApprovals":["other","bmsbrewer"],"previewMode":"OFF"}
                    """));
            assert migrated.getDownloader().equals("demo") && migrated.getPreviewProvider().equals("other");
            assert !migrated.isPreviewGenerationEnabled();
            migrated = roundTrip(root,load(root,"""
                    {"downloader":"demo","previewProvider":"other"}
                    """));
            assert migrated.getDownloader().equals("demo") && migrated.isPreviewGenerationEnabled();
            migrated = load(root,"{\"previewProvider\":\"../other\",\"previewApprovals\":[\"../other\"],\"brewerApproved\":true}");
            assert migrated.getPreviewProvider().isEmpty() && !migrated.isPreviewGenerationEnabled();
            String os = ToolRegistry.currentOs();
            Path old = Files.createDirectories(root.resolve("downloader/demo"));
            Files.writeString(old.resolve("downloader.json"),"""
                {"manifestVersion":1,"name":"Demo","version":"1","protocol":[1],"command":{"%s":["java","-version"]}}
                """.formatted(os));
            config.setDownloader("demo");
            assert ToolSettings.download(root,config).isEmpty();
            config = roundTrip(root,load(root,"{\"downloader\":\"demo\",\"downloaderApproval\":\"downloader/demo\"}"));
            assert config.getDownloader().isEmpty();
            assert ToolSettings.download(root,config).isEmpty();
            Path modern = Files.createDirectories(root.resolve("tools/demo"));
            Path manifest = modern.resolve("tool.json");
            String json = """
                {"manifestVersion":1,"id":"demo","name":"Demo","version":"1","lifecycle":"persistent",
                 "capabilities":{"song.download":[1]},"rpc":{"protocol":[1],"command":{"%s":["java","-version"]}}}
                """.formatted(os);
            Files.writeString(manifest,json);
            assert ToolSettings.download(root,config).isEmpty();
            config.setDownloader("demo");
            config = roundTrip(root,config);
            assert ToolSettings.download(root,config).orElseThrow().directory().equals(modern);
            Files.writeString(manifest,json.replace("[1]","[2]"));
            assert ToolSettings.download(root,config).isEmpty();
            Files.writeString(manifest,"{");
            assert ToolSettings.download(root,config).isEmpty();
            Files.delete(manifest);
            Files.delete(modern);
            assert ToolSettings.download(root,config).isEmpty();
            Files.createDirectory(modern);
            Files.writeString(manifest,json);
            assert ToolSettings.download(root,config).isPresent();
            config.setDownloader("");
            assert ToolSettings.download(root,roundTrip(root,config)).isEmpty();

            Path cache = Files.createDirectories(root.resolve("cache/bmsbrewer"));
            Path entry = Files.createDirectory(cache.resolve("a".repeat(64)));
            Files.writeString(entry.resolve("result.json"),"{}");
            Files.writeString(entry.resolve("preview.wav"),"audio");
            Path other = Files.writeString(cache.resolve("other.wav"),"untouched");
            BrewerCache.clear(cache);
            assert Files.exists(other) && !Files.exists(entry);
            System.out.println("ToolSettingsTest passed");
        } finally {
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }
}

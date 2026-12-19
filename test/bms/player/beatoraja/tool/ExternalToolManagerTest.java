package bms.player.beatoraja.tool;

import bms.player.beatoraja.tool.ExternalToolManager.*;
import bms.player.beatoraja.tool.ToolRegistry.*;
import bms.player.beatoraja.download.DownloaderManifest;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Registration fixtures are deliberately inert. No installed tools or user settings required. */
public final class ExternalToolManagerTest {
    private static final String DRIPPER = """
        {"manifestVersion":1,"id":"bmsdripper","name":"BMSDripper","version":"0.1.0",
         "lifecycle":"persistent","capabilities":{"song.download":[1],"library.notify":[1]},
         "rpc":{"protocol":[1,2],"command":{"%s":["${java}","-cp","lib/*","Main","--stdio"]}},
         "gui":{"%s":["${java}","--add-modules","javafx.controls","-cp","lib/*","Main"]}}
        """.formatted(ToolRegistry.currentOs(),ToolRegistry.currentOs());
    private static final String BREWER = """
        {"manifestVersion":1,"name":"BMSBrewer","version":"1.0.0",
         "capabilities":{"preview.generate":[1]},
         "rpc":{"protocol":[1],"command":{"%s":["java","-jar","lib/BMSBrewer-1.0.0.jar","--stdio"]}}}
        """.formatted(ToolRegistry.currentOs());
    private static final String LEGACY = """
        {"manifestVersion":1,"name":"BMSDripper","version":"0.1.0","protocol":[1],
         "command":{"%s":["${java}","-version"]}}
        """.formatted(ToolRegistry.currentOs());

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("tool registry ");
        try {
            ToolRegistry registry = new ToolRegistry();
            check(registry.discover(root).isEmpty(),"empty");
            Path legacy = Files.createDirectories(root.resolve("downloader/bmsdripper"));
            Files.writeString(legacy.resolve("downloader.json"),LEGACY);
            Files.writeString(legacy.resolve("tool.json"),DRIPPER);
            check(registry.discover(root).isEmpty(),"ignore downloader/ even with tool.json");
            check(DownloaderManifest.discover(legacy.getParent()).isEmpty(),"legacy list");
            check(DownloaderManifest.find(legacy.getParent(),"bmsdripper").isEmpty(),"legacy lookup");
            try {
                DownloaderManifest.load(legacy);
                throw new AssertionError("loaded tool outside tools/");
            } catch (IOException expected) {
                check(expected.getMessage().contains("tools/<id>"),"legacy directory rejected");
            }
            Files.writeString(Files.createDirectories(root.resolve("tools/legacy")).resolve("downloader.json"),LEGACY);
            check(registry.discover(root).isEmpty(),"ignore downloader.json under tools");
            Path drip = Files.createDirectories(root.resolve("tools/bmsdripper")).resolve("tool.json");
            Path brew = Files.createDirectories(root.resolve("tools/bmsbrewer")).resolve("tool.json");
            Files.writeString(drip,DRIPPER);
            String requires = BREWER.replace("\"manifestVersion\":1", """
                    "manifestVersion":1,"hostLibraries":{"jbms-parser.jar":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}
                    """);
            Files.writeString(brew,requires);
            check(registry.discover(root).get(0).error().contains("Missing lib/jbms-parser.jar"),"missing dependency");
            Path parser = Files.createDirectories(root.resolve("lib")).resolve("jbms-parser.jar");
            Files.writeString(parser,"wrong");
            check(registry.discover(root).get(0).error().contains("SHA-256"),"unsupported dependency");
            Files.writeString(parser,"abc");
            check(registry.discover(root).get(0).tool()!=null,"verified dependency");
            Files.writeString(brew,BREWER);
            var entries = registry.discover(root);
            check(entries.size()==2,"tools only");
            Tool downloader = entries.get(1).tool();
            check(downloader.lifecycle()==Lifecycle.PERSISTENT,"new wins");
            check(downloader.supports("library.notify",1) && downloader.selectProtocol(1,2)==2,"versions");
            Tool preview = ExternalToolManager.preview(brew.getParent());
            check(preview.lifecycle()==Lifecycle.ON_DEMAND && preview.supports("preview.generate",1),"old preview");
            String java = preview.command().get(0);
            check(Path.of(java).isAbsolute() && java.equals(downloader.command().get(0))
                    && java.equals(downloader.gui().orElseThrow().get(0)),"host Java");
            String modern = BREWER.replace("{\"manifestVersion\"", "{\"id\":\"bmsbrewer\",\"lifecycle\":\"on-demand\",\"manifestVersion\"");
            Files.writeString(brew,modern);
            check(preview.equals(ExternalToolManager.preview(brew.getParent())),"new preview");
            for (String bad : List.of(modern.replace("on-demand","persistent"),
                    modern.replace("bmsbrewer","other"),modern.replace("generate\":[1]","generate\":[2]"),
                    modern.replace("protocol\":[1]","protocol\":[2]"))) {
                Files.writeString(brew,bad);
                try {
                    ExternalToolManager.preview(brew.getParent());
                    throw new AssertionError("accepted "+bad);
                } catch (IOException expected) { /* incompatible */ }
            }
            Files.writeString(drip,"{");
            Entry broken = registry.discover(root).get(1);
            check(broken.tool()==null && broken.error()!=null,"no silent fallback");
            check(Selection.migrate("",false).equals(new Selection("",PreviewSetting.OFF)),"explicit off");
            check(Selection.migrate("bmsdripper",true).equals(new Selection("bmsdripper",PreviewSetting.ON)),"selected");
            check(Selection.migrate(null,null).equals(new Selection("",PreviewSetting.AUTO)),"absent");
        } finally {
            try (var paths = Files.walk(root)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
            }
        }
        System.out.println("ExternalToolManagerTest passed");
    }
}

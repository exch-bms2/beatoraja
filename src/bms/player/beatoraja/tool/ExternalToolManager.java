package bms.player.beatoraja.tool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import bms.player.beatoraja.tool.ToolRegistry.*;

/** Launch only from an explicitly selected registration, never from scanning. */
public final class ExternalToolManager {
    private ExternalToolManager() {}

    public enum PreviewSetting { AUTO, ON, OFF }

    /** A missing field is distinct from an explicit false in the old config. */
    public record Selection(String downloader, PreviewSetting preview) {
        public static Selection migrate(String downloader, Boolean enabled) {
            return new Selection(downloader==null ? "" : downloader,
                    enabled==null ? PreviewSetting.AUTO : enabled ? PreviewSetting.ON : PreviewSetting.OFF);
        }
    }

    public static Tool preview(Path directory) throws IOException {
        try {
            Tool tool = ToolRegistry.load(directory,Source.TOOL);
            if (!tool.id().equals("bmsbrewer") || !tool.name().equals("BMSBrewer"))
                throw new IOException("Unexpected preview provider");
            require(tool,"preview.generate",Lifecycle.ON_DEMAND);
            return tool;
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid preview tool",e);
        }
    }

    public static void require(Tool tool, String capability, Lifecycle lifecycle) throws IOException {
        if (tool.lifecycle()!=lifecycle || tool.selectProtocol(1)!=1 || !tool.supports(capability,1))
            throw new IOException("Incompatible tool: "+tool.id()+" / "+capability);
    }

    public static Process launchGui(Tool tool) throws IOException {
        return new ProcessBuilder(tool.gui().orElseThrow(() -> new IOException("GUI unavailable")))
                .directory(tool.directory().toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

    public static ToolProcess start(Tool tool, String capability, Lifecycle lifecycle,
                                    Map<String,String> environment, ToolProcess.Listener listener) throws IOException {
        require(tool,capability,lifecycle);
        ProcessBuilder builder = new ProcessBuilder(tool.command()).directory(tool.directory().toFile());
        builder.environment().putAll(environment);
        return new ToolProcess(tool.id(),builder.start(),listener);
    }
}

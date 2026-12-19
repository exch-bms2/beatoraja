package bms.player.beatoraja.select;

import bms.player.beatoraja.tool.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** One short-lived local process per cache miss. All pipe and process waits are off the render thread. */
final class BrewerClient {
    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    static final int LIMIT = ToolProcess.LIMIT;
    private final ToolRegistry.Tool tool;
    final String version;
    final int seconds;

    BrewerClient(Path directory) throws IOException {
        this(directory,30);
    }

    BrewerClient(Path directory, int seconds) throws IOException {
        this.seconds = seconds;
        tool = ExternalToolManager.preview(directory);
        version = tool.version();
    }

    static void require(boolean condition, String reason) throws IOException {
        if (!condition) throw new IOException(reason);
    }

    private static boolean supports(JsonNode options, String value) {
        if (options.isArray()) {
            for (JsonNode item : options) if (value.equals(item.textValue())) return true;
        }
        return false;
    }

    private static JsonNode call(ToolProcess session, String method, ObjectNode params,
                                 BooleanSupplier active, int timeout) throws Exception {
        var call = session.call(method,params,null);
        long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);
        while (active.getAsBoolean() && System.nanoTime()<deadline) {
            try { return call.result().get(40,TimeUnit.MILLISECONDS); }
            catch (TimeoutException ignored) { }
        }
        if (method.equals("preview/generate")) {
            session.cancel(call.id());
            try { call.result().get(500,TimeUnit.MILLISECONDS); }
            catch (ExecutionException | TimeoutException ignored) { }
        }
        throw new IOException("Preview cancelled or timed out");
    }

    JsonNode generate(Path chart, String hash, Path job, String mode, Set<String> keys, BooleanSupplier active) throws Exception {
        try (ToolProcess session = ExternalToolManager.start(tool,"preview.generate",
                ToolRegistry.Lifecycle.ON_DEMAND,Map.of(),(method,params) -> {
                    if (!method.equals("task/progress")) throw new IllegalArgumentException("Unexpected notification");
                })) {
            ObjectNode hello = JSON.createObjectNode().put("protocolVersion",1);
            hello.putObject("host").put("name","beatoraja");
            JsonNode caps = call(session,"initialize",hello,active,10);
            require(caps.path("protocolVersion").asInt()==1 && caps.at("/capabilities/preview.generate/0").asInt()==1
                    && caps.path("maxConcurrent").asInt()>0 && supports(caps.path("audioFormats"),"wav")
                    && supports(caps.path("generationModes"),mode), "Missing " + mode + " WAV support");
            var params = JSON.createObjectNode().put("outputDirectory",job.toString())
                    .put("mode",mode).put("preset","auto").put("duration",seconds).put("type","audio");
            params.putArray("acceptedFormats").add("wav");
            if (caps.path("audioReuse").asBoolean()) params.set("reuseKeys",JSON.valueToTree(keys));
            params.putObject("chart").put("path",chart.toString()).put("sha256",hash);
            JsonNode result = call(session,"preview/generate",params,active,60);
            session.shutdown(java.time.Duration.ofSeconds(10));
            return result;
        }
    }
}

package bms.player.beatoraja.song.preview;

import bms.player.beatoraja.tool.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** All pipe and process waits are off the render thread. */
final class BrewerClient {
    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    static final int LIMIT = ToolProcess.LIMIT;
    private final ToolRegistry.Tool tool;
    final String version;
    final int seconds;
    final PreviewTiming timing;
    private final Session session;

    BrewerClient(Path directory) throws IOException {
        this(directory,30);
    }

    BrewerClient(Path directory, int seconds) throws IOException {
        this(directory,seconds,PreviewTiming.OFF);
    }

    BrewerClient(Path directory, int seconds, PreviewTiming timing) throws IOException {
        this(directory,seconds,timing,new Session(false));
    }

    BrewerClient(Path directory, int seconds, PreviewTiming timing, Session session) throws IOException {
        this.session = session;
        this.timing = timing;
        this.seconds = seconds;
        tool = session.load(directory);
        version = tool.version();
    }

    static void require(boolean condition, String reason) throws IOException {
        if (!condition) throw new IOException(reason);
    }

    // All mutable state is confined to the processor's single generator thread.
    // Standalone clients (including diagnostic callers) always shut down after one job.
    static final class Session {
        private final boolean allowReuse;
        private ToolRegistry.Tool registration;
        private volatile ToolProcess process;
        private JsonNode caps;
        /** The reply to initialize. It outlives the selection that started the process. */
        private Future<JsonNode> hello;
        private PreviewTiming last = PreviewTiming.OFF;

        Session(boolean allowReuse) {
            this.allowReuse = allowReuse;
        }

        // Revalidate on the generator thread when looking up a provider, even for cache hits.
        private ToolRegistry.Tool load(Path directory) throws IOException {
            try {
                var tool = ExternalToolManager.preview(directory);
                if (process != null && (process.isTerminated() || !tool.equals(registration))) close();
                return tool;
            } catch (IOException | RuntimeException e) {
                close();
                throw e;
            }
        }

        private boolean registered() {
            try { return registration.equals(ExternalToolManager.preview(registration.directory())); }
            catch (IOException | RuntimeException invalid) { return false; }
        }

        // Called once on return to selection. Never spawn or poll a worker while outside it.
        void resume(String provider) {
            if (process != null && (!registration.id().equals(provider) || process.isTerminated() || !registered()))
                close();
        }

        void abort() {
            ToolProcess child = process;
            if (child != null) child.close();
        }

        void close() {
            if (process == null) return;
            try (var child = process) {
                if (caps != null && !child.isTerminated()) child.shutdown(java.time.Duration.ofMillis(500));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (IOException failure) {
                last.mark("shutdownFailed");
            } finally {
                last.mark("closed");
                process = null;
                registration = null;
                caps = null;
                hello = null;
            }
        }

        private void release(boolean healthy) {
            if (!healthy) {
                process.close();
                close();
            } else if (allowReuse && (caps == null || caps.path("sessionReuse").booleanValue()) && !process.isTerminated()) {
                last.mark("retained");
            } else close();
        }

        /** Null when the selection changed first. */
        private JsonNode await(Future<JsonNode> result, BooleanSupplier active, int timeout) throws Exception {
            long deadline = System.nanoTime()+TimeUnit.SECONDS.toNanos(timeout);
            long inspect = System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
            while (active.getAsBoolean() && System.nanoTime()<deadline) {
                if (System.nanoTime() >= inspect) {
                    if (!registered()) throw new IOException("Preview registration changed");
                    inspect = System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
                }
                try { return result.get(20,TimeUnit.MILLISECONDS); }
                catch (TimeoutException ignored) { }
            }
            if (active.getAsBoolean()) throw new TimeoutException("Preview timed out");
            return null;
        }

        private void initialize() {
            ObjectNode params = JSON.createObjectNode().put("protocolVersion",1);
            params.putObject("host").put("name","beatoraja");
            // The deadline also ends a process that nobody waits for any more.
            var call = process.call("initialize",params,java.time.Duration.ofSeconds(10));
            last.event("initialize",process.pid(),call.id());
            hello = call.result();
        }

        private JsonNode request(ObjectNode params, BooleanSupplier active) throws Exception {
            if (!active.getAsBoolean()) throw new Cancelled();
            var call = process.call("preview/generate",params,null);
            last.event("preview/generate",process.pid(),call.id());
            JsonNode result = await(call.result(),active,60);
            if (result != null) return result;
            last.event("cancelSent",process.pid(),call.id());
            process.cancel(call.id());
            try { call.result().get(500,TimeUnit.MILLISECONDS); }
            catch (ExecutionException e) {
                if (!(e.getCause() instanceof ToolProcess.RemoteError)) throw e;
            }
            last.mark("cancelAck");
            throw new Cancelled();
        }

        // The process has no unfinished generation: none was sent, or its terminal response was consumed.
        private static final class Cancelled extends IOException {
            private static final long serialVersionUID = 1L;
        }

        JsonNode generate(BrewerClient client, Path chart, String hash, Path job, String mode,
                          Set<String> keys, BooleanSupplier active) throws Exception {
            require(active.getAsBoolean(),"Selection changed");
            // Archive extraction or an idle quality upgrade may outlive the registration.
            if (!client.tool.equals(load(client.tool.directory()))) {
                close();
                throw new IOException("Preview registration changed");
            }
            require(active.getAsBoolean(),"Selection changed");
            last = client.timing;
            if (process == null) {
                last.mark("spawn");
                registration = client.tool;
                process = ExternalToolManager.start(registration,"preview.generate",
                        ToolRegistry.Lifecycle.ON_DEMAND,Map.of(),(method,params) -> {
                            if (!method.equals("task/progress")) throw new IllegalArgumentException("Unexpected notification");
                        });
                last.event("started",process.pid(),0);
                initialize();
            } else last.event("reused",process.pid(),0);
            boolean healthy = false;
            try {
                if (caps == null) {
                    JsonNode reply = await(hello,active,11);
                    // Scrolling through songs must not restart the process each time. The next one waits for this reply.
                    if (reply == null) throw new Cancelled();
                    caps = reply;
                    hello = null;
                    last.mark("initialized");
                }
                require(ToolSettings.supportsPreview(caps,mode),"Missing " + mode + " WAV support");
                var params = JSON.createObjectNode().put("outputDirectory",job.toString())
                        .put("mode",mode).put("preset","auto").put("duration",client.seconds).put("type","audio");
                params.putArray("acceptedFormats").add("wav");
                for (JsonNode policy : caps.path("missingPolicies"))
                    if ("skip".equals(policy.textValue())) params.put("missing","skip");
                if (caps.path("audioReuse").asBoolean()) params.set("reuseKeys",JSON.valueToTree(keys));
                params.putObject("chart").put("path",chart.toString()).put("sha256",hash);
                JsonNode result = request(params,active);
                last.mark("response");
                require(result.isObject(),"Missing result");
                require(registered(),"Preview registration changed");
                healthy = true;
                return result;
            } catch (Cancelled e) {
                healthy = true;
                throw e;
            } catch (ExecutionException e) {
                healthy = caps != null && e.getCause() instanceof ToolProcess.RemoteError;
                throw e;
            } finally {
                release(healthy);
            }
        }
    }

    JsonNode generate(Path chart, String hash, Path job, String mode, Set<String> keys, BooleanSupplier active) throws Exception {
        return session.generate(this,chart,hash,job,mode,keys,active);
    }
}

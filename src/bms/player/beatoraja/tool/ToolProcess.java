package bms.player.beatoraja.tool;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.Logger;

/** One NDJSON session. Neither the caller nor the response reader writes to a pipe. */
public final class ToolProcess implements AutoCloseable {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    public static final int LIMIT = 1 << 20;
    public interface Listener {
        void notification(String method, JsonNode params);
        default void disconnected(String reason) {}
    }
    public record Call(long id, CompletableFuture<JsonNode> result) {}
    public static final class RemoteError extends IOException {
        private static final long serialVersionUID = 1L;
        private final JsonNode error;
        RemoteError(JsonNode error) {
            super(error.path("message").asText("RPC error"));
            this.error = error;
        }
        public JsonNode error() { return error; }
    }

    private final Process process;
    public long pid() { return process.pid(); }
    private final Listener listener;
    private final String name;
    private final ConcurrentMap<Long,CompletableFuture<JsonNode>> pending = new ConcurrentHashMap<>();
    private final AtomicLong next = new AtomicLong(1);
    private final AtomicBoolean terminated = new AtomicBoolean();
    private final ExecutorService writer;
    private final ScheduledThreadPoolExecutor deadlines;
    private volatile boolean closing;

    ToolProcess(String name, Process process, Listener listener) {
        this.name = name;
        this.process = process;
        this.listener = listener;
        writer = Executors.newSingleThreadExecutor(r -> thread("writer",r));
        deadlines = new ScheduledThreadPoolExecutor(1,r -> thread("deadline",r));
        deadlines.setRemoveOnCancelPolicy(true);
        thread("stderr",this::readLog).start();
        thread("stdout",this::readMessages).start();
    }

    private Thread thread(String kind, Runnable job) {
        Thread t = new Thread(job,name+"-"+kind);
        t.setDaemon(true);
        return t;
    }

    public boolean isTerminated() { return terminated.get(); }

    private static ObjectNode message(String method, JsonNode params) {
        ObjectNode node = JSON.createObjectNode().put("jsonrpc","2.0").put("method",method);
        if (params!=null) node.set("params",params);
        return node;
    }

    public Call call(String method, JsonNode params, Duration timeout) {
        long id = next.getAndIncrement();
        CompletableFuture<JsonNode> result = new CompletableFuture<>();
        pending.put(id,result);
        if (terminated.get()) {
            pending.remove(id);
            result.completeExceptionally(new EOFException("Tool exited"));
        } else {
            if (timeout!=null) {
                try {
                    var timer = deadlines.schedule(() -> {
                        if (!result.isDone() && pending.containsKey(id)) fail(new IOException("Timeout: "+method));
                    },timeout.toMillis(),TimeUnit.MILLISECONDS);
                    result.whenComplete((v,e) -> timer.cancel(false));
                } catch (RejectedExecutionException ignored) { /* fail completes pending calls */ }
            }
            send(message(method,params).put("id",id));
        }
        return new Call(id,result);
    }

    public void cancel(long id) {
        if (pending.containsKey(id)) send(message("$/cancelRequest",JSON.createObjectNode().put("id",id)));
    }

    private void send(ObjectNode node) {
        try {
            writer.execute(() -> {
                if (terminated.get()) return;
                try {
                    byte[] bytes = JSON.writeValueAsBytes(node);
                    if (bytes.length>LIMIT) throw new IOException("Oversize request");
                    OutputStream out = process.getOutputStream();
                    out.write(bytes);
                    out.write('\n');
                    out.flush();
                } catch (IOException e) { fail(e); }
            });
        } catch (RejectedExecutionException ignored) { /* session closed */ }
    }

    private void receive(JsonNode node) throws IOException {
        if (!node.isObject() || !"2.0".equals(node.path("jsonrpc").textValue()))
            throw new IOException("Invalid JSON-RPC message");
        if (node.has("method")) {
            if (!node.get("method").isTextual() || node.has("result") || node.has("error"))
                throw new IOException("Invalid notification");
            if (node.hasNonNull("id")) {
                ObjectNode error = JSON.createObjectNode().put("jsonrpc","2.0");
                error.set("id",node.get("id"));
                error.putObject("error").put("code",-32601).put("message","Method not found");
                send(error);
            } else {
                listener.notification(node.get("method").textValue(),node.path("params"));
            }
            return;
        }
        JsonNode id = node.path("id");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || node.has("error")==node.has("result")
                || (node.has("error") && !node.get("error").isObject()))
            throw new IOException("Invalid response");
        var result = pending.remove(id.longValue());
        if (result==null) throw new IOException("Unexpected response id: "+id);
        if (node.has("error")) result.completeExceptionally(new RemoteError(node.get("error")));
        else result.complete(node.get("result"));
    }

    private void readMessages() {
        try (var in = new BufferedInputStream(process.getInputStream())) {
            byte[] line;
            while ((line=readLine(in,LIMIT,false))!=null) {
                if (line.length>0) receive(JSON.readTree(line));
            }
            if (!closing || !pending.isEmpty()) fail(new EOFException(name+" disconnected"));
        } catch (IOException | RuntimeException e) { fail(e); }
    }

    private void readLog() {
        try (var in = new BufferedInputStream(process.getErrorStream())) {
            byte[] line;
            while ((line=readLine(in,2000,true))!=null)
                Logger.getGlobal().info("["+name+"] "+new String(line,StandardCharsets.UTF_8));
        } catch (IOException ignored) { /* process exit */ }
    }

    private void fail(Exception reason) {
        if (!terminated.compareAndSet(false,true)) return;
        deadlines.shutdownNow();
        writer.shutdownNow();
        pending.forEach((id,f) -> f.completeExceptionally(reason));
        pending.clear();
        if (process.isAlive()) {
            try { process.descendants().forEach(ProcessHandle::destroyForcibly); }
            catch (RuntimeException ignored) { /* not available on every platform */ }
            process.destroyForcibly();
        }
        if (!closing) listener.disconnected(reason.toString());
    }

    public void shutdown(Duration timeout) throws IOException, InterruptedException {
        closing = true;
        long end = System.nanoTime()+timeout.toNanos();
        try {
            call("shutdown",null,timeout).result().get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            if (!process.waitFor(Math.max(0,end-System.nanoTime()),TimeUnit.NANOSECONDS) || process.exitValue()!=0)
                throw new IOException(name+" did not exit cleanly");
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("Shutdown failed",e);
        } finally { close(); }
    }

    @Override public void close() {
        closing = true;
        fail(new EOFException("Closed"));
    }
    private static final class LineTooLongException extends IOException {
        private static final long serialVersionUID = 1L;
    }

    /**
     * {@code \n} までを1行として読む。末尾の {@code \r} は取り除く。EOF なら null。
     *
     * @param truncate true なら上限を超えた分を捨てる。false なら {@link LineTooLongException} を投げる
     */
    private static byte[] readLine(InputStream in, int max, boolean truncate) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        boolean any = false;
        int b;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') {
                break;
            }
            if (buffer.size() >= max) {
                if (!truncate) {
                    throw new LineTooLongException();
                }
                continue;
            }
            buffer.write(b);
        }
        if (!any) {
            return null;
        }
        byte[] bytes = buffer.toByteArray();
        if (bytes.length > 0 && bytes[bytes.length - 1] == '\r') {
            byte[] trimmed = new byte[bytes.length - 1];
            System.arraycopy(bytes, 0, trimmed, 0, trimmed.length);
            return trimmed;
        }
        return bytes;
    }
}

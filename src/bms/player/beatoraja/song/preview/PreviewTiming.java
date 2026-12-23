package bms.player.beatoraja.song.preview;

import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Opt-in, bounded diagnostics. Only the writer thread formats records and touches stderr. */
final class PreviewTiming {
    static final boolean ENABLED = "1".equals(System.getenv("BMS_PREVIEW_TIMING"));
    static final PreviewTiming OFF = new PreviewTiming(0);
    private static final AtomicLong sequence = new AtomicLong();
    private static final AtomicLong dropped = new AtomicLong();
    private static final ThreadPoolExecutor writer = ENABLED ? new ThreadPoolExecutor(1,1,0,
            TimeUnit.SECONDS,new ArrayBlockingQueue<>(4096),r -> {
                Thread t = new Thread(r,"Preview timing");
                t.setDaemon(true);
                return t;
            },(r,e) -> dropped.incrementAndGet()) : null;

    private final long selection;
    private final long start;
    private final AtomicBoolean ended = new AtomicBoolean();

    private PreviewTiming(long selection) {
        this.selection = selection;
        start = System.nanoTime();
    }

    static PreviewTiming selected() {
        if (!ENABLED) return OFF;
        PreviewTiming timing = new PreviewTiming(sequence.incrementAndGet());
        timing.mark("selected");
        return timing;
    }

    void mark(String event) { event(event,0,0); }

    void gate(long elapsedUs) {
        emit(elapsedUs < 0 ? "timerOff" : "gate",0,0,elapsedUs);
    }

    void event(String event, long pid, long request) {
        emit(event,pid,request,-1);
    }

    private void emit(String event, long pid, long request, long gateUs) {
        if (this == OFF) return;
        long elapsed = System.nanoTime()-start;
        writer.execute(() -> {
            var row = BrewerClient.JSON.createObjectNode().put("side","host")
                    .put("hostPid",ProcessHandle.current().pid()).put("selection",selection)
                    .put("event",event).put("us",elapsed/1000);
            if (gateUs >= 0) row.put("gateUs",gateUs);
            if (pid > 0) row.put("pid",pid);
            if (request > 0) row.put("id",request);
            long lost = dropped.getAndSet(0);
            if (lost != 0) row.put("dropped",lost);
            System.err.println("PREVIEW_TIMING "+row);
        });
    }

    boolean ended() { return ended.get(); }

    void finish(String outcome) {
        if (this != OFF && ended.compareAndSet(false,true)) mark(outcome);
    }

    void failed(Exception ex) {
        if (this == OFF) return;
        Throwable cause = ex instanceof ExecutionException && ex.getCause()!=null ? ex.getCause() : ex;
        String message = String.valueOf(cause.getMessage());
        if (cause instanceof TimeoutException || message.contains("timed out") || message.startsWith("Timeout:"))
            finish("timeout");
        else if (message.contains("preview candidates were silent")) finish("silent");
        else if (cause instanceof bms.player.beatoraja.tool.ToolProcess.RemoteError) finish("rpcError");
        else if (cause instanceof java.io.EOFException) finish("disconnected");
        else finish("failed");
    }
}

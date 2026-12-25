package bms.player.beatoraja.select;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import bms.player.beatoraja.ir.IRConnection;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.ir.IRTableData;

/** Fetches optional metadata of every IR without touching UI objects or waiting on the render thread. */
final class IRTableLoader implements AutoCloseable {
    /** Tables of one IR; index is its position among the IRs given to start. */
    record Received(int index, String irname, IRTableData[] tables) { }

    private final List<Received> pending = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private boolean started, closed;

    /** One thread per IR: a slow or failing IR does not hold back the others. */
    synchronized void start(IRStatus... irs) {
        if (closed || started) return;
        started = true;
        for (int i = 0; i < irs.length; i++) {
            final int index = i;
            final String irname = irs[i].config.getIrname();
            final IRConnection connection = irs[i].connection;
            Thread thread = new Thread(() -> fetch(index, irname, connection), "ir-table-loader");
            thread.setDaemon(true);
            threads.add(thread);
            thread.start();
        }
    }

    private void fetch(int index, String irname, IRConnection connection) {
        try {
            var response = connection.getTableDatas();
            if (response == null || !response.isSucceeded()) {
                Logger.getGlobal().warning("IRからのテーブル取得失敗 - " + irname + " : " + (response == null ? "null response" : response.getMessage()));
                return;
            }
            IRTableData[] tables = response.getData();
            synchronized (this) {
                if (!closed) pending.add(new Received(index, irname, tables != null ? tables.clone() : new IRTableData[0]));
            }
        } catch (Exception | LinkageError failure) {
            Logger.getGlobal().warning("IRからのテーブル取得失敗 - " + irname + " : " + failure.getClass().getSimpleName());
        }
    }

    /** Returns what arrived since the last call, in order of arrival. */
    synchronized List<Received> take() {
        if (pending.isEmpty()) return List.of();
        var received = List.copyOf(pending);
        pending.clear();
        return received;
    }

    @Override public synchronized void close() {
        closed = true; pending.clear();
        threads.forEach(Thread::interrupt);
    }
}

package bms.player.beatoraja;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.ErrorManager;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import bms.player.beatoraja.util.Lwjgl3GameApplication;

/**
 * Delegates log output to a background thread so caller threads do not wait for
 * console or file I/O.
 */
final class AsyncLogHandler extends Handler {

	private static final int DEFAULT_CAPACITY = 8192;
	private static final long CLOSE_TIMEOUT_MILLIS = 5000;

	private final Handler delegate;
	private final BlockingQueue<LogRecord> queue;
	private final AtomicBoolean closed = new AtomicBoolean();
	private final AtomicLong droppedRecords = new AtomicLong();
	private final Thread worker;

	private volatile boolean running = true;

	AsyncLogHandler(Handler delegate) {
		this(delegate, Integer.getInteger("beatoraja.log.async.queue.size", DEFAULT_CAPACITY));
	}

	private AsyncLogHandler(Handler delegate, int capacity) {
		this.delegate = delegate;
		queue = new ArrayBlockingQueue<>(Math.max(1, capacity));
		setLevel(delegate.getLevel());
		setFilter(delegate.getFilter());
		worker = new Thread(this::processQueue, "beatoraja-async-log");
		worker.setDaemon(true);
		worker.start();
	}

	@Override
	public void publish(LogRecord record) {
		if (closed.get() || !isLoggable(record)) {
			return;
		}

		if (record instanceof Lwjgl3GameApplication.BeforeCleanupLogRecord) {
			publishToDelegate(record);
			delegate.flush();
			return;
		}

		if (queue.offer(record)) {
			return;
		}

		droppedRecords.incrementAndGet();
		if (record.getLevel().intValue() >= Level.SEVERE.intValue()) {
			queue.poll();
			queue.offer(record);
		}
	}

	@Override
	public void flush() {
		delegate.flush();
	}

	@Override
	public void close() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}

		running = false;
		worker.interrupt();
		try {
			worker.join(CLOSE_TIMEOUT_MILLIS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}

		drainQueue();
		publishDroppedRecords();
		delegate.flush();
		delegate.close();
	}

	private void processQueue() {
		while (running || !queue.isEmpty()) {
			try {
				LogRecord record = queue.poll(1, TimeUnit.SECONDS);
				if (record != null) {
					publishToDelegate(record);
				}
			} catch (InterruptedException e) {
				if (!running) {
					break;
				}
			}
		}
		drainQueue();
	}

	private void drainQueue() {
		LogRecord record;
		while ((record = queue.poll()) != null) {
			publishToDelegate(record);
		}
	}

	private void publishToDelegate(LogRecord record) {
		try {
			delegate.publish(record);
		} catch (RuntimeException e) {
			reportError(e.getMessage(), e, ErrorManager.WRITE_FAILURE);
		}
	}

	private void publishDroppedRecords() {
		long dropped = droppedRecords.get();
		if (dropped == 0) {
			return;
		}

		LogRecord record = new LogRecord(Level.WARNING, "Async logger dropped " + dropped + " log records.");
		record.setLoggerName("global");
		publishToDelegate(record);
	}
}

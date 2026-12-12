package bms.player.beatoraja.download;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonValue.ValueType;
import com.badlogic.gdx.utils.JsonWriter.OutputType;

/**
 * 外部ダウンローダーの子プロセスと、stdio 上の JSON-RPC 2.0（1行1メッセージ）で通信する。
 * <p>
 * 要求を送るのは本体だけで、ダウンローダーからは応答と通知だけを受け付ける。プロトコル違反・異常終了・
 * 応答タイムアウトのいずれかが起きたら、応答待ちの要求をすべて失敗させ、プロセスを子孫ごと終了させる。
 * </p>
 */
final class DownloaderProcess {

	interface Listener {
		/** {@code download/progress} 通知 */
		void onProgress(long requestId, JsonValue params);

		/** {@code library/added} 通知。ダウンローダーが要求によらず楽曲を配置した */
		default void onLibraryAdded(JsonValue params) {
		}

		/** 異常終了。{@link #shutdown(Duration)} による終了では呼ばれない */
		void onTerminated(DownloaderProcess source, String reason);
	}

	record Call(long id, CompletableFuture<JsonValue> result) {
	}

	static final int MAX_LINE_BYTES = 1 << 20;
	static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
	private static final int MAX_LOG_LINE = 2000;
	private static final int MAX_ERROR_MESSAGE = 200;

	private final DownloaderManifest manifest;
	private final Process process;
	private final OutputStream stdin;
	private final Listener listener;
	private final ScheduledExecutorService scheduler;
	private final Map<Long, CompletableFuture<JsonValue>> pending = new ConcurrentHashMap<>();
	private final AtomicLong nextId = new AtomicLong(1);
	private final AtomicBoolean terminated = new AtomicBoolean();
	// Pipe writes may block indefinitely. Never perform them on the caller or protocol reader.
	private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "downloader-writer");
		t.setDaemon(true);
		return t;
	});
	private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "downloader-deadlines");
		t.setDaemon(true);
		return t;
	});
	private volatile boolean shuttingDown;

	private DownloaderProcess(DownloaderManifest manifest, Process process, Listener listener,
			ScheduledExecutorService scheduler) {
		this.manifest = manifest;
		this.process = process;
		this.stdin = process.getOutputStream();
		this.listener = listener;
		this.scheduler = scheduler;
	}

	static DownloaderProcess start(DownloaderManifest manifest, Listener listener, ScheduledExecutorService scheduler)
			throws IOException {
		ProcessBuilder builder = new ProcessBuilder(manifest.command()).directory(manifest.directory.toFile());
		builder.environment().put("BEATORAJA_DOWNLOADER_PROTOCOL", String.valueOf(SongDownloadService.PROTOCOL_VERSION));
		Process process = builder.start();
		DownloaderProcess result = new DownloaderProcess(manifest, process, listener, scheduler);
		result.startThreads();
		return result;
	}

	private void startThreads() {
		Thread out = new Thread(this::readMessages, "downloader-" + manifest.id + "-stdout");
		out.setDaemon(true);
		out.start();
		Thread err = new Thread(this::readLog, "downloader-" + manifest.id + "-stderr");
		err.setDaemon(true);
		err.start();
	}

	boolean isTerminated() {
		return terminated.get();
	}

	/**
	 * 要求を送る。
	 *
	 * @param timeout 応答のタイムアウト。超えたらプロトコル違反として扱う。null なら無期限（{@code download} 用）
	 */
	Call call(String method, JsonValue params, Duration timeout) {
		long id = nextId.getAndIncrement();
		CompletableFuture<JsonValue> future = new CompletableFuture<>();
		pending.put(id, future);
		if (terminated.get()) {
			pending.remove(id);
			future.completeExceptionally(new DownloaderException(DownloaderException.HOST_CRASHED, "ダウンローダーは終了しています"));
			return new Call(id, future);
		}
		JsonValue message = new JsonValue(ValueType.object);
		message.addChild("jsonrpc", new JsonValue("2.0"));
		message.addChild("id", new JsonValue(id));
		message.addChild("method", new JsonValue(method));
		if (params != null) {
			message.addChild("params", params);
		}
		if (timeout != null) {
			try {
				deadlines.schedule(() -> {
					if (!future.isDone()) {
						fail("応答がありません: " + method);
					}
				}, timeout.toMillis(), TimeUnit.MILLISECONDS);
			} catch (RejectedExecutionException e) {
				// 本体の終了中。応答待ちは shutdown が片付ける
			}
		}
		send(message);
		return new Call(id, future);
	}

	void notify(String method, JsonValue params) {
		JsonValue message = new JsonValue(ValueType.object);
		message.addChild("jsonrpc", new JsonValue("2.0"));
		message.addChild("method", new JsonValue(method));
		if (params != null) {
			message.addChild("params", params);
		}
		send(message);
	}

	void cancel(long requestId) {
		if (pending.containsKey(requestId)) {
			JsonValue params = new JsonValue(ValueType.object);
			params.addChild("id", new JsonValue(requestId));
			notify("$/cancelRequest", params);
		}
	}

	/**
	 * {@code shutdown} を送って終了を待つ。応答または終了が {@code timeout} を超えたら子孫ごと強制終了する。
	 */
	void shutdown(Duration timeout) {
		shuttingDown = true;
		long deadline = System.nanoTime() + timeout.toNanos();
		if (!terminated.get()) {
			try {
				call("shutdown", null, null).result().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} catch (Exception e) {
				Logger.getGlobal().info("[downloader:" + manifest.id + "] shutdown に応答しませんでした: " + e);
			}
		}
		try {
			if (!process.waitFor(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
				Logger.getGlobal().warning("[downloader:" + manifest.id + "] 終了しないため強制終了します");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		fail("shutdown");
	}

	private void send(JsonValue message) {
		byte[] line = (message.toJson(OutputType.json) + "\n").getBytes(StandardCharsets.UTF_8);
		if (terminated.get()) {
			return;
		}
		try {
			writer.execute(() -> {
				if (terminated.get()) return;
				try {
					stdin.write(line);
					stdin.flush();
				} catch (IOException e) {
					fail("書き込みに失敗しました: " + e.getMessage());
				}
			});
		} catch (RejectedExecutionException e) {
			// Already terminated; fail() has completed pending calls.
		}
	}

	/** 異常終了として扱う。2回目以降の呼び出しは何もしない。 */
	private void fail(String reason) {
		if (!terminated.compareAndSet(false, true)) {
			return;
		}
		List<CompletableFuture<JsonValue>> waiting = new ArrayList<>(pending.values());
		pending.clear();
		for (CompletableFuture<JsonValue> f : waiting) {
			f.completeExceptionally(new DownloaderException(DownloaderException.HOST_CRASHED,
					"ダウンローダーが終了しました: " + reason));
		}
		deadlines.shutdownNow();
		writer.shutdownNow();
		destroyTree();
		if (!shuttingDown) {
			Logger.getGlobal().warning("[downloader:" + manifest.id + "] " + reason);
			try {
				scheduler.execute(() -> listener.onTerminated(this, reason));
			} catch (RejectedExecutionException e) {
				// 本体の終了中
			}
		}
	}

	private void destroyTree() {
		try {
			process.descendants().forEach(ProcessHandle::destroyForcibly);
		} catch (RuntimeException e) {
			// プラットフォームが子孫の列挙に対応していない
		}
		process.destroyForcibly();
	}

	private void readMessages() {
		try (InputStream in = new BufferedInputStream(process.getInputStream())) {
			while (!terminated.get()) {
				byte[] line = readLine(in, MAX_LINE_BYTES, false);
				if (line == null) {
					break;
				}
				if (line.length > 0) {
					handleLine(new String(line, StandardCharsets.UTF_8));
				}
			}
		} catch (LineTooLongException e) {
			fail("1行の長さが上限を超えました");
			return;
		} catch (IOException e) {
			if (!terminated.get()) {
				fail("読み込みに失敗しました: " + e.getMessage());
			}
			return;
		}
		if (!terminated.get()) {
			String code;
			try {
				code = process.waitFor(1, TimeUnit.SECONDS) ? String.valueOf(process.exitValue()) : "不明";
			} catch (InterruptedException e) {
				code = "不明";
			}
			fail("プロセスが終了しました (exit " + code + ")");
		}
	}

	private void readLog() {
		try (InputStream in = new BufferedInputStream(process.getErrorStream())) {
			byte[] line;
			while ((line = readLine(in, MAX_LOG_LINE, true)) != null) {
				if (line.length > 0) {
					Logger.getGlobal().info("[downloader:" + manifest.id + "] " + new String(line, StandardCharsets.UTF_8));
				}
			}
		} catch (IOException e) {
			// プロセス終了
		}
	}

	private void handleLine(String line) {
		JsonValue message;
		try {
			message = new JsonReader().parse(line);
		} catch (RuntimeException e) {
			fail("不正なJSONを受け取りました");
			return;
		}
		if (message == null || !message.isObject() || !"2.0".equals(string(message.get("jsonrpc")))) {
			fail("JSON-RPC 2.0 のメッセージではありません");
			return;
		}
		JsonValue method = message.get("method");
		JsonValue id = message.get("id");
		boolean hasId = id != null && !id.isNull();
		if (method != null) {
			if (hasId) {
				// ダウンローダーからの要求は定義していない
				JsonValue error = new JsonValue(ValueType.object);
				error.addChild("code", new JsonValue(-32601));
				error.addChild("message", new JsonValue("Method not found"));
				JsonValue response = new JsonValue(ValueType.object);
				response.addChild("jsonrpc", new JsonValue("2.0"));
				response.addChild("id", copyId(id));
				response.addChild("error", error);
				send(response);
				return;
			}
			handleNotification(string(method), message.get("params"));
			return;
		}
		if (!hasId || !id.isLong()) {
			fail("応答の id が不正です");
			return;
		}
		if ((message.get("result") == null) == (message.get("error") == null)) {
			fail("応答には result または error の一方が必要です");
			return;
		}
		CompletableFuture<JsonValue> future = pending.remove(id.asLong());
		if (future == null) {
			fail("送っていない id への応答を受け取りました: " + id.asLong());
			return;
		}
		JsonValue error = message.get("error");
		if (error != null && !error.isNull()) {
			future.completeExceptionally(toException(error));
		} else {
			JsonValue result = message.get("result");
			future.complete(result != null ? result : new JsonValue(ValueType.nullValue));
		}
	}

	private void handleNotification(String method, JsonValue params) {
		if (method == null) {
			return;
		}
		switch (method) {
		case "download/progress" -> {
			if (params != null && params.isObject() && params.get("id") != null && params.get("id").isLong()) {
				try {
					listener.onProgress(params.get("id").asLong(), params);
				} catch (RuntimeException e) {
					Logger.getGlobal().log(Level.WARNING, "ダウンロード進捗の処理に失敗しました", e);
				}
			}
		}
		case "library/added" -> {
			if (params != null && params.isObject()) {
				try {
					listener.onLibraryAdded(params);
				} catch (RuntimeException e) {
					Logger.getGlobal().log(Level.WARNING, "楽曲の追加通知の処理に失敗しました", e);
				}
			}
		}
		case "log" -> {
			if (params != null && params.isObject()) {
				String text = truncate(string(params.get("message")), MAX_LOG_LINE);
				if (text != null) {
					Level level = switch (String.valueOf(string(params.get("level")))) {
					case "error" -> Level.SEVERE;
					case "warn" -> Level.WARNING;
					case "debug" -> Level.FINE;
					default -> Level.INFO;
					};
					Logger.getGlobal().log(level, "[downloader:" + manifest.id + "] " + text);
				}
			}
		}
		default -> {
			// 知らない通知は無視する
		}
		}
	}

	private static DownloaderException toException(JsonValue error) {
		int code = -32603;
		String message = "";
		String fallbackUrl = null;
		if (error.isObject()) {
			JsonValue c = error.get("code");
			if (c != null && c.isLong()) {
				code = (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, c.asLong()));
			}
			String m = string(error.get("message"));
			message = m != null ? truncate(m.replaceAll("\\p{Cntrl}", " "), MAX_ERROR_MESSAGE) : "";
			JsonValue data = error.get("data");
			if (data != null && data.isObject()) {
				String url = string(data.get("fallbackUrl"));
				if (url != null && url.length() <= 4096 && (url.startsWith("https://") || url.startsWith("http://"))) {
					fallbackUrl = url;
				}
			}
		}
		return new DownloaderException(code, message, fallbackUrl);
	}

	private static JsonValue copyId(JsonValue id) {
		if (id.isLong()) {
			return new JsonValue(id.asLong());
		}
		if (id.isString()) {
			return new JsonValue(id.asString());
		}
		return new JsonValue(ValueType.nullValue);
	}

	static String string(JsonValue value) {
		return value != null && value.isString() ? value.asString() : null;
	}

	static String truncate(String s, int max) {
		return s == null || s.length() <= max ? s : s.substring(0, max);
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

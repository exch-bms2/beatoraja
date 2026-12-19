package bms.player.beatoraja.download;

import bms.player.beatoraja.tool.*;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter.OutputType;

/** Download-specific notification and error mapping on the common RPC transport. */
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

	static final int MAX_LINE_BYTES = ToolProcess.LIMIT;
	static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
	private static final int MAX_LOG_LINE = 2000;
	private static final int MAX_ERROR_MESSAGE = 200;

	private final DownloaderManifest manifest;
	private static final ObjectMapper JSON = new ObjectMapper();
	private final Listener listener;
	private final ToolProcess session;

	private DownloaderProcess(DownloaderManifest manifest, Listener listener, ScheduledExecutorService scheduler)
			throws IOException {
		this.manifest = manifest;
		this.listener = listener;
		session = ExternalToolManager.start(manifest.tool,"song.download",ToolRegistry.Lifecycle.PERSISTENT,
				Map.of("BEATORAJA_DOWNLOADER_PROTOCOL",String.valueOf(SongDownloadService.PROTOCOL_VERSION)),
				new ToolProcess.Listener() {
					public void notification(String method, JsonNode params) {
						handleNotification(method,params.isObject() ? decode(params) : null);
					}
					public void disconnected(String reason) {
						try {
							scheduler.execute(() -> listener.onTerminated(DownloaderProcess.this,reason));
						} catch (RejectedExecutionException ignored) { /* service closed */ }
					}
				});
	}

	static DownloaderProcess start(DownloaderManifest manifest, Listener listener, ScheduledExecutorService scheduler)
			throws IOException {
		return new DownloaderProcess(manifest,listener,scheduler);
	}

	private static JsonValue decode(JsonNode node) {
		return new JsonReader().parse(node.toString());
	}

	boolean isTerminated() { return session.isTerminated(); }

	Call call(String method, JsonValue params, Duration timeout) {
		JsonNode payload;
		try {
			payload = params==null ? null : JSON.readTree(params.toJson(OutputType.json));
		} catch (IOException e) {
			throw new IllegalArgumentException("Invalid download parameters",e);
		}
		var call = session.call(method,payload,timeout);
		return new Call(call.id(),call.result().handle((value,error) -> {
			if (error instanceof ToolProcess.RemoteError remote)
				throw new CompletionException(toException(decode(remote.error())));
			if (error!=null) throw new CompletionException(
					new DownloaderException(DownloaderException.HOST_CRASHED,error.toString()));
			return decode(value);
		}));
	}

	void cancel(long id) { session.cancel(id); }

	void shutdown(Duration timeout) {
		try {
			session.shutdown(timeout);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (IOException e) {
			Logger.getGlobal().info("[downloader:"+manifest.id+"] "+e);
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
			if (manifest.tool.supports("library.notify",1) && params != null && params.isObject()) {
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

	static String string(JsonValue value) {
		return value != null && value.isString() ? value.asString() : null;
	}

	static String truncate(String s, int max) {
		return s == null || s.length() <= max ? s : s.substring(0, max);
	}

}

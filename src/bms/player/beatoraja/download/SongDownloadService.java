package bms.player.beatoraja.download;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonValue.ValueType;

import bms.player.beatoraja.song.SongData;

/**
 * 外部楽曲ダウンローダーへの要求を管理する。
 * <p>
 * 要求の順番待ち、同じ譜面の重複防止、同時実行数の制御、異常終了時の再起動、応答の検証を受け持つ。
 * 結果は {@link #drainEvents()} でメインスレッドが受け取り、楽曲データベースの更新を行う。
 * 仕様は {@code docs/song-downloader-protocol-ja.md} を参照。
 * </p>
 */
public final class SongDownloadService implements AutoCloseable {

	public static final int PROTOCOL_VERSION = 1;
	static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(5);
	private static final long[] RESTART_DELAYS_MS = { 1000, 5000, 30000 };
	private static final int MAX_CONCURRENT_LIMIT = 16;
	private static final int MAX_FALLBACK_URLS = 256;

	/** {@link #submit} の結果 */
	public enum SubmitResult {
		/** 要求を受け付けた */
		QUEUED,
		/** 同じ譜面を既に処理中 */
		ALREADY_QUEUED,
		/** ダウンローダーを利用できない */
		UNAVAILABLE
	}

	/** メインスレッドへ渡す出来事 */
	public sealed interface Event permits Completed, Failed, Notice, LibraryAdded {
	}

	/** ダウンロードと検証が終わった。{@code folders} を楽曲データベースへ登録する */
	public record Completed(DownloadRequest request, List<String> folders) implements Event {
	}

	public record Failed(DownloadRequest request, DownloaderException error) implements Event {
	}

	/** ダウンローダーが要求によらず楽曲を配置した（{@code library/added}）。{@code folders} を楽曲データベースへ登録する */
	public record LibraryAdded(List<String> folders) implements Event {
	}

	/** ダウンローダー自体の状態の知らせ */
	public record Notice(String message, boolean error) implements Event {
	}

	private enum State {
		STARTING, READY, RESTARTING, DISABLED, CLOSED
	}

	private static final class Job {
		final DownloadRequest request;
		long callId = -1;
		String message;
		long receivedBytes = -1;
		long totalBytes = -1;

		Job(DownloadRequest request) {
			this.request = request;
		}
	}

	private final DownloaderManifest manifest;
	private final Supplier<String[]> bmsroot;
	private final String hostVersion;
	private final ScheduledExecutorService executor;
	private final Queue<Event> events = new ConcurrentLinkedQueue<>();

	// 以下は this で同期する
	private State state = State.STARTING;
	private DownloaderProcess process;
	private int maxConcurrent = 1;
	private int restarts;
	private boolean started;
	private final Deque<Job> waiting = new ArrayDeque<>();
	private final Map<Long, Job> running = new HashMap<>();
	private final Map<String, String> fallbackUrls = new LinkedHashMap<>();

	/**
	 * @param bmsroot 楽曲ルートの供給元（検証のたびに参照する）
	 * @param hostVersion {@code initialize} で渡す本体のバージョン
	 */
	public SongDownloadService(DownloaderManifest manifest, Supplier<String[]> bmsroot, String hostVersion) {
		this.manifest = manifest;
		this.bmsroot = bmsroot;
		this.hostVersion = hostVersion;
		ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, r -> {
			Thread t = new Thread(r, "downloader-" + manifest.id);
			t.setDaemon(true);
			return t;
		});
		executor.setRemoveOnCancelPolicy(true);
		this.executor = executor;
	}

	/** ダウンローダーを起動する（非同期） */
	public synchronized void start() {
		if (started || state == State.CLOSED || state == State.DISABLED) return;
		started = true;
		executor.execute(this::launch);
	}

	public DownloaderManifest getManifest() {
		return manifest;
	}

	/** 要求を受け付けられる状態か（再起動中も含む） */
	public synchronized boolean isAvailable() {
		return state != State.DISABLED && state != State.CLOSED;
	}

	/**
	 * 譜面のダウンロードを要求する。
	 */
	public synchronized SubmitResult submit(DownloadRequest request) {
		if (!isAvailable()) {
			return SubmitResult.UNAVAILABLE;
		}
		if (isActive(request)) {
			return SubmitResult.ALREADY_QUEUED;
		}
		waiting.add(new Job(request));
		dispatch();
		return SubmitResult.QUEUED;
	}

	/** 譜面の要求が処理中（順番待ちを含む）か */
	public synchronized boolean isActive(SongData song) {
		return waiting.stream().anyMatch(j -> j.request.isSameChart(song))
				|| running.values().stream().anyMatch(j -> j.request.isSameChart(song));
	}

	private boolean isActive(DownloadRequest request) {
		return waiting.stream().anyMatch(j -> j.request.isSameChart(request))
				|| running.values().stream().anyMatch(j -> j.request.isSameChart(request));
	}

	/** 譜面の要求を取り消す。応答待ちなら {@code $/cancelRequest} を送る */
	public synchronized void cancel(SongData song) {
		waiting.removeIf(j -> {
			if (j.request.isSameChart(song)) {
				events.add(new Failed(j.request, new DownloaderException(DownloaderException.CANCELLED, "取り消しました")));
				return true;
			}
			return false;
		});
		if (process != null) {
			for (Job job : running.values()) {
				if (job.request.isSameChart(song)) {
					process.cancel(job.callId);
				}
			}
		}
	}

	/** 直近の失敗でダウンローダーが示した、配布サイト等のURL。なければ null */
	public synchronized String getFallbackUrl(SongData song) {
		if (song == null) {
			return null;
		}
		for (String key : new String[] { lower(song.getSha256()), lower(song.getMd5()) }) {
			if (key != null && fallbackUrls.containsKey(key)) {
				return fallbackUrls.get(key);
			}
		}
		return null;
	}

	/**
	 * 画面に表示する進捗。処理中の要求がなければ null。
	 */
	public synchronized String getStatusText() {
		if (running.isEmpty() && waiting.isEmpty()) {
			return null;
		}
		Job job = running.isEmpty() ? waiting.peekFirst() : running.values().iterator().next();
		StringBuilder sb = new StringBuilder("downloading: ").append(job.request.displayName());
		if (job.message != null) {
			sb.append(" ").append(job.message);
		} else if (job.receivedBytes >= 0) {
			sb.append(" ").append(job.receivedBytes / (1024 * 1024)).append("MB");
			if (job.totalBytes > 0) {
				sb.append(" / ").append(job.totalBytes / (1024 * 1024)).append("MB");
			}
		}
		int others = running.size() + waiting.size() - 1;
		if (others > 0) {
			sb.append(" (+").append(others).append(")");
		}
		return sb.toString();
	}

	/** 溜まった出来事を取り出す（メインスレッドから呼ぶ） */
	public List<Event> drainEvents() {
		List<Event> result = new ArrayList<>();
		Event e;
		while ((e = events.poll()) != null) {
			result.add(e);
		}
		return result;
	}

	/**
	 * ダウンローダーを終了させる。応答待ちの要求は破棄する。
	 */
	@Override
	public void close() {
		DownloaderProcess p;
		synchronized (this) {
			if (state == State.CLOSED) {
				return;
			}
			state = State.CLOSED;
			p = process;
			process = null;
			waiting.clear();
			running.clear();
		}
		if (p != null) {
			p.shutdown(SHUTDOWN_TIMEOUT);
		}
		executor.shutdownNow();
	}

	// ---- 以下は executor 上で動く ----

	private void launch() {
		synchronized (this) {
			if (state == State.CLOSED || state == State.DISABLED) {
				return;
			}
		}
		int protocol = manifest.selectProtocol(PROTOCOL_VERSION);
		if (protocol < 0) {
			disable("ダウンローダー " + manifest.name + " は対応していないプロトコルです");
			return;
		}
		DownloaderProcess p;
		try {
			p = DownloaderProcess.start(manifest, new ProcessListener(), executor);
		} catch (IOException e) {
			Logger.getGlobal().warning("ダウンローダーを起動できません: " + manifest + " : " + e.getMessage());
			handleTermination(null, "起動できません: " + e.getMessage());
			return;
		}
		synchronized (this) {
			if (state == State.CLOSED) {
				p.shutdown(SHUTDOWN_TIMEOUT);
				return;
			}
			// close() must also own the process while initialize is still pending.
			process = p;
		}
		JsonValue result;
		try {
			result = p.call("initialize", initializeParams(protocol), DownloaderProcess.REQUEST_TIMEOUT).result()
					.get(DownloaderProcess.REQUEST_TIMEOUT.toMillis() + 1000, TimeUnit.MILLISECONDS);
		} catch (ExecutionException | TimeoutException e) {
			Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
			if (cause instanceof DownloaderException de && de.code != DownloaderException.HOST_CRASHED) {
				// initialize をエラーで拒否した。再起動しても同じなので無効化する
				p.shutdown(SHUTDOWN_TIMEOUT);
				disable("ダウンローダーの初期化に失敗しました: " + de.getMessage());
			} else if (!p.isTerminated()) {
				p.shutdown(SHUTDOWN_TIMEOUT);
				handleTermination(null, "初期化に失敗しました");
			}
			// 異常終了の場合は ProcessListener が再起動を扱う
			return;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			p.shutdown(SHUTDOWN_TIMEOUT);
			return;
		}
		if (!result.isObject()) {
			p.shutdown(SHUTDOWN_TIMEOUT);
			disable("ダウンローダーの初期化応答が不正です");
			return;
		}
		int concurrent = 1;
		if (result.isObject() && result.get("maxConcurrent") != null && result.get("maxConcurrent").isLong()) {
			concurrent = (int) Math.max(1, Math.min(MAX_CONCURRENT_LIMIT, result.get("maxConcurrent").asLong()));
		}
		boolean closeNow;
		synchronized (this) {
			closeNow = state == State.CLOSED;
			if (!closeNow) {
				process = p;
				maxConcurrent = concurrent;
				state = State.READY;
				Logger.getGlobal().info("ダウンローダーを起動しました: " + manifest);
				dispatch();
			}
		}
		if (closeNow) {
			p.shutdown(SHUTDOWN_TIMEOUT);
		}
	}

	private JsonValue initializeParams(int protocol) {
		JsonValue params = new JsonValue(ValueType.object);
		params.addChild("protocolVersion", new JsonValue(protocol));
		JsonValue host = new JsonValue(ValueType.object);
		host.addChild("name", new JsonValue("beatoraja"));
		host.addChild("version", new JsonValue(hostVersion));
		params.addChild("host", host);
		params.addChild("locale", new JsonValue(Locale.getDefault().toLanguageTag()));
		JsonValue roots = new JsonValue(ValueType.array);
		String[] configured = bmsroot.get();
		if (configured != null) {
			for (String r : configured) {
				if (r == null || r.isBlank()) {
					continue;
				}
				try {
					roots.addChild(new JsonValue(java.nio.file.Paths.get(r).toAbsolutePath().normalize().toString()));
				} catch (RuntimeException e) {
					// 不正なパスは渡さない
				}
			}
		}
		params.addChild("bmsRoots", roots);
		JsonValue capabilities = new JsonValue(ValueType.object);
		capabilities.addChild("libraryAdded", new JsonValue(true));
		params.addChild("capabilities", capabilities);
		return params;
	}

	/** this で同期した状態で呼ぶ */
	private void dispatch() {
		// 異常終了した直後は再起動を待つ（順番待ちの要求は失敗させない）
		if (state != State.READY || process == null || process.isTerminated()) {
			return;
		}
		while (running.size() < maxConcurrent && !waiting.isEmpty()) {
			Job job = waiting.pollFirst();
			DownloaderProcess.Call call = process.call("download", job.request.toParams(), null);
			job.callId = call.id();
			running.put(call.id(), job);
			Logger.getGlobal().info("ダウンロード要求: " + job.request.displayName());
			call.result().whenCompleteAsync((result, error) -> finish(job, result, error), executor);
		}
	}

	private void finish(Job job, JsonValue result, Throwable error) {
		Event event;
		if (error != null) {
			Throwable cause = error instanceof java.util.concurrent.CompletionException && error.getCause() != null
					? error.getCause() : error;
			DownloaderException de = cause instanceof DownloaderException d ? d
					: new DownloaderException(DownloaderException.HOST_CRASHED, String.valueOf(cause));
			event = new Failed(job.request, de);
		} else {
			try {
				event = new Completed(job.request, DownloadedChartValidator.validate(result, bmsroot.get(), job.request));
			} catch (DownloaderException e) {
				event = new Failed(job.request, e);
			}
		}
		synchronized (this) {
			running.remove(job.callId);
			if (state == State.CLOSED) {
				return;
			}
			if (event instanceof Failed f) {
				rememberFallback(job.request, f.error.fallbackUrl);
				Logger.getGlobal().warning("ダウンロード失敗: " + job.request.displayName() + " : " + f.error.getMessage()
						+ " (code " + f.error.code + ")");
			} else {
				Logger.getGlobal().info("ダウンロード完了: " + job.request.displayName());
			}
			events.add(event);
			dispatch();
		}
	}

	private void rememberFallback(DownloadRequest request, String url) {
		if (url == null) {
			return;
		}
		for (String key : new String[] { request.sha256, request.md5 }) {
			if (key != null) {
				fallbackUrls.remove(key);
				fallbackUrls.put(key, url);
			}
		}
		while (fallbackUrls.size() > MAX_FALLBACK_URLS) {
			fallbackUrls.remove(fallbackUrls.keySet().iterator().next());
		}
	}

	private void handleTermination(DownloaderProcess source, String reason) {
		long delay;
		synchronized (this) {
			if (state == State.CLOSED || state == State.DISABLED) {
				return;
			}
			if (source != null && process != null && source != process) {
				return;
			}
			process = null;
			if (restarts >= RESTART_DELAYS_MS.length) {
				delay = -1;
			} else {
				delay = RESTART_DELAYS_MS[restarts++];
				state = State.RESTARTING;
			}
		}
		if (delay < 0) {
			disable("ダウンローダーが繰り返し異常終了したため無効化しました: " + reason);
			return;
		}
		Logger.getGlobal().warning("ダウンローダーを " + delay + "ms 後に再起動します: " + reason);
		try {
			executor.schedule(this::launch, delay, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			// 終了中
		}
	}

	private void disable(String message) {
		List<Job> dropped;
		synchronized (this) {
			if (state == State.CLOSED) {
				return;
			}
			state = State.DISABLED;
			dropped = new ArrayList<>(waiting);
			waiting.clear();
			for (Job job : dropped) {
				events.add(new Failed(job.request, new DownloaderException(DownloaderException.HOST_UNAVAILABLE, message)));
			}
			events.add(new Notice(message, true));
		}
		Logger.getGlobal().warning(message);
	}

	private static String lower(String s) {
		return s == null || s.isEmpty() ? null : s.toLowerCase(Locale.ROOT);
	}

	private final class ProcessListener implements DownloaderProcess.Listener {
		@Override
		public void onProgress(long requestId, JsonValue params) {
			synchronized (SongDownloadService.this) {
				Job job = running.get(requestId);
				if (job == null) {
					return;
				}
				JsonValue received = params.get("receivedBytes");
				JsonValue total = params.get("totalBytes");
				job.receivedBytes = received != null && received.isLong() ? received.asLong() : -1;
				job.totalBytes = total != null && total.isLong() ? total.asLong() : -1;
				String message = DownloaderProcess.string(params.get("message"));
				job.message = message != null ? DownloaderProcess.truncate(message.replaceAll("\\p{Cntrl}", " "), 200) : null;
			}
		}

		@Override
		public void onLibraryAdded(JsonValue params) {
			List<String> folders = DownloadedChartValidator.addedFolders(params, bmsroot.get());
			if (!folders.isEmpty()) {
				events.add(new LibraryAdded(folders));
			}
		}

		@Override
		public void onTerminated(DownloaderProcess source, String reason) {
			handleTermination(source, reason);
		}
	}
}

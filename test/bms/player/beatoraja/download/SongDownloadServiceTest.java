package bms.player.beatoraja.download;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Predicate;

import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.tool.ToolRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 外部楽曲ダウンローダーとの連携を、JDK だけで書いた偽のダウンローダー（{@link FakeDownloader}）を
 * 子プロセスとして起動して確認する。
 */
public final class SongDownloadServiceTest {

	private static Path temp;
	private static Path bmsRoot;
	private static int counter;

	public static void main(String[] args) throws Exception {
		temp = Files.createTempDirectory("beatoraja-downloader-");
		try {
			bmsRoot = Files.createDirectories(temp.resolve("bms"));
			manifestValidation();
			unsupportedProtocolDisables();
			initializationLifecycle();
			blockedPipeDoesNotBlockCaller();
			downloadFlow();
			registeredDownloader();
		} finally {
			try (var paths = Files.walk(temp)) {
				for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
					Files.deleteIfExists(p);
				}
			}
		}
		System.out.println("SongDownloadServiceTest passed");
	}

	private static void manifestValidation() throws Exception {
		Path root = Files.createDirectories(temp.resolve("manifests/tools"));
		writeManifest(root.resolve("good"), "[1]", "[\"tool\", \"--stdio\"]");
		writeManifest(root.resolve("escape"), "[1]", "[\"../outside/tool\"]");
		writeManifest(root.resolve("Bad_ID"), "[1]", "[\"tool\"]");
		writeManifest(root.resolve("java"), "[1]", "[\"${java}\", \"-version\", \"${java}\"]");
		writeManifest(root.resolve("notjava"), "[1]", "[\"x${java}\"]");
		Files.createDirectories(root.resolve("broken"));
		Files.writeString(root.resolve("broken").resolve(DownloaderManifest.FILE_NAME), "{\"manifestVersion\":1,");
		Files.writeString(root.resolve("good").resolve("tool"), "");

		List<String> ids = DownloaderManifest.discover(root).stream().map(m -> m.id).toList();
		check(ids.equals(List.of("good", "java", "notjava")), "only the valid manifests are discovered: " + ids);
		DownloaderManifest good = DownloaderManifest.find(root, "good").orElseThrow();
		check(good.command().get(0).equals(root.resolve("good").resolve("tool").toAbsolutePath().normalize().toString()),
				"local executable resolves against the manifest directory");
		check(good.selectProtocol(1) == 1 && good.selectProtocol(2) == -1, "protocol negotiation");
		check(DownloaderManifest.find(root, "escape").isEmpty(), "executable outside the downloader directory is refused");
		check(DownloaderManifest.find(root, "../good").isEmpty(), "id with path separators is refused");
		javaPlaceholder(root);
		guiCommand();
	}

	/** gui は任意で、command と同じ規則で解決する。不正な gui はダウンローダー自体を無効にしない */
	private static void guiCommand() throws Exception {
		Path root = Files.createDirectories(temp.resolve("gui-manifests/tools"));
		writeManifest(root.resolve("withgui"), "[1]", "[\"tool\"]", "{\"windows\":[\"${java}\",\"-version\"],"
				+ "\"macos\":[\"${java}\",\"-version\"],\"linux\":[\"${java}\",\"-version\"]}");
		writeManifest(root.resolve("nogui"), "[1]", "[\"tool\"]");
		writeManifest(root.resolve("escapegui"), "[1]", "[\"tool\"]", "{\"windows\":[\"../x/gui\"],"
				+ "\"macos\":[\"../x/gui\"],\"linux\":[\"../x/gui\"]}");
		writeManifest(root.resolve("othergui"), "[1]", "[\"tool\"]", "{\"none\":[\"gui\"]}");
		writeManifest(root.resolve("badgui"), "[1]", "[\"tool\"]", "\"gui\"");

		List<String> ids = DownloaderManifest.discover(root).stream().map(m -> m.id).toList();
		check(ids.equals(List.of("badgui", "escapegui", "nogui", "othergui", "withgui")),
				"a broken gui does not hide the downloader: " + ids);
		Path hostJava = Path.of(System.getProperty("java.home"), "bin",
				DownloaderManifest.currentOs().equals("windows") ? "java.exe" : "java");
		List<String> gui = DownloaderManifest.find(root, "withgui").orElseThrow().guiCommand().orElseThrow();
		check(gui.equals(List.of(hostJava.toString(), "-version")), "gui resolves like command: " + gui);
		Process process = new ProcessBuilder(gui).directory(root.resolve("withgui").toFile()).redirectErrorStream(true).start();
		process.getInputStream().readAllBytes();
		check(process.waitFor() == 0, "the resolved gui command starts");
		for (String id : List.of("nogui", "escapegui", "othergui", "badgui")) {
			DownloaderManifest manifest = DownloaderManifest.find(root, id).orElseThrow();
			check(manifest.guiCommand().isEmpty(), id + ": no usable gui");
			check(manifest.command().get(0).endsWith("tool"), id + ": command still resolves");
		}
	}

	/** ${java} は本体を動かしている Java に置き換わり、同梱 JRE でもその Java で起動できる */
	private static void javaPlaceholder(Path root) throws Exception {
		Path hostJava = Path.of(System.getProperty("java.home"), "bin",
				DownloaderManifest.currentOs().equals("windows") ? "java.exe" : "java");
		List<String> command = DownloaderManifest.find(root, "java").orElseThrow().command();
		check(command.equals(List.of(hostJava.toString(), "-version", "${java}")),
				"${java} as the executable becomes the host's Java and later arguments stay as written: " + command);
		Process process = new ProcessBuilder(command.subList(0, 2)).redirectErrorStream(true).start();
		String version = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		check(process.waitFor() == 0 && version.contains(System.getProperty("java.version")),
				"the resolved Java starts and is the host's Java: " + version);

		List<String> other = DownloaderManifest.find(root, "notjava").orElseThrow().command();
		check(other.equals(List.of("x${java}")), "only an exact ${java} is replaced: " + other);

		Path noJava = Files.createDirectories(temp.resolve("jre-without-java").resolve("bin"));
		try {
			ToolRegistry.resolve(root, new ObjectMapper().readTree("[\"${java}\"]"),
					noJava.getParent());
			throw new AssertionError("a Java home without bin/java must be refused");
		} catch (IllegalArgumentException expected) {
			check(expected.getMessage().contains("Java executable not found"), expected.getMessage());
		}
	}

	private static void unsupportedProtocolDisables() throws Exception {
		Path root = Files.createDirectories(temp.resolve("protocol/tools"));
		writeManifest(root.resolve("future"), "[2]", fakeCommand());
		SongDownloadService service = new SongDownloadService(DownloaderManifest.find(root, "future").orElseThrow(),
				() -> new String[] { bmsRoot.toString() }, "test");
		try {
			service.start();
			awaitEvent(service, e -> e instanceof SongDownloadService.Notice n && n.error(), 10_000);
			check(!service.isAvailable(), "unsupported protocol disables the downloader");
			check(service.submit(request("ok", null)) == SongDownloadService.SubmitResult.UNAVAILABLE,
					"disabled downloader rejects requests");
		} finally {
			service.close();
		}
	}

	private static void initializationLifecycle() throws Exception {
		Path root = Files.createDirectories(temp.resolve("lifecycle/tools"));
		Path pid = temp.resolve("initializing.pid");
		writeManifest(root.resolve("initializing"), "[1]", fakeCommand("init-hang", pid.toString()));
		SongDownloadService service = new SongDownloadService(DownloaderManifest.find(root, "initializing").orElseThrow(),
				() -> new String[] { bmsRoot.toString() }, "test");
		try {
			service.start();
			long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
			while ((!Files.exists(pid) || Files.size(pid) == 0) && System.nanoTime() < deadline) Thread.sleep(20);
			check(Files.exists(pid), "initializing process started");
			long child = Long.parseLong(Files.readString(pid));
			service.close();
			deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
			while (ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false) && System.nanoTime() < deadline)
				Thread.sleep(20);
			check(!ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false),
					"close terminates the process even while initialize is pending");
		} finally {
			service.close();
		}
		writeManifest(root.resolve("invalid"), "[1]", fakeCommand("init-null"));
		try (SongDownloadService invalid = new SongDownloadService(DownloaderManifest.find(root, "invalid").orElseThrow(),
				() -> new String[] { bmsRoot.toString() }, "test")) {
			invalid.start();
			awaitEvent(invalid, e -> e instanceof SongDownloadService.Notice n && n.error(), 5000);
			check(!invalid.isAvailable(), "null initialize result disables the downloader");
		}
	}

	private static void blockedPipeDoesNotBlockCaller() throws Exception {
		Path root = Files.createDirectories(temp.resolve("blocked/tools"));
		writeManifest(root.resolve("fake"), "[1]", fakeCommand("no-read"));
		var scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
		DownloaderProcess process = DownloaderProcess.start(DownloaderManifest.find(root, "fake").orElseThrow(),
				new DownloaderProcess.Listener() {
					public void onProgress(long id, com.badlogic.gdx.utils.JsonValue params) { }
					public void onTerminated(DownloaderProcess source, String reason) { }
				}, scheduler);
		var caller = java.util.concurrent.Executors.newSingleThreadExecutor();
		try {
			// Several MiB exceed the pipe buffer. The downloader stops reading at the first download.
			caller.submit(() -> {
				for (int i = 0; i < 512; i++) {
					var params = new com.badlogic.gdx.utils.JsonValue(com.badlogic.gdx.utils.JsonValue.ValueType.object);
					params.addChild("payload", new com.badlogic.gdx.utils.JsonValue("x".repeat(8192)));
					process.call("download", params, java.time.Duration.ofMillis(1000));
				}
			}).get(3, java.util.concurrent.TimeUnit.SECONDS);
			long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
			while (!process.isTerminated() && System.nanoTime() < deadline) Thread.sleep(20);
			check(process.isTerminated(), "deadlines terminate a downloader blocked on stdin");
		} finally {
			process.shutdown(java.time.Duration.ofMillis(100));
			caller.shutdownNow();
			scheduler.shutdownNow();
		}
	}

	private static void registeredDownloader() throws Exception {
		Path dir = Files.createDirectories(temp.resolve("tools/bmsdripper"));
		Files.writeString(dir.resolve("tool.json"), """
				{"manifestVersion":1,"name":"BMSDripper","version":"0.1.0","id":"bmsdripper",
				 "capabilities":{"song.download":[1],"library.notify":[1]},"lifecycle":"persistent",
				 "rpc":{"protocol":[1],"command":{"%s":%s}}}
				""".formatted(ToolRegistry.currentOs(),fakeCommand()));
		var entry = new ToolRegistry().discover(temp).stream()
				.filter(e -> e.id().equals("bmsdripper")).findFirst().orElseThrow();
		try (var service = new SongDownloadService(new DownloaderManifest(entry.tool()),
				() -> new String[] { bmsRoot.toString() }, "test")) {
			service.start();
			service.submit(request("notfound", null));
			check(awaitFailed(service).error().code == DownloaderException.NOT_FOUND, "tool.json RPC errors");
		}
	}

	private static void downloadFlow() throws Exception {
		Path root = Files.createDirectories(temp.resolve("flow/tools"));
		writeManifest(root.resolve("fake"), "[1]", fakeCommand());
		SongDownloadService service = new SongDownloadService(DownloaderManifest.find(root, "fake").orElseThrow(),
				() -> new String[] { bmsRoot.toString() }, "test");
		try {
			service.start();

			// 成功: 楽曲ルート配下でハッシュが一致する譜面
			Path chart = chart(bmsRoot.resolve("[artist]song"), "chart.bms");
			DownloadRequest ok = new DownloadRequest(null, md5(chart), "ok", null, null, json(chart), null, null, null, null);
			check(service.submit(ok) == SongDownloadService.SubmitResult.QUEUED, "request is queued");
			SongDownloadService.Event done = awaitEvent(service, e -> !(e instanceof SongDownloadService.Notice), 15_000);
			check(done instanceof SongDownloadService.Completed c
					&& c.folders().equals(List.of(bmsRoot.resolve("[artist]song").toString())),
					"completed download registers the chart folder: " + done);

			// 要求によらない配置の通知: 楽曲ルート内の譜面のフォルダだけを登録する
			Path added = chart(bmsRoot.resolve("added by gui"), "g.bms");
			Path addedOutside = chart(temp.resolve("outside-added"), "h.bms");
			service.submit(new DownloadRequest(null, md5(added), "added", null, null, json(added), json(addedOutside), null, null, null));
			SongDownloadService.Event notified = awaitEvent(service, e -> e instanceof SongDownloadService.LibraryAdded, 15_000);
			check(notified instanceof SongDownloadService.LibraryAdded a && a.folders().equals(List.of(bmsRoot.resolve("added by gui").toString())),
					"library/added registers only folders inside the BMS root: " + notified);
			check(awaitFailed(service).error().code == DownloaderException.NOT_FOUND, "the request itself still gets its answer");
			check(service.drainEvents().stream().noneMatch(e -> e instanceof SongDownloadService.LibraryAdded),
					"a library/added without a files array is ignored");

			// 重複: 同じ譜面が応答待ちなら重ねて送らない
			Path hangChart = chart(bmsRoot.resolve("hang"), "a.bme");
			DownloadRequest hang = new DownloadRequest(null, md5(hangChart), "hang", null, null, json(hangChart), null, null, null, null);
			check(service.submit(hang) == SongDownloadService.SubmitResult.QUEUED, "hang request queued");
			check(service.submit(hang) == SongDownloadService.SubmitResult.ALREADY_QUEUED, "duplicate request is not sent");
			check(service.getStatusText() != null, "status is shown while a request is pending");

			// 失敗: ダウンローダーのエラーと fallbackUrl
			DownloadRequest notFound = request("notfound", null);
			service.submit(notFound);
			SongDownloadService.Failed failed = awaitFailed(service);
			check(failed.error().code == DownloaderException.NOT_FOUND, "downloader error code is kept");
			SongData song = new SongData();
			song.setMd5(notFound.md5);
			check("https://example.com/song".equals(service.getFallbackUrl(song)), "fallback URL is remembered");

			// 拒否: ハッシュ不一致
			Path other = chart(bmsRoot.resolve("mismatch"), "b.bms");
			service.submit(new DownloadRequest(null, md5(chart), "ok", null, null, json(other), null, null, null, null));
			check(awaitFailed(service).error().code == DownloaderException.HOST_REJECTED, "hash mismatch is rejected");

			// SHA256 takes precedence when both hashes were supplied.
			service.submit(new DownloadRequest("0".repeat(64), md5(chart), "ok", null, null, json(chart), null, null, null, null));
			check(awaitFailed(service).error().code == DownloaderException.HOST_REJECTED,
					"a matching md5 must not override a mismatched SHA256");

			String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(chart)));
			service.submit(new DownloadRequest(sha256, md5(chart), "ok", null, null, json(chart), null, null, null, null));
			check(awaitEvent(service, e -> !(e instanceof SongDownloadService.Notice), 5000) instanceof SongDownloadService.Completed,
					"a matching SHA256 is accepted when both hashes are present");

			// 拒否: 楽曲ルートの外
			Path outside = chart(temp.resolve("outside"), "c.bms");
			service.submit(new DownloadRequest(null, md5(outside), "ok", null, null, json(outside), null, null, null, null));
			check(awaitFailed(service).error().code == DownloaderException.HOST_REJECTED, "file outside the BMS root is rejected");

			// 拒否: シンボリックリンク（作成できる環境のみ）
			Path link = bmsRoot.resolve("link.bms");
			boolean linked;
			try {
				Files.createSymbolicLink(link, outside);
				linked = true;
			} catch (Exception e) {
				linked = false;
			}
			if (linked) {
				service.submit(new DownloadRequest(null, md5(outside), "ok", null, null, json(link), null, null, null, null));
				check(awaitFailed(service).error().code == DownloaderException.HOST_REJECTED, "symbolic link is rejected");
			}

			// 取り消し
			Path slowChart = chart(bmsRoot.resolve("slow"), "d.bms");
			DownloadRequest slow = new DownloadRequest(null, md5(slowChart), "slow", null, null, json(slowChart), null, null, null, null);
			service.submit(slow);
			Thread.sleep(300);
			SongData slowSong = new SongData();
			slowSong.setMd5(slow.md5);
			service.cancel(slowSong);
			check(awaitFailed(service).error().code == DownloaderException.CANCELLED, "cancel reaches the downloader");

			// 異常終了: 応答待ちは失敗し、再起動後は処理を続ける
			service.submit(request("crash", null));
			List<SongDownloadService.Failed> crashed = new ArrayList<>();
			crashed.add(awaitFailed(service));
			crashed.add(awaitFailed(service));
			check(crashed.stream().allMatch(f -> f.error().code == DownloaderException.HOST_CRASHED),
					"pending requests fail when the downloader exits (crash and hang)");
			Path afterCrash = chart(bmsRoot.resolve("after-crash"), "e.bms");
			service.submit(new DownloadRequest(null, md5(afterCrash), "ok", null, null, json(afterCrash), null, null, null, null));
			check(awaitEvent(service, e -> !(e instanceof SongDownloadService.Notice), 15_000) instanceof SongDownloadService.Completed,
					"downloader restarts after a crash");

			// プロトコル違反
			service.submit(request("garbage", null));
			check(awaitFailed(service).error().code == DownloaderException.HOST_CRASHED, "invalid JSON is a protocol violation");
			Path afterGarbage = chart(bmsRoot.resolve("after-garbage"), "f.bmson");
			service.submit(new DownloadRequest(null, md5(afterGarbage), "ok", null, null, json(afterGarbage), null, null, null, null));
			check(awaitEvent(service, e -> !(e instanceof SongDownloadService.Notice), 20_000) instanceof SongDownloadService.Completed,
					"downloader restarts after a protocol violation");
		} finally {
			long start = System.currentTimeMillis();
			service.close();
			check(System.currentTimeMillis() - start < 10_000, "close finishes promptly");
		}
	}

	private static DownloadRequest request(String behavior, String path) {
		String md5 = String.format("%032x", ++counter);
		return new DownloadRequest(null, md5, behavior, null, null, path, null, null, null, null);
	}

	private static Path chart(Path dir, String name) throws Exception {
		Files.createDirectories(dir);
		Path file = dir.resolve(name);
		Files.writeString(file, "#TITLE chart " + (++counter) + "\n", StandardCharsets.UTF_8);
		return file;
	}

	private static String md5(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(Files.readAllBytes(file)));
	}

	/** hints.url で渡すパス（偽のダウンローダーは JSON 文字列のまま返す） */
	private static String json(Path file) {
		return file.toAbsolutePath().toString();
	}

	private static String fakeCommand(String... args) throws Exception {
		String javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		String classes = Path.of(FakeDownloader.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
		List<String> command = new ArrayList<>(List.of(javaExecutable, "-cp", classes, FakeDownloader.class.getName()));
		command.addAll(List.of(args));
		return command.stream().map(SongDownloadServiceTest::quote)
				.collect(java.util.stream.Collectors.joining(",", "[", "]"));
	}

	private static void writeManifest(Path dir, String protocol, String command) throws Exception {
		writeManifest(dir, protocol, command, null);
	}

	/** {@code gui} は JSON の値をそのまま書く（null なら省略） */
	private static void writeManifest(Path dir, String protocol, String command, String gui) throws Exception {
		Files.createDirectories(dir);
		Files.writeString(dir.resolve(DownloaderManifest.FILE_NAME), "{\"manifestVersion\":1,\"name\":\"Test\",\"version\":\"1\","
				+ "\"id\":" + quote(dir.getFileName().toString()) + ",\"lifecycle\":\"persistent\","
				+ "\"capabilities\":{\"song.download\":[1],\"library.notify\":[1]},\"rpc\":{"
				+ "\"protocol\":" + protocol + ",\"command\":{\"windows\":" + command + ",\"macos\":" + command
				+ ",\"linux\":" + command + "}}" + (gui == null ? "" : ",\"gui\":" + gui) + "}");
	}

	private static String quote(String s) {
		return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	private static SongDownloadService.Failed awaitFailed(SongDownloadService service) throws Exception {
		SongDownloadService.Event e = awaitEvent(service, x -> x instanceof SongDownloadService.Failed, 15_000);
		return (SongDownloadService.Failed) e;
	}

	private static final List<SongDownloadService.Event> backlog = new ArrayList<>();

	private static SongDownloadService.Event awaitEvent(SongDownloadService service,
			Predicate<SongDownloadService.Event> filter, long timeoutMillis) throws Exception {
		long deadline = System.currentTimeMillis() + timeoutMillis;
		while (System.currentTimeMillis() < deadline) {
			backlog.addAll(service.drainEvents());
			for (int i = 0; i < backlog.size(); i++) {
				if (filter.test(backlog.get(i))) {
					return backlog.remove(i);
				}
			}
			Thread.sleep(20);
		}
		throw new AssertionError("timed out waiting for an event; backlog=" + backlog);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}

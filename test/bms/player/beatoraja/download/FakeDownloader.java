package bms.player.beatoraja.download;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * テスト用の外部ダウンローダー。JDK だけで書き、本体のクラスや JSON ライブラリに依存しない
 * （本体以外の言語で書かれたダウンローダーと同じ条件にするため）。
 * <p>
 * 振る舞いは {@code hints.title} で切り替え、配置済みとして返すパスは {@code hints.url} で受け取る。
 * </p>
 */
public final class FakeDownloader {

	public static void main(String[] args) throws Exception {
		BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
		PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
		String mode = args.length > 0 ? args[0] : "";
		if (args.length > 1) java.nio.file.Files.writeString(java.nio.file.Path.of(args[1]),
				Long.toString(ProcessHandle.current().pid()));
		String slowId = null;
		String line;
		while ((line = in.readLine()) != null) {
			String method = find(line, "\"method\":\"([^\"]*)\"");
			String id = find(line, "\"id\":(\\d+)");
			if (method == null) {
				continue;
			}
			switch (method) {
			case "initialize" -> {
				if (mode.equals("init-hang")) continue;
				if (mode.equals("init-null")) {
					out.println(result(id, "null"));
					continue;
				}
				if (!line.contains("\"bmsRoots\":[\"") || !line.contains("\"protocolVersion\":1")
						|| !line.contains("\"capabilities\":{\"libraryAdded\":true}")) {
					out.println(error(id, -32602, "bad initialize", null));
				} else {
					out.println(result(id, "{\"maxConcurrent\":4}"));
				}
			}
			case "shutdown" -> {
				out.println(result(id, "{}"));
				return;
			}
			case "$/cancelRequest" -> {
				if (id != null && id.equals(slowId)) {
					out.println(error(slowId, -32800, "cancelled", null));
					slowId = null;
				}
			}
			case "download" -> {
				if (mode.equals("no-read")) Thread.sleep(60_000);
				String title = find(line, "\"title\":\"([^\"]*)\"");
				String path = find(line, "\"url\":\"((?:[^\"\\\\]|\\\\.)*)\"");
				switch (String.valueOf(title)) {
				case "ok" -> {
					System.err.println("downloading " + path);
					out.println("{\"jsonrpc\":\"2.0\",\"method\":\"download/progress\",\"params\":{\"id\":" + id
							+ ",\"receivedBytes\":1048576,\"message\":\"progress\"}}");
					out.println(result(id, "{\"files\":[\"" + path + "\"]}"));
				}
				case "added" -> {
					// 要求とは別に配置した楽曲を知らせる。appendUrl には登録してはいけないパスを渡す
					String other = find(line, "\"appendUrl\":\"((?:[^\"\\\\]|\\\\.)*)\"");
					out.println("{\"jsonrpc\":\"2.0\",\"method\":\"library/added\",\"params\":{\"files\":[\"" + path + "\",\"" + other
							+ "\",\"relative.bms\"]}}");
					out.println("{\"jsonrpc\":\"2.0\",\"method\":\"library/added\",\"params\":{\"files\":\"not an array\"}}");
					out.println(error(id, -32001, "not found", null));
				}
				case "notfound" -> out.println(error(id, -32001, "not found",
						"{\"fallbackUrl\":\"https://example.com/song\"}"));
				case "crash" -> System.exit(3);
				case "garbage" -> out.println("this is not json");
				case "slow" -> slowId = id;
				case "hang" -> {
					// 応答しない
				}
				default -> out.println(error(id, -32004, "unknown behavior", null));
				}
			}
			default -> {
				if (id != null) {
					out.println(error(id, -32601, "Method not found", null));
				}
			}
			}
		}
	}

	private static String result(String id, String result) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"result\":" + result + "}";
	}

	private static String error(String id, int code, String message, String data) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"error\":{\"code\":" + code + ",\"message\":\"" + message + "\""
				+ (data != null ? ",\"data\":" + data : "") + "}}";
	}

	private static String find(String line, String regex) {
		Matcher m = Pattern.compile(regex).matcher(line);
		return m.find() ? m.group(1) : null;
	}
}

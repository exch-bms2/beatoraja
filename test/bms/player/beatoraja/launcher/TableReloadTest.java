package bms.player.beatoraja.launcher;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.sun.net.httpserver.HttpServer;

import bms.player.beatoraja.TableData;
import bms.player.beatoraja.table.TableDataAccessor;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.song.SongData;

/**
 * ランチャーの「難易度表をすべて読み込む」で、取得できなかった表が消えないこと、
 * 同じ URL を二重に登録できないことを確かめる。
 *
 * "Load all tables" must keep a table that cannot be fetched now, and a table URL cannot be registered twice.
 */
public final class TableReloadTest {

	private TableReloadTest() {
	}

	public static void main(String[] args) throws Exception {
		reloadKeepsTablesThatFail();
		duplicateUrlsAreRefused();
		System.out.println("TableReloadTest passed");
	}

	private static void reloadKeepsTablesThatFail() throws Exception {
		Path dir = Files.createTempDirectory("table-reload");
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		serve(server, "/header.json", "{\"name\":\"Online\",\"symbol\":\"o\",\"data_url\":\"data.json\"}");
		serve(server, "/data.json", "[{\"md5\":\"0123456789abcdef0123456789abcdef\",\"level\":\"1\",\"title\":\"fresh\"}]");
		server.start();
		try {
			String online = "http://127.0.0.1:" + server.getAddress().getPort() + "/header.json";
			String offline = "http://127.0.0.1:9/down.json"; // サーバーが止まっている表 / its server is down
			String removed = "http://127.0.0.1:9/removed.json"; // 登録から外した表 / no longer registered
			var accessor = new TableDataAccessor(dir.toString());
			accessor.write(table(online, "Online", "stale"));
			accessor.write(table(offline, "Offline", "kept"));
			accessor.write(table(removed, "Removed", "old"));
			Files.writeString(dir.resolve("default.json"), "{}");

			accessor.reloadAllTableData(new String[] { online, offline });

			var names = java.util.Arrays.stream(accessor.readAll()).map(TableData::getName).sorted().toList();
			check(names.equals(List.of("Offline", "Online")), "Fetched and failed tables stay, the removed one goes: " + names);
			var fresh = java.util.Arrays.stream(accessor.readAll()).filter(t -> t.getName().equals("Online")).findFirst().get();
			check(fresh.getFolder()[0].getSong()[0].getTitle().equals("fresh"), "A fetched table is replaced");
			check(Files.exists(dir.resolve("default.json")), "The user's own table is never touched");
		} finally {
			server.stop(0);
			TestFiles.deleteTree(dir);
		}
	}

	private static void duplicateUrlsAreRefused() {
		var registered = List.of("https://example.com/table.html");
		check(!ResourceConfigurationView.canAddTableURL(registered, "https://example.com/table.html"),
				"A registered URL is not added again");
		check(ResourceConfigurationView.canAddTableURL(registered, "https://example.com/other.html"), "A new URL is added");
		check(!ResourceConfigurationView.canAddTableURL(registered, "example.com/other.html"), "Only http(s) URLs are added");
	}

	private static TableData table(String url, String name, String title) {
		var song = new SongData();
		song.setTitle(title);
		song.setMd5("0123456789abcdef0123456789abcdef");
		var folder = new TableData.TableFolder();
		folder.setName("1");
		folder.setSong(new SongData[] { song });
		var table = new TableData();
		table.setUrl(url);
		table.setName(name);
		table.setFolder(new TableData.TableFolder[] { folder });
		return table;
	}

	private static void serve(HttpServer server, String path, String body) {
		server.createContext(path, exchange -> {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			try (var out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

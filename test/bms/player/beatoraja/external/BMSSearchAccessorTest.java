package bms.player.beatoraja.external;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import bms.player.beatoraja.TableData;
import bms.player.beatoraja.TableDataAccessor;
import bms.player.beatoraja.TestFiles;

/**
 * BMS Search の取得が一部失敗しても、保存済みの一覧が消えないことを確かめる。
 *
 * A partly failed BMS Search update must not replace the saved table with an empty one.
 */
public final class BMSSearchAccessorTest {

	private static final String SEARCH = "[{\"id\":\"1\",\"title\":\"A\"},{\"id\":\"2\",\"title\":\"B\"},{\"id\":\"3\",\"title\":\"C\"}]";

	private BMSSearchAccessorTest() {
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("bmssearch-test");
		try {
			TableData all = new FakeSearch(dir, -1, false).read();
			check(all != null && "BMS Search".equals(all.getName()) && songs(all) == 3, "A full update lists every song");

			TableData partial = new FakeSearch(dir, 2, false).read();
			check(partial != null && "BMS Search".equals(partial.getName()) && songs(partial) == 2,
					"A failed song is left out; the others stay");

			new FakeSearch(dir, -1, false).write(all);
			check(new FakeSearch(dir, 0, true).read() == null, "No table is returned when the search itself fails");
			check(new FakeSearch(dir, 99, false) {
				@Override
				protected InputStream open(String url) throws IOException {
					if (!url.contains("/search")) throw new IOException("HTTP 500");
					return super.open(url);
				}
			}.read() == null, "No table is returned when no song could be fetched");
			TableData[] saved = new TableDataAccessor(dir.toString()).readAll();
			check(saved.length == 1 && songs(saved[0]) == 3, "The saved table survives failed updates");
			System.out.println("BMSSearchAccessorTest passed");
		} finally {
			TestFiles.deleteTree(dir);
		}
	}

	private static int songs(TableData td) {
		return td.getFolder().length == 1 ? td.getFolder()[0].getSong().length : -1;
	}

	/** ネットワークの代わりに決まった応答を返す / Answers with fixed data instead of the network */
	private static class FakeSearch extends BMSSearchAccessor {
		private final int failingSong;
		private final boolean searchFails;
		private int songRequests;

		FakeSearch(Path dir, int failingSong, boolean searchFails) {
			super(dir.toString());
			this.failingSong = failingSong;
			this.searchFails = searchFails;
		}

		@Override
		protected InputStream open(String url) throws IOException {
			final String body;
			if (url.contains("/search")) {
				if (searchFails) throw new IOException("HTTP 503");
				body = SEARCH;
			} else {
				if (++songRequests == failingSong) throw new IOException("HTTP 500");
				body = "[{\"file\":{\"hashMd5\":\"0123456789abcdef0123456789abcde" + songRequests + "\"}}]";
			}
			return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

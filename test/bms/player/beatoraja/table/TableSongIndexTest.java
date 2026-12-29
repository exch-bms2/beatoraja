package bms.player.beatoraja.table;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import bms.player.beatoraja.TableData;
import bms.player.beatoraja.song.SongData;

/** The index must give the same answer as going through every table, and read only changed files. */
public final class TableSongIndexTest {

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("table-song-index");
		try {
			sameAsSearch(dir);
			changes(dir);
			check(new TableSongIndex().find(dir.resolve("missing").toString(), new String[] {"a"}, song("m1", "")) == null,
					"Missing folder");
		} finally {
			try (var paths = Files.walk(dir)) {
				for (Path p : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
			}
		}
		System.out.println("TableSongIndexTest passed");
	}

	private static void sameAsSearch(Path dir) {
		var random = new Random(1);
		var accessor = new TableDataAccessor(dir.toString());
		// Few different hashes, so that many songs are in several tables and folders or match by one hash only
		for (String url : new String[] {"a", "b", "c"}) {
			var folders = new ArrayList<TableData.TableFolder>();
			for (int f = 0; f < 5; f++) {
				var songs = new ArrayList<SongData>();
				for (int i = 0; i < 6; i++) {
					songs.add(song(random.nextInt(4) == 0 ? "" : "m" + random.nextInt(60),
							random.nextInt(4) == 0 ? "" : "s" + random.nextInt(60)));
				}
				folders.add(folder(url + "-level" + f, songs));
			}
			accessor.write(table(url, "table " + url, folders));
		}
		accessor.write(table("unregistered", "unregistered", List.of(folder("x", List.of(song("m-unregistered", ""))))));
		var index = new TableSongIndex();
		String[][] orders = {{"a", "b", "c"}, {"c", "a"}, {"b"}, {"missing", "c", "b"}, {}};
		int found = 0;
		for (int i = 0; i < 4000; i++) {
			var song = song(random.nextInt(5) == 0 ? "" : "m" + random.nextInt(70), random.nextInt(5) == 0 ? "" : "s" + random.nextInt(70));
			String[] urls = orders[i % orders.length];
			var expected = search(accessor.readAll(), urls, song);
			var actual = index.find(dir.toString(), urls, song);
			check(java.util.Objects.equals(expected, actual), "Expected " + expected + " but got " + actual);
			if (actual != null) found++;
		}
		check(found > 1000, "The comparison covers songs that are listed: " + found);
		check(index.find(dir.toString(), orders[0], song("m-unregistered", "")) == null, "Tables that are not registered are ignored");
		check(index.reads() == 4, "Each file is read once: " + index.reads());
	}

	private static void changes(Path dir) throws Exception {
		var accessor = new TableDataAccessor(dir.toString());
		var index = new TableSongIndex();
		String[] urls = {"a", "new"};
		var song = song("m-new", "");
		index.prepare(dir.toString());
		check(index.find(dir.toString(), urls, song) == null, "Not listed yet");
		int reads = index.reads();
		check(reads == 4, "A lookup shares the reads of prepare: " + reads);

		accessor.write(table("new", "new table", List.of(folder("1", List.of(song)))));
		check(new TableSongIndex.Entry("new table", "1").equals(index.find(dir.toString(), urls, song)), "Added table");
		check(index.reads() == reads + 1, "Only the added file is read");

		accessor.write(table("new", "new table", List.of(folder("2", List.of(song)))));
		for (Path p : files(dir)) if (TableData.read(p).getUrl().equals("new")) Files.setLastModifiedTime(p, FileTime.fromMillis(1));
		check(new TableSongIndex.Entry("new table", "2").equals(index.find(dir.toString(), urls, song)), "Changed table");
		check(index.reads() == reads + 2, "Only the changed file is read");

		for (Path p : files(dir)) if (TableData.read(p).getUrl().equals("new")) Files.delete(p);
		check(index.find(dir.toString(), urls, song) == null, "Deleted table");

		Files.writeString(dir.resolve("broken.bmt"), "broken");
		index.find(dir.toString(), urls, song);
		reads = index.reads();
		index.find(dir.toString(), urls, song);
		check(index.reads() == reads, "A broken file is not read again");
	}

	private static List<Path> files(Path dir) throws Exception {
		try (var paths = Files.list(dir)) { return paths.toList(); }
	}

	/** What PlayerResource did before the index */
	private static TableSongIndex.Entry search(TableData[] tables, String[] urls, SongData song) {
		for (String url : urls) {
			for (TableData td : tables) {
				if (!td.getUrl().equals(url)) continue;
				for (var folder : td.getFolder()) {
					for (SongData ts : folder.getSong()) {
						if ((ts.getMd5().length() != 0 && song.getMd5().length() != 0 && ts.getMd5().equals(song.getMd5()))
								|| (ts.getSha256().length() != 0 && ts.getSha256().equals(song.getSha256()))) {
							return new TableSongIndex.Entry(td.getName(), folder.getName());
						}
					}
				}
			}
		}
		return null;
	}

	private static TableData table(String url, String name, List<TableData.TableFolder> folders) {
		var table = new TableData();
		table.setUrl(url);
		table.setName(name);
		table.setFolder(folders.toArray(TableData.TableFolder[]::new));
		return table;
	}

	private static TableData.TableFolder folder(String name, List<SongData> songs) {
		var folder = new TableData.TableFolder();
		folder.setName(name);
		folder.setSong(songs.toArray(SongData[]::new));
		return folder;
	}

	private static SongData song(String md5, String sha256) {
		var song = new SongData();
		song.setTitle("title");
		song.setMd5(md5);
		song.setSha256(sha256);
		return song;
	}

	private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

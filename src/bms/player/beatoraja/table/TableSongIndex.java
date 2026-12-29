package bms.player.beatoraja.table;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import bms.player.beatoraja.TableData;
import bms.player.beatoraja.song.SongData;

/**
 * 楽曲が載っている難易度表とレベルを引く索引。曲を始めるたびに全ての表を読み直さないためのもの。
 * 表のファイルは変更されたものだけ読み直す。
 *
 * Finds the difficulty table and level of a song without reading every saved table each time a song starts. Only
 * table files that changed since the last lookup are read again.
 */
public final class TableSongIndex {

	public record Entry(String table, String level) {
	}

	/** Position in the table, so that the first song that matches either hash wins */
	private record Position(int order, String level) {
	}

	private record Stamp(long size, FileTime modified) {
		/** The first call of a record's generated equals takes about 20 ms, which would delay the first song */
		boolean same(Stamp other) {
			return size == other.size && modified.equals(other.modified);
		}
	}

	private static final class Table {
		final Stamp stamp;
		/** null if the file is not a valid table */
		String url;
		String name;
		final Map<String, Position> md5 = new HashMap<>();
		final Map<String, Position> sha256 = new HashMap<>();

		Table(Stamp stamp, TableData data) {
			this.stamp = stamp;
			if (data == null) return;
			url = data.getUrl();
			name = data.getName();
			int order = 0;
			for (TableData.TableFolder folder : data.getFolder()) {
				for (SongData song : folder.getSong()) {
					Position position = new Position(order++, folder.getName());
					if (song.getMd5().length() != 0) md5.putIfAbsent(song.getMd5(), position);
					if (song.getSha256().length() != 0) sha256.putIfAbsent(song.getSha256(), position);
				}
			}
		}

		Position find(SongData song) {
			Position a = md5.get(song.getMd5());
			Position b = sha256.get(song.getSha256());
			return a == null || b != null && b.order < a.order ? b : a;
		}
	}

	private String directory;
	/** Tables by file, in the order of the directory listing */
	private Map<Path, Table> tables = Map.of();
	private int reads;

	/**
	 * Returns where the song is listed first, going through the tables in the order of the given URLs, or null if it is
	 * in none of them.
	 */
	public synchronized Entry find(String tabledir, String[] urls, SongData song) {
		refresh(tabledir);
		for (String url : urls) {
			for (Table table : tables.values()) {
				if (table.url == null || !table.url.equals(url)) continue;
				Position position = table.find(song);
				if (position != null) return new Entry(table.name, position.level);
			}
		}
		return null;
	}

	/** Reads the tables on another thread. A lookup in the meantime waits for it. */
	public void prepare(String tabledir) {
		Thread thread = new Thread(() -> refresh(tabledir), "table-song-index");
		thread.setDaemon(true);
		thread.start();
	}

	private synchronized void refresh(String tabledir) {
		if (!tabledir.equals(directory)) tables = Map.of();
		directory = tabledir;
		List<Path> files;
		try (Stream<Path> paths = Files.list(Paths.get(tabledir))) {
			files = paths.toList();
		} catch (IOException e) {
			e.printStackTrace();
			tables = Map.of();
			return;
		}
		Map<Path, Table> current = new LinkedHashMap<>();
		for (Path file : files) {
			Stamp stamp;
			try {
				var attributes = Files.readAttributes(file, BasicFileAttributes.class);
				stamp = new Stamp(attributes.size(), attributes.lastModifiedTime());
			} catch (IOException e) {
				continue; // Deleted since it was listed
			}
			Table known = tables.get(file);
			if (known == null || !known.stamp.same(stamp)) {
				reads++;
				known = new Table(stamp, TableData.read(file));
			}
			current.put(file, known);
		}
		tables = current;
	}

	/** Number of files read so far, for tests */
	synchronized int reads() {
		return reads;
	}
}

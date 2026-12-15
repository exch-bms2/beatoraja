package bms.player.beatoraja;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.handlers.ColumnListHandler;
import org.sqlite.SQLiteDataSource;

import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongInformationAccessor;

/**
 * Bulk lookups must work for lists whose hashes do not fit in one SQL statement. SQLite rejects statements over
 * 1,000,000 bytes (about 14,900 SHA-256 values), which used to leave the whole list without scores or information.
 */
public final class BulkHashLookupTest {

	/** Half are undefined-LN charts, so the two score passes (requested LN mode, mode 0) each exceed the limit. */
	private static final int CHARTS = 31_000;

	private BulkHashLookupTest() {
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("bulk-hash-lookup");
		List<String> failures = new ArrayList<>();
		try {
			run(failures, "scores", () -> scoreLookup(dir.resolve("score.db")));
			run(failures, "information", () -> informationLookup(dir.resolve("songinfo.db")));
			run(failures, "statements", () -> statementCount(dir.resolve("empty.db")));
			run(failures, "songs", () -> songLookup(dir.resolve("songdata.db")));
		} finally {
			try (var files = Files.walk(dir)) {
				for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
					Files.deleteIfExists(file);
				}
			}
		}
		check(failures.isEmpty(), String.join("; ", failures));
		System.out.println("BulkHashLookupTest passed");
	}

	private static void scoreLookup(Path db) throws Exception {
		ScoreDatabaseAccessor scores = new ScoreDatabaseAccessor(db.toString());
		scores.createTable();
		List<ScoreData> saved = new ArrayList<>();
		for (int i = 0; i < CHARTS; i++) {
			if (hasRecord(i)) {
				saved.add(score(i, 0));
				saved.add(score(i, 2));
			}
		}
		scores.setScoreData(saved.toArray(ScoreData[]::new));

		// The first chart comes again at the end, far from its first position.
		SongData[] songs = Arrays.copyOf(songs(), CHARTS + 1);
		songs[CHARTS] = song(0);
		List<SongData> order = new ArrayList<>();
		List<ScoreData> found = new ArrayList<>();
		scores.getScoreDatas((song, score) -> {
			order.add(song);
			found.add(score);
		}, songs, 2);

		// Undefined-LN charts are reported first, then the others, each group in list order.
		List<SongData> expected = new ArrayList<>();
		Arrays.stream(songs).filter(SongData::hasUndefinedLongNote).forEach(expected::add);
		Arrays.stream(songs).filter(song -> !song.hasUndefinedLongNote()).forEach(expected::add);
		check(order.size() == expected.size(), "collected " + order.size() + " of " + expected.size() + " charts");
		for (int i = 0; i < expected.size(); i++) {
			SongData song = order.get(i);
			check(song == expected.get(i), "order differs at " + i);
			ScoreData score = found.get(i);
			int index = Integer.parseInt(song.getTitle());
			if (hasRecord(index)) {
				check(score != null && score.getSha256().equals(song.getSha256()), "score of chart " + index);
				check(score.getMode() == (song.hasUndefinedLongNote() ? 2 : 0), "score mode of chart " + index);
				check(score.getEpg() == index, "score content of chart " + index);
			} else {
				check(score == null, "chart " + index + " has no score");
			}
		}
	}

	private static void informationLookup(Path db) throws Exception {
		SongInformationAccessor information = new SongInformationAccessor(db.toString());
		try (Connection con = DriverManager.getConnection("jdbc:sqlite:" + db)) {
			con.setAutoCommit(false);
			try (PreparedStatement insert = con.prepareStatement("INSERT INTO information"
					+ " (sha256, n, ln, s, ls, total, density, peakdensity, enddensity, mainbpm, distribution, speedchange, lanenotes)"
					+ " VALUES (?, ?, 0, 0, 0, 200, 1, 2, 1, 150, '', '', '')")) {
				for (int i = 0; i < CHARTS; i++) {
					if (hasRecord(i)) {
						insert.setString(1, sha256(i));
						insert.setInt(2, i);
						insert.addBatch();
					}
				}
				insert.executeBatch();
			}
			con.commit();
		}

		SongData[] songs = Arrays.copyOf(songs(), CHARTS + 2);
		songs[CHARTS] = song(0);
		songs[CHARTS + 1] = new SongData();
		information.getInformation(songs);
		for (int i = 0; i <= CHARTS; i++) {
			int index = i % CHARTS;
			var info = songs[i].getInformation();
			if (hasRecord(index)) {
				check(info != null && info.getSha256().equals(songs[i].getSha256()) && info.getN() == index,
						"information of chart " + index);
			} else {
				check(info == null, "chart " + index + " has no information");
			}
		}
		check(songs[CHARTS + 1].getInformation() == null, "a chart without a hash has no information");
	}

	private static void songLookup(Path db) throws Exception {
		SQLiteSongDatabaseAccessor database = new SQLiteSongDatabaseAccessor(db.toString(), new String[0]);
		SongData withoutMd5 = song(CHARTS);
		withoutMd5.setMd5("");
		database.setSongDatas(songs());
		database.setSongDatas(new SongData[] { withoutMd5 });
		check(database.getSongDatas(new String[] { sha256(5) }).length == 1, "a SHA-256 does not match a song without MD5");
		check(database.getSongDatas(new String[0]).length == 0, "no hashes find no songs");

		// SHA-256 for most charts, MD5 for some, and one chart asked for by both hashes far apart.
		String[] hashes = new String[CHARTS + 1];
		for (int i = 0; i < CHARTS; i++) {
			hashes[i] = i % 10 == 1 ? md5(i) : sha256(i);
		}
		hashes[CHARTS] = md5(0);
		SongData[] found = database.getSongDatas(hashes);
		check(found.length == CHARTS, "found " + found.length + " of " + CHARTS + " songs");
		for (int i = 0; i < CHARTS; i++) {
			// The result is in descending position of the hash.
			check(found[i].getSha256().equals(sha256(CHARTS - 1 - i)), "song order differs at " + i);
		}
	}

	/** Lists that fit in one statement still use one query. */
	private static void statementCount(Path db) throws Exception {
		SQLiteDataSource source = new SQLiteDataSource();
		source.setUrl("jdbc:sqlite:" + db);
		int max = SQLiteDatabaseAccessor.MAX_HASHES_PER_QUERY;
		for (int[] sizeAndQueries : new int[][] { { 0, 0 }, { 1, 1 }, { max, 1 }, { max + 1, 2 }, { max * 2, 2 } }) {
			List<String> hashes = IntStream.range(0, sizeAndQueries[0]).mapToObj(BulkHashLookupTest::sha256).toList();
			List<String> asked = new ArrayList<>();
			List<Object> rows = SQLiteDatabaseAccessor.queryByHashes(new QueryRunner(source), hashes, group -> {
				asked.addAll(group);
				return "SELECT " + group.size();
			}, new ColumnListHandler<>());
			check(rows.size() == sizeAndQueries[1], sizeAndQueries[0] + " hashes took " + rows.size() + " queries");
			check(asked.equals(hashes), sizeAndQueries[0] + " hashes are each asked for once, in order");
		}
	}

	private static boolean hasRecord(int index) {
		return index % 3 != 2;
	}

	private static SongData[] songs() {
		SongData[] songs = new SongData[CHARTS];
		Arrays.setAll(songs, BulkHashLookupTest::song);
		return songs;
	}

	private static SongData song(int index) {
		SongData song = new SongData();
		song.setTitle(String.valueOf(index));
		song.setSha256(sha256(index));
		song.setMd5(md5(index));
		song.setPath("bulk/" + index + ".bms");
		song.setFeature(index % 2 == 0 ? SongData.FEATURE_UNDEFINEDLN : 0);
		return song;
	}

	private static ScoreData score(int index, int mode) {
		ScoreData score = new ScoreData();
		score.setSha256(sha256(index));
		score.setMode(mode);
		score.setNotes(CHARTS);
		score.setEpg(index);
		return score;
	}

	private static String sha256(int index) {
		return String.format("%064x", index + 1);
	}

	private static String md5(int index) {
		return String.format("%032x", index + 1);
	}

	private interface Check {
		void run() throws Exception;
	}

	/** Runs every lookup even if an earlier one fails, so one run shows all broken lookups. */
	private static void run(List<String> failures, String name, Check check) throws Exception {
		long start = System.nanoTime();
		try {
			check.run();
			System.out.println(name + ": ok, " + (System.nanoTime() - start) / 1_000_000 + " ms");
		} catch (AssertionError e) {
			failures.add(name + ": " + e.getMessage());
		}
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

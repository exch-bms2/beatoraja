package bms.player.beatoraja.song;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.TestFiles;

/**
 * Hash lookups keep their results while avoiding quadratic work: the hash-position sort matches the previous
 * comparator exactly, non-hex strings never reach SQL, and score lookups still report the first match per song.
 */
public final class HashLookupTest {

	private HashLookupTest() {
	}

	public static void main(String[] args) throws Exception {
		hexValidation();
		sortMatchesPreviousComparator();
		scoreLookup();
		System.out.println("HashLookupTest passed");
	}

	private static void hexValidation() {
		check(SQLiteSongDatabaseAccessor.isHexHash("0123456789abcdefABCDEF"), "hex digits");
		check(SQLiteSongDatabaseAccessor.isHexHash("a".repeat(64)), "64 hex digits (SHA-256)");
		check(!SQLiteSongDatabaseAccessor.isHexHash("a".repeat(65)), "longer than SHA-256");
		check(!SQLiteSongDatabaseAccessor.isHexHash(""), "empty");
		check(!SQLiteSongDatabaseAccessor.isHexHash(null), "null");
		check(!SQLiteSongDatabaseAccessor.isHexHash("abc') OR 1=1 --"), "SQL text");
		check(!SQLiteSongDatabaseAccessor.isHexHash("g0"), "non-hex letter");
	}

	/** The previous comparator, kept verbatim as the reference. */
	private static List<SongData> previousSort(List<SongData> m, String[] hashes) {
		return m.stream().sorted((a, b) -> {
			int aIndexSha256 = -1, aIndexMd5 = -1, bIndexSha256 = -1, bIndexMd5 = -1;
			for (int i = 0; i < hashes.length; i++) {
				if (hashes[i].equals(a.getSha256())) aIndexSha256 = i;
				if (hashes[i].equals(a.getMd5())) aIndexMd5 = i;
				if (hashes[i].equals(b.getSha256())) bIndexSha256 = i;
				if (hashes[i].equals(b.getMd5())) bIndexMd5 = i;
			}
			int aIndex = Math.min((aIndexSha256 == -1 ? Integer.MAX_VALUE : aIndexSha256), (aIndexMd5 == -1 ? Integer.MAX_VALUE : aIndexMd5));
			int bIndex = Math.min((bIndexSha256 == -1 ? Integer.MAX_VALUE : bIndexSha256), (bIndexMd5 == -1 ? Integer.MAX_VALUE : bIndexMd5));
			return bIndex - aIndex;
		}).collect(Collectors.toList());
	}

	private static void sortMatchesPreviousComparator() {
		Random random = new Random(42);
		for (int round = 0; round < 200; round++) {
			int count = 1 + random.nextInt(60);
			List<SongData> songs = new ArrayList<>();
			List<String> pool = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				SongData song = new SongData();
				String sha = "s" + random.nextInt(count);
				String md5 = random.nextInt(4) == 0 ? "" : "m" + random.nextInt(count);
				song.setSha256(sha);
				song.setMd5(md5);
				songs.add(song);
				pool.add(sha);
				if (!md5.isEmpty()) pool.add(md5);
			}
			String[] hashes = new String[random.nextInt(count * 2 + 1)];
			for (int i = 0; i < hashes.length; i++) {
				hashes[i] = random.nextInt(5) == 0 ? "missing" + i : pool.get(random.nextInt(pool.size()));
			}
			List<SongData> expected = previousSort(songs, hashes);
			List<SongData> actual = SQLiteSongDatabaseAccessor.sortByHashPosition(songs, hashes);
			check(expected.size() == actual.size(), "same size");
			for (int i = 0; i < expected.size(); i++) {
				check(expected.get(i) == actual.get(i), "round " + round + ": order differs at " + i);
			}
		}
	}

	private static void scoreLookup() throws Exception {
		Path dir = Files.createTempDirectory("hash-lookup");
		try {
			scoreLookup(dir);
		} finally {
			TestFiles.deleteTree(dir);
		}
	}

	/** Apart from the cleanup, which needs the databases to be unreferenced. */
	private static void scoreLookup(Path dir) throws Exception {
		ScoreDatabaseAccessor scores = new ScoreDatabaseAccessor(dir.resolve("score.db").toString());
		scores.createTable();
		String withScore = "a".repeat(64), withoutScore = "b".repeat(64), lnSong = "c".repeat(64);
		scores.setScoreData(new ScoreData[] { score(withScore, 0, 3), score(lnSong, 2, 5), score(lnSong, 0, 1) });

		SongData plain = song(withScore, 0), missing = song(withoutScore, 0), ln = song(lnSong, SongData.FEATURE_UNDEFINEDLN);
		SongData invalid = song("x') OR 1=1 --", 0);
		Map<SongData, ScoreData> collected = new HashMap<>();
		List<SongData> order = new ArrayList<>();
		scores.getScoreDatas((song, score) -> { order.add(song); collected.put(song, score); },
				new SongData[] { plain, missing, ln, invalid }, 2);
		check(order.size() == 4, "every song is reported once: " + order.size());
		check(collected.get(plain) != null && collected.get(plain).getClear() == 3, "plain song gets its mode 0 score");
		check(collected.get(missing) == null, "song without a score gets null");
		check(collected.get(ln) != null && collected.get(ln).getClear() == 5, "undefined-LN song uses the requested LN mode");
		check(collected.containsKey(invalid) && collected.get(invalid) == null, "non-hex hash is reported as no score");

		check(scores.getScoreData(withScore, 0).getClear() == 3, "single lookup by bound parameter");
		check(scores.getScoreData("x' OR '1'='1", 0) == null, "quotes in the hash do not change the query");
	}

	private static ScoreData score(String sha256, int mode, int clear) {
		ScoreData score = new ScoreData();
		score.setSha256(sha256);
		score.setMode(mode);
		score.setClear(clear);
		score.setNotes(100);
		return score;
	}

	private static SongData song(String sha256, int feature) {
		SongData song = new SongData();
		song.setSha256(sha256);
		song.setFeature(feature);
		return song;
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

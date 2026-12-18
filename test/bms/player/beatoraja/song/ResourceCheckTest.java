package bms.player.beatoraja.song;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.sql.DriverManager;
import java.util.List;
import java.util.Set;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.song.ResourceCheck.Missing;
import bms.player.beatoraja.song.ResourceCheck.Type;
import bms.player.beatoraja.TestFiles;

/** Missing-resource detection: resolution rules, counting, storage and rechecks. */
public final class ResourceCheckTest {
	private ResourceCheckTest() {
	}

	private static final String CHART = """
			#PLAYER 1
			#TITLE Resource
			#ARTIST Test
			#BPM 120
			#PLAYLEVEL 1
			#TOTAL 100
			#STAGEFILE stage.png
			#WAV01 a.wav
			#WAV02 wav/b.wav
			#WAV03 unused.wav
			#WAV04 Case.wav
			#BMP01 bga.bmp
			#BMP02 movie.mpg
			#00111:01020202
			#00101:04
			#00104:0102
			""";

	public static void main(String[] args) throws Exception {
		verifyResolver();
		verifyJson();
		Path root = Files.createTempDirectory("beatoraja-resource-check-");
		try {
			verifyChecker(Files.createDirectory(root.resolve("checker")));
			verifyDatabase(Files.createDirectory(root.resolve("db")));
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("ResourceCheckTest passed");
	}

	private static void verifyResolver() throws Exception {
		check(ResourceResolver.soundCandidates("se/kick.WAV")
				.equals(List.of("se/kick.WAV", "se/kick.flac", "se/kick.ogg", "se/kick.mp3")), "sound candidates");
		check(ResourceResolver.soundCandidates("dir.v2/kick").get(1).equals("dir.v2/kick.wav"),
				"extension-less name in dotted folder");

		check("a.ogg".equals(ResourceResolver.resolveSound("a.wav", set("a.ogg", "a.mp3"))), "ogg before mp3");
		check(ResourceResolver.resolveSound("a.wav", set("b.wav")) == null, "missing sound");

		check("a.png".equals(ResourceResolver.resolveBga("a.bmp", set("a.png"))), "picture fallback");
		check("a.mp4".equals(ResourceResolver.resolveBga("a.mpg", set("a.mp4"))), "movie fallback");
		check("a.mpg".equals(ResourceResolver.resolveBga("a.mpg", set("a.mpg", "a.png"))), "movie before picture");
		check("a.xyz".equals(ResourceResolver.resolveBga("a.xyz", set("a.xyz"))), "unknown extension loads as is");
		check("a.png".equals(ResourceResolver.resolveBga("a", set("a", "a.png"))), "no extension retries kinds");
		check(ResourceResolver.resolveBga("a", set("a")) == null, "bare name without extension does not load");
		check(ResourceResolver.resolveBga("a.bmp", set("b.bmp")) == null, "missing bga");
		check("umi1.PNG".equals(ResourceResolver.resolveBga("umi1.PNG", set("umi1.PNG"))),
				"uppercase picture extension loads when exact file exists");
		check("bga.MP4".equals(ResourceResolver.resolveBga("bga.MP4", set("bga.MP4"))),
				"uppercase movie extension loads when exact file exists");
		check("a.jpg".equals(ResourceResolver.resolveBga("a.PNG", set("a.PNG", "a.jpg"))),
				"picture priority still prefers higher-priority lowercase extension when present");
		check("dir.v2/bga.png".equals(ResourceResolver.resolveBga("dir.v2/bga", set("dir.v2/bga.png"))),
				"extension-less bga name in dotted folder");
	}

	private static void verifyJson() {
		ResourceCheck check = new ResourceCheck(10, 3, 2, 1, List.of(
				new Missing(Type.WAV, 2, "se\\\"quote\".wav", 3, false),
				new Missing(Type.BMP, 1, "日本語.bmp", 0, true)));
		List<Missing> parsed = ResourceCheck.parseMissing(check.toJson());
		check(parsed.equals(check.getMissing()), "json round trip: " + check.toJson());
		check(ResourceCheck.parseMissing("{broken").isEmpty(), "broken json");
		check(check.getSoundRatePermille() == 700 && check.getBgaRatePermille() == 500, "rates");
		check(new ResourceCheck(10000, 1, 0, 0, List.of(new Missing(Type.WAV, 1, "x", 1, false)))
				.getSoundRatePermille() == 999, "one missing event never shows 100%");
		final int content = check.applyContent(SongData.CONTENT_BGA);
		check(content == (SongData.CONTENT_BGA | SongData.CONTENT_RESOURCE_CHECKED | SongData.CONTENT_MISSING_SOUND
				| SongData.CONTENT_MISSING_BGA), "content bits");
	}

	private static void verifyChecker(Path dir) throws Exception {
		Path chart = writeSong(dir);
		BMSModel model = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(chart);
		ResourceCheck check = ResourceChecker.check(model, new FolderLookup(dir));
		// Lane notes 01,02,02,02 + BG 04 = 5 events; #WAV02 (3 events) is missing.
		check(check.getSoundEvents() == 5, "sound events: " + check.getSoundEvents());
		// Where letter case matters, Case.wav (1 event) is missing too: only case.wav exists.
		final boolean caseInsensitive = Files.exists(dir.resolve("CASE.WAV"));
		final int caseEvents = caseInsensitive ? 0 : 1;
		check(check.getSoundMissingEvents() == 3 + caseEvents, "missing events: " + check.getSoundMissingEvents());
		check(check.getBgaRefs() == 2 && check.getBgaMissing() == 1, "bga counts");
		check(check.getMissing().stream().noneMatch(m -> m.name().equals("unused.wav")), "unused definitions ignored");
		check(check.getMissing().stream().anyMatch(m -> m.type() == Type.STAGEFILE), "stagefile reported");
		check(check.hasMissingSound() && check.hasMissingBga() && check.hasMissingImage(), "flags");

		Missing caseEntry = check.getMissing().stream().filter(m -> m.name().equals("Case.wav")).findFirst()
				.orElse(null);
		check(caseInsensitive ? caseEntry == null : caseEntry != null && caseEntry.caseOnly(),
				"letter case follows the file system");

		// The folder listing and the loaders' per-file lookup must agree.
		ResourceCheck viaResource = ResourceChecker.check(model,
				ResourceResolver.Lookup.of(SongResources.fromPath(chart).parent()));
		check(viaResource.getSoundMissingEvents() == check.getSoundMissingEvents()
				&& viaResource.getBgaMissing() == check.getBgaMissing()
				&& viaResource.getMissing().size() == check.getMissing().size(), "folder lookup matches resources");

		Files.createDirectory(dir.resolve("wav"));
		Files.writeString(dir.resolve("wav/b.flac"), "x");
		ResourceCheck rechecked = check.recheck(new FolderLookup(dir));
		check(rechecked.hasMissingSound() != caseInsensitive, "recheck clears added sound");
		check(rechecked.getSoundMissingEvents() == caseEvents, "recheck missing events");
		check(rechecked.hasMissingBga(), "recheck keeps missing bga");

		// #RANDOM charts count every definition.
		Path randomChart = dir.resolve("random.bms");
		Files.writeString(randomChart, "#PLAYER 1\n#BPM 120\n#WAV01 a.wav\n#WAV05 only-in-branch.wav\n"
				+ "#RANDOM 2\n#IF 1\n#00111:01\n#ENDIF\n#IF 2\n#00111:05\n#ENDIF\n#ENDRANDOM\n", StandardCharsets.UTF_8);
		for (int i = 0; i < 4; i++) {
			BMSModel randomModel = new BMSDecoder(BMSModel.LNTYPE_LONGNOTE).decode(randomChart);
			ResourceCheck randomCheck = ResourceChecker.check(randomModel, new FolderLookup(dir));
			check(randomCheck.getMissing().stream().anyMatch(m -> m.name().equals("only-in-branch.wav")),
					"random chart reports every definition");
		}
	}

	private static void verifyDatabase(Path dir) throws Exception {
		Path songs = Files.createDirectory(dir.resolve("songs"));
		Path song = Files.createDirectory(songs.resolve("song"));
		Path chart = writeSong(song);
		Files.writeString(song.resolve("Case.wav"), "x"); // Letter case is covered by verifyChecker.
		Files.createDirectory(song.resolve("wav"));
		Path database = dir.resolve("songdata.db");
		String[] roots = { songs.toString() };
		var db = new SQLiteSongDatabaseAccessor(database.toString(), roots, null,
				SQLiteSongDatabaseAccessor.SongUpdaterType.BATCHED, false);

		setModified(song, 1_000_000);
		setModified(song.resolve("wav"), 1_000_000);
		db.updateSongDatas(null, roots, true, null);
		SongData data = song(db, chart);
		check(data.isResourceChecked() && data.hasMissingSound() && data.hasMissingBGA() && data.hasMissingImage(),
				"flags after full update: " + data.getContent());
		ResourceCheck stored = db.getResourceCheck(data.getPath());
		check(stored != null && stored.getSoundMissingEvents() == 3, "stored details");
		final int adddate = data.getAdddate();

		// Unchanged folder: files added to a subfolder are found from the stored names.
		Files.writeString(song.resolve("wav/b.ogg"), "x");
		setModified(song, 1_000_000);
		db.updateSongDatas(null, roots, false, null);
		data = song(db, chart);
		check(!data.hasMissingSound() && data.hasMissingBGA(), "stored recheck clears sound: " + data.getContent());
		check(data.getAdddate() == adddate, "recheck keeps adddate");

		// Changed folder: deletions are found by decoding again.
		Files.delete(song.resolve("a.ogg"));
		setModified(song, 2_000_000);
		db.updateSongDatas(null, roots, false, null);
		data = song(db, chart);
		check(data.hasMissingSound(), "deleted file detected after folder change");
		check(db.getResourceCheck(data.getPath()).getMissing().stream().anyMatch(m -> m.name().equals("a.wav")),
				"deleted file listed");
		check(data.getAdddate() == adddate, "folder recheck keeps adddate");

		// Everything present: row removed, flags cleared but still checked.
		Files.writeString(song.resolve("a.wav"), "x");
		Files.writeString(song.resolve("bga.png"), "x");
		Files.writeString(song.resolve("stage.png"), "x");
		Files.writeString(song.resolve("case.wav"), "x");
		Files.writeString(song.resolve("Case.wav"), "x");
		setModified(song, 3_000_000);
		db.updateSongDatas(null, roots, false, null);
		data = song(db, chart);
		check(data.isResourceChecked() && (data.getContent() & (SongData.CONTENT_MISSING_RESOURCE
				| SongData.CONTENT_MISSING_IMAGE)) == 0, "complete: " + data.getContent());
		check(db.getResourceCheck(data.getPath()) == null, "complete chart has no row");

		// Runtime correction API and unchecked listing.
		db.setResourceCheck(data.getPath(), new ResourceCheck(1, 1, 0, 0, List.of(new Missing(Type.WAV, 1, "x.wav", 1, false))));
		check(song(db, chart).hasMissingSound(), "setResourceCheck updates flags");
		check(db.getResourceUncheckedPaths(10).isEmpty(), "no unchecked charts");
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
				var statement = connection.createStatement()) {
			statement.executeUpdate("UPDATE song SET content = content & ~" + SQLiteSongDatabaseAccessor.RESOURCE_CONTENT_MASK);
		}
		check(db.getResourceUncheckedPaths(10).equals(List.of(data.getPath())), "unchecked chart listed");

		// Background backfill of unchecked charts (databases from before the check).
		Files.delete(song.resolve("bga.png"));
		check(db.countUncheckedResourceSongs() == 1, "unchecked count");
		check(db.checkUncheckedResources(10) == 1, "backfill processes the unchecked chart");
		check(db.countUncheckedResourceSongs() == 0, "no unchecked count left");
		data = song(db, chart);
		check(data.isResourceChecked() && data.hasMissingBGA() && !data.hasMissingSound(),
				"backfill flags: " + data.getContent());
		check(db.countMissingResourceSongs() == 1, "missing count");
		check(db.checkUncheckedResources(10) == 0, "backfill finished");
		final int[] runs = new int[1];
		ResourceBackfill backfill = new ResourceBackfill(db, () -> false, text -> runs[0]++);
		backfill.start();
		backfill.join(10000);
		check(!backfill.isAlive() && runs[0] == 0, "idle backfill ends quietly");
		check(backfill.progress() == null, "idle backfill shows no progress");
		verifyProgress();

		// Charts removed from disk lose their details.
		Files.delete(chart);
		setModified(song, 4_000_000);
		db.updateSongDatas(null, roots, false, null);
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + database);
				var statement = connection.createStatement();
				var result = statement.executeQuery("SELECT COUNT(*) FROM song_resource")) {
			check(result.next() && result.getInt(1) == 0, "orphan rows removed");
		}
	}

	/** The total is known before the first chart is read, follows charts added meanwhile, and is gone at the end. */
	private static void verifyProgress() throws Exception {
		final java.util.concurrent.SynchronousQueue<Integer> batches = new java.util.concurrent.SynchronousQueue<>();
		final java.util.concurrent.Semaphore asked = new java.util.concurrent.Semaphore(0);
		SongDatabaseAccessor database = (SongDatabaseAccessor) java.lang.reflect.Proxy.newProxyInstance(
				ResourceCheckTest.class.getClassLoader(), new Class<?>[] { SongDatabaseAccessor.class },
				(proxy, method, args) -> switch (method.getName()) {
				case "countUncheckedResourceSongs" -> 30;
				case "countMissingResourceSongs" -> 4;
				case "checkUncheckedResources" -> {
					asked.release();
					yield batches.take();
				}
				default -> throw new UnsupportedOperationException(method.getName());
				});
		final String[] message = new String[1];
		ResourceBackfill backfill = new ResourceBackfill(database, () -> false, text -> message[0] = text);
		check(backfill.progress() == null, "no progress before the start");
		backfill.start();
		asked.acquire();
		check(new ResourceBackfill.Progress(0, 30).equals(backfill.progress()), "progress at the start");
		batches.put(20);
		asked.acquire();
		check(new ResourceBackfill.Progress(20, 30).equals(backfill.progress()), "progress after a batch");
		batches.put(20);
		asked.acquire();
		check(new ResourceBackfill.Progress(40, 40).equals(backfill.progress()), "progress with added charts");
		batches.put(0);
		backfill.join(10000);
		check(!backfill.isAlive() && backfill.progress() == null, "no progress at the end");
		check(message[0] != null && message[0].contains("40"), "summary at the end");
	}

	private static Path writeSong(Path dir) throws Exception {
		Path chart = dir.resolve("chart.bms");
		Files.writeString(chart, CHART, StandardCharsets.UTF_8);
		Files.writeString(dir.resolve("a.ogg"), "x");
		Files.writeString(dir.resolve("case.wav"), "x");
		Files.writeString(dir.resolve("movie.mp4"), "x");
		return chart;
	}

	private static SongData song(SQLiteSongDatabaseAccessor db, Path chart) {
		SongData[] songs = db.getSongDatas("path", chart.toString());
		check(songs.length == 1, "song registered: " + chart);
		return songs[0];
	}

	private static void setModified(Path path, long seconds) throws Exception {
		Files.setLastModifiedTime(path, FileTime.fromMillis(seconds * 1000));
	}

	private static ResourceResolver.Lookup set(String... names) {
		Set<String> files = Set.of(names);
		return files::contains;
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}

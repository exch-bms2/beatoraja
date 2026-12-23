package bms.player.beatoraja.select;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.score.ScoreLogDatabaseAccessor;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;
import bms.player.beatoraja.song.*;
import java.nio.file.*;
import java.sql.DriverManager;
import java.util.Arrays;

/** Real SQLite queries and bar publication, stopped before graphics/background loaders. */
public final class SongReviewSelectionTest {
    public static void main(String[] args) throws Exception {
        var f = new Fixture();
        sqlVisibility(f);
        filtering(f);
        courseRefresh(f);
        System.out.println("SongReviewSelectionTest passed (SQL/info/scoring paths, hidden-only folders, MODE/difficulty fallback, course refresh, Property compatibility)");
    }

    private static void sqlVisibility(Fixture f) throws Exception {
        for (int flags = 0; flags < 16; flags++) {
            f.flags(flags, 0);
            f.resource.setSongdata(f.load(0));
            for (int bit : new int[]{1, 2, 4, 8}) {
                String sql = "song.sha256='" + f.songs[0].getSha256() + "' AND favorite & " + bit + " != 0";
                int expected = (flags & bit) != 0 ? 1 : 0;
                check(f.db.getSongDatas(sql, f.score, f.log, null).length == expected, "Legacy SQL sees all four flags");
                check(f.db.getSongDatas(sql, f.score, f.log, f.info).length == expected, "Info join sees identical visibility bits");
                check(f.db.getSongDatasForScoring(sql, f.score, f.log, null, 0).length == expected,
                        "Scoring-aware query has the same flag contract");
                check(f.db.getSongDatasForScoring(sql,
                        java.util.List.of(new SongDatabaseAccessor.ScoringSource("beatoraja", f.score, f.log)),
                        java.util.Map.of(f.songs[0].getSha256(), "beatoraja", f.songs[1].getSha256(), "beatoraja"),
                        null, 0).length == expected, "Primary-rule SQL also exposes legacy visibility bits");
            }
            for (int bit : new int[]{1, 2}) {
                int expected = (flags & (bit << 2)) != 0 ? 2 : (flags & bit) != 0 ? 1 : 0;
                int id = bit == 1 ? 89 : 90;
                check(IntegerPropertyFactory.getImageIndexProperty(id).get(f.select) == expected,
                        "Image Property remains 0=normal, 1=favorite, 2=hidden");
                check(IntegerPropertyFactory.getImageIndexProperty(bit == 1 ? "favorite_song" : "favorite_chart")
                        == IntegerPropertyFactory.getImageIndexProperty(id), "Property names and IDs remain aliases");
            }
        }
        var otherPlayer = new SQLiteSongDatabaseAccessor(f.songPath, new String[0], f.dir.resolve("other-review.db").toString());
        check(otherPlayer.getSongDatas("favorite != 0", f.score, f.log, null).length == 0,
                "SQL flags are scoped to the current player's review DB");
    }

    private static void filtering(Fixture f) throws Exception {
        f.flags(8, 4);
        f.player.setModeFilter(ModeFilter.BEAT_14K);
        f.player.setDifficultyFilter(DifficultyFilter.INSANE);
        f.publish(f.folder(false, f.load(0), f.load(1)));
        check(Arrays.stream(f.manager.currentsongs).noneMatch(SongBar.class::isInstance),
                "Hidden-only folder falls back to root instead of restoring hidden songs");
        check(f.manager.getDirectory().size == 0 && f.player.getModeFilter() == ModeFilter.BEAT_14K
                && f.player.getDifficultyFilter() == DifficultyFilter.INSANE, "Empty-folder fallback preserves MODE/difficulty");

        f.flags(8, 0);
        f.player.setModeFilter(ModeFilter.ALL); f.player.setDifficultyFilter(DifficultyFilter.ALL);
        f.publish(f.folder(false, f.load(0), f.load(1)));
        check(f.manager.currentsongs.length == 1 && ((SongBar) f.manager.getSelected()).getSongData().getSha256()
                .equals(f.songs[1].getSha256()), "Mixed folders only display visible songs");

        f.flags(8, 4);
        f.publish(f.folder(true, f.load(0), f.load(1)));
        check(f.manager.currentsongs.length == 2, "showall folders retain explicit access to hidden songs");

        f.flags(0, 0);
        f.player.setModeFilter(ModeFilter.BEAT_14K); f.player.setDifficultyFilter(DifficultyFilter.INSANE);
        f.publish(f.folder(false, f.load(0), f.load(1)));
        check(f.manager.currentsongs.length > 0 && f.player.getModeFilter() != ModeFilter.BEAT_14K
                && f.player.getDifficultyFilter() != DifficultyFilter.INSANE, "Visible songs still use existing MODE/difficulty fallback");

        // A matching hidden 14K/INSANE chart must not prevent fallback to a visible 7K chart.
        SongData hidden = f.load(0); hidden.setMode(14); hidden.setNotes(2700); hidden.getSongReview().setFavorite(8);
        f.player.setModeFilter(ModeFilter.BEAT_14K); f.player.setDifficultyFilter(DifficultyFilter.INSANE);
        f.publish(f.folder(false, hidden, f.load(1)));
        check(f.manager.currentsongs.length == 1 && ((SongBar) f.manager.getSelected()).getSongData().getSha256()
                .equals(f.songs[1].getSha256()), "Fallback never reintroduces a hidden chart even if its filters match");
    }

    private static void courseRefresh(Fixture f) throws Exception {
        f.flags(0, 0);
        var missing = new SongData(); missing.setSha256("e".repeat(64)); missing.setTitle("unowned");
        var course = new CourseData(); course.setName("ordered course");
        course.setSong(new SongData[]{f.songs[0], f.songs[1], f.songs[0], missing});
        var data = new TableData(); data.setName("table"); data.setCourse(new CourseData[]{course});
        var grade = new TableBar(f.select, data, null).getGrades()[0];
        SongData cached = grade.getSongDatas()[0];
        f.resource.setSongdata(f.load(0)); EventFactory.getEvent("favorite_chart").exec(f.result);
        f.resource.setSongdata(f.load(0)); EventFactory.getEvent("invisible_chart").exec(f.result);
        check(cached.getSongReview().getFavorite() == 2 && f.load(0).getSongReview().getFavorite() == 8,
                "Reproduce detached course reviews after consecutive event/cache updates");

        f.player.setModeFilter(ModeFilter.ALL); f.player.setDifficultyFilter(DifficultyFilter.ALL);
        f.manager.currentsongs = new Bar[]{grade}; f.manager.selectedindex = 0;
        try { MusicSelectCommand.SHOW_SONGS_ON_SAME_FOLDER.function.accept(f.select); throw new AssertionError("No publication"); }
        catch (Published expected) { }
        DirectoryBar open = f.manager.getDirectory().last();
        Bar[] children = open.getChildren();
        check(children.length == 3 && ((SongBar) children[0]).getSongData() == cached
                && ((SongBar) children[1]).getSongData() == grade.getSongDatas()[1]
                && ((SongBar) children[2]).getSongData() == missing, "Course order, deduplication and unowned metadata are preserved");
        check(cached.getSongReview().getFavorite() == 8 && f.manager.currentsongs.length == 2,
                "Course command refreshes reviews before filtering hidden charts");
        f.resource.setSongdata(cached);
        check(IntegerPropertyFactory.getImageIndexProperty(90).get(f.select) == 2, "Property reflects the refreshed course review");
        f.flags(0, 0);
        f.publish(open);
        check(f.manager.currentsongs.length == 3 && cached.getSongReview().getFavorite() == 0,
                "Updating the same open course list reloads reviews and restores unhidden charts");
    }

    private static final class Fixture {
        final Path dir = Files.createTempDirectory("song-review-selection-");
        final String songPath = dir.resolve("songs.db").toString();
        final SQLiteSongDatabaseAccessor db = new SQLiteSongDatabaseAccessor(songPath, new String[0], dir.resolve("reviews.db").toString());
        final String score = dir.resolve("score.db").toString(), log = dir.resolve("log.db").toString();
        final String info = dir.resolve("info.db").toString();
        final SongData[] songs = new SongData[2];
        final PlayerConfig player = new PlayerConfig();
        final PlayerResource resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
        final Select select = KeyboardQueueTestSupport.allocate(Select.class);
        final MusicResult result = KeyboardQueueTestSupport.allocate(MusicResult.class);
        final BarManager manager;

        Fixture() throws Exception {
            new ScoreDatabaseAccessor(score).createTable(); new ScoreLogDatabaseAccessor(log); new SongInformationAccessor(info);
            for (int i = 0; i < songs.length; i++) {
                var song = new SongData(); String id = i == 0 ? "a" : "b";
                song.setTitle(id); song.setSha256(id.repeat(64)); song.setMd5(id.repeat(32)); song.setMode(7);
                song.setPath(dir.resolve(id + ".bms").toString()); songs[i] = song;
            }
            db.setSongDatas(songs);
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + info);
                    var insert = connection.prepareStatement("INSERT INTO information(sha256) VALUES (?)")) {
                for (SongData song : songs) { insert.setString(1, song.getSha256()); insert.executeUpdate(); }
            }
            var config = new Config(); config.setShowNoSongExistingBar(true); player.setRandomSelect(false);
            var main = KeyboardQueueTestSupport.allocate(MainController.class);
            set(main, MainController.class, "player", player); set(main, MainController.class, "songdb", db);
            set(main, MainController.class, "messageRenderer", KeyboardQueueTestSupport.allocate(MessageRenderer.class));
            set(resource, PlayerResource.class, "config", config); set(resource, PlayerResource.class, "pconfig", player);
            set(select, MainState.class, "main", main); set(select, MainState.class, "resource", resource);
            set(select, MusicSelector.class, "songdb", db);
            set(result, MainState.class, "main", main); set(result, MainState.class, "resource", resource);
            set(select, MusicSelector.class, "scorecache", new ScoreDataCache() {
                protected ScoreData readScoreDatasFromSource(SongData song, int mode) { return null; }
                protected void readScoreDatasFromSource(ScoreDatabaseAccessor.ScoreDataCollector c, SongData[] songs, int mode) { }
            });
            manager = new BarManager(select); set(select, MusicSelector.class, "manager", manager);
            var table = new TableData(); table.setName("root");
            set(manager, BarManager.class, "courses", new TableBar(select, table, null));
            set(manager, BarManager.class, "commands", new Bar[0]);
        }

        SongData load(int index) { return db.getSongDatas("sha256", songs[index].getSha256())[0]; }
        void flags(int first, int second) {
            songs[0].getSongReview().setFavorite(first); songs[1].getSongReview().setFavorite(second);
            db.setSongReviews(songs);
        }
        DirectoryBar folder(boolean showall, SongData... charts) {
            var folder = new DirectoryBar(select, showall) {
                public String getTitle() { return "fixture"; }
                public Bar[] getChildren() { return Arrays.stream(charts).map(SongBar::new).toArray(Bar[]::new); }
            };
            folder.setSortable(false); return folder;
        }
        void publish(DirectoryBar folder) {
            try { manager.updateBar(folder); throw new AssertionError("No publication"); }
            catch (Published expected) { }
        }
    }

    private static final class Published extends RuntimeException { }
    private static final class Select extends MusicSelector {
        private Select() { super(null, false); }
        @Override public BarRenderer getBarRender() { throw new Published(); }
    }
    private static void set(Object object, Class<?> type, String field, Object value) throws Exception {
        KeyboardQueueTestSupport.set(object, type, field, value);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

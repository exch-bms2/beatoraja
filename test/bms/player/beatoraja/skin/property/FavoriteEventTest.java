package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.song.*;
import com.badlogic.gdx.graphics.Color;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

/** Real EventFactory calls and per-player SQLite persistence, without graphics, audio or IR. */
public final class FavoriteEventTest {
    private static final String[] EVENTS = {"favorite_chart", "favorite_song", "invisible_chart", "invisible_song"};
    private static final int[] IDS = {90, 89, 290, 289};

    public static void main(String[] args) throws Exception {
        var f = new Fixture();
        for (int i = 0; i < EVENTS.length; i++) {
            String event = EVENTS[i];
            check(EventFactory.getEvent(event) == EventFactory.getEvent(IDS[i]), "Existing IDs and names agree");
            for (int initial = 0; initial < 16; initial++) verify(f, event, initial);
        }
        f.reset(2, 8);
        f.select();
        EventFactory.getEvent("invisible_song").exec(f.result);
        check(f.stored(0) == 6 && f.stored(1) == 12, "Hiding a song preserves per-chart bookmark and visibility");
        EventFactory.getEvent("invisible_song").exec(f.result);
        check(f.stored(0) == 2 && f.stored(1) == 8, "Unhiding restores song visibility without erasing per-chart settings");
        var reopened = new SQLiteSongDatabaseAccessor(f.songPath, new String[0], f.reviewPath);
        check(reopened.getSongDatas("sha256", f.songs[0].getSha256())[0].getSongReview().getFavorite() == 2
                && reopened.getSongDatas("sha256", f.songs[1].getSha256())[0].getSongReview().getFavorite() == 8,
                "Individual settings survive reopening both databases");
        System.out.println("FavoriteEventTest passed (four events, result, repeated toggles, all flag combinations, per-player SQLite)");
    }

    private static void verify(Fixture f, String event, int initial) throws Exception {
        int peer = initial ^ 10;
        f.reset(initial, peer);
        SongData selected = f.select();
        int expected = initial, expectedPeer = peer;
        for (int press = 0; press < 4; press++) {
            boolean remove = (expected & flag(event)) != 0;
            expected = updated(event, expected, remove);
            if (event.endsWith("_song")) expectedPeer = updated(event, expectedPeer, remove);
            EventFactory.getEvent(event).exec(f.result);
            check(selected.getSongReview().getFavorite() == expected, event + " updates the selected object's flags after every press");
            check(f.stored(0) == expected && f.stored(1) == expectedPeer, event + " persists only the intended scope");
            check(f.stored(2) == 3, "A different folder remains untouched");
            check(f.stored(3) == 8, "A different folder also stays hidden");
            check(f.otherPlayer.getSongReview(f.songs[0].getSha256()) == null, "Other player's review DB stays untouched");
            var review = f.reviews.getSongReview(f.songs[0].getSha256());
            check(review.getTag().equals("tag") && review.getComment().equals("comment") && review.getLevelreview() == 12.5,
                    "Review tag, comment and level survive flag updates");
            String last = f.messages.texts.get(f.messages.texts.size() - 1);
            check(last.equals((remove ? "Removed from " : "Added to ") + switch (event) {
                case "favorite_chart" -> "Favorite Chart";
                case "favorite_song" -> "Favorite Song";
                case "invisible_chart" -> "Invisible Chart";
                default -> "Invisible Song";
            }), "Message matches the actual operation");
            // Reloading invalidates sharing assumptions: the held result/bar must not rely on cache identity.
            check(f.db.getSongDatas("sha256", selected.getSha256())[0].getSongReview().getFavorite() == expected,
                    "Fresh DB reads agree with the retained selected object");
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + f.reviewPath);
                    var statement = connection.prepareStatement("SELECT favorite,hidden FROM review WHERE sha256=?")) {
                statement.setString(1, selected.getSha256());
                try (var rows = statement.executeQuery()) {
                    check(rows.next() && rows.getInt(1) == (expected & 3) && rows.getInt(2) == (expected >>> 2),
                            "Favorite and visibility retain their current physical DB layout");
                }
            }
        }
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + f.songPath);
                var statement = connection.createStatement(); var rows = statement.executeQuery("SELECT MAX(favorite) FROM song")) {
            check(rows.next() && rows.getInt(1) == 0, "Legacy songdata.db favorite is not used for new writes");
        }
    }

    private static int flag(String event) {
        return switch (event) {
            case "favorite_chart" -> SongData.FAVORITE_CHART;
            case "favorite_song" -> SongData.FAVORITE_SONG;
            case "invisible_chart" -> SongData.INVISIBLE_CHART;
            default -> SongData.INVISIBLE_SONG;
        };
    }

    private static int updated(String event, int flags, boolean remove) {
        return switch (event) {
            case "favorite_chart" -> remove ? flags & ~10 : (flags | 2) & ~8;
            case "favorite_song" -> remove ? flags & ~5 : (flags | 1) & ~4;
            case "invisible_chart" -> remove ? flags & ~8 : (flags | 8) & ~2;
            default -> remove ? flags & ~4 : (flags | 4) & ~1;
        };
    }

    private static final class Fixture {
        final Path dir = Files.createTempDirectory("favorite-events-");
        final String songPath = dir.resolve("songdata.db").toString();
        final String reviewPath = dir.resolve("songreview.db").toString();
        final SQLiteSongDatabaseAccessor db = new SQLiteSongDatabaseAccessor(songPath, new String[0], reviewPath);
        final SongReviewAccessor reviews = new SongReviewAccessor(reviewPath);
        final SongReviewAccessor otherPlayer = new SongReviewAccessor(dir.resolve("other-player.db").toString());
        final SongData[] songs = new SongData[4];
        final MusicResult result = KeyboardQueueTestSupport.allocate(MusicResult.class);
        final Messages messages = KeyboardQueueTestSupport.allocate(Messages.class);
        final PlayerResource resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);

        Fixture() throws Exception {
            messages.texts = new ArrayList<>();
            var main = KeyboardQueueTestSupport.allocate(MainController.class);
            set(main, MainController.class, "songdb", db);
            set(main, MainController.class, "messageRenderer", messages);
            set(result, MainState.class, "main", main);
            set(result, MainState.class, "resource", resource);
            for (int i = 0; i < songs.length; i++) {
                var song = new SongData();
                String id = Character.toString('a' + i);
                song.setSha256(id.repeat(64)); song.setMd5(id.repeat(32)); song.setTitle(id);
                song.setFolder(i < 2 ? "shared" : "other");
                song.setPath(dir.resolve(id + ".bms").toString());
                song.getSongReview().setTag("tag");
                songs[i] = song;
            }
            db.setSongDatas(songs);
            for (SongData song : songs) {
                var review = song.getSongReview();
                review.setComment("comment"); review.setLevelreview(12.5);
                reviews.setSongReview(review);
            }
        }

        void reset(int selectedFlags, int peerFlags) {
            int[] flags = {selectedFlags, peerFlags, 3, 8};
            for (int i = 0; i < songs.length; i++) songs[i].getSongReview().setFavorite(flags[i]);
            db.setSongReviews(songs);
            messages.texts.clear();
        }

        SongData select() {
            SongData selected = db.getSongDatas("sha256", songs[0].getSha256())[0];
            resource.setSongdata(selected);
            return selected;
        }

        int stored(int index) { return reviews.getSongReview(songs[index].getSha256()).getFavorite(); }
    }

    private static final class Messages extends MessageRenderer {
        List<String> texts;
        private Messages() { super(null); }
        @Override public Message addMessage(String text, int time, Color color, int type) { texts.add(text); return null; }
    }

    private static void set(Object value, Class<?> owner, String field, Object data) throws Exception {
        KeyboardQueueTestSupport.set(value, owner, field, data);
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

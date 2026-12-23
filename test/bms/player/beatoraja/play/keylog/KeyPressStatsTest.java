package bms.player.beatoraja.play.keylog;

import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.score.ScoreDatabaseAccessor.KeyPressCount;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 打鍵数の保存(スコアデータベースの keypress テーブル)と、保存済みの値にこのプレイの押下を足す計算を確かめる。
 *
 * Checks saving key presses (the keypress table in the score database) and adding this play's presses to the saved counts.
 */
public final class KeyPressStatsTest {
    private static final long DAY = 86_400;

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("keypress-stats");
        try {
            var db = new ScoreDatabaseAccessor(dir.resolve("score.db").toString());
            db.createTable();
            database(db);

            var data = KeyboardQueueTestSupport.allocate(PlayDataAccessor.class);
            KeyboardQueueTestSupport.set(data, PlayDataAccessor.class, "scoredb", db);
            stats(data, db);
            notCounting(data);

            // 作り直しても既存のテーブルと値をそのまま使う / reopening keeps the existing table and counts
            var reopened = new ScoreDatabaseAccessor(dir.resolve("score.db").toString());
            reopened.createTable();
            check(count(reopened.getKeyPressCounts(-1), 0, 1) == db.getKeyPressCounts(-1).stream()
                    .filter(c -> c.side() == 0 && c.offset() == 1).mapToLong(KeyPressCount::count).sum(),
                    "Reopening the database keeps the counts");
        } finally {
            try (var files = Files.walk(dir)) {
                files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        System.out.println("KeyPressStatsTest passed");
    }

    private static long count(List<KeyPressCount> counts, int side, int offset) {
        return counts.stream().filter(c -> c.side() == side && c.offset() == offset).mapToLong(KeyPressCount::count).sum();
    }

    private static void database(ScoreDatabaseAccessor db) {
        long today = ScoreDatabaseAccessor.today();
        check(db.getKeyPressCounts(-1).isEmpty(), "A new database has no presses");
        db.addKeyPressCounts(today, List.of(new KeyPressCount(0, 1, 5), new KeyPressCount(0, 2, 3)));
        db.addKeyPressCounts(today, List.of(new KeyPressCount(0, 1, 2)));
        db.addKeyPressCounts(today - DAY, List.of(new KeyPressCount(0, 1, 10), new KeyPressCount(1, 1, 4)));
        db.addKeyPressCounts(today, List.of());
        var all = db.getKeyPressCounts(-1);
        var day = db.getKeyPressCounts(today);
        check(count(all, 0, 1) == 17 && count(all, 0, 2) == 3 && count(all, 1, 1) == 4,
                "All-time counts add up across days, and the sides stay apart");
        check(count(day, 0, 1) == 7 && count(day, 1, 1) == 0, "A day's counts add up within that day only");
    }

    private static KeyPressLog log() {
        var log = new KeyPressLog();
        log.configure(new int[]{0, 0}, new int[]{0, 1});
        return log;
    }

    private static void press(KeyPressLog log, int lane, int times) {
        for (int i = 0; i < times; i++) log.recordPress(lane, lane, i, KeyPressLog.JUDGE_NONE, 0);
        log.drain(0);
    }

    private static void stats(PlayDataAccessor data, ScoreDatabaseAccessor db) {
        long totalBefore = count(db.getKeyPressCounts(-1), 0, 1);
        long todayBefore = count(db.getKeyPressCounts(ScoreDatabaseAccessor.today()), 0, 1);
        var stats = new KeyPressStats();
        stats.load(data, true);
        var log = log();
        check(stats.getCount(log, 0, 1, false) == totalBefore && stats.getCount(log, 0, 1, true) == todayBefore,
                "Before any press the saved counts show");

        press(log, 1, 3);
        check(stats.getCount(log, 0, 1, false) == totalBefore + 3 && stats.getCount(log, 0, 1, true) == todayBefore + 3,
                "This play's presses are added before saving");
        check(stats.getCount(log, 0, 0, false) == 0, "Other lanes keep their own counts");

        stats.save(log, 0);
        check(count(db.getKeyPressCounts(-1), 0, 1) == totalBefore + 3, "Saving adds this play's presses to the database");
        check(stats.getCount(log, 0, 1, false) == totalBefore + 3, "Saved presses are not counted twice");
        stats.save(log, 0);
        check(count(db.getKeyPressCounts(-1), 0, 1) == totalBefore + 3, "Saving again adds nothing");

        // プラクティスの再開: 保存してから記録が空になる / a practice restart: saved, then the log is cleared
        press(log, 1, 2);
        stats.save(log, 0);
        log.reset();
        press(log, 1, 1);
        check(stats.getCount(log, 0, 1, false) == totalBefore + 6, "Counting continues after the log is cleared");
        stats.save(log, 0); // 判定を止めた時に保存する / saved when judging stops
        // 判定のやり直しはレーン構成ごと作り直す / re-initialising the judge configures the log again
        log.configure(new int[]{0, 0}, new int[]{0, 1});
        press(log, 1, 4);
        stats.save(log, 0);
        check(count(db.getKeyPressCounts(-1), 0, 1) == totalBefore + 10
                && count(db.getKeyPressCounts(ScoreDatabaseAccessor.today()), 0, 1) == todayBefore + 10,
                "Every saved press reaches the database once, total and today");

        var next = new KeyPressStats();
        next.load(data, true);
        check(next.getCount(log(), 0, 1, false) == totalBefore + 10, "The next play starts from the saved total");
    }

    private static void notCounting(PlayDataAccessor data) {
        var stats = new KeyPressStats();
        stats.load(data, false);
        var log = log();
        long saved = stats.getCount(log, 0, 1, false);
        press(log, 1, 5);
        check(stats.getCount(log, 0, 1, false) == saved, "Autoplay and replays add nothing to the counts");
        stats.save(log, 0);
        var again = new KeyPressStats();
        again.load(data, true);
        check(again.getCount(log(), 0, 1, false) == saved, "Autoplay and replays save nothing");

        var withoutData = new KeyPressStats();
        withoutData.load(null, true);
        press(log, 1, 1);
        check(withoutData.getCount(log, 0, 1, false) == 6, "Without a database only this play's presses count");
        withoutData.save(log, 0);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

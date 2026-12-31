package bms.player.beatoraja.select;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import bms.model.Mode;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.score.GaugeProgress;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.ExecutableBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor;
import bms.player.beatoraja.song.SongData;

import static bms.player.beatoraja.play.SecondaryScoringRule.*;

/** The lamp to aim for next, and the same answer in sorting, folder SQL and random select. */
public final class NextClearTest {
    private static final int NOTES = 1000;

    public static void main(String[] args) throws Exception {
        checkTarget();
        checkSortAndRandomSelect();
        Path directory = Files.createTempDirectory("next-clear-");
        try {
            checkFolders(directory);
        } finally {
            TestFiles.deleteTree(directory);
        }
        System.out.println("NextClearTest passed (target lamp, sorting, random select, and folder SQL agreeing with the bars)");
    }

    private static void checkTarget() {
        var progress = new GaugeProgress(NOTES, 58f, 60f, 40f, 876, 300, 1);
        expect(of(ClearType.Failed, progress), ClearType.LightAssistEasy, false, 58, 60, 58 / 60.0, 2);
        expect(of(ClearType.AssistEasy, progress), ClearType.LightAssistEasy, false, 58, 60, 58 / 60.0, 2);
        expect(of(ClearType.LightAssistEasy, progress), ClearType.Easy, false, 60, 80, 0.75, 20);
        expect(of(ClearType.Easy, progress), ClearType.Normal, false, 40, 80, 0.5, 40);
        expect(of(ClearType.Normal, progress), ClearType.Hard, false, 876, NOTES, 0.876, 124);
        expect(of(ClearType.Hard, progress), ClearType.ExHard, false, 300, NOTES, 0.3, 700);
        check(of(ClearType.ExHard, progress) == null && of(ClearType.NoPlay, progress) == null, "Nothing to aim for by gauge");

        var ready = new GaugeProgress(NOTES, 100f, 100f, 100f, NOTES, 700, ClearType.Hard.id);
        expect(of(ClearType.Easy, ready), ClearType.Hard, true, NOTES, NOTES, 1, 0);
        expect(of(ClearType.Hard, ready), ClearType.ExHard, false, 700, NOTES, 0.7, 300);
        var fullCombo = of(ClearType.ExHard, new GaugeProgress(NOTES, 100f, 100f, 100f, NOTES, NOTES, ClearType.FullCombo.id));
        check(fullCombo.ready() && fullCombo.clear() == ClearType.FullCombo && fullCombo.value() == null && fullCombo.rest() == 0,
                "A lamp above the gauges is named only when it was within reach");
        // 最後のノーツで尽きた。 / Ran out on the last note.
        var last = of(ClearType.Normal, new GaugeProgress(NOTES, 100f, 100f, 100f, NOTES, 10, ClearType.Normal.id));
        check(!last.ready() && last.rate() < 1 && last.percent() == 99 && last.rest() == 1, "Never shown as reached unless it would have been a clear");

        var old = of(ClearType.Normal, null);
        check(old.clear() == ClearType.Hard && !old.ready() && old.value() == null && old.rate() == null && old.rest() == null
                && old.percent() == null && old.goal() == NOTES, "A score from before the records has a target of unknown distance");
        check(NextClear.of(score(ClearType.Failed, progress), Mode.BEAT_7K, LR2).clear() == ClearType.Easy
                && NextClear.of(score(ClearType.Normal, progress), Mode.BEAT_7K, LR2).clear() == ClearType.Hard
                && NextClear.of(score(ClearType.Hard, progress), Mode.BEAT_7K, LR2) == null, "LR2 has no ASSIST EASY or EX HARD gauge");
        check(NextClear.of(score(ClearType.Failed, progress), Mode.BEAT_7K, PULSUS) == null
                && NextClear.of(score(ClearType.Failed, progress), Mode.BEAT_7K, ANGOLMOIS) == null, "Rules without records");
        check(NextClear.of(score(ClearType.Easy, progress), Mode.POPN_9K, BEATORAJA).goal() == 85
                && NextClear.of(score(ClearType.Easy, progress), Mode.KEYBOARD_24K, BEATORAJA).goal() == 70, "The border depends on the chart mode");
    }

    private static void checkSortAndRandomSelect() {
        var far = bar("far", ClearType.Normal, new GaugeProgress(NOTES, null, null, null, 200, 100, null));
        var near = bar("near", ClearType.Failed, new GaugeProgress(NOTES, 59f, 50f, 40f, 100, 50, 1));
        var ready = bar("ready", ClearType.Easy, new GaugeProgress(NOTES, 100f, 100f, 100f, NOTES, 100, 6));
        var unknown = bar("unknown", ClearType.Normal, null);
        var done = bar("done", ClearType.ExHard, null);
        var unplayed = new SongBar(song("unplayed"));
        Bar[] bars = {unplayed, unknown, far, done, ready, near};
        BarManager.sort(bars, BarSorter.NEXTCLEAR);
        check(Arrays.asList(bars).subList(0, 4).equals(List.of(ready, near, far, unknown)), "Closest first, then charts without a record");

        check(matches(ready, "{nextclearrate:100}") && !matches(near, "{nextclearrate:100}"), "Ready");
        check(matches(near, "{nextclearrate:\">=90\"}") && !matches(far, "{nextclearrate:\">=90\"}"), "Close");
        check(matches(far, "{nextclear:6,nextclearrate:\">=20\"}") && !matches(near, "{nextclear:6}"), "By lamp");
        for (var bar : List.of(unknown, done, unplayed)) {
            check(!matches(bar, "{nextclearrate:\"<50\"}") && !matches(bar, "{nextclearrate:0}"), bar.getTitle() + " has no distance to compare");
        }
    }

    /** SQL とバーの計算は別に書いてあるので、いろいろなスコアで突き合わせる。 / SQL and the bars compute this separately, so compare them. */
    private static void checkFolders(Path directory) throws Exception {
        Files.createDirectories(directory.resolve("test"));
        var config = new Config();
        config.setPlayerpath(directory.toString());
        config.setPlayername("test");
        var data = new PlayDataAccessor(config);
        data.scoreQueryPaths(LR2);
        var random = new Random(5);
        var modes = List.of(Mode.BEAT_5K, Mode.BEAT_7K, Mode.BEAT_14K, Mode.POPN_9K, Mode.KEYBOARD_24K);
        var charts = new ArrayList<SongData>();
        for (int i = 0; i < 300; i++) {
            var song = song("song" + i);
            song.setSha256(String.format("%064x", i + 1));
            song.setMd5(String.format("%032x", i + 1));
            song.setMode(modes.get(i % modes.size()).id);
            song.setNotes(NOTES);
            charts.add(song);
        }
        var songs = new SQLiteSongDatabaseAccessor(directory.resolve("song.db").toString(), new String[0]);
        songs.setSongDatas(charts.toArray(SongData[]::new));
        for (String suffix : List.of("", "_lr2")) {
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("test/score" + suffix + ".db"));
                    var score = connection.prepareStatement("INSERT INTO score (sha256, mode, clear, notes, epg, minbp, avgjudge) VALUES (?, 0, ?, ?, 1, 1, 1)");
                    var progress = connection.prepareStatement("INSERT INTO gauge_progress VALUES (?, 0, ?, ?, ?, ?, ?, ?, ?, 1)")) {
                connection.setAutoCommit(false);
                for (var song : charts) {
                    if (random.nextInt(10) == 0) continue;
                    score.setString(1, song.getSha256());
                    score.setInt(2, random.nextInt(4) == 0 ? random.nextInt(11) : 1 + random.nextInt(6));
                    score.setInt(3, NOTES);
                    score.addBatch();
                    if (random.nextInt(5) == 0) continue;
                    boolean finished = random.nextInt(3) != 0;
                    progress.setString(1, song.getSha256());
                    progress.setInt(2, NOTES);
                    for (int gauge = 0; gauge < 3; gauge++) progress.setObject(3 + gauge, finished ? random.nextInt(200) / 2f : null);
                    progress.setObject(6, 1 + random.nextInt(NOTES));
                    progress.setObject(7, suffix.isEmpty() ? 1 + random.nextInt(NOTES) : null);
                    progress.setObject(8, finished ? 1 + random.nextInt(8) : null);
                    progress.addBatch();
                }
                score.executeBatch();
                progress.executeBatch();
                connection.commit();
            }
        }
        var player = new PlayerConfig();
        player.setGauge(AbstractGrooveGauge.NORMAL);
        for (var rule : List.of(BEATORAJA, LR2)) {
            player.setPrimaryScoringRule(Mode.BEAT_7K, rule);
            var cache = new PrimaryScoreDataCache(data, player);
            var next = new java.util.HashMap<String, NextClear>();
            var all = charts.toArray(SongData[]::new);
            cache.readScoreDatas((song, score) -> { if (score != null) next.put(song.getSha256(), score.getNextClear()); }, all, 0);
            var single = new PrimaryScoreDataCache(data, player);
            int ready = 0, close = 0;
            for (var song : charts) {
                var expected = next.get(song.getSha256());
                var score = single.readScoreData(song, 0);
                check(java.util.Objects.equals(expected, score != null ? score.getNextClear() : null), "Single and bulk reads agree");
                if (expected == null) continue;
                if (expected.ready()) ready++;
                else if (expected.rate() != null) close++;
            }
            check(ready > 20 && close > 50, "The random scores cover ready and unfinished lamps: " + ready + ", " + close);
            for (var clear : ClearType.values()) {
                same(cache, songs, "score.next_clear = " + clear.id, next, target -> target.clear() == clear, rule);
            }
            same(cache, songs, "score.next_clear_rate >= 1", next, NextClear::ready, rule);
            for (int tenth = 0; tenth < 10; tenth++) {
                double from = tenth / 10.0 + 0.0003;
                same(cache, songs, "score.next_clear_rate > " + from, next, target -> target.rate() != null && target.rate() > from, rule);
            }
            same(cache, songs, "score.sha256 IS NOT NULL AND score.next_clear IS NOT NULL AND score.next_clear_rate IS NULL", next,
                    target -> target.rate() == null, rule);
            check(cache.querySongs(songs, "hard >= 900 AND score.possible_clear IS NULL ORDER BY score.next_clear_rate DESC LIMIT 3", null).length == 3,
                    "The recorded values are available too");
        }

        // ほかの呼び出し方と、記録の表がない DB / other ways to query, and a database without the table
        String score = directory.resolve("test/score.db").toString(), log = directory.resolve("test/scorelog.db").toString();
        check(songs.getSongDatas("score.next_clear_rate >= 0.5", score, log, null).length > 0
                && songs.getSongDatasForScoring("score.next_clear_rate >= 0.5", score, log, null, 0).length > 0, "Queries without a rule list");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + score); var statement = connection.createStatement()) {
            statement.execute("DROP TABLE gauge_progress");
        }
        check(songs.getSongDatas("score.next_clear = 6", score, log, null).length > 0
                && songs.getSongDatas("score.next_clear_rate >= 0", score, log, null).length == 0, "Without records only the lamp is known");
    }

    private static void same(PrimaryScoreDataCache cache, SQLiteSongDatabaseAccessor songs, String sql, Map<String, NextClear> next,
            java.util.function.Predicate<NextClear> condition, SecondaryScoringRule rule) {
        var expected = next.entrySet().stream().filter(entry -> entry.getValue() != null && condition.test(entry.getValue()))
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        var actual = Arrays.stream(cache.querySongs(songs, sql, null)).map(SongData::getSha256).collect(Collectors.toSet());
        check(actual.equals(expected), rule + " folder " + sql + ": " + actual.size() + " charts, expected " + expected.size());
    }

    private static NextClear of(ClearType clear, GaugeProgress progress) {
        return NextClear.of(score(clear, progress), Mode.BEAT_7K, BEATORAJA);
    }

    private static void expect(NextClear next, ClearType clear, boolean ready, double value, double goal, double rate, int rest) {
        check(next != null && next.clear() == clear && next.ready() == ready && next.value() == value && next.goal() == goal
                && Math.abs(next.rate() - rate) < 1e-9 && next.rest() == rest, "Expected " + clear + ", but was " + next);
    }

    private static ScoreData score(ClearType clear, GaugeProgress progress) {
        var score = new ScoreData(Mode.BEAT_7K);
        score.setNotes(NOTES);
        score.setClear(clear.id);
        score.setGaugeProgress(progress);
        return score;
    }

    private static SongData song(String title) {
        var song = new SongData();
        song.setTitle(title);
        song.setPath(title + ".bms");
        return song;
    }

    private static SongBar bar(String title, ClearType clear, GaugeProgress progress) {
        var bar = new SongBar(song(title));
        var score = score(clear, progress);
        score.setNextClear(NextClear.of(score, Mode.BEAT_7K, BEATORAJA));
        bar.setScore(score);
        return bar;
    }

    private static boolean matches(SongBar bar, String filter) {
        try {
            var folder = new com.fasterxml.jackson.databind.ObjectMapper()
                    .configure(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_UNQUOTED_FIELD_NAMES, true)
                    .readValue("{name:\"x\",filter:" + filter + "}", ExecutableBar.RandomFolder.class);
            return folder.filter(bar.getScore());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

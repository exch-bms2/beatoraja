package bms.player.beatoraja.score;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.score.PlayDataAccessor.ScoreAttempt;
import bms.player.beatoraja.score.PlayDataAccessor.ScoreOutcome;

/** Keeping the best gauge progress per chart, next to scores that older versions may rewrite. */
public final class GaugeProgressStoreTest {
    private static final String HASH = "1".repeat(64);

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("gauge-progress-store-");
        try {
            standard(Files.createDirectory(dir.resolve("standard")));
            otherRules(Files.createDirectory(dir.resolve("rules")));
            System.out.println("GaugeProgressStoreTest passed (bests per item, excluded plays, history, old databases and other rules)");
        } finally {
            TestFiles.deleteTree(dir);
        }
    }

    private static void standard(Path root) throws Exception {
        Path profile = Files.createDirectory(root.resolve("test"));
        Path scoreFile = profile.resolve("score.db");
        Path historyFile = profile.resolve("scoredatalog.db");
        // 表がない旧版のファイル / files of a version without the table
        new PlayDataAccessor(config(root));
        execute(scoreFile, "DROP TABLE gauge_progress");
        for (String column : List.of("assist_easy", "easy", "normal", "hard", "exhard", "possible_clear")) {
            execute(historyFile, "ALTER TABLE scoredatalog DROP COLUMN " + column);
        }
        var data = new PlayDataAccessor(config(root));
        var scores = new ScoreDatabaseAccessor(scoreFile.toString());
        var model = new BMSModel();
        model.setMode(Mode.BEAT_7K);
        model.setSHA256(HASH);
        check(scores.getGaugeProgress(HASH, 0) == null, "No record before the first play");

        check(data.writeScoreData(score(new GaugeProgress(100, null, null, null, 60, 30, null), 0), model, 0, true), "First play saved");
        check(scores.getGaugeProgress(HASH, 0).equals(new GaugeProgress(100, null, null, null, 60, 30, null)),
                "Unknown items stay empty instead of 0");
        long firstDate = longValue(scoreFile, "SELECT date FROM gauge_progress");
        check(firstDate > 0, "The date of the record");

        data.writeScoreData(score(new GaugeProgress(100, 50.5f, 40f, 30f, 55, 35, 1), 0), model, 0, true);
        check(scores.getGaugeProgress(HASH, 0).equals(new GaugeProgress(100, 50.5f, 40f, 30f, 60, 35, 1)), "The better value of each item");
        execute(scoreFile, "UPDATE gauge_progress SET date = 5");
        data.writeScoreData(score(new GaugeProgress(100, 50.5f, 39f, null, 60, 10, 1), 0), model, 0, true);
        check(scores.getGaugeProgress(HASH, 0).equals(new GaugeProgress(100, 50.5f, 40f, 30f, 60, 35, 1))
                && longValue(scoreFile, "SELECT date FROM gauge_progress") == 5, "A play that improves nothing changes nothing");

        var better = new GaugeProgress(100, 100f, 100f, 100f, 100, 100, 7);
        data.writeScoreData(score(better, 1), model, 0, true);
        data.writeScoreData(score(better, 0), model, 0, false);
        data.writeScoreData(score(null, 0), model, 0, true);
        check(scores.getGaugeProgress(HASH, 0).hard() == 60 && scores.findScoreData(HASH, 0).getPlaycount() == 6,
                "Assisted plays, unsaved scores and plays without a record are counted but leave the record alone");
        check(rows(historyFile, "SELECT hard, exhard, normal, possible_clear FROM scoredatalog ORDER BY rowid").equals(List.of(
                "60,30,null,null", "55,35,30.0,1", "60,10,null,1", "null,null,null,null", "null,null,null,null", "null,null,null,null")),
                "Each play in the history");

        // この表を知らない版が score の行を置き換えても、記録は残る。 / A version without the table replaces the score row only.
        execute(scoreFile, "INSERT OR REPLACE INTO score (sha256, mode, clear) VALUES ('" + HASH + "', 0, 4)");
        check(scores.getGaugeProgress(HASH, 0).hard() == 60, "The record survives an older version saving the score");

        execute(scoreFile, "DROP TABLE gauge_progress");
        check(data.writeScoreData(score(better, 0), model, 0, true) && scores.findScoreData(HASH, 0) != null
                && scores.getGaugeProgress(HASH, 0) == null, "The score is saved even if the progress cannot be");
        new PlayDataAccessor(config(root)).writeScoreData(score(better, 0), model, 0, true);
        check(scores.getGaugeProgress(HASH, 0).equals(better), "The table is created again at startup");
        data.deleteScoreData(model, 0);
        check(scores.getGaugeProgress(HASH, 0) == null && scores.findScoreData(HASH, 0) == null, "Deleting a score deletes its record");
    }

    private static void otherRules(Path root) throws Exception {
        Path profile = Files.createDirectory(root.resolve("test"));
        var data = new PlayDataAccessor(config(root));
        Path lr2 = profile.resolve("score_lr2.db");
        Path history = profile.resolve("scoredatalog_lr2.db");
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.FAILED, 0, 0, 40), true);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.INTERRUPTED, 0, 0, 70), true);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.INPUT_LOST, 0, 0, 80), true);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.ERROR, 0, 0, 80), true);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.FAILED, 0, 0, 90), false);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.FAILED, 0, 1, 90), true);
        data.writeLunaticRave2Attempt(attempt(ScoreOutcome.FAILED, 1, 0, 20), true);
        var scores = new ScoreDatabaseAccessor(lr2.toString());
        check(scores.getGaugeProgress(HASH, 0).equals(new GaugeProgress(100, null, null, null, 70, null, null)),
                "A run cut short by the primary rule counts; lost input, errors and excluded plays do not");
        check(scores.getGaugeProgress(HASH, 1).hard() == 20, "Each LN mode has its own record");
        check(rows(history, "SELECT outcome, hard FROM scoredatalog ORDER BY rowid").equals(List.of("FAILED,40", "INTERRUPTED,70",
                "INPUT_LOST,null", "ERROR,null", "FAILED,null", "FAILED,null", "FAILED,20")), "History of the other rule");
        check(new ScoreDatabaseAccessor(profile.resolve("score.db").toString()).getGaugeProgress(HASH, 0) == null, "Rules do not share records");
        check(data.readRuleBest(SecondaryScoringRule.LR2, HASH, 0).getPlaycount() == 2, "Interrupted runs still do not count as plays");
    }

    private static ScoreData score(GaugeProgress progress, int assist) {
        var score = new ScoreData(Mode.BEAT_7K);
        score.setSha256(HASH);
        score.setNotes(100);
        score.setPassnotes(60);
        score.setEpg(50);
        score.setMinbp(50);
        score.setClear(ClearType.Failed.id);
        score.setAssist(assist);
        score.setGaugeProgress(progress);
        return score;
    }

    private static ScoreAttempt attempt(ScoreOutcome outcome, int mode, int assist, int hard) {
        return new ScoreAttempt(HASH, mode, outcome, 100, hard, 10, 50, ClearType.Failed, 3, 0,
                List.of(hard, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0))
                .withMetadata(score(new GaugeProgress(100, null, null, null, hard, null, null), assist));
    }

    private static Config config(Path root) {
        var config = new Config();
        config.setPlayerpath(root.toString());
        config.setPlayername("test");
        return config;
    }

    private static void execute(Path file, String sql) throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static long longValue(Path file, String sql) throws Exception {
        return Long.parseLong(rows(file, sql).get(0));
    }

    private static List<String> rows(Path file, String sql) throws Exception {
        var result = new java.util.ArrayList<String>();
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + file); var statement = connection.createStatement();
                var rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                var row = new java.util.StringJoiner(",");
                for (int i = 1; i <= rows.getMetaData().getColumnCount(); i++) row.add(String.valueOf(rows.getObject(i)));
                result.add(row.toString());
            }
        }
        return result;
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

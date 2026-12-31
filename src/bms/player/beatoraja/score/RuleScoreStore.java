package bms.player.beatoraja.score;

import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.ScoreData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.handlers.ScalarHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import bms.player.beatoraja.score.PlayDataAccessor.ScoreAttempt;
import bms.player.beatoraja.score.PlayDataAccessor.ScoreOutcome;

/** Coordinates the standard score accessors across attached, rule-specific SQLite files. */
final class RuleScoreStore {
	private static final String LR2_MIGRATION = "score-lunaticrave2.db:v1";
	private static final String[] JUDGMENT_COLUMNS = {
			"epg", "lpg", "egr", "lgr", "egd", "lgd", "ebd", "lbd", "epr", "lpr", "ems", "lms"
	};

	private final ScoreDatabaseAccessor scores;
	private final ScoreLogDatabaseAccessor bestLog;
	private final ScoreDataLogDatabaseAccessor history;
	private final Path bestLogPath;
	private final Path historyPath;
	private final SQLiteDataSource source;
	private final QueryRunner query = new QueryRunner();

	RuleScoreStore(Path profile, String suffix) throws SQLException, ClassNotFoundException {
		var scorePath = profile.resolve("score" + suffix + ".db");
		bestLogPath = profile.resolve("scorelog" + suffix + ".db");
		historyPath = profile.resolve("scoredatalog" + suffix + ".db");
		scores = new ScoreDatabaseAccessor(scorePath.toString());
		scores.createTable();
		bestLog = new ScoreLogDatabaseAccessor(bestLogPath.toString());
		history = new ScoreDataLogDatabaseAccessor(historyPath.toString());
		history.createAttemptColumns();
		var config = new SQLiteConfig();
		config.setBusyTimeout(1_000);
		config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
		source = new SQLiteDataSource(config);
		source.setUrl("jdbc:sqlite:" + scorePath);
		try (var connection = source.getConnection()) {
			query.update(connection, """
					CREATE TABLE IF NOT EXISTS native_score (
					sha256 TEXT NOT NULL, mode INTEGER NOT NULL, native_score INTEGER NOT NULL,
					native_max_score INTEGER NOT NULL, PRIMARY KEY (sha256, mode))
					""");
		}
	}

	ScoreData readBest(String sha256, int mode) throws SQLException {
		try (var connection = source.getConnection()) {
			var best = scores.getScoreData(connection, sha256, mode);
			readNativeScore(connection, best);
			if (best != null) best.setGaugeProgress(scores.getGaugeProgress(sha256, mode));
			return best;
		}
	}

	private void readNativeScore(Connection connection, ScoreData score) throws SQLException {
		if (score == null) return;
		try (var statement = connection.prepareStatement("SELECT native_score, native_max_score FROM native_score WHERE sha256 = ? AND mode = ?")) {
			statement.setString(1, score.getSha256());
			statement.setInt(2, score.getMode());
			try (var rows = statement.executeQuery()) {
				if (rows.next()) {
					score.setNativeScore(rows.getInt(1));
					score.setNativeMaxScore(rows.getInt(2));
				}
			}
		}
	}

	void write(ScoreAttempt attempt, boolean allowed) throws SQLException {
		inTransaction(null, connection -> save(connection, attempt, allowed, System.currentTimeMillis() / 1000));
	}

	void importLegacyLr2(Path legacy) throws SQLException {
		if (!Files.exists(legacy)) return;
		inTransaction(legacy, connection -> {
			query.update(connection, "CREATE TABLE IF NOT EXISTS main.score_store_migration (id TEXT PRIMARY KEY)");
			if (query.update(connection, "INSERT OR IGNORE INTO main.score_store_migration VALUES (?)", LR2_MIGRATION) == 0) {
				return;
			}
			// The old database wrote the history and aggregate together. Replaying eligible rows
			// in order reconstructs the aggregate and also provides the new best-update log.
			try (var statement = connection.createStatement();
				 var rows = statement.executeQuery("SELECT * FROM legacy.play_history ORDER BY id")) {
				while (rows.next()) {
					save(connection, legacyAttempt(rows), rows.getInt("best_eligible") != 0, rows.getLong("played_at"));
				}
			}
		});
	}

	private static ScoreAttempt legacyAttempt(ResultSet row) throws SQLException {
		var counts = new ArrayList<Integer>(12);
		for (String column : JUDGMENT_COLUMNS) counts.add(row.getInt(column));
		try {
			return new ScoreAttempt(row.getString("sha256"), row.getInt("mode"),
					ScoreOutcome.valueOf(row.getString("outcome")), row.getInt("notes"), row.getInt("passed"),
					row.getInt("combo"), row.getInt("minbp"), ClearType.getClearTypeByID(row.getInt("clear")),
					row.getInt("gauge"), row.getFloat("gauge_value"), counts);
		} catch (IllegalArgumentException | NullPointerException e) {
			throw new SQLException("Invalid entry in legacy LR2 history", e);
		}
	}

	private void save(Connection connection, ScoreAttempt attempt, boolean allowed, long date) throws SQLException {
		boolean eligible = allowed && attempt.canUpdateBest();
		var score = attempt.toScoreData(null);
		score.setDate(date);
		// How far the gauges got is known even when the run was cut short, for example by the primary rule closing.
		var progress = PlayDataAccessor.recordableProgress(score, allowed && attempt.hasReliableJudgments());
		scores.updateGaugeProgress(connection, score.getSha256(), score.getMode(), progress, date);
		if (eligible) {
			var best = scores.getScoreData(connection, score.getSha256(), score.getMode());
			readNativeScore(connection, best);
			if (best == null) {
				best = new ScoreData();
				best.setSha256(score.getSha256());
				best.setMode(score.getMode());
			}
			var diff = PlayDataAccessor.updateScore(best, score, score.getSha256(), true);
			var trophies = ScoreTrophies.forAttempt(score);
			best.setTrophy(ScoreTrophies.merge(best.getTrophy(), trophies));
			score.setTrophy(ScoreTrophies.merge(null, trophies));
			best.setPlaycount(best.getPlaycount() + 1);
			if (score.getClear() > ClearType.Failed.id) best.setClearcount(best.getClearcount() + 1);
			best.setDate(Math.max(best.getDate(), date));
			best.setScorehash(PlayDataAccessor.getScoreHash(best));
			scores.setScoreData(connection, best);
			if (best.getNativeScore() >= 0) {
				query.update(connection, "INSERT OR REPLACE INTO main.native_score VALUES (?, ?, ?, ?)",
						best.getSha256(), best.getMode(), best.getNativeScore(), best.getNativeMaxScore());
			}
			if (diff.getSha256() != null) {
				diff.setDate(date);
				diff.setMode(score.getMode());
				bestLog.setScoreLog(connection, diff);
			}
			score.setPlaycount(best.getPlaycount());
			score.setClearcount(best.getClearcount());
		}
		score.setScorehash(PlayDataAccessor.getScoreHash(score));
		history.setScoreDataLog(connection, score, attempt, eligible, progress);
	}

	private void inTransaction(Path legacy, Transaction action) throws SQLException {
		try (var connection = source.getConnection()) {
			query.update(connection, "ATTACH DATABASE ? AS bestlog", bestLogPath.toString());
			query.update(connection, "ATTACH DATABASE ? AS history", historyPath.toString());
			if (legacy != null) {
				query.update(connection, "ATTACH DATABASE ? AS legacy", legacy.toUri().toASCIIString() + "?mode=ro");
			}
			// SQLite only guarantees an atomic commit across files with a disk-backed main
			// database and rollback journals, not WAL.
			for (String schema : new String[]{"main", "bestlog", "history"}) {
				var mode = query.query(connection, "PRAGMA " + schema + ".journal_mode=DELETE", new ScalarHandler<String>());
				if (!"delete".equalsIgnoreCase(mode)) throw new SQLException("Could not enable rollback journal for " + schema);
				query.update(connection, "PRAGMA " + schema + ".synchronous=FULL");
			}
			connection.setAutoCommit(false);
			try {
				action.run(connection);
				connection.commit();
			} catch (SQLException | RuntimeException e) {
				try {
					connection.rollback();
				} catch (SQLException rollback) {
					e.addSuppressed(rollback);
				}
				throw e;
			}
		}
	}

	@FunctionalInterface
	private interface Transaction {
		void run(Connection connection) throws SQLException;
	}
}

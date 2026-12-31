package bms.player.beatoraja.score;

import bms.player.beatoraja.util.SQLiteDatabaseAccessor.Column;
import bms.player.beatoraja.util.SQLiteDatabaseAccessor.Table;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

/**
 * 譜面ごとの {@link GaugeProgress} の自己最高を、スコアと同じファイルの別の表に持つ。
 * score 表は行ごと置き換えて保存するので、列を足すと、その列を知らない版が保存したときに記録が消える。
 *
 * Keeps the best {@link GaugeProgress} of each chart in its own table next to the scores. The score table is saved by
 * replacing whole rows, so a version that does not know an added column would erase it.
 */
final class GaugeProgressStore {

	static final Table TABLE = new Table("gauge_progress",
			new Column("sha256", "TEXT", 1, 1),
			new Column("mode", "INTEGER", 1, 1),
			new Column("notes", "INTEGER"),
			new Column("assist_easy", "REAL"),
			new Column("easy", "REAL"),
			new Column("normal", "REAL"),
			new Column("hard", "INTEGER"),
			new Column("exhard", "INTEGER"),
			new Column("possible_clear", "INTEGER"),
			new Column("date", "INTEGER"));

	private static final String[] BESTS = {"assist_easy", "easy", "normal", "hard", "exhard", "possible_clear"};

	private static final String UPSERT = createUpsert();

	private GaugeProgressStore() {
	}

	/** 項目ごとに良いほうを残し、どれも伸びていなければ行を変えない。 / Keeps the better value of each item, and leaves the row alone when none improved. */
	private static String createUpsert() {
		var set = new StringBuilder("notes = excluded.notes, date = excluded.date");
		var improved = new StringBuilder();
		for (String column : BESTS) {
			// 2引数の MAX は、片方が NULL だと NULL になる。 / MAX of two values is NULL when either one is.
			set.append(", ").append(column).append(" = COALESCE(MAX(").append(column).append(", excluded.").append(column)
					.append("), ").append(column).append(", excluded.").append(column).append(")");
			improved.append(improved.isEmpty() ? "" : " OR ")
					.append("excluded.").append(column).append(" > COALESCE(").append(column).append(", -1)");
		}
		return "INSERT INTO main.gauge_progress (sha256, mode, notes, " + String.join(", ", BESTS) + ", date)"
				+ " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT(sha256, mode) DO UPDATE SET " + set + " WHERE " + improved;
	}

	static void save(QueryRunner qr, Connection connection, String sha256, int mode, GaugeProgress progress, long date)
			throws SQLException {
		qr.update(connection, UPSERT, sha256, mode, progress.notes(), progress.assistEasy(), progress.easy(), progress.normal(),
				progress.hard(), progress.exhard(), progress.possibleClear(), date);
	}

	/** @return 記録がなければ null / null without a record */
	static GaugeProgress read(QueryRunner qr, String sha256, int mode) throws SQLException {
		return qr.query("SELECT * FROM gauge_progress WHERE sha256 = ? AND mode = ?", rows -> rows.next() ? toProgress(rows) : null,
				sha256, mode);
	}

	/** 読んだ記録を、譜面の sha256 から引ける形で result に入れる。 / Puts the records read into result by chart. */
	static ResultSetHandler<List<Void>> collectInto(Map<String, GaugeProgress> result) {
		return rows -> {
			while (rows.next()) result.put(rows.getString("sha256"), toProgress(rows));
			return List.of();
		};
	}

	private static GaugeProgress toProgress(ResultSet rows) throws SQLException {
		return new GaugeProgress(rows.getInt("notes"), getFloat(rows, "assist_easy"), getFloat(rows, "easy"), getFloat(rows, "normal"),
				getInteger(rows, "hard"), getInteger(rows, "exhard"), getInteger(rows, "possible_clear"));
	}

	private static Float getFloat(ResultSet rows, String column) throws SQLException {
		float value = rows.getFloat(column);
		return rows.wasNull() ? null : value;
	}

	private static Integer getInteger(ResultSet rows, String column) throws SQLException {
		int value = rows.getInt(column);
		return rows.wasNull() ? null : value;
	}
}

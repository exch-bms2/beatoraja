package bms.player.beatoraja.score;

import bms.model.Mode;
import bms.player.beatoraja.play.SecondaryScoringRule;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.ASSISTEASY;
import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.EXHARD;
import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.HARD;

/**
 * {@link NextClear} と {@link GaugeProgress} を、フォルダの SQL から score 表の列として使えるようにする。
 *
 * Offers {@link NextClear} and {@link GaugeProgress} to folder SQL as columns of the score table.
 */
public final class NextClearSql {

	private static final String[] GAUGES = {"assist_easy", "easy", "normal", "hard", "exhard"};

	private NextClearSql() {
	}

	/**
	 * スコアの別名を s、ゲージの記録の別名を g として、足す列を作る。
	 *
	 * @param song   譜面のモードを読む song 表 / song table to read the chart mode from
	 * @return ", " で始まる列の並び / columns starting with ", "
	 */
	public static String columns(SecondaryScoringRule rule, String song) {
		return ", g.assist_easy, g.easy, g.normal, g.hard, g.exhard, g.possible_clear, "
				+ clear(rule) + " AS next_clear, " + rate(rule, song) + " AS next_clear_rate";
	}

	/** ゲージの記録がない版のデータベースでも、列は NULL として使える。 / The columns are NULL for a database without the records. */
	public static String join(Statement statement, String schema) throws SQLException {
		boolean exists;
		try (var rows = statement.executeQuery("SELECT 1 FROM " + schema + ".sqlite_master WHERE type = 'table' AND name = 'gauge_progress'")) {
			exists = rows.next();
		}
		return " LEFT JOIN " + (exists ? schema + ".gauge_progress g ON g.sha256 = s.sha256 AND g.mode = s.mode"
				: "(SELECT NULL AS notes, NULL AS assist_easy, NULL AS easy, NULL AS normal, NULL AS hard, NULL AS exhard, NULL AS possible_clear) g ON 0");
	}

	private static String clear(SecondaryScoringRule rule) {
		if (!NextClear.supports(rule)) return "NULL";
		var sql = new StringBuilder("CASE WHEN s.clear <= 0 THEN NULL WHEN g.possible_clear > s.clear THEN g.possible_clear");
		for (int gauge = ASSISTEASY; gauge <= EXHARD; gauge++) {
			if (NextClear.hasGauge(rule, gauge)) {
				sql.append(" WHEN s.clear < ").append(NextClear.clearOf(gauge)).append(" THEN ").append(NextClear.clearOf(gauge));
			}
		}
		return sql.append(" END").toString();
	}

	private static String rate(SecondaryScoringRule rule, String song) {
		if (!NextClear.supports(rule)) return "NULL";
		var sql = new StringBuilder("CASE WHEN s.clear <= 0 THEN NULL WHEN g.possible_clear > s.clear THEN 1.0");
		for (int gauge = ASSISTEASY; gauge <= EXHARD; gauge++) {
			if (!NextClear.hasGauge(rule, gauge)) continue;
			sql.append(" WHEN s.clear < ").append(NextClear.clearOf(gauge)).append(" THEN MIN(g.").append(GAUGES[gauge]).append(" * 1.0 / ")
					.append(gauge >= HARD ? "NULLIF(g.notes, 0)" : border(rule, gauge, song)).append(", ").append(NextClear.MAX_UNREADY_RATE).append(")");
		}
		return sql.append(" END").toString();
	}

	private static String border(SecondaryScoringRule rule, int gauge, String song) {
		final double standard = NextClear.border(rule, null, gauge);
		var others = new LinkedHashMap<Integer, Double>();
		for (Mode mode : Mode.values()) {
			double border = NextClear.border(rule, mode, gauge);
			if (border != standard) others.put(mode.id, border);
		}
		if (others.isEmpty()) return String.valueOf(standard);
		var sql = new StringBuilder("CASE (SELECT c.mode FROM " + song + " c WHERE c.sha256 = s.sha256 LIMIT 1)");
		others.forEach((mode, border) -> sql.append(" WHEN ").append(mode).append(" THEN ").append(border));
		return sql.append(" ELSE ").append(standard).append(" END").toString();
	}
}

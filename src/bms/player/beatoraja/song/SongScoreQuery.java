package bms.player.beatoraja.song;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.score.NextClearSql;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

/**
 * スコア、スコアログ、譜面情報のデータベースをまたいで、SQL の条件で楽曲を探す。
 *
 * Finds songs with an SQL condition across the score, score log and chart information databases.
 */
final class SongScoreQuery {

	private final QueryRunner qr;

	private final ResultSetHandler<List<SongData>> songhandler;

	private final SongReviewStore reviews;

	SongScoreQuery(QueryRunner qr, ResultSetHandler<List<SongData>> songhandler, SongReviewStore reviews) {
		this.qr = qr;
		this.songhandler = songhandler;
		this.reviews = reviews;
	}

	/**
	 * @param lnmode   未定義 LN の扱い。null なら、すべてのモードのスコアを対象にする / null searches the scores of every mode
	 * @param sources  判定方式ごとのスコア。null なら score と scorelog だけを使う / scores per rule, or null for score and scorelog only
	 * @param rules    譜面ごとの判定方式 / rule of each chart
	 * @param modes    譜面ごとのモード。null でもよい / mode of each chart, may be null
	 * @param resolver rules と modes の代わりに、譜面から決める。null でもよい / decides both from the chart instead, may be null
	 */
	SongData[] query(String sql, String score, String scorelog, String info, Integer lnmode,
			List<SongDatabaseAccessor.ScoringSource> sources, Map<String, String> rules, Map<String, Integer> modes,
			SongDatabaseAccessor.ScoringTargetResolver resolver) {
		try (Connection connection = qr.getDataSource().getConnection(); Statement stmt = connection.createStatement()) {
			stmt.execute("ATTACH DATABASE '" + score.replace("'", "''") + "' as scoredb");
			stmt.execute("ATTACH DATABASE '" + scorelog.replace("'", "''") + "' as scorelogdb");
			if (sources != null) {
				for (int i = 1; i < sources.size(); i++) {
					var source = sources.get(i);
					stmt.execute("ATTACH DATABASE '" + source.score().replace("'", "''") + "' AS rule_score" + i);
					stmt.execute("ATTACH DATABASE '" + source.scorelog().replace("'", "''") + "' AS rule_log" + i);
				}
				boolean anyNullMode = populatePrimaryRules(connection, stmt, sources, rules, modes, resolver);
				String modeCondition = anyNullMode
						? "COALESCE(r.mode, CASE WHEN EXISTS (SELECT 1 FROM main.song c WHERE c.sha256 = s.sha256 AND (c.feature & "
								+ SongData.FEATURE_UNDEFINEDLN + ") != 0) THEN " + lnmode + " ELSE 0 END)"
						: "r.mode";
				var scores = new ArrayList<String>();
				var logs = new ArrayList<String>();
				for (int i = 0; i < sources.size(); i++) {
					var source = sources.get(i);
					String scoreSchema = i == 0 ? "scoredb" : "rule_score" + i;
					String logSchema = i == 0 ? "scorelogdb" : "rule_log" + i;
					String filter = " JOIN primary_rules r ON r.sha256 = s.sha256 AND r.rule = '" + source.rule().replace("'", "''")
							+ "' WHERE s.mode = " + modeCondition;
					String ex = "(s.epg * 2 + s.lpg * 2 + s.egr + s.lgr)";
					String nativeJoin = source.rule().equals("beatoraja") ? "" : " LEFT JOIN " + scoreSchema + ".native_score n ON n.sha256 = s.sha256 AND n.mode = s.mode";
					String points = source.rule().equals("beatoraja") ? ex : "COALESCE(n.native_score, " + ex + ")";
					String maximum = source.rule().equals("beatoraja") ? "s.notes * 2" : "COALESCE(n.native_max_score, s.notes * 2)";
					scores.add("SELECT s.*, " + points + " AS rule_score, " + maximum + " AS rule_max_score"
							+ NextClearSql.columns(SecondaryScoringRule.byId(source.rule()), "main.song") + " FROM " + scoreSchema + ".score s"
							+ NextClearSql.join(stmt, scoreSchema) + nativeJoin + filter);
					logs.add("SELECT s.* FROM " + logSchema + ".scorelog s" + filter);
				}
				stmt.execute("CREATE TEMP VIEW score AS " + String.join(" UNION ALL ", scores));
				stmt.execute("CREATE TEMP VIEW scorelog AS " + String.join(" UNION ALL ", logs));
			} else {
				String filter = lnmode == null ? "" : " WHERE s.mode = CASE WHEN EXISTS (SELECT 1 FROM main.song c WHERE c.sha256 = s.sha256 AND (c.feature & "
						+ SongData.FEATURE_UNDEFINEDLN + ") != 0) THEN " + lnmode + " ELSE 0 END";
				stmt.execute("CREATE TEMP VIEW score AS SELECT s.*" + NextClearSql.columns(SecondaryScoringRule.BEATORAJA, "main.song")
						+ " FROM scoredb.score s" + NextClearSql.join(stmt, "scoredb") + filter);
				stmt.execute("CREATE TEMP VIEW scorelog AS SELECT s.* FROM scorelogdb.scorelog s" + filter);
			}
			if (reviews.isEnabled()) {
				stmt.execute("ATTACH DATABASE '" + reviews.path() + "' as reviewdb");
			}
			List<SongData> m;
			String songSource = reviews.songSource();

			if(info != null) {
				stmt.execute("ATTACH DATABASE '" + info + "' as infodb");
				String s = "SELECT DISTINCT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
						+ "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
						+ " FROM " + songSource + " AS song INNER JOIN (information LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON information.sha256 = score.sha256) "
						+ "ON song.sha256 = information.sha256 WHERE " + sql;
				ResultSet rs = stmt.executeQuery(s);
				m = songhandler.handle(rs);
//				System.out.println(s + " -> result : " + m.size());
			} else {
				String s = "SELECT DISTINCT md5, song.sha256 AS sha256, title, subtitle, genre, artist, subartist,path,folder,stagefile,banner,backbmp,parent,song.level AS level,difficulty,"
						+ "maxbpm,minbpm,song.mode AS mode, judge, feature, content, song.date AS date, favorite, song.notes AS notes, adddate, preview, length, charthash"
						+ " FROM " + songSource + " AS song LEFT OUTER JOIN (score LEFT OUTER JOIN scorelog ON score.sha256 = scorelog.sha256) ON song.sha256 = score.sha256 WHERE " + sql;
				ResultSet rs = stmt.executeQuery(s);
				m = songhandler.handle(rs);
			}
			return reviews.toSongDatas(m);
		} catch(Throwable e) {
			e.printStackTrace();			
		}

		return SongData.EMPTY;

	}

	private boolean populatePrimaryRules(Connection connection, Statement stmt, List<SongDatabaseAccessor.ScoringSource> sources,
			Map<String, String> rules, Map<String, Integer> modes,
			SongDatabaseAccessor.ScoringTargetResolver resolver) throws SQLException {
		stmt.execute("CREATE TEMP TABLE primary_rules (sha256 TEXT PRIMARY KEY, rule TEXT NOT NULL, mode INTEGER)");
		boolean anyNullMode = false;
		boolean prevAutoCommit = connection.getAutoCommit();
		if (prevAutoCommit) {
			connection.setAutoCommit(false);
		}
		try (var insert = connection.prepareStatement("INSERT INTO primary_rules VALUES (?, ?, ?)")) {
			boolean hasRows = false;
			if (resolver != null) {
				var candidateUnions = new ArrayList<String>(sources.size() * 2);
				for (int i = 0; i < sources.size(); i++) {
					String scoreSchema = i == 0 ? "scoredb" : "rule_score" + i;
					String logSchema = i == 0 ? "scorelogdb" : "rule_log" + i;
					candidateUnions.add("SELECT sha256 FROM " + scoreSchema + ".score");
					candidateUnions.add("SELECT sha256 FROM " + logSchema + ".scorelog");
				}
				String candidateSql = "SELECT sha256, mode, feature, path FROM song WHERE sha256 IN ("
						+ String.join(" UNION ", candidateUnions) + ") GROUP BY sha256";
				try (Statement candStmt = connection.createStatement(); ResultSet rs = candStmt.executeQuery(candidateSql)) {
					while (rs.next()) {
						SongData song = new SongData();
						song.setSha256(rs.getString(1));
						song.setMode(rs.getInt(2));
						song.setFeature(rs.getInt(3));
						song.setPath(rs.getString(4));
						var target = resolver.resolve(song);
						insert.setString(1, song.getSha256());
						insert.setString(2, target.rule());
						insert.setInt(3, target.mode());
						insert.addBatch();
						hasRows = true;
					}
				}
			} else if (rules != null) {
				for (var entry : rules.entrySet()) {
					Integer mode = modes != null ? modes.get(entry.getKey()) : null;
					if (mode == null) {
						anyNullMode = true;
					}
					insert.setString(1, entry.getKey());
					insert.setString(2, entry.getValue());
					insert.setObject(3, mode);
					insert.addBatch();
					hasRows = true;
				}
			}
			if (hasRows) {
				insert.executeBatch();
			}
			if (prevAutoCommit) {
				connection.commit();
			}
		} catch (Throwable t) {
			if (prevAutoCommit) {
				try {
					connection.rollback();
				} catch (SQLException ignored) {
				}
			}
			throw t;
		} finally {
			if (prevAutoCommit) {
				try {
					connection.setAutoCommit(true);
				} catch (SQLException ignored) {
				}
			}
		}
		return anyNullMode;
	}
}

package bms.player.beatoraja.util;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.handlers.ScalarHandler;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteConnection;
import org.sqlite.SQLiteDataSource;

/** Pooled connections are reused only in a clean state and never shared while borrowed. */
public final class PooledSQLiteDataSourceTest {

	private PooledSQLiteDataSourceTest() {
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("pooled-sqlite");
		Path db = dir.resolve("test.db");
		Path other = dir.resolve("other.db");
		try {
			SQLiteDataSource source = new SQLiteDataSource(new SQLiteConfig());
			source.setUrl("jdbc:sqlite:" + db);
			PooledSQLiteDataSource pool = new PooledSQLiteDataSource(source);
			QueryRunner qr = new QueryRunner(pool);
			qr.update("CREATE TABLE t (v INTEGER)");

			reuse(pool, qr);
			rollbackOnReturn(pool, qr);
			statefulConnectionsAreClosed(pool, other);
			forgottenStatementsAreClosed(pool);
			idleLimit(pool);
			closedProxyRejectsUse(pool);

			pool.close();
			check(pool.idleCount() == 0, "close() closes idle connections");
			Connection late = pool.getConnection();
			late.close();
			check(pool.idleCount() == 0, "connections returned after close() are closed");
		} finally {
			Files.deleteIfExists(db);
			Files.deleteIfExists(other);
			Files.deleteIfExists(dir);
		}
		System.out.println("PooledSQLiteDataSourceTest passed");
	}

	private static SQLiteConnection real(Connection connection) throws SQLException {
		return connection.unwrap(SQLiteConnection.class);
	}

	private static void reuse(PooledSQLiteDataSource pool, QueryRunner qr) throws Exception {
		qr.update("INSERT INTO t VALUES (1)");
		check(pool.idleCount() == 1, "QueryRunner returns its connection to the pool");
		SQLiteConnection first;
		try (Connection c = pool.getConnection()) {
			first = real(c);
		}
		try (Connection c = pool.getConnection()) {
			check(real(c) == first, "the returned connection is handed out again");
		}
		Number count = qr.query("SELECT COUNT(*) FROM t", new ScalarHandler<>());
		check(count.intValue() == 1, "queries work on a reused connection");
	}

	private static void rollbackOnReturn(PooledSQLiteDataSource pool, QueryRunner qr) throws Exception {
		try (Connection c = pool.getConnection()) {
			c.setAutoCommit(false);
			try (Statement s = c.createStatement()) {
				s.executeUpdate("INSERT INTO t VALUES (2)");
			}
			// commit せずに返す / returned without commit
		}
		Number count = qr.query("SELECT COUNT(*) FROM t WHERE v = 2", new ScalarHandler<>());
		check(count.intValue() == 0, "uncommitted changes are rolled back on return");
		try (Connection c = pool.getConnection()) {
			check(c.getAutoCommit(), "autoCommit is restored on return");
		}
		try (Connection c = pool.getConnection()) {
			c.setAutoCommit(false);
			try (Statement s = c.createStatement()) {
				s.executeUpdate("INSERT INTO t VALUES (3)");
			}
			c.commit();
		}
		count = qr.query("SELECT COUNT(*) FROM t WHERE v = 3", new ScalarHandler<>());
		check(count.intValue() == 1, "committed changes stay");
	}

	private static void statefulConnectionsAreClosed(PooledSQLiteDataSource pool, Path other) throws Exception {
		check(PooledSQLiteDataSource.isStateful("ATTACH DATABASE 'x' AS y"), "ATTACH is stateful");
		check(PooledSQLiteDataSource.isStateful("  create temp view v AS SELECT 1"), "CREATE TEMP is stateful");
		check(PooledSQLiteDataSource.isStateful("PRAGMA journal_mode=DELETE"), "other PRAGMAs are stateful");
		check(!PooledSQLiteDataSource.isStateful("PRAGMA table_info('song')"), "PRAGMA table_info is not");
		check(!PooledSQLiteDataSource.isStateful("SELECT * FROM t"), "plain queries are not");

		int before = pool.idleCount();
		SQLiteConnection attached;
		try (Connection c = pool.getConnection(); Statement s = c.createStatement()) {
			attached = real(c);
			s.execute("ATTACH DATABASE '" + other + "' AS otherdb");
			s.execute("CREATE TEMP TABLE scratch (v INTEGER)");
		}
		check(attached.isClosed(), "a connection that ran ATTACH is closed, not pooled");
		check(pool.idleCount() <= before, "it does not join the idle connections");
		// 次の接続は新しいので、同じ別名で再び ATTACH できる / the next connection is fresh, so the alias is free again
		try (Connection c = pool.getConnection(); Statement s = c.createStatement()) {
			s.execute("ATTACH DATABASE '" + other + "' AS otherdb");
		}
		SQLiteConnection prepared;
		try (Connection c = pool.getConnection(); PreparedStatement p = c.prepareStatement("CREATE TEMP TABLE x (v INTEGER)")) {
			prepared = real(c);
			p.execute();
		}
		check(prepared.isClosed(), "a prepared CREATE TEMP also keeps the connection out of the pool");
		SQLiteConnection info;
		try (Connection c = pool.getConnection(); Statement s = c.createStatement(); ResultSet r = s.executeQuery("PRAGMA table_info('t')")) {
			info = real(c);
			check(r.next(), "table_info returns columns");
		}
		check(!info.isClosed(), "PRAGMA table_info keeps the connection reusable");
	}

	private static void forgottenStatementsAreClosed(PooledSQLiteDataSource pool) throws Exception {
		PreparedStatement leaked;
		Statement leakedPlain;
		try (Connection c = pool.getConnection()) {
			leaked = c.prepareStatement("SELECT v FROM t");
			leaked.executeQuery();
			leakedPlain = c.createStatement();
		}
		check(leaked.isClosed(), "a prepared statement left open is closed on return");
		check(leakedPlain.isClosed(), "a plain statement left open is closed on return");
		try (Connection c = pool.getConnection()) {
			for (int i = 0; i < 200; i++) {
				try (PreparedStatement p = c.prepareStatement("SELECT ?")) {
					p.setInt(1, i);
					p.executeQuery().close();
				}
			}
		}
	}

	private static void idleLimit(PooledSQLiteDataSource pool) throws Exception {
		Connection a = pool.getConnection(), b = pool.getConnection(), c = pool.getConnection();
		check(real(a) != real(b) && real(b) != real(c), "concurrent borrowers get separate connections");
		SQLiteConnection third = real(c);
		a.close();
		b.close();
		c.close();
		check(pool.idleCount() == PooledSQLiteDataSource.MAX_IDLE, "at most MAX_IDLE connections stay open");
		check(third.isClosed(), "returns past the limit are closed");
	}

	private static void closedProxyRejectsUse(PooledSQLiteDataSource pool) throws Exception {
		Connection c = pool.getConnection();
		c.close();
		c.close();
		check(c.isClosed(), "a returned connection reports closed");
		try {
			c.createStatement();
			throw new AssertionError("a returned connection must not be usable");
		} catch (SQLException expected) {
		}
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

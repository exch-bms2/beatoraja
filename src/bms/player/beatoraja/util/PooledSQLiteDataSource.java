package bms.player.beatoraja.util;

import java.io.PrintWriter;
import java.lang.ref.Cleaner;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.sqlite.SQLiteDataSource;

/**
 * 使い終わった SQLite の接続を数本だけ取っておき、次の getConnection で使い回す DataSource。
 * 以前は QueryRunner がクエリのたびに接続を開いて閉じており、ファイルを開いてスキーマを読み、PRAGMA を設定し直していた
 * (songdata.db の 1 件の検索で 0.41 ms → 使い回しで 0.08 ms)。
 *
 * <ul>
 * <li>接続は借りた人だけが使う(共有しない)。別スレッドの autoCommit やトランザクションが混ざらない。</li>
 * <li>close() で返す。進行中のトランザクションは巻き戻し、autoCommit を戻し、閉じ忘れた Statement を閉じる。</li>
 * <li>ATTACH・DETACH・CREATE TEMP・table_info 以外の PRAGMA を実行した接続は、状態が残るので使い回さずに本当に閉じる。</li>
 * <li>この DataSource が使われなくなったら、残っている接続を閉じる。</li>
 * </ul>
 *
 * A DataSource that keeps a few released SQLite connections and hands them out again. QueryRunner used to open and close
 * a connection for every query, reopening the file, reading the schema and reapplying PRAGMAs (one songdata.db lookup:
 * 0.41 ms, 0.08 ms with reuse). A connection is used by one borrower at a time; close() returns it after rolling back an
 * open transaction, restoring autoCommit and closing forgotten statements. Connections that ran ATTACH, DETACH,
 * CREATE TEMP or a PRAGMA other than table_info keep that state, so they are really closed instead. Idle connections are
 * closed when the data source becomes unreachable or close() is called.
 */
public final class PooledSQLiteDataSource implements DataSource, AutoCloseable {

	static final int MAX_IDLE = 2;
	private static final int PRUNE_AT = 64;
	private static final Cleaner CLEANER = Cleaner.create();
	private static final Pattern STATEFUL_SQL = Pattern.compile(
			"^\\s*(ATTACH|DETACH|CREATE\\s+TEMP|PRAGMA\\s+(?!(\\w+\\.)?table_info))", Pattern.CASE_INSENSITIVE);

	private final SQLiteDataSource source;
	private final Idle idle = new Idle();
	private final Cleaner.Cleanable cleanable;

	public PooledSQLiteDataSource(SQLiteDataSource source) {
		this.source = source;
		this.cleanable = CLEANER.register(this, idle);
	}

	/** 開いたまま待っている接続の数(テスト用)。 / Number of idle open connections (for tests). */
	int idleCount() {
		synchronized (idle) {
			return idle.connections.size();
		}
	}

	static boolean isStateful(String sql) {
		return sql != null && STATEFUL_SQL.matcher(sql).find();
	}

	@Override
	public Connection getConnection() throws SQLException {
		Connection real = null;
		synchronized (idle) {
			while (real == null && !idle.connections.isEmpty()) {
				Connection candidate = idle.connections.pollFirst();
				if (!candidate.isClosed()) {
					real = candidate;
				}
			}
		}
		if (real == null) {
			real = source.getConnection();
		}
		return wrap(real);
	}

	@Override
	public Connection getConnection(String username, String password) throws SQLException {
		return getConnection();
	}

	/** 待っている接続をすべて閉じる。以後に返された接続も閉じる。 / Closes idle connections; later returns are closed too. */
	@Override
	public void close() {
		cleanable.clean();
	}

	private Connection wrap(Connection real) {
		Borrowed handler = new Borrowed(real);
		return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class }, handler);
	}

	private void giveBack(Connection real, boolean reusable) {
		if (reusable) {
			synchronized (idle) {
				if (!idle.closed && idle.connections.size() < MAX_IDLE) {
					idle.connections.addLast(real);
					return;
				}
			}
		}
		closeQuietly(real);
	}

	private static boolean isClosedQuietly(Statement statement) {
		try {
			return statement.isClosed();
		} catch (SQLException e) {
			return true;
		}
	}

	private static void closeQuietly(AutoCloseable closeable) {
		try {
			closeable.close();
		} catch (Exception e) {
			Logger.getGlobal().fine("SQLite connection close failed: " + e);
		}
	}

	/** Cleaner から呼ばれるので、PooledSQLiteDataSource 自身を参照しない。 / Run by the Cleaner; must not reference the data source. */
	private static final class Idle implements Runnable {
		final ArrayDeque<Connection> connections = new ArrayDeque<>();
		boolean closed;

		@Override
		public void run() {
			List<Connection> toClose;
			synchronized (this) {
				closed = true;
				toClose = new ArrayList<>(connections);
				connections.clear();
			}
			toClose.forEach(PooledSQLiteDataSource::closeQuietly);
		}
	}

	private final class Borrowed implements InvocationHandler {
		private final Connection real;
		private final List<Statement> statements = new ArrayList<>();
		private boolean released;
		private boolean stateful;

		Borrowed(Connection real) {
			this.real = real;
		}

		@Override
		public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
			final String name = method.getName();
			switch (name) {
			case "close":
				release();
				return null;
			case "isClosed":
				return released || real.isClosed();
			case "equals":
				return proxy == args[0];
			case "hashCode":
				return System.identityHashCode(proxy);
			case "toString":
				return "PooledConnection[" + real + "]";
			default:
				break;
			}
			if (released) {
				throw new SQLException("Connection is closed");
			}
			if (args != null && args.length > 0 && args[0] instanceof String sql
					&& (name.equals("prepareStatement") || name.equals("prepareCall") || name.equals("nativeSQL"))) {
				stateful |= isStateful(sql);
			}
			final Object result;
			try {
				result = method.invoke(real, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
			if (result instanceof Statement statement) {
				synchronized (statements) {
					if (statements.size() >= PRUNE_AT) {
						// 呼び出し側が閉じた Statement を外し、長い更新でも溜め込まない。 / Drop statements the caller closed.
						statements.removeIf(PooledSQLiteDataSource::isClosedQuietly);
					}
					statements.add(statement);
				}
				if (result instanceof PreparedStatement) {
					// SQL は prepare 時に確認済み。値の設定が多いので、そのまま返して呼び出しの負担を増やさない。
					// The SQL was checked when prepared; returned as-is so its many setters pay no proxy cost.
					return result;
				}
				// createStatement の SQL は実行時に分かるので、実行する SQL を確認できるように包む。
				// A plain Statement gets its SQL at execution time, so it is wrapped to inspect it.
				return Proxy.newProxyInstance(Statement.class.getClassLoader(), new Class<?>[] { Statement.class },
						new TrackedStatement(statement, (Connection) proxy));
			}
			return result;
		}

		private void release() {
			if (released) {
				return;
			}
			released = true;
			boolean reusable = !stateful;
			synchronized (statements) {
				for (Statement statement : statements) {
					closeQuietly(statement);
				}
				statements.clear();
			}
			try {
				if (real.isClosed()) {
					return;
				}
				if (!real.getAutoCommit()) {
					// 閉じる前に commit しなかった変更は、従来どおり捨てる。 / Uncommitted changes are discarded, as on a real close.
					real.rollback();
					real.setAutoCommit(true);
				}
			} catch (SQLException e) {
				reusable = false;
			}
			giveBack(real, reusable);
		}

		private final class TrackedStatement implements InvocationHandler {
			private final Statement statement;
			private final Connection connectionProxy;

			TrackedStatement(Statement statement, Connection connectionProxy) {
				this.statement = statement;
				this.connectionProxy = connectionProxy;
			}

			@Override
			public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
				final String name = method.getName();
				if (name.equals("getConnection")) {
					return connectionProxy;
				}
				if (name.equals("equals")) {
					return proxy == args[0];
				}
				if (name.equals("hashCode")) {
					return System.identityHashCode(proxy);
				}
				if (args != null && args.length > 0 && args[0] instanceof String sql && name.startsWith("execute")
						|| name.equals("addBatch") && args != null && args.length == 1 && args[0] instanceof String) {
					stateful |= isStateful((String) args[0]);
				}
				if (name.equals("close")) {
					synchronized (statements) {
						statements.remove(statement);
					}
				}
				try {
					return method.invoke(statement, args);
				} catch (InvocationTargetException e) {
					throw e.getCause();
				}
			}
		}
	}

	@Override
	public PrintWriter getLogWriter() throws SQLException {
		return source.getLogWriter();
	}

	@Override
	public void setLogWriter(PrintWriter out) throws SQLException {
		source.setLogWriter(out);
	}

	@Override
	public void setLoginTimeout(int seconds) throws SQLException {
		source.setLoginTimeout(seconds);
	}

	@Override
	public int getLoginTimeout() throws SQLException {
		return source.getLoginTimeout();
	}

	@Override
	public Logger getParentLogger() throws SQLFeatureNotSupportedException {
		return source.getParentLogger();
	}

	@Override
	public <T> T unwrap(Class<T> type) throws SQLException {
		if (type.isInstance(this)) {
			return type.cast(this);
		}
		return source.unwrap(type);
	}

	@Override
	public boolean isWrapperFor(Class<?> type) throws SQLException {
		return type.isInstance(this) || source.isWrapperFor(type);
	}
}

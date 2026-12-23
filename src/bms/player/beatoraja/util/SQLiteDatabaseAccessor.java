package bms.player.beatoraja.util;

import java.beans.IntrospectionException;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;
import org.apache.commons.dbutils.handlers.MapListHandler;

/**
 * SQLiteデータベースアクセス用抽象クラス
 * 
 * @author exch
 */
public abstract class SQLiteDatabaseAccessor {

	/**
	 * 1 つの SQL に入れるハッシュの数。SQLite は 1,000,000 バイトを超える SQL を拒否する(SHA-256 で約 14,900 件)。
	 * Hashes per statement. SQLite rejects statements over 1,000,000 bytes (about 14,900 SHA-256 values).
	 */
	static final int MAX_HASHES_PER_QUERY = 5000;

	private final ResultSetHandler<List<Column>> columnhandler = new BeanListHandler<Column>(Column.class);

	private final Table[] tables;
	
	public SQLiteDatabaseAccessor(Table... tables) {
		this.tables = tables;
	}

	/**
	 * 指定のカラムを持つテーブルを作成する。 テーブルやカラムが存在しない場合、作成する。
	 * 
	 * @param qr
	 *            QueryRunner
	 * @throws SQLException
	 */
	public void validate(QueryRunner qr) throws SQLException {
		validate(qr, tables);
	}

	protected void validate(QueryRunner qr, Table... tables) throws SQLException {
		for(Table table : tables) {
			List<Column> pk = new ArrayList<Column>();
			if (qr.query("SELECT * FROM sqlite_master WHERE name = ? and type='table';", new MapListHandler(), table.getName())
					.size() == 0) {
				StringBuilder sql = new StringBuilder("CREATE TABLE [" + table.getName() + "] (");
				boolean comma = false;
				for (Column column : table.getColumn()) {
					sql.append(comma ? "," : "").append('[').append(column.getName()).append("] ").append(column.getType())
							.append(column.getNotnull() == 1 ? " NOT NULL" : "").append(column.getDefaultval() != null && column.getDefaultval().length() > 0 ? " DEFAULT " + column.getDefaultval() : "");
					comma = true;
					if (column.getPk() == 1) {
						pk.add(column);
					}
				}

				if (pk.size() > 0) {
					sql.append(",PRIMARY KEY(");
					comma = false;
					for (Column column : pk) {
						sql.append(comma ? "," : "").append(column.getName());
						comma = true;
					}
					sql.append(")");
				}
				sql.append(");");
				qr.update(sql.toString());
			}

			List<Column> adds = new ArrayList<Column>(Arrays.asList(table.getColumn()));
			for (Column songcolumn : qr.query("PRAGMA table_info('" + table.getName() + "');",
					columnhandler)) {
				final String name = (String) songcolumn.getName();
				for (int i = 0; i < adds.size(); i++) {
					if (adds.get(i).getName().equals(name)) {
						adds.remove(i);
						break;
					}
				}
			}
			for (Column add : adds) {
				qr.update("ALTER TABLE " + table.getName() + " ADD COLUMN [" + add.getName() + "] " + add.getType()
						+ (add.getNotnull() == 1 ? " NOT NULL" : "") + (add.getDefaultval() != null && add.getDefaultval().length() > 0 ? " DEFAULT " + add.getDefaultval() : ""));
			}			
		}

	}

	protected void insert(QueryRunner qr, String tablename,
			Object entity) throws SQLException {
		insert(qr, null, tablename, entity);
	}

	protected void insert(QueryRunner qr, Connection con, String tablename,
			Object entity) throws SQLException {
		insert(qr, con, null, tablename, entity);
	}

	protected void insert(QueryRunner qr, Connection con, String schema, String tablename,
			Object entity) throws SQLException {
		Column[] columns = null;
		for(Table table : tables) {
			if(table.getName().equals(tablename)) {
				columns = table.getColumn();
				break;
			}
		}
		if(columns == null) {
			return;
		}
		
		String target = schema == null ? tablename : schema + "." + tablename;
		StringBuilder sql = new StringBuilder("INSERT OR REPLACE INTO " + target + " (");
		boolean comma = false;
		for (Column column : columns) {
			sql.append(comma ? "," : "").append(column.getName());
			comma = true;
		}
		sql.append(") VALUES(");

		Object[] params = new Object[columns.length];
		comma = false;
		for (int i = 0; i < columns.length; i++) {
			sql.append(comma ? ",?" : "?");
			comma = true;

			PropertyDescriptor pd;
			try {
				pd = new PropertyDescriptor(columns[i].getName(), entity.getClass());
				Method getterMethod = pd.getReadMethod();
				params[i] = getterMethod.invoke(entity);
			} catch (IntrospectionException | ReflectiveOperationException | IllegalArgumentException e) {
				e.printStackTrace();
			}
		}
		sql.append(");");

		if(con != null) {
			qr.update(con, sql.toString(), params);
		} else {
			qr.update(sql.toString(), params);			
		}
	}
	
	/**
	 * ハッシュの一覧を SQL の長さの上限に収まる数ずつに分けて検索し、結果を順につなげて返す。少ない一覧は 1 回で検索する。
	 * 複数のハッシュに一致する行は、分けた検索のそれぞれから返ることがある。
	 * Queries the hashes in groups that fit in one statement and joins the rows in order; a small list takes one query.
	 * A row that matches several hashes can be returned by more than one group.
	 *
	 * @param sql ハッシュの組から SQL を作る / Builds the statement for one group of hashes
	 */
	protected static <T> List<T> queryByHashes(QueryRunner qr, List<String> hashes, Function<List<String>, String> sql,
			ResultSetHandler<List<T>> handler) throws SQLException {
		final List<T> result = new ArrayList<>();
		for (int from = 0; from < hashes.size(); from += MAX_HASHES_PER_QUERY) {
			final int to = Math.min(from + MAX_HASHES_PER_QUERY, hashes.size());
			result.addAll(qr.query(sql.apply(hashes.subList(from, to)), handler));
		}
		return result;
	}

	/** IN (...) に入れる文字列にする。空の一覧は空文字列(何にも一致しない)。 / Formats hashes for IN (...); an empty list matches nothing. */
	protected static String quoteHashes(Collection<String> hashes) {
		return hashes.stream().map(hash -> "'" + hash + "'").collect(Collectors.joining(","));
	}

	/**
	 * SQLiteテーブル
	 * 
	 * @author exch
	 */
	public static class Table {

		/**
		 * テーブル名
		 */
		private String name;
		
		/**
		 * カラム
		 */
		private Column[] column;
		
		public Table(String name, Column... column) {
			this.name = name;
			this.column = column;
		}

		public String getName() {
			return name;
		}

		public void setName(String name) {
			this.name = name;
		}

		public Column[] getColumn() {
			return column;
		}

		public void setColumn(Column[] column) {
			this.column = column;
		}
	}

	/**
	 * SQLiteカラム
	 * 
	 * @author exch
	 */
	public static class Column {

		/**
		 * カラム名
		 */
		private String name;
		/**
		 * 値の型式
		 */
		private String type;

		/**
		 * NOT NULL = 1
		 */
		private int notnull;

		/**
		 * PRIMAL KEY = 1
		 */
		private int pk;
		
		private String defaultval;
		
		public Column() {
			
		}

		public Column(String name, String type) {
			this(name, type, 0, 0);
		}

		public Column(String name, String type, int notnull, int pk) {
			this.name = name;
			this.type = type;
			this.notnull = notnull;
			this.pk = pk;
		}
		
		public Column(String name, String type, int notnull, int pk, String defaultval) {
			this.name = name;
			this.type = type;
			this.notnull = notnull;
			this.pk = pk;
			this.setDefaultval(defaultval);
		}
		
		public String getName() {
			return name;
		}
		
		public void setName(String name) {
			this.name = name;
		}
		
		public String getType() {
			return type;
		}
		
		public void setType(String type) {
			this.type = type;
		}
		
		public int getNotnull() {
			return notnull;
		}
		
		public void setNotnull(int notnull) {
			this.notnull = notnull;
		}
		
		public int getPk() {
			return pk;
		}
		
		public void setPk(int pk) {
			this.pk = pk;
		}

		public String getDefaultval() {
			return defaultval;
		}

		public void setDefaultval(String defaultval) {
			this.defaultval = defaultval;
		}
	}	
}

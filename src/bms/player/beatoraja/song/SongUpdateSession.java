package bms.player.beatoraja.song;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.logging.Logger;

import javax.sql.DataSource;

import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;
import org.apache.commons.dbutils.handlers.BeanListHandler;

import bms.model.BMSModel;
import bms.player.beatoraja.song.SQLiteSongDatabaseAccessor.SongDatabaseAccessorPlugin;

/**
 * 更新1回分の状態と、まだ書いていない変更。更新スレッドだけが使う。
 *
 * State and unwritten changes of one update; used by the updating thread only.
 */
final class SongUpdateSession implements AutoCloseable {
	/** 1トランザクションの件数。短く保ち、プレイ開始や選曲側の操作を待たせない。 / Writes per transaction, kept short. */
	private static final int BATCH_SIZE = 500;
	/** 書き込み保留中に溜める件数の上限。達したら解析も止めて待つ。 / Writes kept in memory while held; decoding stops beyond this. */
	private static final int HELD_LIMIT = 10000;
	private static final int BUSY_RETRIES = 10;
	/** 解析待ちにする譜面とフォルダの数。書き込みの間も解析が止まらないだけ先に進める。 / Charts and folders decoded ahead: enough to keep decoding while a batch is written. */
	private static final int DECODE_AHEAD = 256;

	private static final ResultSetHandler<List<SongData>> SONGS = new BeanListHandler<SongData>(SongData.class);
	private static final ResultSetHandler<List<FolderData>> FOLDERS = new BeanListHandler<FolderData>(FolderData.class);

	final SongUpdateTask task;
	final List<SongDatabaseAccessorPlugin> plugins;
	private final DataSource ds;
	final Map<String, String> tags = new HashMap<String, String>();
	final Map<String, Integer> favorites = new HashMap<String, Integer>();
	private final SongInformationAccessor info;
	final long updatetime;
	/** 読み取り専用。書き込みは {@link #add} で溜める。 / For reading only; queue writes with {@link #add}. */
	final Connection conn;
	final QueryRunner reader = new QueryRunner();
	private final ArrayDeque<Write> writes = new ArrayDeque<>();
	private ExecutorService decoders;
	private final Object heldDecoding = new Object();
	private volatile boolean closed;
	private final ArrayDeque<Deferred> deferred = new ArrayDeque<>();
	private int deferredSize;
	/** 更新を始めた時の行 / the rows when the update began */
	RegisteredRows rows;
	/** 処理したフォルダ / folders already processed */
	final Set<Path> processed = new HashSet<>();
	/** 確認できなかったフォルダ。全更新でも下の行を消さない。 / Folders that could not be checked; a rebuild keeps their rows. */
	final Set<String> keptPrefixes = new LinkedHashSet<>();
	boolean failed;

	SongUpdateSession(SongUpdateTask task, DataSource ds, Connection conn, SongInformationAccessor info,
			List<SongDatabaseAccessorPlugin> plugins) {
		this.task = task;
		this.ds = ds;
		this.plugins = plugins;
		this.conn = conn;
		this.info = info;
		this.updatetime = task.isRebuild() ? task.rebuildTime() : System.currentTimeMillis() / 1000;
	}

	List<SongData> querySongs(String sql, Object... params) throws SQLException {
		return reader.query(conn, sql, SONGS, params);
	}

	List<FolderData> queryFolders(String sql, Object... params) throws SQLException {
		return reader.query(conn, sql, FOLDERS, params);
	}

	void keepPrefix(String prefix) {
		keptPrefixes.add(prefix);
	}

	/** 全更新ではこの更新で登録し直した行だけが最新。 / In a rebuild only rows it has rewritten are current. */
	boolean isCurrent(int adddate) {
		return !task.isRebuild() || adddate == (int) updatetime;
	}

	/** 譜面の解析の終わりを待って行う処理 / a step that waits for charts to be decoded */
	private record Deferred(List<? extends Future<?>> decoding, Runnable step) {
		boolean ready() {
			return decoding.stream().allMatch(Future::isDone);
		}

		int size() {
			return decoding.size() + 1;
		}
	}

	/**
	 * 譜面の解析を始める。フォルダをまたいで並列に行う。プレイ中は、始まっていた分が終わりしだい1つずつにする。
	 *
	 * Starts decoding a chart, in parallel across folders. During play charts are decoded one at a time, once those
	 * already begun are finished.
	 */
	<R> Future<R> decode(Supplier<R> decoder) {
		if (decoders == null) {
			final AtomicInteger number = new AtomicInteger();
			decoders = Executors.newFixedThreadPool(Math.max(1, Runtime.getRuntime().availableProcessors() - 1), job -> {
				final Thread thread = new Thread(job, "song-update-" + number.getAndIncrement());
				thread.setDaemon(true);
				thread.setPriority(Thread.MIN_PRIORITY);
				return thread;
			});
		}
		return decoders.submit(() -> {
			if (isEnded()) {
				return null;
			}
			if (task.isWriteHeld()) {
				synchronized (heldDecoding) {
					return isEnded() ? null : decoder.get();
				}
			}
			return decoder.get();
		});
	}

	private boolean isEnded() {
		return closed || task.isCancelled();
	}

	<R> R await(Future<R> future) {
		final R result;
		try {
			result = future.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			task.cancel();
			throw new CancellationException("song update interrupted");
		} catch (ExecutionException e) {
			if (e.getCause() instanceof Error error) {
				throw error;
			}
			throw e.getCause() instanceof RuntimeException exception ? exception : new IllegalStateException(e.getCause());
		}
		// 中断時の結果は欠けているので使わない。 / Results are incomplete once cancelled.
		task.checkCancelled();
		return result;
	}

	/** decoding が終わった後に行う処理を予約する。予約した順に、更新スレッドで行う。 / Runs a step after decoding, on the updating thread and in the order deferred. */
	void defer(List<? extends Future<?>> decoding, Runnable step) {
		final Deferred added = new Deferred(decoding, step);
		deferred.add(added);
		deferredSize += added.size();
		while (!deferred.isEmpty() && (deferredSize > DECODE_AHEAD || deferred.peek().ready())) {
			finishFirst();
		}
	}

	/** 予約した処理をすべて行う。 / Runs every deferred step. */
	void finishDecoding() {
		while (!deferred.isEmpty()) {
			finishFirst();
		}
	}

	private void finishFirst() {
		final Deferred first = deferred.poll();
		deferredSize -= first.size();
		first.step.run();
	}

	SongInformation createInformation(BMSModel model) {
		if (info == null) {
			return null;
		}
		try {
			return new SongInformation(model);
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("楽曲情報の更新をスキップしました : " + model.getPath() + " : " + e.getMessage());
			return null;
		}
	}

	void add(Write write) {
		writes.add(write);
	}

	void addFolder(FolderData folder) {
		final Object[] row = { folder.getTitle(), folder.getSubtitle(), folder.getCommand(), folder.getPath(),
				folder.getBanner(), folder.getParent(), folder.getType(), folder.getDate(), folder.getAdddate(),
				folder.getMax() };
		add(batch -> batch.insertFolder(row));
	}

	/** 譜面モデルを抱えないよう、行の値だけを溜める。 / Keeps only the row values, not the chart model. */
	void addSong(SongData song, SongInformation information) {
		final Object[] row = { song.getMd5(), song.getSha256(), song.getTitle(), song.getSubtitle(), song.getGenre(),
				song.getArtist(), song.getSubartist(), song.getTag(), song.getPath(), song.getFolder(),
				song.getStagefile(), song.getBanner(), song.getBackbmp(), song.getPreview(), song.getParent(),
				song.getLevel(), song.getDifficulty(), song.getMaxbpm(), song.getMinbpm(), song.getLength(),
				song.getMode(), song.getJudge(), song.getFeature(), song.getContent(), song.getDate(),
				song.getFavorite(), song.getAdddate(), song.getNotes(), song.getCharthash() };
		add(batch -> {
			if (information != null) {
				batch.info.update(information);
			}
			batch.insertSong(row);
		});
	}

	void deleteSong(String path) {
		add(batch -> batch.update("DELETE FROM song WHERE path = ?", path));
	}

	/**
	 * Writes the details row of a freshly checked chart. Rows of charts that
	 * had no missing files before are absent, so complete results only delete
	 * when something was recorded.
	 */
	void writeResource(String path, ResourceCheck check, int previousContent) {
		final boolean hadRow = previousContent >= 0 && (previousContent
				& (SongData.CONTENT_MISSING_RESOURCE | SongData.CONTENT_MISSING_IMAGE)) != 0;
		if (!check.isComplete() || hadRow) {
			add(batch -> ResourceCheckStore.write(batch.runner, batch.conn, path, check, updatetime));
		}
	}

	/** Stores a recheck of an unchanged chart: details row and content flags. */
	void updateResource(String path, ResourceCheck check, int previousContent) {
		writeResource(path, check, previousContent);
		final int bits = check.applyContent(0);
		if (previousContent < 0 || (previousContent & ResourceCheckStore.RESOURCE_CONTENT_MASK) != bits) {
			add(batch -> batch.update("UPDATE song SET content = (content & ?) | ? WHERE path = ?",
					~ResourceCheckStore.RESOURCE_CONTENT_MASK, bits, path));
		}
	}

	void flushIfFull() throws SQLException {
		if (writes.size() >= (task.isWriteHeld() ? HELD_LIMIT : BATCH_SIZE)) {
			flush();
		}
	}

	/** 溜めた変更をすべて書く。保留中なら待つ。 / Writes everything queued, waiting while writes are held. */
	void flush() throws SQLException {
		while (!writes.isEmpty()) {
			task.awaitWritable();
			writeBatch();
		}
	}

	/** 中断時、書き込める状態なら解析済みの分を残す。 / On cancellation, keeps what was decoded if writing is allowed. */
	void flushCancelled() throws SQLException {
		while (!writes.isEmpty() && !task.isWriteHeld()) {
			writeBatch();
		}
	}

	private void writeBatch() throws SQLException {
		final List<Write> batch = writes.stream().limit(BATCH_SIZE).toList();
		for (int retry = 0;; retry++) {
			try {
				writeBatch(batch);
				break;
			} catch (SQLException e) {
				if (!isBusy(e) || retry >= BUSY_RETRIES) {
					throw e;
				}
				// 他の接続が書き込み中。確定していないので、同じ分をやり直す。 / Another writer holds the database; nothing was committed.
				Logger.getGlobal().info("楽曲データベースが使用中のため再試行します : " + e.getMessage());
			}
		}
		for (int i = 0; i < batch.size(); i++) {
			writes.removeFirst();
		}
	}

	private void writeBatch(List<Write> batch) throws SQLException {
		// 楽曲情報を先に確定する。逆順で中断すると、譜面が登録済みとみなされて情報が作られない。
		// Information is committed first: otherwise an interruption would leave registered charts without it.
		final boolean informationOpen = info != null && info.startUpdate();
		try (Connection connection = ds.getConnection(); WriteBatch target = new WriteBatch(connection, info)) {
			connection.setAutoCommit(false);
			for (Write write : batch) {
				try {
					write.run(target);
				} catch (SQLException e) {
					if (isBusy(e)) {
						throw e;
					}
					// 1件の不正な値で更新全体を止めない。 / One bad row does not stop the update.
					Logger.getGlobal().warning("楽曲データベース書き込み失敗 : " + e.getMessage());
				}
			}
			if (informationOpen) {
				info.endUpdate();
			}
			connection.commit();
		} finally {
			if (informationOpen) {
				info.endUpdate();
			}
		}
	}

	private static boolean isBusy(SQLException e) {
		final int code = e.getErrorCode() & 0xff;
		return code == org.sqlite.SQLiteErrorCode.SQLITE_BUSY.code || code == org.sqlite.SQLiteErrorCode.SQLITE_LOCKED.code;
	}

	@Override
	public void close() {
		closed = true;
		if (decoders != null) {
			// 割り込むと読み込み中の譜面が失敗として記録される。待っている分は closed を見てすぐ終わる。
			// Interrupting would log charts being read as failures; waiting ones see closed and end at once.
			decoders.shutdown();
		}
	}

	/** 溜めておく書き込み1件。溜めた順に実行する。 / One queued write; run in the order queued. */
	interface Write {
		void run(WriteBatch batch) throws SQLException;
	}

	/** 1つの書き込みトランザクション。 / One write transaction. */
	static final class WriteBatch implements AutoCloseable {
		final Connection conn;
		private final SongInformationAccessor info;
		final QueryRunner runner = new QueryRunner();
		private PreparedStatement folderInsertStatement;
		private PreparedStatement songInsertStatement;

		WriteBatch(Connection conn, SongInformationAccessor info) {
			this.conn = conn;
			this.info = info;
		}

		void update(String sql, Object... params) throws SQLException {
			runner.update(conn, sql, params);
		}

		/** path が prefix で始まる行を消す。LIKE と違い、_ や % や大文字小文字で別のフォルダを巻き込まず、索引も使える。 / Exact, indexed prefix match, unlike LIKE. */
		void deletePrefix(String table, String prefix) throws SQLException {
			update("DELETE FROM " + table + " WHERE path >= ? AND path < ?", prefix, SongPaths.afterPrefix(prefix));
		}

		void insertFolder(Object[] row) throws SQLException {
			if (folderInsertStatement == null) {
				folderInsertStatement = conn.prepareStatement("INSERT OR REPLACE INTO folder "
						+ "(title,subtitle,command,path,banner,parent,type,date,adddate,max) "
						+ "VALUES(?,?,?,?,?,?,?,?,?,?)");
			}
			insert(folderInsertStatement, row);
		}

		void insertSong(Object[] row) throws SQLException {
			if (songInsertStatement == null) {
				songInsertStatement = conn.prepareStatement("INSERT OR REPLACE INTO song "
						+ "(md5,sha256,title,subtitle,genre,artist,subartist,tag,path,folder,stagefile,banner,backbmp,preview,parent,"
						+ "level,difficulty,maxbpm,minbpm,length,mode,judge,feature,content,date,favorite,adddate,notes,charthash) "
						+ "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)");
			}
			insert(songInsertStatement, row);
		}

		private static void insert(PreparedStatement statement, Object[] row) throws SQLException {
			for (int i = 0; i < row.length; i++) {
				statement.setObject(i + 1, row[i]);
			}
			statement.executeUpdate();
		}

		@Override
		public void close() throws SQLException {
			try (PreparedStatement folder = folderInsertStatement; PreparedStatement song = songInsertStatement) {
				// closes both
			}
		}
	}
}

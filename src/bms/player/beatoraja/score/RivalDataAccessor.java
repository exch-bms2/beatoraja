package bms.player.beatoraja.score;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.ScoreData;
import java.util.function.Supplier;
import java.io.File;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import java.util.stream.Stream;

import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.score.ScoreDatabaseAccessor.ScoreDataCollector;
import bms.player.beatoraja.ir.IRConnection;
import bms.player.beatoraja.ir.IRPlayerData;
import bms.player.beatoraja.ir.IRResponse;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.IRScoreDataSyncResponse;
import bms.player.beatoraja.song.SongData;

/**
 * ライバルデータ管理用
 *
 * @author exch
 */
public final class RivalDataAccessor implements AutoCloseable {

	private final Path rivalDirectory;
	private final ExecutorService syncExecutor = Executors.newSingleThreadExecutor(runnable -> syncThread(runnable, "rival-score-sync"));
	private final AtomicBoolean syncScheduled = new AtomicBoolean();
	/** 複数のIRから同時に自分のスコアを書き込まない / Imports from several IRs write the same score.db one at a time. */
	private final Object importLock = new Object();

	/** 公開後は書き換えず、配列ごと差し替える / Never modified after publication; replaced as a whole. */
	private volatile RivalData[] rivals = new RivalData[0];

	/** 旧形式の番号(RIVAL_n)が指していたライバルの識別子。確定するまで null / Rivals the former RIVAL_n numbers meant; null until known. */
	private volatile List<String> legacyOrder;

	public RivalDataAccessor() {
		this(Paths.get("rival"));
	}

	RivalDataAccessor(Path rivalDirectory) {
		this.rivalDirectory = rivalDirectory;
	}

	public PlayerInformation getRivalInformation(int index) {
		RivalData[] current = rivals;
		return index >= 0 && index < current.length ? current[index].information() : null;
	}

	public ScoreDataCache getRivalScoreDataCache(int index) {
		RivalData[] current = rivals;
		return index >= 0 && index < current.length ? current[index].scores() : null;
	}

	public int getRivalCount() {
		return rivals.length;
	}

	/** 同期中にも食い違わない、ある時点の一覧 / A consistent list, even while a synchronization replaces the rivals. */
	public List<RivalData> getRivals() {
		return List.of(rivals);
	}

	/** @return 該当するライバル。いなければ null */
	public RivalData findRival(String rivalKey) {
		for (RivalData rival : rivals) {
			if (rival.information().rivalKey().equals(rivalKey)) {
				return rival;
			}
		}
		return null;
	}

	/** 更新されるたびに別の配列になる / A different array after every update. */
	public RivalData[] snapshot() {
		return rivals;
	}

	/** @return 旧形式の番号(0から)が指していたライバルの識別子。分からなければ null */
	public String legacyRivalKey(int index) {
		List<String> order = legacyOrder;
		return order != null && index >= 0 && index < order.size() ? order.get(index) : null;
	}

	/**
	 * ローカルライバルの読み込みと、ログイン済みの全IRからの同期をバックグラウンドで開始する。
	 * 同期中に重複して呼ばれても、新しい同期は追加しない。
	 *
	 * @param configured 設定されているIR
	 * @param ir ログイン済みのIR。同期の開始時に読む
	 */
	public void update(Config config, IRConfig[] configured, Supplier<IRStatus[]> ir) {
		if (!syncScheduled.compareAndSet(false, true)) {
			return;
		}

		try {
			syncExecutor.execute(() -> {
				try {
					IRStatus[] statuses = ir.get();
					synchronize(config, statuses, isUsualFirstIR(configured, statuses));
				} finally {
					syncScheduled.set(false);
				}
			});
		} catch (RejectedExecutionException exception) {
			syncScheduled.set(false);
		}
	}

	/** 旧形式の番号は先頭のIRのライバルから数えていた。そのIRにログインできていなければ番号の意味は分からない / RIVAL_n counted from the first IR's rivals. */
	private static boolean isUsualFirstIR(IRConfig[] configs, IRStatus[] statuses) {
		if (configs != null) {
			for (IRConfig config : configs) {
				if (config != null && !config.getUserid().isEmpty()) {
					return statuses.length > 0 && statuses[0].config == config;
				}
			}
		}
		return statuses.length == 0;
	}

	void updateInBackground(Config config, IRStatus... statuses) {
		synchronize(config, Stream.of(statuses).filter(Objects::nonNull).toArray(IRStatus[]::new), true);
	}

	private void synchronize(Config config, IRStatus[] statuses, boolean legacyOrderKnown) {
		List<StoredRival> stored = List.of();
		try {
			Files.createDirectories(rivalDirectory);
			stored = loadStoredRivals();
		} catch (Exception exception) {
			Logger.getGlobal().warning("ライバルスコアの読み込み失敗 : " + exception.getMessage());
		}

		// 保存済みのスコアは、IRの応答を待たずに使えるようにする / Stored scores are usable before any IR answers.
		var session = new SyncSession(statuses, stored, legacyOrderKnown);
		session.publish();
		if (statuses.length == 1) {
			synchronizeIR(config, session, 0);
			return;
		}
		if (statuses.length == 0) {
			return;
		}

		ExecutorService pool = Executors.newFixedThreadPool(statuses.length, runnable -> syncThread(runnable, "rival-score-sync-ir"));
		try {
			var tasks = new ArrayList<Future<?>>();
			for (int i = 0; i < statuses.length; i++) {
				final int index = i;
				tasks.add(pool.submit(() -> synchronizeIR(config, session, index)));
			}
			for (Future<?> task : tasks) {
				try {
					task.get();
				} catch (ExecutionException exception) {
					Logger.getGlobal().warning("ライバルスコア同期の失敗 : " + exception.getCause());
				}
			}
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		} finally {
			pool.shutdownNow();
		}
	}

	private void synchronizeIR(Config config, SyncSession session, int index) {
		IRStatus status = session.statuses[index];
		if (status.config.isImportscore()) {
			status.config.setImportscore(false);
			importPlayerScores(config, status.connection, status.player, status.config.getIrname());
		}
		if (!status.config.isImportrival()) {
			return;
		}
		IRPlayerData[] players = fetchRivals(status);
		if (players == null) {
			return;
		}
		List<RivalSyncTarget> targets = session.accept(index, players);
		for (int i = 0; i < targets.size(); i++) {
			if (Thread.currentThread().isInterrupted()) {
				return;
			}
			RivalSyncTarget target = targets.get(i);
			if (syncRivalScores(status.connection, target)) {
				// 同期前に読んだスコアを残さないよう、キャッシュごと差し替える / Replace the cache: it may hold scores read before the sync.
				session.replace(index, i, new RivalData(target.rival, createScoreCache(target.scoredb, null)));
			}
		}
	}

	private static Thread syncThread(Runnable runnable, String name) {
		Thread thread = new Thread(runnable, name);
		thread.setDaemon(true);
		return thread;
	}

	/** @return 取得できなければ null / null if the IR gave no list */
	private IRPlayerData[] fetchRivals(IRStatus status) {
		String irname = status.config.getIrname();
		try {
			IRResponse<IRPlayerData[]> response = status.connection.getRivals();
			if (response != null && response.isSucceeded()) {
				IRPlayerData[] data = response.getData();
				return data != null ? data : new IRPlayerData[0];
			}
			Logger.getGlobal().warning("IRからのライバル取得失敗 - " + irname + " : " + (response != null ? response.getMessage() : "応答なし"));
		} catch (RuntimeException | LinkageError exception) {
			Logger.getGlobal().warning("IRからのライバル取得失敗 - " + irname + " : " + exception.getMessage());
		}
		return null;
	}

	private void importPlayerScores(Config config, IRConnection connection, IRPlayerData player, String irName) {
		try {
			IRResponse<IRScoreData[]> scores = connection.getPlayData(player, null);
			if (scores.isSucceeded()) {
				var scoredb = new ScoreDatabaseAccessor(config.getPlayerpath() + File.separatorChar + config.getPlayername() + File.separatorChar + "score.db");
				ScoreData[] imported = convert(scores.getData());
				synchronized (importLock) {
					new ScoreDataImporter(scoredb).importScores(imported, irName);
				}
				Logger.getGlobal().info("IRからのスコアインポート完了 - " + irName);
			} else {
				Logger.getGlobal().warning("IRからのスコアインポート失敗 - " + irName + " : " + scores.getMessage());
			}
		} catch (Exception exception) {
			Logger.getGlobal().warning("IRからのスコアインポート失敗 - " + irName + " : " + exception.getMessage());
		}
	}

	private static PlayerInformation createRival(IRPlayerData irPlayer, String irname) {
		PlayerInformation rival = new PlayerInformation();
		rival.setIrname(irname);
		rival.setId(irPlayer.id);
		rival.setName(irPlayer.name);
		rival.setRank(irPlayer.rank);
		return rival;
	}

	private ScoreDataCache createScoreCache(ScoreDatabaseAccessor scoredb, String playerName) {
		return new ScoreDataCache() {
			@Override
			protected ScoreData readScoreDatasFromSource(SongData song, int lnmode) {
				return scoredb.getScoreData(song.getSha256(), song.hasUndefinedLongNote() ? lnmode : 0);
			}

			@Override
			protected void readScoreDatasFromSource(ScoreDataCollector collector, SongData[] songs, int lnmode) {
				scoredb.getScoreDatas((song, score) -> {
					if (score != null && playerName != null) {
						score.setPlayer(playerName);
					}
					collector.collect(song, score);
				}, songs, lnmode);
			}
		};
	}

	/** @return スコアを書き込んだ場合は true / true if any score was written */
	private boolean syncRivalScores(IRConnection connection, RivalSyncTarget target) {
		boolean written = false;
		try {
			target.scoredb.createTable();
			PlayerInformation savedRival = target.scoredb.getInformation();
			if (savedRival != null) {
				target.rival.setSyncRevision(savedRival.getSyncRevision());
			}
			target.scoredb.setInformation(target.rival);

			long revision = target.rival.getSyncRevision();
			boolean hasMore;
			do {
				IRScoreDataSyncResponse scores = connection.getPlayDataSince(target.irPlayer, revision);
				if (!scores.isSucceeded()) {
					Logger.getGlobal().warning("IRからのライバルスコア取得失敗 : " + scores.getMessage());
					return written;
				}

				ScoreData[] received = convert(scores.getData());
				target.scoredb.setScoreData(received);
				written |= received.length > 0;
				long nextRevision = scores.getScoreRevision();
				hasMore = scores.hasMore();
				if (hasMore && nextRevision <= revision) {
					Logger.getGlobal().warning("IRからのライバルスコア同期を中断 : リビジョンが進みません (" + target.rival.getName() + ")");
					return written;
				}

				revision = nextRevision;
				target.rival.setSyncRevision(revision);
				target.scoredb.setInformation(target.rival);
			} while (hasMore && !Thread.currentThread().isInterrupted());

			if (!Thread.currentThread().isInterrupted()) {
				Logger.getGlobal().info("IRからのライバルスコア同期完了 : " + target.rival.getName());
			}
		} catch (Exception exception) {
			Logger.getGlobal().warning("IRからのライバルスコア同期を中断 : " + target.rival.getName() + " : " + exception.getMessage());
		}
		return written;
	}

	/** @return ディレクトリの列挙順 / in the order the directory lists them */
	private List<StoredRival> loadStoredRivals() throws Exception {
		var stored = new ArrayList<StoredRival>();
		try (DirectoryStream<Path> paths = Files.newDirectoryStream(rivalDirectory, "*.db")) {
			for (Path path : paths) {
				ScoreDatabaseAccessor scoredb = new ScoreDatabaseAccessor(path.toString());
				PlayerInformation info = scoredb.getInformation();
				if (info != null) {
					if (info.getIrname().isEmpty()) {
						info.setIrname(irNameOf(path, info.getId()));
					}
					stored.add(new StoredRival(path, scoredb, new RivalData(info, createScoreCache(scoredb, info.getName()))));
					Logger.getGlobal().info("ローカルに保存されているライバルスコア取得完了 : " + info.getName());
				}
			}
		}

		// 1人に1つの識別子を割り当てる。写しがあれば、本来のファイル名のものを優先する / One key each; the regular file wins over copies.
		var byPriority = new ArrayList<>(stored);
		byPriority.sort(Comparator.comparing((StoredRival rival) -> !rival.fileName().equals(fileName(rival.information())))
				.thenComparing(StoredRival::fileName));
		var keys = new HashSet<String>();
		for (StoredRival rival : byPriority) {
			if (!keys.add(rival.key())) {
				rival.information().setCopyKey("*" + rival.fileName());
				keys.add(rival.key());
			}
		}
		return stored;
	}

	/** IR名を記録していない以前のデータベースは、ファイル名「IR名+ID」から判断する / Databases of earlier versions tell their IR only by file name. */
	private static String irNameOf(Path path, String id) {
		String name = path.getFileName().toString();
		String stem = name.substring(0, name.length() - ".db".length());
		return id != null && !id.isEmpty() && stem.endsWith(id) ? stem.substring(0, stem.length() - id.length()) : "";
	}

	private static String fileName(PlayerInformation info) {
		return (info.getIrname() + info.getId()).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_") + ".db";
	}

	@Override
	public void close() {
		syncExecutor.shutdownNow();
	}

	static ScoreData[] convert(IRScoreData[] irscores) {
		return Stream.of(irscores).map(irscore -> {
			final ScoreData score = new ScoreData();
			score.setSha256(irscore.sha256);
			score.setMode(irscore.lntype);
			score.setPlayer(irscore.player);
			score.setClear(irscore.clear.id);
			score.setDate(irscore.date);
			score.setEpg(irscore.epg);
			score.setLpg(irscore.lpg);
			score.setEgr(irscore.egr);
			score.setLgr(irscore.lgr);
			score.setEgd(irscore.egd);
			score.setLgd(irscore.lgd);
			score.setEbd(irscore.ebd);
			score.setLbd(irscore.lbd);
			score.setEpr(irscore.epr);
			score.setLpr(irscore.lpr);
			score.setEms(irscore.ems);
			score.setLms(irscore.lms);
			score.setCombo(irscore.maxcombo);
			score.setNotes(irscore.notes);
			score.setPassnotes(irscore.passnotes);
			score.setMinbp(irscore.minbp);
			score.setAvgjudge(irscore.avgjudge);
			score.setOption(irscore.option);
			score.setSeed(irscore.seed);
			score.setAssist(irscore.assist);
			score.setGauge(irscore.gauge);
			score.setDeviceType(irscore.deviceType);
			return score;
		}).toArray(ScoreData[]::new);
	}

	/** 1回の同期の状態。IRごとのスレッドから使う / State of one synchronization, shared by the threads of the IRs. */
	private final class SyncSession {
		final IRStatus[] statuses;
		private final List<StoredRival> stored;
		private final List<StoredRival> storedByName;
		private final boolean legacyOrderKnown;
		/** IRごとの取得結果。未取得や失敗なら null / Rivals per IR; null before or without an answer. */
		private final List<List<RivalData>> fetched;
		/** 使用中のファイル名(小文字)。大文字小文字を区別しない環境でも重ならないようにする / In lower case, as some file systems ignore case. */
		private final Set<String> usedFiles = new HashSet<>();

		SyncSession(IRStatus[] statuses, List<StoredRival> stored, boolean legacyOrderKnown) {
			this.statuses = statuses;
			this.stored = stored;
			this.legacyOrderKnown = legacyOrderKnown;
			storedByName = new ArrayList<>(stored);
			storedByName.sort(Comparator.comparing(StoredRival::fileName));
			fetched = new ArrayList<>(Collections.nCopies(statuses.length, null));
			for (StoredRival rival : stored) {
				usedFiles.add(rival.fileName().toLowerCase(Locale.ROOT));
			}
			if (statuses.length == 0 || !statuses[0].config.isImportrival()) {
				updateLegacyOrder(List.of());
			}
		}

		synchronized List<RivalSyncTarget> accept(int index, IRPlayerData[] players) {
			String irname = statuses[index].config.getIrname();
			var targets = new ArrayList<RivalSyncTarget>();
			var received = new ArrayList<RivalData>();
			var keys = new HashSet<String>();
			for (IRPlayerData player : players) {
				if (player == null || player.id == null || !keys.add(PlayerInformation.rivalKey(irname, player.id))) {
					continue;
				}
				PlayerInformation rival = createRival(player, irname);
				try {
					ScoreDatabaseAccessor scoredb = databaseOf(rival);
					received.add(new RivalData(rival, createScoreCache(scoredb, null)));
					targets.add(new RivalSyncTarget(player, rival, scoredb));
				} catch (Exception exception) {
					Logger.getGlobal().warning("ライバルスコア同期の初期化失敗 : " + rival.getName() + " : " + exception.getMessage());
				}
			}
			fetched.set(index, received);
			if (index == 0) {
				updateLegacyOrder(received);
			}
			publish();
			return targets;
		}

		synchronized void replace(int index, int position, RivalData rival) {
			fetched.get(index).set(position, rival);
			publish();
		}

		/** IR名とIDをつなげただけの名前は、別のIRの別人と重なることがある / "IR1"+"23" and "IR12"+"3" would share one file. */
		private ScoreDatabaseAccessor databaseOf(PlayerInformation rival) throws Exception {
			for (StoredRival candidate : stored) {
				if (candidate.key().equals(rival.rivalKey())) {
					return candidate.scoredb;
				}
			}
			String regular = fileName(rival);
			String name = regular;
			for (int i = 2; !usedFiles.add(name.toLowerCase(Locale.ROOT)); i++) {
				name = regular.substring(0, regular.length() - ".db".length()) + "~" + i + ".db";
			}
			return new ScoreDatabaseAccessor(rivalDirectory.resolve(name).toString());
		}

		private void updateLegacyOrder(List<RivalData> first) {
			if (!legacyOrderKnown) {
				return;
			}
			var order = new LinkedHashSet<String>();
			first.forEach(rival -> order.add(rival.information().rivalKey()));
			stored.forEach(rival -> order.add(rival.key()));
			legacyOrder = List.copyOf(order);
		}

		/** 設定のIR順、各IRの応答順、残りはファイル名順に並べる / By IR as configured, then as each IR answered; the rest by file name. */
		synchronized void publish() {
			var ordered = new LinkedHashMap<String, RivalData>();
			for (int i = 0; i < statuses.length; i++) {
				if (fetched.get(i) != null) {
					fetched.get(i).forEach(rival -> ordered.put(rival.information().rivalKey(), rival));
				} else {
					for (StoredRival rival : storedByName) {
						if (rival.information().getIrname().equals(statuses[i].config.getIrname())) {
							ordered.putIfAbsent(rival.key(), rival.data);
						}
					}
				}
			}
			storedByName.forEach(rival -> ordered.putIfAbsent(rival.key(), rival.data));

			var names = new HashMap<String, Integer>();
			ordered.values().forEach(rival -> names.merge(rival.information().getName(), 1, Integer::sum));
			rivals = ordered.values().stream().map(rival -> {
				PlayerInformation info = rival.information();
				return names.get(info.getName()) > 1 && !info.getIrname().isEmpty()
						? new RivalData(info.withName(info.getName() + " (" + info.getIrname() + ")"), rival.scores()) : rival;
			}).toArray(RivalData[]::new);
		}
	}

	private record StoredRival(Path path, ScoreDatabaseAccessor scoredb, RivalData data) {
		PlayerInformation information() {
			return data.information();
		}

		String key() {
			return information().rivalKey();
		}

		String fileName() {
			return path.getFileName().toString();
		}
	}

	private record RivalSyncTarget(IRPlayerData irPlayer, PlayerInformation rival, ScoreDatabaseAccessor scoredb) {
	}

	/** ライバルとそのスコア / A rival and their scores */
	public record RivalData(PlayerInformation information, ScoreDataCache scores) {
	}
}

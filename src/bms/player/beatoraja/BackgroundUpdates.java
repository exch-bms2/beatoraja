package bms.player.beatoraja;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

import com.badlogic.gdx.graphics.Color;

import bms.player.beatoraja.MessageRenderer.Message;
import bms.player.beatoraja.download.DownloadRequest;
import bms.player.beatoraja.download.DownloaderManifest;
import bms.player.beatoraja.download.SongDownloadService;
import bms.player.beatoraja.song.*;
import bms.player.beatoraja.table.TableDataAccessor;

/**
 * 裏で動く更新と、その通知。楽曲データベースと難易度表の更新、素材の確認、楽曲のダウンロードを扱う。
 * 断りのないメソッドはメインスレッドで呼ぶ。
 *
 * Updates running in the background and their messages: the song database, difficulty tables, the check of
 * song files, and downloads. Methods are for the main thread unless noted.
 */
final class BackgroundUpdates {

	private final Config config;
	private final SongDatabaseAccessor songdb;
	private final SongInformationAccessor infodb;
	private final Supplier<MessageRenderer> messages;

	/** 楽曲データベースへの書き込みを控える画面(決定、プレイ)かどうか。更新スレッドから読む。 / True on screens where song database writes are held; read by the updating thread. */
	private volatile boolean songWritesHeld;
	private volatile boolean disposing;
	/** 楽曲か難易度表が更新され、選曲バーの作り直しが必要 */
	private volatile boolean barsOutdated;

	private final SongUpdateQueue songUpdates = new SongUpdateQueue(this::songUpdateFinished);
	private long continuedSongUpdate = -1;
	private Message songMessage;
	private SongUpdateTask songMessageTask;
	private long songMessageTime;

	private volatile ResourceBackfill resourceBackfill;
	private Message resourceMessage;
	private long resourceMessageTime;

	private TableUpdateThread updateTable;

	/** 外部楽曲ダウンローダー。設定で有効にしていなければ null */
	private SongDownloadService download;
	/** ダウンロード後に楽曲データベースへ登録するフォルダ */
	private final Deque<String> downloadedFolders = new ArrayDeque<>();
	private Message downloadMessage;
	private String downloadMessageText;
	private long downloadMessageTime;

	/**
	 * @param infodb   楽曲情報データベース。使わない設定なら null / song information database, or null when it is not used
	 * @param messages 通知の表示先。起動の途中で作られる / where messages are shown; created during startup
	 */
	BackgroundUpdates(Config config, SongDatabaseAccessor songdb, SongInformationAccessor infodb, Supplier<MessageRenderer> messages) {
		this.config = config;
		this.songdb = songdb;
		this.infodb = infodb;
		this.messages = messages;
	}

	/** ランチャーで中断した楽曲更新を {@link #start} で続ける。負の値なら続けない。 / Continues an update the launcher stopped; negative for none. */
	void continueSongUpdate(long rebuildTime) {
		continuedSongUpdate = rebuildTime;
	}

	void start() {
		if (continuedSongUpdate >= 0) {
			requestSongUpdate(null, continuedSongUpdate);
		}
		startResourceBackfill();
	}

	/** 決定、プレイの間は楽曲データベースへの書き込みを控える。 / Holds song database writes while deciding and playing. */
	void holdSongWrites(boolean held) {
		songWritesHeld = held;
	}

	/**
	 * 終わった更新を画面に反映し、進捗を表示する。 / Applies finished updates and shows progress.
	 *
	 * @param selecting   選曲画面を表示中か / whether music selection is on screen
	 * @param rebuildBars 選曲バーを作り直す / rebuilds the bars of music selection
	 */
	void apply(boolean selecting, Runnable rebuildBars) {
		if (updateTable != null && !updateTable.isAlive()) {
			updateTable = null;
			barsOutdated = true;
		}
		// 選曲バーの作り直しは時間がかかるので、選曲画面に戻るまで待つ。 / Rebuilding the bars is slow; not during play.
		if (barsOutdated && selecting) {
			barsOutdated = false;
			rebuildBars.run();
		}
		updateSongMessage(selecting);
		updateResourceMessage(selecting);
		while (!downloadedFolders.isEmpty()) {
			updateSong(downloadedFolders.poll());
		}
	}

	/** 楽曲の更新と素材の確認を止める。ダウンローダーは {@link #closeDownloader} で閉じる。 / Stops song updates and the file check. */
	void stop() {
		disposing = true;
		if (resourceBackfill != null) {
			resourceBackfill.shutdown();
		}
		// 解析済みの分を書き終えるのを待つ。残りは次の更新で続ける。 / Let decoded charts be written; the next update does the rest.
		songWritesHeld = false;
		songUpdates.cancelAll();
	}

	/** 止めた楽曲更新が書き終わるのを待つ。 / Waits for the stopped song update to finish writing. */
	void awaitSongUpdates() {
		try {
			if (!songUpdates.awaitIdle(10000)) {
				Logger.getGlobal().warning("楽曲更新の中断を待たずに終了します");
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** 楽曲更新を依頼する。更新中なら、終わってから行う */
	void updateSong(String path) {
		requestSongUpdate(path, SongUpdateTask.DIFFERENTIAL);
	}

	private void requestSongUpdate(String path, long rebuildTime) {
		songUpdates.request(new SongUpdateTask(path, config.getBmsroot(), rebuildTime, () -> songWritesHeld,
				config.isListUnchangedSongFolders()),
				task -> songdb.updateSongDatas(task, infodb));
	}

	/** 更新スレッドから呼ばれる */
	private void songUpdateFinished(SongUpdateTask task, boolean completed) {
		barsOutdated = true;
		if (completed) {
			startResourceBackfill();
		}
	}

	/**
	 * Checks charts registered before the resource check existed; idles during play and song updates.
	 * It reads every such chart, so it only runs when background song updates are enabled. Each chart is
	 * checked when played anyway.
	 */
	private void startResourceBackfill() {
		if (!config.isUpdatesong()) {
			return;
		}
		if (disposing || songdb == null || (resourceBackfill != null && resourceBackfill.isAlive())) {
			return;
		}
		resourceBackfill = new ResourceBackfill(songdb,
				() -> songWritesHeld || songUpdates.current() != null,
				text -> messages.get().addMessage(text, 5000, Color.CYAN, 1));
		resourceBackfill.start();
	}

	/** 楽曲更新の進捗を選曲画面に表示する(メインスレッド) */
	private void updateSongMessage(boolean selecting) {
		final SongUpdateTask task = songUpdates.current();
		if (songMessage != null && task != songMessageTask) {
			songMessage.stop();
			songMessage = null;
		}
		// フォントを作るので、プレイ中は新しく出さない。 / Creating one builds a font; never during play.
		if (task == null || !selecting) {
			return;
		}
		final long now = System.currentTimeMillis();
		if (songMessage == null) {
			final String text = songUpdateText(task);
			songMessage = messages.get().addMessage(text, text + "0123456789/()% abcdefghijklmnopqrstuvwxyz", Color.CYAN, 1);
			songMessageTask = task;
			songMessageTime = now;
		} else if (now - songMessageTime >= 200) {
			songMessage.setText(songUpdateText(task));
			songMessageTime = now;
		}
	}

	/** 既存譜面のリソースチェックの進捗を選曲画面に表示する(メインスレッド) */
	private void updateResourceMessage(boolean selecting) {
		final ResourceBackfill backfill = resourceBackfill;
		// 楽曲更新中はチェックが止まるので、更新の進捗だけを出す。 / The check waits for song updates, which show their own progress.
		final ResourceBackfill.Progress progress = backfill != null && songUpdates.current() == null ? backfill.progress() : null;
		if (progress == null) {
			if (resourceMessage != null) {
				resourceMessage.stop();
				resourceMessage = null;
			}
			return;
		}
		if (!selecting) {
			return;
		}
		final long now = System.currentTimeMillis();
		if (resourceMessage != null && now - resourceMessageTime < 200) {
			return;
		}
		final String text = "checking song files : " + progress.processed() + " / " + progress.total()
				+ " (" + (int) (progress.processed() * 100L / progress.total()) + "%)";
		if (resourceMessage == null) {
			resourceMessage = messages.get().addMessage(text, text + "0123456789", Color.CYAN, 1);
		} else {
			resourceMessage.setText(text);
		}
		resourceMessageTime = now;
	}

	private static String songUpdateText(SongUpdateTask task) {
		final SongUpdateTask.Progress progress = task.progress();
		return "updating folder : " + (task.path() == null ? "ALL" : task.path()) + switch (progress.phase()) {
			case QUEUED, SCANNING -> "  scanning " + progress.found();
			case UPDATING, WAITING -> "  " + progress.processed() + " / " + progress.total()
					+ " (" + (int) (Math.max(0, progress.ratio()) * 100) + "%)";
			case FINISHING, ENDED -> "  finishing";
		};
	}

	void updateTable(TableDataAccessor.TableAccessor accessor, Consumer<TableData> updated) {
		if (updateTable == null || !updateTable.isAlive()) {
			updateTable = new TableUpdateThread(accessor, updated);
			updateTable.start();
		} else {
			Logger.getGlobal().warning("難易度表更新中のため、更新要求は取り消されました");
		}
	}

	void startDownloader(DownloaderManifest manifest, String hostVersion) {
		download = new SongDownloadService(manifest, config::getBmsroot, hostVersion);
		download.start();
	}

	void closeDownloader() {
		if (download != null) {
			download.close();
		}
	}

	/** 外部楽曲ダウンローダー。有効でなければ null */
	SongDownloadService downloader() {
		return download;
	}

	/** @return 要求を送った、または既に処理中なら true。ダウンローダーを使えなければ false */
	boolean requestDownload(SongData song, String tableUrl) {
		if (download == null) {
			return false;
		}
		DownloadRequest request = DownloadRequest.of(song, tableUrl);
		if (request == null) {
			return false;
		}
		return switch (download.submit(request)) {
		case QUEUED -> {
			messages.get().addMessage("download requested: " + request.displayName(), 3000, Color.LIME, 1);
			yield true;
		}
		case ALREADY_QUEUED -> true;
		case UNAVAILABLE -> false;
		};
	}

	/** ダウンローダーの結果を受け取り、進捗を表示する（メインスレッド） */
	void showDownloads() {
		if (download == null) {
			return;
		}
		for (SongDownloadService.Event event : download.drainEvents()) {
			if (event instanceof SongDownloadService.Completed completed) {
				for (String folder : completed.folders()) {
					if (!downloadedFolders.contains(folder)) {
						downloadedFolders.add(folder);
					}
				}
				messages.get().addMessage("download completed: " + completed.request().displayName(), 5000, Color.LIME, 1);
			} else if (event instanceof SongDownloadService.LibraryAdded added) {
				for (String folder : added.folders()) {
					if (!downloadedFolders.contains(folder)) {
						downloadedFolders.add(folder);
					}
				}
				messages.get().addMessage("songs added by downloader: " + added.folders().size() + " folder(s)", 5000, Color.LIME, 1);
			} else if (event instanceof SongDownloadService.Failed failed) {
				messages.get().addMessage("download failed: " + failed.request().displayName() + " : "
						+ failed.error().getMessage(), 8000, Color.RED, 1);
			} else if (event instanceof SongDownloadService.Notice notice) {
				messages.get().addMessage(notice.message(), 8000, notice.error() ? Color.RED : Color.LIME, 1);
			}
		}
		// メッセージのフォントは作成時の文字だけを持つため、文言が変わったら作り直す（1秒に1回まで）
		String status = download.getStatusText();
		long now = System.currentTimeMillis();
		if (status == null) {
			if (downloadMessage != null) {
				downloadMessage.stop();
				downloadMessage = null;
				downloadMessageText = null;
			}
		} else if (!status.equals(downloadMessageText) && now - downloadMessageTime >= 1000) {
			if (downloadMessage != null) {
				downloadMessage.stop();
			}
			downloadMessage = messages.get().addMessage(status, Color.LIME, 1);
			downloadMessageText = status;
			downloadMessageTime = now;
		}
	}

	/**
	 * 難易度表更新用スレッド
	 *
	 * @author exch
	 */
	private final class TableUpdateThread extends Thread {

		private final TableDataAccessor.TableAccessor accessor;
		private final Consumer<TableData> updated;

		TableUpdateThread(TableDataAccessor.TableAccessor accessor, Consumer<TableData> updated) {
			this.accessor = accessor;
			this.updated = updated;
		}

		@Override
		public void run() {
			Message message = messages.get().addMessage("updating table : " + accessor.name, Color.CYAN, 1);
			try {
				TableData td = accessor.read();
				if (td != null) {
					accessor.write(td);
					updated.accept(td);
				}
			} catch (RuntimeException e) {
				Logger.getGlobal().log(java.util.logging.Level.WARNING, "難易度表更新失敗", e);
			} finally {
				message.stop();
			}
		}
	}
}

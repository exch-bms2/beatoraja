package bms.player.beatoraja;

import java.util.Calendar;
import java.util.function.Consumer;

import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.download.SongDownloadService;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.ir.IRStatus;
import bms.player.beatoraja.ir.RankingDataCache;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.song.preview.PreviewMusicProcessor;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.song.SongInformationAccessor;
import bms.player.beatoraja.table.TableDataAccessor;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * 各画面が使う、ゲーム本体の機能。
 *
 * <p>画面は {@link MainState#main} からこれを使い、本体の実装({@code MainController})を参照しない。
 */
public interface GameContext {
	// 設定
	Config getConfig();

	PlayerConfig getPlayerConfig();

	void saveConfig();

	/** @return プレイヤー設定を保存できたか */
	boolean saveConfigAndReportPlayerResult();

	void toggleScreenMode();

	void toggleVsync();

	// 画面の間で共有するもの
	PlayerResource getPlayerResource();

	TimerManager getTimer();

	SpriteBatch getSpriteBatch();

	BMSPlayerInputProcessor getInputProcessor();

	AudioDriver getAudioProcessor();

	SystemSoundManager getSoundManager();

	/** 曲のプレビュー再生。前の画面で使ったものがあれば引き継ぐ */
	PreviewMusicProcessor enterSongPreview();

	MessageBoard getMessageRenderer();

	SkinOffset getOffset(int index);

	// 画面の切り替え
	MainState getCurrentState();

	void changeState(MainStateType state);

	void exit();

	// 楽曲とスコア
	SongDatabaseAccessor getSongDatabase();

	SongInformationAccessor getInfoDatabase();

	PlayDataAccessor getPlayDataAccessor();

	RivalDataAccessor getRivalDataAccessor();

	/**
	 * ライバルの一覧が更新されていれば、選択できるターゲットに反映する。描画スレッドから呼ぶ
	 *
	 * @return 一覧が更新されていたか
	 */
	boolean refreshRivalTargets();

	/** 楽曲更新を依頼する。更新中なら、終わってから行う */
	void updateSong(String path);

	/**
	 * 難易度表をバックグラウンドで読み直して保存する
	 *
	 * @param updated 読み直した内容を受け取る。更新用のスレッドから呼ばれる
	 */
	void updateTable(TableDataAccessor.TableAccessor accessor, Consumer<TableData> updated);

	/** 外部楽曲ダウンローダー。有効でなければ null */
	SongDownloadService getSongDownloadService();

	/**
	 * 楽曲のダウンロードを要求する。
	 *
	 * @param tableUrl 楽曲を選んだ難易度表のURL。なければ null
	 * @return 要求を送った、または既に処理中なら true。ダウンローダーを使えなければ false
	 */
	boolean requestSongDownload(SongData song, String tableUrl);

	// IR
	/** ログイン済みのIR */
	IRStatus[] getIRStatus();

	RankingDataCache getRankingDataCache();

	void openFavoriteReview();

	void syncReviewLevel(String sha256, double level, int lnmode);

	int getReviewLnMode(SongData song);

	// OBSの録画
	void obsPlayEnded();

	void obsReplaySaved();

	// 時刻と版
	/** 起動してからの時間(ms) */
	long getPlayTime();

	/** 現在時刻。同じオブジェクトを使い回す */
	Calendar getCurrnetTime();

	String getVersionName();
}

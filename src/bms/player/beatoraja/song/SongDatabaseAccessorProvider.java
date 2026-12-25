package bms.player.beatoraja.song;

import java.io.File;

import bms.player.beatoraja.Config;

/** 設定に合う楽曲データベースを開き、設定が変わるまで使い回す。 / Opens the song database for a config and reuses it until the config changes. */
public final class SongDatabaseAccessorProvider {

	// Change to BATCHED after comparing songdata.db update performance on target environments.
	private static final SQLiteSongDatabaseAccessor.SongUpdaterType SONG_UPDATER_TYPE = SQLiteSongDatabaseAccessor.SongUpdaterType.BATCHED;

	private SongDatabaseAccessor songdb;

	private String songpath;

	private String reviewpath;

	private boolean scanSongArchives;

	private Config.SongArchiveExtractMode songArchiveExtractMode;

	public synchronized SongDatabaseAccessor get(Config config) throws ClassNotFoundException {
		return get(config, config.getPlayername());
	}

	public synchronized SongDatabaseAccessor get(Config config, String playername) throws ClassNotFoundException {
		String nextSongpath = config.getSongpath();
		String nextReviewpath = getSongReviewPath(config, playername);
		if (songdb == null || !nextSongpath.equals(songpath) || !nextReviewpath.equals(reviewpath)
				|| config.isScanSongArchives() != scanSongArchives
				|| config.getSongArchiveExtractMode() != songArchiveExtractMode) {
			Class.forName("org.sqlite.JDBC");
			songdb = new SQLiteSongDatabaseAccessor(nextSongpath, config.getBmsroot(), nextReviewpath,
					SONG_UPDATER_TYPE, config.isScanSongArchives(), config.getSongArchiveExtractMode());
			songpath = nextSongpath;
			reviewpath = nextReviewpath;
			scanSongArchives = config.isScanSongArchives();
			songArchiveExtractMode = config.getSongArchiveExtractMode();
		}
		return songdb;
	}

	private String getSongReviewPath(Config config, String playername) {
		return config.getPlayerpath() + File.separatorChar + playername + File.separatorChar + "songreview.db";
	}
}

package bms.player.beatoraja.song;

/**
 * 楽曲データベースへのアクセスインターフェイス
 * 
 * @author exch
 */
public interface SongDatabaseAccessor {
	default SongData[] getAllSongDatas() { return getSongDatasByText(""); }

	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public SongData[] getSongDatas(String key, String value);

	/**
	 * MD5/SHA256で指定した楽曲をまとめて取得する
	 * 
	 * @param hashes
	 *            楽曲のハッシュ
	 * @return
	 */
	public SongData[] getSongDatas(String[] hashes);

	/**
	 * スコアデータベース、スコアログデータベース、譜面情報データベースを跨いでSQLで問い合わせを行う
	 * 
	 * @param sql
	 *            SQL
	 * @param score
	 *            スコアデータベースのパス
	 * @param scorelog
	 *            スコアログデータベースのパス
	 * @param info
	 *            譜面情報データベースのパス
	 * @return
	 */
	public SongData[] getSongDatas(String sql, String score, String scorelog, String info);
	default SongData[] getSongDatasForScoring(String sql, String score, String scorelog, String info, int lnmode) {
		return getSongDatas(sql, score, scorelog, info);
	}
	record ScoringSource(String rule, String score, String scorelog) {}
	record ScoringTarget(String rule, int mode) {}
	/** Resolves scoring rule and mode from lightweight chart metadata (sha256, mode, feature, path). */
	@FunctionalInterface
	interface ScoringTargetResolver {
		ScoringTarget resolve(SongData song);
	}
	default SongData[] getSongDatasForScoring(String sql, java.util.List<ScoringSource> sources,
			ScoringTargetResolver resolver, String info, int lnmode) {
		var applied = new java.util.HashMap<String, String>();
		var modes = new java.util.HashMap<String, Integer>();
		for (var song : getAllSongDatas()) {
			var target = resolver.resolve(song);
			applied.put(song.getSha256(), target.rule());
			modes.put(song.getSha256(), target.mode());
		}
		return getSongDatasForScoring(sql, sources, applied, modes, info, lnmode);
	}
	default SongData[] getSongDatasForScoring(String sql, java.util.List<ScoringSource> sources,
			java.util.Map<String, String> rules, java.util.Map<String, Integer> modes, String info, int lnmode) {
		return getSongDatasForScoring(sql, sources, rules, info, lnmode);
	}
	default SongData[] getSongDatasForScoring(String sql, java.util.List<ScoringSource> sources,
			java.util.Map<String, String> rules, String info, int lnmode) {
		var results = new java.util.LinkedHashMap<String, SongData>();
		for (var source : sources) for (var song : getSongDatasForScoring(sql, source.score(), source.scorelog(), info, lnmode)) {
			if (source.rule().equals(rules.get(song.getSha256()))) results.put(song.getSha256() + song.getPath(), song);
		}
		return results.values().toArray(SongData[]::new);
	}

	public void setSongDatas(SongData[] songs);

	public default void setSongReviews(SongData[] songs) {
		setSongDatas(songs);
	}

	/** Updates the current player's review level without modifying song metadata. */
	default boolean setSongReviewLevel(SongData song, double level) {
		return false;
	}

	default bms.player.beatoraja.ir.IRReviewState getIRReview(String account, String sha256, int lnmode) { return null; }

	default void setIRReview(String account, bms.player.beatoraja.ir.IRReviewState state) { }

	default SongReview getSongReview(String sha256) {
		return null;
	}

	public SongData[] getSongDatasByText(String text);

	/**
	 * 楽曲を取得する
	 * 
	 * @param key
	 *            属性
	 * @param value
	 *            属性値
	 * @return 検索結果
	 */
	public FolderData[] getFolderDatas(String key, String value);

	/**
	 * データベースを更新する
	 * 
	 * @param updatepath
	 *            更新するフォルダのパス。全更新する場合はnull
	 * @param updateAll
	 *            更新の必要がないものも更新するかどうか
	 */
	public void updateSongDatas(String updatepath, String[] bmsroot, boolean updateAll, SongInformationAccessor info);

	/**
	 * 進捗の確認、中断、書き込みの保留ができる更新。呼び出したスレッドで行う。
	 *
	 * Updates on the calling thread; {@code task} reports progress, cancels, and holds writes back.
	 *
	 * @return 最後まで更新したら true。中断、失敗なら false / true when completed, false when cancelled or failed
	 */
	default boolean updateSongDatas(SongUpdateTask task, SongInformationAccessor info) {
		try {
			updateSongDatas(task.path(), task.bmsroot(), task.isRebuild(), info);
			return true;
		} finally {
			task.phase(SongUpdateTask.Phase.ENDED);
		}
	}

	/**
	 * Missing-resource details of a chart, or null when nothing is missing,
	 * the chart is unchecked, or this database does not record them.
	 */
	default ResourceCheck getResourceCheck(String path) {
		return null;
	}

	/** Stores a check result and the matching song.content flags. */
	default void setResourceCheck(String path, ResourceCheck check) {
	}

	/** Paths of charts whose resources have not been checked yet. */
	default java.util.List<String> getResourceUncheckedPaths(int limit) {
		return java.util.Collections.emptyList();
	}

	/**
	 * Checks up to {@code limit} charts not yet checked (rows of databases
	 * created before the check existed). Returns how many were processed; 0
	 * when none are left.
	 */
	default int checkUncheckedResources(int limit) {
		return 0;
	}

	/** As above, but pauses, also between checking and writing, while {@code held} is true. */
	default int checkUncheckedResources(int limit, java.util.function.BooleanSupplier held) {
		return checkUncheckedResources(limit);
	}

	/** Number of charts whose resources have not been checked yet. */
	default int countUncheckedResourceSongs() {
		return 0;
	}

	/** Number of charts with a missing #WAV or #BMP file. */
	default int countMissingResourceSongs() {
		return 0;
	}
}

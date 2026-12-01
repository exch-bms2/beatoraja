package bms.player.beatoraja.song;

import java.util.logging.Logger;

import bms.model.BMSModel;

/**
 * Checks a chart's resources when it is loaded for play. The result updates the
 * playing {@link SongData} (for play-screen skin properties) and corrects
 * songdata.db, which catches changes the incremental update cannot see, such as
 * files deleted from a subfolder.
 */
public final class ResourceCheckTask {

	private ResourceCheckTask() {
	}

	/**
	 * Details of a song's missing resources, loading them from the database the
	 * first time. Null when nothing is missing or the song is unchecked.
	 */
	public static ResourceCheck details(SongData song, SongDatabaseAccessor database) {
		if (song == null) {
			return null;
		}
		if (!song.isResourceCheckLoaded()) {
			ResourceCheck check = null;
			final String path = song.getPath();
			if ((song.getContent() & (SongData.CONTENT_MISSING_RESOURCE | SongData.CONTENT_MISSING_IMAGE)) != 0
					&& database != null && path != null && !path.isEmpty()) {
				check = database.getResourceCheck(path);
			}
			song.setResourceCheck(check);
			song.setResourceCheckLoaded(true);
		}
		return song.getResourceCheck();
	}

	/**
	 * @param database null when the song is not registered (e.g. drag and drop)
	 */
	public static void start(SongData song, BMSModel model, SongResource chartResource, SongDatabaseAccessor database) {
		if (song == null || model == null || chartResource == null) {
			return;
		}
		Thread thread = new Thread(() -> run(song, model, chartResource, database), "resource-check");
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		thread.start();
	}

	static void run(SongData song, BMSModel model, SongResource chartResource, SongDatabaseAccessor database) {
		final ResourceCheck check;
		try {
			check = ResourceChecker.check(model, ResourceResolver.Lookup.of(chartResource.parent()));
		} catch (Exception e) {
			Logger.getGlobal().warning("リソースチェック失敗 : " + chartResource.displayPath() + " : " + e.getMessage());
			return;
		}
		final int before = song.getContent();
		final int after = check.applyContent(before);
		song.setResourceCheck(check.isComplete() ? null : check);
		song.setResourceCheckLoaded(true);
		song.setContent(after);
		if (!check.isComplete()) {
			Logger.getGlobal().info("リソース不足 : " + chartResource.displayPath() + " キー音 "
					+ check.getSoundMissingEvents() + "/" + check.getSoundEvents() + " BGA " + check.getBgaMissing()
					+ "/" + check.getBgaRefs());
		}
		final String path = song.getPath();
		if (database != null && path != null && !path.isEmpty()
				&& (before != after || !check.isComplete())) {
			database.setResourceCheck(path, check);
		}
	}
}

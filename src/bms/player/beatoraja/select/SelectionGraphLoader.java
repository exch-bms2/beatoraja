package bms.player.beatoraja.select;

import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;

import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongInformation;

/** The currently selected song alone borrows the decoded graph. */
final class SelectionGraphLoader extends Thread {
	final SongData song;
	private final PlayerResource resource;
	private final int lnmode;
	private volatile boolean cancelled;

	SelectionGraphLoader(SongData song, PlayerResource resource, int lnmode) {
		super("selection-note-graph");
		this.song = song;
		this.resource = resource;
		this.lnmode = lnmode;
		setDaemon(true);
	}

	@Override
	public void run() {
		try {
			if (cancelled) return;
			var model = resource.loadBMSModel(Path.of(song.getPath()), lnmode);
			if (cancelled || model == null) return;
			var info = SongInformation.isAnalyzable(model) ? new SongInformation(model) : null;
			synchronized (this) {
				if (!cancelled) song.setSelectionGraph(new SongData.SelectionGraph(model, info));
			}
		} catch (RuntimeException e) {
			if (!cancelled) Logger.getGlobal().log(Level.WARNING, "ノーツグラフ読み込み失敗 : " + song.getPath(), e);
		}
	}

	synchronized void cancelLoad() {
		cancelled = true;
		song.setSelectionGraph(null);
		interrupt();
	}
}

package bms.player.beatoraja.select;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.logging.Logger;

import bms.player.beatoraja.PixmapResourcePool;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongResources;

/** One worker owns both pools for one visit to music select. */
final class SelectionImages extends Thread {
	private static final int[] OFFSETS = {0, 1, -1, 2, -2};
	private final PixmapResourcePool banners, stages;
	private Set<SongBar> window = Set.of();
	private boolean pending, closed;
	private boolean changed;

	SelectionImages(PixmapResourcePool banners, PixmapResourcePool stages) {
		super("selection-images");
		this.banners = banners;
		this.stages = stages;
		setDaemon(true);
	}

	synchronized void request(Bar[] bars, int center) {
		if (closed) return;
		Set<SongBar> next = new LinkedHashSet<>();
		for (int i = 0; i < Math.min(OFFSETS.length, bars.length); i++) {
			int offset = OFFSETS[i];
			if (bars[Math.floorMod(center + offset, bars.length)] instanceof SongBar song && song.existsSong()) {
				next.add(song);
			}
		}
		for (SongBar song : window) {
			if (!next.contains(song)) clear(song);
		}
		window = next;
		pending = true;
		notifyAll();
	}

	private static void clear(SongBar bar) {
		bar.setBanner(null);
		bar.setStagefile(null);
	}

	synchronized void closeWindow() {
		closed = true;
		window.forEach(SelectionImages::clear);
		window = Set.of();
		interrupt();
	}

	synchronized boolean takeChange() {
		boolean result = changed;
		changed = false;
		return result;
	}

	@Override
	public void run() {
		try {
			while (true) {
				Set<SongBar> batch;
				synchronized (this) {
					while (!closed && !pending) wait();
					if (closed) return;
					batch = window;
					pending = false;
				}
				for (SongBar bar : batch) {
					if (!load(batch, bar, true) || !load(batch, bar, false)) break;
				}
				// Evict even when scrolling cancelled the pass. Shared images stay alive.
				synchronized (this) {
					banners.retainOnly(p -> window.stream().anyMatch(b -> b.getBanner() == p.getPixmap()));
					stages.retainOnly(p -> window.stream().anyMatch(b -> b.getStagefile() == p.getPixmap()));
				}
			}
		} catch (InterruptedException stopped) {
			Thread.currentThread().interrupt();
		} finally {
			banners.dispose();
			stages.dispose();
		}
	}

	private boolean load(Set<SongBar> batch, SongBar bar, boolean banner) {
		synchronized (this) {
			if (window != batch) return false;
			if ((banner ? bar.getBanner() : bar.getStagefile()) != null) return true;
		}
		var song = bar.getSongData();
		String name = banner ? song.getBanner() : song.getStagefile();
		if (name == null || name.isEmpty()) return true;
		try {
			var directory = SongResources.fromPath(Path.of(song.getPath())).parent();
			var image = ResourceResolver.resolveFile(directory, name);
			if (image.exists()) {
				var pixmap = (banner ? banners : stages).getPixmap(image);
				synchronized (this) {
					if (window != batch) return false;
					if (banner) bar.setBanner(pixmap);
					else bar.setStagefile(pixmap);
					changed = true;
				}
			}
		} catch (Exception e) {
			Logger.getGlobal().warning("選曲画像の読み込み失敗 : " + name + " : " + e);
		}
		return true;
	}
}

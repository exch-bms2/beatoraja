package bms.player.beatoraja.select;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

import bms.player.beatoraja.PixmapResourcePool;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.song.archive.SongArchives;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.GdxNativesLoader;

public final class SelectionImagesTest {
	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		Path dir = Files.createTempDirectory("selection-images");
		try {
			var bars = new SongBar[20];
			for (int i = 0; i < bars.length; i++) {
				SongData song = new SongData();
				song.setPath(dir.resolve(i + ".bms").toString());
				song.setBanner(i + ".png");
				song.setStagefile(i + ".png");
				ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", dir.resolve(i + ".PNG").toFile());
				bars[i] = new SongBar(song);
			}
			checkWindow(bars);
			checkShutdown(bars);
			checkCase(dir);
		} finally {
			TestFiles.deleteTree(dir);
		}
	}

	private static void checkWindow(SongBar[] bars) throws Exception {
		var banners = new PixmapResourcePool();
		var stages = new PixmapResourcePool();
		var worker = new SelectionImages(banners, stages);
		worker.start();
		try {
			worker.request(bars, 0);
			await(worker, () -> bars[18].getStagefile() != null && worker.getState() == Thread.State.WAITING);
			check(bars[3].getBanner() == null && banners.size() == 5 && stages.size() == 5);
			Pixmap old = bars[0].getBanner();
			for (int i = 1; i <= 10; i++) worker.request(bars, i);
			await(worker, () -> bars[8].getStagefile() != null && worker.getState() == Thread.State.WAITING);
			check(bars[0].getBanner() == null && old.isDisposed());
			check(banners.size() == 5 && stages.size() == 5);
		} finally {
			worker.closeWindow();
			worker.join(3000);
		}
		check(!worker.isAlive() && banners.size() == 0 && stages.size() == 0);
	}

	private static void checkShutdown(SongBar[] bars) throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		var banners = new PixmapResourcePool() {
			@Override public Pixmap getPixmap(SongResource image) {
				started.countDown();
				try {
					Thread.sleep(10000);
				} catch (InterruptedException expected) {
					// Simulate a decoder returning an image after cancellation.
				}
				return super.getPixmap(image);
			}
		};
		var worker = new SelectionImages(banners, new PixmapResourcePool());
		worker.start();
		worker.request(bars, 0);
		check(started.await(3, TimeUnit.SECONDS));
		worker.closeWindow();
		worker.join(3000);
		check(!worker.isAlive() && banners.size() == 0 && bars[0].getBanner() == null);

		var selector = KeyboardQueueTestSupport.allocate(MusicSelector.class);
		var manager = new BarManager(selector);
		var loader = new BarManager.BarContentsLoaderThread(selector, bars);
		manager.loader = loader;
		manager.suspendLoading();
		check(manager.loader == null);
		loader.run(); // No attempt to touch the uninitialized player or information DB.
	}

	private static void checkCase(Path root) throws Exception {
		Path sound = Files.write(root.resolve("Kick.OGG"), new byte[]{1});
		Path[] paths = AudioDriver.getPaths(root.resolve("kick.wav").toString());
		check(paths.length == 1 && Files.isSameFile(paths[0], sound));

		Path zip = root.resolve("chart.zip");
		try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
			for (String name : new String[]{"chart.bms", "Fx/Kick.OGG", "Cover.PNG", "cover.png", "Intro.MP4"}) {
				out.putNextEntry(new ZipEntry(name));
				out.write(1);
				out.closeEntry();
			}
		}
		Path chart = SongArchives.virtualPath(zip, "chart.bms");
		var directory = SongResources.fromPath(chart).parent();
		var lookup = ResourceResolver.Lookup.of(directory);
		check("Fx/Kick.OGG".equals(ResourceResolver.resolveSound("fx\\kick.wav", lookup)));
		check("Intro.MP4".equals(ResourceResolver.resolveBga("intro.mp4", lookup)));
		check("cover.png".equals(ResourceResolver.resolveFile(directory, "cover.png").name()));
		check("Cover.PNG".equals(ResourceResolver.resolveFile(directory, "COVER.PNG").name()));
		check(lookup.find("missing.png") == null);
		SongData song = new SongData();
		song.setPath(chart.toString());
		song.setPreview("fx/kick.ogg");
		check("Kick.OGG".equals(PreviewMusicProcessor.resolvePreviewResource(song).name()));
	}

	private static void await(SelectionImages worker, BooleanSupplier condition) throws Exception {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (System.nanoTime() < end) {
			synchronized (worker) {
				if (condition.getAsBoolean()) return;
			}
			Thread.sleep(5);
		}
		throw new AssertionError("Window did not finish loading");
	}

	private static void check(boolean ok) {
		if (!ok) throw new AssertionError();
	}
}

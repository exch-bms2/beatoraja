package bms.player.beatoraja.config;

import java.io.IOException;
import java.nio.file.*;
import java.util.logging.Logger;
import static java.nio.file.StandardWatchEventKinds.*;

/** Poll on the render thread and coalesce the writes from one editor save. */
final class PreviewWatcher implements AutoCloseable {
	private WatchService service;
	private long deadline;

	void watch(Path skin) {
		close();
		Path root = skin.toAbsolutePath().getParent();
		try {
			service = root.getFileSystem().newWatchService();
			try (var paths = Files.walk(root)) {
				for (Path dir : paths.filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)).toList()) {
					dir.register(service, ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE);
				}
			}
		} catch (IOException | RuntimeException e) {
			close();
			Logger.getGlobal().warning("Skin watch failed: " + root + " : " + e);
		}
	}

	boolean changed() {
		if (service == null) return false;
		for (WatchKey key; (key = service.poll()) != null; key.reset()) {
			for (var event : key.pollEvents()) {
				if (event.kind() == OVERFLOW || relevant(event.context().toString())) {
					deadline = System.nanoTime() + 250_000_000L;
				}
			}
		}
		if (deadline == 0 || System.nanoTime() - deadline < 0) return false;
		deadline = 0;
		return true;
	}

	static boolean relevant(String name) {
		return name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(lua|luaskin|json|png|jpg|jpeg|bmp|webp|fnt|ttf|otf)");
	}

	@Override public void close() {
		deadline = 0;
		if (service == null) return;
		try {
			service.close();
		} catch (IOException e) {
			Logger.getGlobal().warning(e.toString());
		}
		service = null;
	}
}

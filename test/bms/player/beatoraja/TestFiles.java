package bms.player.beatoraja;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

/** Temporary files of tests. */
public final class TestFiles {

	private static final long RELEASE_MILLIS = 10_000;

	private TestFiles() {
	}

	/**
	 * Deletes a folder of a finished test. Windows refuses to delete an open file, and database accessors keep idle
	 * connections until they are garbage collected ({@link PooledSQLiteDataSource}), so collect them and try again.
	 * Accessors must no longer be referenced: not from static fields nor from the calling method.
	 */
	public static void deleteTree(Path root) throws IOException {
		final long deadline = System.currentTimeMillis() + RELEASE_MILLIS;
		while (true) {
			try {
				final List<Path> paths;
				try (var files = Files.walk(root)) {
					paths = files.sorted(Comparator.reverseOrder()).toList();
				}
				for (Path path : paths) {
					Files.deleteIfExists(path);
				}
				return;
			} catch (IOException e) {
				if (System.currentTimeMillis() >= deadline) {
					throw e;
				}
				System.gc();
				try {
					Thread.sleep(50);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					throw e;
				}
			}
		}
	}
}

package bms.player.beatoraja.song.archive;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Entry names of the most recently used archives, for existence checks. A chart
 * is checked against thousands of candidate names, and reading an archive's
 * index costs far more than the check itself.
 *
 * <p>Every lookup compares the archive's size, modification time and file key,
 * so a replaced archive is read again. No archive is kept open.</p>
 *
 * <p>Thread-safe: charts of one archive are checked in parallel, and concurrent
 * first lookups share a single read.</p>
 */
final class ArchiveIndexCache {

	/** Reads the normalized entry names of an archive. */
	@FunctionalInterface
	interface Reader {
		List<String> listEntries(Path archive) throws IOException;
	}

	private record Stamp(long size, FileTime modified, Object fileKey) {
		static Stamp of(Path archive) throws IOException {
			final BasicFileAttributes attributes = Files.readAttributes(archive, BasicFileAttributes.class);
			return new Stamp(attributes.size(), attributes.lastModifiedTime(), attributes.fileKey());
		}
	}

	private record Index(Stamp stamp, Set<String> entries) {
	}

	private static final class Slot {
		private volatile Index index;

		private Set<String> entries(Stamp stamp) {
			final Index current = index;
			return current != null && Objects.equals(current.stamp(), stamp) ? current.entries() : null;
		}
	}

	private final Reader reader;
	/** Guarded by itself. */
	private final Map<Path, Slot> slots;

	ArchiveIndexCache(int capacity, Reader reader) {
		this.reader = reader;
		this.slots = new LinkedHashMap<>(16, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<Path, Slot> eldest) {
				return size() > capacity;
			}
		};
	}

	Set<String> entries(Path archive) throws IOException {
		final Stamp stamp;
		try {
			stamp = Stamp.of(archive);
		} catch (IOException e) {
			// Missing or unreadable: let the reader report it.
			return new LinkedHashSet<>(reader.listEntries(archive));
		}
		final Slot slot;
		synchronized (slots) {
			slot = slots.computeIfAbsent(archive, key -> new Slot());
		}
		Set<String> entries = slot.entries(stamp);
		if (entries != null) {
			return entries;
		}
		synchronized (slot) {
			entries = slot.entries(stamp);
			if (entries == null) {
				entries = new LinkedHashSet<>(reader.listEntries(archive));
				// If the archive changed while it was being read, the next lookup sees
				// another stamp and reads it again.
				slot.index = new Index(stamp, entries);
			}
			return entries;
		}
	}
}

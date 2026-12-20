package bms.player.beatoraja.song;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Existence lookup for files next to a chart, backed by one directory listing
 * per (sub)directory instead of one stat per candidate name. Used while
 * updating songdata.db, where a folder's charts and all their extension
 * fallbacks are checked together.
 *
 * <p>Names are matched exactly first. A name that only matches ignoring case or
 * Unicode normalization (NFC/NFD on macOS) is confirmed with {@link Files#exists},
 * so the result follows the file system's own rules, as the loaders do.</p>
 *
 * <p>Thread-safe without locking on lookups: the charts of one folder are
 * checked in parallel while decoding.</p>
 */
final class FolderLookup implements ResourceResolver.Lookup {

	private final Path directory;
	private final DirectoryLookup fallback;
	private final Map<String, Optional<Listing>> listings = new ConcurrentHashMap<>();

	private record Listing(Set<String> exact, Set<String> lower) {
	}

	FolderLookup(Path directory) {
		this.directory = directory;
		fallback = new DirectoryLookup(SongResources.local(directory));
	}

	@Override
	public boolean exists(String relativePath) throws IOException {
		if (relativePath.indexOf('/') < 0 && relativePath.indexOf('\\') < 0 && relativePath.indexOf(':') < 0) {
			// Common case: a file directly next to the chart.
			if (relativePath.isEmpty()) {
				return false;
			}
			final Listing listing = listing("");
			if (listing == null) {
				return statExists(relativePath);
			}
			return listing.exact().contains(relativePath)
					|| (listing.lower().contains(key(relativePath)) && statExists(relativePath));
		}
		final String normalized = relativePath.replace('\\', '/');
		final int separator = normalized.lastIndexOf('/');
		final String parent = separator >= 0 ? normalized.substring(0, separator) : "";
		final String name = normalized.substring(separator + 1);
		if (name.isEmpty() || parent.contains("..") || parent.startsWith("/") || parent.contains(":")) {
			return statExists(relativePath);
		}
		final Listing listing = listing(parent);
		if (listing == null) {
			return statExists(relativePath);
		}
		if (listing.exact().contains(name)) {
			return true;
		}
		return listing.lower().contains(key(name)) && statExists(relativePath);
	}

	@Override
	public String fallback(String name) throws IOException {
		if (!name.contains("/") && !existsIgnoringCase(name)) return null;
		return fallback.fallback(name);
	}

	/** True when a file whose name differs only in letter case exists. */
	boolean existsIgnoringCase(String relativePath) {
		final String normalized = relativePath.replace('\\', '/');
		final int separator = normalized.lastIndexOf('/');
		final String parent = separator >= 0 ? normalized.substring(0, separator) : "";
		final Listing listing = listing(parent);
		return listing != null
				&& listing.lower().contains(key(normalized.substring(separator + 1)));
	}

	private Listing listing(String parent) {
		return listings.computeIfAbsent(parent, key -> Optional.ofNullable(readListing(key))).orElse(null);
	}

	private Listing readListing(String parent) {
		Listing listing = null;
		try {
			final Path dir = parent.isEmpty() ? directory : directory.resolve(parent);
			if (Files.isDirectory(dir)) {
				Set<String> exact = new HashSet<>();
				Set<String> lower = new HashSet<>();
				try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
					for (Path child : stream) {
						final String filename = child.getFileName().toString();
						exact.add(filename);
						lower.add(key(filename));
					}
				}
				listing = new Listing(exact, lower);
			}
		} catch (IOException | InvalidPathException e) {
			listing = null;
		}
		return listing;
	}

	static String key(String name) {
		for (int i = 0; i < name.length(); i++) {
			if (name.charAt(i) >= 0x80) {
				return Normalizer.normalize(name, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
			}
		}
		return name.toLowerCase(Locale.ROOT);
	}

	private boolean statExists(String relativePath) {
		try {
			return Files.exists(directory.resolve(relativePath));
		} catch (InvalidPathException e) {
			return false;
		}
	}
}

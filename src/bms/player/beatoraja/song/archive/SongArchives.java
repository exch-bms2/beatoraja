package bms.player.beatoraja.song.archive;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BooleanSupplier;

import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

/**
 * Registry and path-based facade for song archives. Add a {@link SongArchive}
 * implementation here to support another archive format.
 */
public final class SongArchives {

	private static final String ARCHIVE_STORAGE_DIRECTORY = ".beatoraja-archives";
	private static final List<SongArchive> ARCHIVES = List.of(new ZipSongArchive(), new RarSongArchive());
	/** An update works on one archive at a time; a few more cover the playing song and its neighbours. */
	private static final int INDEX_CACHE_CAPACITY = 4;
	private static final ArchiveIndexCache INDEXES = new ArchiveIndexCache(INDEX_CACHE_CAPACITY,
			SongArchives::listEntries);
	private static final LongAdder INDEX_READS = new LongAdder();

	private SongArchives() {
	}

	public static boolean isSupportedArchive(Path path) {
		return archiveFor(path) != null;
	}

	/** Converts a local or virtual archive path into a resource abstraction. */
	public static SongResource resource(Path path) {
		ArchivePath archivePath = parse(path);
		return archivePath == null ? SongResources.local(path)
				: new ArchiveSongResource(archivePath.archive(), archivePath.entryName(), archivePath.visibleRoot(),
						archivePath.directory());
	}

	public static Path virtualPath(Path archive, String entryName) {
		return Path.of(archive + "!/" + normalizeEntryName(entryName));
	}

	/**
	 * Returns an archive path whose visible hierarchy omits one shared top-level
	 * directory while preserving the actual archive entry name internally.
	 */
	public static Path virtualPath(Path archive, String entryName, String rootDirectory) {
		String normalizedEntryName = normalizeEntryName(entryName);
		if (rootDirectory == null) {
			return virtualPath(archive, normalizedEntryName);
		}
		String normalizedRootDirectory = normalizeRootDirectory(rootDirectory);
		if (!normalizedEntryName.startsWith(normalizedRootDirectory + "/")) {
			throw new IllegalArgumentException("Archive entry is not inside the root directory: " + entryName);
		}
		return Path.of(archive + "!-" + normalizedRootDirectory + "/"
				+ normalizedEntryName.substring(normalizedRootDirectory.length() + 1));
	}

	public static Path virtualRoot(Path archive) {
		return Path.of(archive + "!");
	}

	public static Path virtualRoot(Path archive, String rootDirectory) {
		return rootDirectory == null ? virtualRoot(archive)
				: Path.of(archive + "!-" + normalizeRootDirectory(rootDirectory));
	}

	public static boolean isVirtualPath(Path path) {
		return parse(path) != null;
	}

	/** Returns the local archive file backing a virtual archive path, if any. */
	public static Path archivePath(Path path) {
		ArchivePath archivePath = parse(path);
		return archivePath != null ? archivePath.archive() : null;
	}

	public static String entryName(Path path) {
		ArchivePath archivePath = parse(path);
		return archivePath != null ? archivePath.entryName() : null;
	}

	public static InputStream openStream(Path path) throws IOException {
		ArchivePath archivePath = parse(path);
		return archivePath == null ? Files.newInputStream(path) : openEntry(archivePath.archive(), archivePath.entryName());
	}

	/**
	 * Returns an ordinary path for a regular path or materializes one archive
	 * entry. This deliberately never extracts an entire archive.
	 */
	public static Path resolve(Path path) throws IOException {
		return resource(path).materialize();
	}

	/**
	 * Extracts one archived chart and the audio files in and below its directory,
	 * keeping their relative layout, and returns the extracted chart. Videos,
	 * images and other charts stay in the archive. The caller owns {@code root}.
	 */
	public static Path extractChartWithAudio(Path chart, Path root, long maxSize, BooleanSupplier active)
			throws IOException {
		ArchivePath source = parse(chart);
		if (source == null || source.directory()) {
			throw new IOException("Not an archived chart: " + chart);
		}
		String entry = source.entryName();
		String directory = entry.substring(0, entry.lastIndexOf('/') + 1);
		archiveForRequired(source.archive()).extract(source.archive(), root,
				name -> name.equals(entry) || name.startsWith(directory) && isAudioEntry(name), maxSize, active);
		Path extracted = root.resolve(entry);
		if (!Files.isRegularFile(extracted)) {
			throw new IOException("Archive entry does not exist: " + chart);
		}
		return extracted;
	}

	private static boolean isAudioEntry(String entry) {
		String name = entry.toLowerCase(Locale.ROOT);
		return name.endsWith(".wav") || name.endsWith(".ogg") || name.endsWith(".mp3") || name.endsWith(".flac");
	}

	/**
	 * Expands an archive beside itself and moves the source archive into the
	 * reserved, non-scanned archive storage directory.
	 */
	public static Path expandToSongDirectory(Path archive) throws IOException {
		Path normalizedArchive = archive.toAbsolutePath().normalize();
		ArchiveContents contents = readContents(normalizedArchive);
		if (contents.entries().stream().noneMatch(SongArchives::isChartEntry)) {
			throw new IOException("Song archive does not contain a chart within one directory level: " + archive);
		}

		Path parent = normalizedArchive.getParent();
		if (parent == null) {
			throw new IOException("Song archive does not have a parent directory: " + archive);
		}
		String archiveBaseName = archiveBaseName(normalizedArchive);
		String targetName = contents.rootDirectory() != null ? contents.rootDirectory() : archiveBaseName;
		Path target = parent.resolve(targetName);
		if (Files.exists(target)) {
			throw new IOException("Song archive destination already exists: " + target);
		}

		Path staging = Files.createTempDirectory(parent, "." + archiveBaseName + "-extract-");
		try {
			archiveForRequired(normalizedArchive).extract(normalizedArchive, staging);
			Path extractedRoot = contents.rootDirectory() != null ? staging.resolve(contents.rootDirectory()) : staging;
			if (!Files.isDirectory(extractedRoot)) {
				throw new IOException("Song archive root was not extracted: " + normalizedArchive);
			}

			Path archiveStorage = parent.resolve(ARCHIVE_STORAGE_DIRECTORY);
			Files.createDirectories(archiveStorage);
			Path storedArchive = uniqueArchivePath(archiveStorage, normalizedArchive.getFileName().toString());
			move(normalizedArchive, storedArchive);
			try {
				move(extractedRoot, target);
			} catch (IOException e) {
				try {
					move(storedArchive, normalizedArchive);
				} catch (IOException restoreFailure) {
					e.addSuppressed(restoreFailure);
				}
				throw e;
			}
			return target;
		} finally {
			deleteRecursively(staging);
		}
	}

	public static boolean isArchiveStorageDirectory(Path directory) {
		Path name = directory.getFileName();
		return name != null && ARCHIVE_STORAGE_DIRECTORY.equals(name.toString());
	}

	/** Reads the archive's index. Existence checks use a cached copy instead. */
	public static List<String> listEntries(Path archive) throws IOException {
		final SongArchive format = archiveForRequired(archive);
		INDEX_READS.increment();
		return format.listEntries(archive);
	}

	/** How many times an archive index has been read by this process, for tests. */
	static long indexReadCount() {
		return INDEX_READS.sum();
	}

	static InputStream openEntry(Path archive, String entryName) throws IOException {
		return archiveForRequired(archive).openEntry(archive, entryName);
	}

	/** Same order as the archive listing, without re-reading it for case fallback. */
	static Iterable<String> cachedEntries(Path archive) throws IOException {
		return INDEXES.entries(archive);
	}

	static boolean hasEntry(Path archive, String entryName) throws IOException {
		return INDEXES.entries(archive).contains(entryName);
	}

	static boolean hasDirectory(Path archive, String entryName) throws IOException {
		String prefix = entryName.isEmpty() ? "" : entryName + "/";
		return INDEXES.entries(archive).stream().anyMatch(candidate -> candidate.startsWith(prefix));
	}

	static long entrySize(Path archive, String entryName) throws IOException {
		return archiveForRequired(archive).entrySize(archive, entryName);
	}

	static String archiveCacheKey(Path archive) {
		try {
			return archive.toAbsolutePath() + ":" + Files.size(archive) + ":" + Files.getLastModifiedTime(archive);
		} catch (IOException e) {
			return archive.toAbsolutePath().toString();
		}
	}

	static String resolveEntryName(String base, String relativePath) {
		String raw = (base.isEmpty() ? "" : base + "/") + relativePath.replace('\\', '/');
		String normalized = normalizeEntryNameOrNull(raw);
		if (normalized == null) {
			throw new IllegalArgumentException("Unsafe archive entry: " + relativePath);
		}
		return normalized;
	}

	/** Inspects entries and identifies a single top-level content directory. */
	public static ArchiveContents readContents(Path archive) throws IOException {
		List<String> entries = listEntries(archive);
		String rootDirectory = null;
		for (String entry : entries) {
			if (isArchiveMetadata(entry)) {
				continue;
			}
			int separator = entry.indexOf('/');
			if (separator <= 0) {
				return new ArchiveContents(entries, null);
			}
			String directory = entry.substring(0, separator);
			if (rootDirectory == null) {
				rootDirectory = directory;
			} else if (!rootDirectory.equals(directory)) {
				return new ArchiveContents(entries, null);
			}
		}
		return new ArchiveContents(entries, rootDirectory);
	}

	/** Reads a chart entry without materializing the entire archive. */
	public static byte[] readEntry(Path path) throws IOException {
		ArchivePath archivePath = parse(path);
		if (archivePath == null) {
			return Files.readAllBytes(path);
		}
		return archiveForRequired(archivePath.archive()).readEntry(archivePath.archive(), archivePath.entryName());
	}

	private static SongArchive archiveFor(Path path) {
		return ARCHIVES.stream().filter(archive -> archive.supports(path)).findFirst().orElse(null);
	}

	private static SongArchive archiveForRequired(Path path) throws IOException {
		SongArchive archive = archiveFor(path);
		if (archive == null) {
			throw new IOException("Unsupported song archive: " + path);
		}
		return archive;
	}

	private static ArchivePath parse(Path path) {
		String value = path.toString();
		String lowerCase = value.toLowerCase(Locale.ROOT);
		for (SongArchive archive : ARCHIVES) {
			for (String extension : archive.extensions()) {
				int marker = lowerCase.indexOf(extension + "!");
				if (marker < 0) {
					continue;
				}
				int archiveEnd = marker + extension.length();
				if (value.length() <= archiveEnd || value.charAt(archiveEnd) != '!') {
					continue;
				}
				if (value.length() == archiveEnd + 1) {
					return new ArchivePath(Path.of(value.substring(0, archiveEnd)), "", null, true);
				}
				char separator = value.charAt(archiveEnd + 1);
				if (separator != '/' && separator != '\\' && separator != '-') {
					continue;
				}
				if (separator == '-') {
					String rootAndEntry = value.substring(archiveEnd + 2).replace('\\', '/');
					int rootEnd = rootAndEntry.indexOf('/');
					String root = normalizeRootDirectory(rootEnd >= 0 ? rootAndEntry.substring(0, rootEnd) : rootAndEntry);
					if (rootEnd < 0) {
						return new ArchivePath(Path.of(value.substring(0, archiveEnd)), root, root, true);
					}
					String relativeEntry = normalizeEntryNameOrNull(rootAndEntry.substring(rootEnd + 1));
					if (relativeEntry != null) {
						return new ArchivePath(Path.of(value.substring(0, archiveEnd)), root + "/" + relativeEntry, root, false);
					}
				} else {
					String entryName = normalizeEntryNameOrNull(value.substring(archiveEnd + 2));
					if (entryName != null) {
						return new ArchivePath(Path.of(value.substring(0, archiveEnd)), entryName, null, false);
					}
				}
		}
		}
		return null;
	}

	private static String normalizeEntryName(String entryName) {
		String normalized = normalizeEntryNameOrNull(entryName);
		if (normalized == null) {
			throw new IllegalArgumentException("Unsafe archive entry: " + entryName);
		}
		return normalized;
	}

	private static String normalizeEntryNameOrNull(String entryName) {
		String normalized = entryName.replace('\\', '/');
		while (normalized.startsWith("./")) {
			normalized = normalized.substring(2);
		}
		if (normalized.isEmpty() || normalized.startsWith("/") || normalized.contains("//")) {
			return null;
		}
		for (String component : normalized.split("/")) {
			if (component.equals(".") || component.equals("..") || component.isEmpty()) {
				return null;
			}
		}
		return normalized;
	}

	private static String normalizeRootDirectory(String rootDirectory) {
		String normalized = normalizeEntryName(rootDirectory);
		if (normalized.indexOf('/') >= 0) {
			throw new IllegalArgumentException("Archive root directory must be a single path component: " + rootDirectory);
		}
		return normalized;
	}

	private static boolean isArchiveMetadata(String entry) {
		return entry.startsWith("__MACOSX/") || entry.startsWith("._");
	}

	/**
	 * Detects charts only at the archive root or one directory below it, before
	 * visible-root collapsing. Resource access is not subject to this depth limit.
	 */
	public static boolean isChartEntry(String entry) {
		String normalized = normalizeEntryNameOrNull(entry);
		if (normalized == null) {
			return false;
		}
		int separator = normalized.indexOf('/');
		if (separator >= 0 && normalized.indexOf('/', separator + 1) >= 0) {
			return false;
		}
		String lowerCase = normalized.toLowerCase(Locale.ROOT);
		return lowerCase.endsWith(".bms") || lowerCase.endsWith(".bme") || lowerCase.endsWith(".bml")
				|| lowerCase.endsWith(".pms") || lowerCase.endsWith(".bmson");
	}

	private static String archiveBaseName(Path archive) {
		String filename = archive.getFileName().toString();
		int extension = filename.lastIndexOf('.');
		return extension > 0 ? filename.substring(0, extension) : filename;
	}

	private static Path uniqueArchivePath(Path directory, String filename) {
		Path candidate = directory.resolve(filename);
		if (!Files.exists(candidate)) {
			return candidate;
		}
		int extension = filename.lastIndexOf('.');
		String baseName = extension > 0 ? filename.substring(0, extension) : filename;
		String suffix = extension > 0 ? filename.substring(extension) : "";
		for (int index = 1; ; index++) {
			candidate = directory.resolve(baseName + " (" + index + ")" + suffix);
			if (!Files.exists(candidate)) {
				return candidate;
			}
		}
	}

	private static void move(Path source, Path target) throws IOException {
		try {
			Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(source, target);
		}
	}

	private static void deleteRecursively(Path path) {
		try (var paths = Files.walk(path)) {
			paths.sorted(Comparator.reverseOrder()).forEach(file -> {
				try {
					Files.deleteIfExists(file);
				} catch (IOException ignored) {
				}
			});
		} catch (IOException ignored) {
		}
	}

	private record ArchivePath(Path archive, String entryName, String visibleRoot, boolean directory) {
	}

	public record ArchiveContents(List<String> entries, String rootDirectory) {
	}

}

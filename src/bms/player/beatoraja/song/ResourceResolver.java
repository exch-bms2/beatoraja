package bms.player.beatoraja.song;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import bms.player.beatoraja.video.VideoFormat;

/**
 * Resolves #WAV / #BMP definitions to the files actually loaded, including the
 * conventional extension fallbacks. The audio and BGA loaders and the resource
 * checker share these rules so that "missing" always means "will not load".
 */
public final class ResourceResolver {

	/** Audio extensions tried, in order, for a #WAV definition. */
	public static final String[] SOUND_EXTENSIONS = { ".wav", ".flac", ".ogg", ".mp3" };

	/** Picture extensions (without dot) tried for a #BMP definition. */
	public static final String[] PICTURE_EXTENSIONS = { "jpg", "jpeg", "gif", "bmp", "png", "tga" };

	/** Existence test for a path relative to the chart directory ('/' or '\' separated). */
	@FunctionalInterface
	public interface Lookup {
		boolean exists(String relativePath) throws IOException;

		/** Actual relative path when only a case-insensitive match exists. */
		default String fallback(String name) throws IOException {
			return null;
		}

		/** Never enumerate a directory when the requested name already exists. */
		default String find(String name) throws IOException {
			if (exists(name)) return name;
			String normalized = name.replace('\\', '/');
			if (!normalized.equals(name) && exists(normalized)) return normalized;
			if (normalized.startsWith("/") || normalized.contains(":")) return null;
			return fallback(normalized);
		}

		static Lookup of(SongResource directory) {
			return new DirectoryLookup(directory);
		}
	}

	public static SongResource resolveFile(SongResource directory, String name) throws IOException {
		String found = Lookup.of(directory).find(name);
		return directory.resolve(found != null ? found : name);
	}

	private ResourceResolver() {
	}

	/**
	 * Candidate names for a #WAV definition: the name itself, then the same base
	 * name with each other audio extension.
	 */
	public static List<String> soundCandidates(String name) {
		final int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		final int index = name.lastIndexOf('.');
		final boolean hasExtension = index > separator;
		final String base = hasExtension ? name.substring(0, index) : name;
		final String extension = hasExtension ? name.substring(index) : "";
		List<String> result = new ArrayList<>(SOUND_EXTENSIONS.length + 1);
		result.add(name);
		for (String candidate : SOUND_EXTENSIONS) {
			if (!candidate.equalsIgnoreCase(extension)) {
				result.add(base + candidate);
			}
		}
		return result;
	}

	/** Returns the first existing candidate for a #WAV definition, or null. */
	public static String resolveSound(String name, Lookup lookup) throws IOException {
		if (name == null || name.isEmpty()) {
			return null;
		}
		String match = lookup.find(name);
		if (match != null) return match;
		// Same order as soundCandidates(), without building the list.
		final int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		final int index = name.lastIndexOf('.');
		final boolean hasExtension = index > separator;
		final String base = hasExtension ? name.substring(0, index) : name;
		final String extension = hasExtension ? name.substring(index) : "";
		for (String candidateExtension : SOUND_EXTENSIONS) {
			if (!candidateExtension.equalsIgnoreCase(extension)) {
				final String candidate = base + candidateExtension;
				match = lookup.find(candidate);
				if (match != null) return match;
			}
		}
		return null;
	}

	/**
	 * Returns the file a #BMP definition loads, or null. Mirrors the historical
	 * BGAProcessor rules: a known movie/picture extension is retried against all
	 * extensions of that kind, otherwise movie then picture extensions are tried.
	 */
	public static String resolveBga(String name, Lookup lookup) throws IOException {
		if (name == null || name.isEmpty()) {
			return null;
		}
		final String[] movies = VideoFormat.getAllExtensions();
		final String[] pictures = PICTURE_EXTENSIONS;
		final int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		final int index = name.lastIndexOf('.');
		final boolean hasExtension = index > separator;
		final String base = hasExtension ? name.substring(0, index) : name;
		String match = hasExtension ? lookup.find(name) : null;
		if (match != null) {
			final String extension = name.substring(index + 1).toLowerCase(Locale.ROOT);
			if (Arrays.asList(movies).contains(extension)) {
				String found = first(base, movies, lookup::exists);
				return found != null ? found : match;
			} else if (Arrays.asList(pictures).contains(extension)) {
				String found = first(base, pictures, lookup::exists);
				return found != null ? found : match;
			} else {
				return match;
			}
		}
		String found = first(base, movies, lookup);
		return found != null ? found : first(base, pictures, lookup);
	}

	private static String first(String base, String[] extensions, Lookup lookup) throws IOException {
		for (String extension : extensions) {
			final String candidate = base + "." + extension;
			String match = lookup.find(candidate);
			if (match != null) return match;
		}
		return null;
	}
}

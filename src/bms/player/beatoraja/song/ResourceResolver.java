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

		static Lookup of(SongResource directory) {
			return name -> directory.resolve(name).exists();
		}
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
		if (lookup.exists(name)) {
			return name;
		}
		// Same order as soundCandidates(), without building the list.
		final int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		final int index = name.lastIndexOf('.');
		final boolean hasExtension = index > separator;
		final String base = hasExtension ? name.substring(0, index) : name;
		final String extension = hasExtension ? name.substring(index) : "";
		for (String candidateExtension : SOUND_EXTENSIONS) {
			if (!candidateExtension.equalsIgnoreCase(extension)) {
				final String candidate = base + candidateExtension;
				if (lookup.exists(candidate)) {
					return candidate;
				}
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
		if (lookup.exists(name)) {
			final int index = name.lastIndexOf('.');
			if (index != -1) {
				final String extension = name.substring(index + 1).toLowerCase(Locale.ROOT);
				final String base = name.substring(0, index);
				if (Arrays.asList(movies).contains(extension)) {
					String found = first(base, movies, lookup);
					if (found != null) {
						return found;
					}
				} else if (Arrays.asList(pictures).contains(extension)) {
					String found = first(base, pictures, lookup);
					if (found != null) {
						return found;
					}
				} else {
					return name;
				}
			}
		}
		final int index = name.lastIndexOf('.');
		final String base = index != -1 ? name.substring(0, index) : name;
		String found = first(base, movies, lookup);
		return found != null ? found : first(base, pictures, lookup);
	}

	private static String first(String base, String[] extensions, Lookup lookup) throws IOException {
		for (String extension : extensions) {
			final String candidate = base + "." + extension;
			if (lookup.exists(candidate)) {
				return candidate;
			}
		}
		return null;
	}
}

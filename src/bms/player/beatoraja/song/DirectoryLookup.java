package bms.player.beatoraja.song;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Directory listings live only for one chart load or folder scan. */
final class DirectoryLookup implements ResourceResolver.Lookup {
	private final SongResource root;
	private record Listing(Map<String, SongResource> exact, Map<String, SongResource> folded) {}
	private final Map<String, Listing> listings = new ConcurrentHashMap<>();

	DirectoryLookup(SongResource root) {
		this.root = root;
	}

	@Override
	public boolean exists(String name) throws IOException {
		return root.resolve(name).exists();
	}

	@Override
	public String fallback(String name) throws IOException {
		SongResource directory = root;
		StringBuilder result = new StringBuilder();
		for (String part : name.split("/")) {
			if (part.isEmpty() || part.equals(".")) continue;
			if (part.equals("..")) {
				directory = directory.parent();
				result.append("../");
				continue;
			}
			SongResource current = directory;
			var entries = listings.computeIfAbsent(result.toString(), key -> listing(current));
			SongResource child = entries.exact().get(part);
			if (child == null) child = entries.folded().get(FolderLookup.key(part));
			if (child == null) return null;
			result.append(child.name()).append('/');
			directory = child;
		}
		if (result.isEmpty()) return null;
		String resolved = result.substring(0, result.length() - 1);
		return exists(resolved) ? resolved : null;
	}

	private static Listing listing(SongResource directory) {
		Map<String, SongResource> exact = new HashMap<>(), folded = new HashMap<>();
		try {
			for (var child : directory.list()) {
				exact.put(child.name(), child);
				folded.merge(FolderLookup.key(child.name()), child,
						(a, b) -> a.name().compareTo(b.name()) <= 0 ? a : b);
			}
		} catch (IOException unavailable) {
			// HTTP resources and unreadable folders support exact lookups only.
		}
		return new Listing(exact, folded);
	}
}

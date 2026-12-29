package bms.player.beatoraja.skin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import bms.player.beatoraja.util.SafeFiles;

/**
 * スキンごとに、前回の読み込みで使った画像とフォントのファイルを覚えておく。先読みの手がかりにだけ使うので、
 * 古くても壊れていても、読み込みの結果は変わらない。
 *
 * Remembers the image and font files that the last load of each skin used. It is only a hint for preloading: a stale
 * or damaged history never changes what a skin load produces.
 */
final class SkinFileHistory {

	private static final String HEADER = "beatoraja skin files 1";
	static final int MAX_SKINS = 64;
	static final int MAX_FILES = 1024;
	static final int MAX_FONTS = 32;

	private static final class Entry {
		Set<String> images = Set.of();
		final Set<String> fonts = new LinkedHashSet<>();
	}

	/** Least recently loaded first */
	private final Map<String, Entry> skins = new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
			return size() > MAX_SKINS;
		}
	};

	synchronized List<String> images(String skin) {
		Entry entry = skins.get(skin);
		return entry != null ? List.copyOf(entry.images) : List.of();
	}

	synchronized List<String> fonts(String skin) {
		Entry entry = skins.get(skin);
		return entry != null ? List.copyOf(entry.fonts) : List.of();
	}

	/** Replaces the images of a skin. Returns whether anything changed. */
	synchronized boolean setImages(String skin, Collection<String> images) {
		if (!isStorable(skin)) return false;
		Set<String> kept = new LinkedHashSet<>();
		for (String image : images) {
			if (kept.size() < MAX_FILES && isStorable(image)) kept.add(image);
		}
		Entry entry = skins.computeIfAbsent(skin, key -> new Entry());
		if (entry.images.equals(kept)) return false;
		entry.images = kept;
		return true;
	}

	/**
	 * Adds a font of a skin. Fonts are only added, because a font that is still shared with another skin is not read
	 * again. Returns whether anything changed.
	 */
	synchronized boolean addFont(String skin, String font) {
		if (!isStorable(skin) || !isStorable(font)) return false;
		Set<String> fonts = skins.computeIfAbsent(skin, key -> new Entry()).fonts;
		if (!fonts.add(font)) return false;
		if (fonts.size() > MAX_FONTS) fonts.remove(fonts.iterator().next());
		return true;
	}

	synchronized void removeFont(String skin, String font) {
		Entry entry = skins.get(skin);
		if (entry != null) entry.fonts.remove(font);
	}

	private static boolean isStorable(String path) {
		return path != null && !path.isEmpty() && path.indexOf('\n') < 0 && path.indexOf('\r') < 0;
	}

	/** Reads a saved history. Does nothing if there is none or it is not readable. */
	void load(Path file) {
		List<String> lines;
		try {
			if (!Files.isRegularFile(file)) return;
			lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			return;
		}
		if (lines.isEmpty() || !lines.get(0).equals(HEADER)) return;
		String skin = null;
		List<String> images = new ArrayList<>();
		for (String line : lines.subList(1, lines.size())) {
			int tab = line.indexOf('\t');
			if (tab < 0) continue;
			String value = line.substring(tab + 1);
			switch (line.substring(0, tab)) {
				case "skin" -> {
					if (skin != null) setImages(skin, images);
					skin = value;
					images.clear();
				}
				case "image" -> images.add(value);
				case "font" -> { if (skin != null) addFont(skin, value); }
				default -> { }
			}
		}
		if (skin != null) setImages(skin, images);
	}

	void save(Path file) throws IOException {
		List<String> lines = new ArrayList<>();
		lines.add(HEADER);
		synchronized (this) {
			skins.forEach((skin, entry) -> {
				lines.add("skin\t" + skin);
				entry.images.forEach(image -> lines.add("image\t" + image));
				entry.fonts.forEach(font -> lines.add("font\t" + font));
			});
		}
		Files.createDirectories(file.toAbsolutePath().getParent());
		SafeFiles.write(file, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
	}
}

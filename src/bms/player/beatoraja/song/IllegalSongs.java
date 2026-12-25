package bms.player.beatoraja.song;

import java.util.HashSet;
import java.util.Set;

/** 起動時に検出した、使用できない楽曲の SHA-256。 / SHA-256 of the charts found at startup that must not be used. */
public final class IllegalSongs {

	private static final Set<String> hashes = new HashSet<String>();

	private IllegalSongs() {
	}

	public static void add(String hash) {
		hashes.add(hash);
	}

	public static String[] hashes() {
		return hashes.toArray(new String[hashes.size()]);
	}

	public static int count() {
		return hashes.size();
	}

	public static void clear() {
		hashes.clear();
	}
}

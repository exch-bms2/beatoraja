package bms.player.beatoraja.song;

import java.util.HashSet;
import java.util.Set;

/**
 * 起動時に見つかった違反曲(SHA-256)の一覧。1曲でもあれば、音源と画像を読み込まない。
 *
 * The illegal songs found at startup, by SHA-256. With any of them, no sounds or images are loaded.
 */
public final class IllegalSongs {

	private static final Set<String> hashes = new HashSet<String>();

	private IllegalSongs() {
	}

	public static void add(String hash) {
		hashes.add(hash);
	}

	public static void clear() {
		hashes.clear();
	}

	public static String[] getAll() {
		return hashes.toArray(new String[hashes.size()]);
	}

	public static int count() {
		return hashes.size();
	}
}

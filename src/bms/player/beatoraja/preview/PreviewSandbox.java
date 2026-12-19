package bms.player.beatoraja.preview;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * スキンプレビュー1回分の隔離環境。
 *
 * <ul>
 * <li>スキン(Lua の io)が書いたファイルは実ファイルに書かず、ここに保持する(プレビューを閉じると消える)</li>
 * <li>プレビュー中に止めた副作用(音・保存・IR送信など)を記録する</li>
 * </ul>
 */
public final class PreviewSandbox {
	boolean reloading;

	public boolean isReloading() {
		return reloading;
	}


	private final Map<Path, byte[]> files = new ConcurrentHashMap<>();
	private final Map<String, Integer> blocked = new ConcurrentHashMap<>();

	/** 仮想ファイルの内容(コピー)。なければ null */
	public byte[] readFile(Path path) {
		final byte[] data = files.get(key(path));
		return data != null ? Arrays.copyOf(data, data.length) : null;
	}

	public boolean hasFile(Path path) {
		return files.containsKey(key(path));
	}

	public void writeFile(Path path, byte[] data) {
		files.put(key(path), Arrays.copyOf(data, data.length));
	}

	public int fileCount() {
		return files.size();
	}

	void recordBlocked(String action) {
		if (blocked.merge(action, 1, Integer::sum) == 1) {
			Logger.getGlobal().fine("スキンプレビュー中のため実行しません: " + action);
		}
	}

	/** 止めた回数。action が null なら合計 */
	public int blockedCount(String action) {
		if (action == null) {
			return blocked.values().stream().mapToInt(Integer::intValue).sum();
		}
		return blocked.getOrDefault(action, 0);
	}

	private static Path key(Path path) {
		return path.toAbsolutePath().normalize();
	}
}

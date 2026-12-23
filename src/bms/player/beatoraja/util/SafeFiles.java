package bms.player.beatoraja.util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.logging.Logger;

/**
 * 設定・リプレイなど、書き込みの途中で落ちても前の内容を失ってはいけないファイルの保存。
 *
 * Saves files whose previous content must survive a crash or a full disk in the middle of a save.
 */
public final class SafeFiles {

	private static final int MOVE_ATTEMPTS = 5;
	private static final int MAX_BACKUPS = 100;

	private SafeFiles() {
	}

	/**
	 * 同じフォルダの一時ファイルに書き終えてから置き換える。失敗したら元のファイルはそのまま残る。
	 * Writes a temporary file next to the target and then replaces it; a failed save leaves the target untouched.
	 */
	public static void write(Path path, byte[] bytes) throws IOException {
		// シンボリックリンクは、リンクではなくリンク先を置き換える。 / Replace what a symbolic link points to, not the link.
		final Path target = Files.exists(path) ? path.toRealPath() : path.toAbsolutePath();
		final Path temporary = target.resolveSibling(
				target.getFileName() + "." + ProcessHandle.current().pid() + "-" + System.nanoTime() + ".tmp");
		final FileChannel opened;
		try {
			opened = FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
		} catch (IOException e) {
			// フォルダに新しいファイルを作れない。以前と同じように直接書く。 / No new files allowed here: write in place as before.
			Files.write(target, bytes);
			return;
		}
		try {
			try (FileChannel channel = opened) {
				final ByteBuffer buffer = ByteBuffer.wrap(bytes);
				while (buffer.hasRemaining()) {
					channel.write(buffer);
				}
				channel.force(true);
			}
			replace(temporary, target, bytes);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}

	private static void replace(Path temporary, Path target, byte[] bytes) throws IOException {
		for (int attempt = 1; attempt <= MOVE_ATTEMPTS; attempt++) {
			try {
				Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (IOException e) {
				// Windows ではウイルス対策ソフトなどが開いている間は置き換えられない。 / Windows refuses while another program has it open.
				try {
					Thread.sleep(20L * attempt);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		Files.write(target, bytes);
	}

	/**
	 * 読めなかったファイルを、上書きされる前に別名で残す。前に残した別の内容は消さない。
	 * Keeps a copy of an unreadable file before it is overwritten, without replacing earlier, different copies.
	 *
	 * @return 残したファイル。空のファイルや、コピーできなかったときは null / the copy, or null if empty or not copied
	 */
	public static Path keepCopy(Path broken, String name) {
		try {
			if (!Files.isRegularFile(broken) || Files.size(broken) == 0) {
				return null;
			}
			for (int i = 1; i <= MAX_BACKUPS; i++) {
				final Path copy = broken.resolveSibling(name + (i == 1 ? "" : "_" + i) + ".json");
				if (Files.notExists(copy)) {
					Files.copy(broken, copy);
					Logger.getGlobal().warning("読み込めなかった設定ファイルを残しました : " + copy);
					return copy;
				}
				if (Files.isRegularFile(copy) && Files.mismatch(broken, copy) == -1) {
					return copy;
				}
			}
		} catch (IOException e) {
			Logger.getGlobal().warning("読み込めなかった設定ファイルを残せませんでした : " + broken + " : " + e);
		}
		return null;
	}
}

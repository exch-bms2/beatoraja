package bms.player.beatoraja.skin.lua;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.luaj.vm2.LuaString;
import org.luaj.vm2.lib.IoLib;

import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.preview.PreviewSandbox;

/**
 * スキンのフォルダの中だけを読み書きできる io ライブラリ。シンボリックリンクはたどらない。
 * プレビュー中の書き込みは、実際のファイルではなく仮想ファイルに行う。
 *
 * The io library limited to the skin folder; symbolic links are refused.
 * During a preview, writes go to virtual files instead of the disk.
 */
final class RestrictedIoLib extends IoLib {
	private Path root;

	/** 読み書きできるフォルダ。決まるまでは何も開けない。 / The folder that may be used; nothing opens until it is set. */
	void setRoot(Path root) {
		this.root = root;
	}

	@Override
	protected File wrapStdin() {
		return new MemoryFile(new byte[0]);
	}

	@Override
	protected File wrapStdout() {
		return new MemoryFile();
	}

	@Override
	protected File wrapStderr() {
		return new MemoryFile();
	}

	@Override
	protected File openFile(String filename, boolean readMode, boolean appendMode, boolean updateMode, boolean binaryMode) throws IOException {
		Path path = resolve(filename);
		final PreviewSandbox preview = PreviewGuard.current();
		if (preview != null) {
			return openPreviewFile(preview, path, filename, readMode, appendMode, updateMode);
		}
		if (readMode && !Files.isRegularFile(path)) {
			throw new IOException("Lua file not found: " + filename);
		}
		if (readMode && !updateMode) {
			return new RestrictedFile(new RandomAccessFile(path.toFile(), "r"));
		}

		if (!readMode) {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
		}

		RandomAccessFile file = new RandomAccessFile(path.toFile(), "rw");
		if (appendMode) {
			file.seek(file.length());
		} else if (!readMode) {
			file.setLength(0);
		}
		return new RestrictedFile(file);
	}

	/**
	 * スキンプレビュー中のファイル。読み込みは仮想ファイル → 実ファイルの順に探し、書き込みは仮想ファイルにだけ行う。
	 */
	private File openPreviewFile(PreviewSandbox preview, Path path, String filename, boolean readMode, boolean appendMode,
			boolean updateMode) throws IOException {
		byte[] existing = preview.readFile(path);
		if (existing == null && Files.isRegularFile(path) && (readMode || appendMode)) {
			existing = Files.readAllBytes(path);
		}
		if (readMode && existing == null) {
			throw new IOException("Lua file not found: " + filename);
		}
		if (readMode && !updateMode) {
			return new OverlayFile(existing, null, false);
		}
		final byte[] initial = readMode || appendMode ? existing != null ? existing : new byte[0] : new byte[0];
		final OverlayFile file = new OverlayFile(initial, path, appendMode);
		file.commit(preview);
		return file;
	}

	@Override
	protected File tmpFile() throws IOException {
		if (PreviewGuard.isActive()) {
			return new OverlayFile(new byte[0], null, false);
		}
		Path root = requireRoot();
		return new RestrictedFile(new RandomAccessFile(Files.createTempFile(root, "lua-", ".tmp").toFile(), "rw"));
	}

	@Override
	protected File openProgram(String prog, String mode) throws IOException {
		throw new IOException("Lua io.popen is not allowed");
	}

	private Path resolve(String filename) throws IOException {
		Path root = requireRoot();
		Path path = Path.of(filename);
		Path resolved;
		if (path.isAbsolute()) {
			resolved = path.normalize();
		} else {
			Path workingDirectoryPath = path.toAbsolutePath().normalize();
			resolved = workingDirectoryPath.startsWith(root)
					? workingDirectoryPath
					: root.resolve(path).toAbsolutePath().normalize();
		}
		if (!resolved.startsWith(root)) {
			throw new IOException("Lua skin file access denied: " + filename);
		}
		// Check components even when the final file does not exist (write/append).
		Path component = root;
		for (Path name : root.relativize(resolved)) {
			component = component.resolve(name);
			if (Files.isSymbolicLink(component)) {
				throw new IOException("Lua skin symbolic link access denied: " + filename);
			}
		}
		return resolved;
	}

	private Path requireRoot() throws IOException {
		if (root == null) {
			throw new IOException("Lua skin directory is not specified");
		}
		if (Files.isSymbolicLink(root)) {
			throw new IOException("Lua skin symbolic link access denied: " + root);
		}
		return root;
	}

	/** スキンプレビュー用のメモリ上のファイル。path があれば書き込みのたびに仮想ファイルへ反映する */
	private class OverlayFile extends File {
		private byte[] data;
		private int length;
		private int pos;
		private boolean closed;
		private final Path path;
		private final boolean append;
		private PreviewSandbox preview;

		private OverlayFile(byte[] initial, Path path, boolean append) {
			this.data = initial.clone();
			this.length = initial.length;
			this.path = path;
			this.append = append;
			this.pos = append ? length : 0;
		}

		private void commit(PreviewSandbox preview) {
			this.preview = preview;
			store();
		}

		private void store() {
			if (path != null && preview != null) {
				preview.writeFile(path, java.util.Arrays.copyOf(data, length));
			}
		}

		private void checkOpen() throws IOException {
			if (closed) {
				throw new IOException("file is already closed");
			}
		}

		@Override
		public void write(LuaString string) throws IOException {
			checkOpen();
			if (append) {
				pos = length;
			}
			final int end = pos + string.m_length;
			if (end > data.length) {
				data = java.util.Arrays.copyOf(data, Math.max(end, data.length * 2 + 16));
			}
			System.arraycopy(string.m_bytes, string.m_offset, data, pos, string.m_length);
			pos = end;
			length = Math.max(length, end);
			store();
		}

		@Override
		public void flush() throws IOException {
			checkOpen();
		}

		@Override
		public boolean isstdfile() {
			return false;
		}

		@Override
		public void close() {
			closed = true;
		}

		@Override
		public boolean isclosed() {
			return closed;
		}

		@Override
		public int seek(String option, int bytecount) throws IOException {
			checkOpen();
			int base = switch (option) {
				case "set" -> 0;
				case "cur" -> pos;
				case "end" -> length;
				default -> throw new IOException("invalid seek option: " + option);
			};
			pos = Math.max(0, Math.min(length, base + bytecount));
			return pos;
		}

		@Override
		public void setvbuf(String mode, int size) {
		}

		@Override
		public int remaining() throws IOException {
			checkOpen();
			return Math.max(0, length - pos);
		}

		@Override
		public int peek() throws IOException {
			checkOpen();
			return pos < length ? data[pos] & 0xff : -1;
		}

		@Override
		public int read() throws IOException {
			checkOpen();
			return pos < length ? data[pos++] & 0xff : -1;
		}

		@Override
		public int read(byte[] bytes, int offset, int count) throws IOException {
			checkOpen();
			if (pos >= length) {
				return -1;
			}
			final int n = Math.min(count, length - pos);
			System.arraycopy(data, pos, bytes, offset, n);
			pos += n;
			return n;
		}
	}

	private class RestrictedFile extends File {
		private static final int READ_BUFFER_SIZE = 8192;
		private final RandomAccessFile file;
		private final byte[] readBuffer = new byte[READ_BUFFER_SIZE];
		private int bufferPos;
		private int bufferLimit;
		private boolean closed;

		private RestrictedFile(RandomAccessFile file) {
			this.file = file;
		}

		@Override
		public void write(LuaString string) throws IOException {
			checkClosed();
			syncFilePointerToLogicalPosition();
			file.write(string.m_bytes, string.m_offset, string.m_length);
		}

		@Override
		public void flush() throws IOException {
			checkClosed();
			file.getFD().sync();
		}

		@Override
		public boolean isstdfile() {
			return false;
		}

		@Override
		public void close() throws IOException {
			closed = true;
			invalidateReadBuffer();
			file.close();
		}

		@Override
		public boolean isclosed() {
			return closed;
		}

		@Override
		public int seek(String option, int bytecount) throws IOException {
			checkClosed();
			long base = switch (option) {
				case "set" -> 0;
				case "cur" -> logicalPosition();
				case "end" -> file.length();
				default -> throw new IOException("invalid seek option: " + option);
			};
			long position = Math.max(0, base + bytecount);
			if (!("cur".equals(option) && bytecount == 0)) {
				invalidateReadBuffer();
				file.seek(position);
			}
			return (int) Math.min(position, Integer.MAX_VALUE);
		}

		@Override
		public void setvbuf(String mode, int size) {
		}

		@Override
		public int remaining() throws IOException {
			checkClosed();
			return (int) Math.min(Math.max(0, file.length() - logicalPosition()), Integer.MAX_VALUE);
		}

		@Override
		public int peek() throws IOException {
			checkClosed();
			if (bufferPos >= bufferLimit && !fillReadBuffer()) {
				return -1;
			}
			return readBuffer[bufferPos] & 0xFF;
		}

		@Override
		public int read() throws IOException {
			checkClosed();
			if (bufferPos >= bufferLimit && !fillReadBuffer()) {
				return -1;
			}
			return readBuffer[bufferPos++] & 0xFF;
		}

		@Override
		public int read(byte[] bytes, int offset, int length) throws IOException {
			checkClosed();
			Objects.checkFromIndexSize(offset, length, bytes.length);
			if (length == 0) {
				return 0;
			}
			int totalRead = 0;
			while (totalRead < length) {
				if (bufferPos >= bufferLimit) {
					int remainingToRead = length - totalRead;
					if (remainingToRead >= READ_BUFFER_SIZE) {
						int count = file.read(bytes, offset + totalRead, remainingToRead);
						if (count <= 0) {
							break;
						}
						totalRead += count;
						continue;
					}
					if (!fillReadBuffer()) {
						break;
					}
				}
				int count = Math.min(bufferLimit - bufferPos, length - totalRead);
				System.arraycopy(readBuffer, bufferPos, bytes, offset + totalRead, count);
				bufferPos += count;
				totalRead += count;
			}
			return totalRead > 0 ? totalRead : -1;
		}

		private boolean fillReadBuffer() throws IOException {
			invalidateReadBuffer();
			int read = file.read(readBuffer, 0, readBuffer.length);
			if (read <= 0) {
				return false;
			}
			bufferLimit = read;
			return true;
		}

		private long logicalPosition() throws IOException {
			return file.getFilePointer() - (bufferLimit - bufferPos);
		}

		private void syncFilePointerToLogicalPosition() throws IOException {
			if (bufferPos < bufferLimit) {
				file.seek(logicalPosition());
			}
			invalidateReadBuffer();
		}

		private void invalidateReadBuffer() {
			bufferPos = 0;
			bufferLimit = 0;
		}

		private void checkClosed() throws IOException {
			if (closed) {
				throw new IOException("file is closed");
			}
		}
	}

	private class MemoryFile extends File {
		private byte[] data;
		private int pos;
		private boolean closed;
		private final ByteArrayOutputStream output;

		private MemoryFile() {
			this.data = new byte[0];
			this.output = new ByteArrayOutputStream();
		}

		private MemoryFile(byte[] data) {
			this.data = data;
			this.output = null;
		}

		@Override
		public void write(LuaString string) throws IOException {
			checkClosed();
			if (output != null) {
				output.write(string.m_bytes, string.m_offset, string.m_length);
			}
		}

		@Override
		public void flush() throws IOException {
			checkClosed();
		}

		@Override
		public boolean isstdfile() {
			return true;
		}

		@Override
		public void close() {
			closed = true;
		}

		@Override
		public boolean isclosed() {
			return closed;
		}

		@Override
		public int seek(String option, int bytecount) throws IOException {
			checkClosed();
			int base = switch (option) {
				case "set" -> 0;
				case "cur" -> pos;
				case "end" -> data.length;
				default -> throw new IOException("invalid seek option: " + option);
			};
			pos = Math.max(0, Math.min(data.length, base + bytecount));
			return pos;
		}

		@Override
		public void setvbuf(String mode, int size) {
		}

		@Override
		public int remaining() throws IOException {
			checkClosed();
			return Math.max(0, data.length - pos);
		}

		@Override
		public int peek() throws IOException {
			checkClosed();
			if (pos >= data.length) {
				return -1;
			}
			return data[pos] & 0xff;
		}

		@Override
		public int read() throws IOException {
			checkClosed();
			if (pos >= data.length) {
				return -1;
			}
			return data[pos++] & 0xff;
		}

		@Override
		public int read(byte[] bytes, int offset, int length) throws IOException {
			checkClosed();
			if (pos >= data.length) {
				return -1;
			}
			int readLength = Math.min(length, data.length - pos);
			System.arraycopy(data, pos, bytes, offset, readLength);
			pos += readLength;
			return readLength;
		}

		private void checkClosed() throws IOException {
			if (closed) {
				throw new IOException("file is closed");
			}
		}
	}
}

package bms.player.beatoraja.skin.lua;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.luaj.vm2.LuaString;
import org.luaj.vm2.lib.IoLib;

/**
 * 決められたフォルダの中を読むだけの io ライブラリ。書き込みはメモリに捨てる。
 *
 * The io library that only reads inside one folder. Writes stay in memory and are discarded.
 */
final class SandboxIoLib extends IoLib {
	private final Path root;

	SandboxIoLib(Path root) {
		this.root = root;
	}

	@Override
	protected File wrapStdin() {
		return new SandboxFile(new byte[0]);
	}

	@Override
	protected File wrapStdout() {
		return new SandboxFile();
	}

	@Override
	protected File wrapStderr() {
		return new SandboxFile();
	}

	@Override
	protected File openFile(String filename, boolean readMode, boolean appendMode, boolean updateMode, boolean binaryMode) throws IOException {
		Path path = resolve(filename);
		if (!path.startsWith(root)) {
			throw new IOException("Lua sandbox access denied: " + filename);
		}
		if (readMode) {
			if (!Files.isRegularFile(path)) {
				throw new IOException("Lua sandbox file not found: " + filename);
			}
			return new SandboxFile(Files.readAllBytes(path));
		}
		return new SandboxFile();
	}

	@Override
	protected File tmpFile() {
		return new SandboxFile();
	}

	@Override
	protected File openProgram(String prog, String mode) throws IOException {
		throw new IOException("Lua sandbox popen is not allowed");
	}

	private Path resolve(String filename) {
		Path path = Path.of(filename);
		if (path.isAbsolute()) {
			return path.normalize();
		}

		Path workingDirectoryPath = path.toAbsolutePath().normalize();
		if (workingDirectoryPath.startsWith(root)) {
			return workingDirectoryPath;
		}
		return root.resolve(path).toAbsolutePath().normalize();
	}

	private class SandboxFile extends File {
		private byte[] data;
		private int pos;
		private boolean closed;
		private final ByteArrayOutputStream output;

		private SandboxFile() {
			this.data = new byte[0];
			this.output = new ByteArrayOutputStream();
		}

		private SandboxFile(byte[] data) {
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

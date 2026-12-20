package bms.player.beatoraja.skin.lua;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;
import java.util.logging.Logger;

import org.luaj.vm2.*;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.*;
import org.luaj.vm2.lib.jse.*;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.SkinHeader.CustomNumber;
import bms.player.beatoraja.skin.SkinHeader.CustomOffset;
import bms.player.beatoraja.skin.SkinHeader.CustomOption;
import bms.player.beatoraja.skin.property.*;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.preview.PreviewSandbox;

/**
 * Luaスキンからデータを参照するためのクラス
 * 
 * @author excln
 */
public class SkinLuaAccessor implements com.badlogic.gdx.utils.Disposable {
	private MainStateAccessor mainStateAccessor;
	
	private final Globals globals;
	private Path sandboxRoot;
	private Path skinDirectory;
	private final RestrictedIoLib restrictedIo;

	// 各機能のエクスポート先を globals にするかどうか
	private final boolean isGlobal;

	// isGlobal == false のとき、エクスポートするモジュール名
	private static final String MAIN_STATE = "main_state";
	private static final String TIMER_UTIL = "timer_util";
	private static final String EVENT_UTIL = "event_util";

	public SkinLuaAccessor(boolean isGlobal) {
		restrictedIo = new RestrictedIoLib();
		globals = createStandardGlobals(restrictedIo);
		this.isGlobal = isGlobal;

		restrictStandardGlobals();
		LegacySkinLuaApi.install(globals, this::getSkinDirectory);
		initializeModules();
	}

	public SkinLuaAccessor(boolean isGlobal, Path sandboxRoot) {
		this.isGlobal = isGlobal;
		this.restrictedIo = null;
		this.sandboxRoot = sandboxRoot != null ? normalizeSandboxRoot(sandboxRoot) : Path.of("").toAbsolutePath().normalize();
		this.skinDirectory = this.sandboxRoot;
		globals = createSandboxGlobals(this.sandboxRoot);

		globals.finder = new SkinResourceFinder(this.sandboxRoot);
		restrictPackageLoaders();
		initializeModules();
	}

	private static Globals createStandardGlobals(IoLib ioLib) {
		Globals globals = new Globals();
		globals.load(new JseBaseLib());
		globals.load(new PackageLib());
		globals.load(new Bit32Lib());
		globals.load(new TableLib());
		globals.load(new JseStringLib());
		globals.load(new CoroutineLib());
		globals.load(new JseMathLib());
		globals.load(ioLib);
		globals.load(new SafeOsLib());
		LoadState.install(globals);
		LuaC.install(globals);
		return globals;
	}

	private void restrictStandardGlobals() {
		globals.set("luajava", LuaValue.NIL);
		globals.set("debug", LuaValue.NIL);

		LuaTable pkg = globals.get("package").checktable();
		pkg.set("loadlib", LuaValue.NIL);
		pkg.set("cpath", "");
		removePackageSearcher(pkg.get("searchers"));
		removePackageSearcher(pkg.get("loaders"));
	}

	private void initializeModules() {
		LuaTable api = new LuaTable();
		api.set("version", new org.luaj.vm2.lib.ZeroArgFunction() {
			public LuaValue call() { return LuaValue.valueOf(bms.player.beatoraja.skin.SkinApi.VERSION); }
		});
		api.set("supports", new org.luaj.vm2.lib.OneArgFunction() {
			public LuaValue call(LuaValue name) {
				return LuaValue.valueOf(bms.player.beatoraja.skin.SkinApi.supports(name.tojstring()));
			}
		});
		globals.set("skin_api", api);
		globals.package_.setIsLoaded("skin_api", api);
		if (!isGlobal) {
			// ヘッダ読み込み時に require("main_state") だけでエラーになると面倒なので、空のテーブルを入れておく
			globals.package_.setIsLoaded(MAIN_STATE, new LuaTable());
			globals.package_.setIsLoaded(TIMER_UTIL, new LuaTable());
			globals.package_.setIsLoaded(EVENT_UTIL, new LuaTable());
		}
	}

	private static Globals createSandboxGlobals(Path sandboxRoot) {
		Globals sandbox = new Globals();
		sandbox.load(new BaseLib());
		sandbox.load(new PackageLib());
		sandbox.load(new Bit32Lib());
		sandbox.load(new TableLib());
		sandbox.load(new StringLib());
		sandbox.load(new CoroutineLib());
		sandbox.load(new MathLib());
		sandbox.load(new SandboxIoLib(sandboxRoot));
		LoadState.install(sandbox);
		LuaC.install(sandbox);
		return sandbox;
	}

	private void restrictPackageLoaders() {
		globals.set("os", LuaValue.NIL);
		globals.set("luajava", LuaValue.NIL);
		globals.set("debug", LuaValue.NIL);

		LuaTable pkg = globals.get("package").checktable();
		pkg.set("loadlib", LuaValue.NIL);
		pkg.set("cpath", "");
		removePackageSearcher(pkg.get("searchers"));
		removePackageSearcher(pkg.get("loaders"));
	}

	private void removePackageSearcher(LuaValue searchers) {
		if (searchers.istable()) {
			searchers.set(3, LuaValue.NIL);
			searchers.set(4, LuaValue.NIL);
		}
	}

	private static class SafeOsLib extends OsLib {
		@Override
		public LuaValue call(LuaValue modname, LuaValue env) {
			LuaValue os = super.call(modname, env);
			os.set("execute", LuaValue.NIL);
			os.set("exit", LuaValue.NIL);
			os.set("getenv", LuaValue.NIL);
			os.set("remove", LuaValue.NIL);
			os.set("rename", LuaValue.NIL);
			os.set("tmpname", LuaValue.NIL);
			return os;
		}
	}

	private static class SandboxIoLib extends IoLib {
		private final Path root;

		private SandboxIoLib(Path root) {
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

	private static class RestrictedIoLib extends IoLib {
		private Path root;

		private void setRoot(Path root) {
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

	public BooleanProperty loadBooleanProperty(String script) {
		try {
			final LuaValue lv = globals.load("return " + script);
			return loadBooleanProperty(lv.checkfunction(), LuaCallDiagnostics.site("boolean", script));
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public BooleanProperty loadBooleanProperty(LuaFunction function) {
		return loadBooleanProperty(function, LuaCallDiagnostics.site("boolean", function));
	}

	private BooleanProperty loadBooleanProperty(LuaFunction function, LuaCallDiagnostics.Site site) {
		final boolean storeFree = LuaSideEffects.isStoreFree(function);
		return new BooleanProperty() {
			@Override
			public boolean isStatic(MainState state) {
				return false;
			}

			@Override
			public boolean hasNoSideEffects() {
				return storeFree;
			}

			@Override
			public boolean get(MainState state) {
				try {
					final long luaDiagnostics = LuaCallDiagnostics.begin(site);
					try {
						return function.call().toboolean();
					} finally {
						LuaCallDiagnostics.end(site, luaDiagnostics);
					}
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
					return false;
				}
			}
		};
	}

	public IntegerProperty loadIntegerProperty(String script) {
		try {
			final LuaValue lv = globals.load("return " + script);
			return loadIntegerProperty(lv.checkfunction(), LuaCallDiagnostics.site("integer", script));
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public IntegerProperty loadIntegerProperty(LuaFunction function) {
		return loadIntegerProperty(function, LuaCallDiagnostics.site("integer", function));
	}

	private IntegerProperty loadIntegerProperty(LuaFunction function, LuaCallDiagnostics.Site site) {
		final ProbeableInteger probe = function instanceof ProbeableInteger p ? p : null;
		return new IntegerProperty() {
			@Override
			public int get(MainState state) {
				try{
					final long luaDiagnostics = LuaCallDiagnostics.begin(site);
					try {
						// Java integers skip boxing the value into a Lua number.
						return probe != null ? probe.value() : function.call().toint();
					} finally {
						LuaCallDiagnostics.end(site, luaDiagnostics);
					}
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
					return 0;
				}
			}
		};
	}

	public FloatProperty loadFloatProperty(String script) {
		try {
			final LuaValue lv = globals.load("return " + script);
			return loadFloatProperty(lv.checkfunction(), LuaCallDiagnostics.site("float", script));
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public FloatProperty loadFloatProperty(LuaFunction function) {
		return loadFloatProperty(function, LuaCallDiagnostics.site("float", function));
	}

	private FloatProperty loadFloatProperty(LuaFunction function, LuaCallDiagnostics.Site site) {
		final ProbeableFloat probe = function instanceof ProbeableFloat p ? p : null;
		return new FloatProperty() {
			@Override
			public float get(MainState state) {
				try{
					final long luaDiagnostics = LuaCallDiagnostics.begin(site);
					try {
						// Java floats skip boxing the value into a Lua number.
						return probe != null ? probe.value() : function.call().tofloat();
					} finally {
						LuaCallDiagnostics.end(site, luaDiagnostics);
					}
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
					return 0f;
				}
			}
		};
	}

	public StringProperty loadStringProperty(String script) {
		try {
			final LuaValue lv = globals.load("return " + script);
			return loadStringProperty(lv.checkfunction(), LuaCallDiagnostics.site("string", script));
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public StringProperty loadStringProperty(LuaFunction function) {
		return loadStringProperty(function, LuaCallDiagnostics.site("string", function));
	}

	private StringProperty loadStringProperty(LuaFunction function, LuaCallDiagnostics.Site site) {
		return new StringProperty() {
			private final LuaStringResultCache resultCache = new LuaStringResultCache();

			@Override
			public String get(MainState state) {
				try {
					final long luaDiagnostics = LuaCallDiagnostics.begin(site);
					try {
						return resultCache.decode(function.call());
					} finally {
						LuaCallDiagnostics.end(site, luaDiagnostics);
					}
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外：" + e.getMessage());
					return "";
				}
			}
		};
	}

	/**
	 * Creates a timer property from Lua code.
	 * If {@code script} returns a function, the returned function is regarded as a timer function
	 * which will be called every frame or more frequently.
	 * Otherwise, {@code script} itself is regarded as a timer function.
	 * <p>NOTE: The former case is useful to synthesize a stateful custom timer in a JSON skin.</p>
	 * <p>NOTE: A timer function returns (i) start time in microseconds if on, or (ii) Long.MIN_VALUE if off.</p>
	 * @param script Lua script producing a function (producing a number) or a number
	 * @return new timer property
	 */
	public TimerProperty loadTimerProperty(String script) {
		try {
			final LuaValue lv = globals.load("return " + script);
			final LuaValue trialCallResult = lv.call();
			if (trialCallResult.isfunction()) {
				// タイマー関数を返す場合
				return loadTimerProperty(trialCallResult.checkfunction(), LuaCallDiagnostics.site("timer", script));
			} else {
				// 数値を返す場合
				return loadTimerProperty(lv.checkfunction(), LuaCallDiagnostics.site("timer", script));
			}
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	/**
	 * Creates a timer property from Lua function.
	 * The given function is always regarded as a timer function which will be called every frame.
	 * @param timerFunction Lua function producing a number
	 * @return new timer property
	 */
	public TimerProperty loadTimerProperty(LuaFunction timerFunction) {
		return loadTimerProperty(timerFunction, LuaCallDiagnostics.site("timer", timerFunction));
	}

	private TimerProperty loadTimerProperty(LuaFunction timerFunction, LuaCallDiagnostics.Site site) {
		final TimerUtility.ProbeableTimer probe = timerFunction instanceof TimerUtility.ProbeableTimer p ? p : null;
		return new TimerProperty() {
			@Override
			public boolean isDefinitelyOff(MainState state) {
				if (probe == null) return false;
				final long luaDiagnostics = LuaCallDiagnostics.begin(site);
				try {
					return probe.isDefinitelyOff();
				} catch (RuntimeException e) {
					// Let the normal evaluation report the error.
					return false;
				} finally {
					LuaCallDiagnostics.end(site, luaDiagnostics);
				}
			}

			@Override
			public long getMicro(MainState state) {
				try {
					final long luaDiagnostics = LuaCallDiagnostics.begin(site);
					try {
						// Java timers skip boxing the value into a Lua number.
						return probe != null ? probe.micro() : timerFunction.call().tolong();
					} finally {
						LuaCallDiagnostics.end(site, luaDiagnostics);
					}
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外：" + e.getMessage());
					return Long.MIN_VALUE;
				}
			}

			@Override
			public long getOrOff(MainState state) {
				if (probe == null || !probe.isRepeatable()) return TimerProperty.super.getOrOff(state);
				final long micro = getMicro(state);
				return micro == Long.MIN_VALUE ? Long.MIN_VALUE : micro / 1000;
			}
		};
	}

	public Event loadEvent(String script) {
		try {
			final LuaValue lv = globals.load(script);
			return loadEvent(lv.checkfunction());
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public Event loadEvent(LuaFunction function) {
		switch (function.narg()) {
		case 0:
			return EventFactory.createZeroArgEvent(state -> {
				try{
					function.call();
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
				}
			});
		case 1:
			return EventFactory.createOneArgEvent((state, arg1) -> {
				try{
					function.call(LuaNumber.valueOf(arg1));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
				}
			});
		case 2:
			return EventFactory.createTwoArgEvent((state, arg1, arg2) -> {
				try{
					function.call(LuaNumber.valueOf(arg1), LuaNumber.valueOf(arg2));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外 : " + e.getMessage());
				}
			});
		default:
			return null;
		}
	}

	public FloatWriter loadFloatWriter(String script) {
		try {
			final LuaValue lv = globals.load(script);
			return loadFloatWriter(lv.checkfunction());
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public FloatWriter loadFloatWriter(LuaFunction function) {
		return new FloatWriter() {
			@Override
			public void set(MainState state, float value) {
				try{
					function.call(LuaDouble.valueOf(value));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外：" + e.getMessage());
				}
			}
		};
	}

	public StringWriter loadStringWriter(String script) {
		try {
			final LuaValue lv = globals.load(script);
			return loadStringWriter(lv.checkfunction());
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("Lua解析時の例外 : " + e.getMessage());
		}
		return null;
	}

	public StringWriter loadStringWriter(LuaFunction function) {
		return new StringWriter() {
			@Override
			public void set(MainState state, String value) {
				try{
					function.call(LuaString.valueOf(value));
				} catch (RuntimeException e) {
					Logger.getGlobal().warning("Lua実行時の例外：" + e.getMessage());
				}
			}
		};
	}

	public LuaValue exec(String script) {
		return globals.load(script).call();
	}

	public LuaValue execFile(Path path) {
		if (sandboxRoot != null) {
			Path normalizedPath = normalizeSandboxRoot(path);
			if (normalizedPath == null || !isInsideSandbox(normalizedPath) || !Files.isRegularFile(normalizedPath)) {
				throw new LuaError("Lua sandbox access denied: " + path);
			}
			try (InputStream stream = Files.newInputStream(normalizedPath)) {
				return globals.load(stream, "@" + normalizedPath, "bt", globals).call();
			} catch (IOException e) {
				throw new LuaError("Lua sandbox load failed: " + path + " : " + e.getMessage());
			}
		}
		// As globals.loadfile, which leaves the file open: Windows would then refuse to replace the skin during the game.
		final LuaValue chunk;
		try (InputStream stream = globals.finder.findResource(path.toString())) {
			chunk = globals.load(stream, "@" + path, "bt", globals);
		} catch (Exception e) {
			throw new LuaError("load " + path + ": " + e);
		}
		return chunk.call();
	}

	public void setDirectory(Path path) {
		LuaTable pkg = globals.get("package").checktable();
		Path normalizedPath = normalizeSandboxRoot(path != null ? path : Path.of(""));
		skinDirectory = normalizedPath;
		if (sandboxRoot != null) {
			if (normalizedPath == null) {
				throw new LuaError("Lua sandbox directory is not specified");
			}
			if (!isInsideSandbox(normalizedPath)) {
				throw new LuaError("Lua sandbox access denied: " + path);
			}
			pkg.set("path", normalizedPath + "/?.lua;" + normalizedPath + "/?/init.lua");
		} else {
			restrictedIo.setRoot(normalizedPath);
			pkg.set("path", pkg.get("path").tojstring() + ";" + normalizedPath + "/?.lua");
		}
	}

	/**
	 * MainState にアクセスするための機能をエクスポートする。
	 * isGlobal == true のとき、グローバル変数としてそのまま追加
	 * それ以外のとき、モジュール "main_state" にエクスポート
	 * (Lua からは main_state = require("main_state") などとすることで利用可能)
	 * @param state MainState
	 */
	public void exportMainStateAccessor(MainState state) {
		if (mainStateAccessor != null) mainStateAccessor.dispose();
		MainStateAccessor accessor = new MainStateAccessor(state, this::getSkinDirectory, sandboxRoot == null);
		mainStateAccessor = accessor;
		if (isGlobal) {
			accessor.export(globals);
		} else {
			LuaTable mainStateTable = new LuaTable();
			accessor.export(mainStateTable);
			globals.package_.setIsLoaded(MAIN_STATE, mainStateTable);
		}
	}

	@Override public void dispose() {
		if (mainStateAccessor != null) mainStateAccessor.dispose();
	}

	private Path getSkinDirectory() {
		return skinDirectory;
	}

	/**
	 * その他のユーティリティーをエクスポートする。
	 * ロードがそれほど重くなく、JSONスキンから使う可能性もあることが前提
	 * @param state MainState
	 */
	public void exportUtilities(MainState state) {
		TimerUtility timerUtil = new TimerUtility(state);
		EventUtility eventUtil = new EventUtility(state);
		if (isGlobal) {
			timerUtil.export(globals);
			eventUtil.export(globals);
		} else {
			LuaTable timerUtilTable = new LuaTable();
			timerUtil.export(timerUtilTable);
			globals.package_.setIsLoaded(TIMER_UTIL, timerUtilTable);
			LuaTable eventUtilTable = new LuaTable();
			eventUtil.export(eventUtilTable);
			globals.package_.setIsLoaded(EVENT_UTIL, eventUtilTable);
		}
	}

	/**
	 * スキン設定をエクスポートする。
	 * isGlobal にかかわらず、グローバル変数 skin_config にデータがセットされた状態にする。
	 * Lua スキンは skin_config が nil のときヘッダのみ読み込めるようにする。
	 * 
	 * @param header スキンヘッダデータ
	 * @param property Property (スキン設定データ)
	 * @param filePathGetter スキン設定を元にファイルパスを解決する関数
	 */
	public void exportSkinProperty(SkinHeader header, SkinConfig.Property property, Function<String, String> filePathGetter) {
		LuaTable table = new LuaTable();
		exportSkinPropertyToTable(header, property, filePathGetter, table);
		globals.set("skin_config", table);
	}

	private void exportSkinPropertyToTable(SkinHeader header, SkinConfig.Property property, Function<String, String> filePathGetter, LuaTable table) {
		var settings = header.settings();
		settings.restore(property);
		var colors = new LuaTable();
		var strings = new LuaTable();
		for (var item : settings.items()) {
			var target = "color".equals(item.type) ? colors : strings;
			target.set(item.id,settings.read(property,item.id));
		}
		table.set("color",colors);
		table.set("string",strings);
		LuaTable file_path = new LuaTable();
		for (SkinConfig.FilePath file : property.getFile()) {
			file_path.set(file.name, file.path);
		}
		table.set("file_path", file_path);
		table.set("get_path", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				return LuaString.valueOf(filePathGetter.apply(value.tojstring()));
			}
		});

		LuaTable options = new LuaTable();
		LuaTable enabled_options = new LuaTable();
		LuaTable choices = new LuaTable();
		
		for (CustomOption option : header.getCustomOptions()) {
			int opvalue = option.getSelectedOption();
			options.set(option.name, opvalue);
			if (option.choice(opvalue) != null) choices.set(option.name,option.choice(opvalue));
			enabled_options.insert(enabled_options.length() + 1, LuaInteger.valueOf(opvalue));				
		}

		table.set("option", options);
		table.set("choice", choices);
		table.set("enabled_options", enabled_options);

		LuaTable offsets = new LuaTable();
		
		for(CustomOffset offset : header.getCustomOffsets()) {
			SkinConfig.Offset ofs = null;
			for (SkinConfig.Offset of : property.getOffset()) {
				if(offset.name.equals(of.name)) {
					ofs = of;
					break;
				}
			}
			if(ofs == null) {
				ofs = new SkinConfig.Offset();
				ofs.name = offset.name;
			}
			LuaTable offsetTable = new LuaTable();
			offsetTable.set("x", ofs.x);
			offsetTable.set("y", ofs.y);
			offsetTable.set("w", ofs.w);
			offsetTable.set("h", ofs.h);
			offsetTable.set("r", ofs.r);
			offsetTable.set("a", ofs.a);
			offsets.set(ofs.name, offsetTable);			
		}
		table.set("offset", offsets);

		// 宣言されたカスタム数値は、保存値(なければデフォルト値)をmin-maxに収めて渡す
		LuaTable numbers = new LuaTable();
		for (CustomNumber number : header.getCustomNumbers()) {
			int value = number.def;
			for (SkinConfig.NumberValue stored : property.getNumber()) {
				if (number.name.equals(stored.name)) {
					value = number.clamp(stored.value);
					break;
				}
			}
			numbers.set(number.name, value);
		}
		table.set("number", numbers);
	}

	private static Path normalizeSandboxRoot(Path path) {
		return path != null ? path.toAbsolutePath().normalize() : null;
	}

	private boolean isInsideSandbox(Path path) {
		return sandboxRoot == null || path.toAbsolutePath().normalize().startsWith(sandboxRoot);
	}

	private static class SkinResourceFinder implements ResourceFinder {
		private final Path root;

		private SkinResourceFinder(Path root) {
			this.root = root;
		}

		@Override
		public InputStream findResource(String filename) {
			Path resolved = resolve(filename);
			if (!resolved.startsWith(root) || !Files.isRegularFile(resolved)) {
				return null;
			}
			try {
				return Files.newInputStream(resolved);
			} catch (IOException e) {
				return null;
			}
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
	}
}

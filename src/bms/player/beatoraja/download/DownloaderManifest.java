package bms.player.beatoraja.download;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/**
 * 外部楽曲ダウンローダーのマニフェスト（{@code downloader/<id>/downloader.json}）。
 * <p>
 * 仕様は {@code docs/song-downloader-protocol-ja.md} を参照。マニフェストは型名を解釈しない
 * {@link JsonReader} で読み、文字列と数値だけを取り出す。
 * </p>
 */
public final class DownloaderManifest {

	public static final String FILE_NAME = "downloader.json";
	/** 本体の作業ディレクトリ配下の既定の配置場所 */
	public static final Path DEFAULT_ROOT = Path.of("downloader");

	private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");
	private static final long MAX_MANIFEST_BYTES = 64 * 1024;
	private static final int MAX_ARGUMENTS = 64;
	private static final int MAX_ARGUMENT_LENGTH = 4096;
	/** 実行ファイルに指定すると、本体を動かしている Java に置き換わる */
	public static final String JAVA_PLACEHOLDER = "${java}";

	public final String id;
	public final String name;
	public final String version;
	/** マニフェストがあるディレクトリ（絶対パス） */
	public final Path directory;
	private final int[] protocols;
	private final List<String> command;
	/** 利用者が開く画面の起動コマンド。なければ null */
	private final List<String> gui;

	private DownloaderManifest(String id, String name, String version, Path directory, int[] protocols,
			List<String> command, List<String> gui) {
		this.id = id;
		this.name = name;
		this.version = version;
		this.directory = directory;
		this.protocols = protocols;
		this.command = command;
		this.gui = gui;
	}

	public static boolean isValidId(String id) {
		return id != null && ID.matcher(id).matches();
	}

	/**
	 * {@code root} 直下のダウンローダーを列挙する。不正なものは警告を出して除外する。
	 */
	public static List<DownloaderManifest> discover(Path root) {
		if (!Files.isDirectory(root)) {
			return Collections.emptyList();
		}
		List<DownloaderManifest> result = new ArrayList<>();
		try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root)) {
			for (Path dir : dirs) {
				String id = dir.getFileName().toString();
				if (!isValidId(id) || !Files.isRegularFile(dir.resolve(FILE_NAME))) {
					continue;
				}
				try {
					result.add(load(dir));
				} catch (IOException | IllegalArgumentException e) {
					Logger.getGlobal().warning("ダウンローダーのマニフェストを読み込めません: " + dir + " : " + e.getMessage());
				}
			}
		} catch (IOException e) {
			Logger.getGlobal().warning("ダウンローダーの一覧を取得できません: " + e.getMessage());
		}
		result.sort((a, b) -> a.id.compareTo(b.id));
		return result;
	}

	/**
	 * {@code root/<id>} のマニフェストを読む。存在しない、または不正なら空を返す。
	 */
	public static Optional<DownloaderManifest> find(Path root, String id) {
		if (!isValidId(id)) {
			return Optional.empty();
		}
		Path dir = root.resolve(id);
		if (!Files.isRegularFile(dir.resolve(FILE_NAME))) {
			return Optional.empty();
		}
		try {
			return Optional.of(load(dir));
		} catch (IOException | IllegalArgumentException e) {
			Logger.getGlobal().warning("ダウンローダーのマニフェストを読み込めません: " + dir + " : " + e.getMessage());
			return Optional.empty();
		}
	}

	/**
	 * マニフェストを読む。
	 *
	 * @throws IllegalArgumentException 形式が不正な場合
	 */
	public static DownloaderManifest load(Path directory) throws IOException {
		String id = directory.getFileName().toString();
		if (!isValidId(id)) {
			throw new IllegalArgumentException("invalid downloader id: " + id);
		}
		Path file = directory.resolve(FILE_NAME);
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
			throw new IllegalArgumentException(FILE_NAME + " is not a regular file");
		}
		if (Files.size(file) > MAX_MANIFEST_BYTES) {
			throw new IllegalArgumentException(FILE_NAME + " is too large");
		}
		JsonValue root;
		try {
			root = new JsonReader().parse(Files.readString(file));
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("invalid JSON: " + e.getMessage());
		}
		if (root == null || !root.isObject()) {
			throw new IllegalArgumentException("manifest must be a JSON object");
		}
		if (root.getLong("manifestVersion", -1) != 1) {
			throw new IllegalArgumentException("unsupported manifestVersion");
		}
		String name = requireString(root, "name", 256);
		String version = requireString(root, "version", 64);

		JsonValue protocolValue = root.get("protocol");
		if (protocolValue == null || !protocolValue.isArray() || protocolValue.size == 0 || protocolValue.size > 16) {
			throw new IllegalArgumentException("protocol must be a non-empty array");
		}
		int[] protocols = new int[protocolValue.size];
		int i = 0;
		for (JsonValue v = protocolValue.child; v != null; v = v.next) {
			if (!v.isLong()) {
				throw new IllegalArgumentException("protocol must contain integers");
			}
			protocols[i++] = (int) v.asLong();
		}

		Path absoluteDirectory = directory.toAbsolutePath().normalize();
		JsonValue commands = root.get("command");
		if (commands == null || !commands.isObject()) {
			throw new IllegalArgumentException("command must be an object");
		}
		JsonValue osCommand = commands.get(currentOs());
		if (osCommand == null) {
			throw new IllegalArgumentException("no command for " + currentOs());
		}
		Path javaHome = Path.of(System.getProperty("java.home"));
		List<String> command = resolveCommand(absoluteDirectory, osCommand, javaHome);
		List<String> gui = null;
		JsonValue guiCommands = root.get("gui");
		if (guiCommands != null) {
			// 画面は任意の機能なので、不正でもダウンローダー自体は使えるようにする
			try {
				if (!guiCommands.isObject()) {
					throw new IllegalArgumentException("gui must be an object");
				}
				JsonValue osGui = guiCommands.get(currentOs());
				if (osGui != null) {
					gui = resolveCommand(absoluteDirectory, osGui, javaHome);
				}
			} catch (IllegalArgumentException e) {
				Logger.getGlobal().warning("ダウンローダーの画面の起動コマンドを使用しません: " + directory + " : " + e.getMessage());
			}
		}
		return new DownloaderManifest(id, name, version, absoluteDirectory, protocols, command, gui);
	}

	/** 本体が対応するバージョンとの共通部分の最大値。共通部分がなければ -1。 */
	public int selectProtocol(int... supported) {
		int best = -1;
		for (int p : protocols) {
			for (int s : supported) {
				if (p == s && p > best) {
					best = p;
				}
			}
		}
		return best;
	}

	/** 起動コマンド（実行ファイルは解決済み） */
	public List<String> command() {
		return command;
	}

	/** 利用者が開く画面の起動コマンド（実行ファイルは解決済み）。マニフェストに現在の OS 用の {@code gui} がなければ空 */
	public Optional<List<String>> guiCommand() {
		return Optional.ofNullable(gui);
	}

	@Override
	public String toString() {
		return name + " (" + id + " " + version + ")";
	}

	static String currentOs() {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			return "windows";
		}
		if (os.contains("mac")) {
			return "macos";
		}
		return "linux";
	}

	/**
	 * 第1要素の実行ファイルを解決する。
	 * <ul>
	 * <li>{@value #JAVA_PLACEHOLDER} は本体を動かしている Java（{@code javaHome/bin/java}、Windows では {@code java.exe}）に置き換える。
	 * 同梱 JRE でも別の JDK でも、本体と同じ Java で起動するため</li>
	 * <li>絶対パスはそのまま使う</li>
	 * <li>区切り文字を含む相対パスはマニフェストのディレクトリを基準に解決する（ディレクトリ外は不可）</li>
	 * <li>区切り文字を含まない名前は、マニフェストのディレクトリにその名前のファイルがあればそれを、なければ PATH から探す</li>
	 * </ul>
	 */
	static List<String> resolveCommand(Path directory, JsonValue value, Path javaHome) {
		if (!value.isArray() || value.size == 0 || value.size > MAX_ARGUMENTS) {
			throw new IllegalArgumentException("command must be a non-empty array");
		}
		List<String> args = new ArrayList<>();
		for (JsonValue v = value.child; v != null; v = v.next) {
			if (!v.isString()) {
				throw new IllegalArgumentException("command must contain strings");
			}
			String arg = v.asString();
			if (arg.length() > MAX_ARGUMENT_LENGTH || arg.indexOf('\0') >= 0) {
				throw new IllegalArgumentException("invalid command argument");
			}
			args.add(arg);
		}
		String executable = args.get(0);
		if (executable.isEmpty()) {
			throw new IllegalArgumentException("empty executable");
		}
		if (executable.equals(JAVA_PLACEHOLDER)) {
			Path java = javaHome.resolve("bin").resolve(currentOs().equals("windows") ? "java.exe" : "java");
			if (!Files.isRegularFile(java)) {
				throw new IllegalArgumentException("Java executable not found: " + java);
			}
			args.set(0, java.toString());
			return List.copyOf(args);
		}
		Path path;
		try {
			path = Path.of(executable);
		} catch (RuntimeException e) {
			throw new IllegalArgumentException("invalid executable path");
		}
		if (!path.isAbsolute()) {
			boolean hasSeparator = executable.indexOf('/') >= 0 || executable.indexOf('\\') >= 0;
			Path local = directory.resolve(path).normalize();
			if (hasSeparator) {
				if (!local.startsWith(directory)) {
					throw new IllegalArgumentException("executable must stay inside the downloader directory");
				}
				args.set(0, local.toString());
			} else if (Files.isRegularFile(local)) {
				args.set(0, local.toString());
			}
		}
		return List.copyOf(args);
	}

	private static String requireString(JsonValue root, String key, int maxLength) {
		JsonValue v = root.get(key);
		if (v == null || !v.isString() || v.asString().isBlank() || v.asString().length() > maxLength) {
			throw new IllegalArgumentException(key + " must be a non-empty string");
		}
		return v.asString();
	}
}

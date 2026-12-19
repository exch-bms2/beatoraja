package bms.player.beatoraja.download;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;
import bms.player.beatoraja.tool.*;

/** Compatibility view for the existing downloader service and launcher. */
public final class DownloaderManifest {

	public static final String FILE_NAME = "downloader.json";
	/** 本体の作業ディレクトリ配下の既定の配置場所 */
	public static final Path DEFAULT_ROOT = Path.of("downloader");

	/** 実行ファイルに指定すると、本体を動かしている Java に置き換わる */
	public static final String JAVA_PLACEHOLDER = "${java}";

	public final String id;
	public final String name;
	public final String version;
	/** マニフェストがあるディレクトリ（絶対パス） */
	public final Path directory;
	final ToolRegistry.Tool tool;

	public DownloaderManifest(ToolRegistry.Tool tool) {
		if (tool.lifecycle()!=ToolRegistry.Lifecycle.PERSISTENT || !tool.supports("song.download",1))
			throw new IllegalArgumentException("Incompatible download tool");
		this.tool = tool;
		id = tool.id();
		name = tool.name();
		version = tool.version();
		directory = tool.directory();
	}

	public static boolean isValidId(String id) {
		return ToolRegistry.validId(id);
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
		return new DownloaderManifest(ToolRegistry.load(directory, ToolRegistry.Source.DOWNLOADER));
	}

	public int selectProtocol(int... supported) { return tool.selectProtocol(supported); }
	public List<String> command() { return tool.command(); }
	public Optional<List<String>> guiCommand() { return tool.gui(); }
	public Process launchGui() throws IOException { return ExternalToolManager.launchGui(tool); }

	@Override
	public String toString() { return name + " (" + id + " " + version + ")"; }

	static String currentOs() { return ToolRegistry.currentOs(); }
}

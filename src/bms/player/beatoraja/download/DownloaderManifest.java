package bms.player.beatoraja.download;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Path;
import java.util.*;
import java.util.logging.Logger;
import bms.player.beatoraja.tool.*;

/** Compatibility view for the existing downloader service and launcher. */
public final class DownloaderManifest {

	public static final String FILE_NAME = ToolRegistry.MANIFEST;
	/** 本体の作業ディレクトリ配下の既定の配置場所 */
	public static final Path DEFAULT_ROOT = Path.of(ToolRegistry.DIRECTORY);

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
	 * {@code root} が tools の場合に、直下の有効なダウンローダーを列挙する。
	 */
	public static List<DownloaderManifest> discover(Path root) {
		Path base = root.toAbsolutePath().normalize();
		if (!base.endsWith(DEFAULT_ROOT)) return List.of();
		try {
			return new ToolRegistry().discover(base.getParent()).stream()
					.map(ToolRegistry.Entry::tool)
					.filter(tool -> tool != null && tool.lifecycle() == ToolRegistry.Lifecycle.PERSISTENT
							&& tool.supports("song.download", 1))
					.map(DownloaderManifest::new).toList();
		} catch (IOException | DirectoryIteratorException e) {
			Logger.getGlobal().warning("ダウンローダーの一覧を取得できません: " + e.getMessage());
			return List.of();
		}
	}

	public static Optional<DownloaderManifest> find(Path root, String id) {
		if (!isValidId(id)) return Optional.empty();
		return discover(root).stream().filter(m -> m.id.equals(id)).findFirst();
	}

	/**
	 * マニフェストを読む。
	 *
	 * @throws IllegalArgumentException 形式が不正な場合
	 */
	public static DownloaderManifest load(Path directory) throws IOException {
		return new DownloaderManifest(ToolRegistry.load(directory));
	}

	public int selectProtocol(int... supported) { return tool.selectProtocol(supported); }
	public List<String> command() { return tool.command(); }
	public Optional<List<String>> guiCommand() { return tool.gui(); }
	public Process launchGui() throws IOException { return ExternalToolManager.launchGui(tool); }

	@Override
	public String toString() { return name + " (" + id + " " + version + ")"; }

	static String currentOs() { return ToolRegistry.currentOs(); }
}

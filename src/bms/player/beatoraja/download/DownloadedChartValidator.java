package bms.player.beatoraja.download;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.JsonValue;

/**
 * {@code download} の応答で返された譜面ファイルを検証し、楽曲データベースを更新すべきフォルダを求める。
 * <ul>
 * <li>楽曲ルート配下にある通常ファイルで、拡張子が譜面ファイルのものだけを対象にする</li>
 * <li>本体が計算したハッシュが要求と一致するファイルが1つ以上なければ拒否する</li>
 * </ul>
 */
final class DownloadedChartValidator {

	static final Set<String> CHART_EXTENSIONS = Set.of(".bms", ".bme", ".bml", ".pms", ".bmson");
	static final int MAX_FILES = 10_000;
	static final long MAX_CHART_BYTES = 64L << 20;

	private DownloadedChartValidator() {
	}

	private record Root(Path configured, Path real) {
	}

	/**
	 * @param bmsroot 本体の楽曲ルート（設定の表記のまま）
	 * @return 更新するフォルダ。楽曲ルートの設定と同じ表記（相対ルートなら相対パス）で返す
	 * @throws DownloaderException 検証に失敗した場合（{@link DownloaderException#HOST_REJECTED}）
	 */
	static List<String> validate(JsonValue result, String[] bmsroot, DownloadRequest request) throws DownloaderException {
		JsonValue files = result != null && result.isObject() ? result.get("files") : null;
		if (files == null || !files.isArray()) {
			throw rejected("応答に files がありません");
		}
		if (files.size > MAX_FILES) {
			throw rejected("files の数が多すぎます");
		}
		List<Root> roots = realRoots(bmsroot);
		if (roots.isEmpty()) {
			throw rejected("楽曲ルートフォルダが登録されていません");
		}
		Set<String> folders = new LinkedHashSet<>();
		boolean matched = collect(files, roots, folders, real -> matchesHash(real, request));
		if (!matched) {
			throw rejected("要求した譜面が見つかりません");
		}
		return new ArrayList<>(folders);
	}

	/**
	 * {@code library/added} 通知の {@code files} から、楽曲データベースへ登録するフォルダを求める。
	 * {@link #validate} と同じ条件でファイルを選ぶが、要求がないためハッシュは照合しない。
	 *
	 * @return 更新するフォルダ（楽曲ルートの設定と同じ表記）。登録できるファイルがなければ空
	 */
	static List<String> addedFolders(JsonValue params, String[] bmsroot) {
		JsonValue files = params != null && params.isObject() ? params.get("files") : null;
		if (files == null || !files.isArray() || files.size > MAX_FILES) {
			Logger.getGlobal().warning("library/added の files が不正なため無視します");
			return List.of();
		}
		List<Root> roots = realRoots(bmsroot);
		Set<String> folders = new LinkedHashSet<>();
		if (!roots.isEmpty()) {
			collect(files, roots, folders, real -> false);
		}
		return new ArrayList<>(folders);
	}

	/** 受け付けたファイルの親フォルダを {@code folders} に加え、{@code matches} が一度でも真ならtrueを返す */
	private static boolean collect(JsonValue files, List<Root> roots, Set<String> folders, java.util.function.Predicate<Path> matches) {
		boolean matched = false;
		for (JsonValue v = files.child; v != null; v = v.next) {
			String file = DownloaderProcess.string(v);
			Path accepted = acceptFile(file);
			if (accepted == null) {
				continue;
			}
			Path real;
			try {
				real = accepted.toRealPath();
			} catch (IOException e) {
				skip(file, "実パスを取得できません");
				continue;
			}
			Root root = roots.stream().filter(r -> real.startsWith(r.real) && !real.equals(r.real)).findFirst().orElse(null);
			if (root == null) {
				skip(file, "楽曲ルートの外にあります");
				continue;
			}
			folders.add(root.configured.resolve(root.real.relativize(real.getParent())).toString());
			if (!matched && matches.test(real)) {
				matched = true;
			}
		}
		return matched;
	}

	private static Path acceptFile(String file) {
		if (file == null || file.isEmpty() || file.indexOf('\0') >= 0) {
			skip(file, "パスが文字列ではありません");
			return null;
		}
		Path path;
		try {
			path = Paths.get(file);
		} catch (InvalidPathException e) {
			skip(file, "パスが不正です");
			return null;
		}
		if (!path.isAbsolute()) {
			skip(file, "絶対パスではありません");
			return null;
		}
		String name = path.getFileName() != null ? path.getFileName().toString().toLowerCase(Locale.ROOT) : "";
		if (CHART_EXTENSIONS.stream().noneMatch(name::endsWith)) {
			skip(file, "譜面ファイルではありません");
			return null;
		}
		if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
			skip(file, "通常のファイルではありません");
			return null;
		}
		return path;
	}

	private static List<Root> realRoots(String[] bmsroot) {
		List<Root> roots = new ArrayList<>();
		if (bmsroot == null) {
			return roots;
		}
		for (String r : bmsroot) {
			if (r == null || r.isBlank()) {
				continue;
			}
			try {
				Path configured = Paths.get(r);
				roots.add(new Root(configured, configured.toRealPath()));
			} catch (IOException | InvalidPathException e) {
				// 存在しないルートは対象外
			}
		}
		return roots;
	}

	private static boolean matchesHash(Path file, DownloadRequest request) {
		try {
			if (Files.size(file) > MAX_CHART_BYTES) {
				return false;
			}
			MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
			MessageDigest md5 = MessageDigest.getInstance("MD5");
			try (InputStream in = Files.newInputStream(file)) {
				byte[] buffer = new byte[64 * 1024];
				int n;
				long bytes = 0;
				while ((n = in.read(buffer)) > 0) {
					bytes += n;
					if (bytes > MAX_CHART_BYTES || Thread.currentThread().isInterrupted()) return false;
					sha256.update(buffer, 0, n);
					md5.update(buffer, 0, n);
				}
			}
			HexFormat hex = HexFormat.of();
			return request.sha256 != null ? request.sha256.equals(hex.formatHex(sha256.digest()))
					: request.md5.equals(hex.formatHex(md5.digest()));
		} catch (IOException | NoSuchAlgorithmException e) {
			return false;
		}
	}

	private static void skip(String file, String reason) {
		Logger.getGlobal().warning("ダウンローダーが返したファイルを登録しません: " + file + " : " + reason);
	}

	private static DownloaderException rejected(String message) {
		return new DownloaderException(DownloaderException.HOST_REJECTED, message);
	}
}

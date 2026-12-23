package bms.player.beatoraja.score;

import static bms.player.beatoraja.CourseData.CourseDataConstraint.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter.OutputType;

import bms.model.BMSModel;
import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.util.SafeFiles;

/**
 * プレイヤーのリプレイのファイル。1曲とコースのリプレイ({@code replay/})と、プレイごとの履歴({@code replaylog/})。
 *
 * Replay files of a player: the saved replays of charts and courses in {@code replay/} and the per-play log in
 * {@code replaylog/}.
 */
final class ReplayFiles {

	/** 未定義 LN を含む譜面の、LN モードごとのファイル名の頭。 / File name prefix per LN mode, for charts with undefined long notes. */
	private static final String[] LN_PREFIX = { "", "C", "H" };
	private static final DateTimeFormatter LOG_MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT);
	private static final DateTimeFormatter LOG_DAY_FORMATTER = DateTimeFormatter.ofPattern("dd", Locale.ROOT);
	private static final DateTimeFormatter LOG_TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT);

	private final String playerpath;

	private final String player;

	ReplayFiles(String playerpath, String player) {
		this.playerpath = playerpath;
		this.player = player;
	}

	boolean exists(BMSModel model, int lnmode, int index) {
		return exists(model.getSHA256(), model.containsUndefinedLongNote(), lnmode, index);
	}

	boolean exists(String hash, boolean ln, int lnmode, int index) {
		return Files.exists(Paths.get(filePath(hash, ln, lnmode, index) + ".brd"));
	}

	boolean exists(BMSModel[] models, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		return exists(hashes(models), containsUndefinedLongNote(models), lnmode, index, constraint);
	}

	boolean exists(String[] hash, boolean ln, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		return Files.exists(Paths.get(filePath(hash, ln, lnmode, index, constraint) + ".brd"));
	}

	/**
	 * リプレイデータを読み込む
	 * 
	 * @param model
	 *            対象のBMS
	 * @param lnmode
	 *            LNモード
	 * @return リプレイデータ
	 */
	ReplayData read(BMSModel model, int lnmode, int index) {
		if (exists(model, lnmode, index)) {
			String path = filePath(model, lnmode, index);
			Path replayPath = Paths.get(path + ".brd");
			ReplayData result = readFile(replayPath, ReplayData.class);
			if(isValid(result, replayPath)) {
				return result;
			}
		}
		return null;
	}

	/**
	 * Reads a compressed replay without allowing malformed local replay data to
	 * interrupt selection or play startup.
	 */
	static <T> T readFile(Path path, Class<T> type) {
		Json json = new Json();
		json.setIgnoreUnknownFields(true);
		try (InputStream input = new BufferedInputStream(new GZIPInputStream(Files.newInputStream(path)))) {
			return json.fromJson(type, input);
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().warning("リプレイデータ読み込み失敗 : " + path + " : " + e.getMessage());
			return null;
		}
	}

	private void writeFile(Path path, Object replay) throws IOException {
		Files.createDirectories(Paths.get(folder()));
		Json json = new Json();
		json.setOutputType(OutputType.json);
		var compressed = new ByteArrayOutputStream();
		try (var writer = new OutputStreamWriter(new GZIPOutputStream(compressed), StandardCharsets.UTF_8)) {
			writer.write(json.prettyPrint(replay));
		}
		SafeFiles.write(path, compressed.toByteArray());
	}

	private static boolean isValid(ReplayData replay, Path path) {
		if (replay == null) {
			return false;
		}
		try {
			return replay.validate();
		} catch (RuntimeException e) {
			Logger.getGlobal().warning("リプレイデータ検証失敗 : " + path + " : " + e.getMessage());
			return false;
		}
	}

	/**
	 * リプレイデータを書き込む
	 * 
	 * @param rd
	 *            リプレイデータ
	 * @param model
	 *            対象のBMS
	 * @param lnmode
	 *            LNモード
	 */
	boolean write(ReplayData rd, BMSModel model, int lnmode, int index) {
		if (PreviewGuard.blocks("replay write")) return false;
		try {
			String path = filePath(model, lnmode, index) + ".brd";
			rd.shrink();
			writeFile(Paths.get(path), rd);
			return true;
		} catch (IOException e) {
			e.printStackTrace();
			return false;
		}
	}

	/**
	 * Saves a per-play replay log under {@code replaylog/YYYY-MM/DD/} and returns its
	 * player-relative path using forward slashes, or {@code null} when not saved.
	 */
	String writeLog(ReplayData rd) {
		return writeLog(rd, ZoneId.systemDefault());
	}

	String writeLog(ReplayData rd, ZoneId zone) {
		if (PreviewGuard.blocks("replay write")) return null;
		if (rd == null) return null;
		boolean hasKeylog = rd.keylog != null && rd.keylog.length > 0;
		boolean hasKeyinput = rd.keyinput != null && !rd.keyinput.isEmpty();
		if (!hasKeylog && !hasKeyinput) {
			return null;
		}
		if (hasKeylog) {
			rd.shrink();
		}
		if (rd.keyinput == null || rd.keyinput.isEmpty()) {
			return null;
		}

		long epochSeconds = rd.date > 0 ? rd.date : Instant.now().getEpochSecond();
		ZonedDateTime timestampZdt = Instant.ofEpochSecond(epochSeconds).atZone(zone != null ? zone : ZoneId.systemDefault());
		String monthDir = LOG_MONTH_FORMATTER.format(timestampZdt);
		String dayDir = LOG_DAY_FORMATTER.format(timestampZdt);
		String timestamp = LOG_TIMESTAMP_FORMATTER.format(timestampZdt);

		Path targetDir = Paths.get(playerpath, player, "replaylog", monthDir, dayDir);
		try {
			Files.createDirectories(targetDir);
		} catch (IOException e) {
			Logger.getGlobal().log(Level.WARNING, "リプレイ履歴ディレクトリ作成失敗 : " + targetDir, e);
			return null;
		}

		Json json = new Json();
		json.setOutputType(OutputType.json);
		String payload = json.prettyPrint(rd);
		String baseName = timestamp;
		String fileName = baseName + ".brd";
		Path target = targetDir.resolve(fileName);
		for (int suffix = 1; Files.exists(target); suffix++) {
			fileName = baseName + "_" + suffix + ".brd";
			target = targetDir.resolve(fileName);
		}

		try (var writer = new OutputStreamWriter(
				new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(target))), StandardCharsets.UTF_8)) {
			writer.write(payload);
			return "replaylog/" + monthDir + "/" + dayDir + "/" + fileName;
		} catch (IOException e) {
			Logger.getGlobal().log(Level.WARNING, "リプレイ履歴保存失敗 : " + target, e);
			return null;
		}
	}

	ReplayData[] read(BMSModel[] models, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		return read(hashes(models), containsUndefinedLongNote(models), lnmode, index, constraint);
	}

	/**
	 * コースリプレイデータを読み込む
	 * 
	 * @param hash
	 *            対象のBMSハッシュ群
	 * @param lnmode
	 *            LNモード
	 * @return リプレイデータ
	 */
	private ReplayData[] read(String[] hash, boolean ln, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		if (exists(hash, ln, lnmode, index, constraint)) {
			String path = filePath(hash, ln, lnmode, index, constraint);
			Path replayPath = Paths.get(path + ".brd");
			ReplayData[] result = readFile(replayPath, ReplayData[].class);
			if(result != null && result.length > 0) {
				for(ReplayData rd : result) {
					if(!isValid(rd, replayPath)) {
						return null;
					}
				}
				return result;
			}
		}
		return null;
	}

	boolean write(ReplayData[] rd, BMSModel[] models, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		if (PreviewGuard.blocks("replay write")) return false;
		return write(rd, hashes(models), containsUndefinedLongNote(models), lnmode, index, constraint);
	}

	/**
	 * コースリプレイデータを書き込む
	 * 
	 * @param rd
	 *            リプレイデータ
	 * @param hash
	 *            対象のBMSハッシュ群
	 * @param lnmode
	 *            LNモード
	 */
	private boolean write(ReplayData[] rd, String[] hash, boolean ln, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		if (PreviewGuard.blocks("replay write")) return false;
		try {
			String path = filePath(hash, ln, lnmode, index, constraint) + ".brd";
			Stream.of(rd).forEach(ReplayData::shrink);
			writeFile(Paths.get(path), rd);
			Logger.getGlobal().info("コースリプレイを保存:" + path);
			return true;
		} catch (IOException e) {
			e.printStackTrace();
			return false;
		}
	}

	void delete(BMSModel model, int lnmode, int index) {
		if (PreviewGuard.blocks("replay write")) return;
		if (exists(model, lnmode, index)) {
			try {
				Files.deleteIfExists(Paths.get(filePath(model, lnmode, index) + ".brd"));
			} catch (IOException e) {
				e.printStackTrace();
			}
		}
	}

	private String filePath(BMSModel model, int lnmode, int index) {
		return filePath(model.getSHA256(), model.containsUndefinedLongNote(), lnmode, index);
	}

	private String filePath(String hash, boolean ln, int lnmode, int index) {
		return folder() + File.separatorChar
				+ (ln ? LN_PREFIX[lnmode] : "") + hash + (index > 0 ? "_" + index : "");
	}

	private String filePath(String[] hashes, boolean ln, int lnmode, int index,
			CourseData.CourseDataConstraint[] constraint) {
		StringBuilder hash = new StringBuilder();
		for (String s : hashes) {
			hash.append(s.substring(0, 10));
		}
		StringBuilder sb = new StringBuilder();
		for (CourseData.CourseDataConstraint c : constraint) {
			if (c != CLASS && c != MIRROR && c != RANDOM) {
				for(int i = 0;i < CourseDataConstraint.values().length;i++) {
					if(c == CourseDataConstraint.values()[i]) {
						sb.append(String.format("%02d", i + 1));
						break;
					}
				}
			}
		}
		return folder() + File.separatorChar
				+ (ln ? LN_PREFIX[lnmode] : "") + hash + (sb.length() > 0 ? "_" + sb.toString() : "")
				+ (index > 0 ? "_" + index : "");
	}

	private String folder() {
		return playerpath + File.separatorChar + player + File.separatorChar + "replay";
	}

	private static String[] hashes(BMSModel[] models) {
		return Stream.of(models).map(BMSModel::getSHA256).toArray(String[]::new);
	}

	private static boolean containsUndefinedLongNote(BMSModel[] models) {
		return Stream.of(models).anyMatch(BMSModel::containsUndefinedLongNote);
	}
}

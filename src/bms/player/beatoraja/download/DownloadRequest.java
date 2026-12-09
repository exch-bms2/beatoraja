package bms.player.beatoraja.download;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonValue.ValueType;

import bms.player.beatoraja.song.SongData;

/**
 * ダウンローダーへ送る1件の要求（{@code download} メソッドの params）。
 * <p>
 * 譜面はハッシュで指定する。{@code hints} は本体が難易度表から得ている情報で、ダウンローダーは無視してもよい。
 * </p>
 */
public final class DownloadRequest {

	private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
	private static final Pattern MD5 = Pattern.compile("[0-9a-f]{32}");
	private static final int MAX_HINT_LENGTH = 4096;
	private static final int MAX_PARENT_HASHES = 64;

	/** 小文字16進。なければ null */
	public final String sha256;
	/** 小文字16進。なければ null */
	public final String md5;
	public final String title;
	public final String artist;
	public final String table;
	public final String url;
	public final String appendUrl;
	public final String ipfs;
	public final String appendIpfs;
	public final List<String> parentMd5;

	DownloadRequest(String sha256, String md5, String title, String artist, String table, String url,
			String appendUrl, String ipfs, String appendIpfs, List<String> parentMd5) {
		this.sha256 = normalizeHash(sha256, SHA256);
		this.md5 = normalizeHash(md5, MD5);
		if (this.sha256 == null && this.md5 == null) {
			throw new IllegalArgumentException("sha256 or md5 is required");
		}
		this.title = hint(title);
		this.artist = hint(artist);
		this.table = hint(table);
		this.url = hint(url);
		this.appendUrl = hint(appendUrl);
		this.ipfs = hint(ipfs);
		this.appendIpfs = hint(appendIpfs);
		this.parentMd5 = parentMd5 == null ? List.of()
				: parentMd5.stream().map(h -> normalizeHash(h, MD5)).filter(h -> h != null)
						.limit(MAX_PARENT_HASHES).toList();
	}

	/**
	 * 楽曲から要求を作る。有効なハッシュがなければ null。
	 *
	 * @param tableUrl 楽曲を選んだ難易度表のURL。なければ null
	 */
	public static DownloadRequest of(SongData song, String tableUrl) {
		if (song == null) {
			return null;
		}
		String sha256 = normalizeHash(song.getSha256(), SHA256);
		String md5 = normalizeHash(song.getMd5(), MD5);
		if (sha256 == null && md5 == null) {
			return null;
		}
		return new DownloadRequest(sha256, md5, song.getTitle(), song.getArtist(), tableUrl, song.getUrl(),
				song.getAppendurl(), song.getIpfs(), song.getAppendIpfs(), song.getOrg_md5());
	}

	/** 楽曲が同じか（どちらかのハッシュが一致するか） */
	public boolean isSameChart(DownloadRequest other) {
		return (sha256 != null && sha256.equals(other.sha256)) || (md5 != null && md5.equals(other.md5));
	}

	/** 楽曲が同じか（どちらかのハッシュが一致するか） */
	public boolean isSameChart(SongData song) {
		return song != null && ((sha256 != null && sha256.equalsIgnoreCase(nullToEmpty(song.getSha256())))
				|| (md5 != null && md5.equalsIgnoreCase(nullToEmpty(song.getMd5()))));
	}

	/** 表示名 */
	public String displayName() {
		if (title != null) {
			return title;
		}
		return sha256 != null ? sha256.substring(0, 12) : md5.substring(0, 12);
	}

	JsonValue toParams() {
		JsonValue params = new JsonValue(ValueType.object);
		put(params, "sha256", sha256);
		put(params, "md5", md5);
		JsonValue hints = new JsonValue(ValueType.object);
		put(hints, "title", title);
		put(hints, "artist", artist);
		put(hints, "table", table);
		put(hints, "url", url);
		put(hints, "appendUrl", appendUrl);
		put(hints, "ipfs", ipfs);
		put(hints, "appendIpfs", appendIpfs);
		if (!parentMd5.isEmpty()) {
			JsonValue parents = new JsonValue(ValueType.array);
			for (String h : parentMd5) {
				parents.addChild(new JsonValue(h));
			}
			hints.addChild("parentMd5", parents);
		}
		if (hints.child != null) {
			params.addChild("hints", hints);
		}
		return params;
	}

	private static void put(JsonValue object, String key, String value) {
		if (value != null) {
			object.addChild(key, new JsonValue(value));
		}
	}

	static String normalizeHash(String value, Pattern pattern) {
		if (value == null) {
			return null;
		}
		String lower = value.trim().toLowerCase(Locale.ROOT);
		return pattern.matcher(lower).matches() ? lower : null;
	}

	/** 制御文字を除いた値。空・長すぎる値は null（JSON の1行に収めるため） */
	private static String hint(String value) {
		if (value == null || value.length() > MAX_HINT_LENGTH) {
			return null;
		}
		String cleaned = value.replaceAll("\\p{Cntrl}", "");
		return cleaned.isBlank() ? null : cleaned;
	}

	private static String nullToEmpty(String s) {
		return s == null ? "" : s;
	}
}

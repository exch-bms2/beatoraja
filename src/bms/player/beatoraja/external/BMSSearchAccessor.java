package bms.player.beatoraja.external;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.Json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.TableData.TableFolder;

/**
 * BMS Searchアクセス用クラス
 * @see <a href="https://bmssearch.stoplight.io/docs/bmssearch-api/YXBpOjg0MzMw-bms-search-api">bmssearch-api</a>
 * @author exch
 */
public class BMSSearchAccessor extends TableDataAccessor.TableAccessor {
	private static String API_STRING = "https://api.bmssearch.net/v1/bmses/search?orderBy=PUBLISHED&orderDirection=DESC&limit=20";

	private String tabledir;

	public BMSSearchAccessor(String tabledir) {
		super("BMS Search");
		this.tabledir = tabledir;
	}

	/**
	 * 新着譜面を取得する。一覧を取れなかったとき、曲が 1 つも取れなかったときは null を返し、保存済みの一覧を残す。
	 * 一部の曲の取得に失敗したときは、その曲を除いた一覧を返す。
	 * Returns null, keeping the saved table, when nothing usable was fetched; a song that fails is left out.
	 */
	public TableData read() {
		final BMSSearchElement[] elements;
		try (InputStream input = open(BMSSearchAccessor.API_STRING)) {
			Json json = new Json();
			json.setIgnoreUnknownFields(true);
			elements = json.fromJson(BMSSearchElement[].class, input);
		} catch (Exception e) {
			Logger.getGlobal().severe("BMS Search更新中の例外:" + e.getMessage());
			return null;
		}
		if (elements == null) {
			return null;
		}

		List<SongData> songs = new ArrayList<SongData>();
		int failures = 0;
		for (BMSSearchElement element : elements) {
			if (element == null) {
				continue;
			}
			SongData song = new SongData();
			song.setTitle(element.getTitle());
			song.setArtist(element.getArtist());
			song.setGenre(element.getGenre());
			if (element.getDownloads() != null && element.getDownloads().length > 0 && element.getDownloads()[0] != null) {
				song.setUrl(element.getDownloads()[0].getUrl());
			}

			// MD5取得処理
			try (InputStream bmsInput = open("https://api.bmssearch.net/v1/bmses/" + element.getId() + "/patterns?limit=1")) {
				Json _json = new Json();
				_json.setIgnoreUnknownFields(true);
				BMSPatterns[] patterns = _json.fromJson(BMSPatterns[].class, bmsInput);
				if (patterns != null && patterns.length > 0 && patterns[0] != null && patterns[0].getFile() != null) {
					song.setMd5(patterns[0].getFile().getHashMd5());
				}
			} catch (Exception e) {
				failures++;
				Logger.getGlobal().warning("BMS Searchの譜面情報を取得できません: " + element.getTitle() + " : " + e.getMessage());
				continue;
			}
			// ハッシュのない曲は難易度表として使えない。 / A song without a hash cannot be listed.
			if (song.validate()) {
				songs.add(song);
			}
		}
		if (songs.isEmpty()) {
			Logger.getGlobal().warning("BMS Searchから曲を取得できませんでした。保存済みの一覧を使います");
			return null;
		}

		TableData td = new TableData();
		TableFolder tdenew = new TableFolder();
		tdenew.setName("New");
		tdenew.setSong(songs.toArray(new SongData[songs.size()]));
		td.setFolder(new TableFolder[] { tdenew });
		td.setName("BMS Search");
		Logger.getGlobal().info("BMS Search取得完了" + (failures > 0 ? " (" + failures + "曲は取得失敗)" : ""));
		return td;
	}

	/** URL を開く。テストで差し替える / Opens a URL; replaced in tests */
	protected InputStream open(String url) throws IOException {
		return new URL(url).openStream();
	}

	@Override
	public void write(TableData td) {
		new TableDataAccessor(tabledir).write(td);
	}

	public static class BMSSearchElement {

		private String id;
		private String title;
		private String genre;
		private String artist;
		private Downloads[] downloads;

		public String getId() {
			return id;
		}

		public void setId(String id) {
			this.id = id;
		}

		public String getTitle() {
			return title;
		}

		public void setTitle(String title) {
			this.title = title;
		}

		public String getGenre() {
			return genre;
		}

		public void setGenre(String genre) {
			this.genre = genre;
		}

		public Downloads[] getDownloads() {
			return downloads;
		}

		public void setDownloads(Downloads[] downloads) {
			this.downloads = downloads;
		}

		public String getArtist() {
			return artist;
		}

		public void setArtist(String artist) {
			this.artist = artist;
		}
	}

	public static class Downloads {
		private String url;
		private String description;

		public String getUrl() {
			return url;
		}

		public void setUrl(String url) {
			this.url = url;
		}

		public String getDescription() {
			return description;
		}

		public void setDescription(String description) {
			this.description = description;
		}
	}

	public static class BMSPatterns {
		private BMSPatternsFile file;

		public BMSPatternsFile getFile() {
			return file;
		}

		public void setFile(BMSPatternsFile file) {
			this.file = file;
		}
	}

	public static class BMSPatternsFile {
		private String hashMd5;

		public String getHashMd5() {
			return hashMd5;
		}

		public void setHashMd5(String hashMd5) {
			this.hashMd5 = hashMd5;
		}
	}
}

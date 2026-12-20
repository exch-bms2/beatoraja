package bms.player.beatoraja.ir;

import java.util.HashMap;
import java.util.Map;

import bms.model.BMSModel;
import bms.model.BMSModelUtils;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.song.SongData;

/**
 * IR用譜面データ
 * 
 * @author exch
 */
public class IRChartData {

	/**
	 * 譜面のMD5
	 */
	public final String md5;
	/**
	 * 譜面のSHA256
	 */
	public final String sha256;
	/**
	 * 譜面タイトル
	 */
	public final String title;
	/**
	 * 譜面サブタイトル
	 */
	public final String subtitle;
	/**
	 * 譜面ジャンル
	 */
	public final String genre;
	/**
	 * 譜面アーティスト名
	 */
	public final String artist;
	/**
	 * 譜面サブアーティスト名
	 */
	public final String subartist;
	/**
	 * 楽曲のダウンロードURL
	 */
	public final String url;
	/**
	 * 差分譜面のダウンロードURL
	 */
	public final String appendurl;
	/**
	 * レベル表記
	 */
	public final int level;
	/**
	 * TOTAL値
	 */
	public final int total;
	/**
	 * モード
	 */
	public final Mode mode;
	/**
	 * LN TYPE(-1: 未指定, 0: LN, 1: CN, 2: HCN)
	 */
	public final int lntype;
	/**
	 * 判定幅(bmsonのjudgerank表記)
	 */
	public final int judge;

	/**
	 * 最小BPM
	 */
	public final int minbpm;
	/**
	 * 最大BPM
	 */
	public final int maxbpm;
	/**
	 * 総ノーツ数
	 */
	public final int notes;
	/**
	 * LN TYPE未定義ロングノーツが存在するかどうか
	 */
	public final boolean hasUndefinedLN;
	/**
	 * LNが存在するかどうか
	 */
	public final boolean hasLN;
	/**
	 * CNが存在するかどうか
	 */
	public final boolean hasCN;
	/**
	 * HCNが存在するかどうか
	 */
	public final boolean hasHCN;
	/**
	 * 地雷ノーツが存在するかどうか
	 */
	public final boolean hasMine;
	/**
	 * RANDOM定義が存在するかどうか
	 */
	public final boolean hasRandom;
	/**
	 * ストップシーケンスが存在するかどうか
	 */
	public final boolean hasStop;
	/**
	 * 譜面の長さ(ms)
	 */
	public final int length;
	public final int normalNotes;
	public final int scratchNotes;
	public final int longNotes;
	public final int longScratchNotes;
	public final boolean hasScroll;
	public final boolean hasSpeed;
	public final boolean hasBga;
	public final boolean hasChartInfo;
	
	public final Map<String, String> values = new HashMap<String, String>();

	public IRChartData(String md5, String sha256, String title, String subtitle, String genre, String artist,
			String subartist, String url, String appendurl, int level, int total, Mode mode, int lntype, int judge,
			int minbpm, int maxbpm, int notes, boolean hasUndefinedLN, boolean hasLN, boolean hasCN, boolean hasHCN,
			boolean hasMine, boolean hasRandom, boolean hasStop, int length, int normalNotes, int scratchNotes,
			int longNotes, int longScratchNotes, boolean hasScroll, boolean hasSpeed, boolean hasBga,
			boolean hasChartInfo, Map<String, String> values) {
		this.md5 = md5;
		this.sha256 = sha256;
		this.title = title;
		this.subtitle = subtitle;
		this.genre = genre;
		this.artist = artist;
		this.subartist = subartist;
		this.url = url;
		this.appendurl = appendurl;
		this.level = level;
		this.total = total;
		this.mode = mode;
		this.lntype = lntype;
		this.judge = judge;
		this.minbpm = minbpm;
		this.maxbpm = maxbpm;
		this.notes = notes;
		this.hasUndefinedLN = hasUndefinedLN;
		this.hasLN = hasLN;
		this.hasCN = hasCN;
		this.hasHCN = hasHCN;
		this.hasMine = hasMine;
		this.hasRandom = hasRandom;
		this.hasStop = hasStop;
		this.length = length;
		this.normalNotes = normalNotes;
		this.scratchNotes = scratchNotes;
		this.longNotes = longNotes;
		this.longScratchNotes = longScratchNotes;
		this.hasScroll = hasScroll;
		this.hasSpeed = hasSpeed;
		this.hasBga = hasBga;
		this.hasChartInfo = hasChartInfo;
		if(values != null) {
			this.values.putAll(values);
		}
	}
	
	public IRChartData(SongData song) {
		this(song, song.getBMSModel(), null);
	}
	
	public IRChartData(SongData song, int lntype) {
		this(song, song.getBMSModel(), lntype);
	}

	// The selection graph can be released while an IR request is being prepared.
	private IRChartData(SongData song, BMSModel model, Integer overrideLnType) {
		int lntype = overrideLnType != null ? overrideLnType : model != null ? model.getLntype() : 0;
		this.title = song.getTitle();
		this.subtitle = song.getSubtitle();
		this.genre = song.getGenre();
		this.artist = song.getArtist();
		this.subartist = song.getSubartist();
		this.md5 = song.getMd5();
		this.sha256 = song.getSha256();
		this.url = song.getUrl();
		this.appendurl = song.getAppendurl();
		this.level = song.getLevel();
		
		this.total = (int) (model != null ? model.getTotal() : 0);
		this.mode = model != null ? model.getMode() : null;
		this.judge = song.getJudge();
		this.minbpm = song.getMinbpm();
		this.maxbpm = song.getMaxbpm();
		this.notes = song.getNotes();
		this.hasUndefinedLN = song.hasUndefinedLongNote();
		this.hasLN = song.hasLongNote();
		this.hasCN = song.hasChargeNote();
		this.hasHCN = song.hasHellChargeNote();
		this.hasMine = song.hasMineNote();
		this.hasRandom = song.hasRandomSequence();
		this.hasStop = song.isBpmstop();
		this.lntype = lntype;
		this.length = song.getLength();
		this.normalNotes = model != null ? BMSModelUtils.getTotalNotes(model, BMSModelUtils.TOTALNOTES_KEY) : 0;
		this.scratchNotes = model != null ? BMSModelUtils.getTotalNotes(model, BMSModelUtils.TOTALNOTES_SCRATCH) : 0;
		final int[] longNoteCounts = model != null ? countLongNotes(model) : new int[] {0, 0};
		this.longNotes = longNoteCounts[0];
		this.longScratchNotes = longNoteCounts[1];
		this.hasScroll = song.hasScrollChange();
		this.hasSpeed = song.getMinbpm() != song.getMaxbpm();
		this.hasBga = song.hasBGA();
		this.hasChartInfo = model != null;

		if(model != null) {
			values.putAll(model.getValues());			
		}
	}

	/**
	 * Counts long notes by their start objects only. CN and HCN end objects are
	 * intentionally excluded so each long note is represented once.
	 */
	private static int[] countLongNotes(BMSModel model) {
		int keyLongNotes = 0;
		int scratchLongNotes = 0;

		for (TimeLine timeline : model.getAllTimeLines()) {
			for (int lane = 0; lane < model.getMode().key; lane++) {
				Note note = timeline.getNote(lane);

				if (note instanceof LongNote longNote && !longNote.isEnd()) {
					if (model.getMode().isScratchKey(lane)) {
						scratchLongNotes++;
					} else {
						keyLongNotes++;
					}
				}
			}
		}

		return new int[] {keyLongNotes, scratchLongNotes};
	}
}

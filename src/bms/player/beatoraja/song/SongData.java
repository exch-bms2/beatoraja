package bms.player.beatoraja.song;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import bms.model.*;
import bms.player.beatoraja.util.Validatable;
import bms.player.beatoraja.play.BMSPlayerRule;

/**
 * 楽曲データ
 * 
 * @author exch
 */
public class SongData implements Validatable {

	public static final SongData[] EMPTY = new SongData[0];
	
	public static final int FEATURE_UNDEFINEDLN = 1;
	public static final int FEATURE_MINENOTE = 2;
	public static final int FEATURE_RANDOM = 4;
	public static final int FEATURE_LONGNOTE = 8;
	public static final int FEATURE_CHARGENOTE = 16;
	public static final int FEATURE_HELLCHARGENOTE = 32;
	public static final int FEATURE_STOPSEQUENCE = 64;
	public static final int FEATURE_SCROLL = 128;

	public static final int CONTENT_TEXT = 1;
	public static final int CONTENT_BGA = 2;
	public static final int CONTENT_PREVIEW = 4;
	/** A referenced #WAV file is missing. */
	public static final int CONTENT_MISSING_SOUND = 8;
	/** A referenced #BMP file is missing. */
	public static final int CONTENT_MISSING_BGA = 16;
	/** #STAGEFILE, #BANNER or #BACKBMP is missing. */
	public static final int CONTENT_MISSING_IMAGE = 32;
	/** Resource existence has been checked (distinguishes unchecked rows of older databases). */
	public static final int CONTENT_RESOURCE_CHECKED = 64;
	public static final int CONTENT_NOKEYSOUND = 128;
	/** Any missing resource that affects play (sound or BGA). */
	public static final int CONTENT_MISSING_RESOURCE = CONTENT_MISSING_SOUND | CONTENT_MISSING_BGA;

	public static final int FAVORITE_SONG = 1;
	public static final int FAVORITE_CHART = 2;
	public static final int INVISIBLE_SONG = 4;
	public static final int INVISIBLE_CHART = 8;

	/**
	 * 楽曲タイトル
	 */
	private String title = "";
	/**
	 * 楽曲サブタイトル
	 */
	private String subtitle = "";
	private String fulltitle;
	/**
	 * 楽曲ジャンル
	 */
	private String genre = "";
	/**
	 * 楽曲アーティスト名
	 */
	private String artist = "";
	/**
	 * 楽曲サブアーティスト名
	 */
	private String subartist = "";
	private String fullartist;
	private int favorite;
	private SongReview songReview;
	private List<String> path = new ArrayList<String>();
	private String tag = "";
	private String md5 = "";
	private String sha256 = "";
	private String url;
	private String appendurl;
	private String ipfs;
	private String appendipfs;
	private int date;
	private int adddate;
	private int level;
	private int mode;
	private int feature;
	private int difficulty;
	private int judge;
	/**
	 * 最小BPM
	 */
	private int minbpm;
	/**
	 * 最大BPM
	 */
	private int maxbpm;
	/**
	 * 曲の長さ(ms)
	 */
	private int length;
	private int content;
	private int notes;
	
	/**
	 * STAGEFILE path
	 */
	private String stagefile = "";
	/**
	 * BACKBMP path
	 */
	private String backbmp = "";
	/**
	 * BANNER path
	 */
	private String banner = "";

	/**
	 * PREVIEW path
	 */
	private String preview = "";

	private String folder = "";
	private String parent = "";

	private BMSModel model;
	// A graph is temporary. Never replace the database metadata or the actual play model.
	private transient volatile SelectionGraph selectionGraph;

	public record SelectionGraph(BMSModel model, SongInformation information) {}

	public void setSelectionGraph(SelectionGraph graph) {
		selectionGraph = graph;
	}

	private TimeLine[] timelines;
	private SongInformation info;

	private String charthash;
	private List<String> org_md5;
	private transient volatile ResourceCheck resourceCheck;
	private transient volatile boolean resourceCheckLoaded;

	public SongData() {
		
	}
	
	public SongData(BMSModel model, boolean containstxt) {
		this(model, containstxt, true);
	}

	/**
	 * @param createInformation whether to calculate derived song information now
	 */
	public SongData(BMSModel model, boolean containstxt, boolean createInformation) {
		content = containstxt ? CONTENT_TEXT : 0;
		setBMSModel(model, createInformation);
	}

	public void setBMSModel(BMSModel model) {
		setBMSModel(model, true);
	}

	private void setBMSModel(BMSModel model, boolean createInformation) {
		if(model == null) {
			return;
		}
		this.model = model;
		BMSPlayerRule.validate(model);
		setTitle(model.getTitle());
		setSubtitle(model.getSubTitle());
		genre = model.getGenre();
		setArtist(model.getArtist());
		setSubartist(model.getSubArtist());
		// Selecting the same chart again refreshes the graph, not its list of locations.
		String location = model.getPath();
		if (location != null && !path.contains(location)) {
			path.add(location);
		}
		md5 = model.getMD5();
		sha256 = model.getSHA256();
		banner = model.getBanner();

		setStagefile(model.getStagefile());
		setBackbmp(model.getBackbmp());
        if(preview == null || preview.length() == 0) {
            setPreview(model.getPreview());
        }
		try {
			level = Integer.parseInt(model.getPlaylevel());
		} catch(NumberFormatException e) {

		}
		mode = model.getMode().id;
		if(difficulty == 0) {
			difficulty = model.getDifficulty();			
		}
		judge = model.getJudgerank();
		minbpm = (int) model.getMinBPM();
		maxbpm = (int) model.getMaxBPM();
		feature = 0;
		final int keys = model.getMode().key;
		for (TimeLine tl : model.getAllTimeLines()) {
			if(tl.getStop() > 0) {
				feature |= FEATURE_STOPSEQUENCE;
			}
			if(tl.getScroll() != 1.0) {
				feature |= FEATURE_SCROLL;
			}

			for(int i = 0;i < keys;i++) {
				if(tl.getNote(i) instanceof LongNote) {
					switch(((LongNote) tl.getNote(i)).getType()) {
						case LongNote.TYPE_UNDEFINED:
							feature |= FEATURE_UNDEFINEDLN;
							break;
						case LongNote.TYPE_LONGNOTE:
							feature |= FEATURE_LONGNOTE;
							break;
						case LongNote.TYPE_CHARGENOTE:
							feature |= FEATURE_CHARGENOTE;
							break;
						case LongNote.TYPE_HELLCHARGENOTE:
							feature |= FEATURE_HELLCHARGENOTE;
							break;
					}
				}
				if(tl.getNote(i) instanceof MineNote) {
					feature |= FEATURE_MINENOTE;
				}
			}
		}
		length = model.getLastTime();
		notes = model.getTotalNotes();

		timelines = model.getAllTimeLines();

		feature |= model.getRandom() != null && model.getRandom().length > 0 ? FEATURE_RANDOM : 0;
		content |= model.getBgaList().length > 0 ? CONTENT_BGA : 0;
		content |= length >= 30000 && model.getWavList().length <= (length / (50 * 1000)) + 3 ? CONTENT_NOKEYSOUND : 0;
		
		// 長すぎる譜面は詳細情報なしで扱う。 / An overlong chart stays playable without derived information.
		info = createInformation && SongInformation.isAnalyzable(model) ? new SongInformation(model) : null;
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			charthash = BMSDecoder.convertHexString(md.digest(model.toChartString().getBytes()));
		} catch (NoSuchAlgorithmException e) {
			e.printStackTrace();
		}
	}

	public BMSModel getBMSModel() {
		SelectionGraph graph = selectionGraph;
		return graph != null ? graph.model() : model;
	}

	public int getFavorite() {
		return favorite;
	}
	public void setFavorite(int favorite) {
		this.favorite = favorite;
	}
	public SongReview getSongReview() {
		if (songReview == null) {
			songReview = new SongReview();
		}
		if ((songReview.getSha256() == null || songReview.getSha256().length() == 0) && getSha256().length() > 0) {
			songReview.setSha256(getSha256());
		}
		return songReview;
	}
	public void setSongReview(SongReview songReview) {
		this.songReview = songReview != null ? songReview : new SongReview();
		if ((this.songReview.getSha256() == null || this.songReview.getSha256().length() == 0) && getSha256().length() > 0) {
			this.songReview.setSha256(getSha256());
		}
	}
	public String getPath() {
		if(path.size() > 0) {
			return path.get(0);
		}
		return null;
	}
	
	public void setPath(String path) {
		if(this.path.size() == 0) {
			this.path.add(path);
		} else {
			this.path.set(0, path);			
		}
	}
	
	public void addAnotherPath(String path) {
		this.path.add(path);
	}
	
	public String[] getAllPaths() {
		return path.toArray(new String[0]);
	}
	
	public String getTag() {
		return tag;
	}
	public void setTag(String tag) {
		this.tag = tag;
	}
	public int getAdddate() {
		return adddate;
	}
	public void setAdddate(int adddate) {
		this.adddate = adddate;
	}
	public int getLevel() {
		return level;
	}
	public void setLevel(int level) {
		this.level = level;
	}
	public String getTitle() {
		return title;
	}
	
	public void setTitle(String title) {
		this.title = title;
		fulltitle = null;
	}
	
	public String getSubtitle() {
		return subtitle;
	}
	
	public void setSubtitle(String subtitle) {
		this.subtitle = subtitle;
		fulltitle = null;
	}
	
	public String getFullTitle() {
		if(fulltitle == null) {
			fulltitle = subtitle.length() > 0 ? title + " " + subtitle : title;
		}
		return fulltitle;
	}
	public String getArtist() {
		return artist;
	}
	public void setArtist(String artist) {
		this.artist = artist;
		fullartist = null;
	}
	public String getSubartist() {
		return subartist;
	}
	
	public void setSubartist(String subartist) {
		this.subartist = subartist;
		fullartist = null;
	}
	
	public String getFullArtist() {
		if(fullartist == null) {
			fullartist = subartist.length() > 0 ? artist + " " + subartist : artist;
		}
		return fullartist;
	}
	public String getGenre() {
		return genre;
	}
	public void setGenre(String genre) {
		this.genre = genre;
	}
	public int getMode() {
		return mode;
	}
	public void setMode(int mode) {
		this.mode = mode;
	}
	public int getDate() {
		return date;
	}
	public void setDate(int date) {
		this.date = date;
	}

	public int getDifficulty() {
		return difficulty;
	}

	public void setDifficulty(int difficulty) {
		this.difficulty = difficulty;
	}

	public int getMinbpm() {
		return minbpm;
	}

	public void setMinbpm(int minbpm) {
		this.minbpm = minbpm;
	}

	public int getMaxbpm() {
		return maxbpm;
	}

	public void setMaxbpm(int maxbpm) {
		this.maxbpm = maxbpm;
	}

	public String getBanner() {
		return banner;
	}

	public void setBanner(String banner) {
		this.banner = banner;
	}
	
	public boolean hasDocument() {
		return (content & CONTENT_TEXT) != 0;
	}
	
	public boolean hasBGA() {
		return (content & CONTENT_BGA) != 0;
	}

	public boolean hasPreview() {
		return (content & CONTENT_PREVIEW) != 0;
	}

	public boolean isResourceChecked() {
		return (content & CONTENT_RESOURCE_CHECKED) != 0;
	}

	public boolean hasMissingSound() {
		return (content & CONTENT_MISSING_SOUND) != 0;
	}

	public boolean hasMissingBGA() {
		return (content & CONTENT_MISSING_BGA) != 0;
	}

	public boolean hasMissingImage() {
		return (content & CONTENT_MISSING_IMAGE) != 0;
	}

	/**
	 * Details of missing resources, loaded on demand. Null until loaded or when
	 * nothing is missing.
	 */
	public ResourceCheck getResourceCheck() {
		return resourceCheck;
	}

	public void setResourceCheck(ResourceCheck resourceCheck) {
		this.resourceCheck = resourceCheck;
	}

	/** Whether {@link #getResourceCheck()} has been loaded (or computed). */
	public boolean isResourceCheckLoaded() {
		return resourceCheckLoaded;
	}

	public void setResourceCheckLoaded(boolean loaded) {
		this.resourceCheckLoaded = loaded;
	}

	public boolean hasRandomSequence() {
		return (feature & FEATURE_RANDOM) != 0;
	}

	public boolean hasMineNote() {
		return (feature & FEATURE_MINENOTE) != 0;
	}

	public boolean hasUndefinedLongNote() {
		return (feature & FEATURE_UNDEFINEDLN) != 0;
	}

	public boolean hasLongNote() {
		return (feature & FEATURE_LONGNOTE) != 0;
	}

	public boolean hasChargeNote() {
		return (feature & FEATURE_CHARGENOTE) != 0;
	}

	public boolean hasHellChargeNote() {
		return (feature & FEATURE_HELLCHARGENOTE) != 0;
	}

	public boolean hasAnyLongNote() {
		return (feature & (FEATURE_UNDEFINEDLN | FEATURE_LONGNOTE | FEATURE_CHARGENOTE | FEATURE_HELLCHARGENOTE)) != 0;
	}

	public boolean isBpmstop() {
		return (feature & FEATURE_STOPSEQUENCE) != 0;
	}

	public boolean hasScrollChange() {
		return (feature & FEATURE_SCROLL) != 0;
	}


	public String getMd5() {
		if(md5 == null) {
			md5 = "";
		}
		return md5;
	}
	public void setMd5(String md5) {
		this.md5 = md5;
	}
	public String getSha256() {
		if(sha256 == null) {
			sha256 = "";
		}
		return sha256;
	}
	public void setSha256(String sha256) {
		this.sha256 = sha256;
		if (songReview != null) {
			songReview.setSha256(sha256);
		}
	}
	public int getFeature() {
		return feature;
	}
	public void setFeature(int feature) {
		this.feature = feature;
	}
	public int getContent() {
		return content;
	}
	public void setContent(int content) {
		this.content = content;
	}

	public int getNotes() {
		return notes;
	}

	public void setNotes(int totalnotes) {
		this.notes = totalnotes;
	}

	public int getJudge() {
		return judge;
	}

	public void setJudge(int judge) {
		this.judge = judge;
	}

	public TimeLine[] getTimelines() {
		SelectionGraph graph = selectionGraph;
		return graph != null ? graph.model().getAllTimeLines() : timelines;
	}

	public String getStagefile() {
		return stagefile;
	}

	public void setStagefile(String stagefile) {
		this.stagefile = stagefile;
	}

	public String getBackbmp() {
		return backbmp;
	}

	public void setBackbmp(String backbmp) {
		this.backbmp = backbmp;
	}

	public String getPreview() {
		return preview;
	}

	public void setPreview(String preview) {
		this.preview = preview;
	}

	public SongInformation getInformation() {
		SelectionGraph graph = selectionGraph;
		return graph != null && graph.information() != null ? graph.information() : info;
	}

	public void setInformation(SongInformation info) {
		this.info = info;
	}
	
	public String getFolder() {
		return folder;
	}

	public void setFolder(String folder) {
		this.folder = folder;
	}

	public String getParent() {
		return parent;
	}

	public void setParent(String parent) {
		this.parent = parent;
	}

	public int getLength() {
		return length;
	}

	public void setLength(int length) {
		this.length = length;
	}

	public String getUrl() {
		return url;
	}

	public void setUrl(String url) {
		this.url = url;
	}

	public String getAppendurl() {
		return appendurl;
	}

	public void setAppendurl(String appendurl) {
		this.appendurl = appendurl;
	}

	public String getCharthash() {
		return charthash;
	}

	public void setCharthash(String charthash) {
		this.charthash = charthash;
	}

	public String getIpfs() {
		return ipfs;
	}

	public void setIpfs(String ipfs) {
		this.ipfs = ipfs;
	}

	public String getAppendIpfs() {
		return appendipfs;
	}

	public void setAppendIpfs(String appendipfs) {
		this.appendipfs = appendipfs;
	}

	public List<String> getOrg_md5() {
		return org_md5;
	}

	public void setOrg_md5(List<String> org_md5) {
		this.org_md5 = org_md5;
	}
	
	public void merge(SongData song) {
		if(url == null || url.length() == 0) {
			url = song.getUrl();
		}
		if(appendurl == null || appendurl.length() == 0) {
			appendurl = song.getAppendurl();
		}
	}
	
	public void shrink() {
		fulltitle = fullartist = null;
		path.clear();
		date = adddate = level = mode = feature = difficulty = judge = minbpm = maxbpm = notes = length = 0;
		folder = parent = preview = "";
	}

	@Override
	public boolean validate() {
		if(title == null || title.length() == 0) {
			return false;
		}
		if((md5 == null || md5.length() == 0) && (sha256 == null || sha256.length() == 0)) {
			return false;
		}
		if(subtitle == null) {
			subtitle = "";
		}
		if(artist == null) {
			artist = "";
		}
		if(subartist == null) {
			subartist = "";
		}
		if(banner == null) {
			banner = "";
		}
		if(backbmp == null) {
			backbmp = "";
		}
		if(stagefile == null) {
			stagefile = "";
		}
		return true;
	}
}

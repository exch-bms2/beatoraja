package bms.player.beatoraja;

import bms.player.beatoraja.input.controller.ControllerBackend;
import bms.player.beatoraja.external.discord.DiscordWebhook;
import bms.player.beatoraja.external.obs.ObsControlCommand;

import static bms.player.beatoraja.Resolution.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import bms.player.beatoraja.tool.ToolRegistry;
import java.util.Objects;
import java.util.logging.Logger;

import com.badlogic.gdx.math.MathUtils;
import bms.player.beatoraja.tool.ExternalToolManager.PreviewSetting;
import bms.player.beatoraja.tool.ExternalToolManager.Selection;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.badlogic.gdx.utils.JsonWriter.OutputType;

/**
 * 各種設定項目。config.jsonで保持される
 *
 * @author exch
 */
public class Config implements Validatable {
	public static final int MAX_FPS_MIN = 0;
	public static final int MAX_FPS_MAX = 50000;
	public static final int SCROLL_DURATION_LOW_MIN = 2;
	public static final int SCROLL_DURATION_LOW_MAX = 1000;
	public static final int ANALOG_TICKS_PER_SCROLL_MIN = 1;
	public static final int ANALOG_TICKS_PER_SCROLL_MAX = 1000;

	private static final long MAX_CONFIG_FILE_SIZE = 16 * 1024 * 1024;
	private static final int MAX_CONFIG_PATH_LENGTH = 4096;
	private static final int MAX_CONFIG_LIST_ENTRIES = 128;
	
	/**
	 * 旧コンフィグパス。そのうち削除
	 */
	static final Path configpath_old = Paths.get("config.json");
	/**
	 * コンフィグパス(UTF-8)
	 */
	static final Path configpath = Paths.get("config_sys.json");	

	/**
	 * 選択中のプレイヤー名
	 */
	private String playername;
	/**
	 * ディスプレイモード
	 */
	private DisplayMode displaymode = DisplayMode.WINDOW;
	private ControllerBackend controllerBackend = ControllerBackend.JINPUT;
	private boolean imeBridgeEnabled = true;

	public boolean isImeBridgeEnabled() { return imeBridgeEnabled; }

	public void setImeBridgeEnabled(boolean enabled) { imeBridgeEnabled = enabled; }
	private boolean useObsWs;
	private String obsWsHost = "localhost";
	private int obsWsPort = 4455;
	private String obsWsPass = "";
	private int obsWsRecStopWait = 5000;
	private int obsWsRecMode;
	private java.util.ArrayList<ObsControlCommand> obsCommands = new java.util.ArrayList<>();

	public boolean isUseObsWs() { return useObsWs; }
	public void setUseObsWs(boolean value) { useObsWs = value; }
	public String getObsWsHost() { return obsWsHost; }
	public void setObsWsHost(String value) { obsWsHost = value; }
	public int getObsWsPort() { return obsWsPort; }
	public void setObsWsPort(int value) { obsWsPort = value; }
	public String getObsWsPass() { return obsWsPass; }
	public void setObsWsPass(String value) { obsWsPass = value; }
	public int getObsWsRecStopWait() { return obsWsRecStopWait; }
	public void setObsWsRecStopWait(int value) { obsWsRecStopWait = value; }
	public int getObsWsRecMode() { return obsWsRecMode; }
	public void setObsWsRecMode(int value) { obsWsRecMode = value; }
	public java.util.ArrayList<ObsControlCommand> getObsCommands() { return obsCommands; }
	public void setObsCommands(java.util.ArrayList<ObsControlCommand> value) { obsCommands = value; }

	public ControllerBackend getControllerBackend() {
		return controllerBackend != null ? controllerBackend : ControllerBackend.JINPUT;
	}

	public void setControllerBackend(ControllerBackend backend) {
		controllerBackend = backend != null ? backend : ControllerBackend.JINPUT;
	}
	/** Null keeps the platform's default startup monitor. */
	private MonitorSelection startupMonitor;

	/** Persistent hints only; GLFW handles and enumeration indices are process-local. */
	public static final class MonitorSelection {
		public String name;
		public int x, y;
		public MonitorSelection() { }
		public MonitorSelection(String name, int x, int y) {
			this.name = name; this.x = x; this.y = y;
		}
		public boolean isValid() { return name != null && !name.isBlank() && name.length() <= 1024; }
	}
	/**
	 * 垂直同期
	 */
	private boolean vsync;
	private boolean notePositionSmoothing;
	private boolean nvidiaWaylandWorkaround;
	/**
	 * 解像度
	 */
	private Resolution resolution = HD;

	private boolean useResolution = true;
	private int windowWidth = 1280;
	private int windowHeight = 720;

	/**
	 * フォルダランプの有効/無効
	 */
	private boolean folderlamp = true;

	/**
	 * オーディオコンフィグ
	 */
	private AudioConfig audio;

	/**
	 * 最大FPS。垂直同期OFFの時のみ有効
	 */
	private int maxFramePerSecond = 240;

	private int prepareFramePerSecond = 0;
	/**
	 * 検索バー同時表示上限数
	 */
	private int maxSearchBarCount = 10;
	/**
	 * 所持していない楽曲バーを表示するかどうか
	 */
	private boolean showNoSongExistingBar = true;
	/**
	 * 選曲バー移動速度の最初
	 */
	private int scrolldurationlow = 300;
	/**
	 * 選曲バー移動速度の2つ目以降
	 */
	private int scrolldurationhigh = 50;
	/**
	 * 選曲バーとレーンカバーのアナログスクロール
	 */
	private boolean analogScroll = true;
	/**
	 * 選曲バー移動速度に関連（アナログスクロール）
	 */
	private int analogTicksPerScroll = 3;

	/**
	 * プレビュー再生
	 */
	private SongPreview songPreview = SongPreview.LOOP;
	// Preserve the old flag for older launchers. Approval and playback policy are independent.
	private boolean bmsBrewerEnabled;
	private String previewMode = "AUTO";
	private boolean brewerApproved;
	private String previewProvider = "";
	private String[] previewApprovals = {};
	private int brewerSeconds = 30;
	private int brewerCacheMiB = 512;
	private String brewerQuality = "fast";
	private boolean brewerUpgrade = true;
	private String downloaderApproval = "";

	public PreviewSetting getPreviewMode() {
		return switch (previewMode == null ? "" : previewMode) {
			case "ON" -> PreviewSetting.ON;
			case "AUTO" -> PreviewSetting.AUTO;
			default -> PreviewSetting.OFF;
		};
	}

	public String getPreviewProvider() { return previewProvider; }
	public List<String> getPreviewApprovals() { return List.of(previewApprovals); }
	public boolean isPreviewApproved() {
		return !previewProvider.isEmpty() && Arrays.asList(previewApprovals).contains(previewProvider);
	}
	public boolean isPreviewGenerationEnabled() {
		return getPreviewMode() != PreviewSetting.OFF && isPreviewApproved();
	}

	// Each approval applies only to tools/<id> for preview generation.
	public void selectPreview(String id, PreviewSetting mode, Collection<String> approvals) {
		previewProvider = ToolRegistry.validId(id) ? id : "";
		previewApprovals = approvals.stream().filter(ToolRegistry::validId).distinct().sorted().toArray(String[]::new);
		previewMode = mode.name();
		// Older hosts can only run BMSBrewer. Never enable it on behalf of another provider.
		brewerApproved = "bmsbrewer".equals(previewProvider) && isPreviewApproved();
		bmsBrewerEnabled = isBmsBrewerEnabled();
	}

	public boolean isBrewerApproved() { return brewerApproved; }
	public boolean isBmsBrewerEnabled() { return brewerApproved && getPreviewMode() != PreviewSetting.OFF; }

	public void setBmsBrewerEnabled(boolean enabled) {
		setPreviewPolicy(enabled ? PreviewSetting.ON : PreviewSetting.OFF, enabled);
	}

	public void setPreviewPolicy(PreviewSetting mode, boolean approved) {
		var approvals = new java.util.HashSet<>(getPreviewApprovals());
		if (approved) approvals.add("bmsbrewer");
		else approvals.remove("bmsbrewer");
		selectPreview("bmsbrewer", mode, approvals);
	}

	public int getBrewerSeconds() { return brewerSeconds; }
	public int getBrewerCacheMiB() { return brewerCacheMiB; }
	public String getBrewerQuality() { return brewerQuality; }
	public boolean isBrewerUpgrade() { return brewerUpgrade; }

	public void setBrewerOptions(int seconds, int cacheMiB, String quality, boolean upgrade) {
		brewerSeconds = Math.max(5, Math.min(30, seconds));
		brewerCacheMiB = Math.max(32, Math.min(8192, cacheMiB));
		brewerQuality = "standard".equals(quality) || "quality".equals(quality) ? quality : "fast";
		brewerUpgrade = upgrade;
	}

	public String getDownloaderApproval() { return downloaderApproval; }

	public void selectDownloader(String id, String approval) {
		downloader = id == null ? "" : id;
		downloaderApproval = !downloader.isEmpty() && ("tools/" + id).equals(approval) ? approval : "";
	}

	private void normalizePreview() {
		selectPreview(previewProvider, getPreviewMode(),
				previewApprovals == null ? List.of() : Arrays.asList(previewApprovals));
	}

	private void migrateTools(JsonValue values) {
		Boolean old = values.has("bmsBrewerEnabled") ? bmsBrewerEnabled : null;
		Selection selection = Selection.migrate(downloader, old);
		if (!values.has("previewProvider") && !values.has("previewApprovals")) {
			if (values.has("previewMode") || values.has("brewerApproved")) {
				setPreviewPolicy(getPreviewMode(), brewerApproved);
			} else if (old != null) {
				setPreviewPolicy(selection.preview(), old);
			}
		} else {
			normalizePreview();
		}
		selectDownloader(selection.downloader(), values.has("downloaderApproval") ? downloaderApproval : "");
	}
	/**
	 * スキン画像のキャッシュイメージを作成するかどうか
	 */
    private boolean cacheSkinImage = false;
    /**
     * songinfoデータベースを使用するかどうか
     */
    private boolean useSongInfo = true;

	private String songpath = SONGPATH_DEFAULT;
	public static final String SONGPATH_DEFAULT = "songdata.db";

	private String songinfopath = SONGINFOPATH_DEFAULT;
	public static final String SONGINFOPATH_DEFAULT = "songinfo.db";

	private String tablepath = TABLEPATH_DEFAULT;
	public static final String TABLEPATH_DEFAULT = "table";

	private String playerpath = PLAYERPATH_DEFAULT;
	public static final String PLAYERPATH_DEFAULT = "player";

	private String skinpath = SKINPATH_DEFAULT;
	public static final String SKINPATH_DEFAULT = "skin";

	private String bgmpath = "bgm";

	private String soundpath = "sound";

	private String systemfontpath = "font/VL-Gothic-Regular.ttf";
	private String messagefontpath = "font/VL-Gothic-Regular.ttf";
	/**
	 * BMSルートディレクトリパス
	 */
	private String[] bmsroot = new String[0];
	/**
	 * 難易度表URL
	 */
	private String[] tableURL = DEFAULT_TABLEURL;
	/**
	 * BGA表示
	 */
	private int bga = BGA_ON;
	public static final int BGA_ON = 0;
	public static final int BGA_AUTO = 1;
	public static final int BGA_OFF = 2;
	/**
	 * BGA拡大
	 */
	private int bgaExpand = BGAEXPAND_KEEP_ASPECT_RATIO;
	public static final int BGAEXPAND_FULL = 0;
	public static final int BGAEXPAND_KEEP_ASPECT_RATIO = 1;
	public static final int BGAEXPAND_OFF = 2;

	private int frameskip = 1;

	private boolean updatesong = false;

	/**
	 * Shows a message on the decide screen when key sound files of the chart are
	 * missing.
	 */
	private boolean missingResourceNotice = true;

	/**
	 * Minimum share of sound events (percent) whose #WAV file is missing before
	 * the decide-screen message is shown. 0 shows it for any missing key sound.
	 */
	private int missingResourceNoticeThreshold = 1;

	/**
	 * Whether song database updates also scan charts stored in ZIP or RAR archives.
	 */
	private boolean scanSongArchives = false;

	/**
	 * Controls whether song archives are read directly or expanded into the song
	 * library during a song database update.
	 */
	private SongArchiveExtractMode songArchiveExtractMode = SongArchiveExtractMode.NO_TEMPORARY_FILES;

	private int skinPixmapGen = 4;
	private int stagefilePixmapGen = 2;
	private int bannerPixmapGen = 2;
	private int songResourceGen = 1;

	/** Enables low-frequency resource summaries at main-state transitions. */
	private boolean memoryDiagnostics = false;

	/** ipfs フォルダを楽曲ルートに加える（従来の IPFS ダウンロード済み楽曲の読み込み用） */
	private boolean enableIpfs = true;
	/** 有効にする外部楽曲ダウンローダーの id（tools/）。空なら無効 */
	private String downloader = "";

	private int irSendCount = 5;

	private boolean useDiscordRPC = false;
	private int webhookOption;
	private String webhookName = "";
	private String webhookAvatar = "";
	private String[] webhookUrl = new String[0];
	private boolean setClipboardScreenshot = false;

	private static final String[] DEFAULT_TABLEURL = { "https://rattoto10.jounin.jp/table.html",
			"https://rattoto10.jounin.jp/table_insane.html",
			"https://rattoto10.jounin.jp/table_overjoy.html",
			"https://miraiscarlet.github.io/bms/table/genocide_normal/normal_bms.html",
			"https://miraiscarlet.github.io/bms/table/genocide_insane/insane_bms.html",
			"http://walkure.net/hakkyou/for_glassist/bms/?lamp=easy",
			"http://walkure.net/hakkyou/for_glassist/bms/?lamp=normal",
			"http://walkure.net/hakkyou/for_glassist/bms/?lamp=hard",
			"http://walkure.net/hakkyou/for_glassist/bms/?lamp=fc",
			"https://stellabms.xyz/sl/table.html",
			"https://stellabms.xyz/st/table.html",
			"https://deltabms.yaruki0.net/table/data/dpdelta_head.json",
			"https://deltabms.yaruki0.net/table/data/insane_head.json",
			"https://stellabms.xyz/dp/table.html",
			"https://stellabms.xyz/dpst/table.html",
			"https://mocha-repository.info/table/ln_header.json",
			"https://pmsdifficulty.xxxxxxxx.jp/_pastoral_insane_table.html",
			"https://excln.github.io/table24k/table.html",
	};

	public Config() {
	}

	public String getPlayername() {
		return playername;
	}

	public void setPlayername(String playername) {
		this.playername = playername;
	}

	public boolean isVsync() {
		return vsync;
	}

	public void setVsync(boolean vsync) {
		this.vsync = vsync;
	}

	public boolean isNotePositionSmoothing() {
		return notePositionSmoothing;
	}

	public void setNotePositionSmoothing(boolean notePositionSmoothing) {
		this.notePositionSmoothing = notePositionSmoothing;
	}

	public boolean isNotePositionSmoothingEnabled() {
		String override = System.getProperty("beatoraja.notePositionSmoothing");
		return override == null ? notePositionSmoothing : Boolean.parseBoolean(override);
	}

	public boolean isNvidiaWaylandWorkaround() {
		return nvidiaWaylandWorkaround;
	}

	public void setNvidiaWaylandWorkaround(boolean enabled) {
		nvidiaWaylandWorkaround = enabled;
	}

	boolean isNvidiaWaylandWorkaroundEnabled() {
		String override = System.getProperty("beatoraja.nvidiaWaylandWorkaround");
		return override == null ? nvidiaWaylandWorkaround : Boolean.parseBoolean(override);
	}

	public int getBga() {
		return bga;
	}

	public void setBga(int bga) {
		this.bga = bga;
	}

	public AudioConfig getAudioConfig() {
		return audio;
	}

	public void setAudioConfig(AudioConfig audio) {
		this.audio = audio;
	}

	public int getMaxFramePerSecond() {
		return maxFramePerSecond;
	}

	public void setMaxFramePerSecond(int maxFramePerSecond) {
		this.maxFramePerSecond = maxFramePerSecond;
	}

	public int getPrepareFramePerSecond() {
		return prepareFramePerSecond;
	}

	public void setPrepareFramePerSecond(int prepareFramePerSecond) {
		this.prepareFramePerSecond = prepareFramePerSecond;
	}

	public String[] getBmsroot() {
		return bmsroot;
	}

	public void setBmsroot(String[] bmsroot) {
		this.bmsroot = bmsroot;
	}

	public String[] getTableURL() {
		return tableURL;
	}

	public void setTableURL(String[] tableURL) {
		this.tableURL = tableURL;
	}

	public boolean isFolderlamp() {
		return folderlamp;
	}

	public void setFolderlamp(boolean folderlamp) {
		this.folderlamp = folderlamp;
	}

	public Resolution getResolution() {
		return resolution;
	}

	public void setResolution(Resolution resolution) {
		this.resolution = resolution;
	}

	public int getWindowWidth() {
		return windowWidth;
	}

	public void setWindowWidth(int width) {
		this.windowWidth = width;
	}

	public int getWindowHeight() {
		return windowHeight;
	}

	public void setWindowHeight(int height) {
		this.windowHeight = height;
	}

	public int getFrameskip() {
		return frameskip;
	}

	public void setFrameskip(int frameskip) {
		this.frameskip = frameskip;
	}

	public String getBgmpath() {
		return bgmpath;
	}

	public void setBgmpath(String bgmpath) {
		this.bgmpath = bgmpath;
	}

	public String getSoundpath() {
		return soundpath;
	}

	public void setSoundpath(String soundpath) {
		this.soundpath = soundpath;
	}

	public int getMaxSearchBarCount() {
	    return maxSearchBarCount;
    }

    public void setMaxSearchBarCount(int maxSearchBarCount) {
	    this.maxSearchBarCount = maxSearchBarCount;
    }

	public boolean isShowNoSongExistingBar() {
		return showNoSongExistingBar;
	}

	public void setShowNoSongExistingBar(boolean showNoExistingSongBar) {
		this.showNoSongExistingBar = showNoExistingSongBar;
	}

	public int getScrollDurationLow(){
		return scrolldurationlow;
	}
	public void setScrollDutationLow(int scrolldurationlow){
		this.scrolldurationlow = scrolldurationlow;
	}
	public int getScrollDurationHigh(){
		return scrolldurationhigh;
	}
	public void setScrollDutationHigh(int scrolldurationhigh){
		this.scrolldurationhigh = scrolldurationhigh;
	}

    public boolean isAnalogScroll() {
        return analogScroll;
    }
    public void setAnalogScroll(boolean analogScroll) {
        this.analogScroll = analogScroll;
    }

    public int getAnalogTicksPerScroll() {
        return analogTicksPerScroll;
    }
    public void setAnalogTicksPerScroll(int analogTicksPerScroll) {
        this.analogTicksPerScroll = Math.max(analogTicksPerScroll, 1);
    }

	public SongPreview getSongPreview() {
		return songPreview;
	}

	public void setSongPreview(SongPreview songPreview) {
		this.songPreview = songPreview;
	}

	public boolean isUseSongInfo() {
		return useSongInfo;
	}

	public void setUseSongInfo(boolean useSongInfo) {
		this.useSongInfo = useSongInfo;
	}

	public int getBgaExpand() {
		return bgaExpand;
	}

	public void setBgaExpand(int bgaExpand) {
		this.bgaExpand = bgaExpand;
	}

	public boolean isCacheSkinImage() {
		return cacheSkinImage;
	}

	public void setCacheSkinImage(boolean cacheSkinImage) {
		this.cacheSkinImage = cacheSkinImage;
	}

	public boolean isUseDiscordRPC() {
		return useDiscordRPC;
	}

	public void setUseDiscordRPC(boolean useDiscordRPC) {
		this.useDiscordRPC = useDiscordRPC;
	}

	public int getWebhookOption() { return webhookOption; }
	public void setWebhookOption(int value) { webhookOption = value; }
	public String getWebhookName() { return webhookName; }
	public void setWebhookName(String value) { webhookName = value; }
	public String getWebhookAvatar() { return webhookAvatar; }
	public void setWebhookAvatar(String value) { webhookAvatar = value; }
	public String[] getWebhookUrl() { return webhookUrl != null ? webhookUrl.clone() : new String[0]; }
	public void setWebhookUrl(String[] value) { webhookUrl = value != null ? value.clone() : new String[0]; }
	
	public boolean isSetClipboardWhenScreenshot() {
		return setClipboardScreenshot;
	}

	public void setClipboardWhenScreenshot(boolean setClipboardScreenshot) {
		this.setClipboardScreenshot = setClipboardScreenshot;
	}

	public boolean isUpdatesong() {
		return updatesong;
	}

	public boolean isMissingResourceNotice() {
		return missingResourceNotice;
	}

	public void setMissingResourceNotice(boolean missingResourceNotice) {
		this.missingResourceNotice = missingResourceNotice;
	}

	public int getMissingResourceNoticeThreshold() {
		return missingResourceNoticeThreshold;
	}

	public void setMissingResourceNoticeThreshold(int missingResourceNoticeThreshold) {
		this.missingResourceNoticeThreshold = missingResourceNoticeThreshold;
	}

	public void setUpdatesong(boolean updatesong) {
		this.updatesong = updatesong;
	}

	public boolean isScanSongArchives() {
		return scanSongArchives;
	}

	public void setScanSongArchives(boolean scanSongArchives) {
		this.scanSongArchives = scanSongArchives;
	}

	public SongArchiveExtractMode getSongArchiveExtractMode() {
		return songArchiveExtractMode;
	}

	public void setSongArchiveExtractMode(SongArchiveExtractMode songArchiveExtractMode) {
		this.songArchiveExtractMode = songArchiveExtractMode;
	}

	public DisplayMode getDisplaymode() {
		return displaymode;
	}

	public void setDisplaymode(DisplayMode displaymode) {
		this.displaymode = displaymode;
	}

	public MonitorSelection getStartupMonitor() { return startupMonitor; }

	public void setStartupMonitor(MonitorSelection startupMonitor) { this.startupMonitor = startupMonitor; }

	public int getSkinPixmapGen() {
		return skinPixmapGen;
	}

	public void setSkinPixmapGen(int skinPixmapGen) {
		this.skinPixmapGen = skinPixmapGen;
	}

	public int getStagefilePixmapGen() {
		return stagefilePixmapGen;
	}

	public void setStagefilePixmapGen(int stagefilePixmapGen) {
		this.stagefilePixmapGen = stagefilePixmapGen;
	}

	public int getBannerPixmapGen() {
		return bannerPixmapGen;
	}

	public void setBannerPixmapGen(int bannerPixmapGen) {
		this.bannerPixmapGen = bannerPixmapGen;
	}

	public int getSongResourceGen() {
		return songResourceGen;
	}

	public void setSongResourceGen(int songResourceGen) {
		this.songResourceGen = songResourceGen;
	}

	public boolean isMemoryDiagnostics() {
		return memoryDiagnostics;
	}

	public void setMemoryDiagnostics(boolean memoryDiagnostics) {
		this.memoryDiagnostics = memoryDiagnostics;
	}

	public boolean isEnableIpfs() {
		return enableIpfs;
	}

	public void setEnableIpfs(boolean enableIpfs) {
		this.enableIpfs = enableIpfs;
	}

	public String getDownloader() {
		return downloader;
	}

	public void setDownloader(String downloader) {
		// An ID alone cannot authorize a tools registration.
		selectDownloader(downloader, "");
	}

	public String getSongpath() {
		return songpath;
	}

	public void setSongpath(String songpath) {
		this.songpath = songpath;
	}

	public String getSonginfopath() {
		return songinfopath;
	}

	public void setSonginfopath(String songinfopath) {
		this.songinfopath = songinfopath;
	}

	public String getTablepath() {
		return tablepath;
	}

	public void setTablepath(String tablepath) {
		this.tablepath = tablepath;
	}

	public String getPlayerpath() {
		return playerpath;
	}

	public void setPlayerpath(String playerpath) {
		this.playerpath = playerpath;
	}

	public String getSkinpath() {
		return skinpath;
	}

	public void setSkinpath(String skinpath) {
		this.skinpath = skinpath;
	}

	public String getSystemfontpath() {
		return systemfontpath;
	}

	public void setSystemfontpath(String systemfontpath) {
		this.systemfontpath = systemfontpath;
	}

	public String getMessagefontpath() {
		return messagefontpath;
	}

	public void setMessagefontpath(String messagefontpath) {
		this.messagefontpath = messagefontpath;
	}

	public boolean validate() {
		if (webhookOption < DiscordWebhook.OFF || webhookOption > DiscordWebhook.SCORE_CARD) {
			webhookOption = DiscordWebhook.OFF;
		}
		if (webhookName == null || webhookName.length() > 80) webhookName = "";
		webhookAvatar = DiscordWebhook.normalizeAvatar(webhookAvatar);
		webhookUrl = Arrays.stream(webhookUrl == null ? new String[0] : webhookUrl)
				.limit(DiscordWebhook.MAX_DESTINATIONS).map(DiscordWebhook::normalizeUrl)
				.filter(Objects::nonNull).distinct().toArray(String[]::new);
		if (obsWsHost == null || obsWsHost.isBlank() || obsWsHost.length() > 253) obsWsHost = "localhost";
		if (obsWsPass == null || obsWsPass.length() > 4096) obsWsPass = "";
		obsWsPort = MathUtils.clamp(obsWsPort, 1, 65535);
		obsWsRecStopWait = MathUtils.clamp(obsWsRecStopWait, 0, 10000);
		obsWsRecMode = MathUtils.clamp(obsWsRecMode, 0, 2);
		if (obsCommands == null) obsCommands = new java.util.ArrayList<>();
		obsCommands.removeIf(command -> command == null || !command.isValid());
		if (obsCommands.size() > MAX_CONFIG_LIST_ENTRIES)
			obsCommands = new java.util.ArrayList<>(obsCommands.subList(0, MAX_CONFIG_LIST_ENTRIES));
		controllerBackend = getControllerBackend();
		displaymode = (displaymode != null) ? displaymode : DisplayMode.WINDOW;
		if (startupMonitor != null && !startupMonitor.isValid()) startupMonitor = null;
		resolution = (resolution != null) ? resolution : Resolution.HD;

		windowWidth = MathUtils.clamp(windowWidth, Resolution.SD.width, Resolution.ULTRAHD.width);
		windowHeight = MathUtils.clamp(windowHeight, Resolution.SD.height, Resolution.ULTRAHD.height);

		if(audio == null) {
			audio = new AudioConfig();
		}
		audio.validate();
		maxFramePerSecond = MathUtils.clamp(maxFramePerSecond, MAX_FPS_MIN, MAX_FPS_MAX);
		prepareFramePerSecond = MathUtils.clamp(prepareFramePerSecond, 0, 100000);
        maxSearchBarCount = MathUtils.clamp(maxSearchBarCount, 1, 100);
		songPreview = (songPreview != null) ? songPreview : SongPreview.LOOP;
		songArchiveExtractMode = (songArchiveExtractMode != null) ? songArchiveExtractMode
				: SongArchiveExtractMode.NO_TEMPORARY_FILES;

		scrolldurationlow = MathUtils.clamp(scrolldurationlow, SCROLL_DURATION_LOW_MIN, SCROLL_DURATION_LOW_MAX);
		scrolldurationhigh = MathUtils.clamp(scrolldurationhigh, 1, 1000);
		analogTicksPerScroll = MathUtils.clamp(analogTicksPerScroll, ANALOG_TICKS_PER_SCROLL_MIN, ANALOG_TICKS_PER_SCROLL_MAX);
		irSendCount = MathUtils.clamp(irSendCount, 1, 100);
		frameskip = MathUtils.clamp(frameskip, 0, 10);

		skinPixmapGen = MathUtils.clamp(skinPixmapGen, 0, 100);
		stagefilePixmapGen = MathUtils.clamp(stagefilePixmapGen, 0, 100);
		bannerPixmapGen = MathUtils.clamp(bannerPixmapGen, 0, 100);
		songResourceGen = MathUtils.clamp(songResourceGen, 0, 100);
		missingResourceNoticeThreshold = MathUtils.clamp(missingResourceNoticeThreshold, 0, 100);

		bmsroot = sanitizePathList(bmsroot);
		tableURL = sanitizeTextList(tableURL, DEFAULT_TABLEURL);

		bga = MathUtils.clamp(bga, 0, 2);
		bgaExpand = MathUtils.clamp(bgaExpand, 0, 2);
		if (!bms.player.beatoraja.download.DownloaderManifest.isValidId(downloader)) {
			selectDownloader("", "");
		}
		normalizePreview();
		setBrewerOptions(brewerSeconds, brewerCacheMiB, brewerQuality, brewerUpgrade);

		songpath = sanitizePath(songpath, SONGPATH_DEFAULT);
		songinfopath = sanitizePath(songinfopath, SONGINFOPATH_DEFAULT);
		tablepath = sanitizePath(tablepath, TABLEPATH_DEFAULT);
		playerpath = sanitizePath(playerpath, PLAYERPATH_DEFAULT);
		skinpath = sanitizePath(skinpath, SKINPATH_DEFAULT);
		bgmpath = sanitizeOptionalPath(bgmpath, "bgm");
		soundpath = sanitizeOptionalPath(soundpath, "sound");
		systemfontpath = sanitizePath(systemfontpath, "font/VL-Gothic-Regular.ttf");
		messagefontpath = sanitizePath(messagefontpath, "font/VL-Gothic-Regular.ttf");
		playername = PlayerConfig.isValidPlayerId(playername) ? playername : "player1";
		return true;
	}

	static boolean isUsablePath(String value) {
		if (value == null || value.isBlank() || value.length() > MAX_CONFIG_PATH_LENGTH) {
			return false;
		}
		try {
			Paths.get(value);
			return true;
		} catch (InvalidPathException e) {
			return false;
		}
	}

	private static String sanitizePath(String value, String defaultValue) {
		return isUsablePath(value) ? value : defaultValue;
	}

	private static String sanitizeOptionalPath(String value, String defaultValue) {
		return value != null && value.isEmpty() ? value : sanitizePath(value, defaultValue);
	}

	private static String[] sanitizePathList(String[] values) {
		if (values == null) {
			return new String[0];
		}
		return java.util.Arrays.stream(values)
				.filter(Config::isUsablePath)
				.toArray(String[]::new);
	}

	private static String[] sanitizeTextList(String[] values, String[] defaultValues) {
		if (values == null) {
			return defaultValues.clone();
		}
		return java.util.Arrays.stream(values)
				.limit(MAX_CONFIG_LIST_ENTRIES)
				.filter(value -> value != null && !value.isBlank() && value.length() <= MAX_CONFIG_PATH_LENGTH)
				.toArray(String[]::new);
	}

	public static Config read() {
		Config config = readSystemConfig();
		PlayerConfig.init(config);
		return config;
	}

	static Config readSystemConfig() {
		Config config = null;
		if (Files.exists(configpath)) {
			config = read(configpath, StandardCharsets.UTF_8);
			if (config == null) {
				// 初期設定で上書きされる前に残す。 / Keep it before the defaults overwrite it.
				SafeFiles.keepCopy(configpath, "config_sys_backup");
			}
		} else if(Files.exists(configpath_old)) {
			// 旧コンフィグ読み込み。そのうち削除
			config = read(configpath_old, StandardCharsets.UTF_8);
		}
		if(config == null) {
			config = new Config();
		}
		config.validate();

		return config;
	}

	static Config read(Path path, java.nio.charset.Charset charset) {
		try {
			if (!Files.isRegularFile(path) || Files.size(path) > MAX_CONFIG_FILE_SIZE) {
				Logger.getGlobal().warning("System config is not a regular file or exceeds " + MAX_CONFIG_FILE_SIZE + " bytes: " + path);
				return null;
			}
			Json json = new Json();
			json.setIgnoreUnknownFields(true);
			JsonValue values = new JsonReader().parse(Files.readString(path, charset));
			Config config = json.readValue(Config.class, values);
			config.migrateTools(values);
			if (!values.has("scanSongArchives") && values.has("zipSongArchives")) {
				config.setScanSongArchives(values.getBoolean("zipSongArchives", false));
			}
			return config;
		} catch (Exception e) {
			// JSON parser messages can include raw config values, including webhook tokens.
			Logger.getGlobal().warning("Failed to read system config " + path + " (" + e.getClass().getSimpleName() + ")");
			return null;
		}
	}

	public static void write(Config config) {
		if (config == null || bms.player.beatoraja.preview.PreviewGuard.blocks("config write")) {
			return;
		}
		config.validate();
		Json json = new Json();
		json.setUsePrototypes(false);
		json.setOutputType(OutputType.json);
		try {
			SafeFiles.write(configpath, json.prettyPrint(config).getBytes(StandardCharsets.UTF_8));
		} catch (IOException | RuntimeException e) {
			Logger.getGlobal().severe("設定ファイルの保存失敗 : " + e);
			e.printStackTrace();
		}
	}

	public int getIrSendCount() {
		return irSendCount;
	}

	public void setIrSendCount(int irSendCount) {
		this.irSendCount = irSendCount;
	}

	public boolean isUseResolution() {
		return useResolution;
	}

	public void setUseResolution(boolean useResolution) {
		this.useResolution = useResolution;
	}

	public enum DisplayMode {
		FULLSCREEN,BORDERLESS,WINDOW;
	}

	public enum SongPreview {
		NONE,ONCE,LOOP;
	}

	public enum SongArchiveExtractMode {
		NO_TEMPORARY_FILES, TEMPORARY, SONG_DIRECTORY;
	}
}

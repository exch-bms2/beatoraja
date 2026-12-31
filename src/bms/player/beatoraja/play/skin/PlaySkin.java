package bms.player.beatoraja.play.skin;

import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.play.PomyuCharaProcessor;
import bms.player.beatoraja.play.SkinPractice;
import bms.player.beatoraja.skin.*;

import com.badlogic.gdx.math.Rectangle;


/**
 * プレイスキン
 *
 * @author exch
 */
public final class PlaySkin extends Skin {
	private SkinConfig.Property editableNoteProperties;

	public void setEditableNoteProperties(SkinConfig.Property properties) {
		editableNoteProperties = properties;
	}

	@Override
	protected void applyConfig(SkinConfig config, PlayerResource resource) {
		var properties = config.getProperties();
		if (SkinOffsetSettings.migrateLegacy(this, properties, config.getPath())) {
			PlayerConfig.write(resource.getConfig().getPlayerpath(), resource.getPlayerConfig());
		} else if (properties.hasLegacyNoteAdjustment()) {
			java.util.logging.Logger.getGlobal().warning("Legacy note adjustment retained but not applied: "
					+ config.getPath() + " " + java.util.Arrays.toString(properties.getNoteAdjustment()));
		}
		setEditableNoteProperties(properties);
	}

	@Override
	protected boolean acceptsPendingSettings() {
		return true;
	}

	public SkinConfig.Property getEditableNoteProperties() {
		return editableNoteProperties;
	}

	/**
	 * STATE_READYからSTATE_PLAYに移行するまでのマージン(ms)
	 */
	private int playstart;
	/**
	 * BATTLE で 1P と 2P の入力を入れ替えるか(LR2 の #FLIPSIDE)
	 */
	private boolean flipSide;

	private SkinImage[] line = new SkinImage[0];
	private SkinImage[] time = new SkinImage[0];
	private SkinImage[] bpm = new SkinImage[0];
	private SkinImage[] stop = new SkinImage[0];

	private Rectangle[] laneregion;
	private Rectangle[] lanegroupregion;

	private int judgeregion;
	/**
	 * STATE_FAILEDからプレイヤーを終了するまでのマージン(ms)
	 */
	private int close;

	/**
	 * STATE_FINISHEDからフェードアウトを開始するまでのマージン(ms)
	 */
	private int finishMargin = 0;

	private int loadstart;
	private int loadend;
	
	/**
	 * 各レーンの判定タイマーを発動するときの判定条件。(0:PG, 1:GR, 2:GD, 3:BD)
	 */
	private int judgetimer = 1;

	/**
	 * PMSのリズムに合わせたノートの拡大の最大拡大率(%) w h
	 */
	private int[] noteExpansionRate = {100,100};

	public SkinSlider laneCover;

	private SkinPractice practice;

	public final PomyuCharaProcessor pomyu = new PomyuCharaProcessor();
	
	public PlaySkin(SkinHeader header) {
		super(header);
	}
	
	public Rectangle[] getLaneGroupRegion() {
		return lanegroupregion;
	}

	public void setLaneGroupRegion(Rectangle[] r) {
		lanegroupregion = r;
	}

	public Rectangle[] getLaneRegion() {
		return laneregion;
	}

	public void setLaneRegion(Rectangle[] r) {
		laneregion = r;
	}

	public void setJudgeregion(int jr) {
		judgeregion = jr;
	}

	public int getJudgeregion() {
		return judgeregion;
	}

	public int getClose() {
		return close;
	}

	public void setClose(int close) {
		this.close = close;
	}

	public int getFinishMargin() {
		return finishMargin;
	}

	public void setFinishMargin(int finishMargin) {
		this.finishMargin = finishMargin;
	}

	public boolean isFlipSide() {
		return flipSide;
	}

	public void setFlipSide(boolean flipSide) {
		this.flipSide = flipSide;
	}

	public int getPlaystart() {
		return playstart;
	}

	public void setPlaystart(int playstart) {
		this.playstart = playstart;
	}

	public SkinImage[] getLine() {
		return line;
	}

	public SkinImage[] getBPMLine() {
		return bpm;
	}

	public SkinImage[] getStopLine() {
		return stop;
	}

	public void setLine(SkinImage[] line) {
		this.line = line;
	}

	public void setBPMLine(SkinImage[] bpm) {
		this.bpm = bpm;
	}

	public void setStopLine(SkinImage[] stop) {
		this.stop = stop;
	}

	public SkinImage[] getTimeLine() {
		return time;
	}
	
	public void setTimeLine(SkinImage[] time) {
		this.time = time;
	}

	public int getLoadstart() {
		return loadstart;
	}

	public void setLoadstart(int loadstart) {
		this.loadstart = loadstart;
	}

	public int getLoadend() {
		return loadend;
	}

	public void setLoadend(int loadend) {
		this.loadend = loadend;
	}
	
	public int getJudgetimer() {
		return judgetimer;
	}
	
	public void setJudgetimer(int judgetimer) {
		this.judgetimer = judgetimer;
	}

	public int[] getNoteExpansionRate() {
		return noteExpansionRate;
	}

	public void setNoteExpansionRate(int[] rate) {
		this.noteExpansionRate = rate;
	}

	public SkinPractice getPractice() {
		return practice;
	}

	public boolean hasPractice() {
		return practice != null;
	}

	public void setPractice(SkinPractice practice) {
		this.practice = practice;
	}

}

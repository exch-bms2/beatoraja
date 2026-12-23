package bms.player.beatoraja;

import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.SkinConfig.Offset;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.SkinOffset;
import bms.player.beatoraja.property.EventDefinitions.EventType;
import bms.player.beatoraja.score.ScoreDataProperty;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.utils.IntMap;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.Optional;

/**
 * プレイヤー内の各状態の抽象クラス
 *
 * @author exch
 */
public abstract class MainState {
	
	public final GameContext main;
	
	public final MainStateType type;

	/**
	 * スキン
	 */
	private Skin skin;

	private Stage stage;
	
	public final TimerManager timer;
	
	public final PlayerResource resource;

	private final ScoreDataProperty score = new ScoreDataProperty();

	public MainState(GameContext main, MainStateType type) {
		this(main, type, main.getTimer(), main.getPlayerResource());
	}

	/**
	 * タイマーと PlayerResource を指定して作る。スキンプレビューのデモ画面が、本体と共有しない
	 * タイマー(Timer=0 から開始)と PlayerResource を使うためのもの。
	 */
	protected MainState(GameContext main, MainStateType type, TimerManager timer, PlayerResource resource) {
		this.main = main;
		this.type = type;
		this.timer = timer;
		this.resource = resource;
	}

	public final Config getConfig() {
		return main.getConfig();
	}

	public final BMSPlayerInputProcessor getInputProcessor() {
		return main != null ? main.getInputProcessor() : null;
	}

	public final AudioDriver getAudioProcessor() {
		return main.getAudioProcessor();
	}

	public abstract void create();

	public void prepare() {

	}

	public void shutdown() {

	}

	public abstract void render();

	public void input() {

	}

	public void pause() {

	}

	public void resume() {

	}

	public void resize(int width, int height) {
		updateStageViewport(width, height);
	}

	public final void updateStageViewport(int width, int height) {
		if (stage == null || width <= 0 || height <= 0) return;
		var viewport = stage.getViewport();
		if (viewport.getScreenWidth() != width || viewport.getScreenHeight() != height)
			viewport.update(width, height, true);
	}

	public void dispose() {
		Optional.ofNullable(skin).ifPresent(skin -> skin.dispose());
		skin = null;
		Optional.ofNullable(stage).ifPresent(skin -> skin.dispose());
		stage = null;
	}

	/**
	 * 現在開いているパネル(LR2スキンの panel 番号)。0 は通常画面。パネルを持たない画面は常に0
	 */
	public int getPanelState() {
		return 0;
	}

	/**
	 * スキン上のどのクリック対象にも当たらなかったマウスクリック
	 */
	public void mousePressedOutside(int button, int x, int y) {
	}

	public void executeEvent(int id) {
		executeEvent(id, 0, 0);
	}

	public void executeEvent(int id, int arg) {
		executeEvent(id, arg, 0);
	}

	public void executeEvent(int id, int arg1, int arg2) {
		if (SkinPropertyMapper.isCustomEventId(id)) {
			skin.executeCustomEvent(this, id, arg1, arg2);
		}
	}

	public void executeEvent(EventType e) {
		executeEvent(e, 0, 0);
	}

	public void executeEvent(EventType e, int arg) {
		executeEvent(e, arg, 0);
	}

	public void executeEvent(EventType e, int arg1, int arg2) {
		e.event.exec(this, arg1, arg2);
	}
	
	public ScoreDataProperty getScoreDataProperty() {
		return score;
	}

	public final Skin getSkin() {
		return skin;
	}

	public final void setSkin(Skin skin) {
		if (this.skin != null) {
			this.skin.dispose();
		}
		this.skin = skin;
		applySkinOffsets(skin);
	}

	private void applySkinOffsets(Skin skin) {
		if (skin != null) {
			for (IntMap.Entry<Offset> e : skin.getOffset().entries()) {
				SkinOffset offset = resolveOffsetValue(e.key);
				if(offset == null || e.value == null) {
					continue;
				}
				offset.x = e.value.x;
				offset.y = e.value.y;
				offset.w = e.value.w;
				offset.h = e.value.h;
				offset.r = e.value.r;
				offset.a = e.value.a;
			}
		}
	}

	/** Prepare with the new skin visible to properties, but keep the old skin alive until success. */
	protected final boolean tryReplaceSkin(Skin candidate) {
		Skin previous = skin;
		var offsets = new IntMap<float[]>();
		try {
			for (var entry : previous.getOffset().entries()) snapshotOffset(offsets, entry.key);
			for (var entry : candidate.getOffset().entries()) snapshotOffset(offsets, entry.key);
			for (var entry : offsets.entries()) {
				if (!candidate.getOffset().containsKey(entry.key))
					restoreOffset(main.getOffset(entry.key), new float[6]);
			}
			skin = candidate;
			applySkinOffsets(candidate);
			candidate.prepare(this);
		} catch (RuntimeException | LinkageError failure) {
			skin = previous;
			for (var entry : offsets.entries()) restoreOffset(main.getOffset(entry.key), entry.value);
			disposePreviewSkin(candidate);
			java.util.logging.Logger.getGlobal().log(java.util.logging.Level.WARNING, "Practice skin preview preparation failed", failure);
			return false;
		}
		disposePreviewSkin(previous);
		return true;
	}

	private void snapshotOffset(IntMap<float[]> snapshot, int id) {
		var offset = main.getOffset(id);
		if (offset != null && !snapshot.containsKey(id))
			snapshot.put(id, new float[]{offset.x, offset.y, offset.w, offset.h, offset.r, offset.a});
	}

	private static void restoreOffset(SkinOffset offset, float[] values) {
		offset.x = values[0]; offset.y = values[1]; offset.w = values[2];
		offset.h = values[3]; offset.r = values[4]; offset.a = values[5];
	}

	private static void disposePreviewSkin(Skin skin) {
		try {
			skin.dispose();
		} catch (RuntimeException | LinkageError failure) {
			java.util.logging.Logger.getGlobal().log(java.util.logging.Level.WARNING, "Practice skin preview disposal failed", failure);
		}
	}

	public final void loadSkin(SkinType skinType) {
		setSkin(SkinLoader.load(this, skinType));
	}

	public int getJudgeCount(int judge, boolean fast) {
		ScoreData sd = getScoreDataProperty().getScoreData();
		return sd != null ? sd.getJudgeCount(judge, fast) : 0;
	}

	public final SkinOffset getOffsetValue(int id) {
		return resolveOffsetValue(id);
	}

	/** 全体に適用するオフセット。プレイ画面以外にはない */
	public SkinOffset getOffsetAll() {
		return null;
	}

	/** スキンの設定をどちらのプレイサイドから選ぶか。プレイ画面以外は区別しない */
	public PlaySide getSkinPlaySide() {
		return PlaySide.P1;
	}

	/** 保留中のスキン設定を、この画面の読み込みで試すか */
	public boolean appliesPendingSkinSettings() {
		return false;
	}

	/** Allows nested skin rendering to read offsets without modifying the active screen. */
	protected SkinOffset resolveOffsetValue(int id) {
		return main.getOffset(id);
	}

	public final Stage getStage() {
		return stage;
	}

	public final void setStage(Stage stage) {
		this.stage = stage;
	}

	public String getSound(SystemSoundManager.SoundType sound) {
		return main.getSoundManager().getSound(sound);
	}
	
	public void play(SystemSoundManager.SoundType sound) {
		play(sound, false);
	}
	
	public void play(SystemSoundManager.SoundType sound, boolean loop) {
		main.getSoundManager().play(sound, loop);
	}
	
	public void stop(SystemSoundManager.SoundType sound) {
		main.getSoundManager().stop(sound);
	}
}

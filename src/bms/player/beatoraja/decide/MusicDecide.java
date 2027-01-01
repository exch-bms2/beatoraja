package bms.player.beatoraja.decide;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import com.badlogic.gdx.graphics.Color;

import bms.player.beatoraja.*;
import bms.model.Mode;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.song.ResourceCheck;
import bms.player.beatoraja.song.ResourceCheckTask;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.input.keyboard.ControlKeys;

import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;

/**
 * 曲決定部分。
 * 
 * @author exch
 */
public class MusicDecide extends MainState {

	private boolean cancel;

	/** Charts already warned about in this session. */
	private final Set<String> missingResourceNotified = new HashSet<>();

	public MusicDecide(GameContext main) {
		super(main, MainStateType.DECIDE);
	}

	/** スキンプレビューのデモ画面用 */
	protected MusicDecide(GameContext main, TimerManager timer, PlayerResource resource) {
		super(main, MainStateType.DECIDE, timer, resource);
	}

	public void create() {
		cancel = false;
		
		loadSkin(SkinType.DECIDE);

		resource.setOrgGaugeOption(resource.getPlayerConfig().getGauge());
		noticeMissingResources();
		preparePlaySkin();
	}

	/** プレイ画面のスキンが使う画像などを、この画面の間に用意する。 / Prepares the files of the play skin during this screen. */
	private void preparePlaySkin() {
		if (resource.getBMSModel() == null) return;
		final PlayerConfig config = resource.getPlayerConfig();
		final SkinType type = playSkinType(resource.getBMSModel().getMode(), config.getKeyModeConvertSetting());
		if (type != null) SkinPreloader.prepareAfterFirstFrames(config.getSkinConfig(type, resource.getPlaySide()));
	}

	/**
	 * 現在の設定でプレイするときのスキンの種類。リプレイなどで変わることがあるが、先読みが無駄になるだけである。
	 * The play skin type under the current settings. A replay may use another one; then the preparation is only wasted.
	 */
	static SkinType playSkinType(Mode chart, KeyModeConvert.Setting setting) {
		final Mode target = setting.target(chart);
		return SkinType.getPlaySkinType(target != null ? target : chart,
				target != null && setting.convert() == KeyModeConvert.BATTLE);
	}

	/**
	 * Warns before play when a noticeable share of key sounds will not sound.
	 * Missing BGA only is left to skins (OPTION_RESOURCE_BGA_MISSING).
	 */
	private void noticeMissingResources() {
		final Config config = resource.getConfig();
		final SongData song = resource.getSongdata();
		if (!config.isMissingResourceNotice() || song == null || !song.hasMissingSound()
				|| !missingResourceNotified.add(song.getPath() + "|" + song.getSha256())) {
			return;
		}
		final ResourceCheck check = ResourceCheckTask.details(song, main.getSongDatabase());
		if (check == null) {
			return;
		}
		final int missingPermille = 1000 - check.getSoundRatePermille();
		if (missingPermille < config.getMissingResourceNoticeThreshold() * 10) {
			return;
		}
		final long files = check.getMissing().stream().filter(m -> m.type() == ResourceCheck.Type.WAV).count();
		main.getMessageRenderer().addMessage(String.format(Locale.ROOT,
				"キー音ファイルが %d 個不足しています (ノーツの %.1f%%)", files, missingPermille / 10.0), 5000,
				Color.ORANGE, 0);
	}

	public void prepare() {
		super.prepare();
		play(DECIDE);
	}

	public void render() {
		SkinPreloader.uploadStep();
		long nowtime = timer.getNowTime();
        if(nowtime >getSkin().getInput()){
        	timer.switchTimer(TIMER_STARTINPUT, true);
        }
		if (timer.isTimerOn(TIMER_FADEOUT)) {
			if (timer.getNowTime(TIMER_FADEOUT) > getSkin().getFadeout()) {
				main.changeState(cancel ? MainStateType.MUSICSELECT : MainStateType.PLAY);
			}
		} else {
			if (nowtime > getSkin().getScene()) {
				timer.setTimerOn(TIMER_FADEOUT);
			}
		}
	}

	public void input() {
		if (!timer.isTimerOn(TIMER_FADEOUT) && timer.isTimerOn(TIMER_STARTINPUT)) {
			BMSPlayerInputProcessor input = main.getInputProcessor();
			if (input.getKeyState(0) || input.getKeyState(2) || input.getKeyState(4) || input.getKeyState(6) || input.isControlKeyPressed(ControlKeys.ENTER)) {
				timer.setTimerOn(TIMER_FADEOUT);
			}
			if (input.isControlKeyPressed(ControlKeys.ESCAPE) || (input.startPressed() && input.isSelectPressed())) {
				cancel = true;
				timer.setTimerOn(TIMER_FADEOUT);
			}
		}
	}

	@Override
	public void dispose() {
		super.dispose();
	}
}

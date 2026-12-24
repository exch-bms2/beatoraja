package bms.player.beatoraja.skin;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

import com.badlogic.gdx.utils.ObjectMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.MusicSelectorTestSupport;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.lr2.LR2SkinCSVLoader;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;
import bms.player.beatoraja.util.Resolution;

/**
 * LR2スキンの選曲画面パネル(BUTTON 1 - 7)と、ボタンの panel 欄によるクリック判定を確認する。描画・音声デバイス不要。
 */
public final class SelectPanelTest {

	private static final int LEFT = 0;
	private static final int RIGHT = 1;

	public static void main(String[] args) throws Exception {
		var selector = selector();
		panelEvents(selector);
		clicksFollowPanelColumn(selector);
		slidersFollowPanel(selector);
		System.out.println("SelectPanelTest: OK");
	}

	private static void panelEvents(MusicSelector selector) {
		var timer = selector.timer;
		check(selector.getPanelState() == 0 && selector.getClickPanel() == 0, "starts closed");

		EventFactory.getEvent(5).exec(selector);
		check(selector.getClickPanel() == 5 && selector.getPanelState() == 5, "event 5 opens FX panel");
		check(timer.isTimerOn(TIMER_PANEL5_ON) && !timer.isTimerOn(TIMER_PANEL5_OFF), "panel 5 timers");
		eq(IntegerPropertyFactory.getImageIndexProperty(5).get(selector), 1, "button 5 image index open");
		eq(IntegerPropertyFactory.getImageIndexProperty(1).get(selector), 0, "button 1 image index closed");
		check(BooleanPropertyFactory.getBooleanProperty(25).get(selector), "option 25 while panel 5 open");
		check(!BooleanPropertyFactory.getBooleanProperty(21).get(selector), "option 21 off");
		check(BooleanPropertyFactory.getBooleanProperty(-25).get(selector) == false, "negated option 25");

		EventFactory.getEvent(7).exec(selector);
		check(selector.getClickPanel() == 7, "switch to panel 7");
		check(timer.isTimerOn(TIMER_PANEL7_ON) && timer.isTimerOn(TIMER_PANEL5_OFF) && !timer.isTimerOn(TIMER_PANEL5_ON),
				"switching closes panel 5 and opens panel 7 (timer 27)");

		EventFactory.getEvent(7).exec(selector);
		check(selector.getClickPanel() == 0 && selector.getPanelState() == 0, "same event toggles closed");
		check(timer.isTimerOn(TIMER_PANEL7_OFF) && !timer.isTimerOn(TIMER_PANEL7_ON), "panel 7 off timer");

		for (int panel = 4; panel <= 6; panel++) {
			EventFactory.getEvent(panel).exec(selector);
			check(BooleanPropertyFactory.getBooleanProperty(20 + panel).get(selector), "option " + (20 + panel));
		}
		selector.closePanel();
		check(selector.getClickPanel() == 0, "closePanel");
		selector.closePanel(); // 閉じているときは何もしない
	}

	private static void clicksFollowPanelColumn(MusicSelector selector) throws Exception {
		var config = selector.resource.getConfig().getAudioConfig();
		var header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		var skin = new Skin(header);

		// 通常画面のパネル5を開くボタン
		var openFx = button(5, 0, 0, 0, 50, 50);
		// パネル5内のEQボタン
		var eqButton = button(29, 5, 100, 0, 50, 50);
		// パネル5の背景(パネル表示タイマーで描画される、クリックイベントなし)
		var background = new Plain();
		background.setDestination(0, 100, 100, 300, 300, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, TIMER_PANEL5_ON, 0, 0, 0, 0);
		background.region.set(100, 100, 300, 300);
		background.draw = true;
		// 常に有効なボタン(panel=-1)
		var always = button(29, SkinObject.PANEL_ANY, 0, 400, 50, 50);
		set(skin, Skin.class, "objectarray", new SkinObject[] { openFx, eqButton, background, always });
		set(selector, MainState.class, "skin", skin);

		skin.mousePressed(selector, LEFT, 110, 10);
		check(!config.isEqualizerEnabled(), "panel-5 button ignored while no panel is open");
		skin.mousePressed(selector, LEFT, 10, 10);
		check(selector.getClickPanel() == 5, "panel-0 button opens panel 5");

		skin.mousePressed(selector, LEFT, 110, 10);
		check(config.isEqualizerEnabled(), "panel-5 button works while panel 5 is open");
		skin.mousePressed(selector, LEFT, 10, 10);
		check(selector.getClickPanel() == 0, "click outside the panel (on an inactive panel-0 button) closes it");

		EventFactory.getEvent(5).exec(selector);
		skin.mousePressed(selector, LEFT, 200, 200);
		check(selector.getClickPanel() == 5, "left click on the panel background keeps it open");
		skin.mousePressed(selector, LEFT, 10, 410);
		check(selector.getClickPanel() == 5 && !config.isEqualizerEnabled(), "panel=-1 button works in any panel");
		skin.mousePressed(selector, RIGHT, 200, 200);
		check(selector.getClickPanel() == 0, "right click outside controls closes the panel");

		// マウスオーバー画像も panel 欄に従う
		var onmouse = new Plain();
		onmouse.setPanel(4);
		check(!onmouse.isPanelActive(selector), "panel-4 onmouse hidden on the main screen");
		EventFactory.getEvent(4).exec(selector);
		check(onmouse.isPanelActive(selector), "panel-4 onmouse active in panel 4");
		selector.closePanel();
		check(new Plain().isPanelActive(selector), "objects default to any panel");
	}

	private static void slidersFollowPanel(MusicSelector selector) throws Exception {
		// LR2の #SRC_SLIDER には panel 欄がないので、パネル表示タイマーから推定する
		eq(LR2SkinCSVLoader.panelOfTimer(TIMER_PANEL1_ON), 1, "timer 21 -> panel 1");
		eq(LR2SkinCSVLoader.panelOfTimer(TIMER_PANEL5_ON), 5, "timer 25 -> panel 5");
		eq(LR2SkinCSVLoader.panelOfTimer(TIMER_PANEL7_ON), 7, "timer 27 -> panel 7");
		eq(LR2SkinCSVLoader.panelOfTimer(TIMER_PANEL5_OFF), SkinObject.PANEL_ANY, "panel-off timer -> any");
		eq(LR2SkinCSVLoader.panelOfTimer(0), SkinObject.PANEL_ANY, "no timer -> any");

		var config = selector.resource.getConfig().getAudioConfig();
		var header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		var skin = new Skin(header);
		// FX#0 p0 (SLIDER 20)、上向き、可動域100
		var slider = new SkinSlider(new com.badlogic.gdx.graphics.g2d.TextureRegion[] { new com.badlogic.gdx.graphics.g2d.TextureRegion() },
				0, 0, 0, 100, SLIDER_EFFECT0_PARAM0, true);
		slider.setPanel(LR2SkinCSVLoader.panelOfTimer(TIMER_PANEL5_ON));
		slider.region.set(500, 0, 10, 10);
		slider.draw = true;
		set(skin, Skin.class, "objectarray", new SkinObject[] { slider });
		set(selector, MainState.class, "skin", skin);
		config.setEffectParam(0, 0, 50);

		skin.mouseDragged(selector, LEFT, 505, 70);
		eq(config.getEffectParam(0, 0), 50, "panel-5 slider ignores drags while no panel is open");
		skin.mousePressed(selector, LEFT, 505, 70);
		eq(config.getEffectParam(0, 0), 50, "panel-5 slider ignores clicks while no panel is open");

		EventFactory.getEvent(5).exec(selector);
		skin.mouseDragged(selector, LEFT, 505, 70);
		eq(config.getEffectParam(0, 0), 70, "panel-5 slider follows drags while panel 5 is open");
		EventFactory.getEvent(1).exec(selector);
		skin.mouseDragged(selector, LEFT, 505, 30);
		eq(config.getEffectParam(0, 0), 70, "panel-5 slider ignores drags while another panel is open");
		selector.closePanel();

		slider.setPanel(SkinObject.PANEL_ANY);
		skin.mouseDragged(selector, LEFT, 505, 30);
		eq(config.getEffectParam(0, 0), 30, "sliders without a panel work anywhere");
	}

	// ---- helpers ----

	private static MusicSelector selector() throws Exception {
		var config = new Config();
		config.setAudioConfig(new AudioConfig());
		var resource = allocate(PlayerResource.class);
		set(resource, PlayerResource.class, "config", config);
		var main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		set(main, MainController.class, "resource", resource);
		set(main, MainController.class, "timer", new TimerManager());
		var sound = allocate(SystemSoundManager.class);
		set(sound, SystemSoundManager.class, "soundmap", new ObjectMap<>());
		set(main, MainController.class, "sound", sound);
		var selector = allocate(MusicSelector.class);
		set(selector, MainState.class, "main", main);
		set(selector, MainState.class, "resource", resource);
		set(selector, MainState.class, "timer", main.getTimer());
		MusicSelectorTestSupport.createParts(selector);
		return selector;
	}

	private static Plain button(int event, int panel, int x, int y, int w, int h) {
		var b = new Plain();
		b.setClickevent(event);
		b.setPanel(panel);
		b.region.set(x, y, w, h);
		b.draw = true;
		return b;
	}

	private static final class Plain extends SkinObject {
		@Override
		public void draw(SkinObjectRenderer sprite) {
		}

		@Override
		public void dispose() {
		}
	}

	private static void eq(int actual, int expected, String label) {
		check(actual == expected, label + ": " + actual + " != " + expected);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

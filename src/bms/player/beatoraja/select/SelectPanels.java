package bms.player.beatoraja.select;

import static bms.player.beatoraja.SystemSoundManager.SoundType.OPTION_CLOSE;
import static bms.player.beatoraja.SystemSoundManager.SoundType.OPTION_OPEN;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.function.Consumer;

import bms.player.beatoraja.SystemSoundManager.SoundType;
import bms.player.beatoraja.TimerManager;

/**
 * 選曲画面のオプションパネル。開いているパネルは一つだけで、開閉に合わせてパネルのタイマーを動かす
 */
final class SelectPanels {

	/** LR2スキンのパネル数(1 - 7) */
	private static final int COUNT = 7;

	private final TimerManager timer;
	private final Consumer<SoundType> sound;

	/** 開いているパネル。0 なら開いていない */
	private int state;
	/** クリック操作で開いたパネル。0 なら開いていない */
	private int clicked;

	SelectPanels(TimerManager timer, Consumer<SoundType> sound) {
		this.timer = timer;
		this.sound = sound;
	}

	int getState() {
		return state;
	}

	int getClicked() {
		return clicked;
	}

	/** クリック操作で開く。別のパネルが開いていれば切り替える */
	void open(int panel) {
		if (panel < 1 || panel > COUNT || clicked == panel) {
			return;
		}
		clicked = panel;
		setState(panel);
		sound.accept(OPTION_OPEN);
	}

	/** クリック操作で開いたパネルを閉じる */
	void close() {
		if (clicked == 0) {
			return;
		}
		clicked = 0;
		setState(0);
		sound.accept(OPTION_CLOSE);
	}

	/** クリック操作で開いたパネルを、キー操作で開いたものとして扱う。音は鳴らさない */
	void releaseClicked() {
		clicked = 0;
	}

	void setState(int panel) {
		if (state != panel) {
			if (state != 0) {
				timer.setTimerOn(TIMER_PANEL1_OFF + state - 1);
				timer.setTimerOff(TIMER_PANEL1_ON + state - 1);
			}
			if (panel != 0) {
				timer.setTimerOn(TIMER_PANEL1_ON + panel - 1);
				timer.setTimerOff(TIMER_PANEL1_OFF + panel - 1);
			}
		}
		state = panel;
	}
}

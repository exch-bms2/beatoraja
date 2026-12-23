package bms.player.beatoraja;

import com.badlogic.gdx.graphics.Color;

/** 画面の上に重ねて出すメッセージの受け付け。描画は本体が行う */
public interface MessageBoard {
	/** {@link Notice#stop} まで出し続ける */
	Notice addMessage(String text, Color color, int type);

	/**
	 * @param time 表示する時間(ms)
	 * @param type 0:全ての画面で表示 1:選曲画面だけで表示
	 */
	Notice addMessage(String text, int time, Color color, int type);

	/** 表示中のメッセージ */
	interface Notice {
		void stop();
	}
}

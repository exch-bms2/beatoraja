package bms.player.beatoraja.play;

import static bms.player.beatoraja.skin.SkinProperty.TIMER_GAUGE_MAX_2P;

import com.badlogic.gdx.utils.FloatArray;

import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;

/**
 * BATTLE の 2P のゲージと、0.5秒ごとのその記録
 *
 * The 2P gauge of a BATTLE and its log, taken every half second.
 *
 * @param log  ゲージの種類ごとの記録 / one log for each gauge type
 * @param type 開始時のゲージの種類 / gauge type at the start
 */
record BattleGauge(AbstractGrooveGauge gauge, FloatArray[] log, int type) {

	/**
	 * 記録とタイマーを更新する。 / Updates the log and the timer.
	 *
	 * @param ptime プレイの時刻(ms) / play time in ms
	 * @return 2P が閉店しているか / whether 2P has failed
	 */
	boolean update(long ptime, TimerManager timer) {
		for (int i = 0; i < log.length; i++) {
			if (log[i].size <= ptime / 500) {
				log[i].add(gauge.getValue(i));
			}
		}
		timer.switchTimer(TIMER_GAUGE_MAX_2P, gauge.getGauge().isMax());
		return gauge.isFailed();
	}

	/** 閉店した後の 0.5秒を 0 として記録する。 / Logs half a second after the failure as 0. */
	void logClosed() {
		for (FloatArray values : log) {
			values.add(0f);
		}
	}
}

package bms.player.beatoraja.preview;

import static bms.player.beatoraja.skin.SkinProperty.*;

import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.skin.Skin;

/**
 * デモ画面の台本。本物の画面と同じ順にタイマーを進め、フェードアウトが終わったら Timer=0 からやり直す。
 *
 * <ol>
 * <li>スキンの入力受付開始時間を過ぎたら STARTINPUT</li>
 * <li>シーン時間を過ぎたら FADEOUT。リザルトのようにキー入力で閉じる画面は、
 * 入力受付開始から決まった時間が経ったところでキーが押されたことにする</li>
 * <li>FADEOUT からスキンのフェードアウト時間を過ぎたら Timer=0 へ</li>
 * </ol>
 */
final class DemoScript {

	private DemoScript() {
	}

	/**
	 * 1フレーム分進める
	 *
	 * @param holdAfterInput キー入力で閉じる画面で、入力受付開始からキーを押したことにするまでの時間(ms)。
	 *                       0 ならシーン時間で閉じる
	 */
	static void advance(TimerManager timer, Skin skin, PreviewContext context, long holdAfterInput) {
		final long now = timer.getNowTime();
		if (now > skin.getInput()) {
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		if (timer.isTimerOn(TIMER_FADEOUT)) {
			if (timer.getNowTime(TIMER_FADEOUT) > skin.getFadeout()) {
				context.restart();
			}
		} else if (now > closeTime(skin, holdAfterInput)) {
			timer.setTimerOn(TIMER_FADEOUT);
		}
	}

	/** リザルトで、入力受付開始からキーを押したことにするまで(ms) */
	static final long RESULT_PRESS = 1500;
	/** リザルトで、スコア更新の表示からさらにキーを押して閉じるまで(ms) */
	static final long RESULT_HOLD = 4000;

	/**
	 * リザルト画面の1フレーム。グラフ表示を始め、スコア更新(TIMER_RESULT_UPDATESCORE)を出してから閉じる。
	 *
	 * @param updateOnInput スコア更新の表示を、キー入力(入力受付開始 + {@link #RESULT_PRESS})まで待つか。
	 *                      リザルトスキンの rank time が 0 でないとき、本物の画面はキー入力を待つ
	 */
	static void advanceResult(TimerManager timer, Skin skin, PreviewContext context, boolean updateOnInput) {
		timer.switchTimer(TIMER_RESULTGRAPH_BEGIN, true);
		timer.switchTimer(TIMER_RESULTGRAPH_END, true);
		if (!updateOnInput || timer.getNowTime() > skin.getInput() + RESULT_PRESS) {
			timer.switchTimer(TIMER_RESULT_UPDATESCORE, true);
		}
		advance(timer, skin, context, (updateOnInput ? RESULT_PRESS : 0) + RESULT_HOLD);
	}

	/** FADEOUT を始める時刻(Timer の ms) */
	static long closeTime(Skin skin, long holdAfterInput) {
		return holdAfterInput > 0 ? Math.min(skin.getScene(), skin.getInput() + holdAfterInput) : skin.getScene();
	}
}

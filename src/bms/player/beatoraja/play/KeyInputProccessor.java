package bms.player.beatoraja.play;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import bms.model.BMSModel;
import bms.model.TimeLine;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.KeyInputLog;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.SecondaryJudgingGroup;
import bms.player.beatoraja.skin.SkinPropertyMapper;

/**
 * キー入力処理用スレッド
 *
 * @author exch
 */
final class KeyInputProccessor {

	private final BMSPlayer player;

	private JudgeThread judge;
	private SecondaryJudgingGroup secondaryJudging;

	private long prevtime = -1;
	private final int[] scratch;
	private final int[] scratchKey;

	private final LaneProperty laneProperty;

	//キービーム判定同期用
	private boolean isJudgeStarted = false;

	//キービーム停止用
	private boolean keyBeamStop = false;

	public KeyInputProccessor(BMSPlayer player, LaneProperty laneProperty) {
		this.player = player;
		this.laneProperty = laneProperty;
		this.scratch = new int[laneProperty.getScratchKeyAssign().length];
		this.scratchKey = new int[laneProperty.getScratchKeyAssign().length];
	}

	public void startJudge(BMSModel model, KeyInputLog[] keylog, long milliMarginTime) {
		startJudge(model, keylog, milliMarginTime, null);
	}

	void setSecondaryJudging(SecondaryJudgingGroup secondaryJudging) {
		this.secondaryJudging = secondaryJudging;
	}

	public void startJudge(BMSModel model, KeyInputLog[] keylog, long milliMarginTime, int[] keyboardKeys) {
        startJudge(model, keylog, milliMarginTime, keyboardKeys, null);
    }

    public void startJudge(BMSModel model, KeyInputLog[] keylog, long milliMarginTime,
            int[] keyboardKeys, int[] controllerKeys) {
        startJudge(model, keylog, milliMarginTime, keyboardKeys, controllerKeys, null);
    }

    public void startJudge(BMSModel model, KeyInputLog[] keylog, long milliMarginTime,
            int[] keyboardKeys, int[] controllerKeys, int[] mouseScratchKeys) {
		player.main.getInputProcessor().beginInputJudge(keyboardKeys, controllerKeys, mouseScratchKeys, keylog != null);
		judge = new JudgeThread(model.getAllTimeLines(), keylog, milliMarginTime);
		judge.start();
		isJudgeStarted = true;
	}

	public void input() {
		final GameContext main = player.main;
		final long now = player.timer.getNowTime();
		final BMSPlayerInputProcessor input = main.getInputProcessor();
		final long[] auto_presstime = player.getJudgeManager().getAutoPresstime();
		// オートプレイでは入力を無効にしているので、自動で押したキーだけを見る
		final boolean autoplay = player.resource.getPlayMode().mode == BMSPlayerMode.Mode.AUTOPLAY;

		final int[] laneoffset = laneProperty.getLaneSkinOffset();
		for (int lane = 0; lane < laneoffset.length; lane++) {
			// キービームフラグON/OFF
			final int offset = laneoffset[lane];
			boolean pressed = false;
			boolean scratch = false;
			if(!keyBeamStop) {
				for (int key : laneProperty.getLaneKeyAssign()[lane]) {
					if ((!autoplay && input.getKeyState(key)) || auto_presstime[key] != Long.MIN_VALUE) {
						pressed = true;
						if(laneProperty.getLaneScratchAssign()[lane] != -1
								&& scratchKey[laneProperty.getLaneScratchAssign()[lane]] != key) {
							scratch = true;
							scratchKey[laneProperty.getLaneScratchAssign()[lane]] = key;
						}
					}
				}
			}
			final int timerOn = SkinPropertyMapper.keyOnTimerId(laneProperty.getLanePlayer()[lane], offset);
			final int timerOff = SkinPropertyMapper.keyOffTimerId(laneProperty.getLanePlayer()[lane], offset);
			if (pressed) {
				if(!isJudgeStarted || player.resource.getPlayMode().mode == BMSPlayerMode.Mode.AUTOPLAY) {
					if (!player.timer.isTimerOn(timerOn) || scratch) {
						player.timer.setTimerOn(timerOn);
						player.timer.setTimerOff(timerOff);
					}
				}
			} else {
				if (player.timer.isTimerOn(timerOn)) {
					player.timer.setTimerOn(timerOff);
					player.timer.setTimerOff(timerOn);
				}
			}
		}

		if(prevtime >= 0) {
			final long deltatime = now - prevtime;
			for (int s = 0; s < scratch.length; s++) {
				scratch[s] += s % 2 == 0 ? 2160 - deltatime : deltatime;
				final int key0 = laneProperty.getScratchKeyAssign()[s][1];
				final int key1 = laneProperty.getScratchKeyAssign()[s][0];
				if ((!autoplay && input.getKeyState(key0)) || auto_presstime[key0] != Long.MIN_VALUE) {
					scratch[s] += deltatime * 2;
				} else if ((!autoplay && input.getKeyState(key1)) || auto_presstime[key1] != Long.MIN_VALUE) {
					scratch[s] += 2160 - deltatime * 2;
				}
				scratch[s] %= 2160;
				
				player.getOffsetValue(OFFSET_SCRATCHANGLE_1P + s).r = scratch[s] / 6;
			}
		}
		prevtime = now;
	}

	// キービームフラグON 判定同期用
	public void inputKeyOn(int lane) {
		final int offset = laneProperty.getLaneSkinOffset()[lane];
		if(!keyBeamStop) {
			final int timerOn = SkinPropertyMapper.keyOnTimerId(laneProperty.getLanePlayer()[lane], offset);
			final int timerOff = SkinPropertyMapper.keyOffTimerId(laneProperty.getLanePlayer()[lane], offset);
			if (!player.timer.isTimerOn(timerOn) || laneProperty.getLaneScratchAssign()[lane] != -1) {
				player.timer.setTimerOn(timerOn);
				player.timer.setTimerOff(timerOff);
			}
		}
	}

	public List<SecondaryJudgingGroup.Result> stopJudge(boolean primaryFinished) {
		if (judge != null) {
			keyBeamStop = true;
			isJudgeStarted = false;
			judge.stop = true;
			judge.interrupt();
			if (!joinJudge(judge, STOP_TIMEOUT_MS)) {
				// 音声デバイスの停止などで戻らなくても、ゲームは落とさずスコアの保存へ進む。 / Keep the game and the score even if the thread is stuck.
				Logger.getGlobal().severe("判定スレッドが停止しませんでした");
			}
			player.main.getInputProcessor().endInputJudge();
			judge = null;
			var secondary = secondaryJudging;
			secondaryJudging = null;
			return secondary != null ? secondary.finish(primaryFinished) : List.of();
		}
		secondaryJudging = null;
		return List.of();
	}

	private static final long STOP_TIMEOUT_MS = 5000;

	/** 割り込まれても時間いっぱいまで待つ / Waits out the timeout even when this thread is interrupted */
	static boolean joinJudge(Thread thread, long timeoutMs) {
		final long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
		boolean interrupted = false;
		for (long rest = timeoutMs; rest > 0 && thread.isAlive(); rest = (deadline - System.nanoTime()) / 1_000_000L) {
			try {
				thread.join(rest);
			} catch (InterruptedException e) {
				interrupted = true;
			}
		}
		if (interrupted) Thread.currentThread().interrupt();
		return !thread.isAlive();
	}

	public void setKeyBeamStop(boolean inputStop) {
		this.keyBeamStop = inputStop;
	}

	/**
	 * プレイログからのキー自動入力、判定処理用スレッド
	 */
	class JudgeThread extends Thread {

		// TODO 判定処理スレッドはJudgeManagerに渡した方がいいかも

		private final TimeLine[] timelines;
		private volatile boolean stop = false;
		/**
		 * 自動入力するキー入力ログ
		 */
		private final KeyInputLog[] keylog;
		private final long microMarginTime;

		public JudgeThread(TimeLine[] timelines, KeyInputLog[] keylog, long milliMarginTime) {
			this.timelines = timelines;
			this.keylog = keylog;
			this.microMarginTime = milliMarginTime * 1000;
		}

		@Override
		public void run() {
			int index = 0;

			long frametime = 1;
			final BMSPlayerInputProcessor input = player.main.getInputProcessor();
			final AbstractJudgeManager judge = player.getJudgeManager();
			final long lasttime = timelines[timelines.length - 1].getMicroTime() + BMSPlayer.TIME_MARGIN * 1000;

			long prevtime = -1;
			boolean judgeFailed = false;
			while (!stop) {
//				final long time = player.main.getNowTime(TIMER_PLAY);
				final long mtime = player.timer.getNowMicroTime(TIMER_PLAY);
				if (mtime != prevtime) {
					// リプレイデータ再生
					if (keylog != null) {
						while (index < keylog.length && keylog[index].getTime() + microMarginTime <= mtime) {
							final KeyInputLog key = keylog[index];
							// if(input.getKeystate()[key.keycode] ==
							// key.pressed) {
							// System.out.println("押し離しが行われていません : key - " +
							// key.keycode + " pressed - " + key.pressed +
							// " time - " + key.time);
							// }
							input.setKeyState(key.getKeycode(), key.isPressed(), key.getTime() + microMarginTime);
							index++;
						}
					}

					try {
						judge.update(mtime, secondaryJudging);
					} catch (RuntimeException e) {
						// ここで抜けると、曲の残りが判定されないまま続く。 / Leaving here would let the song run on with nothing judged.
						if (!judgeFailed) {
							judgeFailed = true;
							Logger.getGlobal().log(Level.SEVERE, "判定処理中の例外", e);
							player.judgingFailed();
						}
					}

					if (prevtime != -1) {
						final long nowtime = mtime - prevtime;
						frametime = nowtime < frametime ? frametime : nowtime;
					}

					prevtime = mtime;
				} else {
					try {
						sleep(0, 500000);
					} catch (InterruptedException e) {
					}
				}

				if (mtime >= lasttime) {
					break;
				}
			}

			if (keylog != null) {
				input.resetAllKeyState();
			}

			Logger.getGlobal().info("入力パフォーマンス(max ms) : " + frametime);
		}
	}
}

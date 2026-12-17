package bms.player.beatoraja.play;

import static bms.player.beatoraja.skin.SkinProperty.TIMER_PLAY;

import com.badlogic.gdx.utils.Array;

import bms.model.BMSModel;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.audio.AudioBus;
import bms.player.beatoraja.audio.AudioDriver;

import java.util.List;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * キー音処理用クラス
 * 
 * @author exch
 */
public class KeySoundProcessor {

	private final BMSPlayer player;
	
	private final AudioDriver audio;
	/**
	 * BGレーン再生用スレッド
	 */
	private AutoplayThread autoThread;
	
	public KeySoundProcessor(BMSPlayer player) {
		this.player = player;
		audio = player.main.getAudioProcessor();
	}

	public void startBGPlay(BMSModel model, long starttime) {
		autoThread = new AutoplayThread(model, starttime);
		autoThread.start();
	}
	
	public void stopBGPlay() {
		if (autoThread != null) {
			autoThread.stop = true;
		}
	}
	
	/** 次の音までの待ちの上限(μs)。再生速度の変更や停止にこの間隔で追従する / Longest single wait; speed changes and stops are noticed this often */
	static final long MAX_WAIT_MICROS = 10_000;

	/**
	 * いまの譜面上の時刻(μs)。プレイタイマーは描画のたびにしか進まないので、前の描画からの経過を時計で足す。
	 * 再生速度が 100% でないときは、前の描画からの経過にだけ速度を掛ける(それまでの分はプレイタイマーに反映済み)。
	 * The chart time now: the play timer only moves once per frame, so the time since that frame is added from the clock,
	 * scaled by the play speed (earlier frames already carry the speed in the play timer).
	 *
	 * @param clockMicro 時計から読んだ今の時刻 / now, read from the clock
	 * @param frameMicro 前の描画の時刻 / time of the last frame
	 * @param playStartMicro プレイタイマーの開始時刻 / start of the play timer
	 * @param speed 再生速度(%) / play speed in percent
	 */
	static long chartTime(long clockMicro, long frameMicro, long playStartMicro, int speed) {
		return (clockMicro - playStartMicro) + (clockMicro - frameMicro) * (speed - 100) / 100;
	}

	/** 譜面上の時間を、再生速度での実時間(μs)に直す / Converts a chart-time span to real time at the play speed */
	static long realMicros(long chartMicros, int speed) {
		return chartMicros * 100 / Math.max(1, speed);
	}

	/**
	 * BGレーン再生用スレッド
	 *
	 * @author exch
	 */
	class AutoplayThread extends Thread {

		private volatile boolean stop = false;

		private final long starttime;
		final TimeLine[] timelines;

		public AutoplayThread(BMSModel model, long starttime) {
			super("BG lane");
			setDaemon(true);
			this.starttime = starttime;
			timelines = Stream.of(model.getAllTimeLines()).filter(tl -> tl.getBackGroundNotes().length > 0).toArray(TimeLine[]::new);
		}

		@Override
		public void run() {
			final Config config = player.resource.getConfig();
			final TimerManager timer = player.timer;
			int p = 0;
			while (p < timelines.length && timelines[p].getMicroTime() < starttime) {
				p++;
			}

			// 最後の音を鳴らしたら終わる。 / Ends once the last sound has played.
			while (!stop && p < timelines.length) {
				final long playStart = timer.getMicroTimer(TIMER_PLAY);
				if (playStart == Long.MIN_VALUE) {
					LockSupport.parkNanos(MAX_WAIT_MICROS * 1000);
					continue;
				}
				final int speed = Math.max(1, player.getPlaySpeed());
				final long time = chartTime(timer.getClockMicroTime(), timer.getNowMicroTime(), playStart, speed);
				// BGレーン再生
				while (p < timelines.length && timelines[p].getMicroTime() <= time) {
					for (Note n : timelines[p].getBackGroundNotes()) {
						audio.play(n, config.getAudioConfig().getBgvolume(), 0, AudioBus.BG);
					}
					p++;
				}
				if (p < timelines.length) {
					final long wait = Math.min(realMicros(timelines[p].getMicroTime() - time, speed), MAX_WAIT_MICROS);
					LockSupport.parkNanos(Math.max(wait, 1) * 1000);
				}
			}
		}
	}
}

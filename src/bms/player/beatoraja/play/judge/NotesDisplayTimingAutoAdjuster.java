package bms.player.beatoraja.play.judge;

import java.util.Arrays;

import bms.player.beatoraja.PlayerConfig;

/**
 * ノーツ表示タイミングの自動調整。打鍵のずれの逆向きにノーツ表示タイミングを動かす。
 *
 * <ul>
 * <li>速い・標準・ゆっくりは、ずれの 1/N を毎ノーツ足し込み、1ms たまるごとにすぐ反映する(N = 10 / 30 / 100)。
 * 小さなずれも少しずつ直る。</li>
 * <li>曲の終わりにまとめては、1 曲分のずれの中央値で、曲の終わりに 1 度だけ動かす。</li>
 * <li>1 回に動かす量に上限があり、値は {@link PlayerConfig#JUDGETIMING_MIN} から {@link PlayerConfig#JUDGETIMING_MAX} に収める。</li>
 * </ul>
 *
 * Moves the notes display timing against the player's timing. Fast, standard and slow add 1/N of each deviation and
 * apply every whole millisecond at once (N = 10 / 30 / 100), so small deviations are corrected too. Once per song
 * moves by the median of the song at its end. Each move is limited, and the value stays in the allowed range.
 */
final class NotesDisplayTimingAutoAdjuster {

	/** 数えるずれの上限(μs)。これを超える打鍵は外れ値として数えない / Larger deviations are outliers */
	static final long MAX_DEVIATION_MICROS = 150_000;
	/** 速い・標準・ゆっくりで 1 回に動かす上限(ms) / Largest single move while playing */
	static final int MAX_STEP = 5;
	/** 曲の終わりにまとめてで 1 回に動かす上限(ms) / Largest move at the end of a song */
	static final int MAX_SONG_STEP = 10;
	/** 曲の終わりにまとめてで、動かすのに要る打鍵数 / Hits a song needs before it moves the timing */
	static final int MIN_SONG_SAMPLES = 20;

	private final PlayerConfig config;
	private final int speed;
	/** まだ反映していない補正(ms) / Correction not applied yet */
	private double pending;
	private long[] samples = new long[256];
	private int sampleCount;

	NotesDisplayTimingAutoAdjuster(PlayerConfig config) {
		this.config = config;
		this.speed = config.getNotesDisplayTimingAutoAdjustSpeed();
	}

	/** 速さに対応するノーツ数 / The number of notes a speed follows */
	static int notesFor(int speed) {
		return switch (speed) {
		case PlayerConfig.AUTOADJUST_FAST -> 10;
		case PlayerConfig.AUTOADJUST_SLOW -> 100;
		default -> 30;
		};
	}

	/**
	 * 押したときの判定を 1 つ数える。
	 *
	 * @param judge 判定(0 = PG から)。GD より下は数えない
	 * @param deviationMicros 判定のずれ(μs)。正は早い / positive is early
	 */
	void add(int judge, long deviationMicros) {
		if (judge > 2 || Math.abs(deviationMicros) > MAX_DEVIATION_MICROS) {
			return;
		}
		if (speed == PlayerConfig.AUTOADJUST_SONG) {
			if (sampleCount == samples.length) {
				samples = Arrays.copyOf(samples, samples.length * 2);
			}
			samples[sampleCount++] = deviationMicros;
			return;
		}
		pending = Math.max(-MAX_STEP, Math.min(MAX_STEP, pending - deviationMicros / 1000.0 / notesFor(speed)));
		final int step = (int) pending;
		if (step != 0) {
			pending -= step;
			move(step);
		}
	}

	/** 曲が終わったときに呼ぶ。曲の終わりにまとめてなら、ここで動かす / Call when the song ends */
	void finish() {
		if (speed != PlayerConfig.AUTOADJUST_SONG || sampleCount < MIN_SONG_SAMPLES) {
			sampleCount = 0;
			return;
		}
		final long[] sorted = Arrays.copyOf(samples, sampleCount);
		Arrays.sort(sorted);
		final long median = sampleCount % 2 == 1 ? sorted[sampleCount / 2]
				: (sorted[sampleCount / 2 - 1] + sorted[sampleCount / 2]) / 2;
		sampleCount = 0;
		move((int) Math.max(-MAX_SONG_STEP, Math.min(MAX_SONG_STEP, Math.round(-median / 1000.0))));
	}

	private void move(int step) {
		config.setJudgetiming(Math.max(PlayerConfig.JUDGETIMING_MIN,
				Math.min(PlayerConfig.JUDGETIMING_MAX, config.getJudgetiming() + step)));
	}
}

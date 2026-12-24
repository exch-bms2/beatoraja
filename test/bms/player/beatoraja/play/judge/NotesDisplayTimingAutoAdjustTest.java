package bms.player.beatoraja.play.judge;

import java.nio.file.Path;

import bms.model.BMSModel;
import bms.model.ChartInformation;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.NormalNote;
import bms.model.TimeLine;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/**
 * ノーツ表示タイミング自動調整の速さ(速い・標準・ゆっくり・曲の終わりにまとめて)を確かめる。
 *
 * The notes display timing auto adjust follows the chosen speed, counts only presses, corrects small deviations,
 * limits each move and stays in range.
 */
public final class NotesDisplayTimingAutoAdjustTest {

	private NotesDisplayTimingAutoAdjustTest() {
	}

	public static void main(String[] args) throws Exception {
		speedsFollowTheirNoteCounts();
		smallDeviationsAreCorrected();
		limitsAndRange();
		oncePerSong();
		settingAndButtons();
		judgeCountsOnlyPresses();
		System.out.println("NotesDisplayTimingAutoAdjustTest passed");
	}

	/** いつも 10ms 早いと、N ノーツで 10ms 遅らせる / Always 10 ms early: N notes move the timing by 10 ms */
	private static void speedsFollowTheirNoteCounts() {
		int[][] cases = { { PlayerConfig.AUTOADJUST_FAST, 10 }, { PlayerConfig.AUTOADJUST_STANDARD, 30 },
				{ PlayerConfig.AUTOADJUST_SLOW, 100 } };
		for (int[] c : cases) {
			var config = config(c[0]);
			var adjuster = new NotesDisplayTimingAutoAdjuster(config);
			for (int i = 0; i < c[1] / 2; i++) adjuster.add(0, 10_000);
			int half = config.getJudgetiming();
			for (int i = c[1] / 2; i < c[1]; i++) adjuster.add(0, 10_000);
			check(half >= -6 && half <= -4, "Half of " + c[1] + " notes moves about half way: " + half);
			check(config.getJudgetiming() >= -10 && config.getJudgetiming() <= -9,
					c[1] + " notes 10 ms early move the timing by 10 ms: " + config.getJudgetiming());
		}
	}

	/** 以前は 15ms 未満のずれを切り捨てていた / Deviations under 15 ms were dropped before */
	private static void smallDeviationsAreCorrected() {
		var config = config(PlayerConfig.AUTOADJUST_STANDARD);
		var adjuster = new NotesDisplayTimingAutoAdjuster(config);
		for (int i = 0; i < 300; i++) adjuster.add(1, -3_000);
		check(config.getJudgetiming() >= 29 && config.getJudgetiming() <= 30, "3 ms late is corrected too: " + config.getJudgetiming());
	}

	private static void limitsAndRange() {
		var config = config(PlayerConfig.AUTOADJUST_FAST);
		var adjuster = new NotesDisplayTimingAutoAdjuster(config);
		adjuster.add(2, 150_000);
		check(config.getJudgetiming() == -NotesDisplayTimingAutoAdjuster.MAX_STEP,
				"One far hit moves at most " + NotesDisplayTimingAutoAdjuster.MAX_STEP + " ms: " + config.getJudgetiming());
		adjuster.add(2, 151_000);
		adjuster.add(3, 50_000);
		check(config.getJudgetiming() == -NotesDisplayTimingAutoAdjuster.MAX_STEP, "Outliers and BAD are not counted");

		config.setJudgetiming(PlayerConfig.JUDGETIMING_MAX - 1);
		adjuster = new NotesDisplayTimingAutoAdjuster(config);
		for (int i = 0; i < 50; i++) adjuster.add(0, -100_000);
		check(config.getJudgetiming() == PlayerConfig.JUDGETIMING_MAX, "Stays in range while playing: " + config.getJudgetiming());
	}

	private static void oncePerSong() {
		var config = config(PlayerConfig.AUTOADJUST_SONG);
		var adjuster = new NotesDisplayTimingAutoAdjuster(config);
		for (int i = 0; i < 24; i++) adjuster.add(0, 8_000);
		adjuster.add(0, -140_000); // 中央値は外れ値に引きずられない / the median ignores one far hit
		check(config.getJudgetiming() == 0, "Nothing moves during the song");
		adjuster.finish();
		check(config.getJudgetiming() == -8, "The song's median moves the timing at its end: " + config.getJudgetiming());
		adjuster.finish();
		check(config.getJudgetiming() == -8, "A second end does not move it again");

		for (int i = 0; i < NotesDisplayTimingAutoAdjuster.MIN_SONG_SAMPLES - 1; i++) adjuster.add(0, 8_000);
		adjuster.finish();
		check(config.getJudgetiming() == -8, "Too few hits leave the timing alone");

		for (int i = 0; i < 30; i++) adjuster.add(0, 40_000);
		adjuster.finish();
		check(config.getJudgetiming() == -8 - NotesDisplayTimingAutoAdjuster.MAX_SONG_STEP,
				"A song moves at most " + NotesDisplayTimingAutoAdjuster.MAX_SONG_STEP + " ms: " + config.getJudgetiming());
	}

	private static void settingAndButtons() throws Exception {
		var config = new PlayerConfig();
		check(config.getNotesDisplayTimingAutoAdjustMode() == 0
				&& config.getNotesDisplayTimingAutoAdjustSpeed() == PlayerConfig.AUTOADJUST_STANDARD, "Off by default, standard speed");
		config.setNotesDisplayTimingAutoAdjust(true);
		check(config.getNotesDisplayTimingAutoAdjustMode() == 2, "An earlier ON reads as standard");
		config.setNotesDisplayTimingAutoAdjustSpeed(9);
		check(config.getNotesDisplayTimingAutoAdjustSpeed() == PlayerConfig.AUTOADJUST_SONG, "The speed stays in range");

		var fixture = new KeyboardJudgeCompatibilityTest.Fixture(chart(new long[] { 1_000_000 }), true);
		var player = fixture.player;
		var pc = fixture.playerConfig;
		pc.setNotesDisplayTimingAutoAdjustMode(0);
		pc.setNotesDisplayTimingAutoAdjustSpeed(PlayerConfig.AUTOADJUST_SLOW);
		var onOff = IntegerPropertyFactory.getImageIndexProperty(75);
		for (int expected : new int[] { 1, 0, 1 }) {
			EventFactory.getEvent(75).exec(player, 0);
			check(onOff.get(player) == expected && pc.isNotesDisplayTimingAutoAdjust() == (expected == 1),
					"Button 75 switches on and off: " + onOff.get(player));
			check(pc.getNotesDisplayTimingAutoAdjustSpeed() == PlayerConfig.AUTOADJUST_SLOW, "Button 75 keeps the speed");
		}
		check(IntegerPropertyFactory.getImageIndexProperty(346) == null, "The speed is not a skin value");
	}

	/** 判定から数えるのは押したときだけ。離したとき・オートプレイは数えない / Only presses count */
	private static void judgeCountsOnlyPresses() throws Exception {
		long[] times = new long[30];
		for (int i = 0; i < times.length; i++) times[i] = 1_000_000 + i * 250_000L;
		var f = new KeyboardJudgeCompatibilityTest.Fixture(chart(times), true);
		f.playerConfig.setNotesDisplayTimingAutoAdjustMode(PlayerConfig.AUTOADJUST_STANDARD + 1);
		f.judge.init(f.model, f.resource);
		for (long time : times) {
			f.input.setKeyState(0, true, time + 20_000);
			f.judge.update(time + 20_000);
			f.input.setKeyState(0, false, time + 100_000);
			f.judge.update(time + 100_000);
		}
		check(f.judge.getJudgeCount(1) + f.judge.getJudgeCount(0) == 30, "Every note is hit");
		check(f.playerConfig.getJudgetiming() >= 19 && f.playerConfig.getJudgetiming() <= 20,
				"30 notes 20 ms late move the display 20 ms: " + f.playerConfig.getJudgetiming());

		// CN を時間どおりに押し、80ms 早く離す。離したときのずれは数えない。 / A charge note released 80 ms early
		var model = model();
		var start = line(1_000_000);
		var end = line(2_000_000);
		var head = new LongNote(0);
		var tail = new LongNote(0);
		head.setType(LongNote.TYPE_CHARGENOTE);
		tail.setType(LongNote.TYPE_CHARGENOTE);
		start.setNote(0, head);
		end.setNote(0, tail);
		head.setPair(tail);
		model.setAllTimeLine(new TimeLine[] { start, end });
		var cn = new KeyboardJudgeCompatibilityTest.Fixture(model, true);
		cn.playerConfig.setNotesDisplayTimingAutoAdjustMode(PlayerConfig.AUTOADJUST_FAST + 1);
		cn.judge.init(model, cn.resource);
		cn.input.setKeyState(0, true, 1_000_000);
		cn.judge.update(1_000_000);
		cn.input.setKeyState(0, false, 1_920_000);
		cn.judge.update(1_920_000);
		cn.judge.update(2_500_000);
		check(cn.judge.getPastNotes() == 2, "Both ends of the charge note are judged");
		check(cn.playerConfig.getJudgetiming() == 0, "A release does not move the display: " + cn.playerConfig.getJudgetiming());

		var replay = new KeyboardJudgeCompatibilityTest.Fixture(chart(times), true);
		replay.playerConfig.setNotesDisplayTimingAutoAdjustMode(PlayerConfig.AUTOADJUST_FAST + 1);
		replay.resource.setPlayMode(BMSPlayerMode.REPLAY_1);
		replay.judge.init(replay.model, replay.resource);
		for (long time : times) {
			replay.input.setKeyState(0, true, time + 20_000);
			replay.judge.update(time + 20_000);
			replay.input.setKeyState(0, false, time + 100_000);
			replay.judge.update(time + 100_000);
		}
		check(replay.playerConfig.getJudgetiming() == 0, "A replay does not move the display");
	}

	private static PlayerConfig config(int speed) {
		var config = new PlayerConfig();
		config.setNotesDisplayTimingAutoAdjustMode(speed + 1);
		return config;
	}

	private static BMSModel chart(long[] times) {
		var model = model();
		var lines = new TimeLine[times.length];
		for (int i = 0; i < times.length; i++) {
			lines[i] = line(times[i]);
			lines[i].setNote(0, new NormalNote(0));
		}
		model.setAllTimeLine(lines);
		return model;
	}

	private static BMSModel model() {
		var model = new BMSModel();
		model.setMode(Mode.BEAT_7K);
		model.setJudgerank(100);
		model.setTotal(300);
		model.setBpm(120);
		model.setSHA256("0".repeat(64));
		model.setChartInformation(new ChartInformation(Path.of("synthetic.bms"), BMSModel.LNTYPE_LONGNOTE, new int[0]));
		return model;
	}

	private static TimeLine line(long time) {
		return new TimeLine(time / 2_000_000.0, time, Mode.BEAT_7K.key);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

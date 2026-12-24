package bms.player.beatoraja.play;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest;

/**
 * 練習モードの JUDGERANK 設定が判定幅に効くことを確かめる。
 *
 * The practice JUDGERANK setting must change the judge windows of the run it starts.
 */
public final class PracticeJudgeRankTest {

	private PracticeJudgeRankTest() {
	}

	public static void main(String[] args) throws Exception {
		long[] previous = null;
		for (int rank : new int[] { 10, 50, 100, 200 }) {
			long[] practice = practiceWindow(rank);
			long[] expected = windowFor(rank);
			check(Arrays.equals(practice, expected), "Practice rank " + rank + " gives its judge window, got "
					+ Arrays.toString(practice) + " expected " + Arrays.toString(expected));
			check(previous == null || !Arrays.equals(previous, practice), "Different ranks give different windows");
			previous = practice;
		}
		System.out.println("PracticeJudgeRankTest passed");
	}

	/** BMSPlayer の練習開始処理で作った判定幅 / The window the practice start builds */
	private static long[] practiceWindow(int rank) throws Exception {
		BMSModel model = chart();
		var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true, BMSPlayerRule.Beatoraja_7,
				BMSPlayerRule.ChartParameters.fromBms(model), AbstractGrooveGauge.NORMAL);
		var practice = new PracticeConfiguration.PracticeProperty();
		practice.judgerank = rank;
		practice.gaugecategory = BMSPlayerRule.Beatoraja_7.gauge;
		var config = new PracticeConfiguration();
		KeyboardQueueTestSupport.set(config, PracticeConfiguration.class, "property", practice);

		var player = KeyboardQueueTestSupport.allocate(BMSPlayer.class);
		KeyboardQueueTestSupport.set(player, BMSPlayer.class, "model", model);
		KeyboardQueueTestSupport.set(player, BMSPlayer.class, "practice", config);
		KeyboardQueueTestSupport.set(player, MainState.class, "resource", f.resource);
		KeyboardQueueTestSupport.set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[] {
				new BMSPlayer.PlayerProperty(laneRenderer(f), f.judge, f.gauge, null) });
		player.preparePracticePlayers(practice);
		return noteWindow(f.judge);
	}

	/** 描画のないレーン。練習開始時の init だけに使う / A lane without drawing, only for the init at practice start */
	private static LaneRenderer laneRenderer(KeyboardJudgeCompatibilityTest.Fixture f) throws Exception {
		var lane = KeyboardQueueTestSupport.allocate(LaneRenderer.class);
		KeyboardQueueTestSupport.set(lane, LaneRenderer.class, "config", f.playerConfig);
		KeyboardQueueTestSupport.set(lane, LaneRenderer.class, "playconfig", f.playerConfig.getPlayConfig(f.model.getMode()).getPlayconfig());
		return lane;
	}

	/** 譜面の判定ランクが最初から rank だったときの判定幅 / The window of a chart whose own rank is this */
	private static long[] windowFor(int rank) throws Exception {
		BMSModel model = chart();
		model.setJudgerank(rank);
		var f = new KeyboardJudgeCompatibilityTest.Fixture(model, true, BMSPlayerRule.Beatoraja_7,
				BMSPlayerRule.ChartParameters.fromBms(model), AbstractGrooveGauge.NORMAL);
		f.judge.init(model, f.resource);
		return noteWindow(f.judge);
	}

	private static long[] noteWindow(AbstractJudgeManager judge) throws Exception {
		var window = judge.getJudgeWindow();
		var field = window.getClass().getDeclaredField("note");
		field.setAccessible(true);
		return ((long[]) field.get(window)).clone();
	}

	private static BMSModel chart() {
		return new BMSDecoder().decode(("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 tap.wav\n#00111:01\n#00211:01\n")
				.getBytes(StandardCharsets.UTF_8), "practice.bme", false, new int[0]);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

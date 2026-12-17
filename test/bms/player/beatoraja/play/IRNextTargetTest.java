package bms.player.beatoraja.play;

import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.RankingData;

/**
 * ターゲット「IR NEXT」が、自分のすぐ上のプレイヤーを選ぶことを確かめる。全員より低いときに 1 位を選んでいた。
 *
 * The IR NEXT target picks the player just above you; when you were below everyone it picked the top player.
 */
public final class IRNextTargetTest {

	private IRNextTargetTest() {
	}

	public static void main(String[] args) throws Exception {
		RankingData ranking = ranking(900, 700, 500, 300);
		var next1 = (InternetRankingTargetProperty) TargetProperty.getTargetProperty("IR_NEXT_1");
		var next2 = (InternetRankingTargetProperty) TargetProperty.getTargetProperty("IR_NEXT_2");

		check(next1.getTargetRank(600, ranking) == 1, "Between 700 and 500, NEXT 1 is the 700 player");
		check(next2.getTargetRank(600, ranking) == 0, "NEXT 2 is two places up");
		check(next1.getTargetRank(950, ranking) == 0, "Above everyone, the top player stays the target");
		check(next1.getTargetRank(100, ranking) == 3, "Below everyone, NEXT 1 is the last player, not the top one");
		check(next2.getTargetRank(0, ranking) == 2, "Not played yet, NEXT 2 is the second to last");
		check(TargetProperty.getTargetProperty("IR_NEXT_9") instanceof InternetRankingTargetProperty next9
				&& next9.getTargetRank(0, ranking) == 0, "A gap larger than the ranking stops at the top");
		System.out.println("IRNextTargetTest passed");
	}

	private static RankingData ranking(int... exscores) throws Exception {
		var scores = new IRScoreData[exscores.length];
		for (int i = 0; i < exscores.length; i++) {
			var score = new ScoreData();
			score.setEpg(exscores[i] / 2);
			score.setPlayer("P" + i);
			scores[i] = new IRScoreData(score);
		}
		var ranking = new RankingData();
		KeyboardQueueTestSupport.set(ranking, RankingData.class, "scores", scores);
		KeyboardQueueTestSupport.set(ranking, RankingData.class, "irtotal", scores.length);
		return ranking;
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

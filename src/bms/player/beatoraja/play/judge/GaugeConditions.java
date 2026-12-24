package bms.player.beatoraja.play.judge;

import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.play.BMSPlayerRule;
import com.badlogic.gdx.utils.FloatArray;

/**
 * ゲージを作るための条件
 *
 * @param parameters        譜面の RANK と TOTAL
 * @param courseConstraints コースの制約。コースでなければ null
 * @param previous          コースの前の曲までのゲージの推移。最後の値を引き継ぐ。なければ null
 */
public record GaugeConditions(BMSPlayerRule.ChartParameters parameters, CourseDataConstraint[] courseConstraints,
		FloatArray[] previous) {
}

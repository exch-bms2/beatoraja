package bms.player.beatoraja.play.judge;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.*;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.play.BMSPlayerRule;
import com.badlogic.gdx.utils.FloatArray;
import java.nio.charset.StandardCharsets;

/** Values are those of OpenLR2 (LR2_bmsload.cpp judge_damage, Scene04_Play.cpp). */
public final class LunaticRave2CourseGaugeTest {
	private static final CourseDataConstraint[] GRADE = {CourseDataConstraint.MIRROR, CourseDataConstraint.GAUGE_7KEYS};
	private static final CourseDataConstraint[] COURSE = {};

	public static void main(String[] args) {
		// 1000 notes and TOTAL 240: no additional HARD damage.
		var model = chart(1000, 240);
		changes(model, GRADE, NORMAL, CLASS, ClearType.Normal, 0.1, 0.1, 0.04, -2, -3, -2);
		changes(model, GRADE, EASY, CLASS, ClearType.Normal, 0.1, 0.1, 0.04, -2, -3, -2);
		changes(model, GRADE, ASSISTEASY, CLASS, ClearType.Normal, 0.1, 0.1, 0.04, -2, -3, -2);
		changes(model, GRADE, HARD, EXCLASS, ClearType.Hard, 0.1, 0.1, 0.04, -6, -10, -2);
		changes(model, COURSE, NORMAL, CLASS, ClearType.Normal, 0.1, 0.1, 0.04, -1.5, -2, -1.5);
		changes(model, COURSE, EASY, CLASS, ClearType.Easy, 0.12, 0.12, 0.048, -1.2, -1.6, -1.2);
		changes(model, COURSE, HARD, EXCLASS, ClearType.Hard, 0.1, 0.1, 0.05, -6, -10, -2);
		// TOTAL 160 doubles HARD damage: (160 - 80) / 16 = 5.
		changes(chart(1000, 160), GRADE, HARD, EXCLASS, ClearType.Hard, 0.1, 0.1, 0.04, -12, -20, -4);

		var death = gauge(model, GRADE, HAZARD, null);
		death.update(2); death.update(5);
		check(death.getType() == EXHARDCLASS && death.getValue() == 100, "DEATH ignores GOOD and empty POOR");
		death.update(3);
		check(death.getValue() == 0 && death.isFailed(), "DEATH ends on BAD");

		for (var constraint : new CourseDataConstraint[][]{GRADE, COURSE}) {
			var low = gauge(model, constraint, NORMAL, null);
			double poor = constraint == GRADE ? 3 : 2;
			low.setValue(32); low.update(4);
			check(near(low.getValue(), 32 - poor), "Full damage from 32%");
			low.setValue(31.9f); low.update(4);
			check(near(low.getValue(), 31.9 - poor * 0.6), "Groove also has the low-health correction in a course");
			low.setValue(2.5f); low.update(4);
			check(low.getValue() == 0 && low.isFailed() && !low.isQualified(), "Below 2% ends the course as exactly 0");
			low.update(0);
			check(low.getValue() == 0, "An ended gauge does not revive");
		}

		var mine = gauge(model, GRADE, NORMAL, null);
		mine.applyMine(200);
		check(mine.getValue(CLASS) == 2 && mine.getValue(EXCLASS) == 0, "A mine leaves GROOVE at 2% but ends HARD");
		mine.applyMine(200);
		check(mine.getValue(EXCLASS) == 0, "A mine does not revive an ended gauge");

		var previous = new FloatArray[9];
		for (int i = 0; i < previous.length; i++) previous[i] = FloatArray.with(100, i == EXCLASS ? 0 : 41.5f);
		var next = gauge(model, GRADE, NORMAL, previous);
		check(near(next.getValue(CLASS), 41.5) && next.getValue(EXCLASS) == 0, "The next song starts with the remaining gauge");

		check(gauge(model, null, NORMAL, null).getType() == NORMAL && gauge(model, null, NORMAL, null).getValue() == 20,
				"A single song keeps its own gauge");
		System.out.println("LunaticRave2CourseGaugeTest passed");
	}

	private static void changes(BMSModel model, CourseDataConstraint[] constraint, int selected, int type, ClearType clear, double... changes) {
		var gauge = gauge(model, constraint, selected, null);
		check(gauge.getType() == type && gauge.isCourseGauge() && gauge.getValue() == 100 && gauge.getClearType() == clear,
				"Course gauge for " + selected);
		for (int judge = 0; judge < changes.length; judge++) {
			gauge.setValue(60);
			gauge.update(judge);
			check(near(gauge.getValue(), 60 + changes[judge]), "Gauge " + selected + " judge " + judge + ": " + gauge.getValue());
		}
	}

	private static AbstractGrooveGauge gauge(BMSModel model, CourseDataConstraint[] constraint, int type, FloatArray[] previous) {
		return create(model, type, new GaugeConditions(new BMSPlayerRule.ChartParameters(2, model.getTotal()), constraint, previous),
				BMSPlayerRule.LunaticRave2);
	}

	private static BMSModel chart(int notes, int total) {
		var text = new StringBuilder("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL " + total + "\n#WAV01 a.wav\n");
		for (int i = 0; i < notes / 100; i++) text.append(String.format("#%03d11:", i + 1)).append("01".repeat(100)).append('\n');
		var model = new BMSDecoder().decode(text.toString().getBytes(StandardCharsets.UTF_8), "course.bme", false, new int[0]);
		check(model.getTotalNotes() == notes, "Notes");
		return model;
	}

	private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-4; }

	private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

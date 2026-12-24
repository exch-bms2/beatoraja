package bms.player.beatoraja.play;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.model.NormalNote;
import bms.model.TimeLine;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

/** Regression tests for corrupt practice configuration files. */
public final class PracticeConfigurationTest {

	private PracticeConfigurationTest() {
	}

	public static void main(String[] args) throws IOException {
		testLr2Damage();
		Path directory = Files.createTempDirectory("practice-configuration-test");
		try {
			Path nullProperty = directory.resolve("null.json");
			Files.writeString(nullProperty, "null");
			assertNull(PracticeConfiguration.loadPracticeProperty(nullProperty));

			Path invalidProperty = directory.resolve("invalid.json");
			Files.writeString(invalidProperty, "{");
			assertNull(PracticeConfiguration.loadPracticeProperty(invalidProperty));

			assertNull(PracticeConfiguration.loadPracticeProperty(directory.resolve("directory.json")));
		} finally {
			try (var paths = Files.walk(directory)) {
				for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
					Files.deleteIfExists(path);
				}
			}
		}
	}

	private static void testLr2Damage() {
		var practice = new PracticeConfiguration();
		var property = practice.getPracticeProperty();
		property.gaugecategory = GaugeProperty.LR2;
		property.startgauge = 100;
		property.gaugetype = GrooveGauge.HARD;
		// Empty POOR has base damage 2, so the result is observable even at 10x.
		int[] noteCounts = {1001, 1000, 999, 500, 499, 250, 249, 125, 124, 60, 59, 30, 29, 20, 19};
		double[] multipliers = {1, 1, 1.002, 2, 2.004, 3, 3.008, 4, 4 + 1.0 / 65,
				5, 5 + 1.0 / 15, 7, 8.2, 10, 10};
		for (int i = 0; i < noteCounts.length; i++) {
			assertGaugeAfterJudgment(practice, chart(noteCounts[i], 240), 5, 100 - 2 * multipliers[i]);
		}
		// TOTAL and note-count scaling use the larger multiplier.
		assertGaugeAfterJudgment(practice, chart(1000, 100), 5, 80);
		assertGaugeAfterJudgment(practice, chart(30, 200), 5, 86);
		property.gaugetype = GrooveGauge.EXHARD;
		assertGaugeAfterJudgment(practice, chart(500, 240), 3, 76);
		property.gaugecategory = GaugeProperty.FIVEKEYS;
		assertGaugeAfterJudgment(practice, chart(500, 240), 3, 90);
	}

	private static BMSModel chart(int notes, double total) {
		var model = new BMSModel();
		model.setMode(Mode.BEAT_7K);
		model.setTotal(total);
		var timelines = new TimeLine[notes];
		for (int i = 0; i < notes; i++) {
			timelines[i] = new TimeLine(i, i * 1000L, Mode.BEAT_7K.key);
			timelines[i].setNote(0, new NormalNote(0));
		}
		model.setAllTimeLine(timelines);
		return model;
	}

	private static void assertGaugeAfterJudgment(PracticeConfiguration practice, BMSModel model, int judge,
			double expected) {
		var gauge = practice.getGauge(model);
		gauge.update(judge);
		if (Math.abs(gauge.getValue() - expected) > 0.0001) {
			throw new AssertionError("Expected " + expected + " but was " + gauge.getValue()
					+ " for " + model.getTotalNotes() + " notes and TOTAL " + model.getTotal());
		}
	}

	private static void assertNull(Object value) {
		if (value != null) {
			throw new AssertionError("Expected null but was " + value);
		}
	}
}

package bms.player.beatoraja;

import bms.player.beatoraja.song.SongInformation;


/** Regression tests for malformed local data. */
public final class InputDataValidationTest {

	private InputDataValidationTest() {
	}

	public static void main(String[] args) throws Exception {
		testInvalidSortIdFallsBackToDefault();
		testNullDistributionIsAccepted();
	}

	private static void testInvalidSortIdFallsBackToDefault() {
		PlayerConfig config = new PlayerConfig();
		config.setSortid("NOT_A_SORTER");
		config.validate();
		assertEquals("TITLE", config.getSortid());
	}

	private static void testNullDistributionIsAccepted() {
		SongInformation information = new SongInformation();
		information.setDistribution(null);
		assertEquals("", information.getDistribution());
		assertEquals(0, information.getDistributionValues().length);
	}

	private static void assertEquals(Object expected, Object actual) {
		if (!expected.equals(actual)) {
			throw new AssertionError("Expected " + expected + " but was " + actual);
		}
	}
}

package bms.player.beatoraja.audio;

import bms.player.beatoraja.AudioConfig;

/** スライダー位置とゲインの変換、1dB刻みの丸め。 */
public final class EqualizerControlTest {
	public static void main(String[] args) {
		check(EqualizerControl.rateToGain(0f) == -12f && EqualizerControl.rateToGain(1f) == 12f, "rate endpoints");
		check(EqualizerControl.rateToGain(0.5f) == 0f, "rate center");
		check(EqualizerControl.rateToGain(-1f) == -12f && EqualizerControl.rateToGain(2f) == 12f, "rate clamped");
		check(EqualizerControl.rateToGain(Float.NaN) == 0f, "NaN rate");
		for (int db = -12; db <= 12; db++) {
			check(EqualizerControl.rateToGain(EqualizerControl.gainToRate(db)) == db, "round trip " + db);
		}
		check(Float.floatToRawIntBits(EqualizerControl.roundGain(-0.2f)) == 0, "-0 normalized");
		check(EqualizerControl.roundGain(2.5f) == 3f && EqualizerControl.roundGain(-2.6f) == -3f, "rounding");

		AudioConfig config = new AudioConfig();
		EqualizerControl.setGain(config, null, 2, 4.4f);
		check(config.getEqualizerGain(2) == 4f, "null driver still updates config");
		EqualizerControl.setGain(config, null, 9, 4f);
		EqualizerControl.setGain(config, null, -1, 4f);
		check(config.getEqualizer().length == EqualizerSettings.BANDS, "bad band ignored");
		EqualizerControl.toggle(config, null);
		check(config.isEqualizerEnabled(), "toggle");
		EqualizerControl.reset(config, null);
		check(config.getEqualizerGain(2) == 0f, "reset clears gains");
		check(config.isEqualizerEnabled(), "reset keeps enabled");
		System.out.println("EqualizerControlTest: OK");
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

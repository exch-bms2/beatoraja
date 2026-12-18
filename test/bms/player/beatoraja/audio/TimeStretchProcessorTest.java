package bms.player.beatoraja.audio;

/**
 * 練習モードの速度変更(SPEED)で使うタイムストレッチを確かめる。
 * 左右が入れ替わらないこと、短い音が消えないこと、長さと音の位置が速度どおりであること。
 *
 * Checks the time stretch of the practice SPEED option: stereo stays in place, short sounds survive,
 * and length and sound positions follow the speed.
 */
public final class TimeStretchProcessorTest {

	private static final int RATE = 44100;
	private static final float[] SPEEDS = { 0.5f, 0.75f, 0.9f, 1.25f, 1.5f };

	private TimeStretchProcessorTest() {
	}

	public static void main(String[] args) {
		stereoStaysInPlace();
		shortSoundsSurvive();
		soundsStayInTime();
		untouchedWithoutSpeedChange();
		System.out.println("TimeStretchProcessorTest passed");
	}

	private static void stereoStaysInPlace() {
		final int frames = RATE * 2;
		final float[] data = new float[frames * 2];
		for (int i = 0; i < frames; i++) {
			data[i * 2] = (float) (0.5 * Math.sin(2 * Math.PI * 440 * i / RATE));
		}
		for (float speed : SPEEDS) {
			final FloatPCM out = stretch(new FloatPCM(2, RATE, 0, data.length, data), speed);
			final double left = rms(out, 0), right = rms(out, 1);
			check(left > 0.3 && right < left * 0.01, "A left-only tone stays on the left at " + speed + ": L=" + left + " R=" + right);
			final double seconds = out.len / 2.0 / RATE;
			check(Math.abs(seconds - 2 / speed) < 0.02 * 2 / speed, "Length follows the speed " + speed + ": " + seconds + "s");
		}
	}

	private static void shortSoundsSurvive() {
		for (int millis : new int[] { 2, 5, 10, 20, 50, 100, 300 }) {
			for (int channels = 1; channels <= 2; channels++) {
				final int frames = RATE * millis / 1000;
				final float[] data = new float[frames * channels];
				for (int i = 0; i < frames; i++) {
					for (int c = 0; c < channels; c++) {
						data[i * channels + c] = (float) (0.5 * Math.sin(2 * Math.PI * 440 * i / RATE));
					}
				}
				for (float speed : SPEEDS) {
					final FloatPCM out = stretch(new FloatPCM(channels, RATE, 0, data.length, data), speed);
					final String what = millis + "ms " + channels + "ch at " + speed;
					final int attack = Math.min(frames, RATE * TimeStretchProcessor.OVERLAP_MS / 1000) * channels;
					for (int i = 0; i < attack; i++) {
						check(out.sample[i] == data[i], "The attack is kept unchanged: " + what);
					}
					final double heard = soundingFrames(out) * 1000.0 / RATE;
					final double expected = Math.min(millis, millis / speed);
					check(heard >= expected * 0.9 - 1, "The sound is not cut short: " + what + " heard " + heard + "ms");
				}
			}
		}
	}

	private static void soundsStayInTime() {
		// 無音 300ms のあとに 200ms の音。 / 300 ms of silence, then a 200 ms sound.
		final int silence = RATE * 300 / 1000, sound = RATE * 200 / 1000;
		final float[] data = new float[(silence + sound) * 2];
		for (int i = 0; i < sound; i++) {
			data[(silence + i) * 2] = data[(silence + i) * 2 + 1] = (float) (0.5 * Math.sin(2 * Math.PI * 440 * i / RATE));
		}
		for (float speed : SPEEDS) {
			final FloatPCM out = stretch(new FloatPCM(2, RATE, 0, data.length, data), speed);
			int first = -1;
			for (int i = 0; i < out.len && first < 0; i++) {
				if (Math.abs(out.sample[i]) > 1e-4) first = i / 2;
			}
			final double onset = first * 1000.0 / RATE, expected = 300 / speed;
			// WSOLA は区間ごとに写すので、区間の半分ぶん(出力の時間で)までずれうる。 / WSOLA copies whole sequences: up to half of one off.
			final double tolerance = TimeStretchProcessor.SEQUENCE_MS / 2.0 * Math.abs(1 / speed - 1) + TimeStretchProcessor.SEEK_MS / 2.0 + 2;
			check(Math.abs(onset - expected) <= tolerance,
					"The sound starts in time at " + speed + ": " + onset + "ms, expected " + expected + "ms");
		}
	}

	private static void untouchedWithoutSpeedChange() {
		final float[] data = { 0.1f, 0.2f };
		final FloatPCM pcm = new FloatPCM(1, RATE, 0, data.length, data);
		check(TimeStretchProcessor.stretch(pcm, 1f) == pcm && TimeStretchProcessor.stretch(pcm, 0f) == pcm
				&& TimeStretchProcessor.stretch(null, 0.5f) == null, "Speed 1 and invalid speeds leave the sound alone");
	}

	private static FloatPCM stretch(FloatPCM pcm, float speed) {
		return (FloatPCM) TimeStretchProcessor.stretch(pcm, speed);
	}

	private static double rms(FloatPCM pcm, int channel) {
		double sum = 0;
		int n = 0;
		for (int i = pcm.start + channel; i < pcm.start + pcm.len; i += pcm.channels, n++) {
			sum += pcm.sample[i] * pcm.sample[i];
		}
		return Math.sqrt(sum / Math.max(1, n));
	}

	/** 最後に音が鳴っているフレームまでの長さ / Frames up to the last sounding one */
	private static int soundingFrames(FloatPCM pcm) {
		for (int i = pcm.len - 1; i >= 0; i--) {
			if (Math.abs(pcm.sample[pcm.start + i]) > 1e-3) return i / pcm.channels + 1;
		}
		return 0;
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

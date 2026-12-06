package bms.player.beatoraja.audio;

import java.util.Random;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;

import bms.player.beatoraja.AudioConfig;

/**
 * MASTERイコライザーの周波数特性・バイパス・追従・設定値の正規化を確認する。オーディオデバイス不要。
 */
public final class EqualizerTest {

	private static final int RATE = 48000;

	public static void main(String[] args) {
		flatIsBitExactBypass();
		bandResponse();
		gainRampIsGradual();
		returnsToBypassAfterDisable();
		bandsAboveNyquistAreIgnored();
		mixerAppliesMasterEqualizer();
		settingsSanitize();
		configRoundTrip();
		System.out.println("EqualizerTest: OK");
	}

	private static void flatIsBitExactBypass() {
		Equalizer eq = new Equalizer(2);
		float[] input = noise(new Random(1), 4096);
		float[] buf = input.clone();
		check(!eq.process(buf, 2048, RATE), "FLAT is idle");
		assertSame(input, buf, "FLAT leaves buffer untouched");

		float[] gains = new float[EqualizerSettings.BANDS];
		gains[3] = 6f;
		eq.setSettings(EqualizerSettings.of(false, gains));
		buf = input.clone();
		check(!eq.process(buf, 2048, RATE), "disabled EQ is idle");
		assertSame(input, buf, "disabled EQ leaves buffer untouched");
	}

	/** 単一バンドを+12dB/-12dBにしたとき、中心周波数のゲインと離れた周波数への影響を測る */
	private static void bandResponse() {
		for (int band = 0; band < EqualizerSettings.BANDS; band++) {
			for (float db : new float[] { 12f, -12f, 6f }) {
				float[] gains = new float[EqualizerSettings.BANDS];
				gains[band] = db;
				EqualizerSettings settings = EqualizerSettings.of(true, gains);
				double center = EqualizerSettings.getBandFrequency(band);
				near(measureGainDb(settings, center), db, 0.5, "band " + band + " " + db + "dB at center");
				// 3バンド以上離れた周波数はほぼ影響を受けない
				int far = band < 3 ? band + 3 : band - 3;
				double farFreq = EqualizerSettings.getBandFrequency(far);
				near(measureGainDb(settings, farFreq), 0, 1.0, "band " + band + " " + db + "dB at " + farFreq + "Hz");
			}
		}
	}

	private static void gainRampIsGradual() {
		Equalizer eq = new Equalizer(2);
		float[] buf = new float[2 * 256];
		eq.process(buf, 256, RATE);
		float[] gains = new float[EqualizerSettings.BANDS];
		gains[0] = 12f;
		eq.setSettings(EqualizerSettings.of(true, gains));
		double maxStep = Equalizer.SLEW_DB_PER_SECOND * Equalizer.RAMP_CHUNK_FRAMES / RATE;

		eq.process(buf, Equalizer.RAMP_CHUNK_FRAMES, RATE);
		near(eq.getCurrentGain(0), maxStep, 1e-9, "one chunk moves one step");
		double expectedMs = 12.0 / Equalizer.SLEW_DB_PER_SECOND * 1000;
		int frames = (int) Math.ceil(expectedMs / 1000 * RATE) + Equalizer.RAMP_CHUNK_FRAMES;
		eq.process(new float[frames * 2], frames, RATE);
		near(eq.getCurrentGain(0), 12, 0, "target reached after " + expectedMs + "ms");
	}

	private static void returnsToBypassAfterDisable() {
		Equalizer eq = new Equalizer(2);
		float[] gains = new float[EqualizerSettings.BANDS];
		gains[2] = -9f;
		gains[5] = 9f;
		eq.setSettings(EqualizerSettings.of(true, gains));
		Random random = new Random(3);
		eq.process(noise(random, 4096), 2048, RATE);
		eq.setSettings(EqualizerSettings.FLAT);
		// 追従(9dB / 240dB/s ≒ 38ms)と状態の減衰を待つ。入力は無音
		boolean idle = false;
		for (int i = 0; i < 200 && !idle; i++) {
			idle = !eq.process(new float[1024], 512, RATE);
		}
		check(idle, "EQ returns to bit-exact bypass after being disabled");
		float[] input = noise(random, 1024);
		float[] buf = input.clone();
		eq.process(buf, 512, RATE);
		assertSame(input, buf, "bypass after disable");
	}

	private static void bandsAboveNyquistAreIgnored() {
		Equalizer eq = new Equalizer(2);
		float[] gains = new float[EqualizerSettings.BANDS];
		gains[6] = 12f; // 16kHz
		eq.setSettings(EqualizerSettings.of(true, gains));
		float[] input = noise(new Random(4), 2048);
		float[] buf = input.clone();
		eq.process(buf, 1024, 22050);
		assertSame(input, buf, "16kHz band is ignored at 22.05kHz");
	}

	private static void mixerAppliesMasterEqualizer() {
		float[] samples = sine(1000, 1, RATE / 10);
		PCM pcm = new FloatPCM(2, RATE, 0, samples.length, samples);

		AudioMixer flat = new AudioMixer(4, 2);
		flat.put(pcm, 0, 0.5f, 1f, false, AudioBus.BG);
		float[] withoutEq = new float[2048];
		flat.mix(withoutEq, 1024, 1f);
		AudioMixer flatWithRate = new AudioMixer(4, 2);
		flatWithRate.put(pcm, 0, 0.5f, 1f, false, AudioBus.BG);
		float[] flatOut = new float[2048];
		flatWithRate.mix(flatOut, 1024, 1f, RATE);
		assertSame(withoutEq, flatOut, "FLAT master EQ is bit-exact in the mixer");

		float[] gains = new float[EqualizerSettings.BANDS];
		gains[3] = -12f;
		AudioMixer cut = new AudioMixer(4, 2);
		cut.setMasterEqualizer(EqualizerSettings.of(true, gains));
		cut.put(pcm, 0, 0.5f, 1f, false, AudioBus.BG);
		float[] out = new float[2048];
		cut.mix(out, 1024, 1f, RATE);
		double ratio = rms(out, 512) / rms(withoutEq, 512);
		near(20 * Math.log10(ratio), -12, 0.7, "master EQ cuts 1kHz in the mixer");
	}

	private static void settingsSanitize() {
		float[] s = EqualizerSettings.sanitize(new float[] { 20f, -20f, Float.NaN, Float.POSITIVE_INFINITY, 3.5f });
		check(s.length == EqualizerSettings.BANDS, "length normalized");
		check(s[0] == 12f && s[1] == -12f && s[2] == 0f && s[3] == 0f && s[4] == 3.5f && s[6] == 0f, "values clamped");
		check(EqualizerSettings.sanitize(null).length == EqualizerSettings.BANDS, "null -> flat");
		check(EqualizerSettings.of(true, new float[EqualizerSettings.BANDS]).isFlat(), "0dB everywhere is flat");
		float[] source = new float[EqualizerSettings.BANDS];
		EqualizerSettings settings = EqualizerSettings.of(true, source);
		source[0] = 5f;
		check(settings.getGain(0) == 0f, "settings are immutable");
		check(!EqualizerSettings.of(true, source).isFlat(), "non-zero band is not flat");
		check(EqualizerSettings.of(false, source).getEffectiveGain(0) == 0f, "disabled -> no effective gain");
	}

	private static void configRoundTrip() {
		AudioConfig config = new AudioConfig();
		check(!config.getEqualizerSettings().isEnabled() && config.getEqualizerSettings().isFlat(), "default is off");
		config.setEqualizerEnabled(true);
		config.setEqualizer(new float[] { 1, 2, 3, 4, 5, 6, 7 });
		Json json = new Json(JsonWriter.OutputType.json);
		AudioConfig restored = json.fromJson(AudioConfig.class, json.toJson(config));
		restored.validate();
		check(restored.getEqualizerSettings().equals(config.getEqualizerSettings()), "EQ survives JSON round trip");

		AudioConfig legacy = json.fromJson(AudioConfig.class, "{\"keyvolume\":0.4}");
		legacy.validate();
		check(legacy.getEqualizer().length == EqualizerSettings.BANDS && legacy.getEqualizerSettings().isFlat(),
				"old config without EQ fields loads as flat");
		AudioConfig broken = json.fromJson(AudioConfig.class, "{\"equalizer\":[30,1]}");
		broken.validate();
		check(broken.getEqualizer()[0] == 12f && broken.getEqualizer()[1] == 1f && broken.getEqualizer().length == 7,
				"short/out-of-range EQ array is repaired");
	}

	// ---- helpers ----

	private static double measureGainDb(EqualizerSettings settings, double freq) {
		Equalizer eq = new Equalizer(2);
		eq.setSettings(settings);
		int frames = RATE / 2;
		float[] input = sine(freq, 0.25, frames);
		float[] buf = input.clone();
		eq.process(buf, frames, RATE);
		int skip = RATE / 4; // 過渡応答を除く
		return 20 * Math.log10(rms(buf, skip) / rms(input, skip));
	}

	private static float[] sine(double freq, double amplitude, int frames) {
		float[] out = new float[frames * 2];
		for (int i = 0; i < frames; i++) {
			float v = (float) (amplitude * Math.sin(2 * Math.PI * freq * i / RATE));
			out[i * 2] = v;
			out[i * 2 + 1] = v;
		}
		return out;
	}

	private static double rms(float[] buf, int skipFrames) {
		double sum = 0;
		int count = 0;
		for (int i = skipFrames * 2; i < buf.length; i++) {
			sum += (double) buf[i] * buf[i];
			count++;
		}
		return Math.sqrt(sum / count);
	}

	private static float[] noise(Random random, int length) {
		float[] out = new float[length];
		for (int i = 0; i < length; i++) out[i] = random.nextFloat() * 2 - 1;
		return out;
	}

	private static void assertSame(float[] expected, float[] actual, String label) {
		for (int i = 0; i < expected.length; i++) {
			if (Float.floatToRawIntBits(expected[i]) != Float.floatToRawIntBits(actual[i])) {
				throw new AssertionError(label + ": sample " + i + " expected " + expected[i] + " but was " + actual[i]);
			}
		}
	}

	private static void near(double actual, double expected, double tolerance, String label) {
		if (!(Math.abs(actual - expected) <= tolerance)) {
			throw new AssertionError(label + ": expected " + expected + " ±" + tolerance + " but was " + actual);
		}
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

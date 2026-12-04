package bms.player.beatoraja.audio;

import java.util.Random;

import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;

import bms.player.beatoraja.AudioConfig;

/**
 * FX(FX#0 - FX#2)とリミッターの動作を確認する。オーディオデバイス不要。
 */
public final class EffectTest {

	private static final int RATE = 48000;
	private static final int BLOCK = 512;

	public static void main(String[] args) {
		disabledIsBitExact();
		everyTypeOnEveryTargetIsFiniteAndBounded();
		targetOnlyAffectsItsBus();
		filterResponse();
		delayEcho();
		fadeInOutAndReturnToBypass();
		typeChangeCrossesZero();
		parameterChangeIsSmoothed();
		limiterBoundsAndReleases();
		zeroMixIsDry();
		settingsSanitize();
		configRoundTrip();
		control();
		measureCost();
		System.out.println("EffectTest: OK");
	}

	// ---- mixer level ----

	private static void disabledIsBitExact() {
		float[] samples = noise(new Random(1), RATE / 4);
		PCM pcm = new FloatPCM(2, RATE, 0, samples.length, samples);
		float[] expected = render(null, pcm, AudioBus.KEY, 0, 8);
		// 種類は選んであるがOFF、ONだが種類NONE
		EffectSettings off = settings(new boolean[] { false, true, false }, new int[] { 1, 0, 5 }, new int[] { 0, 1, 2 });
		assertSame(expected, render(off, pcm, AudioBus.KEY, RATE, 8), "disabled FX is bit-exact");
	}

	private static void everyTypeOnEveryTargetIsFiniteAndBounded() {
		float[] samples = noise(new Random(2), RATE / 2);
		for (int i = 0; i < samples.length; i++) samples[i] *= 0.9f;
		PCM pcm = new FloatPCM(2, RATE, 0, samples.length, samples);
		for (EffectType type : EffectType.VALUES) {
			if (type == EffectType.NONE) continue;
			for (EffectTarget target : EffectTarget.VALUES) {
				for (int[] params : new int[][] { { 0, 0 }, { 50, 50 }, { 100, 100 } }) {
					EffectSettings s = EffectSettings.of(new boolean[] { true }, new int[] { type.ordinal() },
							new int[] { target.ordinal() }, params);
					AudioBus bus = target == EffectTarget.BGM ? AudioBus.BG : AudioBus.KEY;
					float[] out = render(s, pcm, bus, RATE, 40);
					String label = type + "/" + target + " " + params[0] + "," + params[1];
					for (int i = 0; i < out.length; i++) {
						check(Float.isFinite(out[i]), label + ": finite at " + i);
						check(Math.abs(out[i]) <= OutputLimiter.CEILING + 1e-6f, label + ": bounded at " + i + " " + out[i]);
					}
				}
			}
		}
	}

	private static void targetOnlyAffectsItsBus() {
		float[] samples = sine(440, 0.3, RATE / 4);
		PCM pcm = new FloatPCM(2, RATE, 0, samples.length, samples);
		float[] dry = render(null, pcm, AudioBus.BG, 0, 8);
		EffectSettings keyReverb = settings(new boolean[] { true }, new int[] { EffectType.REVERB.ordinal() },
				new int[] { EffectTarget.KEY.ordinal() });
		assertSame(dry, render(keyReverb, pcm, AudioBus.BG, RATE, 8), "KEY FX leaves BG bus untouched");
		EffectSettings bgReverb = settings(new boolean[] { true }, new int[] { EffectType.REVERB.ordinal() },
				new int[] { EffectTarget.BGM.ordinal() });
		check(!same(dry, render(bgReverb, pcm, AudioBus.BG, RATE, 8)), "BGM FX changes BG bus");
		check(!same(dry, render(bgReverb(EffectTarget.MASTER), pcm, AudioBus.SYSTEM, RATE, 8)), "MASTER FX changes SYSTEM bus");
		float[] sysDry = render(null, pcm, AudioBus.SYSTEM, 0, 8);
		assertSame(sysDry, render(bgReverb, pcm, AudioBus.SYSTEM, RATE, 8), "BGM FX leaves SYSTEM bus untouched");
	}

	private static EffectSettings bgReverb(EffectTarget target) {
		return settings(new boolean[] { true }, new int[] { EffectType.REVERB.ordinal() }, new int[] { target.ordinal() });
	}

	// ---- effect level ----

	private static void filterResponse() {
		// LPF p0=50 -> 約1.4kHz, p1=0 -> Q=0.707
		near(effectGainDb(EffectType.LOWPASS, 50, 0, 200), 0, 0.5, "LPF passes 200Hz");
		check(effectGainDb(EffectType.LOWPASS, 50, 0, 10000) < -24, "LPF cuts 10kHz");
		// HPF p0=50 -> 約450Hz
		near(effectGainDb(EffectType.HIGHPASS, 50, 0, 8000), 0, 0.5, "HPF passes 8kHz");
		check(effectGainDb(EffectType.HIGHPASS, 50, 0, 50) < -24, "HPF cuts 50Hz");
		// レゾナンスでカットオフ付近が持ち上がる
		AudioEffect.Filter lpf = new AudioEffect.Filter(false);
		double cutoff = lpf.getCutoff(0.5);
		check(effectGainDb(EffectType.LOWPASS, 50, 100, cutoff) > 12, "LPF resonance boosts cutoff");
	}

	private static void delayEcho() {
		AudioEffect fx = AudioEffect.create(EffectType.DELAY);
		fx.prepare(RATE, 2);
		fx.setParams(0, 0); // 10ms, フィードバックなし
		float[] buf = new float[2 * 2048];
		buf[0] = 1f;
		buf[1] = 1f;
		fx.process(buf, 0, 2048);
		int delay = (int) Math.round(EffectParameters.delayMs(0) / 1000 * RATE);
		near(buf[0], 1, 0, "delay keeps dry impulse");
		near(buf[delay * 2], AudioEffect.Delay.WET, 1e-6, "echo after " + delay + " samples");
		near(buf[delay * 4], 0, 1e-6, "no feedback -> single echo");

		fx.reset();
		fx.setParams(0, 1); // フィードバック90%
		buf = new float[2 * 2048];
		buf[0] = 1f;
		fx.process(buf, 0, 2048);
		near(buf[delay * 4], AudioEffect.Delay.WET * 0.9, 1e-5, "feedback repeats echo");
	}

	private static void fadeInOutAndReturnToBypass() {
		EffectSlot slot = new EffectSlot(2);
		EffectSettings on = settings(new boolean[] { true }, new int[] { EffectType.CHORUS.ordinal() }, new int[] { 0 });
		Random random = new Random(5);
		int fadeFrames = (int) Math.ceil(EffectSlot.FADE_SECONDS * RATE);
		slot.update(on, 0, RATE);
		check(slot.isRunning(), "running after enable");
		slot.process(noise(random, BLOCK * 2), BLOCK);
		check(slot.getFade() > 0 && slot.getFade() < 1, "fading in");
		for (int i = 0; i * BLOCK < fadeFrames; i++) {
			slot.update(on, 0, RATE);
			slot.process(noise(random, BLOCK * 2), BLOCK);
		}
		near(slot.getFade(), 1, 0, "fully on after fade");

		slot.update(EffectSettings.NONE, 0, RATE);
		for (int i = 0; i * BLOCK <= fadeFrames; i++) {
			slot.update(EffectSettings.NONE, 0, RATE);
			slot.process(noise(random, BLOCK * 2), BLOCK);
		}
		near(slot.getFade(), 0, 0, "fully off after fade");
		slot.update(EffectSettings.NONE, 0, RATE);
		check(!slot.isRunning(), "idle after fade out");
		float[] input = noise(random, BLOCK * 2);
		float[] buf = input.clone();
		slot.process(buf, BLOCK);
		assertSame(input, buf, "bypass after disable");
	}

	private static void typeChangeCrossesZero() {
		EffectSlot slot = new EffectSlot(2);
		EffectSettings reverb = settings(new boolean[] { true }, new int[] { EffectType.REVERB.ordinal() }, new int[] { 0 });
		EffectSettings delayKey = settings(new boolean[] { true }, new int[] { EffectType.DELAY.ordinal() }, new int[] { 1 });
		Random random = new Random(6);
		for (int i = 0; i < 10; i++) {
			slot.update(reverb, 0, RATE);
			slot.process(noise(random, BLOCK * 2), BLOCK);
		}
		check(slot.getType() == EffectType.REVERB && slot.getFade() == 1, "reverb on");
		boolean sawZero = false;
		for (int i = 0; i < 10; i++) {
			slot.update(delayKey, 0, RATE);
			if (slot.getType() == EffectType.REVERB) {
				check(slot.getTarget() == EffectTarget.MASTER, "old target kept while fading out");
			}
			slot.process(noise(random, BLOCK * 2), BLOCK);
			sawZero |= slot.getFade() == 0;
		}
		check(sawZero, "fade passes zero when switching type");
		check(slot.getType() == EffectType.DELAY && slot.getTarget() == EffectTarget.KEY && slot.getFade() == 1,
				"switched to delay on KEY");
	}

	private static void parameterChangeIsSmoothed() {
		// LPFのカットオフを最小→最大に飛ばしても、1ブロック内の出力の跳びが小さい
		EffectSlot slot = new EffectSlot(2);
		int[] low = { 0, 0 };
		int[] high = { 100, 0 };
		EffectSettings a = EffectSettings.of(new boolean[] { true }, new int[] { EffectType.LOWPASS.ordinal() }, null, low);
		EffectSettings b = EffectSettings.of(new boolean[] { true }, new int[] { EffectType.LOWPASS.ordinal() }, null, high);
		float[] tone = sine(3000, 0.5, BLOCK);
		for (int i = 0; i < 20; i++) {
			slot.update(a, 0, RATE);
			slot.process(tone.clone(), BLOCK);
		}
		slot.update(b, 0, RATE);
		float[] buf = tone.clone();
		slot.process(buf, BLOCK);
		// 3kHzは100Hz LPFでほぼ消える。即座に切り替わると最初のブロックで振幅0.5近くまで戻る
		double firstChunkPeak = 0;
		for (int i = 0; i < EffectSlot.CHUNK_FRAMES * 2; i++) firstChunkPeak = Math.max(firstChunkPeak, Math.abs(buf[i]));
		check(firstChunkPeak < 0.1, "cutoff change is smoothed (peak " + firstChunkPeak + ")");
	}

	private static void limiterBoundsAndReleases() {
		OutputLimiter limiter = new OutputLimiter(2);
		float[] loud = sine(100, 2.0, BLOCK);
		limiter.process(loud, BLOCK, RATE);
		for (float v : loud) check(Math.abs(v) <= OutputLimiter.CEILING + 1e-6f, "limited " + v);
		check(!limiter.isIdle(), "gain reduced");
		boolean idle = false;
		for (int i = 0; i < 200 && !idle; i++) {
			limiter.process(new float[BLOCK * 2], BLOCK, RATE);
			idle = limiter.isIdle();
		}
		check(idle, "gain returns to exactly 1");
		float[] quiet = sine(100, 0.5, BLOCK);
		float[] copy = quiet.clone();
		limiter.process(copy, BLOCK, RATE);
		assertSame(quiet, copy, "limiter is transparent below ceiling");
	}

	private static void zeroMixIsDry() {
		float[] input = noise(new Random(7), BLOCK * 2);
		for (EffectType type : new EffectType[] { EffectType.DISTORTION, EffectType.REVERB }) {
			AudioEffect fx = AudioEffect.create(type);
			fx.prepare(RATE, 2);
			fx.setParams(1, 0);
			float[] buf = input.clone();
			fx.process(buf, 0, BLOCK);
			assertSame(input, buf, type + " with 0% mix is dry");
		}
	}

	// ---- settings ----

	private static void settingsSanitize() {
		EffectSettings s = EffectSettings.of(new boolean[] { true, true, true, true }, new int[] { 99, -1, 7 },
				new int[] { 5 }, new int[] { 150, -3, 42 });
		check(s.getType(0) == EffectType.NONE && s.getType(1) == EffectType.NONE && s.getType(2) == EffectType.DISTORTION,
				"types clamped");
		check(s.getTarget(0) == EffectTarget.MASTER && s.getTarget(2) == EffectTarget.MASTER, "targets clamped");
		check(s.getParam(0, 0) == 100 && s.getParam(0, 1) == 0 && s.getParam(1, 0) == 42
				&& s.getParam(2, 1) == EffectSettings.DEFAULT_PARAM, "params clamped / defaulted");
		check(!s.isActive(0) && s.isActive(2), "active requires type");
		check(!EffectSettings.NONE.isAnyActive(), "NONE is inactive");
		check(EffectType.of(3) == EffectType.LOWPASS && EffectTarget.of(2) == EffectTarget.BGM, "LR2 order");
	}

	private static void configRoundTrip() {
		AudioConfig config = new AudioConfig();
		check(!config.getEffectSettings().isAnyActive(), "default is off");
		config.setEffectEnabled(1, true);
		config.setEffectType(1, EffectType.FLANGER.ordinal());
		config.setEffectTarget(1, EffectTarget.BGM.ordinal());
		config.setEffectParam(1, 1, 77);
		Json json = new Json(JsonWriter.OutputType.json);
		AudioConfig restored = json.fromJson(AudioConfig.class, json.toJson(config));
		restored.validate();
		check(restored.getEffectSettings().equals(config.getEffectSettings()), "FX survives JSON round trip");
		check(restored.getEffectSettings().getType(1) == EffectType.FLANGER && restored.getEffectParam(1, 1) == 77,
				"FX values restored");

		AudioConfig legacy = json.fromJson(AudioConfig.class, "{\"keyvolume\":0.4}");
		legacy.validate();
		check(!legacy.getEffectSettings().isAnyActive() && legacy.getEffectParam(2, 1) == EffectSettings.DEFAULT_PARAM,
				"old config without FX fields loads as off");
		AudioConfig broken = json.fromJson(AudioConfig.class,
				"{\"effectEnabled\":[true],\"effectType\":[42,2],\"effectTarget\":[9],\"effectParam\":[500]}");
		broken.validate();
		check(broken.getEffectType(0) == 0 && broken.getEffectType(1) == 2 && broken.getEffectTarget(0) == 0
				&& broken.getEffectParam(0, 0) == 100 && broken.getEffectType().length == EffectSettings.SLOTS,
				"broken FX arrays are repaired");
	}

	private static void control() {
		AudioConfig config = new AudioConfig();
		Recorder recorder = new Recorder();
		AudioDriver driver = recorder.proxy();
		EffectControl.cycleType(config, driver, 0, 1);
		check(config.getEffectType(0) == EffectType.REVERB.ordinal() && recorder.count == 1, "cycle type forward");
		EffectControl.cycleType(config, driver, 0, -1);
		EffectControl.cycleType(config, driver, 0, -1);
		check(config.getEffectType(0) == EffectType.DISTORTION.ordinal(), "cycle type wraps backwards");
		EffectControl.cycleTarget(config, driver, 2, 1);
		EffectControl.cycleTarget(config, driver, 2, 1);
		EffectControl.cycleTarget(config, driver, 2, 1);
		check(config.getEffectTarget(2) == EffectTarget.MASTER.ordinal(), "cycle target wraps");
		EffectControl.toggle(config, driver, 1);
		check(config.isEffectEnabled(1) && recorder.last.isEnabled(1), "toggle reaches driver");
		int before = recorder.count;
		EffectControl.setParam(config, driver, 1, 0, EffectSettings.DEFAULT_PARAM);
		check(recorder.count == before, "unchanged param is not re-applied");
		EffectControl.setParam(config, driver, 1, 0, 250);
		check(config.getEffectParam(1, 0) == 100 && recorder.last.getParam(1, 0) == 100, "param clamped and applied");
		EffectControl.setParam(config, driver, 5, 0, 10);
		EffectControl.toggle(config, driver, -1);
		check(recorder.count == before + 1, "invalid slot ignored");
		check(EffectControl.rateToParam(0.5f) == 50 && EffectControl.rateToParam(2f) == 100
				&& EffectControl.rateToParam(Float.NaN) == EffectSettings.DEFAULT_PARAM, "rateToParam");
		near(EffectControl.paramToRate(25), 0.25, 1e-6, "paramToRate");
	}

	private static void measureCost() {
		// 3スロットすべてリバーブ(最も重い)、MASTER EQ 全バンド、1024フレーム
		AudioMixer mixer = new AudioMixer(8, 2);
		float[] samples = noise(new Random(8), RATE * 2);
		PCM pcm = new FloatPCM(2, RATE, 0, samples.length, samples);
		mixer.put(pcm, 0, 0.5f, 1f, true, AudioBus.KEY);
		mixer.put(pcm, 1, 0.5f, 1f, true, AudioBus.BG);
		mixer.setEffects(EffectSettings.of(new boolean[] { true, true, true }, new int[] { 1, 1, 1 },
				new int[] { 0, 1, 2 }, null));
		mixer.setMasterEqualizer(EqualizerSettings.of(true, new float[] { 3, -3, 3, -3, 3, -3, 3 }));
		float[] out = new float[1024 * 2];
		for (int i = 0; i < 500; i++) mixer.mix(out, 1024, 1f, RATE);
		long start = System.nanoTime();
		int runs = 500;
		for (int i = 0; i < runs; i++) mixer.mix(out, 1024, 1f, RATE);
		double us = (System.nanoTime() - start) / 1000.0 / runs;
		double budget = 1024.0 / RATE * 1e6;
		System.out.printf("EffectTest: 3x reverb + EQ, 1024 frames: %.1f us (%.2f%% of %.0f us)%n", us, us / budget * 100, budget);
	}

	// ---- helpers ----

	private static EffectSettings settings(boolean[] enabled, int[] types, int[] targets) {
		return EffectSettings.of(enabled, types, targets, null);
	}

	/** 1入力を指定バスで鳴らしてレンダリングする。settings が null ならFXなし */
	private static float[] render(EffectSettings settings, PCM pcm, AudioBus bus, int rate, int blocks) {
		AudioMixer mixer = new AudioMixer(4, 2);
		if (settings != null) mixer.setEffects(settings);
		mixer.put(pcm, 0, 1f, 1f, false, bus);
		float[] all = new float[blocks * BLOCK * 2];
		float[] out = new float[BLOCK * 2];
		for (int b = 0; b < blocks; b++) {
			mixer.mix(out, BLOCK, 1f, rate);
			System.arraycopy(out, 0, all, b * BLOCK * 2, out.length);
		}
		return all;
	}

	private static double effectGainDb(EffectType type, int p0, int p1, double freq) {
		AudioEffect fx = AudioEffect.create(type);
		fx.prepare(RATE, 2);
		fx.setParams(p0 / 100.0, p1 / 100.0);
		int frames = RATE / 2;
		float[] input = sine(freq, 0.1, frames);
		float[] buf = input.clone();
		fx.process(buf, 0, frames);
		int skip = RATE / 4;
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

	private static boolean same(float[] a, float[] b) {
		for (int i = 0; i < a.length; i++) {
			if (Float.floatToRawIntBits(a[i]) != Float.floatToRawIntBits(b[i])) return false;
		}
		return true;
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

	/** setEffects だけを記録するドライバ */
	private static final class Recorder {
		int count;
		EffectSettings last = EffectSettings.NONE;

		AudioDriver proxy() {
			return (AudioDriver) java.lang.reflect.Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
					new Class<?>[] { AudioDriver.class }, (proxy, method, arguments) -> {
						if (method.getName().equals("setEffects")) {
							count++;
							last = (EffectSettings) arguments[0];
						}
						return null;
					});
		}
	}
}

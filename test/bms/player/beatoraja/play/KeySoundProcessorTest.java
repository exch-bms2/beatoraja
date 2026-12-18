package bms.player.beatoraja.play;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.model.Note;
import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.skin.SkinProperty;

/**
 * BGM レーンの音が譜面どおりの時刻に鳴り、最後の音のあとすぐ終わることを確かめる。
 *
 * BGM lane sounds play on time at any play speed, between frames too, and the thread ends after the last sound.
 */
public final class KeySoundProcessorTest {

	private KeySoundProcessorTest() {
	}

	public static void main(String[] args) throws Exception {
		timeBetweenFrames();
		waitFollowsPlaySpeed();
		BMSModel model = chart();
		for (int speed : new int[] { 100, 300 }) {
			playsOnTimeAndEnds(model, speed);
		}
		System.out.println("KeySoundProcessorTest passed");
	}

	private static void timeBetweenFrames() {
		// 描画は 1.000s、今は 1.016s。 / The last frame was at 1.000 s; it is now 1.016 s.
		check(KeySoundProcessor.chartTime(1_016_000, 1_000_000, 0, 100) == 1_016_000,
				"The time since the last frame counts: BGM is not held until the next frame");
		check(KeySoundProcessor.chartTime(1_016_000, 1_000_000, 200_000, 100) == 816_000, "The play timer start is subtracted");
		check(KeySoundProcessor.chartTime(1_016_000, 1_000_000, 0, 300) == 1_048_000,
				"At 300% the time since the last frame runs three times as fast");
		check(KeySoundProcessor.chartTime(1_016_000, 1_000_000, 0, 25) == 1_004_000, "At 25% it runs at a quarter");
	}

	private static void waitFollowsPlaySpeed() {
		check(KeySoundProcessor.realMicros(2_000_000, 100) == 2_000_000, "At 100% chart and real time are equal");
		check(KeySoundProcessor.realMicros(2_000_000, 300) == 666_666, "At 300% two chart seconds pass in 0.67 s");
		check(KeySoundProcessor.realMicros(2_000_000, 25) == 8_000_000, "At 25% two chart seconds take 8 s");
	}

	/** 実際のスレッドで確かめる。遅い CI でも通るように、ずれの許容は広めにとる / Real thread, with room for slow CI machines */
	private static void playsOnTimeAndEnds(BMSModel model, int speed) throws Exception {
		var timer = new TimerManager();
		timer.setMainState(null);
		var main = KeyboardQueueTestSupport.allocate(MainController.class);
		var config = new Config();
		config.setAudioConfig(new AudioConfig());
		var resource = new PlayerResource(null, config, new PlayerConfig());
		final long[] start = new long[1];
		List<long[]> plays = Collections.synchronizedList(new ArrayList<>());
		AudioDriver audio = (AudioDriver) java.lang.reflect.Proxy.newProxyInstance(AudioDriver.class.getClassLoader(),
				new Class<?>[] { AudioDriver.class }, (proxy, method, arguments) -> {
					if (method.getName().equals("play") && arguments != null && arguments.length == 4 && arguments[0] instanceof Note note) {
						long chart = (System.nanoTime() - start[0]) / 1000 * speed / 100;
						plays.add(new long[] { note.getMicroTime(), chart, System.nanoTime() });
					}
					if (method.isDefault()) return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, arguments);
					return method.getReturnType() == boolean.class ? false : method.getReturnType() == float.class ? 1f : null;
				});
		KeyboardQueueTestSupport.set(main, MainController.class, "audio", audio);
		var player = KeyboardQueueTestSupport.allocate(BMSPlayer.class);
		KeyboardQueueTestSupport.set(player, MainState.class, "main", main);
		KeyboardQueueTestSupport.set(player, MainState.class, "timer", timer);
		KeyboardQueueTestSupport.set(player, MainState.class, "resource", resource);
		KeyboardQueueTestSupport.set(player, BMSPlayer.class, "playspeed", speed);

		var sounds = new KeySoundProcessor(player);
		timer.update();
		start[0] = System.nanoTime();
		timer.setMicroTimer(SkinProperty.TIMER_PLAY, timer.getNowMicroTime());
		sounds.startBGPlay(model, 0);
		var field = KeySoundProcessor.class.getDeclaredField("autoThread");
		field.setAccessible(true);
		Thread thread = (Thread) field.get(sounds);

		// 60fps の描画と同じく、16ms ごとにタイマーを進める。 / Advances the timer every 16 ms, like 60 fps rendering.
		long previous = timer.getNowMicroTime();
		long deadline = System.nanoTime() + 20_000_000_000L;
		while (thread.isAlive() && System.nanoTime() < deadline) {
			Thread.sleep(16);
			timer.update();
			long now = timer.getNowMicroTime();
			timer.setMicroTimer(SkinProperty.TIMER_PLAY,
					timer.getMicroTimer(SkinProperty.TIMER_PLAY) + (now - previous) * (100 - speed) / 100);
			previous = now;
		}
		long ended = System.nanoTime();
		check(plays.size() == 5, "Every BGM sound plays at " + speed + "%: " + plays.size());
		// 遅い CI では 1 音だけ大きく遅れることがあるので、中央値で判定する。直す前は 300% で毎回約 1 秒遅れていた。
		// A slow CI machine may stall one sound, so the median is checked; before the fix every sound was ~1 s late at 300%.
		long[] late = new long[plays.size()];
		for (int i = 0; i < late.length; i++) {
			late[i] = (plays.get(i)[1] - plays.get(i)[0]) / 1000;
			check(late[i] > -5, "BGM does not play early at " + speed + "%: " + late[i] + " ms");
		}
		long[] sorted = late.clone();
		java.util.Arrays.sort(sorted);
		check(sorted[sorted.length / 2] < 150,
				"BGM plays on time at " + speed + "%: ms late in chart time " + java.util.Arrays.toString(late));
		long afterLast = (ended - plays.get(plays.size() - 1)[2]) / 1_000_000;
		check(afterLast < 2500, "The thread ends soon after the last sound, not 5 s later: " + afterLast + " ms");
	}

	/** 0.5 秒おきに BGM が 5 つ / Five BGM sounds, half a second apart */
	private static BMSModel chart() {
		StringBuilder bms = new StringBuilder("#PLAYER 1\n#BPM 240\n#TOTAL 100\n#WAV01 a.wav\n");
		for (int measure = 1; measure <= 5; measure++) {
			bms.append(String.format("#%03d01:01\n", measure));
		}
		return new BMSDecoder().decode(bms.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), "bg.bms", false, new int[0]);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

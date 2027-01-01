package bms.player.beatoraja.audio;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import bms.model.BMSModel;
import bms.model.ChartDecoder;
import bms.model.ChartInformation;
import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import com.badlogic.gdx.Audio;
import com.badlogic.gdx.audio.AudioDevice;
import com.badlogic.gdx.utils.GdxNativesLoader;

/** Loads a chart that cuts its notes out of one sound file. No audio device is opened. */
public final class SlicedSoundTest {
	private static final int SAMPLE_RATE = 44100;

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		Path root = Files.createTempDirectory("beatoraja-slices-");
		try {
			// At 120 BPM and a resolution of 240, 240 pulses last 0.5 seconds. The sound lasts 1 second.
			Files.write(root.resolve("short.wav"), wav(SAMPLE_RATE));
			sliceAfterTheEnd(root);
			missingSound(root);
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("SlicedSoundTest passed (slice after the end of the sound, missing sound)");
	}

	/** One slice that starts after the end of the sound must not silence the notes behind it. */
	private static void sliceAfterTheEnd(Path root) throws Exception {
		var model = chart(root, "short.wav");
		var driver = new Driver();
		driver.setModel(model);
		var starts = new ArrayList<Long>();
		for (var slice : slices(driver)) {
			check(slice.wav != null, "A loaded slice has a sound");
			starts.add(slice.starttime);
		}
		check(starts.equals(List.of(0L, 500_000L, 0L, 250_000L)), "Every slice inside the sound is loaded : " + starts);
		check(driver.getProgress() == 1f, "Loading finishes");
	}

	/** A file that cannot be read is tried once, not once for each slice. */
	private static void missingSound(Path root) throws Exception {
		var model = chart(root, "missing.wav");
		var failures = new AtomicInteger();
		var handler = new Handler() {
			@Override public void publish(LogRecord record) {
				if (record.getMessage().startsWith("音源ファイル読み込み失敗")) failures.incrementAndGet();
			}
			@Override public void flush() {}
			@Override public void close() {}
		};
		var driver = new Driver();
		Logger.getGlobal().addHandler(handler);
		try {
			driver.setModel(model);
		} finally {
			Logger.getGlobal().removeHandler(handler);
		}
		check(slices(driver).length == 0, "A missing sound has no slices");
		check(failures.get() == 1, "A missing sound is tried once : " + failures.get());
	}

	@SuppressWarnings("unchecked")
	private static AbstractAudioDriver.SliceWav<PCM>[] slices(Driver driver) throws Exception {
		return ((AbstractAudioDriver.SliceWav<PCM>[][]) KeyboardQueueTestSupport.get(driver, AbstractAudioDriver.class, "slicesound"))[0];
	}

	/**
	 * Plays the sound from its start until 0.5 and 2 seconds, where the last slice is already after the end,
	 * then starts it again with shorter slices.
	 */
	private static BMSModel chart(Path root, String sound) throws Exception {
		Path file = root.resolve(sound + ".bmson");
		Files.writeString(file, """
				{"version":"1.0.0","info":{"title":"slices","init_bpm":120,"resolution":240,"judge_rank":100,"total":100,"mode_hint":"beat-7k"},
				"lines":[{"y":0},{"y":960},{"y":1920}],"bpm_events":[],"stop_events":[],
				"sound_channels":[{"name":"%s","notes":[
				{"x":1,"y":0,"l":0,"c":false},{"x":2,"y":240,"l":0,"c":true},{"x":3,"y":960,"l":0,"c":true},
				{"x":1,"y":1200,"l":0,"c":false},{"x":2,"y":1320,"l":0,"c":true},{"x":3,"y":1440,"l":0,"c":false}]}],
				"bga":{"bga_header":[],"bga_events":[],"layer_events":[],"poor_events":[]}}
				""".formatted(sound));
		return ChartDecoder.getDecoder(file).decode(new ChartInformation(file, 0, null));
	}

	private static byte[] wav(int frames) throws Exception {
		var data = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN);
		data.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + frames * 4).put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
		data.putInt(16).putShort((short) 1).putShort((short) 2).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 4).putShort((short) 4).putShort((short) 16);
		data.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(frames * 4);
		for (int i = 0; i < frames * 2; i++) data.putShort((short) 1000);
		var out = new ByteArrayOutputStream();
		out.write(data.array());
		return out.toByteArray();
	}

	private static final class Driver extends GdxAudioDeviceDriver {
		Driver() {
			super(config(), audio(), task -> new Thread(task) {
				@Override public synchronized void start() {
					// Nothing is played here.
				}
			});
		}
	}

	private static Config config() {
		var config = new Config();
		config.setAudioConfig(new AudioConfig());
		return config;
	}

	private static Audio audio() {
		var device = proxy(AudioDevice.class, null);
		return proxy(Audio.class, device);
	}

	private static <T> T proxy(Class<T> type, Object value) {
		return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, values) -> {
			if (method.getReturnType().isInstance(value)) return value;
			if (method.getReturnType() == boolean.class) return false;
			if (method.getReturnType() == int.class) return 0;
			return null;
		}));
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}

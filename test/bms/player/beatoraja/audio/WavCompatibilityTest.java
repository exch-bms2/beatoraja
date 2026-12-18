package bms.player.beatoraja.audio;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import bms.player.beatoraja.TestFiles;

import com.badlogic.gdx.utils.GdxNativesLoader;

/** Loads generated WAV variants and compares the decoded samples, without audio hardware. */
public final class WavCompatibilityTest {
	private static final int FRAMES = 4000;
	private static final int PCM_FORMAT = 1, FLOAT_FORMAT = 3;

	private WavCompatibilityTest() {
	}

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		Path root = Files.createTempDirectory("beatoraja-wav-");
		try {
			for (boolean extensible : new boolean[] { false, true }) {
				for (int channels = 1; channels <= 2; channels++) {
					for (int bits : new int[] { 8, 16, 24, 32 }) {
						verify(root, PCM_FORMAT, bits, channels, extensible, -1, true);
					}
					verify(root, FLOAT_FORMAT, 32, channels, extensible, -1, true);
				}
			}
			// A chunk of even or odd size before the samples; some writers leave the padding byte out.
			for (int chunk : new int[] { 0, 1, 26, 27 }) {
				verify(root, PCM_FORMAT, 16, 2, false, chunk, true);
				verify(root, PCM_FORMAT, 16, 2, false, chunk, false);
			}
			Path unsupported = root.resolve("adpcm.wav");
			Files.write(unsupported, wav(2, 16, 2, true, -1, true));
			check(PCM.load(unsupported, null) == null, "An unsupported type inside an extensible header is still refused");
			loudFloatForOpenAL();
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("WavCompatibilityTest passed (8/16/24/32 bit, float, extensible, odd chunks)");
	}

	/**
	 * OpenAL へ渡す 16 bit WAV に直すとき、1 を超える float の値は折り返さず上限で止める。
	 * Float samples beyond full scale are clamped, not wrapped into noise, when handed to OpenAL as 16 bit.
	 */
	private static void loudFloatForOpenAL() throws Exception {
		float[] samples = { 1.0f, 1.1f, 1.5f, -1.1f, -1.5f, 0.5f, Float.NaN };
		short[] expected = { Short.MAX_VALUE, Short.MAX_VALUE, Short.MAX_VALUE, -Short.MAX_VALUE, -Short.MAX_VALUE, 16383, 0 };
		try (var input = new GdxSoundDriver.WavFileInputStream(new FloatPCM(1, 44100, 0, samples.length, samples))) {
			check(input.skip(44) == 44, "WAV header");
			for (int i = 0; i < samples.length; i++) {
				int low = input.read(), high = input.read();
				short value = (short) (low | high << 8);
				check(value == expected[i], "Float " + samples[i] + " becomes " + expected[i] + ", got " + value);
			}
		}
	}

	private static void verify(Path root, int format, int bits, int channels, boolean extensible, int chunk, boolean padded) throws Exception {
		String name = "format " + format + ", " + bits + " bit, " + channels + " ch, extensible " + extensible
				+ ", chunk " + chunk + ", padded " + padded;
		Path file = root.resolve("sample.wav");
		Files.write(file, wav(format, bits, channels, extensible, chunk, padded));
		PCM<?> pcm = PCM.load(file, null);
		check(pcm != null, "Loads " + name);
		check(pcm.channels == channels && pcm.sampleRate == 44100 && pcm.len == FRAMES * channels, "Length and format of " + name);
		var mixer = new AudioMixer(1, 2);
		mixer.put(pcm, 0, 1f, 1f, false, AudioBus.KEY);
		float[] mixed = new float[FRAMES * 2];
		mixer.mix(mixed, FRAMES, 1f);
		double tolerance = bits == 8 ? 0.02 : 0.001;
		for (int i = 0; i < FRAMES - 1; i++) {
			check(Math.abs(mixed[i * 2] - sample(i)) < tolerance,
					"Sample " + i + " of " + name + " is " + mixed[i * 2] + ", not " + sample(i));
		}
	}

	/** Never silent at the end, because trailing silence is cut off. */
	private static double sample(int frame) {
		return Math.cos((frame - FRAMES + 1) * 2 * Math.PI * 440 / 44100) * 0.5;
	}

	private static byte[] wav(int format, int bits, int channels, boolean extensible, int chunk, boolean padded) throws Exception {
		var data = little(FRAMES * channels * bits / 8);
		for (int i = 0; i < FRAMES; i++) {
			double s = sample(i);
			for (int c = 0; c < channels; c++) {
				if (format == FLOAT_FORMAT) {
					data.putFloat((float) s);
				} else {
					switch (bits) {
						case 8 -> data.put((byte) (128 + s * 127));
						case 16 -> data.putShort((short) (s * Short.MAX_VALUE));
						case 24 -> {
							int v = (int) (s * 0x7fffff);
							data.put((byte) v).put((byte) (v >> 8)).put((byte) (v >> 16));
						}
						default -> data.putInt((int) (s * Integer.MAX_VALUE));
					}
				}
			}
		}
		int block = channels * bits / 8;
		var fmt = little(extensible ? 40 : 16).putShort((short) (extensible ? 0xFFFE : format)).putShort((short) channels)
				.putInt(44100).putInt(44100 * block).putShort((short) block).putShort((short) bits);
		if (extensible) {
			fmt.putShort((short) 22).putShort((short) bits).putInt(channels == 1 ? 4 : 3).putShort((short) format)
					.put(new byte[] { 0, 0, 0, 0, 0x10, 0, (byte) 0x80, 0, 0, (byte) 0xAA, 0, 0x38, (byte) 0x9B, 0x71 });
		}
		var body = new ByteArrayOutputStream();
		body.write("WAVE".getBytes());
		chunk(body, "fmt ", fmt.array(), true);
		if (chunk >= 0) {
			chunk(body, "LIST", new byte[chunk], padded);
		}
		chunk(body, "data", data.array(), true);
		var out = new ByteArrayOutputStream();
		chunk(out, "RIFF", body.toByteArray(), true);
		return out.toByteArray();
	}

	private static void chunk(ByteArrayOutputStream out, String id, byte[] content, boolean padded) throws Exception {
		out.write(id.getBytes());
		out.write(little(4).putInt(content.length).array());
		out.write(content);
		if (padded && (content.length & 1) != 0) {
			out.write(0);
		}
	}

	private static ByteBuffer little(int size) {
		return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

package bms.player.beatoraja.audio;

/**
 * オフラインの PCM タイムストレッチ処理(WSOLA)。ピッチを変えずに長さを 1 / rate 倍にする。
 * <p>
 * 全チャンネルに同じつなぎ目を使うので、左右の音がずれたり入れ替わったりしない。
 * 音の頭はそのまま残し、音を途中で切らない。
 * <p>
 * Offline pitch-preserving time stretch (WSOLA): the length becomes 1 / rate.
 * Every channel uses the same splice points, so stereo stays in place; the attack is kept and the sound is never cut short.
 *
 * @author souki202
 */
public final class TimeStretchProcessor {

	/** つなぐ区間の長さ(ms) / Length of each copied sequence */
	static final int SEQUENCE_MS = 82;
	/** つなぎ目を探す幅(ms) / Width of the search for the best splice */
	static final int SEEK_MS = 28;
	/** クロスフェードの長さ(ms) / Cross-fade length */
	static final int OVERLAP_MS = 12;

	private TimeStretchProcessor() {}

	public static PCM<?> stretch(PCM<?> pcm, float rate) {
		if (pcm == null || !(rate > 0f) || rate == 1f || pcm.channels <= 0 || pcm.sampleRate <= 0) {
			return pcm;
		}
		final float[] samples = toFloatArray(pcm);
		if (samples.length < pcm.channels) {
			return pcm;
		}
		final float[] stretched = stretch(samples, pcm.channels, pcm.sampleRate, rate);
		// クリッピング回避のため FloatPCM で保持する。 / Kept as float so nothing clips here.
		return new FloatPCM(pcm.channels, pcm.sampleRate, 0, stretched.length, stretched);
	}

	/**
	 * インターリーブされたサンプルを伸縮する。
	 *
	 * @param src インターリーブされたサンプル / interleaved samples
	 * @param tempo 再生速度。2 なら半分の長さ / playback speed; 2 halves the length
	 */
	static float[] stretch(float[] src, int channels, int sampleRate, double tempo) {
		final int frames = src.length / channels;
		final int sequence = Math.max(8, frames(sampleRate, SEQUENCE_MS));
		final int overlap = Math.max(2, Math.min(frames(sampleRate, OVERLAP_MS), sequence / 4));
		final int seek = Math.max(1, frames(sampleRate, SEEK_MS));
		final int hop = sequence - overlap;
		final double skip = tempo * hop;

		final float[] mono = new float[frames];
		for (int i = 0; i < frames; i++) {
			float sum = 0;
			for (int c = 0; c < channels; c++) {
				sum += src[i * channels + c];
			}
			mono[i] = sum;
		}

		final int steps = (int) Math.ceil(frames / skip) + 1;
		final long size = ((long) steps * hop + overlap) * channels;
		if (size > Integer.MAX_VALUE - 8) {
			throw new IllegalArgumentException("Sound too long to stretch: " + frames + " frames");
		}
		final float[] out = new float[(int) size];
		final float[] mid = new float[overlap * channels];
		final float[] reference = new float[overlap];
		int written = 0;
		// 写す区間の中央が時間どおりの位置になるようにずらす。音の位置のずれが最大でも半分になる。
		// Shifts each sequence so its middle, not its start, lands on the nominal time: halves the worst timing error.
		final double centre = sequence / 2.0 * (tempo - 1);
		for (int step = 0; step < steps; step++) {
			final int position = (int) Math.round(step * skip + centre);
			final int start;
			if (step == 0) {
				// 音の頭はクロスフェードせずにそのまま使う。 / The attack is copied as is, without a fade-in.
				start = 0;
				copy(src, channels, frames, start, out, written, overlap);
			} else {
				start = bestStart(mono, reference, position - seek / 2, seek);
				for (int i = 0; i < overlap; i++) {
					final float fadeIn = (float) i / overlap;
					for (int c = 0; c < channels; c++) {
						final float x = sample(src, channels, frames, start + i, c);
						out[(written + i) * channels + c] = mid[i * channels + c] * (1f - fadeIn) + x * fadeIn;
					}
				}
			}
			copy(src, channels, frames, start + overlap, out, written + overlap, hop - overlap);
			copy(src, channels, frames, start + hop, mid, 0, overlap);
			for (int i = 0; i < overlap; i++) {
				// 端ほど軽く重み付けして、つなぎ目の中央で波形を合わせる。 / Weighted toward the middle of the fade.
				float sum = 0;
				for (int c = 0; c < channels; c++) {
					sum += mid[i * channels + c];
				}
				reference[i] = sum * i * (overlap - i);
			}
			written += hop;
		}
		System.arraycopy(mid, 0, out, written * channels, overlap * channels);
		written += overlap;

		// 長さは 1 / tempo 倍。ただし鳴っている音は切らない。 / 1 / tempo of the length, never cutting a sound short.
		int last = -1;
		for (int i = written * channels - 1; i >= 0; i--) {
			if (out[i] != 0f) {
				last = i / channels;
				break;
			}
		}
		final int length = Math.min(written, Math.max((int) Math.round(frames / tempo), last + 1));
		return length * channels == out.length ? out : java.util.Arrays.copyOf(out, length * channels);
	}

	/** つなぎ目の波形がいちばん似ている開始位置 / The start whose waveform matches the previous tail best */
	private static int bestStart(float[] mono, float[] reference, int from, int seek) {
		from = Math.max(0, from);
		final int overlap = reference.length;
		double referenceEnergy = 0;
		for (float r : reference) {
			referenceEnergy += r * r;
		}
		if (referenceEnergy < 1e-12) {
			// 無音のあとは時間どおりの位置を使う。 / After silence, keep the nominal position.
			return from + seek / 2;
		}
		double energy = 0;
		for (int i = 0; i < overlap; i++) {
			final float x = at(mono, from + i);
			energy += x * x;
		}
		int best = from + seek / 2;
		double bestScore = Double.NEGATIVE_INFINITY;
		for (int offset = 0; offset < seek; offset++) {
			final int start = from + offset;
			double correlation = 0;
			for (int i = 1; i < overlap; i++) {
				correlation += reference[i] * at(mono, start + i);
			}
			final double normalized = correlation / Math.sqrt(Math.max(energy, 1e-12) * referenceEnergy);
			final double centre = (double) (2 * offset - seek) / seek;
			final double score = (normalized + 0.1) * (1.0 - 0.25 * centre * centre);
			if (score > bestScore) {
				bestScore = score;
				best = start;
			}
			final float leaving = at(mono, start), entering = at(mono, start + overlap);
			energy = Math.max(0, energy - leaving * leaving + entering * entering);
		}
		return best;
	}

	private static int frames(int sampleRate, int millis) {
		return (int) ((long) sampleRate * millis / 1000);
	}

	private static float at(float[] mono, int frame) {
		return frame >= 0 && frame < mono.length ? mono[frame] : 0f;
	}

	private static float sample(float[] src, int channels, int frames, int frame, int channel) {
		return frame >= 0 && frame < frames ? src[frame * channels + channel] : 0f;
	}

	/** frames フレームを写す。元の範囲外は無音 / Copies frames; outside the source is silence */
	private static void copy(float[] src, int channels, int frames, int from, float[] dst, int to, int count) {
		for (int i = 0; i < count; i++) {
			final int frame = from + i;
			final int target = (to + i) * channels;
			if (frame >= 0 && frame < frames) {
				System.arraycopy(src, frame * channels, dst, target, channels);
			} else {
				java.util.Arrays.fill(dst, target, target + channels, 0f);
			}
		}
	}

	private static float[] toFloatArray(PCM<?> pcm) {
		if (pcm instanceof FloatPCM f) {
			float[] src = f.sample;
			float[] out = new float[f.len];
			System.arraycopy(src, f.start, out, 0, f.len);
			return out;
		} else if (pcm instanceof ShortPCM s) {
			short[] src = s.sample;
			float[] out = new float[s.len];
			for (int i = 0; i < s.len; i++) {
				out[i] = src[s.start + i] / (float) Short.MAX_VALUE;
			}
			return out;
		} else if (pcm instanceof ShortDirectPCM s) {
			java.nio.ByteBuffer src = (java.nio.ByteBuffer) s.sample;
			float[] out = new float[s.len];
			for (int i = 0; i < s.len; i++) {
				out[i] = src.getShort((s.start + i) * 2) / (float) Short.MAX_VALUE;
			}
			return out;
		} else if (pcm instanceof BytePCM b) {
			byte[] src = b.sample;
			float[] out = new float[b.len];
			for (int i = 0; i < b.len; i++) {
				out[i] = src[b.start + i] / 128f;
			}
			return out;
		}
		return new float[0];
	}
}

package bms.player.beatoraja.audio;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.logging.Logger;

import org.jflac.FLACDecoder;
import org.jflac.metadata.StreamInfo;

import com.badlogic.gdx.backends.lwjgl3.audio.OggInputStream;
import com.badlogic.gdx.utils.BufferUtils;
import com.badlogic.gdx.utils.StreamUtils;
import com.badlogic.gdx.utils.StreamUtils.OptimizedByteArrayOutputStream;

import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.MP3Decoder;
import javazoom.jl.decoder.OutputBuffer;

/**
 * PCM音源処理用クラス
 * 
 * @author exch
 */
public abstract class PCM<T> {

	protected static final boolean USE_UNSAFE = false;

	/**
	 * チャンネル数
	 */
	public final int channels;
	/**
	 * 音源のサンプリングレート(Hz)
	 */
	public final int sampleRate;
	/**
	 * PCMデータ
	 */
	public final T sample;
	/**
	 * PCMデータ開始位置
	 */
	public final int start;
	/**
	 * PCMデータ長
	 */	
	public final int len;

	PCM(int channels, int sampleRate, int start, int len, T sample) {
		this.channels = channels;
		this.sampleRate = sampleRate;
		this.start = start;
		this.len = len;
		this.sample = sample;
	}

	public static PCM load(Path p, AudioDriver driver) {
		return load(SongResources.fromPath(p), driver);
	}

	/** Loads PCM directly from a song resource without archive-wide extraction. */
	public static PCM load(SongResource resource, AudioDriver driver) {
		try {
			PCMLoader loader = new PCMLoader(driver);
			loader.loadPCM(resource);
			
			PCM pcm = null;
			if(loader.bitsPerSample > 16) {
//				System.out.println("FLOAT");
				pcm = FloatPCM.loadPCM(loader);				
			} else if(loader.bitsPerSample == 16) {
				if(loader.pcm.isDirect()) {
					pcm = ShortDirectPCM.loadPCM(loader);
				} else {
					pcm = ShortPCM.loadPCM(loader);					
				}
			} else {
				pcm = BytePCM.loadPCM(loader);
			}
			
			if(pcm.validate()) {
				return pcm;
			} else {
				Logger.getGlobal().warning("音源の読み込みに失敗しました - file : " + resource.displayPath());
				return null;
			}
		} catch (IOException e) {
			e.printStackTrace();
		}
		
		return null;
	}
	
	public static PCM load(String name, AudioDriver driver) {
		for(Path path : AudioDriver.getPaths(name)) {
			PCM pcm = PCM.load(path,driver);
			if(pcm != null) {
				return pcm;
			}			
		}
		return null;
	}
	
	/**
	 * サンプリングレートを変更したPCMを返す
	 * 
	 * @param sample
	 *            サンプリングレート
	 * @return サンプリングレート変更後のPCM
	 */
	public abstract PCM<T> changeSampleRate(int sample);

	/**
	 * 再生速度を変更したPCMを返す
	 * 
	 * @param rate
	 *            再生速度。基準は1.0
	 * @return 再生速度を変更したPCM
	 */
	public abstract PCM<T> changeFrequency(float rate);
	
	/**
	 * チャンネル数を変更したPCMを返す
	 * 
	 * @param channels
	 *            チャンネル数
	 * @return チャンネル数を変更したPCM
	 */
	public abstract PCM<T> changeChannels(int channels);
	/**
	 * トリミングしたPCMを返す
	 * 
	 * @param starttime
	 *            開始時間(us)
	 * @param duration
	 *            再生時間(us)
	 * @return トリミングしたPCM
	 */
	public abstract PCM<T> slice(long starttime, long duration);
	
	public abstract boolean validate();
	
	protected static ByteBuffer getDirectByteBuffer(int capacity) {
		ByteBuffer result = USE_UNSAFE ? BufferUtils.newUnsafeByteBuffer(capacity) : ByteBuffer.allocateDirect(capacity);
		return result.order(ByteOrder.LITTLE_ENDIAN);
	}

	static class PCMLoader {
		
		ByteBuffer pcm;
		int channels = 0;
		int sampleRate = 0;
		int bitsPerSample = 0;
		
		private final AudioDriver driver;
		
		public PCMLoader(AudioDriver driver) {
			this.driver = driver;
		};
		
		public void loadPCM(Path p) throws IOException {
			loadPCM(SongResources.fromPath(p));
		}

		public void loadPCM(SongResource resource) throws IOException {
			try (InputStream input = resource.openStream()) {
				loadPCM(input, resource.displayPath());
			}
		}

		public void loadPCM(InputStream source, String name) throws IOException {
			// final long time = System.nanoTime();
			pcm = null;

			final String lowerName = name.toLowerCase(Locale.ROOT);
			if (lowerName.endsWith(".wav")) {
				try (WavInputStream input = new WavInputStream(new BufferedInputStream(source))) {
					switch(input.type) {
						case WavInputStream.FORMAT_PCM, WavInputStream.FORMAT_FLOAT -> {
							channels = input.channels;
							sampleRate = input.sampleRate;
							bitsPerSample = input.bitsPerSample;
							
							if(bitsPerSample == 16) {
								pcm = getDirectByteBuffer(input.dataRemaining);
								StreamUtils.copyStream(input, pcm);
							} else {
								OptimizedByteArrayOutputStream output = new OptimizedByteArrayOutputStream(input.dataRemaining);
								StreamUtils.copyStream(input, output);
								pcm = ByteBuffer.wrap(output.getBuffer()).order(ByteOrder.LITTLE_ENDIAN);
								pcm.limit(output.size());
								if(bitsPerSample == 32 && input.type == WavInputStream.FORMAT_PCM) {
									convertIntToFloat(pcm);
								}
							}
						}
						// mp3
						case 85 -> {
							try {
								Bitstream bitstream = new Bitstream(new ByteArrayInputStream(
										StreamUtils.copyStreamToByteArray(input, input.dataRemaining)));
								ByteArrayOutputStream output = new ByteArrayOutputStream(4096);
								MP3Decoder decoder = new MP3Decoder();
								OutputBuffer outputBuffer = null;
								while (true) {
									Header header = bitstream.readFrame();
									if (header == null)
										break;
									if (outputBuffer == null) {
										channels = header.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
										outputBuffer = new OutputBuffer(channels, false);
										decoder.setOutputBuffer(outputBuffer);
										sampleRate = header.getSampleRate();
									}
									try {
										decoder.decodeFrame(header, bitstream);
									} catch (Exception ignored) {
										// JLayer's decoder throws
										// ArrayIndexOutOfBoundsException
										// sometimes!?
									}
									bitstream.closeFrame();
									output.write(outputBuffer.getBuffer(), 0, outputBuffer.reset());
								}
								bitstream.close();
								byte[] bytes = output.toByteArray();
								pcm = getDirectByteBuffer(bytes.length).put(bytes);
								bitsPerSample = 16;
							} catch (BitstreamException e) {
								e.printStackTrace();
							}
						}
					default -> throw new IOException(name + " unsupported WAV format ID : " + input.type);
					}
				} catch (Throwable e) {
					Logger.getGlobal().warning("WAV処理中の例外 - file : " + name + " error : "+ e.getMessage());
				}
			} else if (lowerName.endsWith(".ogg")) {
				// ogg
				try (OggInputStream input = new OggInputStream(new BufferedInputStream(source))) {
					// final long time = System.nanoTime();
					// OptimizedByteArrayOutputStream output = new
					// OptimizedByteArrayOutputStream(4096);
					OptimizedByteArrayOutputStream output = new OptimizedByteArrayOutputStream(input.getLength() * 16);
					byte[] buff = new byte[4096];
					while (!input.atEnd()) {
						int length = input.read(buff);
						if (length == -1)
							break;
						output.write(buff, 0, length);
					}
					
					channels = input.getChannels();
					sampleRate = input.getSampleRate();
					bitsPerSample = 16;
					
					pcm = getDirectByteBuffer(output.size()).put(output.getBuffer(), 0, output.size());
//					System.out.println(name + " - length : " + input.getLength() + " ( " + input.getLength() * 16 + " ) " + " , bytes : " + bytes);
				} catch (Throwable ex) {
				}
			} else if (lowerName.endsWith(".mp3")) {
				// mp3
				try {
					Bitstream bitstream = new Bitstream(new BufferedInputStream(source));
					ByteArrayOutputStream output = new ByteArrayOutputStream(4096);
					MP3Decoder decoder = new MP3Decoder();
					OutputBuffer outputBuffer = null;
					while (true) {
						Header header = bitstream.readFrame();
						if (header == null)
							break;
						if (outputBuffer == null) {
							channels = header.mode() == Header.SINGLE_CHANNEL ? 1 : 2;
							outputBuffer = new OutputBuffer(channels, false);
							decoder.setOutputBuffer(outputBuffer);
							sampleRate = header.getSampleRate();
						}
						try {
							decoder.decodeFrame(header, bitstream);
						} catch (Exception ignored) {
							// JLayer's decoder throws
							// ArrayIndexOutOfBoundsException
							// sometimes!?
						}
						bitstream.closeFrame();
						output.write(outputBuffer.getBuffer(), 0, outputBuffer.reset());
					}
					bitstream.close();
					byte[] bytes = output.toByteArray();
					pcm = getDirectByteBuffer(bytes.length).put(bytes);
					bitsPerSample = 16;
				} catch (Throwable ex) {
				}
			} else if (lowerName.endsWith(".flac")) {
				// flac
				try {
					FLACDecoder input = new FLACDecoder(new BufferedInputStream(source));
					input.readMetadata();
					StreamInfo info = input.getStreamInfo();
					
					channels = info.getChannels();
					sampleRate = info.getSampleRate();
					bitsPerSample = info.getBitsPerSample();
					
					OptimizedByteArrayOutputStream output = new OptimizedByteArrayOutputStream((int)info.getTotalSamples() * 16);
					input.addPCMProcessor(new FlacProcessor(output));
					
					input.decodeFrames();
					
					if(bitsPerSample == 16) {
						pcm = getDirectByteBuffer(output.size()).put(output.getBuffer(), 0, output.size());						
					} else {
						pcm = ByteBuffer.wrap(output.getBuffer()).order(ByteOrder.LITTLE_ENDIAN);
						pcm.limit(output.size());						
					}
				} catch (Throwable ex) {
					ex.printStackTrace();
				}
			}

			if(pcm == null) {
				throw new IOException(name + " : can't convert to PCM");
			}
			// 壊れたヘッダー。0ch や 8bit 未満だと、下の無音除去が終わらない。 / A broken header; 0 channels would loop forever below.
			if(channels <= 0 || bitsPerSample < 8 || sampleRate <= 0) {
				throw new IOException(name + " : invalid format - " + channels + " channels, " + bitsPerSample + " bits, " + sampleRate + " Hz");
			}
			
			int bytes = pcm.limit();
			bytes -= bytes % (channels > 1 ? bitsPerSample / 4 : bitsPerSample / 8);
//			final int orgbytes = bytes;
			while(bytes > channels * bitsPerSample / 8) {
				boolean zero = true;
				for(int i = 0;i < channels * bitsPerSample / 8;i++){
					zero &= (pcm.get(bytes - i - 1) == 0x00);
				}
				if(zero) {
					bytes -= channels * bitsPerSample / 8;
				} else {
					break;
				}
			}
//			if(bytes != orgbytes) {
//				Logger.getGlobal().info("終端の無音データ除外 - " + p.getFileName().toString() + " : " + (orgbytes - bytes) + " bytes");
//			}
			if(bytes < channels * bitsPerSample / 8) {
				throw new IOException(name + " : 0 samples");
			}
			pcm.limit(bytes);
			convertToDriverFormat();
			
//			System.out.println(p.getFileName().toString() + " - " + sampleRate + " Hz, " + bitsPerSample + " bits, " + channels + " channels");
		}

		/** 32bitは以降の処理でfloatとして扱うため、整数のサンプルを変換する。 / Later steps read 32 bits as float. */
		private static void convertIntToFloat(ByteBuffer pcm) {
			for (int i = 0; i + 4 <= pcm.limit(); i += 4) {
				pcm.putFloat(i, pcm.getInt(i) / 2147483648f);
			}
		}

		private void convertToDriverFormat() {
			if (!(driver instanceof AbstractAudioDriver<?> audioDriver)) {
				return;
			}

			int preferredChannels = audioDriver.channels;
			if (preferredChannels != 0 && preferredChannels != channels) {
				pcm = changeChannels(pcm, channels, preferredChannels, bitsPerSample);
				channels = preferredChannels;
			}

			int preferredSampleRate = audioDriver.getSampleRate();
			if (preferredSampleRate != 0 && preferredSampleRate != sampleRate) {
				pcm = changeSampleRate(pcm, channels, sampleRate, preferredSampleRate, bitsPerSample);
				sampleRate = preferredSampleRate;
			}
		}

		private static ByteBuffer changeChannels(ByteBuffer source, int sourceChannels, int targetChannels, int bitsPerSample) {
			int bytesPerSample = bitsPerSample / 8;
			int sourceFrames = source.limit() / (sourceChannels * bytesPerSample);
			ByteBuffer output = allocatePCMBuffer(sourceFrames * targetChannels * bytesPerSample, bitsPerSample);

			for (int frame = 0; frame < sourceFrames; frame++) {
				double sample = readSample(source, frame * sourceChannels, bitsPerSample);
				for (int channel = 0; channel < targetChannels; channel++) {
					writeSample(output, frame * targetChannels + channel, bitsPerSample, sample);
				}
			}
			return output;
		}

		private static ByteBuffer changeSampleRate(ByteBuffer source, int channels, int sourceSampleRate, int targetSampleRate, int bitsPerSample) {
			int bytesPerSample = bitsPerSample / 8;
			int sourceFrames = source.limit() / (channels * bytesPerSample);
			int targetFrames = (int) (((long) sourceFrames) * targetSampleRate / sourceSampleRate);
			ByteBuffer output = allocatePCMBuffer(targetFrames * channels * bytesPerSample, bitsPerSample);

			for (long frame = 0; frame < targetFrames; frame++) {
				long position = frame * sourceSampleRate / targetSampleRate;
				long mod = (frame * sourceSampleRate) % targetSampleRate;
				for (int channel = 0; channel < channels; channel++) {
					double sample = readSample(source, (int) (position * channels + channel), bitsPerSample);
					if (mod != 0 && (int) ((position + 1) * channels + channel) < sourceFrames * channels) {
						double nextSample = readSample(source, (int) ((position + 1) * channels + channel), bitsPerSample);
						sample = (sample * (targetSampleRate - mod) + nextSample * mod) / targetSampleRate;
					}
					writeSample(output, (int) (frame * channels + channel), bitsPerSample, sample);
				}
			}
			return output;
		}

		private static ByteBuffer allocatePCMBuffer(int capacity, int bitsPerSample) {
			return bitsPerSample == 16
					? getDirectByteBuffer(capacity)
					: ByteBuffer.allocate(capacity).order(ByteOrder.LITTLE_ENDIAN);
		}

		private static double readSample(ByteBuffer source, int sampleIndex, int bitsPerSample) {
			int offset = sampleIndex * bitsPerSample / 8;
			return switch (bitsPerSample) {
				case 8 -> (source.get(offset) & 0xff) - 128;
				case 16 -> source.getShort(offset);
				case 24 -> read24BitSample(source, offset);
				case 32 -> source.getFloat(offset);
				default -> 0;
			};
		}

		private static int read24BitSample(ByteBuffer source, int offset) {
			int sample = (source.get(offset) & 0xff) | ((source.get(offset + 1) & 0xff) << 8) | ((source.get(offset + 2) & 0xff) << 16);
			return (sample & 0x800000) != 0 ? sample | 0xff000000 : sample;
		}

		private static void writeSample(ByteBuffer output, int sampleIndex, int bitsPerSample, double sample) {
			int offset = sampleIndex * bitsPerSample / 8;
			switch (bitsPerSample) {
				case 8 -> output.put(offset, (byte) (clamp((int) sample + 128, 0, 255) & 0xff));
				case 16 -> output.putShort(offset, (short) clamp((int) sample, Short.MIN_VALUE, Short.MAX_VALUE));
				case 24 -> write24BitSample(output, offset, clamp((int) sample, -0x800000, 0x7fffff));
				case 32 -> output.putFloat(offset, (float) sample);
				default -> {
				}
			}
		}

		private static void write24BitSample(ByteBuffer output, int offset, int sample) {
			output.put(offset, (byte) (sample & 0xff));
			output.put(offset + 1, (byte) ((sample >>> 8) & 0xff));
			output.put(offset + 2, (byte) ((sample >>> 16) & 0xff));
		}

		private static int clamp(int value, int min, int max) {
			return Math.max(min, Math.min(max, value));
		}
		
	}
	
	/** @author Nathan Sweet */
	private static class WavInputStream extends FilterInputStream {
		static final int FORMAT_PCM = 1;
		static final int FORMAT_FLOAT = 3;
		/** 実際のタイプがfmtチャンクの拡張部分にある形式 / The actual type is in the extension of the fmt chunk */
		private static final int FORMAT_EXTENSIBLE = 0xFFFE;

		private int dataRemaining;
		/** 直前に読み飛ばしたチャンクのサイズが奇数だったか */
		private boolean oddChunkSkipped;
		/**
		 * PCMのタイプ
		 */
		private final int type;
		private final int channels;
		private final int sampleRate;
		/**
		 * 1サンプル当たりのビット数
		 */
		private final int bitsPerSample;		

		WavInputStream(InputStream p) {
			super(p);
			try {
				if (read() != 'R' || read() != 'I' || read() != 'F' || read() != 'F')
					throw new RuntimeException("RIFF header not found: " + p.toString());

				skipFully(4);

				if (read() != 'W' || read() != 'A' || read() != 'V' || read() != 'E')
					throw new RuntimeException("Invalid wave file header: " + p.toString());

				int fmtChunkLength = seekToChunk('f', 'm', 't', ' ');

				final int format = read() & 0xff | (read() & 0xff) << 8;

				channels = read() & 0xff | (read() & 0xff) << 8;

				sampleRate = read() & 0xff | (read() & 0xff) << 8 | (read() & 0xff) << 16 | (read() & 0xff) << 24;

				skipFully(6);

				bitsPerSample = read() & 0xff | (read() & 0xff) << 8;

				if (format == FORMAT_EXTENSIBLE && fmtChunkLength >= 26) {
					// cbSize(2), 有効ビット数(2), チャンネル配置(4)の後のGUIDの先頭2byteがタイプ
					skipFully(8);
					type = read() & 0xff | (read() & 0xff) << 8;
					skipFully(fmtChunkLength - 26);
				} else {
					type = format;
					skipFully(fmtChunkLength - 16);
				}
				oddChunkSkipped = (fmtChunkLength & 1) != 0;

				dataRemaining = seekToChunk('d', 'a', 't', 'a');
			} catch (Throwable ex) {
				StreamUtils.closeQuietly(this);
				throw new RuntimeException("Error reading WAV file: " + p.toString(), ex);
			}
		}

		private int seekToChunk(char c1, char c2, char c3, char c4) throws IOException {
			while (true) {
				int first = read();
				// 奇数サイズのチャンクの後には0が1byte入る。入れていないファイルもある。 / Odd chunks are padded, but not by every writer.
				if (oddChunkSkipped && first == 0) {
					first = read();
				}
				boolean found = first == c1;
				found &= read() == c2;
				found &= read() == c3;
				found &= read() == c4;
				int chunkLength = read() & 0xff | (read() & 0xff) << 8 | (read() & 0xff) << 16 | (read() & 0xff) << 24;
				if (chunkLength == -1)
					throw new IOException("Chunk not found: " + c1 + c2 + c3 + c4);
				if (found)
					return chunkLength;
				skipFully(chunkLength);
				oddChunkSkipped = (chunkLength & 1) != 0;
			}
		}

		private void skipFully(int count) throws IOException {
			while (count > 0) {
				long skipped = in.skip(count);
				if (skipped <= 0)
					throw new EOFException("Unable to skip.");
				count -= skipped;
			}
		}

		public int read(byte[] buffer) throws IOException {
			if (dataRemaining == 0)
				return -1;
			int length = Math.min(super.read(buffer), dataRemaining);
			if (length == -1)
				return -1;
			dataRemaining -= length;
			return length;
		}
	}
}

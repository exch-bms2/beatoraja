package bms.player.beatoraja.audio;

import java.nio.file.Path;
import java.util.logging.Logger;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

import com.badlogic.gdx.Audio;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.AudioDevice;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.song.SongResource;

/**
 * libGDX AudioDeviceドライバ
 *
 * @author exch
 */
public class GdxAudioDeviceDriver extends AbstractAudioDriver<PCM> implements Runnable {

	private final AudioMixer inputs;
	private final short[] buffer;
	private final float[] mixBuffer;
	private final Thread mixer;
	private AudioDevice device;
	private volatile boolean stop;
	private AudioDiagnostics diagnostics;
	private final AtomicBoolean resourcesReleased = new AtomicBoolean();

	public GdxAudioDeviceDriver(Config config) {
		this(config, Gdx.audio, task -> new Thread(task, "GdxAudioDevice Mixer"));
	}

	GdxAudioDeviceDriver(Config config, Audio audio, ThreadFactory threads) {
		super(config.getSongResourceGen());
		AudioConfig audioConfig = config.getAudioConfig();
		setSampleRate(audioConfig.getSampleRate() > 0 ? audioConfig.getSampleRate() : 44100);
		channels = 2;

		if (audio == null) {
			throw new IllegalStateException("GdxAudioDeviceDriver requires libGDX audio to be enabled.");
		}
		device = audio.newAudioDevice(getSampleRate(), channels == 1);
		try {
			channels = device.isMono() ? 1 : 2;
			int framesPerBuffer = getFramesPerBuffer(audioConfig.getDeviceBufferSize());
			buffer = new short[framesPerBuffer * channels];
			mixBuffer = new float[buffer.length];
			inputs = new AudioMixer(audioConfig.getDeviceSimultaneousSources(), channels);
			inputs.setMasterEqualizer(audioConfig.getEqualizerSettings());
			inputs.setEffects(audioConfig.getEffectSettings());

			Logger.getGlobal().info("GdxAudioDevice opened"
					+ " : sampleRate=" + getSampleRate()
					+ ", channels=" + channels
					+ ", deviceClass=" + device.getClass().getName()
					+ ", framesPerBuffer=" + framesPerBuffer
					+ ", simultaneousSources=" + inputs.getSources()
					+ ", latency=" + device.getLatency());
			diagnostics = AudioDiagnostics.createIfEnabled("GdxAudioDevice/" + device.getClass().getSimpleName(),
					audioConfig, getSampleRate(), channels, framesPerBuffer);
			if (diagnostics != null) {
				AudioDiagnostics.openALInfo();
				int latencyFrames = device.getLatency();
				Logger.getGlobal().info("Audio diagnostics AudioDevice : apiLatencyFrames=" + latencyFrames
						+ ", nominalQueueMs=" + AudioDiagnostics.latencyMillis(latencyFrames, getSampleRate())
						+ ", hardwareLatencyMeasured=false");
			}

			mixer = threads.newThread(this);
			mixer.setPriority(Thread.MAX_PRIORITY);
			if (diagnostics != null) diagnostics.start();
			mixer.start();
		} catch (RuntimeException | Error e) {
			stop = true;
			if (diagnostics != null) diagnostics.close();
			try { device.dispose(); }
			catch (Throwable cleanupFailure) { e.addSuppressed(cleanupFailure); }
			throw e;
		}
	}

	private static int getFramesPerBuffer(int configuredFrames) {
		return Math.max(configuredFrames, 1024);
	}

	@Override
	protected PCM getKeySound(Path p) {
		return PCM.load(p.toString(), this);
	}

	@Override
	protected PCM getKeySound(SongResource resource) {
		return PCM.load(resource, this);
	}

	@Override
	protected PCM getKeySound(PCM pcm) {
		return convertToDeviceFormat(pcm);
	}

	@Override
	protected void disposeKeySound(PCM pcm) {
	}

	@Override
	protected void play(PCM pcm, int channel, float volume, float pitch, AudioBus bus) {
		put(pcm, channel, volume, pitch, false, bus);
	}

	@Override
	protected void play(AudioElement<PCM> id, float volume, boolean loop) {
		id.id = put(id.audio, -1, volume, 1.0f, loop, AudioBus.SYSTEM);
	}

	@Override
	protected void setVolume(AudioElement<PCM> id, float volume) {
		inputs.setVolume(id.id, volume);
	}

	private long put(PCM pcm, int channel, float volume, float pitch, boolean loop, AudioBus bus) {
		if (pcm == null || stop) {
			return -1;
		}
		return inputs.put(convertToDeviceFormat(pcm), channel, volume, pitch, loop, bus);
	}

	@Override
	public boolean isEqualizerSupported() {
		return true;
	}

	@Override
	public void setEqualizer(EqualizerSettings settings) {
		inputs.setMasterEqualizer(settings);
	}

	@Override
	public EqualizerSettings getEqualizer() {
		return inputs.getMasterEqualizer();
	}

	@Override
	public boolean isEffectSupported() {
		return true;
	}

	@Override
	public void setEffects(EffectSettings settings) {
		inputs.setEffects(settings);
	}

	@Override
	public EffectSettings getEffects() {
		return inputs.getEffects();
	}

	@Override
	protected boolean isPlaying(PCM pcm) {
		return inputs.isPlaying(pcm);
	}

	@Override
	protected void stop(PCM pcm) {
		inputs.stop(pcm);
	}

	@Override
	protected void stop(PCM pcm, int channel) {
		inputs.stop(pcm, channel);
	}

	@Override
	protected void setVolume(PCM pcm, int channel, float volume) {
		inputs.setVolume(pcm, channel, volume);
	}

	@Override
	public void run() {
		try {
			while (!stop) {
				long started = diagnostics != null ? System.nanoTime() : 0;
				mix();
				if (stop) break;
				long writeStarted = diagnostics != null ? System.nanoTime() : 0;
				boolean returned = false;
				try {
					device.writeSamples(buffer, 0, buffer.length);
					returned = true;
				} catch (Throwable e) {
					if (!stop) Logger.getGlobal().log(java.util.logging.Level.WARNING,
							"GdxAudioDevice writeSamples failed; stopping mixer", e);
					stop = true;
				} finally {
					if (diagnostics != null) diagnostics.stream(started, writeStarted, System.nanoTime(), buffer.length / channels,
							returned ? AudioDiagnostics.RETURNED : AudioDiagnostics.FAILED, getGlobalPitch(), getTimeStretchRate());
				}
			}
		} catch (Throwable e) {
			if (!stop) Logger.getGlobal().log(java.util.logging.Level.WARNING, "GdxAudioDevice mixer failed", e);
		} finally {
			stop = true;
			releaseResources();
		}
	}

	private void mix() {
		inputs.mix(mixBuffer, buffer.length / channels, getGlobalPitch(), getSampleRate());
		for (int i = 0; i < buffer.length; i++) {
			buffer[i] = toShort(mixBuffer[i]);
		}
	}

	private PCM convertToDeviceFormat(PCM pcm) {
		if (pcm != null && pcm.channels != channels) {
			pcm = pcm.changeChannels(channels);
		}
		if (pcm != null && pcm.sampleRate != getSampleRate()) {
			pcm = pcm.changeSampleRate(getSampleRate());
		}
		return pcm;
	}

	private static short toShort(float value) {
		if (value > 1f) {
			return Short.MAX_VALUE;
		}
		if (value < -1f) {
			return Short.MIN_VALUE;
		}
		return (short) (value * Short.MAX_VALUE);
	}

	@Override
	public void dispose() {
		stop = true;
		mixer.interrupt();
		try {
			if (mixer != Thread.currentThread()) mixer.join(1000);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (!mixer.isAlive()) releaseResources();
		else Logger.getGlobal().warning("GdxAudioDevice mixer is still stopping; cleanup deferred until it exits");
	}

	private void releaseResources() {
		if (!resourcesReleased.compareAndSet(false, true)) return;
		// AudioDevice has no abort API. Never dispose it concurrently with writeSamples.
		try { device.dispose(); }
		catch (Throwable e) { Logger.getGlobal().log(java.util.logging.Level.WARNING, "GdxAudioDevice dispose failed", e); }
		inputs.close();
		try { super.dispose(); }
		finally {
			if (diagnostics != null) diagnostics.close();
		}
	}
}

package bms.player.beatoraja;

import com.badlogic.gdx.math.MathUtils;

import bms.player.beatoraja.audio.EqualizerSettings;

/**
 * オーディオコンフィグ
 * 
 * @author exch
 */
public class AudioConfig implements Validatable {
	public static final int DEVICE_BUFFER_SIZE_MIN = 4;
	public static final int DEVICE_BUFFER_SIZE_MAX = 4096;
	public static final int DEVICE_SIMULTANEOUS_SOURCES_MIN = 16;
	public static final int DEVICE_SIMULTANEOUS_SOURCES_MAX = 1024;

	/**
	 * オーディオドライバー
	 */
	private DriverType driver = DriverType.OpenAL;

	/**
	 * オーディオドライバー名
	 */
	private String driverName = null;
	/**
	 * オーディオバッファサイズ。大きすぎると音声遅延が発生し、少なすぎるとノイズが発生する
	 */
	private int deviceBufferSize = 384;
	/**
	 * オーディオ同時発音数
	 */
	private int deviceSimultaneousSources = 256;
	/**
	 * オーディオサンプリングレート(0:指定なし)
	 */
	private int sampleRate = 0;

	/**
	 * PracticeモードのFREQUENCYオプションに対する音声処理方法
	 */
	private FrequencyType freqOption = FrequencyType.FREQUENCY;
	/**
	 * 早送り再生に対する音声処理方法
	 */
	private FrequencyType fastForward = FrequencyType.FREQUENCY;

	/**
	 * システム音ボリューム
	 */
	private float systemvolume = 0.5f;
	/**
	 * キー音のボリューム
	 */
	private float keyvolume = 0.5f;
	/**
	 * BGノート音のボリューム
	 */
	private float bgvolume = 0.5f;

	/**
	 * MASTERイコライザーを有効にするか(PortAudio / AudioDevice のみ)
	 */
	private boolean equalizerEnabled = false;
	/**
	 * MASTERイコライザーの各バンドのゲイン(dB, -12 - +12)。
	 * 62Hz, 160Hz, 400Hz, 1kHz, 2.5kHz, 6.25kHz, 16kHz の順
	 */
	private float[] equalizer = new float[EqualizerSettings.BANDS];

	/**
	 * リザルト画面のサウンドをループ再生するか
	 */
	private boolean isLoopResultSound = false;

	/**
	 * コースリザルト画面のサウンドをループ再生するか
	 */
	private boolean isLoopCourseResultSound = false;

	public DriverType getDriver() {
		return driver;
	}

	public void setDriver(DriverType driver) {
		this.driver = driver;
	}

	public String getDriverName() {
		return driverName;
	}

	public void setDriverName(String driverName) {
		this.driverName = driverName;
	}

	public int getDeviceBufferSize() {
		return deviceBufferSize;
	}

	public void setDeviceBufferSize(int deviceBufferSize) {
		this.deviceBufferSize = deviceBufferSize;
	}

	public int getDeviceSimultaneousSources() {
		return deviceSimultaneousSources;
	}

	public void setDeviceSimultaneousSources(int deviceSimultaneousSources) {
		this.deviceSimultaneousSources = deviceSimultaneousSources;
	}

	public int getSampleRate() {
		return sampleRate;
	}

	public void setSampleRate(int sampleRate) {
		this.sampleRate = sampleRate;
	}

	public FrequencyType getFreqOption() {
		return freqOption;
	}

	public void setFreqOption(FrequencyType freqOption) {
		this.freqOption = freqOption;
	}

	public FrequencyType getFastForward() {
		return fastForward;
	}

	public void setFastForward(FrequencyType fastForward) {
		this.fastForward = fastForward;
	}
	
	public float getSystemvolume() {
		return systemvolume;
	}

	public void setSystemvolume(float systemvolume) {
		this.systemvolume = systemvolume;
	}

	public float getKeyvolume() {
		return keyvolume;
	}

	public void setKeyvolume(float keyvolume) {
		this.keyvolume = keyvolume;
	}

	public float getBgvolume() {
		return bgvolume;
	}

	public void setBgvolume(float bgvolume) {
		this.bgvolume = bgvolume;
	}

	public boolean isLoopResultSound() {
		return isLoopResultSound;
	}

	public void setLoopResultSound(boolean loopResultSound) {
		isLoopResultSound = loopResultSound;
	}

	public boolean isLoopCourseResultSound() {
		return isLoopCourseResultSound;
	}

	public void setLoopCourseResultSound(boolean loopCourseResultSound) {
		isLoopCourseResultSound = loopCourseResultSound;
	}
	
	public boolean isEqualizerEnabled() {
		return equalizerEnabled;
	}

	public void setEqualizerEnabled(boolean equalizerEnabled) {
		this.equalizerEnabled = equalizerEnabled;
	}

	public float[] getEqualizer() {
		return equalizer.clone();
	}

	public void setEqualizer(float[] equalizer) {
		this.equalizer = EqualizerSettings.sanitize(equalizer);
	}

	/**
	 * @param band バンド番号(0 - {@link EqualizerSettings#BANDS}-1)
	 * @return ゲイン(dB)。範囲外のバンドは0
	 */
	public float getEqualizerGain(int band) {
		return band >= 0 && band < equalizer.length ? equalizer[band] : 0f;
	}

	/**
	 * @param band バンド番号(0 - {@link EqualizerSettings#BANDS}-1)。範囲外は無視する
	 * @param gain ゲイン(dB)。範囲外は丸める
	 */
	public void setEqualizerGain(int band, float gain) {
		if (band < 0 || band >= EqualizerSettings.BANDS) {
			return;
		}
		float[] next = EqualizerSettings.sanitize(equalizer);
		next[band] = gain;
		equalizer = EqualizerSettings.sanitize(next);
	}

	public EqualizerSettings getEqualizerSettings() {
		return EqualizerSettings.of(equalizerEnabled, equalizer);
	}

	public boolean validate() {
		if(driver == null) {
			driver = DriverType.OpenAL;
		}
		deviceBufferSize = MathUtils.clamp(deviceBufferSize, DEVICE_BUFFER_SIZE_MIN, DEVICE_BUFFER_SIZE_MAX);
		deviceSimultaneousSources = MathUtils.clamp(deviceSimultaneousSources, DEVICE_SIMULTANEOUS_SOURCES_MIN, DEVICE_SIMULTANEOUS_SOURCES_MAX);
		sampleRate = sampleRate == 0 ? 0 : MathUtils.clamp(sampleRate, 8000, 384000);
		if(freqOption == null) {
			freqOption = FrequencyType.FREQUENCY;
		}
		if(fastForward == null) {
			fastForward = FrequencyType.FREQUENCY;
		}
		systemvolume = clampVolume(systemvolume);
		keyvolume = clampVolume(keyvolume);
		bgvolume = clampVolume(bgvolume);
		equalizer = EqualizerSettings.sanitize(equalizer);
		return true;
	}

	private static float clampVolume(float value) {
		return Float.isFinite(value) ? MathUtils.clamp(value, 0f, 1f) : 0.5f;
	}
	
	public enum DriverType {

		/**
		 * OpenAL (libGDX Sound)
		 */
		OpenAL,
		/**
		 * PortAudio
		 */
		PortAudio,
		/**
		 * AudioDevice (libGDX AudioDevice)
		 */
		AudioDevice,
	}
	
	public enum FrequencyType {
		
		/**
		 * オーディオ再生速度変化の処理:なし
		 */
		UNPROCESSED,
		/**
		 * オーディオ再生速度変化の処理:周波数を合わせる(速度に応じてピッチも変化)
		 */
		FREQUENCY,
		/**
		 * オーディオ再生速度変化の処理:ピッチ変化なしに速度を変更(Practiceのみ)
		 */
		SPEED
	}
}

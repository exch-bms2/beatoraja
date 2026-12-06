package bms.player.beatoraja.audio;

import java.util.Locale;

/**
 * FXパラメータ(0.0 - 1.0 に正規化した p0, p1)と実際の値の対応。エフェクト本体と表示の両方から使う。
 */
public final class EffectParameters {

	static final double DELAY_MIN_MS = 10.0;
	static final double DELAY_MAX_MS = 1000.0;
	static final double DELAY_MAX_FEEDBACK = 0.9;
	static final double DISTORTION_MAX_DRIVE_DB = 30.0;
	static final double FLANGER_DEPTH_MS = 5.0;
	static final double CHORUS_DEPTH_MS = 10.0;

	private EffectParameters() {
	}

	/** REVERB p0: Freeverb のルームサイズ(コムフィルタのフィードバック) */
	static double reverbRoomSize(double p0) {
		return 0.7 + 0.28 * p0;
	}

	/** DELAY p0: ディレイ時間(ms) */
	public static double delayMs(double p0) {
		return DELAY_MIN_MS + (DELAY_MAX_MS - DELAY_MIN_MS) * p0;
	}

	/** DELAY p1: フィードバック(0 - 0.9) */
	static double delayFeedback(double p1) {
		return DELAY_MAX_FEEDBACK * p1;
	}

	/** LOWPASS / HIGHPASS p0: カットオフ周波数(Hz) */
	public static double cutoffHz(EffectType type, double p0) {
		return type == EffectType.HIGHPASS ? logScale(p0, 20.0, 10000.0) : logScale(p0, 100.0, 20000.0);
	}

	/** LOWPASS / HIGHPASS p1: Q(0.707 - 7.07) */
	public static double resonanceQ(double p1) {
		return 0.707 * Math.pow(10.0, p1);
	}

	/** FLANGER / CHORUS p1: LFO速度(Hz) */
	public static double modulationRateHz(EffectType type, double p1) {
		return type == EffectType.FLANGER ? logScale(p1, 0.05, 2.0) : logScale(p1, 0.1, 4.0);
	}

	/** DISTORTION p0: ドライブ(dB) */
	public static double driveDb(double p0) {
		return DISTORTION_MAX_DRIVE_DB * p0;
	}

	static double logScale(double p, double min, double max) {
		return min * Math.pow(max / min, p);
	}

	/**
	 * パラメータの名前(英語、UI表示用)
	 */
	public static String getName(EffectType type, int param) {
		final boolean first = param == 0;
		return switch (type) {
		case REVERB -> first ? "Size" : "Wet";
		case DELAY -> first ? "Time" : "Feedback";
		case LOWPASS, HIGHPASS -> first ? "Cutoff" : "Resonance";
		case FLANGER, CHORUS -> first ? "Depth" : "Rate";
		case DISTORTION -> first ? "Drive" : "Mix";
		case NONE -> first ? "P0" : "P1";
		};
	}

	/**
	 * パラメータ値(0 - 100)を実際の値の文字列にする(UI表示用)
	 */
	public static String format(EffectType type, int param, int value) {
		final double p = Math.max(0, Math.min(EffectSettings.PARAM_MAX, value)) / (double) EffectSettings.PARAM_MAX;
		final boolean first = param == 0;
		return switch (type) {
		case DELAY -> first ? Math.round(delayMs(p)) + "ms" : Math.round(delayFeedback(p) * 100) + "%";
		case LOWPASS, HIGHPASS -> first ? formatHz(cutoffHz(type, p)) : String.format(Locale.ROOT, "Q%.1f", resonanceQ(p));
		case FLANGER, CHORUS -> first ? value + "%" : String.format(Locale.ROOT, "%.2fHz", modulationRateHz(type, p));
		case DISTORTION -> first ? "+" + Math.round(driveDb(p)) + "dB" : value + "%";
		case REVERB -> value + "%";
		case NONE -> String.valueOf(value);
		};
	}

	private static String formatHz(double hz) {
		return hz >= 1000 ? String.format(Locale.ROOT, "%.1fkHz", hz / 1000) : Math.round(hz) + "Hz";
	}
}

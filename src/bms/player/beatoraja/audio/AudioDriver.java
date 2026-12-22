package bms.player.beatoraja.audio;

import bms.model.BMSModel;
import bms.model.Note;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import com.badlogic.gdx.utils.Disposable;

/**
 * 各種音源再生インターフェイス
 * 
 * @author exch
 */
public interface AudioDriver extends Disposable {

	/**
	 * 指定したパスの音源を鳴らす
	 * 
	 * @param path
	 *            音源のファイルパス
	 * @param loop
	 *            ループ再生するかどうか
	 */
	public void play(String path, float volume, boolean loop);

	/** Plays an audio resource without requiring a local file path. */
	public void play(SongResource resource, float volume, boolean loop);
	
	/**
	 * 指定したパスの音源のボリュームを設定する
	 * @param path
	 *            音源のファイルパス
	 * @param volume
	 *            ボリューム
	 */
	public void setVolume(String path, float volume);

	/** Sets the volume of an audio resource. */
	public void setVolume(SongResource resource, float volume);
	
	/**
	 * 指定したパスの音源がなっている場合はtrueを返す
	 * 
	 * @param path
	 *            音源のファイルパス
	 */
	public boolean isPlaying(String path);

	/** Returns whether an audio resource is playing. */
	public boolean isPlaying(SongResource resource);
	
	/**
	 * 指定したパスの音源がなっている場合は止める
	 * 
	 * @param path
	 *            音源のファイルパス
	 */
	public void stop(String path);

	/** Stops an audio resource. */
	public void stop(SongResource resource);

	/**
	 * 指定したパスの音源を開放する
	 * 
	 * @param path
	 *            音源のファイルパス
	 */
	public void dispose(String path);

	/** Releases an audio resource. */
	public void dispose(SongResource resource);

	/**
	 * BMSの音源データを読み込む
	 * 
	 * @param model
	 *            BMSモデル
	 * @param stretchRate
	 *            タイムストレッチ倍率(0.5 - 2.0, 1.0で無効)
	 */
	public void setModel(BMSModel model, float stretchRate);
	
	/**
	 * BMSの音源データを読み込む(タイムストレッチなし)
	 * 
	 * @param model
	 *            BMSモデル
	 */
	default void setModel(BMSModel model) {
		setModel(model, 1f);
	}

	/** Loads a model using its original song resource context. */
	default void setModel(BMSModel model, SongResource resource) {
		setModel(model);
	}
	
	/**
	 * 判定に対応した追加キー音を定義する
	 * @param judge 判定
	 * @param fast EARLYの場合はtrue
	 * @param path 音源パス。nullの場合は定義しない
	 */
	public void setAdditionalKeySound(int judge, boolean fast, String path);

	/**
	 * BMSの音源データ読み込みを中止する
	 */
	public void abort();

	/**
	 * 音源の読み込み状況を返す
	 * 
	 * @return 音源の読み込み状況(0.0 - 1.0)
	 */
	public float getProgress();

	/**
	 * 指定したNoteの音を鳴らす
	 * 
	 * @param n
	 *            Note
	 * @param volume
	 *            ボリューム(0.0 - 1.0)
	 * @param pitch
	 *            ピッチ変化(-12 - 12)
	 */
	public void play(Note n, float volume, int pitch);

	/**
	 * 指定したNoteの音を、指定したバスに送って鳴らす。
	 * バスを扱わないドライバでは {@link #play(Note, float, int)} と同じ。
	 *
	 * @param bus 送り先のバス
	 */
	default void play(Note n, float volume, int pitch, AudioBus bus) {
		play(n, volume, pitch);
	}

	public void play(int judge, boolean fast);

	/**
	 * MASTERイコライザーに対応しているか。ソフトウェアミキサーを持つドライバのみ対応する。
	 */
	default boolean isEqualizerSupported() {
		return false;
	}

	/**
	 * MASTERイコライザーの設定を反映する。再生中も可能。非対応ドライバでは何もしない。
	 */
	default void setEqualizer(EqualizerSettings settings) {
	}

	/**
	 * 現在のMASTERイコライザー設定。非対応ドライバでは {@link EqualizerSettings#FLAT}。
	 */
	default EqualizerSettings getEqualizer() {
		return EqualizerSettings.FLAT;
	}

	/**
	 * FX(LR2 の FX#0 - FX#2)に対応しているか。ソフトウェアミキサーを持つドライバのみ対応する。
	 */
	default boolean isEffectSupported() {
		return false;
	}

	/**
	 * FXの設定を反映する。再生中も可能。非対応ドライバでは何もしない。
	 */
	default void setEffects(EffectSettings settings) {
	}

	/**
	 * 現在のFX設定。非対応ドライバでは {@link EffectSettings#NONE}。
	 */
	default EffectSettings getEffects() {
		return EffectSettings.NONE;
	}
	/**
	 * 指定したNoteの音を止める。nullの場合は再生されている音を全て止める
	 * 
	 * @param n
	 *            Note
	 */
	public void stop(Note n);
	
	/**
	 * 指定したパスの音源のボリュームを設定する
	 * @param n
	 *            Note
	 * @param volume
	 *            ボリューム
	 */
	public void setVolume(Note n, float volume);

	/**
	 * 全体のピッチを変更する。可能な場合は再生中の音のピッチも変更する
	 *
	 * @param pitch ピッチ(0.5 - 2.0)
	 */
	public void setGlobalPitch(float pitch);

	/**
	 * 全体のピッチを取得する
	 * @return ピッチ(0.5 - 2.0)
	 */
	public float getGlobalPitch();
	
	/**
	 * 古い音源リソースを開放する
	 */
	public void disposeOld();
	
	/**
	 * 指定されたパスから対応している音源ファイルのパスを全て取得する
	 * @param path 指定されたパス
	 * @return 音源ファイルのパス
	 */
	public static Path[] getPaths(String path) {
		Path requested = Paths.get(path);
		if (requested.getFileName() == null) return new Path[0];
		Path folder = requested.getParent() == null ? Path.of("") : requested.getParent();
		var lookup = ResourceResolver.Lookup.of(SongResources.local(folder));
		List<Path> result = new ArrayList<>();
		for (String candidate : ResourceResolver.soundCandidates(requested.getFileName().toString())) {
			try {
				if (!result.isEmpty()) {
					Path alternate = folder.resolve(candidate);
					if (Files.exists(alternate)) result.add(alternate);
					continue;
				}
				String match = lookup.find(candidate);
				if (match != null) result.add(folder.resolve(match));
			} catch (java.io.IOException ignored) {
				// Try the remaining extensions.
			}
		}
		return result.toArray(Path[]::new);
	}

	/**
	 * Finds existing audio resources, including the conventional same-name
	 * extension fallback used by BMS #WAV definitions.
	 */
	public static SongResource[] getResources(SongResource resource) {
		List<SongResource> result = new ArrayList<>();
		try {
			final String filename = resource.name();
			for (String candidate : ResourceResolver.soundCandidates(filename)) {
				final SongResource candidateResource = candidate.equals(filename) ? resource
						: resource.parent().resolve(candidate);
				if (candidateResource.exists()) {
					result.add(candidateResource);
				}
			}
		} catch (Exception ignored) {
		}
		return result.isEmpty() ? new SongResource[] { resource } : result.toArray(new SongResource[0]);
	}
}

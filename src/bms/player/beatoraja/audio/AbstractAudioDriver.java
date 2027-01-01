package bms.player.beatoraja.audio;

import bms.model.*;
import bms.player.beatoraja.util.ResourcePool;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import com.badlogic.gdx.utils.*;

/**
 * 抽象オーディオドライバー
 * 
 * @author exch
 *
 * @param <T>
 *            音源データ
 */
public abstract class AbstractAudioDriver<T> implements AudioDriver {

	/**
	 * 効果音マップ
	 */
	private ObjectMap<String, AudioElement<T>> soundmap = new ObjectMap<String, AudioElement<T>>();
	/**
	 * キー音マップ(音切りなし)
	 */
	private T[] wavmap = (T[]) new Object[0];
	/**
	 * キー音マップ(音切りあり)
	 */
	private SliceWav<T>[][] slicesound = new SliceWav[0][0];
	
	private T[][] additionalKeySounds = (T[][]) new Object[6][2];
	/**
	 * キー音読み込み進捗状況
	 */
	private AtomicInteger progress = new AtomicInteger();
	/**
	 * NoteMap Size
	 */
	private int noteMapSize = 0;
	/**
	 * キー音ボリューム
	 */
	private float volume = 1.0f;
	/**
	 * 音源全体のピッチ
	 */
	private float globalPitch = 1.0f;
	/**
	 * オフラインタイムストレッチ倍率(1.0で無効)
	 */
	private float timeStretchRate = 1.0f;
	/**
	 * オーディオキャッシュデータ
	 */
	private final AudioCache cache;
	private SongResource modelResource;
	
	private int sampleRate;
	int channels;

	public AbstractAudioDriver(int maxgen) {
		cache = new AudioCache(Math.max(maxgen, 1));
	}
	/**
	 * パスで指定された効果音ファイルの音源データを取得する
	 * 
	 * @param p
	 *            音源データのパス
	 * @return 音源データ
	 */
	protected abstract T getKeySound(Path p);

	/** Allows archive and remote resources to bypass file-system materialization. */
	protected T getKeySound(SongResource resource) {
		try {
			return getKeySound(resource.materialize());
		} catch (Exception e) {
			Logger.getGlobal().warning("音源読み込み失敗。" + e.getMessage());
			return null;
		}
	}

	/**
	 * PCMオブジェクトで指定されたキー音の音源データを取得する
	 * 
	 * @param pcm
	 * @return
	 */
	protected abstract T getKeySound(PCM pcm);

	/**
	 * 音源データを開放する
	 * 
	 * @param pcm
	 *            開放する音源データ
	 */
	protected abstract void disposeKeySound(T pcm);

	/**
	 * キー音を再生する
	 * 
	 * @param wav
	 *            音源データ
	 * @param channel
	 *            チャンネル番号(0-)
	 * @param volume
	 *            ボリューム(0.0-1.0)
	 * @param pitch
	 *            ピッチ(0.5 - 2.0)
	 * @param bus
	 *            送り先のバス
	 */
	protected abstract void play(T wav, int channel, float volume, float pitch, AudioBus bus);

	/**
	 * 効果音を再生する
	 * 
	 * @param id
	 *            音源データ
	 * @param volume
	 *            ボリューム(0.0-1.0)
	 * @param loop
	 *            ループ再生するかどうか
	 */
	protected abstract void play(AudioElement<T> id, float volume, boolean loop);
	
	/**
	 * 効果音のボリュームを設定する。再生中も可能
	 * 
	 * @param id
	 *            音源データ
	 * @param volume
	 *            ボリューム(0.0-1.0)
	 */
	protected abstract void setVolume(AudioElement<T> id, float volume);

	/**
	 * 音源データが再生されていれば停止する
	 * 
	 * @param id
	 *            音源データ
	 */
	protected abstract boolean isPlaying(T id);

	/**
	 * 音源データが再生されていれば停止する
	 * 
	 * @param id
	 *            音源データ
	 */
	protected abstract void stop(T id);

	/**
	 * 音源データが再生されていれば停止する
	 *
	 * @param id
	 *            音源データ
	 * @param channel
	 *            チャンネル番号(0-)
	 */
	protected abstract void stop(T id, int channel);

	/**
	 * 音源データが再生されていればボリュームを設定する。
	 *
	 * @param id
	 *            音源データ
	 * @param channel
	 *            チャンネル番号(0-)
	 * @param volume
	 *            ボリューム(0.0-1.0)
	 */
	protected abstract void setVolume(T id, int channel, float volume);

	public void play(String p, float volume, boolean loop) {
		final AudioElement<T> sound = getSound(p);
		if (sound != null) {
			play(sound, volume, loop);
		}
	}

	@Override
	public void play(SongResource resource, float volume, boolean loop) {
		final AudioElement<T> sound = getSound(resource);
		if (sound != null) {
			play(sound, volume, loop);
		}
	}
	
	private AudioElement<T> getSound(String p) {
		if (p == null || p.length() == 0) {
			return null;
		}
		AudioElement<T> sound = soundmap.get(p);
		if (!soundmap.containsKey(p)) {
			try {
				sound = new AudioElement(getKeySound(Paths.get(p)));
				sound = sound.audio != null ? sound : null;
				soundmap.put(p, sound);
			} catch (Exception e) {
				Logger.getGlobal().warning("音源読み込み失敗。" + e.getMessage());
			}
		}		
		return sound;
	}

	private AudioElement<T> getSound(SongResource resource) {
		if (resource == null) {
			return null;
		}
		String key = resource.cacheKey();
		AudioElement<T> sound = soundmap.get(key);
		if (!soundmap.containsKey(key)) {
			try {
				sound = new AudioElement<>(getKeySound(resource));
				sound = sound.audio != null ? sound : null;
				soundmap.put(key, sound);
			} catch (Exception e) {
				Logger.getGlobal().warning("音源読み込み失敗。" + e.getMessage());
			}
		}
		return sound;
	}

	public void setVolume(String p, float volume) {
		if (p == null || p.length() == 0) {
			return;
		}
		AudioElement<T> sound = soundmap.get(p);
		if (sound != null) {
			setVolume(sound, volume);
		}
	}

	@Override
	public void setVolume(SongResource resource, float volume) {
		if (resource == null) {
			return;
		}
		AudioElement<T> sound = soundmap.get(resource.cacheKey());
		if (sound != null) {
			setVolume(sound, volume);
		}
	}

	public boolean isPlaying(String p) {
		if (p == null || p.length() == 0) {
			return false;
		}
		AudioElement<T> sound = soundmap.get(p);
		if (sound != null) {
			return isPlaying(sound.audio);
		}
		return false;
	}

	@Override
	public boolean isPlaying(SongResource resource) {
		if (resource == null) {
			return false;
		}
		AudioElement<T> sound = soundmap.get(resource.cacheKey());
		return sound != null && isPlaying(sound.audio);
	}

	public int getSampleRate() {
		return sampleRate;
	}
	
	protected void setSampleRate(int sampleRate) {
		this.sampleRate = sampleRate;
	}
	
	public void stop(String p) {
		if (p == null || p.length() == 0) {
			return;
		}
		AudioElement<T> sound = soundmap.get(p);
		if (sound != null) {
			stop(sound.audio);
		}
	}

	@Override
	public void stop(SongResource resource) {
		if (resource == null) {
			return;
		}
		AudioElement<T> sound = soundmap.get(resource.cacheKey());
		if (sound != null) {
			stop(sound.audio);
		}
	}

	public void dispose(String p) {
		if (p == null || p.length() == 0) {
			return;
		}
		AudioElement<T> sound = soundmap.get(p);
		if (sound != null) {
			soundmap.remove(p);
			disposeKeySound(sound.audio);
		}
	}

	@Override
	public void dispose(SongResource resource) {
		if (resource == null) {
			return;
		}
		AudioElement<T> sound = soundmap.remove(resource.cacheKey());
		if (sound != null) {
			disposeKeySound(sound.audio);
		}
	}

	/**
	 * BMSの音源データを読み込む
	 *
	 * @param model BMSモデル
	 * @param stretchRate タイムストレッチ倍率(0.5 - 2.0, 1.0で無効)
	 */
	public synchronized void setModel(BMSModel model, float stretchRate) {
		SongResource resource = modelResource != null ? modelResource : SongResources.fromPath(Paths.get(model.getPath()));
		setModel(model, resource, stretchRate);
	}

	@Override
	public synchronized void setModel(BMSModel model, SongResource resource) {
		setModel(model, resource, 1f);
	}

	private void setModel(BMSModel model, SongResource resource, float stretchRate) {
		modelResource = resource;
		stop((Note) null);
		this.timeStretchRate = stretchRate > 0f ? stretchRate : 1f;
		Logger.getGlobal().info("音源ファイル読み込み開始。");
		String[] wavlist = model.getWavList();
		final int wavcount = wavlist.length;
		boolean use_defaultsound = false;
		Array<SliceWav<T>>[] slicesound;

		progress = new AtomicInteger();
		noteMapSize = 0;
		// BMS格納ディレクトリ
		SongResource directory = resource.parent();
		var lookup = ResourceResolver.Lookup.of(directory);

		if (model.getVolwav() > 0 && model.getVolwav() < 200) {
			volume = model.getVolwav() / 100f;
		} else {
			volume = 1.0f;
		}

		IntMap<List<Note>> notemap = new IntMap<List<Note>>();
		final int lanes = model.getMode().key;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int i = 0; i < lanes; i++) {
				final Note n = tl.getNote(i);
				if (n != null) {
					// 地雷ノートに音が定義されていない場合のみ、本体側で音の定義を追加
					if (!use_defaultsound && n instanceof MineNote && n.getWav() == wavcount) {
						use_defaultsound = true;
					}
					addNoteList(notemap, n);
					for (Note ln : n.getLayeredNotes()) {
						addNoteList(notemap, ln);
					}
				}
				if (tl.getHiddenNote(i) != null) {
					addNoteList(notemap, tl.getHiddenNote(i));
				}
			}
			for (Note n : tl.getBackGroundNotes()) {
				addNoteList(notemap, n);
			}
		}
		if (use_defaultsound) {
			wavmap = (T[]) new Object[wavcount+1];
			this.slicesound = new SliceWav[wavcount+1][];
			slicesound = new Array[wavcount+1];
		} else {
			wavmap = (T[]) new Object[wavcount];
			this.slicesound = new SliceWav[wavcount][];
			slicesound = new Array[wavcount];
		}
		noteMapSize = notemap.size;
		Map<Integer, List<Note>> map = new HashMap<>();
		notemap.iterator().forEachRemaining(m -> map.put(m.key, m.value));
		map.entrySet().parallelStream().forEach(waventry -> {
			final int wavid = waventry.getKey();
			if (progress.get() >= noteMapSize) {
				return;
			}
			if (wavid < 0) {
				return;
			}
			try {
				String resolved = wavid < wavcount ? ResourceResolver.resolveSound(wavlist[wavid], lookup) : null;
				SongResource soundResource = wavid < wavcount ? directory.resolve(resolved != null ? resolved : wavlist[wavid])
						: SongResources.local(Paths.get("defaultsound/landmine.wav").toAbsolutePath());
				for (Note note : waventry.getValue()) {
					// 音切りあり・なし両方のデータが必要になるケースがある
					if (note.getMicroStarttime() == 0 && note.getMicroDuration() == 0) {
						// 音切りなしのケース
						wavmap[wavid] = cache.get(new AudioKey(soundResource, note, timeStretchRate));
						if (wavmap[wavid] == null) {
							break;
						}
					} else {
						// 音切りありのケース
						boolean b = true;
						if (slicesound[note.getWav()] == null) {
							slicesound[note.getWav()] = new Array<SliceWav<T>>();
						}
						for (SliceWav<T> slice : slicesound[note.getWav()]) {
							if (slice.starttime == note.getMicroStarttime() && slice.duration == note.getMicroDuration()) {
								b = false;
								break;
							}
						}
						if (b) {
							T sliceaudio = cache.get(new AudioKey(soundResource, note, timeStretchRate));
							if (sliceaudio != null) {
								slicesound[note.getWav()].add(new SliceWav<T>(note, sliceaudio));
							} else if (!cache.isSourceLoaded(soundResource)) {
								// 音源そのものが読めない。残りの音切りも読めないので、繰り返し読みに行かない。 / The file itself is unreadable, so are its other slices.
								break;
							}
							// 音源の終わりより後ろなど、この音切りだけが空なら残りを続ける。 / An empty slice, such as one after the end of the sound, does not stop the others.
						}
					}
				}
			} catch (java.io.IOException | RuntimeException e) {
				// 1 つの壊れた音源で、残りの音源の読み込みまで止めない。 / One broken file must not stop the others.
				Logger.getGlobal().warning("音源の読み込みに失敗しました - wav : " + wavid + " : " + e);
			}
			progress.incrementAndGet();
		});

		Logger.getGlobal().info("音源ファイル読み込み完了。音源数:" + wavmap.length);
		for (int i = 0; i < wavmap.length; i++) {
			this.slicesound[i] = slicesound[i] != null ? slicesound[i].toArray(SliceWav.class) : new SliceWav[0];
		}

		final int prevsize = cache.size();
		cache.disposeOld();
		Logger.getGlobal().info("AudioCache容量 : " + cache.size() + " 開放 : " + (prevsize - cache.size()));

		progress.set(noteMapSize);
	}
	
	public void setAdditionalKeySound(int judge, boolean fast, String p) {
		if(judge < 0 || judge >= additionalKeySounds.length) {
			return;
		}
		
		final AudioElement<T> sound = getSound(p);
		additionalKeySounds[judge][fast ? 0 : 1] = sound != null ? sound.audio : null;		
	}

	private void addNoteList(IntMap<List<Note>> notemap, Note n) {
		if (n.getWav() < 0) {
			return;
		}
		List<Note> notes = notemap.get(n.getWav());
		if (notes == null) {
			notes = new ArrayList<Note>();
			notemap.put(n.getWav(), notes);
		}

		for (Note note : notes) {
			if (n.getMicroStarttime() == note.getMicroStarttime() && n.getMicroDuration() == note.getMicroDuration()) {
				return;
			}
		}
		notes.add(n);
	}

	public void abort() {
		progress.set(noteMapSize);
	}

	public void play(Note n, float volume, int pitch) {
		play(n, volume, pitch, AudioBus.KEY);
	}

	@Override
	public void play(Note n, float volume, int pitch, AudioBus bus) {
		play0(n, this.volume * volume, pitch, bus);
		for (Note ln : n.getLayeredNotes()) {
			play0(ln, this.volume * volume, pitch, bus);
		}
	}

	public void play(int judge, boolean fast) {
		if(judge < 0 || judge >= additionalKeySounds.length) {
			return;
		}

		final T sound = additionalKeySounds[judge][fast ? 0 : 1];
		if (sound != null) {
			final int channel = (65536 + judge) * 256;
			stop(sound, channel);
			play(sound, channel, volume, 1.0f, AudioBus.KEY);
		}

	}
	
	private int channel(int id, int pitch) {
		return id * 256 + pitch + 128;
	}

	private final void play0(Note n, float volume, int pitchShift, AudioBus bus) {
		try {
			final int id = n.getWav();
			if (id < 0) {
				return;
			}
			final int channel = channel(id, pitchShift);
			final float pitch = pitchShift != 0 ? (float)Math.pow(2.0, pitchShift / 12.0) : 1.0f;
			final long starttime = n.getMicroStarttime();
			final long duration = n.getMicroDuration();
			if (starttime == 0 && duration == 0) {
				final T wav = (T) wavmap[id];
				if (wav != null) {
					stop(wav, channel);
					play(wav, channel, volume, pitch, bus);
				}
			} else {
				for (SliceWav<T> slice : slicesound[id]) {
					if (slice.starttime == starttime && slice.duration == duration) {
						stop(slice.wav, channel);
						play(slice.wav, channel, volume, pitch, bus);
						// System.out.println("slice WAV play - ID:" + id +
						// " start:" + starttime + " duration:" + duration);
						break;
					}
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	public void stop(Note n) {
		try {
			if (n == null) {
				for (T s : wavmap) {
					if (s != null) {
						stop(s);
					}
				}
				for (SliceWav<T>[] slices : slicesound) {
					for (SliceWav<T> slice : slices) {
						stop(slice.wav);
					}
				}
			} else {
				stop0(n);
				for (Note ln : n.getLayeredNotes()) {
					stop0(ln);
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	private final void stop0(Note n) {
		final int id = n.getWav();
		final int channel = channel(id, 0);
		if (id < 0) {
			return;
		}
		final long starttime = n.getMicroStarttime();
		final long duration = n.getMicroDuration();
		if (starttime == 0 && duration == 0) {
			final T sound = (T) wavmap[id];
			if (sound != null) {
				stop(sound, channel);
			}
		} else {
			for (SliceWav<T> slice : slicesound[id]) {
				if (slice.starttime == starttime && slice.duration == duration) {
					stop((T) slice.wav, channel);
					break;
				}
			}
		}
	}

	public void setVolume(Note n, float volume) {
		try {
			if (n == null) {
				return;
			} else {
				setVolume0(n, volume);
				for (Note ln : n.getLayeredNotes()) {
					setVolume0(ln, volume);
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	private final void setVolume0(Note n, float volume) {
		final int id = n.getWav();
		final int channel = channel(id, 0);
		if (id < 0) {
			return;
		}
		final long starttime = n.getMicroStarttime();
		final long duration = n.getMicroDuration();
		if (starttime == 0 && duration == 0) {
			final T sound = (T) wavmap[id];
			if (sound != null) {
				setVolume(sound, channel, volume);
			}
		} else {
			for (SliceWav<T> slice : slicesound[id]) {
				if (slice.starttime == starttime && slice.duration == duration) {
					setVolume((T) slice.wav, channel, volume);
					break;
				}
			}
		}
	}

	public void setGlobalPitch(float pitch) {
		this.globalPitch = pitch;
	}

	public float getGlobalPitch() {
		return this.globalPitch;
	}

	protected float getTimeStretchRate() {
		return this.timeStretchRate;
	}

	public float getProgress() {
		return (float)progress.get() / (float)noteMapSize;
	}

	public void disposeOld() {
		cache.disposeOld();
	}
	/**
	 * リソースを開放する
	 */
	public void dispose() {
		for (AudioElement<T> sound : soundmap.values()) {
			if (sound != null) {
				try { disposeKeySound(sound.audio); }
				catch (Throwable e) {
					Logger.getGlobal().log(java.util.logging.Level.WARNING, "Audio resource dispose failed", e);
				}
			}
		}
		soundmap.clear();
	}

	/**
	 * 音切りデータ
	 * 
	 * @author exch
	 *
	 * @param <T>
	 */
	static class SliceWav<T> {
		public final long starttime;
		public final long duration;
		public final T wav;

		public long playid = -1;

		public SliceWav(Note note, T wav) {
			this.starttime = note.getMicroStarttime();
			this.duration = note.getMicroDuration();
			this.wav = wav;
		}
	}

	class AudioCache extends ResourcePool<AudioKey, T> {

		public AudioCache(int maxgen) {
			super(maxgen);
		}

		private ObjectMap<String, PCM> pcmMap = new ObjectMap<String, PCM>();

		private T loadSlice(AudioKey key) {
            PCM wav = null;
            synchronized(pcmMap) {
				for (SongResource resource : AudioDriver.getResources(key.resource)) {
					wav = pcmMap.get(resource.cacheKey());
					if (wav == null) {
						wav = PCM.load(resource, AbstractAudioDriver.this);
						if(wav != null) {
							pcmMap.put(resource.cacheKey(), wav);
						}
					}
					if (wav != null) {
						break;
					}
				}
            }

            if (wav != null) {
                try {
                    final PCM slicewav = wav.slice(key.start, key.duration);
                    return slicewav != null ? getKeySound(slicewav) : null;
                    // System.out.println("WAV slicing - Name:"
                    // + name + " ID:" + note.getWav() +
                    // " start:" + note.getStarttime() +
                    // " duration:" + note.getDuration());
                } catch (Throwable e) {
                    Logger.getGlobal().warning("音源(wav)ファイルスライシング失敗。" + e.getMessage());
                    e.printStackTrace();
                }
            }

            return null;
        }

		/** 音切りの元になる音源を読めたか / Whether the sound that slices are cut from could be read */
		private boolean isSourceLoaded(SongResource source) {
			synchronized (pcmMap) {
				for (SongResource resource : AudioDriver.getResources(source)) {
					if (pcmMap.containsKey(resource.cacheKey())) {
						return true;
					}
				}
			}
			return false;
		}

		@Override
		protected T load(AudioKey key) {
		    Logger.getGlobal().fine("音源ファイルを読み込む中：" + key.resource.displayPath());

		    T sound = key.start == 0 && key.duration == 0 ? loadFull(key) : loadSlice(key);

		    if (sound != null && key.stretchRate != 1f && sound instanceof PCM<?>) {
		    	try {
		    		sound = (T) TimeStretchProcessor.stretch((PCM<?>) sound, key.stretchRate);
		    	} catch (Throwable e) {
		    		Logger.getGlobal().warning("タイムストレッチ失敗: " + e.getMessage());
		    	}
		    }

		    if (sound == null) {
				Logger.getGlobal().warning("音源ファイル読み込み失敗：" + key.resource.displayPath());
            }
			return sound;
		}

		private T loadFull(AudioKey key) {
			for (SongResource resource : AudioDriver.getResources(key.resource)) {
				T sound = getKeySound(resource);
				if (sound != null) {
					return sound;
				}
			}
			return null;
		}

		
		@Override
		public synchronized void disposeOld() {
			pcmMap.clear();
			super.disposeOld();
		}


		@Override
		protected void dispose(T resource) {
			disposeKeySound(resource);
		}
	}
	
	static class AudioElement<T> {
		public long id;
		/**
		 * 音源データ
		 */
		public final T audio;
		
		public AudioElement(T audio) {
			this.audio = audio;
		}		
	}
	
	/**
	 * AudioCache Key
	 * 
	 * @author exch
	 */
	private static class AudioKey {
		/**
		 * Audio File path
		 */
		public final SongResource resource;
		/**
		 * Audio start time(us)
		 */
		public final long start;
		/**
		 * Audio duration(us)
		 */
		public final long duration;
		/**
		 * Time stretch rate (1.0 = no stretch)
		 */
		public final float stretchRate;

		public AudioKey(SongResource resource, Note n, float stretchRate) {
			this.resource = resource;
			this.start = n.getMicroStarttime();
			this.duration = n.getMicroDuration();
			this.stretchRate = stretchRate;
		}

		public boolean equals(Object o) {
			return o instanceof AudioKey key ? resource.cacheKey().equals(key.resource.cacheKey()) && start == key.start && duration == key.duration && stretchRate == key.stretchRate : false;
		}
		
		public int hashCode() {
			return java.util.Objects.hash(resource.cacheKey(), start, duration, stretchRate);
		}
	}
}

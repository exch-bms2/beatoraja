package bms.player.beatoraja.play.bga;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.logging.Logger;

import bms.model.Layer.Sequence;
import bms.model.*;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ResourcePool;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.SkinBGA;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.video.FFmpegProcessor;
import bms.player.beatoraja.video.VideoFormat;
import bms.player.beatoraja.video.VideoProcessor;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.Array;

/**
 * BGAのリソース管理、描画用クラス
 *
 * @author exch
 */
public final class BGAProcessor {
	/** Point-in-time estimate for BGA image and movie resources. */
	public record MemoryStatistics(BGImageProcessor.MemoryStatistics images, int movieCount,
			long retainedMovieBytes, int movieResourceCount) {
	}
	
	// TODO イベントレイヤー対応(現状はミスレイヤーのみ)

	private PlayerConfig player;
	private float progress = 0;

	private VideoProcessor[] movies = new VideoProcessor[0]; 
	
	private final ResourcePool<String, VideoProcessor> mpgresource;
	private final Config config;

	/**
	 * 再生中のBGAID
	 */
	private int playingbgaid = -1;
	/**
	 * 再生中のレイヤーID
	 */
	private int playinglayerid = -1;
	/**
	 * ミスレイヤー表示開始時間
	 */
	private long misslayertime;

	private long getMisslayerduration;
	/**
	 * 現在のミスレイヤーシーケンス
	 */
	private Layer misslayer = null;

	private long time;
	private long playbackStart;
	private long bgaStart;
	private long layerStart;

	private BGImageProcessor cache;

	private Texture blanktex;

	private TimeLine[] timelines;
	private int pos;
	private TextureRegion image;
	private Rectangle tmpRect = new Rectangle();
	
	private boolean rbga;
	private boolean rlayer;

	public BGAProcessor(Config config, PlayerConfig player) {
		this.player = player;
		this.config = config;

		mpgresource = new ResourcePool<String, VideoProcessor>(Math.max(config.getSongResourceGen(), 1)) {
			@Override
			protected VideoProcessor load(String key) {
				FFmpegProcessor mm = new FFmpegProcessor(config.getFrameskip());
				mm.create(key);
				return mm;
			}

			@Override
			protected void dispose(VideoProcessor resource) {
				resource.dispose();
			}
		};
		cache = new BGImageProcessor(256, Math.max(config.getSongResourceGen(), 1));
		image = new TextureRegion();
	}

	public synchronized void setModel(BMSModel model) {
		setModel(model, model != null ? SongResources.fromPath(Path.of(model.getPath())) : null);
	}

	/** Loads BGA files relative to the original song resource. */
	public synchronized void setModel(BMSModel model, SongResource chartResource) {
		progress = 0;

		cache.clear();
		resetCurrentlyPlayingBGA();

		int id = 0;

		Array<TimeLine> tls = new Array<TimeLine>();

		if(model != null) {
			for(TimeLine tl : model.getAllTimeLines()) {
				if(tl.getBGA() != -1 || tl.getLayer() != -1 || tl.getEventlayer().length > 0) {
					tls.add(tl);
				}
			}

			// BMS格納ディレクトリ
			SongResource directory = chartResource.parent();
			var lookup = ResourceResolver.Lookup.of(directory);

			movies = new VideoProcessor[model.getBgaList().length];
			for (String name : model.getBgaList()) {
				if (progress == 1) {
					break;
				}
				SongResource f = null;
				try {
					final String resolved = ResourceResolver.resolveBga(name, lookup);
					if (resolved != null) {
						f = directory.resolve(resolved);
					}
				} catch (IOException | IllegalArgumentException e) {
					Logger.getGlobal().warning(e.getMessage());
				}

				if (f != null) {
					boolean isMovie = false;
					final String lowerName = f.name().toLowerCase(Locale.ROOT);
					for (String mov : VideoFormat.getAllExtensions()) {
						if (lowerName.endsWith("." + mov)) {
							try {
								SongResource movieResource = f;
								VideoProcessor mm = mpgresource.get(f.cacheKey(), () -> {
									FFmpegProcessor processor = new FFmpegProcessor(config.getFrameskip());
									processor.create(movieResource);
									return processor;
								});
								movies[id] = mm;
								isMovie = true;
								break;
							} catch (Throwable e) {
								Logger.getGlobal().warning("BGAファイル読み込み失敗。" + e.getMessage());
								e.printStackTrace();
							}
						}
					}
					if(isMovie) {
					} else {
						cache.put(id, f);
					}
				}

				progress += 1f / model.getBgaList().length;
				id++;
			}
		}
		timelines = tls.toArray(TimeLine.class);

		disposeOld();

		Logger.getGlobal().info("BGAファイル読み込み完了。BGA数:" + id);
		progress = 1;
	}

	public void abort() {
		progress = 1;
	}

	public void disposeOld() {
		cache.disposeOld();
		Gdx.app.postRunnable(() -> mpgresource.disposeOld());
	}

	public MemoryStatistics getMemoryStatistics() {
		ResourcePool.Statistics movies = mpgresource.getStatistics(video ->
				video instanceof FFmpegProcessor processor ? processor.getRetainedMovieBytes() : 0);
		return new MemoryStatistics(cache.getMemoryStatistics(), movies.resourceCount(), movies.estimatedBytes(),
				0);
	}
	/**
	 * BGAの初期データをあらかじめキャッシュする
	 */
	public void prepare(BMSPlayer player) {
		prepare(player, 0);
	}

	public void prepare(BMSPlayer player, long playbackStart) {
		this.playbackStart = playbackStart;
		pos = 0;
		if(cache != null && timelines != null) {
			cache.prepare(timelines);			
		}
		for (VideoProcessor mp : movies) {
			if(mp != null) {
				mp.stop();				
			}
		}
		resetCurrentlyPlayingBGA();
		time = playbackStart > 0 ? -1 : 0;
	}

	private void resetCurrentlyPlayingBGA() {
		playingbgaid = -1;
		playinglayerid = -1;
		misslayertime = 0;
		misslayer = null;
	}

	private Texture getBGAData(int id, boolean cont, long triggerTime) {
		if (progress != 1 || id == -1) {
			return null;
		}

		if(movies[id] != null) {
			// Only movies triggered before the designated measure need a movie-relative clock.
			if (playbackStart > 0 && triggerTime < playbackStart && movies[id] instanceof FFmpegProcessor movie) {
				final long elapsed = time - triggerTime;
				if (!cont) movie.playFrom(elapsed);
				return movie.getFrame(elapsed);
			}
			if (!cont) {
				movies[id].play(time, false);
			}
			return movies[id].getFrame(time);
		}
		return cache != null ? cache.getTexture(id) : null;
	}
	
	public void prepareBGA(long time) {
		if (time < 0 || timelines == null) {
			this.time = -1;
			return;
		}
		for (int i = pos; i < timelines.length; i++) {
			final TimeLine tl = timelines[i];
			if (tl.getTime() > time) {
				break;
			}

			if (tl.getTime() > this.time) {
				final int bga = tl.getBGA();
				if (bga == -2) {
					playingbgaid = -1;
					rbga = false;
				} else if (bga >= 0) {
					playingbgaid = bga;
					bgaStart = tl.getTime();
					rbga = false;
				}
				
				final int layer = tl.getLayer();
				if (layer == -2) {
					playinglayerid = -1;
					rlayer = false;
				} else if (layer >= 0) {
					playinglayerid = layer;
					layerStart = tl.getTime();
					rlayer = false;
				}

				final Layer[] eventlayer = tl.getEventlayer();
				
				for(Layer poor : eventlayer) {
					if (poor.event.type == Layer.EventType.MISS) {
						misslayer = poor;
					}					
				}
			} else {
				pos++;
			}
		}
		
		this.time = time;
	}


	/** BGA がないときに描く黒。最初に描くときに作る(GL のない環境でも PlayerResource を作れるように) */
	private Texture blankTexture() {
		if (blanktex == null) {
			Pixmap blank = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
			blank.setColor(Color.BLACK);
			blank.fill();
			blanktex = new Texture(blank);
			blank.dispose();
		}
		return blanktex;
	}

	public void drawBGA(SkinBGA dst, SkinObjectRenderer sprite, Rectangle r) {
		sprite.setColor(dst.getColor());
		sprite.setBlend(dst.getBlend());
		if (time < 0 || timelines == null) {
			sprite.draw(blankTexture(), r.x, r.y, r.width, r.height);
			return;
		}

		if (misslayer != null && misslayertime != 0 && time >= misslayertime && time < misslayertime + getMisslayerduration) {
			// draw miss layer
			final Sequence[] seq = misslayer.sequence[0];
			final int index = seq[(int) ((seq.length - 1) * (time - misslayertime) / getMisslayerduration)].id;
			if(index != Integer.MIN_VALUE) {
				Texture miss = getBGAData(index, true, time);
				if (miss != null) {
					sprite.setType(SkinObjectRenderer.TYPE_LINEAR);
					drawBGAFixRatio(dst, sprite, r, miss);
				}				
			}
		} else {
			// draw BGA
			final Texture playingbgatex = getBGAData(playingbgaid, rbga, bgaStart);
			rbga = true;
			if (playingbgatex != null) {
				sprite.setType(movies[playingbgaid] != null ? SkinObjectRenderer.TYPE_FFMPEG : SkinObjectRenderer.TYPE_LINEAR);
				drawBGAFixRatio(dst, sprite, r, playingbgatex);
			} else {
				sprite.draw(blankTexture(), r.x, r.y, r.width, r.height);
			}
			// draw layer
			final Texture playinglayertex = getBGAData(playinglayerid, rlayer, layerStart);
			rlayer = true;
			if (playinglayertex != null) {
				sprite.setType(movies[playinglayerid] != null ? SkinObjectRenderer.TYPE_FFMPEG : SkinObjectRenderer.TYPE_LAYER);
				drawBGAFixRatio(dst, sprite, r, playinglayertex);
			}
		}
	}
	
	/**
	 * Modify the aspect ratio and draw BGA
	 */
	private void drawBGAFixRatio(SkinBGA dst, SkinObjectRenderer sprite, Rectangle r, Texture bga){
		tmpRect.set(r);
		image.setTexture(bga);
		image.setRegion(0, 0, bga.getWidth(), bga.getHeight());
		dst.getStretch().stretchRect(tmpRect, image, image);
		sprite.draw(image, tmpRect.x, tmpRect.y, tmpRect.width, tmpRect.height);
	}

	/**
	 * ミスレイヤー開始時間を設定する
	 *
	 * @param time
	 *            ミスレイヤー開始時間(ms)
	 */
	public void setMisslayerTme(long time) {
		misslayertime = time;
		getMisslayerduration = player.getMisslayerDuration();
	}

	public void stop() {
		for (VideoProcessor mpg : movies) {
			if (mpg != null) {
				mpg.stop();
			}
		}
	}

	/**
	 * リソースを開放する
	 */
	public void dispose() {
		try {
			if (cache != null) cache.dispose();
		} finally {
			try {
				mpgresource.dispose();
			} finally {
				if (blanktex != null) {
					try { blanktex.dispose(); }
					finally { blanktex = null; }
				}
			}
		}
	}

	public float getProgress() {
		return progress;
	}
}

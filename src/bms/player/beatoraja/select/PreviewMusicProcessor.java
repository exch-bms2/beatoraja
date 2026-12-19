package bms.player.beatoraja.select;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.Deque;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.logging.Logger;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.Config.SongPreview;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;

/**
 * プレビュー再生管理用クラス
 *
 * @author exch
 */
public class PreviewMusicProcessor {
    /**
     * 音源読み込みタスク
     */
    private final Deque<PreviewCommand> commands = new ConcurrentLinkedDeque<>();

    private PreviewThread preview;

    private String defaultMusic = "";

    private volatile SongData current;
    private volatile long generation;
    private Future<?> pending;
    private volatile Future<?> upgrade;
    private volatile String audible;
    private SongData held;
    private final ConcurrentHashMap<String,String> known = new ConcurrentHashMap<>();

    private static final ScheduledExecutorService generator = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "Preview generator");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.setDaemon(true);
        return thread;
    });

    private final AudioDriver audio;

    private final Config config;
    private final Path toolsRoot;
    private final Path cacheRoot;

    public PreviewMusicProcessor(AudioDriver audio, Config config) {
        this(audio, config, Path.of("tools"), Path.of("cache"));
    }

    PreviewMusicProcessor(AudioDriver audio, Config config, Path toolsRoot, Path cacheRoot) {
        this.toolsRoot = toolsRoot;
        this.cacheRoot = cacheRoot;
        this.audio = audio;
        this.config = config;
    }

    public void setDefault(String path) {
        defaultMusic = (path != null ? path : "");
    }

    // Only retain playback across a move if these charts have already shared the same WAV.
    // Revalidate on the worker. Never perform filesystem I/O on the selection thread.
    void selectionChanged(SongData next) {
        if (current == null && held == null || (held != null ? held : current) == next) return;
        String file = audible;
        if (file == null || next == null || next.getPath() == null || !file.equals(known.get(next.getPath()))
                || next.getPreview() != null && !next.getPreview().isEmpty()) {
            start(null);
            return;
        }
        generation++;
        held = next;
        current = null;
        cancelJobs();
    }

    private void cancelJobs() {
        if (pending != null) pending.cancel(false);
        Future<?> idle = upgrade;
        if (idle != null) idle.cancel(false);
    }

    public void start(SongData song) {
        if(preview == null) {
            preview = new PreviewThread();
            preview.start();
        }
        if (song != null && song == current && pending != null && !pending.isDone()) return;
        long token = ++generation;
        held = null;
        current = song;
        cancelJobs();
        if (song == null || config.getSongPreview() == SongPreview.NONE) {
            commands.add(new PreviewCommand(null, token, null));
            return;
        }
        if (!config.isPreviewGenerationEnabled()) {
            commands.add(new PreviewCommand(resolvePreviewResource(song), token, null));
            return;
        }
        if (audible == null || song.getPath() == null || !audible.equals(known.get(song.getPath())))
            commands.add(new PreviewCommand(null, token, null));
        String provider = config.getPreviewProvider();
        pending = generator.submit(() -> {
            if (generation != token) return;
            SongResource supplied = resolvePreviewResource(song);
            if (supplied != null) {
                commands.add(new PreviewCommand(supplied,token,null));
                return;
            }
            String path = song.getPath();
            if (path == null || !path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(bms|bme|bml|pms|bmson)")) return;
            java.util.function.BooleanSupplier active = () -> generation == token && current == song
                    && provider.equals(config.getPreviewProvider()) && config.isPreviewGenerationEnabled()
                    && config.getSongPreview() != SongPreview.NONE;
            try {
                if (!active.getAsBoolean()) return;
                var client = new BrewerClient(toolsRoot.resolve(provider),config.getBrewerSeconds());
                var cache = new BrewerCache(cacheRoot.resolve(provider),config.getBrewerCacheMiB());
                var source = Path.of(path);
                String mode = config.getBrewerQuality();
                var entry = cache.best(source,client,mode);
                if (entry == null) {
                    commands.add(new PreviewCommand(null,token,null));
                    entry = new BrewerCache.Entry(cache.get(source,client,mode,active),mode);
                }
                Path audio = entry.audio();
                if (!active.getAsBoolean() || !path.equals(song.getPath())) return;
                SongResource latest = resolvePreviewResource(song);
                if (latest != null) {
                    commands.add(new PreviewCommand(latest,token,null));
                    return;
                }
                String audioKey = provider + ":" + BrewerClient.JSON.readTree(audio.resolveSibling("result.json").toFile())
                        .path("audioKey").asText(audio.toString());
                known.put(path,audioKey);
                Runnable quality = !config.isBrewerUpgrade() || entry.mode().equals("quality") ? null : () -> {
                    if (!active.getAsBoolean() || !path.equals(song.getPath()) || resolvePreviewResource(song)!=null) return;
                    try {
                        // Publish only to disk. Never enqueue playback for an upgrade.
                        cache.get(source,client,"quality",active);
                    } catch (Exception e) {
                        if (active.getAsBoolean()) Logger.getGlobal().warning(provider + " QUALITY: " + e.getMessage());
                    }
                };
                commands.add(new PreviewCommand(SongResources.local(audio),token,audio,quality,audioKey));
            } catch (Exception e) {
                commands.add(new PreviewCommand(null,token,null));
                if (active.getAsBoolean() && config.getPreviewMode() == bms.player.beatoraja.tool.ExternalToolManager.PreviewSetting.ON) Logger.getGlobal().warning(provider + ": " + e.getMessage());
            }
        });
    }

    static SongResource resolvePreviewResource(SongData song) {
        if (song != null && song.getPreview() != null && song.getPreview().length() > 0) {
            try {
                SongResource chartResource = SongResources.fromPath(java.nio.file.Path.of(song.getPath()));
                SongResource requested = chartResource.parent().resolve(song.getPreview());
                if (requested.exists()) {
                    return requested;
                }
                for (SongResource candidate : AudioDriver.getResources(requested)) {
                    if (candidate.exists()) {
                        return candidate;
                    }
                }
            } catch (InvalidPathException | java.io.IOException e) {
                Logger.getGlobal().warning(e.getMessage());
            }
        }
        return null;
    }

    public SongData getSongData() {
        return current;
    }

    public void stop() {
        if(preview == null) {
            return;
        }
        generation++;
        current = null;
        held = null;
        cancelJobs();
        commands.clear();
        preview.stop = true;
        preview = null;
    }

    class PreviewThread extends Thread {

        private volatile boolean stop;
        private PreviewCommand playing;
        private float currentVolume;

        public void run() {
            audio.play(defaultMusic, config.getAudioConfig().getSystemvolume(), true);
            playing = new PreviewCommand(null, generation, null);
            currentVolume = config.getAudioConfig().getSystemvolume();
            while(!stop) {
                PreviewCommand command = commands.pollFirst();
                if(command != null) {
                    if (!valid(command)) continue;
                    if(!java.util.Objects.equals(command.resource(), playing.resource())
                            && (command.key()==null || !command.key().equals(playing.key()))) {
                        stopPreview();
                        playing = new PreviewCommand(null, generation, null);
                        if (stop || !valid(command)) {
                            audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                            continue;
                        }
                        if (command.generated() != null) BrewerCache.playing.add(command.generated());
                        if(command.resource() != null) {
                            audio.play(command.resource(), config.getAudioConfig().getSystemvolume(), config.getSongPreview() == SongPreview.LOOP);
                        } else {
                            audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                        }
                        playing = command;
                        audible = command.key();
                    }
                    if (!stop && valid(command) && command.quality()!=null)
                        upgrade = generator.schedule(command.quality(), 3, TimeUnit.SECONDS);
                } else if(playing.resource() != null && !audio.isPlaying(playing.resource())){
                	// プレビュー演奏終了後に選曲BGMに戻す
                    stopPreview();
                    audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                    playing = new PreviewCommand(null, generation, null);
                } else if(currentVolume != config.getAudioConfig().getSystemvolume()){
                    if (playing.resource() != null) {
                        audio.setVolume(playing.resource(), config.getAudioConfig().getSystemvolume());
                    } else {
                        audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                    }
                    currentVolume = config.getAudioConfig().getSystemvolume();
                } else {
                    try {
                        sleep(50);
                    } catch (InterruptedException e) {
                    }
                }
            }
            stopAll();
        }

        private boolean valid(PreviewCommand command) {
            return generation == command.token() && (command.resource() == null
                    || config.getSongPreview() != SongPreview.NONE
                    && (command.generated() == null || config.isPreviewGenerationEnabled()
                            && command.key().startsWith(config.getPreviewProvider()+":")));
        }

        /**
         * プレビューと選曲BGMを両方止める。選曲BGMはプレビュー中も音量0でループしているため、残すと溜まっていく。
         * Stops the preview and the select music, which keeps looping silently behind a preview.
         */
        private void stopAll() {
            audible = null;
            if(playing.resource() != null) {
                audio.stop(playing.resource());
                audio.dispose(playing.resource());
                if (playing.generated() != null) BrewerCache.playing.remove(playing.generated());
            }
            audio.stop(defaultMusic);
        }

        /** プレビューを止める。プレビュー中でなければ、選曲BGMをフェードアウトする。 */
        private void stopPreview() {
            audible = null;
            if(playing != null) {
                if(playing.resource() != null) {
                    audio.stop(playing.resource());
                    audio.dispose(playing.resource());
                    if (playing.generated() != null) BrewerCache.playing.remove(playing.generated());
                } else {
                	for(int i = 10;i >= 0;i--) {
                		float vol = i * 0.1f * config.getAudioConfig().getSystemvolume();
                        audio.setVolume(defaultMusic, vol);
                        // TODO フェードアウトはAudioDriver側で実装したい
                        try {
							sleep(15);
						} catch (InterruptedException e) {
						}
                	}
                }
            }
        }
    }

    private record PreviewCommand(SongResource resource, long token, Path generated, Runnable quality, String key) {
        PreviewCommand(SongResource resource, long token, Path generated) {
            this(resource,token,generated,null,null);
        }
    }
}

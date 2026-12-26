package bms.player.beatoraja.song.preview;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.logging.Logger;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.Config.SongPreview;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.song.ResourceResolver;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.tool.PreviewSetting;

/**
 * プレビュー再生管理用クラス
 *
 * @author exch
 */
public class PreviewMusicProcessor {
    /**
     * 音源読み込みタスク
     */
    private final LinkedBlockingDeque<PreviewCommand> commands = new LinkedBlockingDeque<>();

    private PreviewThread preview;

    private String defaultMusic = "";

    private volatile Request request;
    private volatile SongData current;
    private volatile long generation;
    private volatile Future<?> pending;
    private volatile Future<?> upgrade;
    private volatile String audible;
    /** The last preview that started. Charts in its folder keep it, also after it has ended. */
    private Held held;
    private final ConcurrentHashMap<String,String> known = new ConcurrentHashMap<>();

    private static final ScheduledExecutorService generator = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "Preview generator");
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.setDaemon(true);
        return thread;
    });

    /** Game lifetime. Only the stdio session crosses screen boundaries. */
    public static final class GameSession implements AutoCloseable {
        private final BrewerClient.Session session = new BrewerClient.Session(true);
        private PreviewMusicProcessor active;
        private boolean closed;

        public PreviewMusicProcessor enter(AudioDriver audio, Config config) {
            return enter(audio,config,Path.of("tools"),Path.of("cache"));
        }

        PreviewMusicProcessor enter(AudioDriver audio, Config config, Path tools, Path cache) {
            if (closed) throw new IllegalStateException("Preview session disposed");
            if (active != null) active.leave();
            var screen = new PreviewMusicProcessor(audio,config,tools,cache,session);
            active = screen;
            String provider = config.isPreviewGenerationEnabled() && config.getSongPreview()!=SongPreview.NONE
                    ? config.getPreviewProvider() : null;
            screen.sessionProvider = provider;
            generator.execute(() -> {
                if (!screen.retired) session.resume(provider);
            });
            return screen;
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            if (active == null) return;
            active.leave();
            active = null;
            // Only game disposal waits. Normal transitions never wait for cancellation or shutdown.
            var shutdown = generator.submit(session::close);
            try {
                shutdown.get(2,TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                session.abort();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException failure) {
                session.abort();
                Logger.getGlobal().warning("Preview shutdown: " + failure);
            }
        }
    }

    private final BrewerClient.Session session;
    private volatile boolean retired;
    private String sessionProvider;

    private void releaseSession() {
        if (sessionProvider == null) return;
        sessionProvider = null;
        generator.execute(session::close);
    }

    private final AudioDriver audio;

    private final Config config;
    private final Path toolsRoot;
    private final Path cacheRoot;

    public PreviewMusicProcessor(AudioDriver audio, Config config) {
        this(audio, config, Path.of("tools"), Path.of("cache"));
    }

    PreviewMusicProcessor(AudioDriver audio, Config config, Path toolsRoot, Path cacheRoot) {
        this(audio,config,toolsRoot,cacheRoot,new BrewerClient.Session(true));
    }

    private PreviewMusicProcessor(AudioDriver audio, Config config, Path toolsRoot, Path cacheRoot,
                                  BrewerClient.Session session) {
        this.session = session;
        this.toolsRoot = toolsRoot;
        this.cacheRoot = cacheRoot;
        this.audio = audio;
        this.config = config;
    }

    public void setDefault(String path) {
        defaultMusic = (path != null ? path : "");
    }

    private synchronized void cancelJobs() {
        if (request != null) request.timing.finish("cancelled");
        request = null;
        if (pending != null) pending.cancel(false);
        Future<?> idle = upgrade;
        if (idle != null) idle.cancel(false);
    }

    private boolean providerChanged() {
        return sessionProvider != null && (!config.isPreviewGenerationEnabled()
                || config.getSongPreview() == SongPreview.NONE || !sessionProvider.equals(config.getPreviewProvider()));
    }

    // Both bar notifications and render ticks use this entry point. No filesystem access here.
    public void selectionChanged(SongData song) {
        if (retired) return;
        if (config.getSongPreview() == SongPreview.NONE) song = null;
        if (song == null) {
            if (current != null || providerChanged()) start(null);
        } else if (request == null || !request.matches(song)) {
            begin(song, true);
        } else if (song != current) {
            // A bar refresh can replace the SongData instance for the same chart.
            current = song;
        }
    }

    /** A song is a folder of charts. Compares paths only. */
    private static String songFolder(String path) {
        try {
            Path parent = path != null ? Path.of(path).getParent() : null;
            return parent != null ? parent.toString() : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    private record Held(String folder, String included, String key, SongPreview playback) {
        boolean covers(Request next) {
            return folder != null && folder.equals(songFolder(next.path)) && playback == next.playback
                    && (next.included.isEmpty() || next.included.equals(included))
                    && (key == null || next.enabled && key.startsWith(next.provider + ":"));
        }
    }

    /** Drops the held preview unless the next selection keeps it. */
    private synchronized boolean release(Request next) {
        if (next != null && held != null && held.covers(next)) return false;
        held = null;
        return true;
    }

    /**
     * 曲が決まった。鳴っている音は画面が変わるまで続け、これから鳴らす準備だけをやめる。
     * A song was chosen. What is audible goes on until the screen changes; nothing new starts.
     * If the chart cannot be played, the next {@link #selectionChanged} resumes the selection.
     */
    public void songDecided() {
        if (!retired) cancelJobs();
    }

    // A null song can be a folder. Leave the generator idle.
    public void start(SongData song) {
        if (song != null && request != null && song == current && request.matches(song)
                && pending != null && !pending.isDone()) return;
        begin(song, false);
    }

    private void begin(SongData song, boolean phased) {
        if (retired) return;
        long token = ++generation;
        cancelJobs();
        if (providerChanged()) releaseSession();
        if (preview == null) {
            preview = new PreviewThread();
            preview.start();
        }
        current = song;
        if (song == null || config.getSongPreview() == SongPreview.NONE) {
            release(null);
            commands.add(new PreviewCommand(null,token,null));
            return;
        }
        Request next = new Request(song, token, phased);
        request = next;
        if (next.enabled) sessionProvider = next.provider;
        if (!release(phased ? next : null)) {
            next.timing.finish("held");
            return;
        }
        String file = audible;
        if (!next.enabled || file == null || next.path == null || !file.equals(known.get(next.path))
                || next.included.length() > 0)
            commands.add(new PreviewCommand(null,token,null));
        next.schedule(50, next::lookup);
    }

    private interface Stage {
        void run() throws Exception;
    }

    private final class Request {
        final long token;
        final boolean phased;
        final PreviewTiming timing = PreviewTiming.selected();
        final long selected = System.nanoTime();
        final String path, included;
        final String provider = config.getPreviewProvider();
        final SongPreview playback = config.getSongPreview();
        final boolean enabled = config.isPreviewGenerationEnabled();
        final String mode = config.getBrewerQuality();
        final int seconds = config.getBrewerSeconds();
        final int limit = config.getBrewerCacheMiB();
        final boolean upgradeEnabled = config.isBrewerUpgrade();
        final PreviewSetting setting = config.getPreviewMode();
        BrewerClient client;
        BrewerCache cache;
        Path source;

        Request(SongData song, long token, boolean phased) {
            this.token = token;
            this.phased = phased;
            path = song.getPath();
            included = previewName(song);
        }

        private String previewName(SongData song) {
            return java.util.Objects.toString(song.getPreview(), "");
        }

        boolean matches(SongData song) {
            return song != null && java.util.Objects.equals(path, song.getPath()) && included.equals(previewName(song))
                    && playback == config.getSongPreview() && setting == config.getPreviewMode()
                    && provider.equals(config.getPreviewProvider()) && enabled == config.isPreviewGenerationEnabled()
                    && seconds == config.getBrewerSeconds() && limit == config.getBrewerCacheMiB()
                    && mode.equals(config.getBrewerQuality()) && upgradeEnabled == config.isBrewerUpgrade();
        }

        boolean active() {
            return !retired && generation == token && request == this && matches(current);
        }

        // Absolute deadlines. Never sleep on the shared generator or hold the lock during I/O.
        void schedule(int millis, Stage stage) {
            synchronized (PreviewMusicProcessor.this) {
                if (!active()) return;
                long delay = phased ? TimeUnit.MILLISECONDS.toNanos(millis) - (System.nanoTime()-selected) : 0;
                pending = generator.schedule(() -> {
                    if (!active()) return;
                    try {
                        stage.run();
                    } catch (Exception e) {
                        if (!active()) return;
                        timing.failed(e);
                        commands.add(new PreviewCommand(null,token,null));
                        if (setting == PreviewSetting.ON)
                            Logger.getGlobal().warning(provider + ": " + e.getMessage());
                    }
                }, delay, TimeUnit.NANOSECONDS);
            }
        }

        void lookup() throws Exception {
            timing.mark("prepare");
            timing.mark("lookup");
            if (resolvePreviewResource(current) != null) {
                timing.mark("included");
                schedule(400, () -> publish(null));
                return;
            }
            if (!enabled) {
                timing.finish("missing");
                return;
            }
            if (path == null || !path.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(bms|bme|bml|pms|bmson)")) {
                timing.finish("unsupported");
                return;
            }
            timing.mark("manifest");
            client = new BrewerClient(toolsRoot.resolve(provider),seconds,timing,session);
            cache = new BrewerCache(cacheRoot.resolve(provider),limit);
            source = Path.of(path);
            timing.mark("cache");
            var entry = cache.best(source,client,mode);
            if (entry != null) cache.remember(source);
            else {
                Path sibling = cache.sibling(source);
                entry = sibling != null ? cache.best(sibling,client,mode) : null;
                // An upgrade has to improve the preview that the whole folder uses.
                if (entry != null) source = sibling;
            }
            timing.mark(entry == null ? "miss" : "hit");
            if (entry == null) {
                commands.add(new PreviewCommand(null,token,null));
                schedule(120, this::generate);
            } else ready(entry);
        }

        void generate() throws Exception {
            if (resolvePreviewResource(current) != null) {
                timing.mark("included");
                schedule(400, () -> publish(null));
                return;
            }
            timing.mark("dispatch");
            Path audio = cache.get(source,client,mode,this::active);
            cache.replace(source);
            ready(new BrewerCache.Entry(audio,mode));
        }

        void ready(BrewerCache.Entry entry) {
            timing.mark("ready");
            schedule(400, () -> publish(entry));
        }

        void publish(BrewerCache.Entry entry) throws Exception {
            if (phased) timing.gate((System.nanoTime()-selected)/1000);
            SongResource supplied = resolvePreviewResource(current);
            if (!active()) return;
            if (supplied != null) {
                if (entry != null) timing.mark("included");
                commands.add(new PreviewCommand(supplied,token,null,null,null,timing));
                return;
            }
            if (entry == null || phased && !cache.justValidated(entry) && !entry.equals(cache.best(source,client,mode))) {
                timing.finish("missing");
                commands.add(new PreviewCommand(null,token,null));
                return;
            }
            Path audio = entry.audio();
            String key = provider + ":" + BrewerClient.JSON.readTree(audio.resolveSibling("result.json").toFile())
                    .path("audioKey").asText(audio.toString());
            if (!active()) return;
            known.put(path,key);
            Runnable quality = upgradeEnabled && !entry.mode().equals("quality") ? this::upgrade : null;
            timing.mark("queued");
            commands.add(new PreviewCommand(SongResources.local(audio),token,audio,quality,key,timing));
        }

        void upgrade() {
            if (!active() || resolvePreviewResource(current)!=null) return;
            try {
                timing.mark("upgrade");
                cache.get(source,client,"quality",this::active);
                timing.mark("upgraded");
            } catch (Exception e) {
                timing.mark(active() ? "upgradeFailed" : "upgradeCancelled");
                if (active()) Logger.getGlobal().warning(provider + " QUALITY: " + e.getMessage());
            }
        }
    }

    static SongResource resolvePreviewResource(SongData song) {
        if (song != null && song.getPath() != null && song.getPreview() != null && song.getPreview().length() > 0) {
            try {
                SongResource chartResource = SongResources.fromPath(java.nio.file.Path.of(song.getPath()));
                var directory = chartResource.parent();
                String resolved = ResourceResolver.resolveSound(song.getPreview(), ResourceResolver.Lookup.of(directory));
                if (resolved != null) return directory.resolve(resolved);
            } catch (InvalidPathException | java.io.IOException e) {
                Logger.getGlobal().warning(e.getMessage());
            }
        }
        return null;
    }

    public SongData getSongData() {
        return current;
    }

    // The screen is single-use. Late bar callbacks must not restart preview during PLAY.
    public void leave() {
        if (retired) return;
        retired = true;
        stopPlayback();
        if (providerChanged() || Boolean.getBoolean("beatoraja.preview.closeOnLeave")) releaseSession();
        known.clear();
    }

    public void stop() {
        if (retired) return;
        stopPlayback();
        releaseSession();
    }

    private void stopPlayback() {
        generation++;
        current = null;
        release(null);
        cancelJobs();
        commands.clear();
        if (preview != null) {
            preview.stop = true;
            preview.interrupt();
        }
        preview = null;
    }

    class PreviewThread extends Thread {

        private volatile boolean stop;
        private PreviewCommand playing;
        private float currentVolume;

        public void run() {
            if (stop || retired) return;
            audio.play(defaultMusic, config.getAudioConfig().getSystemvolume(), true);
            playing = new PreviewCommand(null, generation, null);
            currentVolume = config.getAudioConfig().getSystemvolume();
            while(!stop) {
                PreviewCommand command;
                try {
                    command = commands.pollFirst(50, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    continue;
                }
                if (stop) break;
                if(command != null) {
                    if (!valid(command)) continue;
                    if(!java.util.Objects.equals(command.resource(), playing.resource())
                            && (command.key()==null || !command.key().equals(playing.key()))) {
                        command.timing().mark("transition");
                        stopPreview();
                        playing = new PreviewCommand(null, generation, null);
                        if (stop || !valid(command)) {
                            audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                            continue;
                        }
                        if (command.generated() != null) BrewerCache.playing.add(command.generated());
                        if(command.resource() != null) {
                            command.timing().finish("play");
                            audio.play(command.resource(), config.getAudioConfig().getSystemvolume(), config.getSongPreview() == SongPreview.LOOP);
                        } else {
                            audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                        }
                        playing = command;
                        audible = command.key();
                    }
                    if (command.resource()!=null) {
                        command.timing().finish("continued");
                        hold(command);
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
                }
            }
            stopAll();
        }

        /** Under the lock, so that a selection which has just dropped the held preview does not get it back. */
        private void hold(PreviewCommand command) {
            synchronized (PreviewMusicProcessor.this) {
                Request next = request;
                if (valid(command)) held = new Held(songFolder(next.path), next.included, command.key(), next.playback);
            }
        }

        private boolean valid(PreviewCommand command) {
            Request next = request;
            return !retired && generation == command.token() && (command.resource() == null
                    || next != null && next.token == command.token() && next.active()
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
							if (i > 0) sleep(4);
						} catch (InterruptedException e) {
						}
                	}
                }
            }
        }
    }

    private record PreviewCommand(SongResource resource, long token, Path generated, Runnable quality, String key, PreviewTiming timing) {
        PreviewCommand(SongResource resource, long token, Path generated) {
            this(resource,token,generated,null,null,PreviewTiming.OFF);
        }
    }
}

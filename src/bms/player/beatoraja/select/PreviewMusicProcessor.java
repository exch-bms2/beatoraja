package bms.player.beatoraja.select;

import java.nio.file.InvalidPathException;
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

    private SongData current;

    private final AudioDriver audio;

    private final Config config;

    public PreviewMusicProcessor(AudioDriver audio, Config config) {
        this.audio = audio;
        this.config = config;
    }

    public void setDefault(String path) {
        defaultMusic = (path != null ? path : "");
    }

    public void start(SongData song) {
        if(preview == null) {
            preview = new PreviewThread();
            preview.start();
        }
        current = song;

        commands.add(new PreviewCommand(resolvePreviewResource(song)));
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
        preview.stop = true;
        preview = null;
    }

    class PreviewThread extends Thread {

        private volatile boolean stop;
        private PreviewCommand playing;
        private float currentVolume;

        public void run() {
            audio.play(defaultMusic, config.getAudioConfig().getSystemvolume(), true);
            playing = new PreviewCommand(null);
            currentVolume = config.getAudioConfig().getSystemvolume();
            while(!stop) {
                if(!commands.isEmpty()) {
                    PreviewCommand command = commands.removeFirst();
                    if(!command.equals(playing)) {
                        stopPreview();
                        if(command.resource() != null) {
                            audio.play(command.resource(), config.getAudioConfig().getSystemvolume(), config.getSongPreview() == SongPreview.LOOP);
                        } else {
                            audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                        }
                        playing = command;
                    }
                } else if(playing.resource() != null && !audio.isPlaying(playing.resource())){
                	// プレビュー演奏終了後に選曲BGMに戻す
                    stopPreview();
                    audio.setVolume(defaultMusic, config.getAudioConfig().getSystemvolume());
                    playing = new PreviewCommand(null);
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

        /**
         * プレビューと選曲BGMを両方止める。選曲BGMはプレビュー中も音量0でループしているため、残すと溜まっていく。
         * Stops the preview and the select music, which keeps looping silently behind a preview.
         */
        private void stopAll() {
            if(playing.resource() != null) {
                audio.stop(playing.resource());
                audio.dispose(playing.resource());
            }
            audio.stop(defaultMusic);
        }

        /** プレビューを止める。プレビュー中でなければ、選曲BGMをフェードアウトする。 */
        private void stopPreview() {
            if(playing != null) {
                if(playing.resource() != null) {
                    audio.stop(playing.resource());
                    audio.dispose(playing.resource());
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

    private record PreviewCommand(SongResource resource) {
    }
}

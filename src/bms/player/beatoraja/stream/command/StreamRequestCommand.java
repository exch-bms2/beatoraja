package bms.player.beatoraja.stream.command;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import bms.player.beatoraja.MessageRenderer;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.HashBar;
import bms.player.beatoraja.song.SongData;

/**
 * reqコマンドの処理
 */
public class StreamRequestCommand extends StreamCommand {
    private static final int MESSAGE_TIME = 3000;
    /** 選曲画面に戻ったかを確かめる間隔(ms) */
    private static final long SELECT_POLL_MILLIS = 200;

    private final MusicSelector selector;
    private final MessageRenderer notifier;
    private final int maxLength;
    private final Thread updaterThread;
    private final UpdateBar updater;

    public StreamRequestCommand(MusicSelector selector, MessageRenderer notifier) {
        COMMAND_STRING = "!!req";
        this.selector = selector;
        this.notifier = notifier;
        maxLength = this.selector.main.getPlayerConfig().getMaxRequestCount();
        updater = new UpdateBar();
        updaterThread = new Thread(updater, "stream-request");
        updaterThread.setDaemon(true);
        updaterThread.start();
    }

    @Override
    public void run(String data) {
        if (data.length() != 64) {
            return;
        }

        // is sha256
        updater.set(data);
    }

    @Override
    public void dispose() {
        updaterThread.interrupt();
    }

    private class UpdateBar implements Runnable {
        private final HashBar bar;
        /** 表示中のリクエスト。lock で保護する */
        private final List<SongData> songDatas = new ArrayList<SongData>();
        /** まだ表示していないリクエストの sha256。届いた順に並ぶ。lock で保護する / Pending requests in arrival order */
        private final Deque<String> pending = new ArrayDeque<>();
        private final Object lock = new Object();

        UpdateBar() {
            this.bar = new HashBar(selector, "Stream Request", new SongData[0]);
            this.bar.setSortable(false);
        }

        void set(String sha256) {
            synchronized (lock) {
                final boolean requested = pending.contains(sha256) || isRequested(sha256);
                pending.addLast(sha256);
                lock.notifyAll();
                addMessage(sha256, requested);
            }
        }

        private boolean isRequested(String sha256) {
            return songDatas.stream().anyMatch(song -> song.getSha256().equals(sha256));
        }

        private void addMessage(String sha256, boolean requested) {
            if (notifier != null) {
                SongData[] _songDatas = selector.getSongDatabase().getSongDatas(new String[] { escape(sha256) });
                if (_songDatas.length > 0) {
                    SongData data = _songDatas[0];
                    if (requested) {
                        // すでに追加済みなら「追加」とは知らせない / An existing request is not announced as added
                        notifier.addMessage(data.getFullTitle() + " はリクエスト済です" , MESSAGE_TIME, Color.ORANGE, 0);
                    } else {
                        notifier.addMessage("リクエスト追加: " + data.getFullTitle() , MESSAGE_TIME, Color.LIME, 0);
                    }
                } else {
                    notifier.addMessage("リクエストされた譜面を所持していません" , MESSAGE_TIME, Color.ORANGE, 0);
                }
            }
        }

        private void update() {
            final SongData[] requests;
            synchronized (lock) {
                // 溜まってるぶんを届いた順に取得する。上限を超えたら古いものから外す。
                // Pending requests are taken in arrival order; past the limit the oldest are dropped.
                while (!pending.isEmpty()) {
                    String sha256 = pending.pollFirst();
                    if (isRequested(sha256)) {
                        // すでに追加済みならスキップ
                        continue;
                    }
                    SongData[] _songDatas = selector.getSongDatabase().getSongDatas(new String[] { escape(sha256) });
                    if (_songDatas.length > 0) {
                        songDatas.add(_songDatas[0]);
                    }
                    if (songDatas.size() > maxLength) {
                        songDatas.remove(0);
                    }
                }
                requests = songDatas.toArray(new SongData[0]);
            }
            if (requests.length > 0) {
                // 選曲バーは描画スレッドのもの。 / The bars belong to the render thread.
                Gdx.app.postRunnable(() -> show(requests));
            }
        }

        private void show(SongData[] requests) {
            bar.setElements(requests);
            selector.getBarManager().setAppendDirectoryBar("Stream Request", bar);
            // 選曲画面を離れていれば、次に戻ったときに表示される。 / Otherwise it appears when the selection screen is opened next.
            if (selector.main.getCurrentState() instanceof MusicSelector) {
                selector.getBarManager().updateBar();
            }
        }

        private String escape(String before) {
            // とりあえずSQLに渡すのでエスケープする
            StringBuilder after = new StringBuilder();
            for (int i = 0; i < before.length(); i++) {
                char c = before.charAt(i);
                if (c == '_' || c == '%' || c == '\\') {
                    after.append('\\');
                }
                after.append(c);
            }
            return after.toString();
        }

        @Override
        public void run() {
            try {
                while (true) {
                    synchronized (lock) {
                        while (pending.isEmpty()) {
                            lock.wait();
                        }
                    }
                    // 選曲画面でないなら更新しない
                    while (!(selector.main.getCurrentState() instanceof MusicSelector)) {
                        Thread.sleep(SELECT_POLL_MILLIS);
                    }
                    try {
                        update();
                    } catch (RuntimeException e) {
                        Logger.getGlobal().log(Level.WARNING, "リクエストを表示できませんでした", e);
                    }
                }
            } catch (InterruptedException e) {
                // 終了
            }
        }
    }
}

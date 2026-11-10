package bms.player.beatoraja.skin;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Disposable;
import java.util.ArrayDeque;
import java.util.logging.Logger;

/** 現フレームで送ったバッチが終わった後にネイティブのフォント資源を解放する。 / Native font cleanup after the current frame's submitted batches have ended. */
public final class FontRenderRetirement {
    private static final ArrayDeque<Disposable> PENDING = new ArrayDeque<>();
    private static boolean scheduled;
    private FontRenderRetirement() { }

    static synchronized void retire(Disposable resource) {
        PENDING.add(resource);
        if (Gdx.app != null && !scheduled) {
            scheduled = true;
            try {
                // Application の runnable は、現在の render() が戻った後、次の render() の前に実行される。
                // Application runnables execute before the next render(), after the current render has returned.
                Gdx.app.postRunnable(FontRenderRetirement::drain);
            } catch (RuntimeException failure) {
                scheduled = false;
                Logger.getGlobal().warning("Font cleanup retained for end-of-frame/shutdown drain: " + failure);
            }
        }
    }

    /**
     * すべての描画バッチ・ステージが終わった後、または終了処理の所有者がそれらを解放した後にだけ呼ぶ。
     * Only call after all render batches/stages have ended, or after their shutdown owners have released them.
     */
    public static void drainAfterBatch(SpriteBatch batch) {
        if (batch != null && batch.isDrawing()) throw new IllegalStateException("Font cleanup before batch end");
        if (batch == null && Gdx.gl != null) throw new IllegalStateException("GL cleanup requires the renderer boundary");
        drain();
    }

    /**
     * 復帰したコンテキストで古い代替グリフ・ページ配置を再利用してはならない。復帰後の最初の描画より前に呼ぶ。
     * A resumed context must not reuse old fallback glyph/page layouts. Called before any resumed draw.
     */
    public static void contextResumed() { FontSession.invalidateSharedAtlases(); }

    /**
     * 次に確認できた描画の区切りを待つ解放処理の数(ネイティブ確保数ではない)。
     * Number of cleanup actions awaiting the next verified renderer boundary (not a native allocation count).
     */
    static synchronized int pendingCount() { return PENDING.size(); }

    private static synchronized void drain() {
        RuntimeException failure = null;
        while (!PENDING.isEmpty()) {
            Disposable resource = PENDING.removeFirst(); // 先に外す。失敗しても再試行しない / detach first: failures are never retried
            try { resource.dispose(); }
            catch (RuntimeException cause) {
                if (failure == null) failure = new IllegalStateException("Font retirement failed");
                failure.addSuppressed(cause);
            }
        }
        scheduled = false;
        if (failure != null) throw failure;
    }
}

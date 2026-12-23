package bms.player.beatoraja.score;

import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.score.ScoreDatabaseAccessor.ScoreDataCollector;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.Array;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * スコアデータのキャッシュ
 *
 * @author exch
 */
public abstract class ScoreDataCache {

    protected String cacheKey(SongData song) { return song.getSha256(); }
    protected String cacheKey(SongData song, int lnmode) { return cacheKey(song); }

    // TODO ResourcePoolベースに移行する

    /**
     * スコアデータのキャッシュ。描画スレッドとバーの読み込みスレッドの両方から使う。未プレイは null を入れる
     * Used by both the render thread and the bar loader thread. Holds null for unplayed charts.
     */
    private final Map<String, ScoreData>[] scorecache;

    public ScoreDataCache() {
        scorecache = new Map[4];
        for (int i = 0; i < scorecache.length; i++) {
            scorecache[i] = Collections.synchronizedMap(new HashMap<>(2000));
        }
    }

    /**
     * 指定した楽曲データ、LN MODEに対するスコアデータを返す
     * @param song 楽曲データ
     * @param lnmode LN MODE
     * @return スコアデータ。存在しない場合はnull
     */
    public ScoreData readScoreData(SongData song, int lnmode) {
        final int cacheindex = song.hasUndefinedLongNote() ? lnmode : 3;
        if (scorecache[cacheindex].containsKey(cacheKey(song, lnmode))) {
            return scorecache[cacheindex].get(cacheKey(song, lnmode));
        }
        ScoreData score = readScoreDatasFromSource(song, lnmode);
        scorecache[cacheindex].put(cacheKey(song, lnmode), score);
        return score;
    }

    /**
     *
     * @param collector
     * @param songs
     * @param lnmode
     */
    public void readScoreDatas(ScoreDataCollector collector, SongData[] songs, int lnmode) {
        // キャッシュからの抽出
        Array<SongData> noscore = null;
        for (SongData song : songs) {
            final int cacheindex = song.hasUndefinedLongNote() ? lnmode : 3;

            if (scorecache[cacheindex].containsKey(cacheKey(song, lnmode))) {
                collector.collect(song, scorecache[cacheindex].get(cacheKey(song, lnmode)));
            } else {
            	if(noscore == null) {
            		noscore = new Array<SongData>();
            	}
                noscore.add(song);
            }
        }

        if(noscore == null) {
            return;
        }
        // キャッシュに存在しなかったスコアデータをキャッシュに登録
        final SongData[] noscores = noscore.toArray(SongData.class);

        final ScoreDataCollector cachecollector = (song, score) -> {
            final int cacheindex = song.hasUndefinedLongNote() ? lnmode : 3;
            scorecache[cacheindex].put(cacheKey(song, lnmode), score);
        	collector.collect(song, score);
        };
        readScoreDatasFromSource(cachecollector, noscores, lnmode);
    }

    public boolean existsScoreDataCache(SongData song, int lnmode) {
        final int cacheindex = song.hasUndefinedLongNote() ? lnmode : 3;
        return scorecache[cacheindex].containsKey(cacheKey(song, lnmode));
    }

    public void clear() {
        for (Map<?, ?> cache : scorecache) {
            cache.clear();
        }
    }

    public void update(SongData song, int lnmode) {
        final int cacheindex = song.hasUndefinedLongNote() ? lnmode : 3;
        ScoreData score = readScoreDatasFromSource(song, lnmode);
        scorecache[cacheindex].put(cacheKey(song, lnmode), score);
    }

    protected abstract ScoreData readScoreDatasFromSource(SongData songs, int lnmode);

    protected abstract void readScoreDatasFromSource(ScoreDataCollector collector, SongData[] songs, int lnmode);
}

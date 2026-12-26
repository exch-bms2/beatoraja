package bms.player.beatoraja.ir;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import bms.player.beatoraja.*;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.song.SongData;

/**
 * IRのランキングデータ
 *
 * @author exch
 */
public class RankingData {
	/**
	 * 選択されている楽曲の現在のIR順位
	 */
	private int irrank;
	/**
	 * 選択されている楽曲の以前のIR順位
	 */
	private int prevrank;
	/**
	 * 選択されている楽曲のローカルスコアでの想定IR順位
	 */	
	private int localrank;

	/**
	 * IR総プレイ数
	 */
	private int irtotal;
	/**
	 * 各クリアランプ総数
	 */
	private int[] lamps = new int[11];
	/**
	 * 全スコアデータ
	 */
	private IRScoreData[] scores;
	/**
	 * 各スコアデータの順位
	 */
	private int[] scorerankings;
	/**
	 * 各プレイヤーのタイプ
	 */
	private int[] playertypes;
	public static final int PLAYER_NONE = 0;
	public static final int PLAYER_YOU = 1;
	public static final int PLAYER_RIVAL = 2;

	/**
	 * IRアクセス状態
	 */
	private volatile int state = NONE;
	public static final int NONE = 0;
	public static final int ACCESS = 1;
	public static final int FINISH = 2;
	public static final int FAIL = 3;
	
	/**
	 * 最終更新時間
	 */
	private long lastUpdateTime;
	
	/**
	 * IRからスコアをバックグラウンドで取得する
	 *
	 * @param ir ログイン済みのIR。先頭のものから取得する
	 * @param song SongData または CourseData
	 */
	public void load(IRStatus[] ir, RivalDataAccessor rivals, int lnmode, Object song, ScoreData localScore) {
		if(!(song instanceof SongData || song instanceof CourseData)) {
			return;
		}		
		state = ACCESS;
		Thread irprocess = new Thread(() -> {
			try {
				loadScores(ir, rivals, lnmode, song, localScore);
			} catch (RuntimeException | LinkageError e) {
				// 例外で ACCESS のまま残すと、取得を待つ側が終わらない。 / Staying in ACCESS would keep the waiting side waiting forever.
				Logger.getGlobal().warning("IRからのスコア取得失敗 : " + e);
				state = FAIL;
			}
		});
		irprocess.start();

	}

	private void loadScores(IRStatus[] ir, RivalDataAccessor rivals, int lnmode, Object song, ScoreData localScore) {
	        IRResponse<IRScoreData[]> response = null;
	        if(song instanceof SongData) {
	        	 response = ir[0].connection.getPlayData(null, new IRChartData((SongData) song));
	        } else if(song instanceof CourseData) {
		        response = ir[0].connection.getCoursePlayData(null, new IRCourseData((CourseData) song, lnmode));
	        }
	        if(response.isSucceeded()) {
				updateScore(ir[0], rivals, response.getData(), localScore);
	            Logger.getGlobal().fine("IRからのスコア取得成功 : " + response.getMessage());
				state = FINISH;
	        } else {
	            Logger.getGlobal().warning("IRからのスコア取得失敗 : " + response.getMessage());
				state = FAIL;
	        }
	        lastUpdateTime = System.currentTimeMillis();
	}
	
	public void updateScore(IRStatus ir, RivalDataAccessor rivals, IRScoreData[] scores, ScoreData localscore) {
		updateScore(ir.config.getIrname(), ir.player, rivals, scores, localscore);
	}

	/** @param irname ランキングの取得元。プレイヤーIDはIRごとに別のものなので、他のIRのライバルとは照合しない / Player IDs only identify rivals of the same IR. */
	public synchronized void updateScore(String irname, IRPlayerData player, RivalDataAccessor rivals, IRScoreData[] scores, ScoreData localscore) {
		if(scores == null) {
			return;
		}
		boolean firstUpdate = this.scores == null;
		
		// 取得元の分からないローカルのライバルは、IDだけで判断する / Local rivals of unknown origin are matched by ID alone.
		List<String> rivalid = rivals.getRivals().stream().map(RivalDataAccessor.RivalData::information)
				.filter(rival -> rival.getIrname().isEmpty() || rival.getIrname().equals(irname))
				.map(PlayerInformation::getId).collect(Collectors.toList());
		
		Arrays.sort(scores, (s1, s2) -> (s2.getExscore() - s1.getExscore()));
		int[] scorerankings = new int[scores.length];
		int[] playertypes = new int[scores.length];
		for(int i = 0;i < scorerankings.length;i++) {
			scorerankings[i] = (i > 0 && scores[i].getExscore() == scores[i - 1].getExscore()) ? scorerankings[i - 1] : i + 1;
		}
		
		if(!firstUpdate) {
			prevrank = irrank;	
		}
		this.scores = scores;
		this.scorerankings = scorerankings;
		this.playertypes = playertypes;
        irtotal = scores.length;
        Arrays.fill(lamps, 0);
        irrank = 0;
        localrank = 0;
        for(int i = 0;i < scores.length;i++) {
			playertypes[i] = rivalid.contains(scores[i].id) ? PLAYER_RIVAL : PLAYER_NONE;
        	if(Objects.equals(player.id, scores[i].id)) {
            	irrank = scorerankings[i];
    			playertypes[i] = PLAYER_YOU;
        	} else if(irrank == 0 && scores[i].player != null && scores[i].player.length() == 0) {
            	// TODO 旧方式のため後で削除
            	irrank = scorerankings[i];
    			playertypes[i] = PLAYER_YOU;
            }
            if(localscore != null && localrank == 0 && scores[i].getExscore() <=  localscore.getExscore()) {
            	localrank = scorerankings[i];
            }
            lamps[scores[i].clear.id]++;
        }
        
        if(firstUpdate && localrank != 0) {
        	prevrank = Math.max(irrank, localrank);
        }
        
		state = FINISH;
        lastUpdateTime = System.currentTimeMillis();
	}
	
	/**
	 * 選択されている楽曲の現在のIR順位を返す
	 * 
	 * @return 現在のIR順位
	 */
	public int getRank() {
		return irrank;
	}

	/**
	 * 選択されている楽曲の以前のIR順位を返す
	 * 
	 * @return 以前のIR順位
	 */
	public int getPreviousRank() {
		return prevrank;
	}
	
	/**
	 * 選択されている楽曲のローカルスコアでの想定IR順位を返す
	 * 
	 * @return ローカルスコアでの想定IR順位
	 */
	public int getLocalRank() {
		return localrank;
	}
	
	/**
	 * IR上の総プレイ人数を返す
	 * 
	 * @return 総プレイ人数
	 */
	public int getTotalPlayer() {
		return irtotal;
	}

	/**
	 * IR上のindexに対応したプレイヤーのスコアデータを返す

	 * @param index インデックス
	 * @return 対応するスコアデータ。indexに対応したスコアデータが存在しない場合はnull
	 */
	public IRScoreData getScore(int index) {
		if(scores != null && index >= 0 && index < scores.length) {
			return scores[index];			
		}
		return null;
	}
	
	/**
	 * IR上のindexに対応したプレイヤーの順位を返す

	 * @param index インデックス
	 * @return 対応するスコアデータの順位。indexに対応したスコアデータが存在しない場合はInteger.MIN_VALUEl
	 */
	public int getScoreRanking(int index) {
		if(scorerankings != null && index >= 0 && index < scorerankings.length) {
			return scorerankings[index];			
		}
		return Integer.MIN_VALUE;
	}
	
	public int getPlayerType(int index) {
		if(playertypes != null && index >= 0 && index < playertypes.length) {
			return playertypes[index];			
		}
		return Integer.MIN_VALUE;
	}
	
	/**
	 * スクロール位置(0-1)を返す
	 *
	 * @param offset 先頭に表示しているindex
	 * @param rows スキンの一覧が一度に表示する行数。1に達すると最後の行が一番下に来る。一覧がなければ0で、全人数に対する割合になる
	 */
	public float getPosition(int offset, int rows) {
		if (rows <= 0) return (float) offset / Math.max(1, irtotal);
		final int last = irtotal - rows;
		return last <= 0 ? 0 : (float) Math.min(offset, last) / last;
	}

	/**
	 * スクロール位置(0-1)に対応する、先頭に表示するindexを返す。{@link #getPosition}の逆
	 */
	public int getOffset(float position, int rows) {
		return rows <= 0 ? (int) (Math.max(1, irtotal) * position)
				: Math.round(Math.max(0, irtotal - rows) * position);
	}

	public int getClearCount(int clearType) {
		return lamps[clearType];
	}
	
	public int getState() {
		return state;
	}
	
	/**
	 * RankingDataの最終更新時間を返す
	 * 
	 * @return RankingDataの最終更新時間(ms)
	 */
	public long getLastUpdateTime() {
		return lastUpdateTime;
	}
}

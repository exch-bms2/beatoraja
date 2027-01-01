package bms.player.beatoraja.result;

import static bms.player.beatoraja.ClearType.NoPlay;

import java.util.Arrays;

import com.badlogic.gdx.math.MathUtils;

import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.skin.SkinPreloader;
import bms.player.beatoraja.skin.SkinType;

public abstract class AbstractResult extends MainState {

	/**
	 * 状態
	 */
	protected volatile int state;

	public static final int STATE_OFFLINE = 0;
	/**
	 * 状態:IR送信中
	 */
	public static final int STATE_IR_PROCESSING = 1;
	/**
	 * 状態:IR処理完了
	 */
	public static final int STATE_IR_FINISHED = 2;

	/** ゲームの終了時に、送信中のスコアを待つ時間 / how long leaving the game waits for scores being sent */
	protected static final long IR_SEND_WAIT_MILLIS = 5000;

	/**
	 * ランキングデータ
	 */
	protected RankingData ranking;
	/**
	 * ランキング表示位置
	 */
	protected int rankingOffset = 0;
	/**
	 * スキンの一覧に一度に表示する行数。ホイールとスライダーでは最後の行が一番下に来る位置で止める。一覧がなければ0
	 */
	private int rankingRows;
	/**
	 * 全ノーツの平均ズレ(us)
	 */
	protected long avgduration;
	/**
	 * タイミング分布
	 */
	protected TimingDistribution timingDistribution;

	/**
	 * タイミング分布レンジ
	 */
	final int distRange = 150;
	/**
	 * 各リプレイデータ状態
	 */
	protected ReplayStatus[] saveReplay = new ReplayStatus[REPLAY_SIZE];
	protected static final int REPLAY_SIZE = 4;
	
	protected int gaugeType;

	/**
	 * 旧スコアデータ
	 */
	protected ScoreData oldscore = new ScoreData();

	public AbstractResult(GameContext main, MainStateType type) {
		super(main, type);
		timingDistribution = new TimingDistribution(distRange);
	}

	/** タイマーと PlayerResource を指定して作る(スキンプレビューのデモ画面用) */
	protected AbstractResult(GameContext main, MainStateType type, TimerManager timer, PlayerResource resource) {
		super(main, type, timer, resource);
		timingDistribution = new TimingDistribution(distRange);
	}
	
	/** これまでの自己ベストを読めたか。読めないまま比べると、どの条件でも「更新」になる。 / Whether the previous best could be read. */
	protected boolean previousBestKnown = true;

	protected interface BestReader {
		ScoreData read() throws java.sql.SQLException;
	}

	/** 自己ベストを読む。なければ空のスコア。 / Reads the previous best, or an empty score if there is none. */
	protected final ScoreData readPreviousBest(BestReader reader) {
		try {
			final ScoreData best = reader.read();
			previousBestKnown = true;
			return best != null ? best : new ScoreData();
		} catch (java.sql.SQLException e) {
			java.util.logging.Logger.getGlobal().severe("自己ベスト取得時の例外:" + e.getMessage());
			previousBestKnown = false;
			return new ScoreData();
		}
	}

	protected final void noticeScoreNotSaved() {
		if (main.getMessageRenderer() != null) {
			main.getMessageRenderer().addMessage("スコアを保存できませんでした (score.db が使用中の可能性があります)", 10000,
					com.badlogic.gdx.graphics.Color.RED, 0);
		}
	}

	/** スキンの送信失敗表示に出ない失敗を知らせる。 / Reports a failure that the skin's own send status does not show. */
	protected final void noticeIRFailure(String message) {
		if (main.getMessageRenderer() != null) {
			main.getMessageRenderer().addMessage(message, 5000, com.badlogic.gdx.graphics.Color.ORANGE, 0);
		}
	}

	/** Result screens are reused; absent scores must expose the same values as a fresh screen. */
	protected final void resetResultScore() {
		super.getScoreDataProperty().clear();
		oldscore = new ScoreData();
		previousBestKnown = true;
		avgduration = 0;
		timingDistribution.clear();
		state = STATE_OFFLINE;
		ranking = null;
		rankingOffset = 0;
		rankingRows = 0;
	}

	/** この画面の間に、選曲画面のスキンを用意する。 / Prepares the skin of song select during this screen. */
	protected final void prepareSelectSkin() {
		SkinPreloader.prepareAfterFirstFrames(resource.getPlayerConfig().getSkinConfig(SkinType.MUSIC_SELECT, PlaySide.P1));
	}

	public ReplayStatus getReplayStatus(int index) {
		return saveReplay[index];
	}

	/**
	 * リプレイ自動保存条件
	 *
	 * @author exch
	 */
	public enum ReplayAutoSaveConstraint {

		/**
		 * 保存しない
		 */
		NOTHING {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return false;
			}
		},
		/**
		 * スコア更新時に保存
		 */
		SCORE_UPDATE {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getRuleScore() > oldscore.getRuleScore();
			}
		},
		/**
		 * スコア同数以上時に保存
		 */
		SCORE_UPDATE_OR_EQUAL {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getRuleScore() >= oldscore.getRuleScore();
			}
		},
		/**
		 * ミスカウント更新時に保存
		 */
		MISSCOUNT_UPDATE {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getMinbp() < oldscore.getMinbp() || oldscore.getClear() == NoPlay.id;
			}
		},
		/**
		 * ミスカウント同数以下時に保存
		 */
		MISSCOUNT_UPDATE_OR_EQUAL {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getMinbp() <= oldscore.getMinbp() || oldscore.getClear() == NoPlay.id;
			}
		},
		/**
		 * 最大コンボ数更新時に保存
		 */
		MAXCOMBO_UPDATE {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getCombo() > oldscore.getCombo();
			}
		},
		/**
		 * 最大コンボ数同数以上時に保存
		 */
		MAXCOMBO_UPDATE_OR_EQUAL {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getCombo() >= oldscore.getCombo();
			}
		},
		/**
		 * クリアランプ更新時に保存
		 */
		CLEAR_UPDATE {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getClear() > oldscore.getClear();
			}
		},
		/**
		 * クリアランプ同等以上時に保存
		 */
		CLEAR_UPDATE_OR_EQUAL {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getClear() >= oldscore.getClear();
			}
		},
		/**
		 * 何かしらの更新があれば保存
		 */
		ANYONE_UPDATE {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return newscore.getClear() > oldscore.getClear() || newscore.getCombo() > oldscore.getCombo() ||
						newscore.getMinbp() < oldscore.getMinbp() || newscore.getRuleScore() > oldscore.getRuleScore();
			}
		},
		/**
		 * 常時保存
		 */
		ALWAYS {
			@Override
			public boolean isQualified(ScoreData oldscore, ScoreData newscore) {
				return true;
			}
		};

		/**
		 * リプレイ保存条件を満たしているかどうか判定する
		 *
		 * @param oldscore 旧スコアデータ
		 * @param newscore 新スコアデータ
		 * @return リプレイ保存条件を満たしていればtrue
		 */
		public abstract boolean isQualified(ScoreData oldscore, ScoreData newscore);

		public static ReplayAutoSaveConstraint get(int index) {
			if (index < 0 || index >= values().length) {
				return NOTHING;
			}
			return values()[index];
		}
	}

	/**
	 * リプレイデータ状態
	 *
	 * @author exch
	 */
	public enum ReplayStatus {
		EXIST, NOT_EXIST, SAVED;
	}

	public int getGaugeType() {
		return gaugeType;
	}
	public bms.player.beatoraja.play.judge.AbstractGrooveGauge getDisplayGauge() { return resource.getGrooveGauge(); }
	public com.badlogic.gdx.utils.FloatArray[] getDisplayGaugeSamples() { return resource.getGauge(); }

	public float getDisplayGaugeValue() {
		return getGaugeHistoryValue(getDisplayGaugeSamples(), getGaugeType());
	}

	protected static float getGaugeHistoryValue(com.badlogic.gdx.utils.FloatArray[] history, int type) {
		if (history == null || type < 0 || type >= history.length) return 0;
		var values = history[type];
		return values != null && values.size > 0 ? values.get(values.size - 1) : 0;
	}
	
	public int getState() {
		return state;
	}
	
	public RankingData getRankingData() {
		return ranking;
	}
	
	public int getIRRank() {
		return ranking != null ? ranking.getRank() : 0;
	}
	
	public int getOldIRRank() {
		return ranking != null ? ranking.getPreviousRank() : 0;
	}
	
	public int getIRTotalPlayer() {
		return ranking != null ? ranking.getTotalPlayer() : 0;
	}
	
	public long getAverageDuration() {
		return avgduration;
	}
	
	public abstract ScoreData getNewScore();
	
	public ScoreData getOldScore() {
		return oldscore;
	}	

	public ScoreData getDisplayScore() {
		return getNewScore();
	}

	public ScoreData getDisplayOldScore() {
		return getOldScore();
	}
	
	public TimingDistribution getTimingDistribution() {
		return timingDistribution;
	}

	public void input() {
		BMSPlayerInputProcessor input = main.getInputProcessor();
		int mov = -input.getScroll();
		input.resetScroll();
		if (mov != 0 && ranking != null) {
			final int last = Math.max(0, ranking.getTotalPlayer() - Math.max(1, rankingRows));
			rankingOffset = MathUtils.clamp(Math.min(rankingOffset, last) + mov, 0, last);
		}
	}
	
	public int getRankingOffset() {
		return rankingOffset;
	}
	
	public void setRankingOffset(int offset) {
		rankingOffset = Math.max(0, offset);
	}

	public void setRankingRows(int rows) {
		rankingRows = Math.max(1, rows);
	}

	public float getRankingPosition() {
		return ranking != null ? ranking.getPosition(rankingOffset, rankingRows) : rankingOffset;
	}
	
	public void setRankingPosition(float value) {
		// 一覧がないときの1は、最後の行より後を指す
		if (value >= 0 && (rankingRows > 0 ? value <= 1 : value < 1)) {
			rankingOffset = ranking != null ? ranking.getOffset(value, rankingRows) : 0;
		}
	}

	/**
	 *
	 *
	 * @author KEH
	 */
	public static class TimingDistribution {
		private final int arrayCenter;
		private int[] dist;
		private float average;
		private float stdDev;

		public TimingDistribution(int range) {
			this.arrayCenter = range;
			this.dist = new int[range * 2 + 1];
		}

		public void statisticValueCalcuate() {
			int count = 0;
			int sum = 0;
			float sumf = 0;

			for (int i = 0; i < dist.length; i++) {
				count += dist[i];
				sum += dist[i] * (i - arrayCenter);
			}

			if (count == 0) {
				return;
			}

			average = sum * 1.0f / count;

			for (int i = 0; i < dist.length; i++) {
				sumf += dist[i] * (i - arrayCenter - average) * (i - arrayCenter - average);
			}

			stdDev = (float) Math.sqrt(sumf / count);
		}

		public void clear() {
			Arrays.fill(dist, 0);
			average = stdDev = 0;
		}

		public void init() {
			clear();
			average = Float.MAX_VALUE;
			stdDev = -1.0f;
		}

		public void add(int timing) {
			if (-arrayCenter <= timing && timing <= arrayCenter) {
				dist[timing + arrayCenter]++;
			}
		}

		public int[] getTimingDistribution() {
			return dist;
		}

		public float getAverage() {
			return average;
		}

		public float getStdDev() {
			return stdDev;
		}

		public int getArrayCenter() {
			return arrayCenter;
		}

	}
}

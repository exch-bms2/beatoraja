package bms.player.beatoraja.select;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.function.Supplier;

import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.GradeBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.song.SongData;

/**
 * 選択中の曲・コースのIRランキングと、その表示位置。
 * カーソルが止まってしばらくしてから読み込み、読み込んだものは一定時間使い回す。
 */
final class SelectedRanking {

	/** カーソルが止まってから読み込むまでの時間(ms) */
	private static final int LOAD_DELAY = 5000;
	/** 読み込んだランキングを使い回す時間(ms) */
	private static final int RELOAD_INTERVAL = 10 * 60 * 1000;

	private final GameContext main;
	private final PlayerConfig config;
	private final TimerManager timer;

	private RankingData current;
	/** カーソルが止まってから次に読み込むまでの時間(ms)。読み込む予定がなければ -1 */
	private long loadDelay = -1;
	/** ランキング表示位置 */
	private int offset;
	/** スキンの一覧に一度に表示するランキングの行数。一覧がなければ0 */
	private int rows;

	SelectedRanking(GameContext main, PlayerConfig config, TimerManager timer) {
		this.main = main;
		this.config = config;
		this.timer = timer;
	}

	RankingData get() {
		return current;
	}

	void set(RankingData ranking) {
		current = ranking;
	}

	long getLoadDelay() {
		return loadDelay;
	}

	/** 選択が変わったとき、読み込み済みのランキングに切り替え、次に読み込む時刻を決める */
	void selectionChanged(Bar selected) {
		current = null;
		loadDelay = -1;
		if (main.getIRStatus().length == 0) {
			return;
		}
		if (selected instanceof SongBar bar && bar.existsSong()) {
			current = main.getRankingDataCache().get(bar.getSongData(), config.getLnmode());
		} else if (selected instanceof GradeBar bar && bar.existsAllSongs()) {
			current = main.getRankingDataCache().get(bar.getCourseData(), lnmode(bar.getCourseData()));
		} else {
			return;
		}
		loadDelay = (current != null
				? Math.max(RELOAD_INTERVAL - (System.currentTimeMillis() - current.getLastUpdateTime()), 0) : 0) + LOAD_DELAY;
	}

	/**
	 * 読み込む時刻になっていれば読み込み、IR接続タイマーを今の状態に合わせる
	 *
	 * @param starting プレイを始めるところか。始めるときは読み込まない
	 * @param score IRに送る自己スコア
	 */
	void update(Bar selected, boolean starting, Supplier<ScoreData> score) {
		if (loadDelay != -1 && timer.getNowTime() > timer.getTimer(TIMER_SONGBAR_CHANGE) + loadDelay) {
			loadDelay = -1;
			if (!starting && selected instanceof SongBar bar && bar.existsSong()) {
				load(cached(bar.getSongData()), config.getLnmode(), bar.getSongData(), score.get());
			}
			if (!starting && selected instanceof GradeBar bar && bar.existsAllSongs()) {
				load(cached(bar.getCourseData()), lnmode(bar.getCourseData()), bar.getCourseData(), score.get());
			}
		}
		final int state = current != null ? current.getState() : -1;
		timer.switchTimer(TIMER_IR_CONNECT_BEGIN, state == RankingData.ACCESS);
		timer.switchTimer(TIMER_IR_CONNECT_SUCCESS, state == RankingData.FINISH);
		timer.switchTimer(TIMER_IR_CONNECT_FAIL, state == RankingData.FAIL);
	}

	/** プレイする曲のランキングがまだなければ、空のものを用意する */
	void prepare(SongData song) {
		if (main.getIRStatus().length > 0 && current == null) {
			current = new RankingData();
			main.getRankingDataCache().put(song, config.getLnmode(), current);
		}
	}

	/** プレイするコースのランキングがまだなければ、空のものを用意する */
	void prepare(CourseData course) {
		if (main.getIRStatus().length > 0 && current == null) {
			current = new RankingData();
			main.getRankingDataCache().put(course, lnmode(course), current);
		}
	}

	/** コースの順位は、コースのプレイに使う LN モードで送られている / Courses are ranked under the LN mode they are played with */
	private int lnmode(CourseData course) {
		return CourseData.CourseDataConstraint.lnMode(course.getConstraint(), config.getLnmode());
	}

	private void load(RankingData ranking, int lnmode, Object chart, ScoreData score) {
		ranking.load(main.getIRStatus(), main.getRivalDataAccessor(), lnmode, chart, score);
		current = ranking;
	}

	/** 曲のランキング。まだなければ空のものを作る */
	private RankingData cached(SongData song) {
		RankingData ranking = main.getRankingDataCache().get(song, config.getLnmode());
		if (ranking == null) {
			ranking = new RankingData();
			main.getRankingDataCache().put(song, config.getLnmode(), ranking);
		}
		return ranking;
	}

	/** コースのランキング。まだなければ空のものを作る */
	private RankingData cached(CourseData course) {
		RankingData ranking = main.getRankingDataCache().get(course, lnmode(course));
		if (ranking == null) {
			ranking = new RankingData();
			main.getRankingDataCache().put(course, lnmode(course), ranking);
		}
		return ranking;
	}

	int getOffset() {
		return offset;
	}

	void setOffset(int offset) {
		this.offset = Math.max(0, offset);
	}

	void setRows(int rows) {
		this.rows = Math.max(1, rows);
	}

	/** スキンを読み込む前に、一覧がない状態に戻す */
	void clearRows() {
		rows = 0;
	}

	float getPosition() {
		return current != null ? current.getPosition(offset, rows) : offset;
	}

	void setPosition(float value) {
		// 一覧がないときの1は、最後の行より後を指す
		if (value >= 0 && (rows > 0 ? value <= 1 : value < 1)) {
			offset = current != null ? current.getOffset(value, rows) : 0;
		}
	}
}

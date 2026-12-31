package bms.player.beatoraja.preview;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.IRPlayerData;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.pattern.ModeModifier;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.ir.IRScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.skin.SkinTimingVisualizer;
import bms.player.beatoraja.song.SongData;

/**
 * スキンプレビューで表示する固定のデータ。ユーザーの曲・スコアのデータベースや BMS ファイルは読まない。
 *
 * <p>譜面はメモリ上で作り、プレイ結果は乱数の種を固定した疑似プレイで作る。毎回同じ内容になる。</p>
 */
public final class PreviewFixtures {

	/** 曲の長さ(ms) */
	static final int LENGTH = 120_000;
	static final double BPM = 150;
	/** 疑似プレイの日時(2026-01-01 00:00 UTC、秒) */
	static final long PLAY_DATE = 1_767_225_600L;

	private PreviewFixtures() {
	}

	/** 決定画面などで表示する曲(譜面付き) */
	public static SongData song() {
		return song(chart("Skin Preview", "[ANOTHER]", 1));
	}

	static SongData song(BMSModel model) {
		final SongData song = new SongData(model, false);
		song.setSubartist(model.getSubArtist());
		song.setDifficulty(model.getDifficulty());
		return song;
	}

	/**
	 * 7鍵の譜面を作る。BPM 150、2分。密度に波があり、ノーツ分布グラフに山と谷ができる。
	 *
	 * @param seed ノーツ配置の乱数の種
	 */
	static BMSModel chart(String title, String subtitle, long seed) {
		final Mode mode = Mode.BEAT_7K;
		final Random random = new Random(seed);
		final List<TimeLine> timelines = new ArrayList<>();
		final int step = (int) (60_000 / BPM / 4); // 16分
		for (int time = 0; time <= LENGTH; time += step) {
			final TimeLine tl = new TimeLine(time / (60_000 / BPM * 4), time * 1000L, mode.key);
			tl.setBPM(BPM);
			tl.setSectionLine(time % (step * 16) == 0);
			if (time >= 2000 && time <= LENGTH - 4000) {
				// 30秒周期の密度の波(0.35〜1.65)
				final double wave = Math.sin(Math.PI * time / 30_000.0);
				final double density = 0.35 + 1.3 * wave * wave;
				for (int lane = 0; lane < mode.key; lane++) {
					final double p = (mode.isScratchKey(lane) ? 0.08 : 0.14) * density;
					if (random.nextDouble() < p) {
						tl.setNote(lane, new NormalNote(-1));
					}
				}
			}
			timelines.add(tl);
		}
		final BMSModel model = new BMSModel();
		model.setMode(mode);
		model.setTitle(title);
		model.setSubTitle(subtitle);
		model.setArtist("beatoraja");
		model.setSubArtist("preview chart");
		model.setGenre("PREVIEW");
		model.setPlaylevel("12");
		model.setDifficulty(4);
		model.setBpm(BPM);
		model.setJudgerank(100);
		model.setTotal(300);
		model.setWavList(new String[0]);
		model.setBgaList(new String[0]);
		model.setSHA256(String.format("%064x", seed));
		model.setMD5(String.format("%032x", seed));
		model.setAllTimeLine(timelines.toArray(TimeLine[]::new));
		BMSPlayerRule.validate(model);
		return model;
	}

	/** プレイ画面のデモの譜面の長さ(ms) */
	static final int PLAY_LENGTH = 32_000;

	/**
	 * プレイ画面のデモの譜面。BPM 150、約30秒。通常ノーツ・ロングノーツ・地雷を含み、密度に波がある。
	 *
	 * @param mode 鍵盤の種類(スキンの種別に合わせる)
	 */
	static BMSModel playChart(Mode mode) {
		final Random random = new Random(31);
		final int step = (int) (60_000 / BPM / 4); // 16分
		final TimeLine[] timelines = new TimeLine[PLAY_LENGTH / step + 1];
		for (int i = 0; i < timelines.length; i++) {
			final int time = i * step;
			final TimeLine tl = timelines[i] = new TimeLine(time / (60_000 / BPM * 4), time * 1000L, mode.key);
			tl.setBPM(BPM);
			tl.setSectionLine(i % 16 == 0);
		}
		// ロングノーツの終わりまで、そのレーンには置かない
		final int[] busyUntil = new int[mode.key];
		for (int i = 0; i < timelines.length; i++) {
			final int time = i * step;
			if (time < 1600 || time > PLAY_LENGTH - 2400) {
				continue;
			}
			// 12秒周期の密度の波(0.4〜1.6)
			final double wave = Math.sin(Math.PI * time / 12_000.0);
			final double density = 0.4 + 1.2 * wave * wave;
			for (int lane = 0; lane < mode.key; lane++) {
				if (i <= busyUntil[lane]) {
					continue;
				}
				final double r = random.nextDouble();
				final double p = (mode.isScratchKey(lane) ? 0.06 : 0.11) * density;
				if (r < p * 0.12 && i + 12 < timelines.length) {
					// ロングノーツ(4〜12 ステップ)
					final int end = i + 4 + random.nextInt(9);
					final LongNote start = new LongNote(-1);
					final LongNote tail = new LongNote(-2);
					// setPair は置いた位置(section)で始点・終点を決めるので、置いてから組にする
					timelines[i].setNote(lane, start);
					timelines[end].setNote(lane, tail);
					start.setPair(tail);
					busyUntil[lane] = end + 1;
				} else if (r < p) {
					timelines[i].setNote(lane, new NormalNote(-1));
				} else if (r < p + 0.004) {
					timelines[i].setNote(lane, new MineNote(-1, 10));
				}
			}
		}
		final BMSModel model = new BMSModel();
		model.setMode(mode);
		model.setTitle("Skin Preview");
		model.setSubTitle("[ANOTHER]");
		model.setArtist("beatoraja");
		model.setSubArtist("preview chart");
		model.setGenre("PREVIEW");
		model.setPlaylevel("12");
		model.setDifficulty(4);
		model.setBpm(BPM);
		model.setJudgerank(100);
		model.setTotal(300);
		model.setWavList(new String[0]);
		model.setBgaList(new String[0]);
		model.setSHA256(String.format("%064x", 31));
		model.setMD5(String.format("%032x", 31));
		model.setAllTimeLine(timelines);
		BMSPlayerRule.validate(model);
		return model;
	}

	/**
	 * プレイ画面のデータを PlayerResource に入れる(オートプレイ)。自己ベストとターゲットは同じ譜面の疑似プレイ。
	 * 譜面はスキンの種別に合わせる。BATTLE は SP の譜面を、本物のプレイと同じ変換(KEY MODE CONVERT の BATTLE)で左右に複製する
	 *
	 * @return 自己ベストとターゲット
	 */
	static ScoreData[] play(PlayerResource resource, SkinType type) {
		final BMSModel model = playChart(type.getMode());
		if (type.isBattle()) {
			new ModeModifier(new KeyModeConvert.Setting(KeyModeConvert.BATTLE,
					KeyModeConvert.Setting.DEFAULT_SEVEN_TO_NINE_PATTERN, 0, 0), 0).modify(model);
		}
		return play(resource, model, type.isBattle() ? 2 : 1);
	}

	/**
	 * @param sides 譜面のレーンを分ける人数。BATTLE は 2 で、自己ベストとターゲットは片側の分
	 */
	private static ScoreData[] play(PlayerResource resource, BMSModel model, int sides) {
		resource.setPlayMode(BMSPlayerMode.AUTOPLAY);
		resource.setBMSModel(model);
		resource.setSongdata(song(model));
		resource.setReplayData(new ReplayData());
		final ScoreData best = play(model, 41, 0.6, gauge(model, resource, false), false, false, 2, 0, sides).score();
		final ScoreData target = play(model, 42, 0.8, gauge(model, resource, false), false, false, 2, sides - 1, sides).score();
		resource.setTargetScoreData(target);
		resource.setRivalScoreData(target);
		return new ScoreData[] { best, target };
	}

	/**
	 * 疑似プレイの結果。
	 *
	 * @param gaugeLog ゲージ種別ごとの 500ms ごとの値(本物のプレイと同じ形式)
	 */
	record Play(ScoreData score, AbstractGrooveGauge gauge, FloatArray[] gaugeLog) {
	}

	/**
	 * 譜面を疑似プレイする。判定は乱数の種で決まる。
	 *
	 * @param skill 0〜1。高いほど PGREAT が多く、BAD・POOR が少ない
	 * @param gauge 使うゲージ(コースでは曲をまたいで引き継ぐ)
	 * @param applyToNotes ノーツに判定とズレを書き込むか(リザルトのグラフ用。過去のスコアを作るときは false)
	 */
	static Play play(BMSModel model, long seed, double skill, AbstractGrooveGauge gauge, boolean applyToNotes) {
		return play(model, seed, skill, gauge, applyToNotes, false);
	}

	/**
	 * @param noMiss BAD・POOR を出さない(フルコンボ)。ゲージが 0 になったら(閉店)、残りのノーツは判定しない
	 */
	static Play play(BMSModel model, long seed, double skill, AbstractGrooveGauge gauge, boolean applyToNotes,
			boolean noMiss) {
		return play(model, seed, skill, gauge, applyToNotes, noMiss, 2);
	}

	/**
	 * @param collapseAt この位置(譜面の長さに対する割合)から先は全部見逃す(POOR)。失敗のシナリオ用。1 より大きければ崩れない
	 */
	static Play play(BMSModel model, long seed, double skill, AbstractGrooveGauge gauge, boolean applyToNotes,
			boolean noMiss, double collapseAt) {
		return play(model, seed, skill, gauge, applyToNotes, noMiss, collapseAt, 0, 1);
	}

	/**
	 * @param side 遊ぶ側(0 から)。{@code sides} が 1 なら全部のレーン
	 * @param sides 譜面のレーンを何人で分けるか。BATTLE は 2
	 */
	private static Play play(BMSModel model, long seed, double skill, AbstractGrooveGauge gauge, boolean applyToNotes,
			boolean noMiss, double collapseAt, int side, int sides) {
		final Random random = new Random(seed);
		final Mode mode = model.getMode();
		final int lanes = mode.key / sides;
		final ScoreData score = new ScoreData(mode);
		final FloatArray[] log = new FloatArray[gauge.getGaugeTypeLength()];
		for (int i = 0; i < log.length; i++) {
			log[i] = new FloatArray();
		}
		int combo = 0, maxcombo = 0, bp = 0, judged = 0;
		long duration = 0;
		gauge.trackDepletion(score::getPassnotes);
		final int lastTime = model.getLastNoteTime();
		for (TimeLine tl : model.getAllTimeLines()) {
			appendGauge(log, gauge, tl.getTime());
			for (int lane = lanes * side; lane < lanes * (side + 1); lane++) {
				final Note note = tl.getNote(lane);
				// 地雷とロングノーツの終わりは判定しない(ロングノーツは始まりで1つ)
				if (note == null || note instanceof MineNote || (note instanceof LongNote ln && ln.isEnd())) {
					continue;
				}
				if (gauge.isFailed()) {
					// 閉店した後のノーツは判定しない(BP に数える)
					bp++;
					continue;
				}
				// 曲の中盤(55〜65%)は難所として判定を悪くする
				final double position = (double) tl.getTime() / lastTime;
				final int rolled = position >= collapseAt ? 4
						: judge(random, position > 0.55 && position < 0.65 ? skill - 0.35 : skill);
				final int judge = noMiss ? Math.min(rolled, 2) : rolled;
				final long microFast = judge == 4 ? -1_000_000L : timing(random, judge);
				score.addJudgeCount(judge, microFast >= 0, 1);
				score.setPassnotes(score.getPassnotes() + 1);
				gauge.update(judge);
				if (judge <= 2) {
					maxcombo = Math.max(maxcombo, ++combo);
				} else {
					combo = 0;
					bp++;
				}
				if (judge != 4) {
					duration += Math.abs(microFast);
					judged++;
				}
				if (applyToNotes) {
					note.setState(judge + 1);
					note.setMicroPlayTime(microFast);
				}
			}
		}
		appendGauge(log, gauge, lastTime + 500);

		score.setSha256(model.getSHA256());
		score.setMode(mode.id);
		score.setNotes(model.getTotalNotes() / sides);
		score.setCombo(maxcombo);
		score.setMinbp(bp);
		score.setTotalDuration(duration);
		score.setAvgjudge(judged > 0 ? duration / judged : 0);
		score.setGauge(gauge.getType());
		score.setPlaycount(12);
		score.setClearcount(5);
		score.setDate(PLAY_DATE);
		score.setPlaytime(model.getLastTime() / 1000);
		final ClearType clear = clearType(gauge, bp, score);
		score.setClear(clear.id);
		score.setGaugeProgress(gauge.getProgress(score.getPassnotes(), score.getNotes(), clear));
		return new Play(score, gauge, log);
	}

	private static void appendGauge(FloatArray[] log, AbstractGrooveGauge gauge, int time) {
		for (int type = 0; type < log.length; type++) {
			while (log[type].size <= time / 500) {
				log[type].add(gauge.getValue(type));
			}
		}
	}

	/** 判定(0:PG 1:GR 2:GD 3:BD 4:PR)。skill 0〜1 で割合が変わる */
	private static int judge(Random random, double skill) {
		final double s = Math.max(0, Math.min(1, skill));
		final double[] weight = { 0.45 + 0.35 * s, 0.33 - 0.18 * s, 0.12 - 0.10 * s, 0.05 - 0.035 * s, 0.05 - 0.035 * s };
		double r = random.nextDouble();
		for (int judge = 0; judge < weight.length; judge++) {
			r -= weight[judge];
			if (r < 0) {
				return judge;
			}
		}
		return 0;
	}

	/** 判定に応じたズレ(us)。正が FAST */
	private static long timing(Random random, int judge) {
		final int[] from = { 0, 18, 40, 90 };
		final int[] to = { 18, 40, 90, 140 };
		final long ms = from[judge] * 1000L + (long) (random.nextDouble() * (to[judge] - from[judge]) * 1000);
		return random.nextDouble() < 0.55 ? ms : -ms;
	}

	private static ClearType clearType(AbstractGrooveGauge gauge, int bp, ScoreData score) {
		if (!gauge.isQualified()) {
			return ClearType.Failed;
		}
		if (bp == 0) {
			return score.getJudgeCount(2) > 0 ? ClearType.FullCombo
					: score.getJudgeCount(1) > 0 ? ClearType.Perfect : ClearType.Max;
		}
		return gauge.getClearType();
	}

	/** 本物のプレイと同じゲージ。ゲージの種類はプレイヤー設定のもの */
	static AbstractGrooveGauge gauge(BMSModel model, PlayerResource resource, boolean course) {
		final int type = Math.max(0, Math.min(AbstractGrooveGauge.HAZARD, resource.getPlayerConfig().getGauge()));
		return GrooveGauge.create(model, type, course ? 1 : 0, null);
	}

	/**
	 * リザルト画面のデータを PlayerResource に入れる。今回のスコア・自己ベスト・ターゲット・ゲージの推移・
	 * ノーツごとの判定(ノーツ分布・タイミング分布のグラフ用)。
	 *
	 * @return 自己ベスト(今回より前のスコア)
	 */
	static ScoreData result(PlayerResource resource) {
		return result(resource, RESULT_CLEAR);
	}

	/** リザルトのシナリオ: 自己ベスト更新のクリア・フルコンボ・失敗・BATTLE(1P の勝ち) */
	static final int RESULT_CLEAR = 0, RESULT_FULL_COMBO = 1, RESULT_FAILED = 2, RESULT_BATTLE = 3;
	static final List<String> RESULT_SCENARIOS = List.of("CLEAR", "FULL COMBO", "FAILED", "BATTLE");

	/**
	 * @param scenario {@link #RESULT_CLEAR} など
	 */
	static ScoreData result(PlayerResource resource, int scenario) {
		final BMSModel model = chart("Skin Preview", "[ANOTHER]", 1);
		resource.setPlayMode(BMSPlayerMode.PLAY);
		resource.setBMSModel(model);
		resource.setSongdata(song(model));
		resource.setReplayData(new ReplayData());
		resource.setBattleGauge(null, null);
		resource.setBattleTiming(null);
		if (scenario == RESULT_BATTLE) {
			return battleResult(resource, model);
		}

		final Play best = play(model, 11, 0.55, gauge(model, resource, false), false);
		final Play target = play(model, 12, 0.75, gauge(model, resource, false), false);
		final Play now = switch (scenario) {
			case RESULT_FULL_COMBO -> play(model, 14, 0.95, gauge(model, resource, false), true, true);
			// 後半で崩れて、ゲージが足りずに終わる
			case RESULT_FAILED -> play(model, 15, 0.4, gauge(model, resource, false), true, false, 0.5);
			default -> play(model, 13, 0.85, gauge(model, resource, false), true);
		};
		resource.setScoreData(now.score());
		resource.setGrooveGauge(now.gauge());
		resource.setGauge(now.gaugeLog());
		resource.setMaxcombo(now.score().getCombo());
		resource.setTargetScoreData(target.score());
		resource.setRivalScoreData(target.score());
		return best.score();
	}

	/** BATTLE の結果。譜面を左右に複製し、1P と 2P が別々に遊ぶ。ターゲットは 2P のスコアで、自己ベストはない(本物と同じ) */
	private static ScoreData battleResult(PlayerResource resource, BMSModel model) {
		// ゲージは片側の譜面で決まるので、複製する前に作る
		final AbstractGrooveGauge gauge = gauge(model, resource, false), gauge2P = gauge(model, resource, false);
		final KeyModeConvert.Setting battle = new KeyModeConvert.Setting(KeyModeConvert.BATTLE,
				KeyModeConvert.Setting.DEFAULT_SEVEN_TO_NINE_PATTERN, 0, 0);
		new ModeModifier(battle, 0).modify(model);
		battle.writeTo(resource.getReplayData());
		final Play now = play(model, 13, 0.85, gauge, true, false, 2, 0, 2);
		final Play now2P = play(model, 16, 0.6, gauge2P, true, false, 2, 1, 2);
		resource.setScoreData(now.score());
		resource.setGrooveGauge(now.gauge());
		resource.setGauge(now.gaugeLog());
		resource.setMaxcombo(now.score().getCombo());
		resource.setTargetScoreData(now2P.score());
		resource.setRivalScoreData(now2P.score());
		resource.setBattleGauge(now2P.gauge(), now2P.gaugeLog());
		resource.setBattleTiming(new PlayerResource.TimingData(timings(model, 1, 2),
				SkinTimingVisualizer.getJudgeArea(resource)));
		return new ScoreData();
	}

	/**
	 * コースリザルト画面のデータを PlayerResource に入れる。4曲のコース(段位ゲージ)を通しで疑似プレイする。
	 *
	 * @return 自己ベスト(今回より前のコーススコア)
	 */
	static ScoreData courseResult(PlayerResource resource) {
		return courseResult(resource, COURSE_CLEAR);
	}

	/** コースリザルトのシナリオ: 合格・3曲目で閉店 */
	static final int COURSE_CLEAR = 0, COURSE_FAILED = 1;
	static final List<String> COURSE_SCENARIOS = List.of("CLEAR", "FAILED");

	/**
	 * @param scenario {@link #COURSE_CLEAR} など
	 */
	static ScoreData courseResult(PlayerResource resource, int scenario) {
		final String[] stages = { "Skin Preview Stage 1", "Skin Preview Stage 2", "Skin Preview Stage 3", "Skin Preview Final" };
		final BMSModel[] models = new BMSModel[stages.length];
		for (int i = 0; i < models.length; i++) {
			models[i] = chart(stages[i], "[ANOTHER]", 101 + i);
		}
		final CourseData course = new CourseData();
		course.setName("Skin Preview Course");
		course.setSong(models);
		course.setConstraint(new CourseData.CourseDataConstraint[] { CourseData.CourseDataConstraint.CLASS });
		course.setRelease(false);

		resource.setPlayMode(BMSPlayerMode.PLAY);
		resource.setCourseData(course);
		resource.setCourseBMSModels(models);
		resource.setReplayData(new ReplayData());
		resource.getCourseGauge().clear();

		final AbstractGrooveGauge gauge = gauge(models[0], resource, true);
		final ScoreData total = new ScoreData(models[0].getMode());
		final int[] distribution = new int[301];
		int notes = 0, bp = 0, maxcombo = 0;
		long duration = 0;
		Play last = null;
		int played = 0;
		for (int i = 0; i < models.length; i++) {
			if (gauge.isFailed()) {
				// 閉店した後の曲はプレイしない。ゲージの推移は本物と同じく 0 で埋める
				notes += models[i].getTotalNotes();
				bp += models[i].getTotalNotes();
				final FloatArray[] empty = new FloatArray[gauge.getGaugeTypeLength()];
				for (int type = 0; type < empty.length; type++) {
					empty[type] = new FloatArray();
					for (int t = 0; t < (models[i].getLastNoteTime() + 500) / 500; t++) {
						empty[type].add(0f);
					}
				}
				resource.addCourseGauge(empty);
				continue;
			}
			// FAILED: 3曲目の途中で崩れて閉店する
			last = play(models[i], 201 + i, 0.8 - 0.05 * i, gauge, true, false,
					scenario == COURSE_FAILED && i == 2 ? 0.3 : 2);
			played = i;
			final ScoreData s = last.score();
			for (int judge = 0; judge < 6; judge++) {
				total.addJudgeCount(judge, true, s.getJudgeCount(judge, true));
				total.addJudgeCount(judge, false, s.getJudgeCount(judge, false));
			}
			total.setPassnotes(total.getPassnotes() + s.getPassnotes());
			notes += s.getNotes();
			bp += s.getMinbp();
			duration += s.getTotalDuration();
			maxcombo = Math.max(maxcombo, s.getCombo());
			total.addPlaytime(s.getPlaytime());
			resource.addCourseGauge(last.gaugeLog());
			addTiming(models[i], distribution);
		}
		total.setNotes(notes);
		total.setMinbp(bp);
		total.setTotalDuration(duration);
		total.setCombo(maxcombo);
		total.setAvgjudge(notes > 0 ? duration / notes : 0);
		total.setGauge(gauge.getType());
		total.setDate(PLAY_DATE);
		total.setPlaycount(4);
		total.setClear(clearType(gauge, bp, total).id);

		// 最後にプレイした曲(閉店したらその曲)
		resource.setBMSModel(models[played]);
		resource.setSongdata(song(models[played]));
		resource.setScoreData(last.score());
		resource.setGrooveGauge(gauge);
		resource.setGauge(last.gaugeLog());
		resource.setMaxcombo(maxcombo);
		resource.setCourseScoreData(total);
		resource.setCourseTimingDistribution(distribution);

		// 自己ベスト: 同じコースを少し下手に通した結果
		final AbstractGrooveGauge bestGauge = gauge(models[0], resource, true);
		final ScoreData best = new ScoreData(models[0].getMode());
		int bestBp = 0;
		for (int i = 0; i < models.length; i++) {
			final ScoreData s = play(models[i], 301 + i, 0.6, bestGauge, false).score();
			for (int judge = 0; judge < 6; judge++) {
				best.addJudgeCount(judge, true, s.getJudgeCount(judge, true));
				best.addJudgeCount(judge, false, s.getJudgeCount(judge, false));
			}
			bestBp += s.getMinbp();
		}
		best.setNotes(notes);
		best.setMinbp(bestBp);
		best.setClear(clearType(bestGauge, bestBp, best).id);
		return best;
	}

	/**
	 * 選曲画面に並べる譜面。所持曲として表示するため、実在しないパスを入れる(ファイルは読まない)。
	 *
	 * @param difficulty 1:BEGINNER 〜 5:INSANE
	 */
	static SongData selectChart(String title, String subtitle, long seed, int difficulty, int level) {
		final BMSModel model = chart(title, subtitle, seed);
		model.setDifficulty(difficulty);
		model.setPlaylevel(String.valueOf(level));
		final SongData song = song(model);
		song.setLevel(level);
		song.setPath("preview/" + model.getSHA256() + ".bms");
		song.setAdddate((int) PLAY_DATE);
		return song;
	}

	/** 選曲画面の自己ベスト。同じ譜面の疑似プレイの結果に、指定のクリアランプを付ける */
	static ScoreData selectScore(SongData song, PlayerResource resource, long seed, double skill, ClearType clear) {
		final BMSModel model = song.getBMSModel();
		final ScoreData score = play(model, seed, skill, gauge(model, resource, false), false).score();
		score.setClear(clear.id);
		if (clear.id >= ClearType.FullCombo.id) {
			score.setMinbp(0);
			score.setCombo(model.getTotalNotes());
		}
		score.setNextClear(NextClear.of(score, model.getMode(), SecondaryScoringRule.BEATORAJA));
		return score;
	}

	/**
	 * 判定の割合だけで作るスコア(IR ランキングの他のプレイヤー・コースの自己ベスト用)
	 *
	 * @param rate EX スコアの割合(0〜1)
	 */
	static ScoreData scoreOf(String sha256, int notes, double rate, ClearType clear) {
		final double r = Math.max(0.5, Math.min(1, rate));
		final int miss = clear.id >= ClearType.FullCombo.id ? 0 : (int) Math.round(notes * (1 - r) * 0.2);
		final int pg = Math.max(0, Math.min(notes - miss, (int) Math.round(notes * (2 * r - 1))));
		final int gr = Math.max(0, notes - pg - miss);
		final ScoreData score = new ScoreData(Mode.BEAT_7K);
		score.setSha256(sha256);
		score.setEpg(pg - pg / 2);
		score.setLpg(pg / 2);
		score.setEgr(gr / 2);
		score.setLgr(gr - gr / 2);
		score.setEbd(miss / 3);
		score.setLpr(miss - miss / 3);
		score.setNotes(notes);
		score.setPassnotes(notes);
		score.setMinbp(miss + miss / 2);
		score.setCombo(miss == 0 ? notes : notes / (miss + 1) + miss);
		score.setClear(clear.id);
		score.setPlaycount(3 + (int) (r * 20));
		score.setClearcount(clear.id > ClearType.Failed.id ? 2 + (int) (r * 10) : 0);
		score.setDate(PLAY_DATE);
		return score;
	}

	/** IR ランキングの「自分」の ID */
	static final String RANKING_PLAYER_ID = "preview-you";
	private static final RivalDataAccessor NO_RIVALS = new RivalDataAccessor();

	/**
	 * IR ランキング。他のプレイヤーのスコアは乱数の種で決まる。自分のスコア(mine)があれば順位に入れる
	 *
	 * @param players 他のプレイヤーの人数
	 */
	static RankingData ranking(String sha256, int notes, ScoreData mine, int players, long seed) {
		final Random random = new Random(seed);
		final List<IRScoreData> scores = new ArrayList<>();
		for (int i = 0; i < players; i++) {
			final double rate = 0.97 - 0.42 * i / Math.max(1, players - 1) + (random.nextDouble() - 0.5) * 0.02;
			final ClearType clear = rate > 0.95 ? ClearType.FullCombo : rate > 0.88 ? ClearType.ExHard
					: rate > 0.8 ? ClearType.Hard : rate > 0.7 ? ClearType.Normal
					: rate > 0.62 ? ClearType.Easy : rate > 0.58 ? ClearType.AssistEasy : ClearType.Failed;
			final ScoreData score = scoreOf(sha256, notes, rate, clear);
			score.setPlayer(String.format("PLAYER %02d", i + 1));
			score.setID("preview-" + i);
			scores.add(new IRScoreData(score));
		}
		if (mine != null) {
			// 自己ベストに IR 上の名前を付ける(表示には使わない値)
			mine.setPlayer("YOU");
			mine.setID(RANKING_PLAYER_ID);
			scores.add(new IRScoreData(mine));
		}
		final RankingData ranking = new RankingData();
		ranking.updateScore("", new IRPlayerData(RANKING_PLAYER_ID, "YOU", ""), NO_RIVALS,
				scores.toArray(IRScoreData[]::new), mine);
		return ranking;
	}

	/** ノーツに書き込んだズレを、タイミング分布(±150ms、1ms刻み)に足す */
	static void addTiming(BMSModel model, int[] distribution) {
		addTiming(model, distribution, 0, 1);
	}

	/** {@code sides} 人で分けたレーンのうち、{@code side} 人目(0 から)のズレだけを足す */
	static void addTiming(BMSModel model, int[] distribution, int side, int sides) {
		final int center = distribution.length / 2;
		for (int t : timings(model, side, sides)) {
			if (-center <= t && t <= center) {
				distribution[t + center]++;
			}
		}
	}

	private static int[] timings(BMSModel model, int side, int sides) {
		final int lanes = model.getMode().key / sides;
		return Arrays.stream(model.getAllTimeLines())
				.flatMap(tl -> IntStream.range(lanes * side, lanes * (side + 1)).mapToObj(tl::getNote))
				.filter(n -> n != null && n.getState() >= 1).mapToInt(Note::getPlayTime).toArray();
	}
}

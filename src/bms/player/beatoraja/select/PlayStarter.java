package bms.player.beatoraja.select;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Supplier;
import java.util.logging.Logger;
import java.util.stream.Stream;

import bms.model.BMSModel;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Queue;

import bms.player.beatoraja.BMSPlayerMode;
import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.GameContext;
import bms.player.beatoraja.MainStateType;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.CourseScoring;
import bms.player.beatoraja.play.PrimaryScoringSelection;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.select.MusicSelector.ChartReplicationMode;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.song.SongData;

/**
 * 選んだ曲・コース・フォルダを読み込み、曲決定画面に進む処理
 */
final class PlayStarter {

	private final GameContext main;
	private final PlayerResource resource;
	private final PlayerConfig config;
	private final BarManager manager;
	private final SelectedRanking ranking;
	private final Supplier<PlaySide> playSide;

	/** 選曲画面に戻ったときにスコアを読み直す曲・コース */
	private SongData playedSong;
	private CourseData playedCourse;
	/** コースのために変えた LN の扱いや譜面オプションを戻す処理。変えていなければ null / Restores the LN mode and lane options changed for a course */
	private Runnable restoreOptions;

	PlayStarter(GameContext main, PlayerResource resource, PlayerConfig config, BarManager manager,
			SelectedRanking ranking, Supplier<PlaySide> playSide) {
		this.main = main;
		this.resource = resource;
		this.config = config;
		this.manager = manager;
		this.ranking = ranking;
		this.playSide = playSide;
	}

	/** 前にプレイした曲・コースの採点方法とスコアを読み直す */
	void refreshPlayedScores(ScoreDataCache scores) {
		final int played = config.getLnmode();
		restoreOptions();
		if (playedSong != null) {
			config.refreshChartScoringPlan(playedSong.getSha256());
			scores.update(playedSong, config.getLnmode());
			playedSong = null;
		}
		if (playedCourse != null) {
			for (SongData sd : playedCourse.getSong()) {
				config.refreshChartScoringPlan(sd.getSha256());
				scores.update(sd, config.getLnmode());
				// スコアはコースの LN モードで保存されている / The scores were saved under the LN mode of the course
				if (played != config.getLnmode()) scores.update(sd, played);
			}
			playedCourse = null;
		}
	}

	/** コースのために変えた設定を元に戻す / Gives the player back the options a course changed */
	void restoreOptions() {
		if (restoreOptions != null) {
			restoreOptions.run();
			restoreOptions = null;
		}
	}

	/** 選択中のバーのプレイを始める。コースは練習できないので、通常のプレイにする */
	void start(Bar current, BMSPlayerMode mode) {
		final BMSPlayerMode courseMode = mode.mode == BMSPlayerMode.Mode.PRACTICE ? BMSPlayerMode.PLAY : mode;
		if (current instanceof SongBar song) {
			readChart(song.getSongData(), current, mode);
		} else if (current instanceof ExecutableBar bar) {
			readChart(bar.getSongData(), current, mode);
		} else if (current instanceof GradeBar) {
			readCourse(courseMode);
		} else if (current instanceof RandomCourseBar) {
			readRandomCourse(courseMode);
		} else if (current instanceof DirectoryBar folder && mode.mode == BMSPlayerMode.Mode.AUTOPLAY) {
			autoPlay(folder);
		}
	}

	/** フォルダの曲を続けて自動演奏する */
	private void autoPlay(DirectoryBar folder) {
		final Path[] paths = Stream.of(folder.getChildren())
				.filter(bar -> bar instanceof SongBar song && song.getSongData() != null && song.getSongData().getPath() != null)
				.map(bar -> Paths.get(((SongBar) bar).getSongData().getPath())).toArray(Path[]::new);
		if (paths.length > 0) {
			resource.clear();
			resource.setPlaySide(playSide.get());
			resource.setAutoPlaySongs(paths, false);
			if (resource.nextSong()) {
				main.changeState(MainStateType.DECIDE);
			}
		}
	}

	private void readChart(SongData song, Bar current, BMSPlayerMode mode) {
		resource.clear();
		resource.setPlaySide(playSide.get());
		if (resource.setBMSFile(Paths.get(song.getPath()), mode)) {
			// TODO 表名、フォルダ名をPlayerResource上でも重複実施している
			final Queue<DirectoryBar> dir = manager.getDirectory();
			if(dir.size > 0 && !(dir.last() instanceof SameFolderBar)) {
				Array<String> urls = new Array<String>(resource.getConfig().getTableURL());

				boolean isdtable = false;
				for (DirectoryBar bar : dir) {
					if (bar instanceof TableBar) {
						String currenturl = ((TableBar) bar).getUrl();
						if (currenturl != null && urls.contains(currenturl, false)) {
							isdtable = true;
							resource.setTablename(bar.getTitle());
						}
					}
					if (bar instanceof HashBar && isdtable) {
						resource.setTablelevel(bar.getTitle());
						break;
					}
				}
			}
			
			ranking.prepare(song);
			resource.setRankingData(ranking.get());
			ScoreData rival = current.getRivalScore();
			resource.setRivalScoreData(rival);
			resource.setChartOption(chartOption(rival, mode));
			
			playedSong = song;
			main.changeState(MainStateType.DECIDE);
		} else {
			main.getMessageRenderer().addMessage("Failed to loading BMS : Song not found, or Song has error", 1200, Color.RED, 1);
		}
	}

	/** 譜面オプションの複製設定に従って、ライバルやリプレイから配置を引き継ぐ。引き継がないときは null */
	private ReplayData chartOption(ScoreData rival, BMSPlayerMode mode) {
		ReplayData chartOption = null;
		ReplayData replay;
		switch(ChartReplicationMode.get(config.getChartReplicationMode())) {
		// TODO 通常オプションもここに入れて渡す？
			case NONE -> {}
			case RIVALCHART -> {
				if(rival != null) {
					chartOption = new ReplayData();
					chartOption.randomoption = rival.getOption() % 10;
					chartOption.randomoption2 = (rival.getOption() / 10) % 10;
					chartOption.doubleoption = rival.getOption() / 100;
					chartOption.randomoptionseed = rival.getSeed() % (65536 * 256);
					chartOption.randomoption2seed = rival.getSeed() / (65536 * 256);
//					chartOption.rand = rival.getRandom();
				}
			}
			case RIVALOPTION -> {
				if(rival != null) {
					chartOption = new ReplayData();
					chartOption.randomoption = rival.getOption() % 10;
					chartOption.randomoption2 = (rival.getOption() / 10) % 10;
					chartOption.doubleoption = rival.getOption() / 100;
				}
			}
			case REPLAYCHART -> {
				replay = main.getPlayDataAccessor().readReplayData(resource.getBMSModel(), config.getLnmode(), mode.id);
				if (replay != null) {
					chartOption = new ReplayData();
					chartOption.randomoption = replay.randomoption;
					chartOption.randomoptionseed = replay.randomoptionseed;
					chartOption.randomLuck = replay.randomLuck;
					chartOption.laneShufflePattern = replay.laneShufflePattern;
					chartOption.randomoption2 = replay.randomoption2;
					chartOption.randomoption2seed = replay.randomoption2seed;
					chartOption.doubleoption = replay.doubleoption;
					KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE).writeTo(chartOption);
					chartOption.rand = replay.rand;
				}
			}
			case REPLAYOPTION -> {
				replay = main.getPlayDataAccessor().readReplayData(resource.getBMSModel(), config.getLnmode(), mode.id);
				if (replay != null) {
					chartOption = new ReplayData();
					chartOption.randomoption = replay.randomoption;
					chartOption.randomoption2 = replay.randomoption2;
					chartOption.doubleoption = replay.doubleoption;
					KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE).writeTo(chartOption);
				}
			}
		}
		return chartOption;
	}

	private void readCourse(BMSPlayerMode mode) {
		final GradeBar gradeBar = (GradeBar) manager.getSelected();
		if (!gradeBar.existsAllSongs()) {
			Logger.getGlobal().info("段位の楽曲が揃っていません");
			return;
		}

		if (!loadCourse(mode, gradeBar)) {
			main.getMessageRenderer().addMessage("Failed to loading Course : Some of songs not found", 1200, Color.RED, 1);
			Logger.getGlobal().info("段位の楽曲が揃っていません");
		}
	}

	private void readRandomCourse(BMSPlayerMode mode) {
		final RandomCourseBar randomCourseBar = (RandomCourseBar) manager.getSelected();
		if (!randomCourseBar.existsAllSongs()) {
			Logger.getGlobal().info("ランダムコースの楽曲が揃っていません");
			return;
		}

		randomCourseBar.getCourseData().lotterySongDatas(main);
		final GradeBar gradeBar = new GradeBar(randomCourseBar.getCourseData().createCourseData());
		if (!gradeBar.existsAllSongs()) {
			main.getMessageRenderer().addMessage("Failed to loading Random Course : Some of songs not found", 1200, Color.RED, 1);
			Logger.getGlobal().info("ランダムコースの楽曲が揃っていません");
			return;
		}

		if (loadCourse(mode, gradeBar)) {
			manager.addRandomCourse(gradeBar, manager.getDirectoryString());
			manager.updateBar();
			manager.setSelected(gradeBar);
		} else {
			main.getMessageRenderer().addMessage("Failed to loading Random Course : Some of songs not found", 1200, Color.RED, 1);
			Logger.getGlobal().info("ランダムコースの楽曲が揃っていません");
		}
	}

	/**
	 * LR2 の判定方式のコースのために、LN と段位の譜面オプションを固定する。選曲画面に戻ったら元に戻す。
	 *
	 * Fixes the LN mode, and the lane options of a dan, until the selection screen comes back.
	 *
	 * @return 選ばれていた譜面オプションを正規にしたか / whether selected lane options were dropped
	 */
	private boolean fixLr2Options(BMSPlayerMode mode, CourseData.CourseDataConstraint[] constraints) {
		final int random = config.getRandom(), random2 = config.getRandom2();
		final int doubleOption = config.getDoubleoption(), lnmode = config.getLnmode();
		restoreOptions = () -> {
			config.setRandom(random);
			config.setRandom2(random2);
			config.setDoubleoption(doubleOption);
			config.setLnmode(lnmode);
		};
		config.setLnmode(0);
		// リプレイの配置はリプレイに記録されている
		if (mode.mode != BMSPlayerMode.Mode.PLAY || !CourseData.CourseDataConstraint.isClassCourse(constraints)) return false;
		config.setRandom(0);
		config.setRandom2(0);
		config.setDoubleoption(0);
		final boolean dp = Stream.of(resource.getCourseBMSModels()).anyMatch(model -> model.getMode().player == 2);
		return random != 0 || dp && (random2 != 0 || doubleOption != 0);
	}

	/** コースの1曲目をコースの制約で読み直し、曲決定画面に進む。読めなければオプションを元に戻す */
	boolean loadCourse(BMSPlayerMode mode, GradeBar gradeBar) {
		resource.clear();
		resource.setPlaySide(playSide.get());
		final SongData[] songs = gradeBar.getSongDatas();
		final Path[] files = Stream.of(songs).map(song -> Paths.get(song.getPath())).toArray(Path[]::new);
		if (resource.setCourseBMSFiles(files)) {
			final CourseData.CourseDataConstraint[] constraints = gradeBar.getCourseData().getConstraint();
			int random = config.getRandom(), random2 = config.getRandom2();
			int doubleOption = config.getDoubleoption(), lnmode = config.getLnmode();
			if (mode.mode == BMSPlayerMode.Mode.PLAY || mode.mode == BMSPlayerMode.Mode.AUTOPLAY) {
				for (CourseData.CourseDataConstraint constraint : constraints) {
					switch (constraint) {
						case CLASS -> {
							config.setRandom(0);
							config.setRandom2(0);
							config.setDoubleoption(0);
						}
						case MIRROR -> {
							if (config.getRandom() == 1) {
								config.setRandom2(1);
								config.setDoubleoption(1);
							} else {
								config.setRandom(0);
								config.setRandom2(0);
								config.setDoubleoption(0);
							}
						}
						case RANDOM -> {
							if (config.getRandom() > 5) {
								config.setRandom(0);
							}
							if (config.getRandom2() > 5) {
								config.setRandom2(0);
							}
						}
						default -> {}
					}
				}
			}
			// リプレイもコースの LN モードで記録されている / Replays are recorded under the LN mode of the course too
			config.setLnmode(CourseData.CourseDataConstraint.lnMode(constraints, lnmode));
			final PrimaryScoringSelection scoring = mode.mode == BMSPlayerMode.Mode.PLAY || mode.mode == BMSPlayerMode.Mode.REPLAY
					? CourseScoring.resolve(config, resource.getCourseBMSModels(), constraints) : null;
			boolean normalized = false;
			if (scoring != null && !scoring.isStandard()) {
				normalized = fixLr2Options(mode, constraints);
			}
			// The first chart is decoded again with the course options. It may no longer be readable.
			// 種類の無い LN のノーツ数は LN の扱いで変わるので、扱いを変えたら全曲を読み直す。 / Undefined LNs count differently per LN mode.
			final boolean reload = lnmode != config.getLnmode()
					&& Stream.of(resource.getCourseBMSModels()).anyMatch(BMSModel::containsUndefinedLongNote);
			if (reload && !resource.setCourseBMSFiles(files) || !resource.setBMSFile(files[0], mode)) {
				restoreOptions = null;
				config.setRandom(random);
				config.setRandom2(random2);
				config.setDoubleoption(doubleOption);
				config.setLnmode(lnmode);
				resource.clear();
				return false;
			}
			if (lnmode != config.getLnmode()) {
				// コースの LN モードはコースの間だけ使う / The LN mode of the course applies only until the selection screen comes back
				final Runnable restoreOthers = restoreOptions;
				restoreOptions = () -> {
					if (restoreOthers != null) restoreOthers.run();
					config.setLnmode(lnmode);
				};
			}
			gradeBar.getCourseData().setSong(resource.getCourseBMSModels());
			resource.setCourseData(gradeBar.getCourseData());
			if (mode.mode == BMSPlayerMode.Mode.PLAY && scoring != null) {
				resource.setCourseScoring(scoring);
				if (!scoring.isStandard()) Logger.getGlobal().info("LR2 の判定方式でコースを開始します");
				else Logger.getGlobal().info("コースを beatoraja の判定方式で開始します : " + scoring.reason());
				if (normalized && main.getMessageRenderer() != null) {
					main.getMessageRenderer().addMessage("LR2 の段位は正規のみのため、譜面オプションを正規にしました", 3000, Color.YELLOW, 1);
				}
			}
			playedCourse = gradeBar.getCourseData();

			ranking.prepare(gradeBar.getCourseData());
			
			RankingData songrank = main.getRankingDataCache().get(songs[0], config.getLnmode());
			if(main.getIRStatus().length > 0 && songrank == null) {
				songrank = new RankingData();
				main.getRankingDataCache().put(songs[0], config.getLnmode(), songrank);
			}
			resource.setRankingData(songrank);
			resource.setRivalScoreData(null);
			resource.setChartOption(null);

			main.changeState(MainStateType.DECIDE);
			return true;
		}
		return false;
	}
}

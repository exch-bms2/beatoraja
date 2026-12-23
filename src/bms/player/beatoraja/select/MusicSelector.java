package bms.player.beatoraja.select;

import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;
import static bms.player.beatoraja.input.keyboard.KeyboardShortcut.MASK_CTRL;

import java.nio.file.*;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.utils.*;

import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.*;
import bms.player.beatoraja.score.ScoreDatabaseAccessor.ScoreDataCollector;
import bms.player.beatoraja.diagnostics.StartupDiagnostics;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;

import bms.player.beatoraja.input.text.TextInputDiagnostics;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.song.preview.PreviewMusicProcessor;

/**
 * 選曲部分。 楽曲一覧とカーソルが指す楽曲のステータスを表示し、選択した楽曲を 曲決定部分に渡す。
 *
 * @author exch
 */
public class MusicSelector extends MainState {
	private PlaySide selectedPlaySide = PlaySide.P1;

	public PlaySide getSelectedPlaySide() {
		return config.isIndependentPlaySides() ? selectedPlaySide : PlaySide.P1;
	}

	// TODO　ミラーランダム段位のスコア表示

	private int selectedreplay;

	/**
	 * 楽曲DBアクセサ
	 */
	private SongDatabaseAccessor songdb;

	public static final ModeFilter[] MODE = ModeFilter.values();
	public static final DifficultyFilter[] DIFFICULTY = DifficultyFilter.values();

	/**
	 * 保存可能な最大リプレイ数
	 */
	public static final int REPLAY = 4;

	private PlayerConfig config;

	/**
	 * 楽曲プレビュー処理
	 */
	private PreviewMusicProcessor preview;

	/**
	 * 楽曲バー描画用
	 */
	private BarRenderer bar;
	
	private final BarManager manager = new BarManager(this);
	
	private MusicSelectInputProcessor musicinput;

	/**
	 * 楽曲が選択されてからbmsを読み込むまでの時間(ms)
	 */
	private final int notesGraphDuration = 350;
	
	private final int rankingDuration = 5000;
	private final int rankingReloadDuration = 10 * 60 * 1000;
	
	private long currentRankingDuration = -1;

	private SelectionGraphLoader graphLoader;
	private boolean showNoteGraph = false;

	private ScoreDataCache scorecache;
	private int scoringContext;
	private ScoreDataCache rivalcache;
	
	protected RankingData currentir;
	/**
	 * ランキング表示位置
	 */
	protected int rankingOffset = 0;
	/**
	 * スキンの一覧に一度に表示するランキングの行数。一覧がなければ0
	 */
	private int rankingRows;

	private PlayerInformation rival;
	
	private int panelstate;
	private int clickPanel;

	private BMSPlayerMode play = null;

	private SongData playedsong = null;
	private CourseData playedcourse = null;

	private PixmapResourcePool banners;

	private PixmapResourcePool stagefiles;
	private SelectionImages images;
	private Bar[] imageBars;
	private int imageIndex;
	private boolean firstCreation = true;

	public MusicSelector(GameContext main, boolean songUpdated) {
		super(main, MainStateType.MUSICSELECT);
		this.config = main.getPlayerResource().getPlayerConfig();

		songdb = main.getSongDatabase();

		final PlayDataAccessor pda = main.getPlayDataAccessor();

			scorecache = new PrimaryScoreDataCache(pda, main.getPlayerConfig());
			scoringContext = ((PrimaryScoreDataCache) scorecache).selectionContext();
		
		try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.SELECT_BAR_INIT)) {
			bar = new BarRenderer(this, manager);
			manager.init();
			timing.outcome(StartupDiagnostics.Outcome.OK);
		}
		banners = new PixmapResourcePool(resource.getConfig().getBannerPixmapGen());
		stagefiles = new PixmapResourcePool(resource.getConfig().getStagefilePixmapGen());
		musicinput = new MusicSelectInputProcessor(this);

		if (!songUpdated && main.getPlayerResource().getConfig().isUpdatesong()) {
			main.updateSong(null);
		}
	}

	/**
	 * 本体と共有しないタイマー・PlayerResource で作る(スキンプレビューのデモ画面用)。
	 * 楽曲 DB・スコア DB・難易度表・IR は使わない。表示するバーは {@link BarManager#setBars} で渡す
	 */
	protected MusicSelector(GameContext main, TimerManager timer, PlayerResource resource) {
		super(main, MainStateType.MUSICSELECT, timer, resource);
		this.config = resource.getPlayerConfig();
		scorecache = new ScoreDataCache() {
			@Override
			protected ScoreData readScoreDatasFromSource(SongData song, int lnmode) {
				return null;
			}

			@Override
			protected void readScoreDatasFromSource(ScoreDataCollector collector, SongData[] songs, int lnmode) {
			}
		};
		bar = new BarRenderer(this, manager);
		banners = new PixmapResourcePool(resource.getConfig().getBannerPixmapGen());
		stagefiles = new PixmapResourcePool(resource.getConfig().getStagefilePixmapGen());
		musicinput = new MusicSelectInputProcessor(this);
	}
	
	public void setRival(PlayerInformation rival) {
		final RivalDataAccessor rivals = main.getRivalDataAccessor();
		final int index = IntStream.range(0, rivals.getRivalCount()).filter(i -> rival == rivals.getRivalInformation(i)).findFirst().orElse(-1);
		this.rival = index != -1 ? rivals.getRivalInformation(index) : null;
		rivalcache = index != -1 ? rivals.getRivalScoreDataCache(index) : null;
		manager.updateBar();
		Logger.getGlobal().info("Rival変更:" + (rival != null ? rival.getName() : "なし"));
	}

	public PlayerInformation getRival() {
		return rival;
	}

	@Override
	public ScoreDataProperty getScoreDataProperty() {
		final ScoreDataProperty properties = super.getScoreDataProperty();
		final Bar selected = manager != null ? manager.getSelected() : null;
		final ScoreData score = selected != null ? selected.getScore() : null;
		final ScoreData rival = selected != null ? selected.getRivalScore() : null;
		// Background loading publishes scores on the bar; update derived values on the reading thread.
		if (properties.getScoreData() != score || properties.getRivalScoreData() != rival) {
			properties.update(score, rival);
		}
		return properties;
	}

	public ScoreDataCache getScoreDataCache() {
		return scorecache;
	}

	public ScoreDataCache getRivalScoreDataCache() {
		return rivalcache;
	}
	public boolean canCompareRival() {
		return canCompareRival(getSelectedBar());
	}
	public boolean canCompareRival(Bar bar) {
		return !(bar instanceof SongBar song) || !(scorecache instanceof PrimaryScoreDataCache cache)
				|| cache.usesStandardRule(song.getSongData(), config.getLnmode());
	}
	public bms.player.beatoraja.play.PrimaryScoringSelection.ScoringInfo getSelectedScoringInfo() {
		return getSelectedBar() instanceof SongBar song && scorecache instanceof PrimaryScoreDataCache cache
				? cache.scoringInfo(song.getSongData(), config.getLnmode()) : null;
	}
	/** Courses use beatoraja; non-playable selections have no scoring rule. */
	public bms.player.beatoraja.play.SecondaryScoringRule getSelectedPrimaryScoringRule(boolean configured) {
		var selected = getSelectedBar();
		if (selected instanceof SongBar song && song.existsSong()) {
			if (!configured && scorecache instanceof PrimaryScoreDataCache cache)
				return cache.effectiveRule(song.getSongData(), config.getLnmode());
			if (configured) {
				var mode = java.util.Arrays.stream(bms.model.Mode.values())
						.filter(value -> value.id == song.getSongData().getMode()).findFirst().orElse(null);
				return config.getPrimaryScoringRule(mode);
			}
			return bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA;
		}
		return selected instanceof GradeBar || selected instanceof RandomCourseBar
				? bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA : null;
	}

	public void create() {
		manager.resumeLoading();
		images = new SelectionImages(banners, stagefiles);
		images.start();
		boolean initial = firstCreation;
		firstCreation = false;
		main.getSoundManager().shuffle();

		play = null;
		showNoteGraph = false;
		// 読めなかったときは前の値を残す。スキンは null を想定していない。 / Keep the old value if unreadable; skins expect non-null.
		final PlayerData playerdata = main.getPlayDataAccessor().readPlayerData();
		if (playerdata != null) {
			resource.setPlayerData(playerdata);
		}
		if (playedsong != null) {
			config.refreshChartScoringPlan(playedsong.getSha256());
			scorecache.update(playedsong, config.getLnmode());
			playedsong = null;
		}
		if (playedcourse != null) {
			for (SongData sd : playedcourse.getSong()) {
				config.refreshChartScoringPlan(sd.getSha256());
				scorecache.update(sd, config.getLnmode());
			}
			playedcourse = null;
		}

		// Building the initial bars may fire callbacks before the screen is ready.
		preview = null;

		final BMSPlayerInputProcessor input = main.getInputProcessor();
		var bindings = config.getMusicSelectInputConfig(getSelectedPlaySide());
		if (usesSideSelectionInput()) {
			input.rebindMusicSelectInputs(bindings);
			bar.resetSideInput();
		} else {
			input.setKeyboardConfig(bindings.getKeyboardConfig());
			input.setControllerConfig(bindings.getController());
			input.setMidiConfig(bindings.getMidiConfig());
		}
		try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.SELECT_BAR_BUILD, initial)) {
			boolean built = manager.updateBar();
			timing.outcome(built ? StartupDiagnostics.Outcome.OK : StartupDiagnostics.Outcome.FAILED);
		}

		try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.SELECT_SKIN_LOAD, initial)) {
			rankingRows = 0;
			loadSkin(SkinType.MUSIC_SELECT);
			timing.outcome(getSkin() != null ? StartupDiagnostics.Outcome.OK : StartupDiagnostics.Outcome.FAILED);
		}
	}

	public void prepare() {
		preview = main.enterSongPreview();
		preview.setDefault(getSound(SELECT));
		preview.start(null);
	}

	public void render() {
		int context = ((PrimaryScoreDataCache) scorecache).selectionContext();
		if (context != scoringContext) {
			scoringContext = context;
			manager.updateBar();
		}
		manager.updateIRTables();
		if (images != null && manager.currentsongs != null) {
			if (imageBars != manager.currentsongs || imageIndex != manager.selectedindex) {
				imageBars = manager.currentsongs;
				imageIndex = manager.selectedindex;
				images.request(imageBars, imageIndex);
			}
			if (images.takeChange()) loadSelectedSongImages();
		}
		final Bar current = manager.getSelected();
        if(timer.getNowTime() > getSkin().getInput()){
        	timer.switchTimer(TIMER_STARTINPUT, true);
        }
		if(timer.getNowTime(TIMER_SONGBAR_CHANGE) < 0) {
			timer.setTimerOn(TIMER_SONGBAR_CHANGE);
		}
		// draw song information
		resource.setSongdata(current instanceof SongBar ? ((SongBar) current).getSongData() : null);
		resource.setCourseData(current instanceof GradeBar ? ((GradeBar) current).getCourseData() : null);

		preview.selectionChanged(play == null ? resource.getSongdata() : null);

		if (graphLoader != null && (play != null || graphLoader.song != resource.getSongdata())) {
			stopGraphLoader();
			showNoteGraph = false;
		}
		// read bms information
		if (timer.getNowTime() > timer.getTimer(TIMER_SONGBAR_CHANGE) + notesGraphDuration && !showNoteGraph && play == null) {
			if (current instanceof SongBar && ((SongBar) current).existsSong()) {
				graphLoader = new SelectionGraphLoader(resource.getSongdata(), resource, config.getLnmode());
				graphLoader.start();
			}
			showNoteGraph = true;
		}
		// get ir ranking
		if (currentRankingDuration != -1 && timer.getNowTime() > timer.getTimer(TIMER_SONGBAR_CHANGE) + currentRankingDuration) {
			currentRankingDuration = -1;
			if (current instanceof SongBar && ((SongBar) current).existsSong() && play == null) {
				SongData song = ((SongBar) current).getSongData();
				RankingData irc = main.getRankingDataCache().get(song, config.getLnmode());
				if(irc == null) {
					irc = new RankingData();
					main.getRankingDataCache().put(song, config.getLnmode(), irc);
				}
				irc.load(main.getIRStatus(), main.getRivalDataAccessor(), main.getPlayerConfig().getLnmode(), song, getScoreDataProperty().getScoreData());
	            currentir = irc;
			}				
			if (current instanceof GradeBar && ((GradeBar) current).existsAllSongs() && play == null) {
				CourseData course = ((GradeBar) current).getCourseData();
				RankingData irc = main.getRankingDataCache().get(course, config.getLnmode());
				if(irc == null) {
					irc = new RankingData();
					main.getRankingDataCache().put(course, config.getLnmode(), irc);
				}
				irc.load(main.getIRStatus(), main.getRivalDataAccessor(), main.getPlayerConfig().getLnmode(), course, getScoreDataProperty().getScoreData());
	            currentir = irc;
			}				
		}
		final int irstate = currentir != null ? currentir.getState() : -1;
		timer.switchTimer(TIMER_IR_CONNECT_BEGIN, irstate == RankingData.ACCESS);
		timer.switchTimer(TIMER_IR_CONNECT_SUCCESS, irstate == RankingData.FINISH);
		timer.switchTimer(TIMER_IR_CONNECT_FAIL, irstate == RankingData.FAIL);

		if (play != null) {
			if (current instanceof SongBar) {
				SongData song = ((SongBar) current).getSongData();
				if (((SongBar) current).existsSong()) {
					readChart(song, current);					
				} else {
					execute(MusicSelectCommand.DOWNLOAD_SONG);
				}
			} else if (current instanceof ExecutableBar) {
				readChart(((ExecutableBar) current).getSongData(), current);					
			}else if (current instanceof GradeBar) {
				if (play.mode == BMSPlayerMode.Mode.PRACTICE) {
					play = BMSPlayerMode.PLAY;
				}
				readCourse(play);
			} else if (current instanceof RandomCourseBar) {
				if (play.mode == BMSPlayerMode.Mode.PRACTICE) {
					play = BMSPlayerMode.PLAY;
				}
				readRandomCourse(play);
			} else if (current instanceof DirectoryBar) {
				if(play.mode == BMSPlayerMode.Mode.AUTOPLAY) {
					final Path[] paths = Stream.of(((DirectoryBar) current).getChildren())
						.filter(bar -> (bar instanceof SongBar && ((SongBar) bar).getSongData() != null && ((SongBar) bar).getSongData().getPath() != null))
						.map(bar -> Paths.get(((SongBar) bar).getSongData().getPath())).toArray(Path[]::new);
					if(paths.length > 0) {
						resource.clear();
						resource.setPlaySide(getSelectedPlaySide());
						resource.setAutoPlaySongs(paths, false);
						if(resource.nextSong()) {
							main.changeState(MainStateType.DECIDE);
						}
					}
				}
			}
			play = null;
		}
	}

	public void input() {
		final BMSPlayerInputProcessor input = main.getInputProcessor();
		if (config.isIndependentPlaySides() && !getSkin().isTextInputActive()
				&& input.isActivated(KeyboardShortcut.SWITCH_PLAY_SIDE)) {
			selectedPlaySide = getSelectedPlaySide().other();
			if (usesSideSelectionInput()) {
				input.rebindMusicSelectInputs(config.getMusicSelectInputConfig(selectedPlaySide));
				bar.resetSideInput();
				return;
			}
		}

		if (!getSkin().isTextInputActive() && (input.getKeyBoardInputProcesseor().consumeShortcut(KeyboardShortcut.KEY_CONFIG)
				|| input.isControlKeyPressed(ControlKeys.NUM6, MASK_CTRL))) {
			main.changeState(MainStateType.CONFIG);
			return;
		} else if (input.isActivated(KeyboardShortcut.OPEN_SKIN_CONFIGURATION)) {
			main.changeState(MainStateType.SKINCONFIG);
			return;
		}

		musicinput.input();
	}

	private boolean usesSideSelectionInput() {
		return config.isIndependentPlaySides() && config.getMusicselectinput() == 0;
	}

	public void shutdown() {
		preview.leave();
		stopLoading();
	}

	private void stopLoading() {
		manager.suspendLoading();
		stopGraphLoader();
		if (images != null) {
			images.closeWindow();
			images = null;
			imageBars = null;
			banners = new PixmapResourcePool(resource.getConfig().getBannerPixmapGen());
			stagefiles = new PixmapResourcePool(resource.getConfig().getStagefilePixmapGen());
		}
	}

	public void search(String text) {
		TextInputDiagnostics.search("search-received", text, -1, false);
		if (text == null || text.isBlank()) {
			TextInputDiagnostics.search("search-skipped-blank", text, 0, false);
			return;
		}
		SearchWordBar swb = new SearchWordBar(this, text);
		int matches = swb.getChildren().length;
		TextInputDiagnostics.search("search-results", text, matches, false);
		if (matches > 0) {
			manager.addSearch(swb);
			TextInputDiagnostics.search("search-bar-added", text, matches, false);
			manager.updateBar(null);
			manager.setSelected(swb);
			if (TextInputDiagnostics.isEnabled()) TextInputDiagnostics.search("search-bar-selected", text, matches, manager.getSelected() == swb);
		}
	}
	
	public void select(Bar current) {
		if (current instanceof DirectoryBar dirbar) {
			if (manager.updateBar(dirbar)) {
				play(FOLDER_OPEN);
			}
			execute(MusicSelectCommand.RESET_REPLAY);
		} else {
			play = BMSPlayerMode.PLAY;
		}
	}

	/** Move the cursor straight to an item of the current list. */
	public void moveSelection(int index) {
		if (index == manager.getSelectedIndex() || manager.getBarAt(index) == null) return;
		manager.setSelectedIndex(index);
		play(SCRATCH);
		selectedBarMoved();
	}

	public int getSelectedReplay() {
		return  selectedreplay;
	}

	public void setSelectedReplay(int index) {
		selectedreplay = index;
	}

	public void execute(MusicSelectCommand command) {
		command.function.accept(this);
	}

	private void readChart(SongData song, Bar current) {
		resource.clear();
		resource.setPlaySide(getSelectedPlaySide());
		if (resource.setBMSFile(Paths.get(song.getPath()), play)) {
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
			
			if(main.getIRStatus().length > 0 && currentir == null) {
				currentir = new RankingData();
				main.getRankingDataCache().put(song, config.getLnmode(), currentir);
			}
			resource.setRankingData(currentir);
			ScoreData rival = current.getRivalScore();
			resource.setRivalScoreData(rival);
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
					replay = main.getPlayDataAccessor().readReplayData(resource.getBMSModel(), config.getLnmode(), play.id);
					if (replay != null) {
						chartOption = new ReplayData();
						chartOption.randomoption = replay.randomoption;
						chartOption.randomoptionseed = replay.randomoptionseed;
						chartOption.randomLuck = replay.randomLuck;
						chartOption.randomoption2 = replay.randomoption2;
						chartOption.randomoption2seed = replay.randomoption2seed;
						chartOption.doubleoption = replay.doubleoption;
						KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE).writeTo(chartOption);
						chartOption.rand = replay.rand;
					}
				}
				case REPLAYOPTION -> {
					replay = main.getPlayDataAccessor().readReplayData(resource.getBMSModel(), config.getLnmode(), play.id);
					if (replay != null) {
						chartOption = new ReplayData();
						chartOption.randomoption = replay.randomoption;
						chartOption.randomoption2 = replay.randomoption2;
						chartOption.doubleoption = replay.doubleoption;
						KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE).writeTo(chartOption);
					}
				}
			}
			resource.setChartOption(chartOption);
			
			playedsong = song;
			main.changeState(MainStateType.DECIDE);
		} else {
			main.getMessageRenderer().addMessage("Failed to loading BMS : Song not found, or Song has error", 1200, Color.RED, 1);
		}
	}
	
	private void readCourse(BMSPlayerMode mode) {
		final GradeBar gradeBar = (GradeBar) manager.getSelected();
		if (!gradeBar.existsAllSongs()) {
			Logger.getGlobal().info("段位の楽曲が揃っていません");
			return;
		}

		if (!_readCourse(mode, gradeBar)) {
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

		if (_readCourse(mode, gradeBar)) {
			manager.addRandomCourse(gradeBar, manager.getDirectoryString());
			manager.updateBar();
			manager.setSelected(gradeBar);
		} else {
			main.getMessageRenderer().addMessage("Failed to loading Random Course : Some of songs not found", 1200, Color.RED, 1);
			Logger.getGlobal().info("ランダムコースの楽曲が揃っていません");
		}
	}

	private boolean _readCourse(BMSPlayerMode mode, GradeBar gradeBar) {
		resource.clear();
		resource.setPlaySide(getSelectedPlaySide());
		final SongData[] songs = gradeBar.getSongDatas();
		final Path[] files = Stream.of(songs).map(song -> Paths.get(song.getPath())).toArray(Path[]::new);
		if (resource.setCourseBMSFiles(files)) {
			int random = config.getRandom(), random2 = config.getRandom2();
			int doubleOption = config.getDoubleoption(), lnmode = config.getLnmode();
			if (mode.mode == BMSPlayerMode.Mode.PLAY || mode.mode == BMSPlayerMode.Mode.AUTOPLAY) {
				for (CourseData.CourseDataConstraint constraint : gradeBar.getCourseData().getConstraint()) {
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
						case LN -> config.setLnmode(0);
						case CN -> config.setLnmode(1);
						case HCN -> config.setLnmode(2);
						default -> {}
					}
				}
			}
			// The first chart is decoded again with the course options. It may no longer be readable.
			if (!resource.setBMSFile(files[0], mode)) {
				config.setRandom(random);
				config.setRandom2(random2);
				config.setDoubleoption(doubleOption);
				config.setLnmode(lnmode);
				resource.clear();
				return false;
			}
			gradeBar.getCourseData().setSong(resource.getCourseBMSModels());
			resource.setCourseData(gradeBar.getCourseData());
			playedcourse = gradeBar.getCourseData();

			if(main.getIRStatus().length > 0 && currentir == null) {
				currentir = new RankingData();
				main.getRankingDataCache().put(gradeBar.getCourseData(), config.getLnmode(), currentir);
			}
			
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

	public int getSort() {
		return config.getSort();
	}

	public void setSort(int sort) {
		config.setSort(sort);
		config.setSortid(BarSorter.defaultSorter[sort].name());
	}

	public void dispose() {
		if (preview != null) preview.leave();
		stopLoading();
		manager.dispose();
		super.dispose();
		bar.dispose();
		banners.dispose();
		stagefiles.dispose();
	}

	/** LR2スキンのパネル数(1 - 7) */
	public static final int PANEL_COUNT = 7;

	@Override
	public int getPanelState() {
		return panelstate;
	}

	/**
	 * クリック(LR2スキンの BUTTON 1 - 7)で開いたパネル。0 なら開いていない。
	 * キー操作で開くパネルと違い、閉じる操作をするまで開いたままになる。
	 */
	public int getClickPanel() {
		return clickPanel;
	}

	/**
	 * パネルをクリック操作で開く。別のパネルが開いていれば切り替える
	 */
	public void openPanel(int panel) {
		if (panel < 1 || panel > PANEL_COUNT || clickPanel == panel) {
			return;
		}
		clickPanel = panel;
		setPanelState(panel);
		play(OPTION_OPEN);
	}

	/**
	 * クリック操作で開いたパネルを閉じる
	 */
	public void closePanel() {
		if (clickPanel == 0) {
			return;
		}
		clickPanel = 0;
		setPanelState(0);
		play(OPTION_CLOSE);
	}

	/**
	 * キー操作でパネルを開くとき、クリックで開いたパネルを音を鳴らさずに解除する
	 */
	void releaseClickPanel() {
		clickPanel = 0;
	}

	/**
	 * パネルの外をクリックしたら閉じる。パネル内の画像(パネルの表示タイマーで描画中のもの)の上なら閉じない
	 */
	@Override
	public void mousePressedOutside(int button, int x, int y) {
		if (clickPanel == 0) {
			return;
		}
		final var skin = getSkin();
		if (button == 0 && skin != null && skin.containsObjectWithTimer(TIMER_PANEL1_ON + clickPanel - 1, x, y)) {
			return;
		}
		closePanel();
	}

	public void setPanelState(int panelstate) {
		if (this.panelstate != panelstate) {
			if (this.panelstate != 0) {
				timer.setTimerOn(TIMER_PANEL1_OFF + this.panelstate - 1);
				timer.setTimerOff(TIMER_PANEL1_ON + this.panelstate - 1);
			}
			if (panelstate != 0) {
				timer.setTimerOn(TIMER_PANEL1_ON + panelstate - 1);
				timer.setTimerOff(TIMER_PANEL1_OFF + panelstate - 1);
			}
		}
		this.panelstate = panelstate;
	}

	public SongDatabaseAccessor getSongDatabase() {
		return songdb;
	}

	public boolean existsConstraint(CourseData.CourseDataConstraint constraint) {
		CourseData.CourseDataConstraint[] cons;
		if ((manager.getSelected() instanceof GradeBar)) {
			cons = ((GradeBar) manager.getSelected()).getCourseData().getConstraint();
		} else if (manager.getSelected() instanceof RandomCourseBar) {
			cons = ((RandomCourseBar) manager.getSelected()).getCourseData().getConstraint();
		} else {
			return false;
		}

		for (CourseData.CourseDataConstraint con : cons) {
			if(con == constraint) {
				return true;
			}
		}
		return false;
	}

	public Bar getSelectedBar() {
		return manager.getSelected();
	}

	public BarRenderer getBarRender() {
		return bar;
	}

	public BarManager getBarManager() {
		return manager;
	}

	public PixmapResourcePool getBannerResource() {
		return banners;
	}
	public PixmapResourcePool getStagefileResource() {
		return stagefiles;
	}

	private void stopGraphLoader() {
		if (graphLoader != null) {
			graphLoader.cancelLoad();
			graphLoader = null;
		}
	}

	public void selectedBarMoved() {
		stopGraphLoader();
		execute(MusicSelectCommand.RESET_REPLAY);
		loadSelectedSongImages();

		timer.setTimerOn(TIMER_SONGBAR_CHANGE);
		if (preview != null) {
			preview.selectionChanged(play == null && manager.getSelected() instanceof SongBar song
					? song.getSongData() : null);
		}
		showNoteGraph = false;

		final Bar current = manager.getSelected();
		if(main.getIRStatus().length > 0) {
			if(current instanceof SongBar && ((SongBar) current).existsSong()) {
				currentir = main.getRankingDataCache().get(((SongBar) current).getSongData(), config.getLnmode());
				currentRankingDuration = (currentir != null ? Math.max(rankingReloadDuration - (System.currentTimeMillis() - currentir.getLastUpdateTime()) ,0) : 0) + rankingDuration;
			} else if(current instanceof GradeBar && ((GradeBar) current).existsAllSongs()) {
				currentir = main.getRankingDataCache().get(((GradeBar) current).getCourseData(), config.getLnmode());
				currentRankingDuration = (currentir != null ? Math.max(rankingReloadDuration - (System.currentTimeMillis() - currentir.getLastUpdateTime()) ,0) : 0) + rankingDuration;
			} else {
				currentir = null;
				currentRankingDuration = -1;			
			}
		} else {
			currentir = null;
			currentRankingDuration = -1;			
		}
	}

	public void loadSelectedSongImages() {
		if (images == null) return;
		synchronized (images) {
			uploadSelectedImages();
		}
	}

	private void uploadSelectedImages() {
		final Bar current = manager.getSelected();
		resource.getBMSResource().setBanner(
				current instanceof SongBar ? ((SongBar) current).getBanner() : null);
		resource.getBMSResource().setStagefile(
				current instanceof SongBar ? ((SongBar) current).getStagefile() : null);
	}

	public void selectSong(BMSPlayerMode mode) {
		play = mode;
		if (mode != null && preview != null) preview.selectionChanged(null);
	}

    public PlayConfig getSelectedBarPlayConfig() {
        return getSelectedBarPlayConfig(0);
    }

    public PlayConfig getSelectedBarPlayConfig(int side) {
		Bar current = manager.getSelected();
		PlayConfig pc = null;
		if (current instanceof SongBar song && song.existsSong()) {
			pc = selectedDisplayConfig(song.getSongData().getMode(), side);
		} else if(current instanceof GradeBar grade && grade.existsAllSongs()) {
			for(SongData song : grade.getSongDatas()) {
				PlayConfig pc2 = selectedDisplayConfig(song.getMode(), side);
				if(pc == null) {
					pc = pc2;
				}
				if(pc != pc2) {
					pc = null;
					break;
				}
			}
		} else {
			pc = selectedDisplayConfig(config.getMode() != null ? config.getMode().id : bms.model.Mode.BEAT_7K.id, side);
		}
		return pc;
	}
	
    private PlayConfig selectedDisplayConfig(int modeId, int side) {
        var profile = main.getPlayerConfig();
        if (KeyModeConvert.get(profile.getKeyModeConvert())
                == KeyModeConvert.BATTLE) {
            for (bms.model.Mode source : bms.model.Mode.values()) {
                if (source.id != modeId) continue;
                var target = KeyModeConvert.BATTLE.target(source);
                if (target != null) {
                    var config = profile.getPlayConfig(target);
                    return side == 1 ? config.getBattle2PPlayconfig() : config.getPlayconfig();
                }
            }
        }
        return profile.getPlayConfig(modeId).getPlayconfig();
    }

	public RankingData getCurrentRankingData() {
		return currentir;
	}
	
	public long getCurrentRankingDuration() {
		return currentRankingDuration;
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
		return currentir != null ? currentir.getPosition(rankingOffset, rankingRows) : rankingOffset;
	}
	
	public void setRankingPosition(float value) {
		// 一覧がないときの1は、最後の行より後を指す
		if (value >= 0 && (rankingRows > 0 ? value <= 1 : value < 1)) {
			rankingOffset = currentir != null ? currentir.getOffset(value, rankingRows) : 0;
		}
	}

	public enum ChartReplicationMode {
		NONE, RIVALCHART, RIVALOPTION, REPLAYCHART, REPLAYOPTION;
		
		public static final ChartReplicationMode[] allMode = {NONE, RIVALCHART, RIVALOPTION};
		
		public static ChartReplicationMode get(String name) {
			for(ChartReplicationMode mode : allMode) {
				if(mode.name().equals(name)) {
					return mode;
				}
			}
			return NONE;
		}
		
	}
}

package bms.player.beatoraja.select;

import static bms.player.beatoraja.skin.SkinProperty.*;
import static bms.player.beatoraja.SystemSoundManager.SoundType.*;
import static bms.player.beatoraja.input.keyboard.KeyboardShortcut.MASK_CTRL;

import java.nio.file.*;
import java.util.logging.Logger;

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
import bms.player.beatoraja.skin.SkinPreloader;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.input.keyboard.ControlKeys;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.PlayerInformation;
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
	
	private SelectionGraphLoader graphLoader;
	private boolean showNoteGraph = false;

	private ScoreDataCache scorecache;
	private int scoringContext;
	private ScoreDataCache rivalcache;
	
	private final SelectedRanking ranking = new SelectedRanking(main, resource.getPlayerConfig(), timer);

	private final PlayStarter playStarter = new PlayStarter(main, resource, resource.getPlayerConfig(), manager, ranking,
			this::getSelectedPlaySide);

	private PlayerInformation rival;
	
	private final SelectPanels panels = new SelectPanels(timer, this::play);

	private BMSPlayerMode play = null;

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
		final var selected = rival != null ? main.getRivalDataAccessor().findRival(rival.rivalKey()) : null;
		this.rival = selected != null ? selected.information() : null;
		rivalcache = selected != null ? selected.scores() : null;
		manager.updateBar();
		Logger.getGlobal().info("Rival変更:" + (rival != null ? rival.getName() : "なし"));
	}

	/** 選択中のライバルのスコアが同期されたら、表示中のバーにも反映する / Shows newly synchronized scores of the selected rival. */
	private void updateRivals() {
		if (!main.refreshRivalTargets() || rival == null) return;
		final var updated = main.getRivalDataAccessor().findRival(rival.rivalKey());
		if (updated == null) return;
		final boolean reload = updated.scores() != rivalcache;
		rival = updated.information();
		rivalcache = updated.scores();
		if (reload) manager.updateBar();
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
		if (bar instanceof GradeBar grade) return courseRule(grade) == bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA;
		return !(bar instanceof SongBar song) || !(scorecache instanceof PrimaryScoreDataCache cache)
				|| cache.usesStandardRule(song.getSongData(), config.getLnmode());
	}
	public bms.player.beatoraja.play.PrimaryScoringSelection.ScoringInfo getSelectedScoringInfo() {
		return getSelectedBar() instanceof SongBar song && scorecache instanceof PrimaryScoreDataCache cache
				? cache.scoringInfo(song.getSongData(), config.getLnmode()) : null;
	}
	private bms.player.beatoraja.play.SecondaryScoringRule courseRule(GradeBar grade) {
		return grade.existsAllSongs() && scorecache instanceof PrimaryScoreDataCache cache
				? cache.courseRule(grade.getCourseData()) : bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA;
	}
	/** Courses use one rule for all songs; non-playable selections have no scoring rule. */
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
		if (selected instanceof GradeBar grade) return courseRule(grade);
		return selected instanceof RandomCourseBar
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
		playStarter.refreshPlayedScores(scorecache);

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
			ranking.clearRows();
			loadSkin(SkinType.MUSIC_SELECT);
			timing.outcome(getSkin() != null ? StartupDiagnostics.Outcome.OK : StartupDiagnostics.Outcome.FAILED);
		}
		SkinPreloader.prepareAfterFirstFrames(config.getSkinConfig(SkinType.DECIDE, PlaySide.P1));
	}

	public void prepare() {
		preview = main.enterSongPreview();
		preview.setDefault(getSound(SELECT));
		preview.start(null);
	}

	public void render() {
		SkinPreloader.uploadStep();
		int context = ((PrimaryScoreDataCache) scorecache).selectionContext();
		if (context != scoringContext) {
			scoringContext = context;
			manager.updateBar();
		}
		manager.updateIRTables();
		updateRivals();
		if (images != null && manager.currentsongs != null) {
			if (imageBars != manager.currentsongs || imageIndex != manager.selectedindex) {
				imageBars = manager.currentsongs;
				imageIndex = manager.selectedindex;
				images.request(imageBars, imageIndex);
			}
			if (images.takeChange()) loadSelectedSongImages();
		}
		final Bar current = manager.getSelected();
		selectLoadedReplay();
        if(timer.getNowTime() > getSkin().getInput()){
        	timer.switchTimer(TIMER_STARTINPUT, true);
        }
		if(timer.getNowTime(TIMER_SONGBAR_CHANGE) < 0) {
			timer.setTimerOn(TIMER_SONGBAR_CHANGE);
		}
		// draw song information
		resource.setSongdata(current instanceof SongBar ? ((SongBar) current).getSongData() : null);
		resource.setCourseData(current instanceof GradeBar ? ((GradeBar) current).getCourseData() : null);

		if (play == null) preview.selectionChanged(resource.getSongdata());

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
		// IR のコーススコアは beatoraja の判定方式なので、LR2 のコーススコアは順位に入れない
		ranking.update(current, play != null, () -> current instanceof GradeBar && !canCompareRival(current)
				? null : getScoreDataProperty().getScoreData());

		if (play != null) {
			if (current instanceof SongBar song && !song.existsSong()) {
				execute(MusicSelectCommand.DOWNLOAD_SONG);
			} else {
				playStarter.start(current, play);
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

	/** コースのために変えた設定を元に戻す。コースの途中で終了するときに、設定を保存する前に呼ぶ / Called before the settings are saved when the game closes during a course */
	public void restorePlayOptions() {
		playStarter.restoreOptions();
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
			selectSong(BMSPlayerMode.PLAY);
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

	@Override
	public int getPanelState() {
		return panels.getState();
	}

	/**
	 * クリック(LR2スキンの BUTTON 1 - 7)で開いたパネル。0 なら開いていない。
	 * キー操作で開くパネルと違い、閉じる操作をするまで開いたままになる。
	 */
	public int getClickPanel() {
		return panels.getClicked();
	}

	/**
	 * パネルをクリック操作で開く。別のパネルが開いていれば切り替える
	 */
	public void openPanel(int panel) {
		panels.open(panel);
	}

	/**
	 * クリック操作で開いたパネルを閉じる
	 */
	public void closePanel() {
		panels.close();
	}

	/**
	 * キー操作でパネルを開くとき、クリックで開いたパネルを音を鳴らさずに解除する
	 */
	void releaseClickPanel() {
		panels.releaseClicked();
	}

	/**
	 * パネルの外をクリックしたら閉じる。パネル内の画像(パネルの表示タイマーで描画中のもの)の上なら閉じない
	 */
	@Override
	public void mousePressedOutside(int button, int x, int y) {
		if (panels.getClicked() == 0) {
			return;
		}
		final var skin = getSkin();
		if (button == 0 && skin != null && skin.containsObjectWithTimer(TIMER_PANEL1_ON + panels.getClicked() - 1, x, y)) {
			return;
		}
		closePanel();
	}

	public void setPanelState(int panelstate) {
		panels.setState(panelstate);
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

	/**
	 * リプレイの有無はバーの選択より後に読み込まれるので、まだ選んでいなければ選ぶ。選ばれていないと、リプレイのキーで通常のプレイが始まる。
	 * Replays are looked up after the bar is selected. While none is chosen, the replay key starts a normal play.
	 */
	void selectLoadedReplay() {
		if (selectedreplay < 0) execute(MusicSelectCommand.RESET_REPLAY);
	}

	public void selectedBarMoved() {
		stopGraphLoader();
		execute(MusicSelectCommand.RESET_REPLAY);
		loadSelectedSongImages();

		timer.setTimerOn(TIMER_SONGBAR_CHANGE);
		if (preview != null && play == null) {
			preview.selectionChanged(manager.getSelected() instanceof SongBar song ? song.getSongData() : null);
		}
		showNoteGraph = false;

		ranking.selectionChanged(manager.getSelected());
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
		if (mode != null && preview != null) preview.songDecided();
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
		return ranking.get();
	}

	/** 読み込みを待たずに、表示するランキングを決める(スキンプレビューのデモ画面用) */
	protected final void showRanking(RankingData data) {
		ranking.set(data);
	}

	public long getCurrentRankingDuration() {
		return ranking.getLoadDelay();
	}

	public int getRankingOffset() {
		return ranking.getOffset();
	}

	public void setRankingOffset(int offset) {
		ranking.setOffset(offset);
	}

	public void setRankingRows(int rows) {
		ranking.setRows(rows);
	}

	public float getRankingPosition() {
		return ranking.getPosition();
	}

	public void setRankingPosition(float value) {
		ranking.setPosition(value);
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

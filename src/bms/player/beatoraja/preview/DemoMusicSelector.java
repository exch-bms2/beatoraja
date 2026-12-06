package bms.player.beatoraja.preview;

import static bms.player.beatoraja.skin.SkinProperty.*;

import java.util.IdentityHashMap;
import java.util.Map;

import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.CourseData;
import bms.player.beatoraja.CourseData.TrophyData;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.SystemSoundManager.SoundType;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.select.MusicSelectCommand;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinObject.SkinOffset;
import bms.player.beatoraja.skin.property.EventFactory.EventType;
import bms.player.beatoraja.song.FolderData;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.BMSPlayerMode;

/**
 * 選曲画面のデモ。固定の曲リスト({@link #createBars})を表示し、カーソル移動 → IR ランキングの読み込み →
 * オプションパネルの開閉の順に進めて、Timer=0 から繰り返す。
 * 楽曲 DB・スコア DB・難易度表・IR・プレビュー曲・効果音は使わず、画面遷移もしない。
 */
public final class DemoMusicSelector extends MusicSelector implements PreviewDemo {

	/** 入力受付開始から最初にカーソルを動かすまで(ms) */
	static final long FIRST_MOVE = 2500;
	/** カーソルを動かす間隔(ms) */
	static final long MOVE_INTERVAL = 1800;
	/** カーソルを動かす回数 */
	static final int MOVES = 4;
	/** 最後のカーソル移動からパネルを開くまで(ms) */
	static final long PANEL_DELAY = 2500;
	/** パネルを開いている時間(ms) */
	static final long PANEL_HOLD = 3000;
	/** パネルを閉じてから Timer=0 に戻るまで(ms) */
	static final long END_DELAY = 1500;
	/** カーソル移動から IR に接続し始めるまで / 読み込みが終わるまで(ms) */
	static final long IR_ACCESS = 400, IR_FINISH = 1200;

	private final PreviewContext context;
	private final DirectoryBar parent;
	private final Bar[] bars;
	private final Map<Bar, RankingData> rankings = new IdentityHashMap<>();
	/** 台本のうち実行済みのカーソル移動の回数 */
	private int moved;

	public DemoMusicSelector(MainController main, PreviewContext context) {
		super(main, context.timer(), context.resource());
		this.context = context;
		parent = new ContainerBar("Skin Preview", new Bar[0]);
		bars = createBars(context.resource());
		for (Bar bar : bars) {
			if (bar instanceof SongBar song && song.existsSong()) {
				final SongData sd = song.getSongData();
				rankings.put(bar, PreviewFixtures.ranking(sd.getSha256(), sd.getNotes(), bar.getScore(), 40,
						sd.getSha256().hashCode()));
			} else if (bar instanceof GradeBar grade) {
				int notes = 0;
				for (SongData sd : grade.getSongDatas()) {
					notes += sd.getNotes();
				}
				rankings.put(bar, PreviewFixtures.ranking("course", notes, bar.getScore(), 25, 7));
			}
		}
		reset();
	}

	/**
	 * 表示する曲リスト。カーソルは先頭。カーソル移動で、譜面・コース・新曲(未プレイ)・フォルダの順に止まる。
	 */
	Bar[] createBars(PlayerResource resource) {
		final SongData another = PreviewFixtures.selectChart("Skin Preview", "[ANOTHER]", 1, 4, 12);
		final SongData hyper = PreviewFixtures.selectChart("Skin Preview", "[HYPER]", 2, 3, 9);
		final SongData normal = PreviewFixtures.selectChart("Skin Preview", "[NORMAL]", 3, 2, 5);
		final SongData beginner = PreviewFixtures.selectChart("Skin Preview", "[BEGINNER]", 4, 1, 2);
		final SongData insane = PreviewFixtures.selectChart("Skin Preview", "[LEGGENDARIA]", 5, 5, 12);
		final SongData longNotes = PreviewFixtures.selectChart("Preview Long Notes", "[ANOTHER]", 6, 4, 11);
		longNotes.setFeature(SongData.FEATURE_LONGNOTE | SongData.FEATURE_CHARGENOTE);
		longNotes.setAdddate((int) (System.currentTimeMillis() / 1000)); // 新曲
		final SongData mines = PreviewFixtures.selectChart("Preview Mines", "[HYPER]", 7, 3, 10);
		mines.setFeature(SongData.FEATURE_MINENOTE);
		final SongData random = PreviewFixtures.selectChart("Preview Random", "[NORMAL]", 8, 2, 8);
		random.setFeature(SongData.FEATURE_RANDOM);
		final SongData missing = new SongData();
		missing.setTitle("Missing Chart");
		missing.setSubtitle("(not owned)");
		missing.setSha256(String.format("%064x", 9));

		final SongBar anotherBar = songBar(another, resource, 21, 0.85, ClearType.Hard);

		final SongData[] stages = new SongData[4];
		for (int i = 0; i < stages.length; i++) {
			stages[i] = PreviewFixtures.selectChart("Skin Preview Stage " + (i + 1), "[ANOTHER]", 101 + i, 4, 12);
		}
		final CourseData course = new CourseData();
		course.setName("Skin Preview Course");
		course.setSong(stages);
		course.setConstraint(new CourseData.CourseDataConstraint[] { CourseData.CourseDataConstraint.CLASS });
		course.setTrophy(new TrophyData[] { trophy("bronzemedal", 7.5f, 55), trophy("silvermedal", 5, 70),
				trophy("goldmedal", 2.5f, 85) });
		final GradeBar courseBar = new GradeBar(course);
		int courseNotes = 0;
		for (SongData sd : stages) {
			courseNotes += sd.getNotes();
		}
		courseBar.setScore(PreviewFixtures.scoreOf("course", courseNotes, 0.78, ClearType.Normal));

		final FolderData folderData = new FolderData();
		folderData.setTitle("Skin Preview Folder");
		folderData.setAdddate((int) PreviewFixtures.PLAY_DATE);
		final FolderBar folder = new FolderBar(this, folderData, "preview") {
			@Override
			public void updateFolderStatus() {
				// 楽曲 DB を読まない(ランプは固定)
			}

			@Override
			public Bar[] getChildren() {
				return new Bar[0];
			}
		};
		final int[] lamps = { 3, 2, 1, 1, 4, 6, 5, 3, 2, 1, 0 };
		System.arraycopy(lamps, 0, folder.getLamps(), 0, lamps.length);

		return new Bar[] { anotherBar, songBar(hyper, resource, 22, 0.9, ClearType.ExHard), courseBar,
				new SongBar(longNotes), folder, new SongBar(missing),
				songBar(mines, resource, 23, 0.7, ClearType.Easy),
				songBar(normal, resource, 24, 0.97, ClearType.FullCombo),
				songBar(beginner, resource, 25, 0.99, ClearType.Perfect),
				songBar(insane, resource, 26, 0.4, ClearType.Failed),
				songBar(random, resource, 27, 0.6, ClearType.AssistEasy),
				new ContainerBar("LAMP UPDATE", new Bar[0]) };
	}

	private static SongBar songBar(SongData song, PlayerResource resource, long seed, double skill, ClearType clear) {
		final SongBar bar = new SongBar(song);
		bar.setScore(PreviewFixtures.selectScore(song, resource, seed, skill, clear));
		return bar;
	}

	private static TrophyData trophy(String name, float missrate, float scorerate) {
		final TrophyData trophy = new TrophyData();
		trophy.setName(name);
		trophy.setMissrate(missrate);
		trophy.setScorerate(scorerate);
		return trophy;
	}

	@Override
	public void rewind() {
		reset();
	}

	/** 台本の最初の状態(カーソルは先頭、パネルは閉じている) */
	private void reset() {
		moved = 0;
		setPanelState(0);
		getBarManager().setBars(parent, bars, 0);
		selectedBarMoved();
	}

	/** 台本の時刻(Timer の ms)。i 回目(0 から)のカーソル移動 */
	static long moveTime(Skin skin, int i) {
		return skin.getInput() + FIRST_MOVE + MOVE_INTERVAL * i;
	}

	static long panelOpenTime(Skin skin) {
		return moveTime(skin, MOVES - 1) + PANEL_DELAY;
	}

	static long endTime(Skin skin) {
		return panelOpenTime(skin) + PANEL_HOLD + END_DELAY;
	}

	@Override
	public void create() {
		// スキンは PreviewContext が読み込む。曲リストはコンストラクタで作る
	}

	@Override
	public void prepare() {
		// プレビュー曲を再生しない
	}

	@Override
	public void render() {
		final Skin skin = getSkin();
		if (skin == null) {
			return;
		}
		final long now = timer.getNowTime();
		if (now > endTime(skin)) {
			reset();
			context.restart();
			return;
		}
		if (now > skin.getInput()) {
			timer.switchTimer(TIMER_STARTINPUT, true);
		}
		timer.switchTimer(TIMER_SONGBAR_CHANGE, true);
		while (moved < MOVES && now > moveTime(skin, moved)) {
			getBarRender().moveCursor(true);
			moved++;
			selectedBarMoved();
		}
		final long panelOpen = panelOpenTime(skin);
		setPanelState(now > panelOpen && now <= panelOpen + PANEL_HOLD ? 1 : 0);

		final Bar current = getBarManager().getSelected();
		resource.setSongdata(current instanceof SongBar song ? song.getSongData() : null);
		resource.setCourseData(current instanceof GradeBar grade ? grade.getCourseData() : null);

		// IR ランキング: カーソル移動の後、接続中 → 読み込み完了
		final RankingData ranking = rankings.get(current);
		final long sinceChange = timer.getNowTime(TIMER_SONGBAR_CHANGE);
		final boolean access = ranking != null && sinceChange >= IR_ACCESS && sinceChange < IR_FINISH;
		final boolean finished = ranking != null && sinceChange >= IR_FINISH;
		currentir = finished ? ranking : null;
		timer.switchTimer(TIMER_IR_CONNECT_BEGIN, access);
		timer.switchTimer(TIMER_IR_CONNECT_SUCCESS, finished);
		timer.switchTimer(TIMER_IR_CONNECT_FAIL, false);
	}

	@Override
	public void selectedBarMoved() {
		timer.setTimerOn(TIMER_SONGBAR_CHANGE);
		currentir = null;
		rankingOffset = 0;
		final Bar current = getBarManager().getSelected();
		resource.setSongdata(current instanceof SongBar song ? song.getSongData() : null);
		resource.setCourseData(current instanceof GradeBar grade ? grade.getCourseData() : null);
	}

	@Override
	public void loadSelectedSongImages() {
		// バナー・ステージファイルはない
	}

	@Override
	public void input() {
	}

	@Override
	public void shutdown() {
	}

	@Override
	public void select(Bar current) {
		PreviewGuard.blocks("select " + (current != null ? current.getTitle() : null));
	}

	@Override
	public void selectSong(BMSPlayerMode mode) {
		PreviewGuard.blocks("select song");
	}

	@Override
	public void execute(MusicSelectCommand command) {
		PreviewGuard.blocks("command " + command.name());
	}

	@Override
	public void play(SoundType sound) {
		PreviewGuard.blocks("sound " + sound.name());
	}

	@Override
	public void play(SoundType sound, boolean loop) {
		PreviewGuard.blocks("sound " + sound.name());
	}

	@Override
	public void executeEvent(int id, int arg1, int arg2) {
		PreviewGuard.blocks("event " + id);
	}

	@Override
	public void executeEvent(EventType e, int arg1, int arg2) {
		PreviewGuard.blocks("event " + e.name());
	}

	@Override
	protected SkinOffset resolveOffsetValue(int id) {
		return context.offset(id);
	}

	/** 台本の進み具合(テスト用) */
	int moved() {
		return moved;
	}

	ScoreData selectedScore() {
		return getBarManager().getSelected().getScore();
	}
}

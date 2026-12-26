package bms.player.beatoraja.preview;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.utils.GdxNativesLoader;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.ObjectMap;

import bms.player.beatoraja.*;
import bms.model.BMSModel;
import bms.model.Mode;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.skin.PlaySkin;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.skin.CourseResultSkin;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.result.skin.MusicResultSkin;
import bms.player.beatoraja.select.skin.MusicSelectSkin;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.DirectoryBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.skin.MockTextureEnvironment;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.util.Resolution;

/**
 * スキンプレビュー基盤。専用タイマー、副作用の遮断、Lua io の仮想ファイル、各画面のデモ。描画・音声デバイス不要。
 */
public final class SkinPreviewSandboxTest {

	public static void main(String[] args) throws Exception {
		timerStartsAtZeroWithItsOwnClock();
		guardScopesNestAndCount();
		sideEffectsAreBlocked();
		luaIoWritesStayInMemory();
		luaMainStateWritesAreBlocked();
		demoDecideLoopsFromZero();
		fixturesAreDeterministic();
		demoResultLoopsWithoutSaving();
		demoCourseResultShowsTheWholeCourse();
		demoSelectBrowsesFixtureBars();
		demoPlayRunsTheChartSilently();
		battleDemoPlaysBothSides();
		previewPausesSeeksAndRewinds();
		resultScenariosChangeTheScore();
		courseScenarioFailsMidway();
		System.out.println("SkinPreviewSandboxTest: OK");
	}

	private static void timerStartsAtZeroWithItsOwnClock() {
		final AtomicLong nanos = new AtomicLong(5_000_000_000L);
		final TimerManager timer = new TimerManager(nanos::get);
		timer.setMainState(null);
		eq(timer.getNowTime(), 0, "starts at 0");
		nanos.addAndGet(1_500_000_000L);
		timer.update();
		eq(timer.getNowTime(), 1500, "follows its own clock");
		timer.setTimerOn(TIMER_FADEOUT);
		nanos.addAndGet(250_000_000L);
		timer.update();
		eq(timer.getNowTime(TIMER_FADEOUT), 250, "timer measured on the preview clock");
		timer.setMainState(null);
		eq(timer.getNowTime(), 0, "restart returns to 0");
		check(!timer.isTimerOn(TIMER_FADEOUT), "restart turns timers off");
	}

	private static void guardScopesNestAndCount() {
		check(!PreviewGuard.isActive() && !PreviewGuard.blocks("x"), "inactive outside preview");
		final PreviewSandbox outer = new PreviewSandbox();
		final PreviewSandbox inner = new PreviewSandbox();
		PreviewGuard.run(outer, () -> {
			check(PreviewGuard.blocks("a"), "blocks inside preview");
			PreviewGuard.run(inner, () -> check(PreviewGuard.current() == inner && PreviewGuard.blocks("a"), "nested scope"));
			check(PreviewGuard.current() == outer, "nested scope restores the outer one");
			PreviewGuard.blocks("a");
		});
		check(!PreviewGuard.isActive(), "scope ends");
		eq(outer.blockedCount("a"), 2, "outer count");
		eq(inner.blockedCount("a"), 1, "inner count");
		try {
			PreviewGuard.run(outer, () -> { throw new IllegalStateException(); });
		} catch (IllegalStateException expected) {
		}
		check(!PreviewGuard.isActive(), "scope ends after an exception");
	}

	private static void sideEffectsAreBlocked() throws Exception {
		final PreviewSandbox sandbox = new PreviewSandbox();
		// 効果音: main を持たない SoundManager でも、プレビュー中は音を鳴らしに行かない
		final SystemSoundManager sound = allocate(SystemSoundManager.class);
		final ObjectMap<SystemSoundManager.SoundType, String> map = new ObjectMap<>();
		map.put(SystemSoundManager.SoundType.DECIDE, "decide.wav");
		set(sound, SystemSoundManager.class, "soundmap", map);
		PreviewGuard.run(sandbox, () -> {
			sound.play(SystemSoundManager.SoundType.DECIDE, false);
			sound.stop(SystemSoundManager.SoundType.DECIDE);
		});
		eq(sandbox.blockedCount("system sound"), 2, "system sound blocked");

		// プレイヤー設定の保存
		final Path dir = Files.createTempDirectory("preview-player");
		try {
			final boolean[] saved = new boolean[1];
			PreviewGuard.run(sandbox, () -> saved[0] = PlayerConfig.writeWithResult(dir.toString(), new PlayerConfig()));
			check(!saved[0], "player config write reports not saved");
			try (Stream<Path> files = Files.list(dir)) {
				check(files.findAny().isEmpty(), "player config not written");
			}
		} finally {
			delete(dir);
		}
		eq(sandbox.blockedCount("player config write"), 1, "player config write blocked");

		// 画面遷移
		final MainController main = allocate(MainController.class);
		PreviewGuard.run(sandbox, () -> main.changeState(MainStateType.PLAY));
		eq(sandbox.blockedCount("state change"), 1, "state change blocked");
	}

	private static void luaIoWritesStayInMemory() throws Exception {
		final Path root = Files.createTempDirectory("preview-lua-io");
		try {
			Files.writeString(root.resolve("real.txt"), "real");
			final SkinLuaAccessor lua = new SkinLuaAccessor(false);
			lua.setDirectory(root);
			final PreviewSandbox sandbox = new PreviewSandbox();
			PreviewGuard.run(sandbox, () -> lua.exec(
					"local r=assert(io.open('real.txt','r')); assert(r:read('*a')=='real'); r:close(); "
					+ "local w=assert(io.open('nested/new.txt','w')); w:write('new'); w:close(); "
					+ "local a=assert(io.open('nested/new.txt','a')); a:write('!'); a:close(); "
					+ "local b=assert(io.open('nested/new.txt','r')); assert(b:read('*a')=='new!'); b:close(); "
					+ "local x=assert(io.open('real.txt','a')); x:write('+'); x:close(); "
					+ "local y=assert(io.open('real.txt','r')); assert(y:read('*a')=='real+'); y:close(); "
					+ "local u=assert(io.open('real.txt','r+')); u:write('R'); u:close(); "
					+ "local v=assert(io.open('real.txt','r')); assert(v:read('*a')=='Real+'); v:close(); "
					+ "local t=assert(io.tmpfile()); t:write('temp'); t:close()"));
			check(!Files.exists(root.resolve("nested")), "no directory created on disk");
			check(Files.readString(root.resolve("real.txt")).equals("real"), "real file untouched");
			try (Stream<Path> files = Files.list(root)) {
				eq((int) files.count(), 1, "no temp file on disk");
			}
			check(new String(sandbox.readFile(root.resolve("nested/new.txt"))).equals("new!"), "virtual file kept");
			eq(sandbox.fileCount(), 2, "virtual files");

			// プレビュー外では実ファイルだけが見える
			lua.exec("assert(io.open('nested/new.txt','r')==nil); local f=assert(io.open('real.txt','r')); assert(f:read('*a')=='real'); f:close()");
			// 別のプレビュー(新しい環境)には前の仮想ファイルが残らない
			PreviewGuard.run(new PreviewSandbox(), () -> lua.exec("assert(io.open('nested/new.txt','r')==nil)"));
			// 外へのアクセス制限はプレビュー中も同じ
			PreviewGuard.run(new PreviewSandbox(), () -> lua.exec("assert(io.open('../outside.txt','w')==nil)"));
			check(!Files.exists(root.getParent().resolve("outside.txt")), "sandbox boundary kept");
		} finally {
			delete(root);
		}
	}

	private static void luaMainStateWritesAreBlocked() throws Exception {
		final Config config = new Config();
		config.setAudioConfig(new AudioConfig());
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		final MusicDecide state = allocate(MusicDecide.class);
		set(state, MainState.class, "main", main);
		final SkinLuaAccessor lua = new SkinLuaAccessor(true);
		lua.exportMainStateAccessor(state);
		final PreviewSandbox sandbox = new PreviewSandbox();
		final float before = config.getAudioConfig().getSystemvolume();
		PreviewGuard.run(sandbox, () -> lua.exec(
				"assert(set_volume_sys(0.123)==false); assert(set_equalizer_enabled(true)==false); "
				+ "assert(set_effect_param(0,0,10)==false); assert(event_exec(15)==false)"));
		check(config.getAudioConfig().getSystemvolume() == before, "volume unchanged");
		check(!config.getAudioConfig().isEqualizerEnabled(), "EQ unchanged");
		eq(config.getAudioConfig().getEffectParam(0, 0), 50, "FX unchanged");
		eq(sandbox.blockedCount("lua main_state write"), 4, "lua writes blocked");
	}

	private static void demoDecideLoopsFromZero() throws Exception {
		final AtomicLong nanos = new AtomicLong(42_000_000_000L);
		final Config config = new Config();
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		final PlayerResource resource = allocate(PlayerResource.class);
		final IntMap<SkinConfig.Offset> saved = new IntMap<>();
		final SkinConfig.Offset offset = new SkinConfig.Offset();
		offset.x = 7;
		saved.put(OFFSET_ALL, offset);
		final PreviewContext context = new PreviewContext(nanos::get, resource, saved);
		final TimerManager timer = context.timer();
		check(PreviewStates.supports(SkinType.KEY_CONFIG), "key config demo");
		var keys = (DemoKeyConfiguration) PreviewStates.create(main, context, SkinType.KEY_CONFIG);
		check(keys.timer == timer && keys.getModeIndex() == 1, "7K with private timer");
		for (int i = 0; i < keys.scenarios().size(); i++) {
			keys.setScenario(i);
			keys.render();
			check(keys.getModeIndex() == (i == 1 ? 4 : i == 2 ? 6 : 1), "mode " + i);
			check(keys.isWaitingInput() == (i == 3) && keys.isSelectingDevice() == (i == 4)
					&& keys.isEditingShortcuts() == (i == 5), "editor flags " + i);
			check(!keys.getTargetName().isEmpty() && keys.getControllerName(0).isEmpty() == (i == 6), "devices " + i);
			keys.getKeyText(0, 0);
		}
		keys.setScenario(4);
		keys.dispose();
		final DemoMusicDecide demo = new DemoMusicDecide(main, context);
		check(demo instanceof MusicDecide, "demo is a real MusicDecide for skin properties");
		check(demo.timer == timer && demo.resource == resource, "own timer and resource");

		final SkinHeader header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		final Skin skin = new Skin(header);
		skin.setInput(500);
		skin.setScene(2000);
		skin.setFadeout(300);
		context.attach(demo, skin);
		check(demo.getOffsetValue(OFFSET_ALL) == context.offset(OFFSET_ALL) && context.offset(OFFSET_ALL).x == 7,
				"offsets are the preview's own");
		eq(timer.getNowTime(), 0, "preview starts at Timer=0");

		advance(nanos, context, 400);
		check(!timer.isTimerOn(TIMER_STARTINPUT), "input not yet accepted");
		advance(nanos, context, 200);
		check(timer.isTimerOn(TIMER_STARTINPUT), "STARTINPUT after skin input time");
		advance(nanos, context, 1500);
		check(timer.isTimerOn(TIMER_FADEOUT), "FADEOUT after scene time");
		advance(nanos, context, 200);
		check(timer.isTimerOn(TIMER_FADEOUT) && timer.getNowTime() >= 2300, "still fading out");
		advance(nanos, context, 200);
		eq(timer.getNowTime(), 0, "loops back to Timer=0 after the fadeout");
		check(!timer.isTimerOn(TIMER_FADEOUT) && !timer.isTimerOn(TIMER_STARTINPUT), "timers reset on loop");

		PreviewGuard.run(context.sandbox(), () -> demo.executeEvent(15, 0, 0));
		eq(context.sandbox().blockedCount("event 15"), 1, "skin events do nothing in the demo");
	}

	private static void fixturesAreDeterministic() {
		final BMSModel a = PreviewFixtures.chart("t", "s", 7);
		final BMSModel b = PreviewFixtures.chart("t", "s", 7);
		eq(a.getTotalNotes(), b.getTotalNotes(), "same seed, same chart");
		check(a.getTotalNotes() > 800 && a.getTotalNotes() < 2000, "a plausible note count: " + a.getTotalNotes());
		check(a.getLastNoteTime() <= PreviewFixtures.LENGTH, "chart fits the song length");

		final PlayerResource first = newResource();
		final PlayerResource second = newResource();
		final ScoreData best = PreviewFixtures.result(first);
		PreviewFixtures.result(second);
		final ScoreData score = first.getScoreData();
		eq(score.getExscore(), second.getScoreData().getExscore(), "same play every time");
		int judged = 0;
		for (int judge = 0; judge < 5; judge++) {
			judged += score.getJudgeCount(judge);
		}
		eq(judged, first.getBMSModel().getTotalNotes(), "every note judged once");
		eq(score.getNotes(), first.getBMSModel().getTotalNotes(), "score notes");
		check(score.getExscore() > best.getExscore(), "this play beats the previous best");
		check(first.getTargetScoreData() != null, "target score");
		final int states = countJudgedNotes(first.getBMSModel());
		eq(states, judged, "judgements are written to the notes for the graphs");
		final int logSize = first.getGauge()[first.getGrooveGauge().getType()].size;
		check(logSize >= first.getBMSModel().getLastNoteTime() / 500, "gauge history covers the song: " + logSize);
		check(first.getSongdata().getBMSModel() == first.getBMSModel(), "song carries the chart for graphs");
	}

	private static void demoResultLoopsWithoutSaving() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class); // 設定以外は空。スコアの保存などに触れると NPE になる
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final TimerManager timer = context.timer();
		final MainState demo = PreviewStates.create(main, context, bms.player.beatoraja.skin.SkinType.RESULT);
		check(demo instanceof MusicResult, "demo is a real MusicResult: " + demo.getClass().getSimpleName());
		final MusicResult result = (MusicResult) demo;
		check(result.getNewScore() == context.resource().getScoreData(), "shows the fixture play");
		check(result.getOldScore().getExscore() > 0 && result.getOldScore().getExscore() < result.getNewScore().getExscore(),
				"previous best shown");
		eq(result.getState(), AbstractResult.STATE_OFFLINE, "no IR");
		eq(result.getReplayStatus(0).ordinal(), AbstractResult.ReplayStatus.NOT_EXIST.ordinal(), "no replay");
		check(result.getTimingDistribution().getStdDev() > 0, "timing distribution");
		eq(result.getScoreDataProperty().getNowEXScore(), result.getNewScore().getExscore(), "score properties");

		final MusicResultSkin skin = new MusicResultSkin(header());
		skin.setInput(500);
		skin.setScene(60_000); // 本物はキー入力を待つ
		skin.setFadeout(300);
		skin.setRankTime(1000);
		context.attach(demo, skin);
		eq(timer.getNowTime(), 0, "starts at Timer=0");
		advance(nanos, context, 100);
		check(timer.isTimerOn(TIMER_RESULTGRAPH_BEGIN) && !timer.isTimerOn(TIMER_RESULT_UPDATESCORE), "graph first");
		advance(nanos, context, 500);
		check(timer.isTimerOn(TIMER_STARTINPUT), "input accepted");
		advance(nanos, context, 1500);
		check(timer.isTimerOn(TIMER_RESULT_UPDATESCORE) && !timer.isTimerOn(TIMER_FADEOUT), "score update after a key press");
		advance(nanos, context, 4000);
		check(timer.isTimerOn(TIMER_FADEOUT), "closes after another key press");
		advance(nanos, context, 400);
		eq(timer.getNowTime(), 0, "loops back to Timer=0");
		check(!timer.isTimerOn(TIMER_RESULT_UPDATESCORE), "timers reset on loop");

		PreviewGuard.run(context.sandbox(), () -> result.saveReplayData(0));
		eq(context.sandbox().blockedCount("replay write"), 1, "replay save blocked");
	}

	private static void demoCourseResultShowsTheWholeCourse() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final MainState demo = PreviewStates.create(main, context, bms.player.beatoraja.skin.SkinType.COURSE_RESULT);
		check(demo instanceof CourseResult, "demo is a real CourseResult");
		final CourseResult result = (CourseResult) demo;
		final PlayerResource resource = context.resource();
		eq(resource.getCourseBMSModels().length, 4, "four stages");
		eq(resource.getCourseGauge().size, 4, "gauge history per stage");
		int notes = 0;
		for (BMSModel model : resource.getCourseBMSModels()) {
			notes += model.getTotalNotes();
		}
		eq(result.getNewScore().getNotes(), notes, "course score covers every stage");
		check(resource.getGrooveGauge().isCourseGauge(), "class gauge");
		check(result.getTimingDistribution().getStdDev() > 0, "course timing distribution");
		check(resource.getCoursetitle() != null, "course title");

		final CourseResultSkin skin = new CourseResultSkin(header());
		skin.setInput(500);
		skin.setScene(60_000);
		skin.setFadeout(300);
		context.attach(demo, skin);
		advance(nanos, context, 100);
		check(context.timer().isTimerOn(TIMER_RESULT_UPDATESCORE), "course result shows the update at once");
		advance(nanos, context, 4500);
		check(context.timer().isTimerOn(TIMER_FADEOUT), "closes");
		advance(nanos, context, 400);
		eq(context.timer().getNowTime(), 0, "loops back to Timer=0");
	}

	private static void demoSelectBrowsesFixtureBars() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class); // 設定以外は空。楽曲 DB・スコア DB・IR に触れると NPE になる
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final TimerManager timer = context.timer();
		final MainState demo = PreviewStates.create(main, context, bms.player.beatoraja.skin.SkinType.MUSIC_SELECT);
		check(demo instanceof MusicSelector, "demo is a real MusicSelector: " + demo.getClass().getSimpleName());
		final DemoMusicSelector select = (DemoMusicSelector) demo;
		final Bar first = select.getSelectedBar();
		check(first instanceof SongBar song && song.existsSong() && first.getScore() != null, "starts on an owned, played chart");
		check(context.resource().getSongdata() == ((SongBar) first).getSongData(), "song information follows the cursor");
		check(((SongBar) first).getSongData().getInformation() != null, "note distribution information");
		eq(select.getScoreDataProperty().getNowEXScore(), first.getScore().getExscore(), "score properties follow the cursor");
		eq(select.getBarManager().getDirectory().size, 1, "inside a folder");

		final MusicSelectSkin skin = new MusicSelectSkin(header());
		skin.setInput(500);
		context.attach(demo, skin);
		eq(timer.getNowTime(), 0, "starts at Timer=0");
		advance(nanos, context, 100);
		check(timer.isTimerOn(TIMER_SONGBAR_CHANGE) && !timer.isTimerOn(TIMER_STARTINPUT), "bar shown before input");
		check(select.getCurrentRankingData() == null, "ranking not loaded yet");
		advance(nanos, context, 500);
		check(timer.isTimerOn(TIMER_STARTINPUT) && timer.isTimerOn(TIMER_IR_CONNECT_BEGIN), "input accepted, IR connecting");
		advance(nanos, context, 800);
		check(timer.isTimerOn(TIMER_IR_CONNECT_SUCCESS) && !timer.isTimerOn(TIMER_IR_CONNECT_BEGIN), "IR loaded");
		final var ranking = select.getCurrentRankingData();
		check(ranking != null && ranking.getTotalPlayer() == 41 && ranking.getRank() >= 1 && ranking.getRank() <= 41,
				"fixture ranking with the player in it");
		check(ranking.getScore(0).getExscore() >= ranking.getScore(40).getExscore(), "ranking sorted by score");

		advance(nanos, context, DemoMusicSelector.moveTime(skin, 0) - 1400 + 100);
		eq(select.moved(), 1, "cursor moved once");
		check(select.getSelectedBar() != first && select.getCurrentRankingData() == null, "ranking reloads after a move");
		advance(nanos, context, DemoMusicSelector.moveTime(skin, DemoMusicSelector.MOVES - 1) - timer.getNowTime() + 100);
		eq(select.moved(), DemoMusicSelector.MOVES, "all moves done");
		check(select.getSelectedBar() instanceof DirectoryBar, "stops on a folder: " + select.getSelectedBar().getTitle());
		check(context.resource().getSongdata() == null, "no song information on a folder");

		advance(nanos, context, DemoMusicSelector.panelOpenTime(skin) - timer.getNowTime() + 100);
		eq(select.getPanelState(), 1, "option panel open");
		check(timer.isTimerOn(TIMER_PANEL1_ON), "panel timer");
		advance(nanos, context, DemoMusicSelector.PANEL_HOLD);
		eq(select.getPanelState(), 0, "option panel closed");
		check(timer.isTimerOn(TIMER_PANEL1_OFF), "panel close timer");
		advance(nanos, context, DemoMusicSelector.END_DELAY);
		eq(timer.getNowTime(), 0, "loops back to Timer=0");
		eq(select.moved(), 0, "script restarts");
		check(select.getSelectedBar() == first, "cursor back on the first chart");

		PreviewGuard.run(context.sandbox(), () -> {
			select.select(first);
			select.selectSong(BMSPlayerMode.PLAY);
		});
		eq(context.sandbox().blockedCount(null), 2, "selection does not change state");
	}

	private static void demoPlayRunsTheChartSilently() throws Exception {
		GdxNativesLoader.load();
		final var oldFiles = Gdx.files;
		Gdx.files = new Lwjgl3Files();
		try (var gl = new MockTextureEnvironment()) { // レーンの文字のテクスチャ
			final AtomicLong nanos = new AtomicLong(1_000_000_000L);
			// 設定以外は空。音・入力・スコア DB・本体のオフセットに触れると NPE になる
			final MainController main = allocate(MainController.class);
			final Config config = new Config();
			set(main, MainController.class, "config", config);
			final Config resourceConfig = new Config();
			resourceConfig.setAudioConfig(new AudioConfig()); // 音量だけ読む
			final PreviewContext context = new PreviewContext(nanos::get,
					new PlayerResource(null, resourceConfig, new PlayerConfig()), new IntMap<>());
			final TimerManager timer = context.timer();
			check(PreviewStates.supports(SkinType.PLAY_7KEYS) && PreviewStates.supports(SkinType.PLAY_14KEYS),
					"play skins have a demo");
			check(PreviewStates.supports(SkinType.PLAY_7KEYS_BATTLE) && PreviewStates.supports(SkinType.PLAY_5KEYS_BATTLE)
					&& PreviewStates.supports(SkinType.PLAY_24KEYS_BATTLE), "battle skins have a demo play");
			check(!PreviewStates.supports(SkinType.PLAY_9KEYS_BATTLE), "9KEYS BATTLE stays on the old preview");
			final MainState demo = PreviewStates.create(main, context, SkinType.PLAY_7KEYS);
			check(demo instanceof BMSPlayer, "demo is a real BMSPlayer: " + demo.getClass().getSimpleName());
			final BMSPlayer player = (BMSPlayer) demo;
			final BMSModel model = context.resource().getBMSModel();
			eq(context.resource().getPlayMode().mode.ordinal(), BMSPlayerMode.Mode.AUTOPLAY.ordinal(), "autoplay");
			check(model.getTotalNotes() > 100, "a chart to play: " + model.getTotalNotes());
			check(longNotes(model) > 10, "the chart has long notes: " + longNotes(model));

			final PlaySkin skin = new PlaySkin(header());
			skin.setInput(500);
			skin.setLoadend(1000);
			skin.setPlaystart(1000);
			skin.setFinishMargin(1000);
			skin.setFadeout(500);
			context.attach(demo, skin);
			eq(timer.getNowTime(), 0, "starts at Timer=0");
			advance(nanos, context, 100);
			eq(player.getState(), BMSPlayer.STATE_PRELOAD, "loading first");
			check(player.getLanerender() != null && player.getJudgeManager() != null, "lanes and judge ready");
			advance(nanos, context, 1000);
			eq(player.getState(), BMSPlayer.STATE_READY, "READY after the skin's load time");
			check(timer.isTimerOn(TIMER_READY), "READY timer");
			advance(nanos, context, 1100);
			eq(player.getState(), BMSPlayer.STATE_PLAY, "playing after the skin's play start");

			final int keyOn = SkinPropertyMapper.keyOnTimerId(0, 1);
			boolean beam = false, bomb = false;
			while (player.getState() == BMSPlayer.STATE_PLAY && timer.getNowTime() < 60_000) {
				advance(nanos, context, 20);
				beam |= timer.isTimerOn(keyOn);
				bomb |= timer.isTimerOn(TIMER_BOMB_1P_KEY1);
			}
			eq(player.getState(), BMSPlayer.STATE_FINISHED, "plays to the end");
			eq(player.getPastNotes(), model.getTotalNotes(), "every note judged");
			eq(player.getJudgeCount(0, true) + player.getJudgeCount(0, false), model.getTotalNotes(), "autoplay: all PGREAT");
			eq(player.getJudgeManager().getCourseCombo(), model.getTotalNotes(), "full combo");
			eq(player.getScoreDataProperty().getNowEXScore(), model.getTotalNotes() * 2, "score properties follow the play");
			check(player.getGauge().getGauge().isMax(), "gauge filled");
			check(beam && bomb, "key beams and bombs shown");
			check(context.offset(OFFSET_SCRATCHANGLE_1P).r != 0, "turntable turns on the preview's own offsets");
			check(player.getScoreDataProperty().getBestScore() > 0 && player.getScoreDataProperty().getRivalScore() > 0,
					"best and target scores for the pacemaker");

			advance(nanos, context, 1100);
			check(timer.isTimerOn(TIMER_FADEOUT), "fades out after the finish margin");
			advance(nanos, context, 600);
			eq(timer.getNowTime(), 0, "loops back to Timer=0");
			eq(player.getState(), BMSPlayer.STATE_PRELOAD, "loading again");
			eq(player.getPastNotes(), 0, "judge reset");
			eq(countJudgedNotes(model), 0, "notes reset");
			check(!timer.isTimerOn(TIMER_PLAY), "play timer reset");

			PreviewGuard.run(context.sandbox(), () -> {
				player.stopPlay();
				player.executeEvent(15, 0, 0);
			});
			eq(context.sandbox().blockedCount(null), 2, "stop and skin events do nothing in the demo");

			// シナリオ: 中盤で見逃す(クリア) / 見逃し続けて閉店
			eq(context.scenarios(), List.of("AUTOPLAY", "MISSES", "FAILED"), "play scenarios");
			context.setScenario(DemoBMSPlayer.MISSES);
			eq(timer.getNowTime(), 0, "scenario change restarts from Timer=0");
			eq(player.getState(), BMSPlayer.STATE_PRELOAD, "scenario change restarts the script");
			while (player.getState() != BMSPlayer.STATE_PLAY && timer.getNowTime() < 5000) {
				advance(nanos, context, 100);
			}
			while (player.getState() == BMSPlayer.STATE_PLAY && timer.getNowTime() < 60_000) {
				advance(nanos, context, 20);
			}
			eq(player.getState(), BMSPlayer.STATE_FINISHED, "MISSES still finishes");
			final int poor = player.getJudgeCount(4, true) + player.getJudgeCount(4, false);
			check(poor > 0 && poor < model.getTotalNotes() / 4, "some notes missed: " + poor);
			check(player.getJudgeManager().getCourseCombo() < model.getTotalNotes(), "combo broken");
			check(!player.getGauge().isFailed(), "MISSES clears");

			context.setScenario(DemoBMSPlayer.FAILED);
			check(player.getGauge().getType() == GrooveGauge.HARD, "FAILED plays on a hard gauge");
			while (player.getState() != BMSPlayer.STATE_PLAY && timer.getNowTime() < 5000) {
				advance(nanos, context, 100);
			}
			while (player.getState() == BMSPlayer.STATE_PLAY && timer.getNowTime() < 60_000) {
				advance(nanos, context, 20);
			}
			eq(player.getState(), BMSPlayer.STATE_FAILED, "FAILED closes the play");
			check(timer.isTimerOn(TIMER_FAILED), "failed timer");
			check(player.getPastNotes() < model.getTotalNotes(), "fails before the end");
			advance(nanos, context, 1000);
			eq(timer.getNowTime(), 0, "loops back after the close");
			eq(context.scenario(), DemoBMSPlayer.FAILED, "scenario kept on loop");

			// 前にシークすると判定も進む。戻すと最初からやり直して同じ所まで進める
			context.setScenario(DemoBMSPlayer.AUTO);
			context.seek(10_000);
			eq(timer.getNowTime(), 10_000, "seek forward");
			eq(player.getState(), BMSPlayer.STATE_PLAY, "playing after the seek");
			final int judgedAt10 = player.getPastNotes();
			check(judgedAt10 > 0, "notes judged while seeking: " + judgedAt10);
			context.seek(-5000);
			eq(timer.getNowTime(), 5000, "seek back");
			check(player.getPastNotes() < judgedAt10, "judges rewound");
			context.seek(5000);
			eq(player.getPastNotes(), judgedAt10, "same judges at the same time");
			context.dispose();
		} finally {
			Gdx.files = oldFiles;
		}
	}

	/**
	 * BATTLE スキンのデモ: SP の譜面を左右に複製し、1P/2P を別々に数える。2P のゲージは別に持ち、
	 * 2P のスコアをターゲットの値として出す
	 */
	private static void battleDemoPlaysBothSides() throws Exception {
		GdxNativesLoader.load();
		final var oldFiles = Gdx.files;
		Gdx.files = new Lwjgl3Files();
		try (var gl = new MockTextureEnvironment()) {
			final AtomicLong nanos = new AtomicLong(1_000_000_000L);
			final MainController main = allocate(MainController.class);
			final Config config = new Config();
			set(main, MainController.class, "config", config);
			final Config resourceConfig = new Config();
			resourceConfig.setAudioConfig(new AudioConfig());
			final PreviewContext context = new PreviewContext(nanos::get,
					new PlayerResource(null, resourceConfig, new PlayerConfig()), new IntMap<>());
			final TimerManager timer = context.timer();
			final BMSPlayer player = (BMSPlayer) PreviewStates.create(main, context, SkinType.PLAY_7KEYS_BATTLE);
			final BMSModel model = context.resource().getBMSModel();
			eq(model.getMode().ordinal(), Mode.BEAT_14K.ordinal(), "battle chart is laid out on both sides");
			check(player.isBattle() && player.getSkinType() == SkinType.PLAY_7KEYS_BATTLE, "battle skin type");

			final PlaySkin skin = new PlaySkin(header());
			skin.setInput(500);
			skin.setLoadend(1000);
			skin.setPlaystart(1000);
			skin.setFinishMargin(1000);
			skin.setFadeout(500);
			context.attach(player, skin);
			while (player.getState() != BMSPlayer.STATE_PLAY && timer.getNowTime() < 5000) {
				advance(nanos, context, 100);
			}
			final var judge = player.getJudgeManager();
			check(judge.isBattle(), "judge splits 1P and 2P");
			final int sideNotes = model.getTotalNotes() / 2;
			eq(judge.getScoreData(0).getNotes(), sideNotes, "1P notes");
			eq(judge.getScoreData(1).getNotes(), sideNotes, "2P notes");
			check(player.getGauge(1) != null && player.getGauge(1) != player.getGauge(0), "2P has its own gauge");
			while (player.getState() == BMSPlayer.STATE_PLAY && timer.getNowTime() < 60_000) {
				advance(nanos, context, 20);
			}
			eq(player.getState(), BMSPlayer.STATE_FINISHED, "battle plays to the end");
			check(player.isNoteEnd(), "both sides judged every note");
			eq(judge.getPastNotes(0), sideNotes, "1P judged its notes");
			eq(judge.getPastNotes(1), sideNotes, "2P judged its notes");
			eq(judge.getScoreData(0).getExscore(), sideNotes * 2, "1P all PGREAT");
			eq(judge.getScoreData(1).getExscore(), sideNotes * 2, "2P all PGREAT");
			eq(judge.getScoreData(1).getCombo(), sideNotes, "2P full combo");
			eq(player.getScoreDataProperty().getNowEXScore(), sideNotes * 2, "1P score property");
			eq(player.getScoreDataProperty().getRivalScore(), sideNotes * 2, "2P score as the target");
			eq(player.getScoreDataProperty().getNowRivalScore(), sideNotes * 2, "2P live score as the target");
			check(player.getGauge(0).getGauge().isMax() && player.getGauge(1).getGauge().isMax(), "both gauges filled");
			check(timer.isTimerOn(TIMER_FULLCOMBO_2P), "2P full combo timer");
			check(player.getBattleGaugeLog() != null && player.getBattleGaugeLog()[0].size > 0, "2P gauge log");
			context.dispose();
		} finally {
			Gdx.files = oldFiles;
		}
	}

	/** ロングノーツの数。始点が終点より前で、isEnd() が終点だけ true であることも確かめる */
	private static int longNotes(BMSModel model) {
		int count = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = 0; lane < model.getMode().key; lane++) {
				if (tl.getNote(lane) instanceof bms.model.LongNote ln && !ln.isEnd()) {
					final bms.model.LongNote tail = ln.getPair();
					check(tail != null && tail.isEnd() && tail.getPair() == ln, "long note paired with its end");
					check(tail.getMicroTime() > ln.getMicroTime() && tail.getSection() > ln.getSection(),
							"long note starts before it ends: " + ln.getMicroTime() + " -> " + tail.getMicroTime());
					count++;
				}
			}
		}
		return count;
	}

	// ---- helpers ----

	private static PlayerResource newResource() {
		return new PlayerResource(null, new Config(), new PlayerConfig());
	}

	private static SkinHeader header() {
		final SkinHeader header = new SkinHeader();
		header.setSourceResolution(Resolution.HD);
		header.setDestinationResolution(Resolution.HD);
		return header;
	}

	private static int countJudgedNotes(BMSModel model) {
		int count = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = 0; lane < model.getMode().key; lane++) {
				final Note n = tl.getNote(lane);
				if (n != null && n.getState() >= 1) {
					count++;
				}
			}
		}
		return count;
	}

	private static void previewPausesSeeksAndRewinds() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final TimerManager timer = context.timer();
		final MainState demo = PreviewStates.create(main, context, bms.player.beatoraja.skin.SkinType.RESULT);
		final MusicResultSkin skin = new MusicResultSkin(header());
		skin.setInput(500);
		skin.setScene(60_000);
		skin.setFadeout(300);
		skin.setRankTime(1000);
		context.attach(demo, skin);
		advance(nanos, context, 300);
		eq(context.time(), 300, "running");

		context.setPaused(true);
		check(context.isPaused(), "paused");
		advance(nanos, context, 5000);
		eq(context.time(), 300, "time stops while paused");
		check(!timer.isTimerOn(TIMER_STARTINPUT), "script stops while paused");
		context.seek(1900);
		eq(context.time(), 2200, "seek moves a paused preview");
		check(timer.isTimerOn(TIMER_RESULT_UPDATESCORE), "script follows the seek");
		advance(nanos, context, 1000);
		eq(context.time(), 2200, "still paused after the seek");
		context.setPaused(false);
		advance(nanos, context, 100);
		eq(context.time(), 2300, "resumes where it stopped");

		context.seek(-2000);
		eq(context.time(), 300, "seek back");
		check(!timer.isTimerOn(TIMER_RESULT_UPDATESCORE) && !timer.isTimerOn(TIMER_STARTINPUT), "earlier timers only");
		context.seek(-5000);
		eq(context.time(), 0, "seek back stops at Timer=0");
		context.seek(1500);
		context.rewind();
		eq(context.time(), 0, "rewind");
		check(!timer.isTimerOn(TIMER_STARTINPUT), "timers reset on rewind");
		advance(nanos, context, 600);
		check(timer.isTimerOn(TIMER_STARTINPUT), "runs again after rewind");
		context.dispose();
	}

	private static void resultScenariosChangeTheScore() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final MusicResult result = (MusicResult) PreviewStates.create(main, context, bms.player.beatoraja.skin.SkinType.RESULT);
		final MusicResultSkin skin = new MusicResultSkin(header());
		skin.setInput(500);
		skin.setScene(60_000);
		skin.setFadeout(300);
		context.attach(result, skin);
		eq(context.scenarios(), List.of("CLEAR", "FULL COMBO", "FAILED", "BATTLE"), "result scenarios");
		eq(context.scenario(), 0, "CLEAR first");
		final int clear = result.getNewScore().getClear();
		check(clear > ClearType.Failed.id && clear < ClearType.FullCombo.id, "cleared: " + clear);
		check(result.getNewScore().getMinbp() > 0, "with misses");

		advance(nanos, context, 1000);
		context.setScenario(1);
		eq(context.time(), 0, "scenario change restarts");
		check(result.getNewScore() == context.resource().getScoreData(), "result follows the new play");
		check(result.getNewScore().getClear() >= ClearType.FullCombo.id, "full combo: " + result.getNewScore().getClear());
		eq(result.getNewScore().getMinbp(), 0, "no miss");
		eq(result.getScoreDataProperty().getNowEXScore(), result.getNewScore().getExscore(), "score properties follow");

		context.setScenario(2);
		eq(result.getNewScore().getClear(), ClearType.Failed.id, "failed");
		check(context.resource().getGrooveGauge().getValue() == 0 || result.getNewScore().getMinbp() > 0,
				"failed play has misses");
		context.setScenario(0);
		eq(result.getNewScore().getClear(), clear, "back to the same clear");
		context.dispose();
	}

	private static void courseScenarioFailsMidway() throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		final PreviewContext context = new PreviewContext(nanos::get, newResource(), new IntMap<>());
		final CourseResult result = (CourseResult) PreviewStates.create(main, context,
				bms.player.beatoraja.skin.SkinType.COURSE_RESULT);
		final CourseResultSkin skin = new CourseResultSkin(header());
		skin.setInput(500);
		skin.setScene(60_000);
		skin.setFadeout(300);
		context.attach(result, skin);
		eq(context.scenarios(), List.of("CLEAR", "FAILED"), "course scenarios");
		check(result.getNewScore().getClear() > ClearType.Failed.id, "course cleared");
		final int notes = result.getNewScore().getNotes();
		context.setScenario(1);
		eq(result.getNewScore().getClear(), ClearType.Failed.id, "course failed");
		eq(result.getNewScore().getNotes(), notes, "unplayed stages still count their notes");
		eq(context.resource().getCourseGauge().size, 4, "gauge history for every stage");
		final var lastStage = context.resource().getCourseGauge().get(3);
		check(lastStage[0].size == 0 || lastStage[0].get(lastStage[0].size - 1) == 0f, "nothing after the failure");
		context.setScenario(0);
		check(result.getNewScore().getClear() > ClearType.Failed.id, "back to clear");
		context.dispose();
	}

	private static void advance(AtomicLong nanos, PreviewContext context, long millis) {
		nanos.addAndGet(millis * 1_000_000L);
		context.update();
	}

	private static void delete(Path dir) throws Exception {
		try (Stream<Path> files = Files.walk(dir)) {
			files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
	}

	private static void eq(Object actual, Object expected, String label) {
		check(java.util.Objects.equals(actual, expected), label + ": " + actual + " != " + expected);
	}

	private static void eq(long actual, long expected, String label) {
		check(actual == expected, label + ": " + actual + " != " + expected);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

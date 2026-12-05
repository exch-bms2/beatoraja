package bms.player.beatoraja.preview;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.ObjectMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;

/**
 * スキンプレビュー基盤(段階0)。専用タイマー、副作用の遮断、Lua io の仮想ファイル、決定画面のデモ。描画・音声デバイス不要。
 */
public final class SkinPreviewSandboxTest {

	public static void main(String[] args) throws Exception {
		timerStartsAtZeroWithItsOwnClock();
		guardScopesNestAndCount();
		sideEffectsAreBlocked();
		luaIoWritesStayInMemory();
		luaMainStateWritesAreBlocked();
		demoDecideLoopsFromZero();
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
		PreviewGuard.run(sandbox, () -> main.changeState(MainState.MainStateType.PLAY));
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
		final TimerManager timer = new TimerManager(nanos::get);
		final Config config = new Config();
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		final PlayerResource resource = allocate(PlayerResource.class);
		final IntMap<SkinConfig.Offset> saved = new IntMap<>();
		final SkinConfig.Offset offset = new SkinConfig.Offset();
		offset.x = 7;
		saved.put(OFFSET_ALL, offset);
		final PreviewContext context = new PreviewContext(timer, resource, saved);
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

	// ---- helpers ----

	private static void advance(AtomicLong nanos, PreviewContext context, long millis) {
		nanos.addAndGet(millis * 1_000_000L);
		context.update();
	}

	private static void delete(Path dir) throws Exception {
		try (Stream<Path> files = Files.walk(dir)) {
			files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
	}

	private static void eq(long actual, long expected, String label) {
		check(actual == expected, label + ": " + actual + " != " + expected);
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

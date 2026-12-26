package bms.player.beatoraja.preview;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.input;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.luaj.vm2.LuaValue;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.GdxNativesLoader;
import com.badlogic.gdx.utils.IntMap;

import bms.model.NormalNote;
import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.skin.SkinGauge;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/** The default play and result skins show 2P in BATTLE only, and the sample select skin steps through every double play option. */
public final class DefaultBattleSkinTest {
	/** The left edge of the 2P graphs. Replay buttons are the only other objects to the right of it. */
	private static final int PANEL_X = 660;

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		final var oldFiles = Gdx.files;
		Gdx.files = new Lwjgl3Files();
		try (var gl = new MockTextureEnvironment()) {
			SkinLoader.initPixmapResourcePool(4);
			final List<String> lua = result("skin/default/result/result.luaskin");
			final List<String> json = result("skin/default/result.json");
			check(lua.equals(json), "both default result skins show the same 2P panel\n" + lua + "\n" + json);
			play("play10.json", SkinType.PLAY_5KEYS_BATTLE, SkinType.PLAY_10KEYS);
			play("play14.json", SkinType.PLAY_7KEYS_BATTLE, SkinType.PLAY_14KEYS);
			play("play24double.json", SkinType.PLAY_24KEYS_BATTLE, SkinType.PLAY_24KEYS_DOUBLE);
			SkinLoader.getResource().dispose();
		} finally {
			Gdx.files = oldFiles;
		}
		doublePlayOption();
		System.out.println("DefaultBattleSkinTest passed");
	}

	/** @return the 2P objects of a BATTLE result, sorted */
	private static List<String> result(String path) throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final Config config = new Config();
		config.setAudioConfig(new AudioConfig());
		final PlayerConfig player = new PlayerConfig();
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		set(main, MainController.class, "player", player);
		final PlayerResource resource = new PlayerResource(null, config, player);
		set(main, MainController.class, "resource", resource);
		final PreviewContext context = new PreviewContext(nanos::get, resource, new IntMap<>());
		final SkinConfig selected = new SkinConfig(path);
		selected.validate();
		final Skin skin = context.load(main, SkinType.RESULT, selected);
		check(skin != null, path + " loads");
		nanos.addAndGet(1_000_000_000L);
		context.update();

		final List<SkinObject> clear = drawn(skin, context);
		check(clear.stream().noneMatch(o -> o.region.x > PANEL_X && o.region.y > 130 && o.region.y < 480),
				path + ": nothing of 2P outside BATTLE");
		context.setScenario(PreviewFixtures.RESULT_BATTLE);
		nanos.addAndGet(1_000_000_000L);
		context.update();
		final MusicResult result = (MusicResult) context.state();
		check(result.isBattleResult() && result.getBattleScore() == resource.getTargetScoreData(), "BATTLE demo");
		check(result.getNewScore().getNotes() == result.getBattleScore().getNotes()
				&& result.getNewScore().getNotes() * 2 == resource.getBMSModel().getTotalNotes(), "each side has its own notes");
		check(result.getBattleTimingDistribution() != null, "2P timing");
		final var gauge2P = (SkinGauge) placed(ScreenObjects.INSTALLED.gauge(new TextureRegion[1][36], 0, 0, 50, 0, 3, 33, 0, 500, 1, true));
		check(prepared(context, gauge2P), "2P gauge on the result");
		final var value = SkinGauge.class.getDeclaredField("value");
		value.setAccessible(true);
		check(value.getFloat(gauge2P) == resource.getBattleGauge()[resource.getBattleGrooveGauge().getType()].peek(), "2P gauge value on the result");
		final List<SkinObject> battle = drawn(skin, context);
		// BATTLE has no previous best: its miss count, its combo and their differences are the only things missing
		final var lost = clear.stream().filter(o -> !battle.contains(o)
				&& !(o instanceof SkinNumber && (o.region.x == 240 || o.region.x == 550))).map(o -> o.getClass().getSimpleName() + " " + o.region).toList();
		check(lost.isEmpty(), path + ": BATTLE keeps everything else: " + lost);
		battle.removeAll(clear);
		// 10 labels, lamp, 9 numbers, 2 graphs, 1P / 2P and WIN / LOSE
		check(battle.size() == 26, path + ": " + battle.size() + " objects of BATTLE");
		check(clear.stream().noneMatch(a -> battle.stream().anyMatch(b -> a.region.width < 1000 && b.region.overlaps(a.region))),
				path + ": BATTLE covers nothing");

		context.setScenario(PreviewFixtures.RESULT_CLEAR);
		nanos.addAndGet(1_000_000_000L);
		context.update();
		check(resource.getBattleGauge() == null && resource.getBattleTiming() == null && drawn(skin, context).equals(clear),
				path + ": back to a single result");
		check(!prepared(context, gauge2P), "no 2P gauge on a single result");
		final List<String> objects = battle.stream().map(o -> o.getClass().getSimpleName() + " " + o.region).sorted().toList();
		context.dispose();
		return objects;
	}

	/** The double play skins show the gauge and the judge counts of each side in BATTLE only. */
	private static void play(String name, SkinType battleType, SkinType doubleType) throws Exception {
		final AtomicLong nanos = new AtomicLong(1_000_000_000L);
		final PreviewContext single = load(nanos, name, doubleType, false);
		final List<SkinObject> singleGauges = drawn(single.state().getSkin(), single).stream().filter(o -> o instanceof SkinGauge).toList();
		check(singleGauges.size() == 1 && ((SkinGauge) singleGauges.get(0)).getPlayer() == 0, name + ": one gauge in double play");
		check(((BMSPlayer) single.state()).getJudgeManager().getRecentJudges(1) == null, name + ": no 2P timing in double play");
		check(!prepared(single, hitError(2)) && !prepared(single, timing(2)), name + ": 2P timing bars are hidden in double play");
		check(prepared(single, hitError(1)) && prepared(single, timing(1)), name + ": timing bars of every lane in double play");
		single.dispose();

		final PreviewContext battle = load(nanos, name, battleType, true);
		final BMSPlayer player = (BMSPlayer) battle.state();
		final AbstractJudgeManager judge = player.getJudgeManager();
		final List<SkinObject> objects = drawn(player.getSkin(), battle);
		final List<SkinGauge> gauges = objects.stream().filter(o -> o instanceof SkinGauge).map(o -> (SkinGauge) o).toList();
		check(gauges.size() == 2 && gauges.get(0).getPlayer() == 0 && gauges.get(1).getPlayer() == 1, name + ": a gauge for each side");
		check(gauges.get(0).region.width == gauges.get(1).region.width && gauges.get(0).region.y == gauges.get(1).region.y
				&& !gauges.get(0).region.overlaps(gauges.get(1).region), name + ": the gauges are alike and apart");
		for (int side = 0; side < 2; side++) {
			final var value = SkinGauge.class.getDeclaredField("value");
			value.setAccessible(true);
			check(value.getFloat(gauges.get(side)) == player.getGauge(side).getValue(), name + ": gauge of " + (side + 1) + "P");
			final int poor = judge.getScoreData(side).getJudgeCount(4);
			check(poor > 0 && IntegerPropertyFactory.getIntegerProperty(side == 0 ? 114 : 134).get(player) == poor, name + ": POOR of " + (side + 1) + "P");
		}
		check(judge.getScoreData(0).getExscore() > judge.getScoreData(1).getExscore(), name + ": the demo is won by 1P");

		// Timings stay on the side that made them
		final long[] left = judge.getRecentJudges(0), right = judge.getRecentJudges(1);
		check(left == judge.getRecentJudges() && left != right, name + ": 1P is the default");
		final int leftIndex = judge.getRecentJudgesIndex(0), rightIndex = judge.getRecentJudgesIndex(1);
		check(leftIndex == judge.getTimingData().timings().length % 100
				&& rightIndex == judge.getBattleTimingData().timings().length % 100 && leftIndex != rightIndex, name + ": counted apart");
		judge(judge, 0, 12_000);
		judge(judge, 1, -34_000);
		judge(judge, 1, 5_000);
		check(judge.getRecentJudgesIndex() == (leftIndex + 1) % 100 && left[(leftIndex + 1) % 100] == 12
				&& judge.getMicroRecentJudges()[(leftIndex + 1) % 100] == 12_000, name + ": 1P timing");
		check(judge.getRecentJudgesIndex(1) == (rightIndex + 2) % 100 && right[(rightIndex + 1) % 100] == -34
				&& right[(rightIndex + 2) % 100] == 5, name + ": 2P timing");
		for (int side = 0; side < 2; side++) {
			for (SkinObject bar : List.of(hitError(side + 1), timing(side + 1))) {
				check(prepared(battle, bar), name + ": timing bar of " + (side + 1) + "P");
				final var recent = bar.getClass().getDeclaredField("recent");
				recent.setAccessible(true);
				check(recent.get(bar) == judge.getRecentJudges(side), name + ": the bar shows its own side");
			}
		}
		battle.dispose();
	}

	/** Judges the first note of a side again with the given timing. */
	private static void judge(AbstractJudgeManager judge, int side, long timing) throws Exception {
		final var states = AbstractJudgeManager.class.getDeclaredField("states");
		states.setAccessible(true);
		final Object[] lanes = (Object[]) states.get(judge);
		final Object lane = lanes[side * lanes.length / 2];
		for (var method : AbstractJudgeManager.class.getDeclaredMethods()) {
			if (method.getName().equals("updateMicro") && method.getParameterCount() == 6) {
				method.setAccessible(true);
				method.invoke(judge, lane, new NormalNote(1), 20_000_000L, 1, timing, false);
			}
		}
	}

	private static SkinObject hitError(int player) {
		final var visualizer = new JsonSkin.HitErrorVisualizer();
		check(visualizer.player == 1, "1P by default");
		visualizer.player = player;
		return placed(ScreenObjects.INSTALLED.hitErrorVisualizer(visualizer));
	}

	private static SkinObject timing(int player) {
		final var visualizer = new JsonSkin.TimingVisualizer();
		check(visualizer.player == 1, "1P by default");
		visualizer.player = player;
		return placed(ScreenObjects.INSTALLED.timingVisualizer(visualizer));
	}

	private static SkinObject placed(SkinObject object) {
		object.setDestination(0, 0, 0, 301, 20, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
		return object;
	}

	private static boolean prepared(PreviewContext context, SkinObject object) {
		object.prepare(context.time(), context.state());
		return object.draw;
	}

	private static PreviewContext load(AtomicLong nanos, String name, SkinType type, boolean battle) throws Exception {
		final Config config = new Config();
		config.setAudioConfig(new AudioConfig());
		final PlayerConfig player = new PlayerConfig();
		if (battle) player.setKeyModeConvert(KeyModeConvert.BATTLE.id());
		final MainController main = allocate(MainController.class);
		set(main, MainController.class, "config", config);
		set(main, MainController.class, "player", player);
		set(main, MainController.class, "input", input(player.getPlayConfig(type.getMode()).getKeyboardConfig()));
		final PlayerResource resource = new PlayerResource(null, config, player);
		set(main, MainController.class, "resource", resource);
		final PreviewContext context = new PreviewContext(nanos::get, resource, new IntMap<>());
		final SkinConfig selected = new SkinConfig("skin/default/" + name);
		selected.validate();
		check(context.load(main, type, selected) != null, name + " loads");
		context.setScenario(DemoBMSPlayer.MISSES);
		for (int i = 0; i < 400; i++) {
			nanos.addAndGet(50_000_000L);
			context.update();
		}
		return context;
	}

	private static List<SkinObject> drawn(Skin skin, PreviewContext context) {
		return PreviewGuard.call(context.sandbox(), () -> {
			final List<SkinObject> drawn = new ArrayList<>();
			for (SkinObject object : skin.getAllSkinObjects()) {
				object.prepare(context.time(), context.state());
				if (object.draw) drawn.add(object);
			}
			return drawn;
		});
	}

	private static void doublePlayOption() throws Exception {
		final PlayerConfig player = new PlayerConfig();
		final PlayerResource resource = allocate(PlayerResource.class);
		set(resource, PlayerResource.class, "pconfig", player);
		final var selector = allocate(Selection.class);
		set(selector, MainState.class, "resource", resource);
		final Path file = Path.of("skin/default/select/select.luaskin");
		final var lua = new SkinLuaAccessor(false);
		try {
			lua.exportMainStateAccessor(selector);
			lua.setDirectory(file.getParent());
			final LuaValue row = lua.exec("""
					skin_config = {number = {motion = 0}, color = {accent = '#E9B98FFF'}}
					local skin = require('selectmain').main()
					local row = {}
					for _, d in ipairs(skin.destination) do
						if d.id == 'options1_5_field' then row.click = d.onClick end
						if d.id == 'options1_4' then row.gauge2P = d.draw end
					end
					for _, t in ipairs(skin.text) do
						if t.id == 'options1_5_value' then row.value = t.value end
					end
					return row
					""");
			final String[] names = {"OFF", "FLIP", "DOUBLE BATTLE", "DOUBLE BATTLE AS", "BATTLE", "BATTLE AS"};
			final KeyModeConvert[] converts = {KeyModeConvert.OFF, KeyModeConvert.OFF, KeyModeConvert.DOUBLE_MIRROR,
					KeyModeConvert.DOUBLE_MIRROR, KeyModeConvert.BATTLE, KeyModeConvert.BATTLE};
			for (int step : new int[] {1, -1}) {
				for (int i = 0, at = 0; i <= 12; i++, at = Math.floorMod(at + step, 6)) {
					check(names[at].equals(row.get("value").call().tojstring()), names[at] + ": " + row.get("value").call());
					check(player.getKeyModeConvert() == converts[at].id(), names[at] + " sets the conversion");
					check(at < 2 || player.getDoubleMirrorScratch() == at % 2, names[at] + " sets the scratch");
					check(row.get("gauge2P").call().toboolean() == at >= 4, "2P gauge only in BATTLE");
					if (i < 12) row.get("click").call(LuaValue.valueOf(step));
				}
			}
			// BATTLE chosen elsewhere while FLIP is set
			player.setDoubleoption(1);
			player.setKeyModeConvert(KeyModeConvert.BATTLE.id());
			player.setDoubleMirrorScratch(1);
			row.get("click").call(LuaValue.valueOf(1));
			check("OFF".equals(row.get("value").call().tojstring()), "BATTLE AS is followed by OFF");
		} finally {
			lua.dispose();
		}
	}

	private static final class Selection extends MusicSelector {
		private Selection() { super(null, false); }
		@Override public void play(SystemSoundManager.SoundType sound) { }
	}

	private static void check(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}
}

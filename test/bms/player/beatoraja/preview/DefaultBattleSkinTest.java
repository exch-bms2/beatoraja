package bms.player.beatoraja.preview;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.allocate;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.luaj.vm2.LuaValue;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.utils.GdxNativesLoader;
import com.badlogic.gdx.utils.IntMap;

import bms.player.beatoraja.*;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;

/** The default result skins show 2P in BATTLE only, and the sample select skin steps through every double play option. */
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
		final List<String> objects = battle.stream().map(o -> o.getClass().getSimpleName() + " " + o.region).sorted().toList();
		context.dispose();
		return objects;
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

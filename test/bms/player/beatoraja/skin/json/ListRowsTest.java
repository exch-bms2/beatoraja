package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.select.*;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

/** Song bars and rankings through the same rows as the key list. */
public final class ListRowsTest {
	private static final class Select extends MusicSelector {
		List<String> calls;
		private Select() { super(null, false); }
		@Override public void play(SystemSoundManager.SoundType sound) {}
		@Override public void selectedBarMoved() { calls.add("moved " + getBarManager().getSelectedIndex()); }
		@Override public void select(Bar bar) { calls.add("open " + bar.getTitle()); }
	}

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		bars();
		ranking();
		invalid();
		System.out.println("ListRowsTest passed");
	}

	private static Select selector(int count) throws Exception {
		var selector = allocate(Select.class);
		selector.calls = new ArrayList<>();
		var manager = allocate(BarManager.class);
		set(manager, BarManager.class, "select", selector);
		set(selector, MusicSelector.class, "manager", manager);
		set(selector, MainState.class, "score", new ScoreDataProperty());
		var main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		set(selector, MainState.class, "main", main);
		var bars = new Bar[count];
		for (int i = 0; i < count; i++) {
			var song = new SongData();
			song.setTitle("曲" + (i + 1));
			song.setLevel(i + 1);
			song.setPath("a.bms");
			bars[i] = new SongBar(song);
		}
		set(manager, BarManager.class, "currentsongs", bars);
		return selector;
	}

	private static void cursor(Select s, int index) throws Exception {
		set(s.getBarManager(), BarManager.class, "selectedindex", index);
	}

	private static JsonSkin.Skin definition(String source, String options, String text, String when) {
		var skin = new JsonSkin.Skin();
		var label = new JsonSkin.Text();
		label.id = "label";
		label.item = text;
		skin.text = new JsonSkin.Text[]{label};
		var part = new JsonSkin.Destination();
		part.id = "label";
		part.when = when;
		part.dst = new JsonSkin.Animation[]{new JsonSkin.Animation()};
		var template = new JsonSkin.RowTemplate();
		template.id = "row";
		template.destination = new JsonSkin.Destination[]{part};
		skin.rowTemplate = new JsonSkin.RowTemplate[]{template};
		var list = new com.badlogic.gdx.utils.Json().fromJson(JsonSkin.SkinList.class, "{" + options + "}");
		list.id = "rows";
		list.source = source;
		list.template = "row";
		list.rowHeight = 20;
		skin.list = new JsonSkin.SkinList[]{list};
		var anchor = new JsonSkin.Destination();
		anchor.id = "rows";
		skin.destination = new JsonSkin.Destination[]{anchor};
		return skin;
	}

	private static String rows(JsonSkin.Skin skin, MainState state) {
		var values = new StringJoiner(",");
		for (var d : skin.destination) {
			boolean shown = d.getDrawConditions()[0].get(state);
			values.add(shown ? d.rowValue.get(state) : "-");
		}
		return values.toString();
	}

	private static void bars() throws Exception {
		var s = selector(5);
		var window = definition("select.bars", "visibleRows:3", "title", null);
		ListRows.expand(window, SkinType.MUSIC_SELECT);
		equal(rows(window, s), "曲1,曲2,曲3");
		cursor(s, 3);
		equal(rows(window, s), "曲2,曲3,曲4");
		cursor(s, 2);
		equal(rows(window, s), "曲2,曲3,曲4");
		var fixed = definition("select.bars", "visibleRows:3,cursorRow:2", "level", null);
		ListRows.expand(fixed, SkinType.MUSIC_SELECT);
		cursor(s, 0);
		equal(rows(fixed, s), "-,1,2");
		var wheel = definition("select.bars", "visibleRows:3,cursorRow:2,wrap:true", "title", null);
		ListRows.expand(wheel, SkinType.MUSIC_SELECT);
		equal(rows(wheel, s), "曲5,曲1,曲2");
		equal(rows(wheel, selector(0)), "-,-,-");
		var marked = definition("select.bars", "visibleRows:3", "index", "selected");
		ListRows.expand(marked, SkinType.MUSIC_SELECT);
		cursor(s, 1);
		equal(rows(marked, s), "-,2,-");

		var repeated = definition("select.bars", "visibleRows:5,cursorRow:3,wrap:true", "title", "selected");
		ListRows.expand(repeated, SkinType.MUSIC_SELECT);
		equal(rows(repeated, selector(2)), "-,-,曲1,-,-");

		Path dir = Files.createTempDirectory("skin-list-");
		try (var gl = new MockTextureEnvironment()) {
			ImageIO.write(new BufferedImage(100, 10, BufferedImage.TYPE_INT_ARGB), "png", dir.resolve("a.png").toFile());
			Path file = dir.resolve("list.luaskin");
			Files.writeString(file, """
				return {type=5, name="List", w=1280, h=720, apiVersion=2, requires={"list.select","group.clip"},
				  source={{id="a", path="a.png"}},
				  image={{id="i0", src="a", w=10, h=10},{id="i1", src="a", x=10, w=10, h=10}},
				  imageset={{id="lamp", images={"i0","i1"}, ref="$item.clear"}},
				  value={{id="level", src="a", w=100, h=10, divx=10, digit=2, ref="$item.level"}},
				  shape={{id="base", type="rect"}},
				  rowTemplate={{id="row", destination={
				    {id="base", action="open", dst={{w=200,h=20}}},
				    {id="lamp", dst={{w=10,h=10}}}, {id="level", dst={{x=20,w=10,h=10}}}}}},
				  list={{id="bars", source="select.bars", template="row", y=40, rowHeight=20, visibleRows=3}},
				  group={{id="panel", clip=true, children={"bars"}}},
				  destination={{id="bars"}, {id="panel", dst={{x=100,y=100,w=200,h=50}}}}}
				""");
			var skin = LuaSkinLoader.sandboxed(file).load(file, SkinType.MUSIC_SELECT, new SkinConfig.Property());
			check(skin != null, "List skin loads");
			try {
				cursor(s, 0);
				skin.prepare(s);
				var objects = skin.getAllSkinObjects();
				check(objects.length == 10, "group and three rows of three parts");
				for (var o : objects) o.prepare(0, s);
				check(objects[1].region.x == 100 && objects[1].region.y == 140 && objects[7].region.y == 100, "rows follow the group");
				check(objects[1].getClip().height == 50, "rows are clipped");
				skin.mousePressed(s, 0, 150, 125);
				check(s.calls.equals(List.of("moved 1", "open 曲2")), "a row moves the cursor before opening " + s.calls);
				s.calls.clear();
				skin.mousePressed(s, 0, 150, 155);
				check(s.calls.isEmpty(), "clipped part of the first row");
				skin.mousePressed(s, 0, 150, 125);
				check(s.calls.equals(List.of("open 曲2")), "already selected");
			} finally { skin.dispose(); }
		} finally {
			try (var files = Files.walk(dir)) {
				for (var f : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
			}
		}
	}

	private static void ranking() throws Exception {
		var scores = new IRScoreData[4];
		for (int i = 0; i < 4; i++) {
			var score = new ScoreData();
			score.setPlayer("P" + i);
			score.setEpg(i < 2 ? 50 : 10 * i);
			scores[i] = new IRScoreData(score);
		}
		var data = new RankingData();
		set(data, RankingData.class, "scores", scores);
		set(data, RankingData.class, "scorerankings", new int[]{1, 1, 3, 4});
		set(data, RankingData.class, "playertypes", new int[]{0, 2, 1, 0});
		set(data, RankingData.class, "irtotal", 4);
		var result = allocate(MusicResult.class);
		var selector = selector(1);
		set(selector, MusicSelector.class, "currentir", data);
		for (MainState state : new MainState[]{result, selector}) {
			var type = state == result ? SkinType.RESULT : SkinType.MUSIC_SELECT;
			var skin = definition("ranking", "visibleRows:3", "name", null);
			ListRows.expand(skin, type);
			if (state == result) {
				equal(rows(skin, state), "-,-,-");
				set(result, AbstractResult.class, "ranking", data);
			}
			equal(rows(skin, state), "P0,P1,P2");
			skin.destination[0].onWheel.exec(state, -9, 0);
			equal(rows(skin, state), "P1,P2,P3");
			skin.destination[0].onWheel.exec(state, 1, 0);
			equal(rows(skin, state), "P0,P1,P2");
			var rank = definition("ranking", "visibleRows:5", "rank", null);
			ListRows.expand(rank, type);
			equal(rows(rank, state), "1,1,3,4,-");
			var you = definition("ranking", "visibleRows:3", "name", "you");
			ListRows.expand(you, type);
			equal(rows(you, state), "-,-,P2");
		}
		wheelOutside(data);
	}

	/** Scrolling elsewhere on the result screen moves the list at once, even from past its last page. */
	private static void wheelOutside(RankingData data) throws Exception {
		var input = allocate(BMSPlayerInputProcessor.class);
		var main = allocate(MainController.class);
		set(main, MainController.class, "input", input);
		var result = allocate(Result.class);
		set(result, MainState.class, "main", main);
		set(result, AbstractResult.class, "ranking", data);
		var skin = definition("ranking", "visibleRows:2", "name", null);
		ListRows.expand(skin, SkinType.RESULT);
		result.setRankingOffset(3);
		equal(rows(skin, result), "P2,P3");
		set(input, BMSPlayerInputProcessor.class, "scrollY", -1f);
		result.input();
		equal(rows(skin, result), "P1,P2");
		set(input, BMSPlayerInputProcessor.class, "scrollY", 9f);
		result.input();
		equal(rows(skin, result), "P2,P3");
		if (result.getRankingOffset() != 2) throw new AssertionError("offset " + result.getRankingOffset());
	}

	private static final class Result extends AbstractResult {
		private Result() { super(null, null); }
		@Override public void create() {}
		@Override public void render() {}
		@Override public ScoreData getNewScore() { return null; }
	}

	private static void invalid() {
		reject("select.bars", "visibleRows:3", "title", null, SkinType.RESULT);
		reject("select.songs", "visibleRows:3", "title", null, SkinType.MUSIC_SELECT);
		reject("select.bars", "visibleRows:3", "keyboard", null, SkinType.MUSIC_SELECT);
		reject("select.bars", "visibleRows:3", "title", "waiting", SkinType.MUSIC_SELECT);
		reject("select.bars", "visibleRows:3,wrap:true", "title", null, SkinType.MUSIC_SELECT);
		reject("ranking", "visibleRows:3,cursorRow:1", "name", null, SkinType.RESULT);
	}

	private static void reject(String source, String options, String text, String when, SkinType type) {
		try {
			ListRows.expand(definition(source, options, text, when), type);
		} catch (IllegalArgumentException expected) {
			return;
		}
		throw new AssertionError("Accepted " + source + " " + options + " " + text + " " + when);
	}

	private static void equal(String actual, String expected) {
		if (!actual.equals(expected)) throw new AssertionError(actual + " != " + expected);
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}

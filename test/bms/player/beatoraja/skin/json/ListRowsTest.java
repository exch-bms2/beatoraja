package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.select.*;
import bms.player.beatoraja.select.bar.*;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import bms.player.beatoraja.skin.property.FloatPropertyFactory;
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
		motion();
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
		MusicSelectorTestSupport.createParts(selector);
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
			scrolling(s, file);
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
		var result = allocate(Result.class);
		set(result, AbstractResult.class, "oldscore", score(20));
		var selector = selector(1);
		MusicSelectorTestSupport.showRanking(selector, data);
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
			var other = definition("ranking", "visibleRows:5", "name", "other");
			ListRows.expand(other, type);
			equal(rows(other, state), "P0,P1,-,P3,-");
			var diff = definition("ranking", "visibleRows:5", "diff_exscore", null);
			ListRows.expand(diff, type);
			equal(rows(diff, state), state == result ? "60,60,0,20,-" : ",,,,-");
			if (state == result) {
				// The result on screen counts even when the record has not been updated yet.
				((Result)state).now = score(30);
				equal(rows(diff, state), "40,40,-20,0,-");
			} else {
				set(selector.getBarManager().getSelected(), Bar.class, "score", score(25));
				equal(rows(diff, state), "50,50,-10,10,-");
			}
		}
		slider(data);
		wheelOutside(data);
	}

	private static ScoreData score(int epg) {
		var score = new ScoreData();
		score.setEpg(epg);
		return score;
	}

	/** With a list, both ends of a slider are the first and the last page; without one it covers all players as before. */
	private static void slider(RankingData data) throws Exception {
		var result = allocate(Result.class);
		set(result, AbstractResult.class, "ranking", data);
		var selector = selector(1);
		MusicSelectorTestSupport.showRanking(selector, data);
		for (MainState state : new MainState[]{result, selector}) {
			var value = FloatPropertyFactory.getRateProperty("ranking_position");
			var writer = FloatPropertyFactory.getRateWriter("ranking_position");
			writer.set(state, .8f);
			check(value.get(state) == .75f, "all players " + value.get(state));
			writer.set(state, 1);
			check(value.get(state) == .75f, "the end is behind the last player");
			var skin = definition("ranking", "visibleRows:2", "name", null);
			ListRows.expand(skin, state == result ? SkinType.RESULT : SkinType.MUSIC_SELECT);
			equal(rows(skin, state), "P2,P3");
			check(value.get(state) == 1, "last page " + value.get(state));
			writer.set(state, .5f);
			equal(rows(skin, state), "P1,P2");
			check(value.get(state) == .5f, "middle");
			writer.set(state, 1);
			equal(rows(skin, state), "P2,P3");
			var all = definition("ranking", "visibleRows:9", "name", "you");
			ListRows.expand(all, state == result ? SkinType.RESULT : SkinType.MUSIC_SELECT);
			rows(all, state);
			check(value.get(state) == 0, "nothing to scroll");
		}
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
		ScoreData now;
		private Result() { super(null, null); }
		@Override public void create() {}
		@Override public void render() {}
		@Override public ScoreData getNewScore() { return now; }
	}

	private static void time(MainState s, long ms) throws Exception { set(s.timer, TimerManager.class, "nowmicrotime", ms * 1000); }

	/** The rows follow the selection; the item under the cursor is marked while it arrives. */
	private static void motion() throws Exception {
		var s = selector(9);
		set(s, MainState.class, "timer", new TimerManager());
		String slide = "visibleRows:3,cursorRow:2,wrap:true,duration:100,easing:linear";
		var skin = definition("select.bars", slide, "title", null);
		var marked = definition("select.bars", slide, "title", "selected");
		ListRows.expand(skin, SkinType.MUSIC_SELECT);
		ListRows.expand(marked, SkinType.MUSIC_SELECT);
		var motion = skin.destination[0].motion;
		step(s, 0, 4, skin, marked, "曲4,曲5,曲6,-", "-,曲5,-,-", 0);
		step(s, 10, 5, skin, marked, "曲4,曲5,曲6,-", "-,-,曲6,-", 0);
		step(s, 60, 5, skin, marked, "曲4,曲5,曲6,曲7", "-,-,曲6,-", .5);
		// Back up from between two rows.
		step(s, 60, 4, skin, marked, "曲4,曲5,曲6,曲7", "-,曲5,-,-", .5);
		step(s, 110, 4, skin, marked, "曲4,曲5,曲6,曲7", "-,曲5,-,-", .25);
		step(s, 160, 4, skin, marked, "曲4,曲5,曲6,-", "-,曲5,-,-", 0);
		// The other end is one row away, and a long jump is cut to one page.
		step(s, 1000, 0, skin, marked, "曲3,曲4,曲5,-", null, 0);
		step(s, 2000, 0, skin, marked, "曲9,曲1,曲2,-", "-,曲1,-,-", 0);
		step(s, 2010, 8, skin, marked, "曲9,曲1,曲2,-", "曲9,-,-,-", 0);
		step(s, 2060, 8, skin, marked, "曲8,曲9,曲1,曲2", "-,曲9,-,-", .5);
		// Another folder and another visit to the screen do not scroll.
		step(s, 3000, 8, skin, marked, "曲8,曲9,曲1,-", "-,曲9,-,-", 0);
		var other = selector(5);
		set(s.getBarManager(), BarManager.class, "currentsongs", get(other.getBarManager()));
		step(s, 3010, 2, skin, marked, "曲2,曲3,曲4,-", "-,曲3,-,-", 0);
		step(s, 5, 4, skin, marked, "曲4,曲5,曲1,-", "-,曲5,-,-", 0);
		check(motion == skin.destination[3].motion && skin.destination[1].edges == null
				&& Arrays.equals(skin.destination[3].edges, new int[]{-40, 20}), "outer rows are clipped to the list");
	}

	/** Rows between two places are cut at the edges of the list, for drawing and for the pointer. */
	private static void scrolling(Select s, Path file) throws Exception {
		Files.writeString(file, Files.readString(file).replace("visibleRows=3", "visibleRows=3, duration=100, easing=\"linear\"")
				.replace("clip=true, ", "").replace("\"group.clip\"", "\"list.motion\""));
		set(s, MainState.class, "timer", new TimerManager());
		var skin = LuaSkinLoader.sandboxed(file).load(file, SkinType.MUSIC_SELECT, new SkinConfig.Property());
		check(skin != null, "Moving list loads");
		try {
			cursor(s, 0);
			skin.prepare(s);
			var o = skin.getAllSkinObjects();
			check(o.length == 13, "one more row " + o.length);
			for (var x : o) x.prepare(0, s);
			check(!o[10].draw && !o[1].hasClip() && o[1].region.y == 140, "at rest");
			cursor(s, 3);
			for (var x : o) x.prepare(0, s);
			time(s, 25);
			for (var x : o) x.prepare(25, s);
			// A quarter of a row: the first one is cut at the top, the additional one at the bottom.
			check(o[1].region.y == 145 && o[1].getClip().y == 100 && o[1].getClip().height == 60, "first row " + o[1].region + o[1].getClip());
			check(!o[4].hasClip() && o[4].region.y == 125, "inner rows are not clipped");
			check(o[10].draw && o[10].region.y == 85 && o[10].getClip().y == 100, "additional row");
			s.calls.clear();
			skin.mousePressed(s, 0, 150, 95);
			skin.mousePressed(s, 0, 150, 162);
			check(s.calls.isEmpty(), "outside the list");
			skin.mousePressed(s, 0, 150, 102);
			check(s.calls.equals(List.of("open 曲4")), "the row that is visible there " + s.calls);
			time(s, 100);
			for (var x : o) x.prepare(100, s);
			check(!o[10].draw && !o[1].hasClip() && o[1].region.y == 140, "arrived");
		} finally { skin.dispose(); }
	}

	private static void step(Select s, long time, int selected, JsonSkin.Skin skin, JsonSkin.Skin marked, String rows, String mark,
			double shift) throws Exception {
		time(s, time);
		cursor(s, selected);
		equal(rows(skin, s), rows);
		String marks = rows(marked, s);
		if (mark != null) equal(marks, mark);
		double actual = skin.destination[0].motion.shift(s);
		check(Math.abs(actual - shift) < 1e-6, "shift at " + time + ": " + actual);
	}

	private static Object get(BarManager manager) { return manager.getBars(); }

	private static void invalid() {
		reject("select.bars", "visibleRows:3,duration:-1", "title", null, SkinType.MUSIC_SELECT);
		reject("select.bars", "visibleRows:3,easing:wobble", "title", null, SkinType.MUSIC_SELECT);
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

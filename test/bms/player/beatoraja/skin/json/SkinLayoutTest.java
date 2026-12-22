package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.LuaSkinLoader;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.*;
import java.nio.file.*;
import java.util.*;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

/** Rows, columns and groups that grow with their content. */
public final class SkinLayoutTest {
	private static KeyConfiguration state;

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		var main = allocate(MainController.class);
		set(main, MainController.class, "config", new Config());
		state = new KeyConfiguration(main);
		row();
		column();
		nested();
		anchored();
		numbers();
		text();
		motion();
		steadyChange();
		invalid();
		System.out.println("SkinLayoutTest passed");
	}

	private interface Check { void run(Skin skin, SkinObject[] objects) throws Exception; }

	private static void with(String body, Check check) throws Exception {
		Path dir = Files.createTempDirectory("skin-layout-");
		try (var gl = new MockTextureEnvironment()) {
			Path file = dir.resolve("layout.luaskin");
			Files.copy(Path.of("font/VL-Gothic-Regular.ttf"), dir.resolve("font.ttf"));
			var digits = new java.awt.image.BufferedImage(100, 10, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			javax.imageio.ImageIO.write(digits, "png", dir.resolve("num.png").toFile());
			Files.writeString(file, """
					local skin = {type=8, name="Layout", w=1280, h=720, apiVersion=2, requires={"group.layout"},
					  source={{id="num", path="num.png"}}, font={{id="f", path="font.ttf"}},
					  shape={{id="a", type="rect"},{id="b", type="rect"},{id="c", type="rect"},{id="back", type="rect"}}}
					""" + body + "\nreturn skin\n");
			var skin = LuaSkinLoader.sandboxed(file).load(file, SkinType.KEY_CONFIG, new SkinConfig.Property());
			check(skin != null, "Skin loads");
			try {
				skin.prepare(state);
				var objects = skin.getAllSkinObjects();
				frame(objects);
				check.run(skin, objects);
			} finally { skin.dispose(); }
		} finally {
			try (var files = Files.walk(dir)) {
				for (var f : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(f);
			}
		}
	}

	private static void frame(SkinObject[] objects) { frame(objects, 0); }
	private static void frame(SkinObject[] objects, long time) { for (var o : objects) o.prepare(time, state); }

	private static void condition(SkinObject o, java.util.function.BooleanSupplier shown) {
		o.setDrawCondition(new bms.player.beatoraja.skin.property.BooleanProperty[] {new bms.player.beatoraja.skin.property.BooleanProperty() {
			public boolean isStatic(MainState s) { return false; }
			public boolean get(MainState s) { return shown.getAsBoolean(); }
		}});
	}

	/** Hidden children leave no space, in the frame in which they disappear. */
	private static void row() throws Exception {
		with("""
				skin.group = {{id="g", children={"b","a","c","back"}, layout={type="row", gap=10, align="center", fit="both",
				  padding={left=5,right=7,top=2,bottom=4}}}}
				skin.destination = {{id="g", dst={{x=100,y=200}}}, {id="back", fill=true, dst={{w=1,h=1}}},
				  {id="a", dst={{x=0,y=3,w=20,h=10}}}, {id="b", dst={{w=30,h=40}}},
				  {id="c", dst={{w=50,h=20}}}}
				""", (skin, o) -> {
			rect(o[0], 100, 177, 132, 46);
			rect(o[1], 100, 177, 132, 46);
			rect(o[3], 105, 181, 30, 40);
			rect(o[2], 145, 199, 20, 10);
			rect(o[4], 175, 191, 50, 20);
			boolean[] show = {false};
			int[] calls = {0};
			o[2].setDrawCondition(new bms.player.beatoraja.skin.property.BooleanProperty[] {
					new bms.player.beatoraja.skin.property.BooleanProperty() {
				public boolean isStatic(MainState s) { return false; }
				public boolean get(MainState s) { calls[0]++; return show[0]; }
			}});
			frame(o);
			check(!o[2].draw && calls[0] == 1, "condition evaluated once per frame");
			rect(o[4], 145, 191, 50, 20);
			rect(o[1], 100, 177, 102, 46);
			show[0] = true;
			frame(o);
			check(o[2].draw, "shown again");
			rect(o[4], 175, 191, 50, 20);
		});
	}

	private static void column() throws Exception {
		with("""
				skin.group = {{id="g", children={"a","b"}, layout={type="column", gap=10, align="end", justify="between"}}}
				skin.destination = {{id="g", dst={{x=100,y=100,w=200,h=300}}},
				  {id="a", dst={{w=20,h=30}}}, {id="b", dst={{w=30,h=40}}}}
				""", (skin, o) -> {
			rect(o[1], 280, 370, 20, 30);
			rect(o[2], 270, 100, 30, 40);
		});
		with("""
				skin.group = {{id="g", children={"a","b"}, layout={type="column", gap=10, justify="end"}}}
				skin.destination = {{id="g", dst={{x=100,y=100,w=200,h=300}}},
				  {id="a", dst={{w=20,h=30}}}, {id="b", dst={{w=30,h=40}}}}
				""", (skin, o) -> {
			rect(o[1], 100, 150, 20, 30);
			rect(o[2], 100, 100, 30, 40);
		});
	}

	/** A growing group pushes the next one aside; clips and pointers follow. */
	private static void nested() throws Exception {
		with("""
				skin.group = {{id="chip", clip=true, children={"back","a","b"}, layout={gap=2, padding={left=3,right=3}, fit="both"}},
				  {id="bar", children={"chip","c"}, layout={gap=10}}}
				skin.shape[3].onWheel = "keyconfig_cursor"
				skin.destination = {{id="bar", dst={{x=10,y=20,w=500,h=100}}}, {id="chip", dst={{h=30}}},
				  {id="back", fill=true, dst={{w=1,h=1}}},
				  {id="a", dst={{w=40,h=20}}}, {id="b", dst={{w=50,h=20}}}, {id="c", dst={{w=60,h=20}}}}
				""", (skin, o) -> {
			rect(o[1], 10, 90, 98, 30);
			rect(o[2], 10, 90, 98, 30);
			rect(o[4], 55, 100, 50, 20);
			rect(o[5], 118, 100, 60, 20);
			check(o[4].getClip().equals(new Rectangle(10, 90, 98, 30)), "clip follows " + o[4].getClip());
			check(skin.pointerMoved(state, 120, 105, 1) && !skin.pointerMoved(state, 12, 105, 1), "pointer follows");
			var hidden = new bms.player.beatoraja.skin.property.BooleanProperty[] {new bms.player.beatoraja.skin.property.BooleanProperty() {
				public boolean isStatic(MainState s) { return false; }
				public boolean get(MainState s) { return false; }
			}};
			o[3].setDrawCondition(hidden);
			o[4].setDrawCondition(hidden);
			frame(o);
			check(!o[1].draw && !o[2].draw, "an empty group disappears with its background");
			rect(o[5], 10, 100, 60, 20);
		});
	}

	/** An anchored group keeps its margin whatever its content is. */
	private static void anchored() throws Exception {
		with("""
				skin.group = {{id="g", children={"a","b"}, layout={gap=10, fit="both"}}}
				skin.destination = {{id="g", anchor="top-right", fit=false, margin={right=20, top=10}, dst={{}}},
				  {id="a", dst={{w=40,h=20}}}, {id="b", dst={{w=50,h=20}}}}
				""", (skin, o) -> {
			rect(o[0], 1160, 690, 100, 20);
			rect(o[2], 1210, 690, 50, 20);
		});
	}

	private static void numbers() throws Exception {
		for (int align = 0; align < 3; align++) {
			int blank = align == 0 ? 20 : align == 1 ? 0 : 10;
			with("""
					skin.value = {{id="n", src="num", w=100, h=10, divx=10, digit=4, align=%d, value=function() return 42 end}}
					skin.group = {{id="g", children={"n","a"}, layout={gap=5}}}
					skin.destination = {{id="g", dst={{x=100,y=100,w=300,h=20}}},
					  {id="n", autoWidth=true, dst={{w=10,h=10}}}, {id="a", dst={{w=40,h=20}}}}
					""".formatted(align), (skin, o) -> {
				near(o[1].region.x, 100 - blank);
				rect(o[2], 125, 100, 40, 20);
			});
		}
	}

	private static void text() throws Exception {
		with("""
				skin.text = {{id="s", font="f", size=20, constantText="abcdef"}, {id="l", font="f", size=20, constantText="abcdefabcdef", align=2},
				  {id="w", font="f", size=20, constantText="aaaa bbbb cccc", wrapping=true}}
				skin.group = {{id="g", children={"s","l"}, layout={fit="width"}},
				  {id="v", children={"w","a"}, layout={type="column", gap=4, fit="height"}}}
				skin.destination = {{id="g", dst={{x=100,y=100,h=20}}}, {id="v", dst={{x=100,y=500,w=60}}},
				  {id="s", autoWidth=true, dst={{h=20}}}, {id="l", autoWidth=true, dst={{w=80,h=20}}},
				  {id="w", dst={{w=60,h=20}}}, {id="a", dst={{w=10,h=10}}}}
				""", (skin, o) -> {
			float width = o[2].region.width;
			check(width > 50 && width < 75, "width of six letters " + width);
			near(o[3].region.width, 80);
			near(o[3].region.x, 100 + width + 80);
			near(o[0].region.width, width + 80);
			rect(o[4], 100, 480, 60, 20);
			float lines = 480 - 4 - 10 - o[5].region.y;
			check(lines > 38 && lines < 60, "two more lines " + lines);
			near(o[1].region.y, o[5].region.y);
			near(o[1].region.y + o[1].region.height, 500);
		});
	}

	/** Siblings, the group, its background and the groups around it move together. */
	private static void motion() throws Exception {
		with("""
				local slide = {duration=100, easing="linear"}
				local function l(t) for k, v in pairs(slide) do t[k] = v end return t end
				skin.group = {{id="g", children={"back","a","b"}, layout=l{gap=10, fit="both"}},
				  {id="o", children={"c","g"}, layout=l{type="column", gap=5, align="end", fit="both"}}}
				skin.destination = {{id="o", anchor="top-right", fit=false, dst={{}}}, {id="g", dst={{}}}, {id="back", fill=true, dst={{w=1,h=1}}},
				  {id="a", dst={{w=40,h=20}}}, {id="b", dst={{w=50,h=30}}}, {id="c", dst={{w=20,h=10}}}}
				""", (skin, o) -> {
			boolean[] show = {true, true};
			condition(o[3], () -> show[0]);
			condition(o[4], () -> show[1]);
			frame(o);
			rect(o[1], 1180, 675, 100, 30);
			rect(o[4], 1230, 675, 50, 30);
			show[0] = false;
			frame(o, 1000);
			rect(o[1], 1230, 675, 50, 30);
			show[0] = true;
			frame(o, 1010);
			rect(o[1], 1230, 675, 50, 30);
			rect(o[4], 1230, 675, 50, 30);
			near(o[3].color.a, 0);
			frame(o, 1060);
			// Halfway: the right edge of everything stays at the anchor.
			rect(o[0], 1205, 675, 75, 45);
			rect(o[1], 1205, 675, 75, 30);
			rect(o[2], 1205, 675, 75, 30);
			rect(o[4], 1230, 675, 50, 30);
			rect(o[3], 1205, 685, 40, 20);
			rect(o[5], 1260, 710, 20, 10);
			near(o[3].color.a, .5f);
			// Turning back starts from what is shown.
			show[1] = false;
			frame(o, 1061);
			near(o[1].region.width, 75);
			frame(o, 1111);
			near(o[1].region.width, 57.5f);
			frame(o, 1161);
			rect(o[1], 1240, 685, 40, 20);
			near(o[3].color.a, 1);
			show[0] = false;
			frame(o, 1170);
			check(!o[1].draw && !o[2].draw, "empty group");
			show[0] = true;
			frame(o, 1180);
			rect(o[1], 1240, 685, 40, 20);
			near(o[3].color.a, .1f);
			// The group fades in as a whole.
			frame(o, 1225);
			near(o[1].color.a, .55f);
			near(o[3].color.a, .55f);
			show[1] = true;
			frame(o, 5000);
			rect(o[1], 1180, 675, 100, 30);
			frame(o, 10);
			rect(o[1], 1180, 675, 100, 30);
		});
	}

	/** What follows a size that changes in every frame keeps moving, and motions of the group itself are not delayed. */
	private static void steadyChange() throws Exception {
		with("""
				skin.group = {{id="g", children={"a","b"}, layout={fit="both", duration=100, easing="easeInOut"}}}
				skin.destination = {{id="g", loop=-1, dst={{time=0, x=0, y=100}, {time=1000, x=1000}}},
				  {id="a", loop=1000, dst={{time=0, w=0, h=20}, {time=1000, w=500}}}, {id="b", dst={{w=50,h=20}}}}
				""", (skin, o) -> {
			for (int time = 0; time <= 1000; time++) {
				frame(o, time);
				float lag = time / 2f - (o[2].region.x - o[0].region.x);
				check(Math.abs(o[0].region.x - time) < .01f && lag > -.01f && lag < 51, "at " + time + " behind by " + lag);
			}
		});
	}

	private static void invalid() {
		String ok = "{id:g,children:[a,b],layout:{fit:both}}";
		String parts = "{id:g},{id:a,dst:[{w:9,h:9}]},{id:b}";
		definition(ok, parts);
		reject(ok.replace("both", "all"), parts);
		reject(ok.replace("fit:both", "type:grid"), parts);
		reject(ok.replace("fit:both", "align:between"), parts);
		reject(ok, parts + ",{id:c,fill:true}");
		reject(ok.replace("fit:both", "duration:-1"), parts);
		reject(ok.replace("fit:both", "easing:wobble"), parts);
		reject(ok, parts.replace("{id:b}", "{id:b,autoWidth:true}"));
		reject(ok + ",{id:b,children:[c]}", parts);
		reject(ok.replace("both", "width"), parts.replace("{id:g}", "{id:g,shader:blur}"));
	}

	private static void definition(String groups, String destinations) {
		new SkinUi(new Json().fromJson(JsonSkin.Skin.class,
				"{shape:[{id:a},{id:b},{id:c}],group:[" + groups + "],destination:[" + destinations + "]}"));
	}

	private static void reject(String groups, String destinations) {
		try {
			definition(groups, destinations);
		} catch (IllegalArgumentException expected) { return; }
		throw new AssertionError("Accepted " + groups + " " + destinations);
	}

	private static void rect(SkinObject o, float x, float y, float w, float h) {
		var r = o.region;
		if (Math.abs(r.x - x) + Math.abs(r.y - y) + Math.abs(r.width - w) + Math.abs(r.height - h) > .01f)
			throw new AssertionError(r + " != " + new Rectangle(x, y, w, h));
	}

	private static void near(float a, float b) { if (Math.abs(a - b) > .01f) throw new AssertionError(a + " != " + b); }

	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}

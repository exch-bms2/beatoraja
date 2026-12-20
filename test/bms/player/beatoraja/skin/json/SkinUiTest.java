package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfiguration;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import com.badlogic.gdx.utils.GdxNativesLoader;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.GLOnlyTextureData;
import static bms.player.beatoraja.skin.SkinObjectOffsetCenterTest.*;
import com.badlogic.gdx.utils.Json;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class SkinUiTest extends JSONSkinLoader {
	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		try (var gl = new MockTextureEnvironment()) {
			new SkinUiTest().verify();
			new SkinUiTest().effects();
			SkinAnchorTest.verify();
		}
		System.out.println("SkinUiTest passed");
	}

	private void verify() throws Exception {
		Path path = Path.of("skin/ui.json");
		var json = new Json();
		var lua = new SkinLuaAccessor(false);
		JsonSkin.Skin sk;
		try {
			new JsonSkinSerializer(lua, java.io.File::new).setSerializers(json,null,path);
			sk = json.fromJson(JsonSkin.Skin.class, """
					{"type":8,"group":[{"id":"panel","children":["disc"]}],
					 "color":[{"id":"gold","value":"#E9B98FCC"}],
					 "shape":[{"id":"disc","type":"arc","sweep":180,"color":"gold",
					           "borderWidth":2,"onClick":"keyconfig_assign"}],
					 "destination":[{"id":"disc","dst":[{"x":10,"y":20,"w":100,"h":100,"color":"#FFFFFF80"}]},
					                {"id":"panel","loop":100,"dst":[{"time":0,"x":0,"a":0},
					                                                 {"time":100,"x":100,"a":200,"easing":"easeInQuad"}]}]}
					""");
		} finally { lua.dispose(); }
		for (String kind : List.of("Quad","Cubic","Quart","Sine","Expo","Back","Elastic","Bounce")) {
			for (String prefix : List.of("easeIn","easeOut","easeInOut")) {
				var curve = SkinEasing.parse(prefix + kind);
				near((float)curve.applyAsDouble(0),0);
				near((float)curve.applyAsDouble(1),1);
			}
		}
		near((float)SkinEasing.parse("cubicBezier(0.25,0.25,0.75,0.75)").applyAsDouble(.3),.3f);
		var ui = new SkinUi(sk);
		var shape = sk.shape[0];
		check(shape.onClick != null && shape.onClick.getEventId() == 3101, "named event inherited from pointer");
		var pixmap = ui.raster(shape,100,100);
		try {
			check(pixmap.getPixel(50,25) == 0xE9B98FCC && pixmap.getPixel(50,75) == 0, "upper half and alpha");
			check(pixmap.getPixel(50,1) == 0xffffffff, "border");
		} finally { pixmap.dispose(); }
		var calls = new ArrayList<String>();
		shape.onClick = (s,x,y) -> calls.add("click");
		shape.onMouseEnter = (s,x,y) -> calls.add("enter");
		shape.onMouseLeave = (s,x,y) -> calls.add("leave");
		shape.onPress = (s,x,y) -> calls.add("press");
		shape.onRelease = (s,x,y) -> calls.add("release");
		shape.onDrag = (s,x,y) -> calls.add("drag");
		shape.onWheel = (s,x,y) -> calls.add("wheel"+x);
		shape.onRightClick = (s,x,y) -> calls.add("right");
		shape.onFocus = (s,x,y) -> calls.add("focus");
		shape.onBlur = (s,x,y) -> calls.add("blur");
		var skin = loadJsonSkin(new SkinHeader(),sk,SkinType.KEY_CONFIG,new SkinConfig.Property(),path);
		check(skin != null, "load");
		try {
			var main = allocate(MainController.class);
			set(main, MainController.class, "config", new Config());
			var state = new KeyConfiguration(main);
			skin.prepare(state);
			var objects = skin.getAllSkinObjects();
			check(objects.length == 2, "group and child");
			for (var o : objects) o.prepare(50,state);
			var child = objects[1];
			check(child.region.x == 35 && child.region.y == 20, "parent offset and quadratic easing");
			check(Math.abs(child.color.a - 128f/255*50/255) < .001, "multiplied opacity");
			check(!skin.pointerMoved(state,36,119,1), "outside ellipse");
			check(!skin.pointerMoved(state,85,40,1), "lower half");
			check(skin.pointerMoved(state,85,96,-1), "wheel consumed");
			skin.mousePressed(state,0,85,96);
			skin.mouseDragged(state,0,80,92);
			skin.mouseReleased(state,0,80,92);
			skin.mousePressed(state,1,85,96);
			skin.mouseReleased(state,1,85,96);
			skin.pointerMoved(state,1,1,0);
			objects[0].draw = false;
			child.prepare(60,state);
			skin.pointerMoved(state,1,1,0);
			check(!child.draw && calls.equals(List.of("enter","wheel-1","focus","press","drag","release",
					"click","press","release","right","leave","blur")), "event order " + calls);
		} finally { skin.dispose(); }
		check(PointerBinding.inPolygon(new float[]{0,0, 1,0, 0,1},.1f,.1f), "polygon inside");
		check(!PointerBinding.inPolygon(new float[]{0,0, 1,0, 0,1},.8f,.8f), "polygon outside");
		var image = new SkinImage(new TextureRegion(new Texture(new GLOnlyTextureData(8,8,0,
				GL20.GL_RGBA, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE))));
		try {
			image.setNinePatch(new int[]{1,2,3,4},1,1);
			destination(image,0,10,20,100,80,0,0);
			image.prepare(0,null);
			var batch = recordingBatch();
			image.draw(renderer(batch));
			check(batch.draws.size() == 9, "nine regions");
			var center = batch.draws.get(4);
			near(center.x(),11);
			near(center.y(),24);
			near(center.width(),96);
			near(center.height(),74);
			near(batch.draws.get(0).height(),2);
			near(batch.draws.get(8).width(),3);
			near(batch.draws.get(8).y(),20);
		} finally { image.dispose(); }
		try {
			SkinImage.validatePatch(new int[]{4,2,4,2},8,8);
			throw new AssertionError("empty patch center");
		} catch (IllegalArgumentException expected) {}
	}

	private void effects() throws Exception {
		Path file = java.nio.file.Files.createTempFile("skin-effect-", ".luaskin");
		try {
			java.nio.file.Files.writeString(file, """
				return {type=8, name="Effects", apiVersion=2, requires={"anchor","mask","composite","shader"},
				  safeArea={right=10}, shape={{id="tile", type="rect", color="#FFFFFF"}},
				  destination={{id="tile", anchor="top-right", margin={right=20,top=20}, fit=false,
				    mask="circle", shader="grayscale", strength=0.5, composite="screen",
				    onWheel="keyconfig_cursor", dst={{w=100,h=100}}}}}
				""");
			var skin = bms.player.beatoraja.skin.lua.LuaSkinLoader.sandboxed(file)
					.load(file, SkinType.KEY_CONFIG, new SkinConfig.Property());
			check(skin != null, "Lua effects load");
			try {
				var main = allocate(MainController.class);
				set(main, MainController.class, "config", new Config());
				var state = new KeyConfiguration(main);
				skin.prepare(state);
				var tile = skin.getAllSkinObjects()[0];
				tile.prepare(0, state);
				near(tile.region.x, 1150);
				near(tile.region.y, 600);
				check(!skin.pointerMoved(state,1152,602,1), "mask excludes corners");
				check(skin.pointerMoved(state,1200,650,1), "mask includes center");
			} finally { skin.dispose(); }
		} finally { java.nio.file.Files.deleteIfExists(file); }
		var json = new Json();
		var def = json.fromJson(JsonSkin.Skin.class, """
			{"shape":[{"id":"a","type":"rect"}],"destination":[{"id":"a","mask":"ellipse",
			  "shader":"blur","anchor":"center","margin":{"left":3},"dst":[{"w":48,"h":48}]}]}
			""");
		new SkinUi(def);
		var d = def.destination[0];
		d.shader = "unknown";
		reject(def);
		d.shader = "blur";
		d.strength = 1.1f;
		reject(def);
		d.strength = 1;
		d.anchor = "corner";
		reject(def);
		d.anchor = "left";
		d.mask = "alpha";
		d.maskSource = "missing";
		reject(def);
	}

	private static void reject(JsonSkin.Skin def) {
		try {
			new SkinUi(def);
			throw new AssertionError("Expected invalid effect to fail");
		} catch (IllegalArgumentException expected) {}
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}

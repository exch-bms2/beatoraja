package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.*;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.lua.*;
import com.badlogic.gdx.utils.Json;
import java.nio.file.*;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

public final class SkinSettingsTest {
	public static void main(String[] args) throws Exception {
		Path file = Files.createTempFile("skin-settings-", ".json");
		try {
			Files.writeString(file, """
				{"type":8,"property":[{"id":"layout","name":"表示","item":[
					{"id":"pad","name":"Pad","op":901},{"id":"list","name":"List","op":900}]}],
				 "number":[{"id":"rows","name":"Rows","min":2,"max":25,"def":16,"visibleWhen":{"layout":"list"}}],
				 "setting":[{"id":"accent","name":"Accent","type":"color","def":"#112233"},
					{"id":"title","type":"string","def":"Title"}],
				 "preset":[{"id":"compact","values":{"layout":"list","accent":"#AA3311CC","rows":20}}],
				 "text":[{"id":"label","ref":"$item.name"}],
				 "list":[{"id":"keys","source":"keyconfig.keys","visibleRows":20,"rowHeight":24,"template":"row","y":500}],
				 "rowTemplate":[{"id":"row","destination":[{"id":"label","action":"select","dst":[{"x":8,"y":4,"w":50,"h":18}]}]}],
				 "destination":[{"id":"keys","op":[900]}]}
				""");
			var loader = new JSONSkinLoader();
			var header = loader.loadHeader(file);
			var p = new SkinConfig.Property();
			var old = new SkinConfig.Option();
			old.name = "表示";
			old.value = 901;
			p.setOption(new SkinConfig.Option[]{old});
			header.setSkinConfigProperty(p);
			var settings = header.settings();
			check(old.name.equals("layout") && old.choice.equals("pad"),"migrate old labels");
			check(!settings.visible(p,header.getCustomNumbers()[0].visibleWhen),"hidden in pad mode");
			p.putSetting("title","日本語 123");
			settings.apply(p,settings.presets()[0]);
			check(settings.visible(p,header.getCustomNumbers()[0].visibleWhen),"visible in list mode");
			check(settings.read(p,"rows").equals("20") && settings.read(p,"title").equals("日本語 123"),"preset scope");
			var json = new Json();
			var saved = json.fromJson(SkinConfig.Property.class,json.toJson(p));
			saved.validate();
			Files.writeString(file,Files.readString(file).replace("表示","Layout").replace("900","920"));
			header = loader.loadHeader(file);
			header.setSkinConfigProperty(saved);
			check(header.getCustomOptions()[0].getSelectedOption() == 920,"renamed choice and changed option number");
			var lua = new SkinLuaAccessor(false);
			try {
				lua.exportSkinProperty(header,saved,s -> s);
				check(lua.exec("""
					local c=skin_config
					return c.choice.layout=="list" and c.option.layout==920 and c.number.rows==20
						and c.string.title=="日本語 123" and c.color.accent=="#AA3311CC"
					""").toboolean(),"Lua values");
			} finally { lua.dispose(); }
			saved.putSetting("accent","not a color");
			check(settings.read(saved,"accent").equals("#112233"),"invalid color fallback");
			var def = loader.sk;
			ListRows.expand(def,SkinType.KEY_CONFIG);
			check(def.destination.length == 20 && def.destination[19].dst[0].y == 48,"row geometry");
			check(def.destination[19].getOptionIds()[0] == 920,"list condition");
			var main = allocate(MainController.class);
			var resource = allocate(PlayerResource.class);
			set(main,MainController.class,"resource",resource);
			set(resource,PlayerResource.class,"pconfig",new PlayerConfig());
			var keys = new KeyConfiguration(main);
			check(!def.destination[19].getDrawConditions()[0].get(keys),"empty rows hidden");
			var mode = KeyConfiguration.class.getDeclaredMethod("setMode",int.class);
			mode.setAccessible(true);
			mode.invoke(keys,6);
			set(keys,KeyConfiguration.class,"cursorpos",53);
			check(def.destination[19].rowValue.get(keys).equals(keys.getKeyLabel(53)),"last binding");
			check(def.destination[0].rowValue.get(keys).equals(keys.getKeyLabel(34)),"20 visible rows");
			var bundled = LuaSkinLoader.loadSandboxedHeader(Path.of("skin/default/keyconfig/keyconfig.luaskin"));
			check(bundled.settings().presets().length == 2 && bundled.getCustomNumbers()[0].visibleWhen.get("layout").equals("list"),"Lua header");
			System.out.println("SkinSettingsTest passed");
		} finally { Files.deleteIfExists(file); }
	}

	private static void check(boolean ok,String message) {
		if (!ok) throw new AssertionError(message);
	}
}

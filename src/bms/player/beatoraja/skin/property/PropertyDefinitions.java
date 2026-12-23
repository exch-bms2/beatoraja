package bms.player.beatoraja.skin.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.lua.LuaApiExporter;
import java.util.List;
import java.util.ServiceLoader;

/**
 * スキンから使えるプロパティとイベントの定義。
 *
 * <p>定義は各画面の内容を読むため画面側にあり、スキン側はこの窓口だけを使う。
 * 実装は META-INF/services で 1 つだけ登録する。
 */
public interface PropertyDefinitions {
	PropertyDefinitions INSTALLED = load();

	BooleanProperty getBooleanProperty(int id);

	BooleanProperty getBooleanProperty(String name);

	IntegerProperty getIntegerProperty(int id);

	IntegerProperty getIntegerProperty(String name);

	IntegerProperty getImageIndexProperty(int id);

	IntegerProperty getImageIndexProperty(String name);

	FloatProperty getRateProperty(int id);

	FloatProperty getRateProperty(String name);

	FloatWriter getRateWriter(int id);

	FloatWriter getRateWriter(String name);

	FloatProperty getFloatProperty(int id);

	FloatProperty getFloatProperty(String name);

	StringProperty getStringProperty(int id);

	StringProperty getStringProperty(String name);

	StringWriter getStringWriter(int id);

	StringWriter getStringWriter(String name);

	/** 組み込みのイベント。なければ null */
	Event getRegisteredEvent(int id);

	Event getEvent(String name);

	/** 画面の内容を読み書きする main_state の関数。先のものから順に登録する */
	List<LuaApiExporter> luaApis(MainState state);

	/** 全ての ID と名前を catalog に加える */
	void describe(SkinApiCatalog catalog);

	private static PropertyDefinitions load() {
		// The loader of this class also works where the context class loader is a plugin's.
		var found = ServiceLoader.load(PropertyDefinitions.class, PropertyDefinitions.class.getClassLoader()).stream().toList();
		if (found.size() != 1)
			throw new IllegalStateException(found.size() + " skin property definitions found, expected 1 in META-INF/services/"
					+ PropertyDefinitions.class.getName());
		return found.get(0).get();
	}
}

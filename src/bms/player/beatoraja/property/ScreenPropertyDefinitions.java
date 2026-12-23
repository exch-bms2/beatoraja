package bms.player.beatoraja.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.property.lua.GameStateLuaApi;
import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import bms.player.beatoraja.skin.lua.LuaApiExporter;
import bms.player.beatoraja.skin.property.*;
import java.util.List;

/** 各画面の内容を読むプロパティとイベントを、スキンに提供する */
public final class ScreenPropertyDefinitions implements PropertyDefinitions {
	@Override
	public BooleanProperty getBooleanProperty(int id) {
		return BooleanDefinitions.getBooleanProperty(id);
	}

	@Override
	public BooleanProperty getBooleanProperty(String name) {
		return BooleanDefinitions.getBooleanProperty(name);
	}

	@Override
	public IntegerProperty getIntegerProperty(int id) {
		return IntegerDefinitions.getIntegerProperty(id);
	}

	@Override
	public IntegerProperty getIntegerProperty(String name) {
		return IntegerDefinitions.getIntegerProperty(name);
	}

	@Override
	public IntegerProperty getImageIndexProperty(int id) {
		return IntegerDefinitions.getImageIndexProperty(id);
	}

	@Override
	public IntegerProperty getImageIndexProperty(String name) {
		return IntegerDefinitions.getImageIndexProperty(name);
	}

	@Override
	public FloatProperty getRateProperty(int id) {
		return FloatDefinitions.getRateProperty(id);
	}

	@Override
	public FloatProperty getRateProperty(String name) {
		return FloatDefinitions.getRateProperty(name);
	}

	@Override
	public FloatWriter getRateWriter(int id) {
		return FloatDefinitions.getRateWriter(id);
	}

	@Override
	public FloatWriter getRateWriter(String name) {
		return FloatDefinitions.getRateWriter(name);
	}

	@Override
	public FloatProperty getFloatProperty(int id) {
		return FloatDefinitions.getFloatProperty(id);
	}

	@Override
	public FloatProperty getFloatProperty(String name) {
		return FloatDefinitions.getFloatProperty(name);
	}

	@Override
	public StringProperty getStringProperty(int id) {
		return StringDefinitions.getStringProperty(id);
	}

	@Override
	public StringProperty getStringProperty(String name) {
		return StringDefinitions.getStringProperty(name);
	}

	@Override
	public StringWriter getStringWriter(int id) {
		return StringDefinitions.getStringWriter(id);
	}

	@Override
	public StringWriter getStringWriter(String name) {
		return StringDefinitions.getStringWriter(name);
	}

	@Override
	public Event getRegisteredEvent(int id) {
		return EventDefinitions.getRegisteredEvent(id);
	}

	@Override
	public Event getEvent(String name) {
		return EventDefinitions.getEvent(name);
	}

	@Override
	public void describe(SkinApiCatalog catalog) {
		BooleanDefinitions.describe(catalog);
		IntegerDefinitions.describe(catalog);
		FloatDefinitions.describe(catalog);
		StringDefinitions.describe(catalog);
		EventDefinitions.describe(catalog);
	}

	@Override
	public List<LuaApiExporter> luaApis(MainState state) {
		return List.of(new MainStatePropertyLuaApiExporter(state), new GameStateLuaApi(state));
	}
}

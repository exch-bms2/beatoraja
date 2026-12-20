package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.json.JSONSkinLoader;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.json.NamedReference;
import bms.player.beatoraja.skin.property.*;

import com.badlogic.gdx.utils.ObjectMap;
import com.badlogic.gdx.utils.reflect.ClassReflection;
import com.badlogic.gdx.utils.reflect.Field;
import com.badlogic.gdx.utils.reflect.ReflectionException;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

import java.lang.reflect.Array;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Luaスキンローダー
 * 
 * @author excln
 */
public class LuaSkinLoader extends JSONSkinLoader {

	public LuaSkinLoader() {
		super(new SkinLuaAccessor(false));
	}

	public LuaSkinLoader(Path sandboxRoot) {
		super(new SkinLuaAccessor(false, sandboxRoot));
	}

	public static LuaSkinLoader sandboxed(Path skinPath) {
		Path skinRoot = skinPath.toAbsolutePath().normalize().getParent();
		return new LuaSkinLoader(skinRoot != null ? skinRoot : Path.of("").toAbsolutePath().normalize());
	}

	public static SkinHeader loadSandboxedHeader(Path path) {
		var loader = sandboxed(path);
		try {
			return loader.loadHeader(path);
		} finally {
			loader.lua.dispose();
		}
	}

	public LuaSkinLoader(MainState state, Config c) {
		super(state, c, new SkinLuaAccessor(false));
	}

	@Override
	public SkinHeader loadHeader(Path p) {
		SkinHeader header = null;
		try {
			lua.setDirectory(p.getParent());
			var exec = SkinLoadEvents.begin("lua-exec");
			LuaValue value = lua.execFile(p);
			SkinLoadEvents.end(exec, p.toString());
			var convert = SkinLoadEvents.begin("lua-convert");
			sk = fromLuaValue(JsonSkin.Skin.class, value);
			SkinLoadEvents.end(convert, null);
			header = loadJsonSkinHeader(sk, p);
		} catch (Throwable e) {
			java.util.logging.Logger.getGlobal().log(java.util.logging.Level.WARNING, "Luaスキン読み込み失敗 : " + p + " : " + e, e);
		}
		return header;
	}

	@Override
	public Skin loadSkin(Path p, SkinType type, SkinConfig.Property property) {
		return load(p, type, property);
	}

	@Override
	public Skin load(Path p, SkinType type, SkinConfig.Property property) {
		Skin skin = null;
		var headerPhase = SkinLoadEvents.begin("header");
		SkinHeader header = loadHeader(p);
		SkinLoadEvents.end(headerPhase, p.toString());
		if(header == null) {
			lua.dispose();
			return null;
		}
		try {
			header.setSkinConfigProperty(property);
			filemap = new ObjectMap<>();
			for(SkinHeader.CustomFile customFile : header.getCustomFiles()) {
				if(customFile.getSelectedFilename() != null) {
					filemap.put(customFile.path, customFile.getSelectedFilename());
				}
			}

			lua.exportSkinProperty(header, property, (String path) -> {
				return getPath(p.getParent().toString() + "/" + path, filemap).getPath();
			});
			var exec = SkinLoadEvents.begin("lua-exec");
			LuaValue value = lua.execFile(p);
			SkinLoadEvents.end(exec, p.toString());
			var convert = SkinLoadEvents.begin("lua-convert");
			sk = fromLuaValue(JsonSkin.Skin.class, value);
			SkinLoadEvents.end(convert, null);
			skin = loadJsonSkin(header, sk, type, property, p);
		} catch (Throwable e) {
			java.util.logging.Logger.getGlobal().log(java.util.logging.Level.WARNING, "Luaスキン読み込み失敗 : " + p + " : " + e, e);
		}
		if (skin == null) lua.dispose();
		return skin;
	}

	private Map<Class, Function<LuaValue, Object>> serializerMap = new HashMap<Class, Function<LuaValue, Object>>() {
		{
			put(JsonSkin.Values.class, lv -> {
				var values = new JsonSkin.Values();
				for (var key : lv.checktable().keys()) values.put(key.tojstring(), lv.get(key).tojstring());
				return values;
			});
			put(boolean.class, LuaValue::toboolean);
			put(Boolean.class, LuaValue::toboolean);
			put(int.class, LuaValue::toint);
			put(Integer.class, LuaValue::toint);
			put(float.class, LuaValue::tofloat);
			put(Float.class, LuaValue::tofloat);
			put(String.class, LuaValue::tojstring);
			put(JsonSkin.FontFallback.class, lv -> {
				JsonSkin.FontFallback fallback = new JsonSkin.FontFallback();
				if (lv.isstring()) {
					fallback.path = lv.tojstring();
				} else if (lv.istable()) {
					LuaValue path = lv.get("path");
					LuaValue type = lv.get("type");
					fallback.path = path.isstring() ? path.tojstring() : null;
					fallback.type = type.isnumber() ? type.toint() : 0;
				}
				return fallback;
			});
			put(BooleanProperty.class, lv ->
					serializeLuaScript(lv, lua::loadBooleanProperty, lua::loadBooleanProperty,
							BooleanPropertyFactory::getBooleanProperty, BooleanPropertyFactory::getBooleanProperty));
			put(IntegerProperty.class, lv ->
					serializeLuaScript(lv, lua::loadIntegerProperty, lua::loadIntegerProperty,
							IntegerPropertyFactory::getIntegerProperty, IntegerPropertyFactory::getIntegerProperty));
			put(FloatProperty.class, lv ->
					serializeLuaScript(lv, lua::loadFloatProperty, lua::loadFloatProperty,
							FloatPropertyFactory::getRateProperty, FloatPropertyFactory::getRateProperty));
			put(StringProperty.class, lv ->
					serializeLuaScript(lv, lua::loadStringProperty, lua::loadStringProperty,
							StringPropertyFactory::getStringProperty, StringPropertyFactory::getStringProperty));
			put(TimerProperty.class, lv ->
					serializeLuaScript(lv, lua::loadTimerProperty, lua::loadTimerProperty,
							TimerPropertyFactory::getTimerProperty, TimerPropertyFactory::getTimerProperty));
			put(FloatWriter.class, lv ->
					serializeLuaScript(lv, lua::loadFloatWriter, lua::loadFloatWriter,
							FloatPropertyFactory::getRateWriter, FloatPropertyFactory::getRateWriter));
			put(StringWriter.class, lv ->
					serializeLuaScript(lv, lua::loadStringWriter, lua::loadStringWriter,
							StringPropertyFactory::getStringWriter, StringPropertyFactory::getStringWriter));
			put(Event.class, lv ->
					serializeLuaScript(lv, lua::loadEvent, lua::loadEvent,
							EventFactory::getEvent, EventFactory::getEvent));
			put(JsonSkin.DestinationOption.class, lv -> {
				if (lv.isnumber()) {
					return new JsonSkin.DestinationOption(lv.toint());
				}
				BooleanProperty property = serializeLuaScript(lv, lua::loadBooleanProperty, lua::loadBooleanProperty,
						BooleanPropertyFactory::getBooleanProperty, BooleanPropertyFactory::getBooleanProperty);
				return new JsonSkin.DestinationOption(property);
			});
		}
	};

	private static <T> T serializeLuaScript(LuaValue lv, Function<LuaFunction, T> asFunction, Function<String, T> asScript,
			Function<Integer, T> byId, Function<String, T> byName) {
		if (lv.isfunction()) {
			return asFunction.apply(lv.checkfunction());
		} else if (lv.isnumber() && byId != null) {
			return byId.apply(lv.toint());
		} else if (lv.isstring()) {
			String name = lv.tojstring();
			T property = byName != null ? byName.apply(name) : null;
			return property != null ? property : asScript.apply(name);
		} else {
			return null;
		}
	}

	@SuppressWarnings("unchecked")
	<T> T fromLuaValue(Class<T> cls, LuaValue lv) {
		if (serializerMap.containsKey(cls)) {
			return (T) serializerMap.get(cls).apply(lv);
		} else if (cls.isArray()) {
			Class componentClass = cls.getComponentType();
			if (lv.istable()) {
				LuaTable table = (LuaTable) lv;
				LuaValue[] keys = table.keys();
				Object array = Array.newInstance(componentClass, keys.length);
				for (int i = 0; i < keys.length; i++) {
					Array.set(array, i, fromLuaValue(componentClass, table.get(keys[i])));
				}
				return (T) array;
			} else {
				return (T) Array.newInstance(componentClass, 0);
			}
		} else {
			try {
				T instance = (T) ClassReflection.newInstance(cls);
				Field[] fields = ClassReflection.getFields(cls);
				if (lv.istable()) {
					LuaTable table = (LuaTable)lv;
					for (LuaValue key : table.keys()) {
						String keyName = key.tojstring();
						boolean found = false;
						for (Field field : fields) {
							if (field.getName().equals(keyName)) {
								LuaValue raw = table.get(key);
								if (raw.type() == LuaValue.TSTRING && !raw.isnumber() && NamedReference.accepts(instance, keyName)) {
									field.set(instance, NamedReference.resolve(instance, raw.tojstring(), table.get("isRefNum").toboolean()));
								} else if (instance instanceof JsonSkin.Destination dst && "offsets".equals(keyName) && raw.istable()) {
									LuaValue[] keys = raw.checktable().keys();
									dst.offsets = new int[keys.length];
									for (int i = 0; i < keys.length; i++) {
										LuaValue item = raw.get(keys[i]);
										dst.offsets[i] = item.isnumber() ? item.toint() : NamedReference.resolve(dst, item.tojstring(), false);
									}
								} else {
									field.set(instance, fromLuaValue(field.getType(), raw));
								}
								found = true;
								break;
							}
						}
						if (!found) bms.player.beatoraja.skin.json.SkinValidator.unknownField(cls, keyName);
					}
				} else if (lv.isuserdata()) {
				}
				return instance;
			} catch (ReflectionException e) {
				return null;
			}
		}
	}
}

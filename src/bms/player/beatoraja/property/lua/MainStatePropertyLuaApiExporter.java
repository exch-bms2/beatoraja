package bms.player.beatoraja.property.lua;

import bms.player.beatoraja.skin.lua.PropertyNameCache;
import bms.player.beatoraja.skin.lua.LuaTimerValue;
import bms.player.beatoraja.skin.lua.LuaTextCache;
import bms.player.beatoraja.skin.lua.LuaNumberCache;
import bms.player.beatoraja.skin.lua.LuaApiExporter;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.audio.EffectControl;
import bms.player.beatoraja.audio.EffectSettings;
import bms.player.beatoraja.audio.EffectTarget;
import bms.player.beatoraja.audio.EffectType;
import bms.player.beatoraja.audio.EqualizerControl;
import bms.player.beatoraja.audio.EqualizerSettings;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinPropertyMapper;
import bms.player.beatoraja.skin.property.*;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntFunction;

public final class MainStatePropertyLuaApiExporter implements LuaApiExporter {

	private static final long TIMER_OFF_VALUE = Long.MIN_VALUE;
	private final MainState state;
	private final PropertyNameCache<BooleanProperty> booleanPropertiesByName = new PropertyNameCache<>();
	private final PropertyNameCache<StringProperty> stringPropertiesByName = new PropertyNameCache<>();
	private final com.badlogic.gdx.utils.IntMap<LuaNumberCache.IntegerSlot> integerSlotsById = new com.badlogic.gdx.utils.IntMap<>();
	private final PropertyNameCache<LuaNumberCache.IntegerSlot> integerSlotsByName = new PropertyNameCache<>();
	private final com.badlogic.gdx.utils.IntMap<LuaNumberCache.FloatSlot> floatSlotsById = new com.badlogic.gdx.utils.IntMap<>();
	private final PropertyNameCache<LuaNumberCache.FloatSlot> floatSlotsByName = new PropertyNameCache<>();

	public MainStatePropertyLuaApiExporter(MainState state) {
		this.state = state;
	}

	private static boolean validEffectSlot(int slot) {
		return slot >= 0 && slot < EffectSettings.SLOTS;
	}

	/** 練習画面のスキンプレビュー準備中、またはスキンプレビュー中は、設定の変更・イベントの実行をしない */
	private boolean preparingPracticePreview() {
		return state instanceof BMSPlayer player && player.isPreparingSkinPreview()
				|| bms.player.beatoraja.preview.PreviewGuard.blocks("lua main_state write");
	}

	@Override
	public void export(LuaTable table) {
		table.set("has_option", probe(BooleanPropertyFactory::getBooleanProperty, BooleanPropertyFactory::getBooleanProperty));
		table.set("has_number", probe(IntegerPropertyFactory::getIntegerProperty, IntegerPropertyFactory::getIntegerProperty));
		table.set("has_float_number", probe(FloatPropertyFactory::getFloatProperty, FloatPropertyFactory::getFloatProperty));
		table.set("has_text", probe(StringPropertyFactory::getStringProperty, StringPropertyFactory::getStringProperty));
		table.set("has_event_index", probe(IntegerPropertyFactory::getImageIndexProperty, IntegerPropertyFactory::getImageIndexProperty));
		table.set("has_event", new OneArgFunction() {
			public LuaValue call(LuaValue key) { return LuaValue.valueOf(resolveEvent(key) != null); }
		});
		table.set("has_timer", new OneArgFunction() {
			public LuaValue call(LuaValue key) {
				int id = timerId(key);
				return LuaValue.valueOf(SkinApiCatalog.hasTimer(id)
						|| (state.getSkin() != null && state.getSkin().hasCustomTimer(id)));
			}
		});
		table.set("option", new OptionFunction());
		table.set("number", new NumberFunction());
		table.set("float_number", new FloatNumberFunction());
		table.set("text", new TextFunction());
		table.set("has_offset", new OneArgFunction() {
			public LuaValue call(LuaValue key) { return LuaValue.valueOf(offsetId(key) >= 0); }
		});
		table.set("offset", new OffsetFunction());
		table.set("timer", new TimerFunction());
		table.set("timer_off_value", TIMER_OFF_VALUE);
		table.set("timer_is_on", new TimerIsOnFunction());
		table.set("timer_is_off", new TimerIsOffFunction());
		table.set("timer_elapsed", new TimerElapsedFunction(1));
		table.set("timer_elapsed_ms", new TimerElapsedFunction(1_000));
		table.set("timer_elapsed_seconds", new TimerElapsedSecondsFunction());
		table.set("time", new TimeFunction());
		table.set("set_timer", new SetTimerFunction());
		table.set("event_exec", new EventExecFunction());
		table.set("event_index", new EventIndexFunction());
		table.set("key_pressed", new KeyPressedFunction(false));
		table.set("key_just_pressed", new KeyPressedFunction(true));
		table.set("input_pressed", new OneArgFunction() {
			@Override public LuaValue call(LuaValue value) {
				BMSPlayerInputProcessor input = getInput();
				int index = inputIndex(value, BMSPlayerInputProcessor.KEYSTATE_SIZE - 1);
				return LuaBoolean.valueOf(input != null && index >= 0 && input.getKeyState(index));
			}
		});
		table.set("start_pressed", zeroArg(() -> LuaBoolean.valueOf(getInput() != null && getInput().startPressed())));
		table.set("select_pressed", zeroArg(() -> LuaBoolean.valueOf(getInput() != null && getInput().isSelectPressed())));
		table.set("mouse_pressed", new MousePressedFunction(false));
		table.set("mouse_just_pressed", new MousePressedFunction(true));
		table.set("mouse_x", zeroArg(() -> mousePosition(false)));
		table.set("mouse_y", zeroArg(() -> mousePosition(true)));
		table.set("numbers", new NumbersFunction());
		table.set("screen_width", zeroArg(() -> LuaInteger.valueOf(Gdx.graphics != null ? Gdx.graphics.getWidth() : 0)));
		table.set("screen_height", zeroArg(() -> LuaInteger.valueOf(Gdx.graphics != null ? Gdx.graphics.getHeight() : 0)));

		table.set("rate", zeroArg(() -> LuaDouble.valueOf(state.getScoreDataProperty().getNowRate())));
		table.set("exscore", zeroArg(() -> LuaDouble.valueOf(state.getScoreDataProperty().getNowEXScore())));
		table.set("rate_best", zeroArg(() -> LuaDouble.valueOf(state.getScoreDataProperty().getNowBestScoreRate())));
		table.set("exscore_best", zeroArg(() -> LuaDouble.valueOf(state.getScoreDataProperty().getBestScore())));
		table.set("clear_best", zeroArg(() -> state instanceof BMSPlayer
				? scoreValue(state.getScoreDataProperty().getBestClear()) : LuaValue.NIL));
		table.set("minbp_best", zeroArg(() -> state instanceof BMSPlayer
				? scoreValue(state.getScoreDataProperty().getBestMinBp()) : LuaValue.NIL));
		table.set("maxcombo_best", zeroArg(() -> state instanceof BMSPlayer
				? scoreValue(state.getScoreDataProperty().getBestMaxCombo()) : LuaValue.NIL));
		table.set("playcount", zeroArg(() -> state instanceof BMSPlayer
				? scoreValue(state.getScoreDataProperty().getPlayCount()) : LuaValue.NIL));
		table.set("clearcount", zeroArg(() -> state instanceof BMSPlayer
				? scoreValue(state.getScoreDataProperty().getClearCount()) : LuaValue.NIL));
		table.set("rate_rival", zeroArg(() -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
				? LuaDouble.valueOf(state.getScoreDataProperty().getRivalScoreRate()) : LuaValue.NIL));
		table.set("exscore_rival", zeroArg(() -> bms.player.beatoraja.play.TargetProperty.isTargetAvailable(state)
				? LuaDouble.valueOf(state.getScoreDataProperty().getRivalScore()) : LuaValue.NIL));
		table.set("volume_sys", zeroArg(() -> LuaDouble.valueOf(state.getConfig().getAudioConfig().getSystemvolume())));
		table.set("volume_key", zeroArg(() -> LuaDouble.valueOf(state.getConfig().getAudioConfig().getKeyvolume())));
		table.set("volume_bg", zeroArg(() -> LuaDouble.valueOf(state.getConfig().getAudioConfig().getBgvolume())));
		table.set("gauge", zeroArg(this::getGauge));
		table.set("gauge_type", zeroArg(this::getGaugeType));
		KeyPressLogLuaFunctions.export(table, state);
		KeyDensityLuaFunctions.export(table, state);

		table.set("set_volume_sys", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				state.getConfig().getAudioConfig().setSystemvolume(value.tofloat());
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_volume_key", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				state.getConfig().getAudioConfig().setKeyvolume(value.tofloat());
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_volume_bg", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				state.getConfig().getAudioConfig().setBgvolume(value.tofloat());
				return LuaBoolean.TRUE;
			}
		});
		// MASTERイコライザー。バンド番号は0始まり(LR2の EQ#0 - EQ#6 と同じ)、ゲインはdB
		table.set("equalizer_supported", zeroArg(() -> LuaBoolean.valueOf(
				state.getAudioProcessor() != null && state.getAudioProcessor().isEqualizerSupported())));
		table.set("equalizer_enabled", zeroArg(() -> LuaBoolean.valueOf(
				state.getConfig().getAudioConfig().isEqualizerEnabled())));
		table.set("equalizer_bands", zeroArg(() -> LuaInteger.valueOf(EqualizerSettings.BANDS)));
		table.set("equalizer_frequency", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue band) {
				int b = band.checkint();
				return b >= 0 && b < EqualizerSettings.BANDS ? LuaDouble.valueOf(EqualizerSettings.getBandFrequency(b)) : LuaValue.NIL;
			}
		});
		table.set("equalizer_gain", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue band) {
				return LuaDouble.valueOf(state.getConfig().getAudioConfig().getEqualizerGain(band.checkint()));
			}
		});
		table.set("set_equalizer_enabled", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				EqualizerControl.setEnabled(state.getConfig().getAudioConfig(), state.getAudioProcessor(), value.toboolean());
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_equalizer_gain", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue band, LuaValue gain) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				int b = band.checkint();
				if (b < 0 || b >= EqualizerSettings.BANDS) return LuaBoolean.FALSE;
				EqualizerControl.setGain(state.getConfig().getAudioConfig(), state.getAudioProcessor(), b, gain.tofloat());
				return LuaBoolean.TRUE;
			}
		});
		table.set("reset_equalizer", zeroArg(() -> {
			if (preparingPracticePreview()) return LuaBoolean.FALSE;
			EqualizerControl.reset(state.getConfig().getAudioConfig(), state.getAudioProcessor());
			return LuaBoolean.TRUE;
		}));
		// FX#0 - FX#2。スロット番号は0始まり。種類・対象は LR2 のボタンと同じ序数、パラメータは 0 - 100
		table.set("effect_supported", zeroArg(() -> LuaBoolean.valueOf(
				state.getAudioProcessor() != null && state.getAudioProcessor().isEffectSupported())));
		table.set("effect_slots", zeroArg(() -> LuaInteger.valueOf(EffectSettings.SLOTS)));
		table.set("effect_enabled", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue slot) {
				return LuaBoolean.valueOf(state.getConfig().getAudioConfig().isEffectEnabled(slot.checkint()));
			}
		});
		table.set("effect_type", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue slot) {
				int s = slot.checkint();
				return validEffectSlot(s) ? LuaInteger.valueOf(state.getConfig().getAudioConfig().getEffectType(s)) : LuaValue.NIL;
			}
		});
		table.set("effect_target", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue slot) {
				int s = slot.checkint();
				return validEffectSlot(s) ? LuaInteger.valueOf(state.getConfig().getAudioConfig().getEffectTarget(s)) : LuaValue.NIL;
			}
		});
		table.set("effect_param", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue slot, LuaValue param) {
				int s = slot.checkint();
				int p = param.checkint();
				return validEffectSlot(s) && p >= 0 && p < EffectSettings.PARAMS
						? LuaInteger.valueOf(state.getConfig().getAudioConfig().getEffectParam(s, p)) : LuaValue.NIL;
			}
		});
		table.set("set_effect_enabled", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue slot, LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				int s = slot.checkint();
				if (!validEffectSlot(s)) return LuaBoolean.FALSE;
				EffectControl.setEnabled(state.getConfig().getAudioConfig(), state.getAudioProcessor(), s, value.toboolean());
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_effect_type", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue slot, LuaValue type) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				int s = slot.checkint();
				int t = type.checkint();
				if (!validEffectSlot(s) || t < 0 || t >= EffectType.values().length) return LuaBoolean.FALSE;
				EffectControl.setType(state.getConfig().getAudioConfig(), state.getAudioProcessor(), s, t);
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_effect_target", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue slot, LuaValue target) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				int s = slot.checkint();
				int t = target.checkint();
				if (!validEffectSlot(s) || t < 0 || t >= EffectTarget.values().length) return LuaBoolean.FALSE;
				EffectControl.setTarget(state.getConfig().getAudioConfig(), state.getAudioProcessor(), s, t);
				return LuaBoolean.TRUE;
			}
		});
		table.set("set_effect_param", new ThreeArgFunction() {
			@Override
			public LuaValue call(LuaValue slot, LuaValue param, LuaValue value) {
				if (preparingPracticePreview()) return LuaBoolean.FALSE;
				int s = slot.checkint();
				int p = param.checkint();
				if (!validEffectSlot(s) || p < 0 || p >= EffectSettings.PARAMS) return LuaBoolean.FALSE;
				EffectControl.setParam(state.getConfig().getAudioConfig(), state.getAudioProcessor(), s, p, value.checkint());
				return LuaBoolean.TRUE;
			}
		});
		table.set("judge", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue value) {
				int judge = value.toint();
				return LuaInteger.valueOf(state.getJudgeCount(judge, true) + state.getJudgeCount(judge, false));
			}
		});
	}

	private static ZeroArgFunction zeroArg(LuaValueSupplier supplier) {
		return new ZeroArgFunction() {
			@Override
			public LuaValue call() {
				return supplier.get();
			}
		};
	}

	// 未取得を表す本体の値だけを nil に変換し、記録済みの 0 はそのまま返す。
	private static LuaValue scoreValue(int value) {
		return value != Integer.MIN_VALUE ? LuaDouble.valueOf(value) : LuaValue.NIL;
	}

	private LuaValue getGauge() {
		if (state instanceof bms.player.beatoraja.result.AbstractResult result) return LuaDouble.valueOf(result.getDisplayGaugeValue());
		if(state instanceof BMSPlayer player && player.isPlayerReady() && player.getGauge() != null) {
			return LuaDouble.valueOf(player.getGauge().getValue());
		}
		return LuaInteger.ZERO;
	}

	private LuaValue getGaugeType() {
		if (state instanceof bms.player.beatoraja.result.AbstractResult result) return LuaInteger.valueOf(result.getGaugeType());
		if(state instanceof BMSPlayer player && player.isPlayerReady() && player.getGauge() != null) {
			return LuaDouble.valueOf(player.getGauge().getType());
		}
		return LuaInteger.ZERO;
	}

	private static <T> T getProperty(LuaValue value, IntFunction<T> byId, Function<String, T> byName,
			PropertyNameCache<T> namedProperties) {
		if (value.isnumber()) {
			return byId.apply(value.toint());
		}
		if (value.isstring()) {
			return namedProperties.resolve(value, byName);
		}
		return null;
	}

	private BooleanProperty getBooleanProperty(LuaValue value) {
		return getProperty(value, BooleanPropertyFactory::getBooleanProperty,
				BooleanPropertyFactory::getBooleanProperty, booleanPropertiesByName);
	}

	private StringProperty getStringProperty(LuaValue value) {
		return getProperty(value, StringPropertyFactory::getStringProperty,
				StringPropertyFactory::getStringProperty, stringPropertiesByName);
	}

	private LuaValue getNumberValue(LuaValue value) {
		LuaNumberCache.IntegerSlot slot = integerSlot(value);
		return slot != null ? slot.valueOf(slot.property.get(state)) : LuaInteger.ZERO;
	}

	/** getProperty と同じ順(数値なら ID、文字列なら名前)で引く。見つからないプロパティは枠を作らない。 / Same order as getProperty (number = id, string = name); missing properties get no slot. */
	private LuaNumberCache.IntegerSlot integerSlot(LuaValue value) {
		if (value.isnumber()) {
			final int id = value.toint();
			LuaNumberCache.IntegerSlot slot = integerSlotsById.get(id);
			if (slot == null) {
				final IntegerProperty property = IntegerPropertyFactory.getIntegerProperty(id);
				if (property == null) {
					return null;
				}
				slot = new LuaNumberCache.IntegerSlot(property);
				integerSlotsById.put(id, slot);
			}
			return slot;
		}
		if (value.isstring()) {
			return integerSlotsByName.resolve(value, name -> {
				final IntegerProperty property = IntegerPropertyFactory.getIntegerProperty(name);
				return property != null ? new LuaNumberCache.IntegerSlot(property) : null;
			});
		}
		return null;
	}

	private LuaNumberCache.FloatSlot floatSlot(LuaValue value) {
		if (value.isnumber()) {
			final int id = value.toint();
			LuaNumberCache.FloatSlot slot = floatSlotsById.get(id);
			if (slot == null) {
				final FloatProperty property = FloatPropertyFactory.getFloatProperty(id);
				if (property == null) {
					return null;
				}
				slot = new LuaNumberCache.FloatSlot(property);
				floatSlotsById.put(id, slot);
			}
			return slot;
		}
		if (value.isstring()) {
			return floatSlotsByName.resolve(value, name -> {
				final FloatProperty property = FloatPropertyFactory.getFloatProperty(name);
				return property != null ? new LuaNumberCache.FloatSlot(property) : null;
			});
		}
		return null;
	}

	private class OptionFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			BooleanProperty property = getBooleanProperty(luaValue);
			return LuaBoolean.valueOf(property != null && property.get(state));
		}
	}

	private class NumberFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			return getNumberValue(luaValue);
		}
	}

	private class FloatNumberFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			LuaNumberCache.FloatSlot slot = floatSlot(luaValue);
			return slot != null ? slot.valueOf(slot.property.get(state)) : LuaDouble.valueOf(0f);
		}
	}

	private class TextFunction extends OneArgFunction {
		private final LuaTextCache textCache = new LuaTextCache();

		@Override
		public LuaValue call(LuaValue luaValue) {
			StringProperty property = getStringProperty(luaValue);
			String text = property != null ? property.get(state) : null;
			return textCache.encode(property, text);
		}
	}

	private static int offsetId(LuaValue key) {
		if (key.isnumber()) {
			int id = key.toint();
			return key.todouble() == id && id >= 0 && id <= bms.player.beatoraja.skin.SkinProperty.OFFSET_MAX ? id : -1;
		}
		Integer id = SkinApiCatalog.id(SkinApiCatalog.Kind.OFFSET, key.tojstring());
		return id == null ? -1 : id;
	}

	private class OffsetFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue value) {
			int id = offsetId(value);
			if (id < 0) return LuaValue.NIL;
			SkinObject.SkinOffset offset = state.getOffsetValue(id);
			LuaTable offsetTable = new LuaTable(0, 6);
			offsetTable.set("x", offset.x);
			offsetTable.set("y", offset.y);
			offsetTable.set("w", offset.w);
			offsetTable.set("h", offset.h);
			offsetTable.set("r", offset.r);
			offsetTable.set("a", offset.a);
			return offsetTable;
		}
	}

	private static int timerId(LuaValue key) {
		if (key.isnumber()) return key.todouble() == key.toint() ? key.toint() : -1;
		Integer id = SkinApiCatalog.id(SkinApiCatalog.Kind.TIMER, key.tojstring());
		return id != null ? id : -1;
	}

	private class TimerFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue value) {
			return LuaTimerValue.valueOf(state.timer.getMicroTimer(timerId(value)));
		}
	}

	private class TimerIsOnFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue value) {
			return LuaBoolean.valueOf(state.timer.isTimerOn(timerId(value)));
		}
	}

	private class TimerIsOffFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue value) {
			return LuaBoolean.valueOf(!state.timer.isTimerOn(timerId(value)));
		}
	}

	private class TimerElapsedFunction extends OneArgFunction {
		private final long divisor;

		private TimerElapsedFunction(long divisor) {
			this.divisor = divisor;
		}

		@Override
		public LuaValue call(LuaValue value) {
			long timer = state.timer.getMicroTimer(timerId(value));
			return LuaNumber.valueOf(timer == TIMER_OFF_VALUE ? -1 : (state.timer.getNowMicroTime() - timer) / divisor);
		}
	}

	private class TimerElapsedSecondsFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue value) {
			long timer = state.timer.getMicroTimer(timerId(value));
			return timer == TIMER_OFF_VALUE ? LuaInteger.valueOf(-1)
					: LuaDouble.valueOf((state.timer.getNowMicroTime() - timer) / 1_000_000.0);
		}
	}

	private class TimeFunction extends ZeroArgFunction {
		@Override
		public LuaValue call() {
			return LuaNumber.valueOf(state.timer.getNowMicroTime());
		}
	}

	private class SetTimerFunction extends TwoArgFunction {
		@Override
		public LuaValue call(LuaValue timerId, LuaValue timerValue) {
			if (preparingPracticePreview()) return LuaBoolean.FALSE;
			int id = timerId.toint();
			if(!SkinPropertyMapper.isTimerWritableBySkin(id)) {
				throw new IllegalArgumentException("指定されたタイマーはスキンから変更できません");
			}
			state.timer.setMicroTimer(id, timerValue.tolong());
			return LuaBoolean.TRUE;
		}
	}

	private static OneArgFunction probe(IntFunction<?> byId, Function<String, ?> byName) {
		return new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue key) {
				if (key.isnumber()) {
					return LuaValue.valueOf(key.todouble() == key.toint() && byId.apply(key.toint()) != null);
				}
				return LuaValue.valueOf(key.type() == LuaValue.TSTRING && byName.apply(key.tojstring()) != null);
			}
		};
	}

	private Event resolveEvent(LuaValue key) {
		Event event;
		if (key.isnumber()) {
			int id = key.toint();
			if (key.todouble() != id) return null;
			if (SkinPropertyMapper.isCustomEventId(id)) {
				if (state.getSkin() == null || !state.getSkin().hasCustomEvent(id)) return null;
				event = EventFactory.getEvent(id);
			} else {
				event = EventFactory.getRegisteredEvent(id);
			}
		} else if (key.type() == LuaValue.TSTRING) {
			event = EventFactory.getEvent(key.tojstring());
		} else {
			return null;
		}
		return event != null && SkinPropertyMapper.isEventRunnableBySkin(event.getEventId()) ? event : null;
	}

	private class EventExecFunction extends VarArgFunction {
		@Override
		public Varargs invoke(Varargs args) {
			if (preparingPracticePreview()) return LuaValue.FALSE;
			Event event = resolveEvent(args.arg1());
			if (event == null) return LuaValue.FALSE;
			event.exec(state, args.arg(2).toint(), args.arg(3).toint());
			return LuaValue.TRUE;
		}
	}

	private class EventIndexFunction extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			IntegerProperty prop = luaValue.isnumber() ? IntegerPropertyFactory.getImageIndexProperty(luaValue.toint())
					: IntegerPropertyFactory.getImageIndexProperty(luaValue.tojstring());
			return LuaNumber.valueOf(prop != null ? prop.get(state) : 0);
		}
	}

	private class NumbersFunction extends VarArgFunction {
		@Override
		public Varargs invoke(Varargs arguments) {
			LuaValue[] values = new LuaValue[arguments.narg()];
			for (int index = 0; index < values.length; index++) {
				values[index] = getNumberValue(arguments.arg(index + 1));
			}
			return LuaValue.varargsOf(values);
		}
	}

	private BMSPlayerInputProcessor getInput() {
		return state != null ? state.getInputProcessor() : null;
	}

	private static int inputIndex(LuaValue value, int maximum) {
		if (!value.isnumber()) return -1;
		double number = value.todouble();
		return number >= 0 && number <= maximum && number == (int) number ? (int) number : -1;
	}

	private LuaValue mousePosition(boolean vertical) {
		if (Gdx.input == null || Gdx.graphics == null) return LuaInteger.ZERO;
		int screenSize = vertical ? Gdx.graphics.getHeight() : Gdx.graphics.getWidth();
		if (screenSize <= 0) return LuaInteger.ZERO;
		double position = vertical ? screenSize - Gdx.input.getY() : Gdx.input.getX();
		Skin skin = state != null ? state.getSkin() : null;
		if (skin != null) {
			double scale = vertical ? skin.getScaleY() : skin.getScaleX();
			if (scale > 0) position *= (vertical ? skin.getHeight() : skin.getWidth()) / scale / screenSize;
		}
		return LuaDouble.valueOf(position);
	}

	private class MousePressedFunction extends OneArgFunction {
		private final boolean justPressed;

		MousePressedFunction(boolean justPressed) {
			this.justPressed = justPressed;
		}

		@Override public LuaValue call(LuaValue value) {
			int button = inputIndex(value, Input.Buttons.FORWARD);
			if (button < 0) return LuaBoolean.FALSE;
			BMSPlayerInputProcessor input = getInput();
			if (input != null && input.isOverlayInput()) return LuaBoolean.FALSE;
			return LuaBoolean.valueOf(justPressed ? input != null && input.isSkinMouseJustPressed(button)
					: Gdx.input != null && Gdx.input.isButtonPressed(button));
		}
	}

	private class KeyPressedFunction extends OneArgFunction {
		private static final Map<String, Integer> KEY_CODES = createKeyCodes();
		private final boolean justPressed;

		KeyPressedFunction(boolean justPressed) {
			this.justPressed = justPressed;
		}

		private static Map<String, Integer> createKeyCodes() {
			Map<String, Integer> codes = new HashMap<>();
			for (int code = 0; code <= 255; code++) {
				String name = Input.Keys.toString(code);
				if (name != null) codes.put(name.toUpperCase(Locale.ROOT), code);
			}
			for (var field : Input.Keys.class.getFields()) {
				if (field.getType() == int.class) {
					try {
						codes.put(field.getName(), field.getInt(null));
					} catch (IllegalAccessException e) {
						throw new ExceptionInInitializerError(e);
					}
				}
			}
			return codes;
		}
		@Override
		public LuaValue call(LuaValue value) {
			BMSPlayerInputProcessor input = getInput();
			if(Gdx.input == null || (input != null && input.isOverlayInput())) {
				return LuaBoolean.FALSE;
			}
			int keycode = value.isnumber() ? inputIndex(value, 255)
					: KEY_CODES.getOrDefault(value.tojstring().toUpperCase(Locale.ROOT), -1);
			return LuaBoolean.valueOf(keycode >= 0 && keycode <= 255
					&& (justPressed ? Gdx.input.isKeyJustPressed(keycode) : Gdx.input.isKeyPressed(keycode)));
		}
	}

	@FunctionalInterface
	private interface LuaValueSupplier {
		LuaValue get();
	}
}

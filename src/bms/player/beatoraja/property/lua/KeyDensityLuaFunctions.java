package bms.player.beatoraja.property.lua;

import bms.player.beatoraja.skin.lua.TimerUtility;
import bms.player.beatoraja.skin.lua.ProbeableInteger;
import bms.player.beatoraja.skin.lua.ProbeableFloat;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Density;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Kind;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Renda;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Source;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry.Trend;
import org.luaj.vm2.LuaBoolean;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.OneArgFunction;
import org.luaj.vm2.lib.TwoArgFunction;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.ZeroArgFunction;

/**
 * 打鍵密度・密度の推移・連打分布を読む main_state の関数。計算はスキンの読み込み時に本体へ登録し、
 * 描画スレッドが毎フレーム進める。読み出しは Java の関数で、描画中に Lua を通らない。
 *
 * <pre>
 * -- 計算の登録(読み込み時) / registering computations (while loading)
 * local d = main_state.key_log_density{ kind = "instant"|"smooth"|"corrected", side = 0, offset = nil, tau_ms = 1000, delay_ms = 2000 }
 * local t = main_state.key_log_trend{ density = d, samples = 580, interval_ms = 16.666 }
 * local r = main_state.key_log_renda{ side = 0, offset = nil, min = 1, max = 10, fineness = 5 }
 * -- 値(ソース) / values (sources)
 * d                                          -- 現在の密度 / current density
 * main_state.key_log_density_peak(d)         -- プレイ中の最大 / largest so far
 * main_state.key_log_density_after_press(d, back [, default])  -- 押した直後の値(back 0: 最新, 1: その前) / value right after a press
 * main_state.key_log_trend_sample(t, i)      -- i 番目の記録(1が最も古い) / sample i (1 is the oldest)
 * main_state.key_log_trend_avg(t), main_state.key_log_trend_max(t)
 * main_state.key_log_renda_bin(r, i), main_state.key_log_renda_peak(r)  -- i 番目の区分の数、最大の数(最小1)
 * main_state.key_log_renda_rate(r, i)        -- i 番目の区分の数 / 最大の数 / bin i divided by the largest bin
 * -- 読み出し(スキンの値として渡す) / readers (given to the skin as values)
 * main_state.key_log_float(src [, scale [, bias [, min]]])   -- max(min, (値 + bias) * scale) (小数) / float
 * main_state.key_log_int(src [, "int"|"frac" [, digits]])     -- 整数部、または小数部の digits 桁 (整数) / integer part or digits of the fraction
 * main_state.key_log_value_timer(src, ms_per_unit [, bias])   -- 現在時刻 - (値 + bias) * ms_per_unit のタイマー / a timer at now minus the value in ms
 * main_state.key_log_trend_max_updated(t)                     -- 最新の記録が最大を更新したか (真偽) / whether the latest sample set a new maximum
 * main_state.key_log_trend_size(t), main_state.key_log_renda_size(r)  -- 記録数、区分数 / sample and bin counts
 * </pre>
 * offset を省くと、同じ側の全レーンの合計(連打分布はまとめた分布)になる。
 * Leaving out offset sums all lanes on the side (for the distribution, one combined distribution).
 */
final class KeyDensityLuaFunctions {

	private KeyDensityLuaFunctions() {
	}

	static void export(LuaTable table, MainState state) {
		table.set("key_log_density", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue options) {
				final LuaTable t = options.checktable();
				final Kind kind = switch (t.get("kind").optjstring("instant")) {
					case "instant" -> Kind.INSTANT;
					case "smooth" -> Kind.SMOOTH;
					case "corrected" -> Kind.CORRECTED;
					default -> throw new LuaError("key_log_density: kind must be \"instant\", \"smooth\" or \"corrected\"");
				};
				final Density d = registry(state).density(kind, t.get("side").optint(0), t.get("offset").optint(-1),
						micros(t.get("tau_ms"), 1000), micros(t.get("delay_ms"), 2000));
				return LuaValue.userdataOf(d);
			}
		});
		table.set("key_log_density_peak", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue density) {
				final Density d = density(density);
				return source(d::getPeak);
			}
		});
		table.set("key_log_density_after_press", new VarArgFunction() {
			@Override
			public Varargs invoke(Varargs args) {
				final Density d = density(args.arg(1));
				final int back = args.checkint(2);
				final double fallback = args.optdouble(3, 0);
				return source(() -> {
					final double v = d.getAfterPress(back);
					return Double.isNaN(v) ? fallback : v;
				});
			}
		});
		table.set("key_log_trend", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue options) {
				final LuaTable t = options.checktable();
				final Trend trend = registry(state).trend(density(t.get("density")), t.get("samples").optint(580),
						micros(t.get("interval_ms"), 16.666));
				return LuaValue.userdataOf(trend);
			}
		});
		table.set("key_log_trend_sample", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue trend, LuaValue index) {
				final Trend t = trend(trend);
				final int i = index.checkint();
				return source(() -> t.getSample(i));
			}
		});
		table.set("key_log_trend_avg", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue trend) {
				final Trend t = trend(trend);
				return source(t::getAverage);
			}
		});
		table.set("key_log_trend_max", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue trend) {
				final Trend t = trend(trend);
				return source(t::getMax);
			}
		});
		table.set("key_log_trend_max_updated", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue trend) {
				final Trend t = trend(trend);
				return new ZeroArgFunction() {
					@Override
					public LuaValue call() {
						return LuaBoolean.valueOf(t.isMaxUpdated());
					}
				};
			}
		});
		table.set("key_log_trend_size", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue trend) {
				return LuaValue.valueOf(trend(trend).size());
			}
		});
		table.set("key_log_renda", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue options) {
				final LuaTable t = options.checktable();
				final Renda r = registry(state).renda(t.get("side").optint(0), t.get("offset").optint(-1),
						t.get("min").optint(1), t.get("max").optint(10), t.get("fineness").optint(5));
				return LuaValue.userdataOf(r);
			}
		});
		table.set("key_log_renda_bin", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue renda, LuaValue index) {
				final Renda r = renda(renda);
				final int i = index.checkint();
				return source(() -> r.getBin(i));
			}
		});
		table.set("key_log_renda_rate", new TwoArgFunction() {
			@Override
			public LuaValue call(LuaValue renda, LuaValue index) {
				final Renda r = renda(renda);
				final int i = index.checkint();
				return source(() -> (double) r.getBin(i) / r.getPeak());
			}
		});
		table.set("key_log_renda_peak", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue renda) {
				final Renda r = renda(renda);
				return source(r::getPeak);
			}
		});
		table.set("key_log_renda_size", new OneArgFunction() {
			@Override
			public LuaValue call(LuaValue renda) {
				return LuaValue.valueOf(renda(renda).size());
			}
		});
		table.set("key_log_float", new VarArgFunction() {
			@Override
			public Varargs invoke(Varargs args) {
				final Source src = sourceOf(args.arg(1));
				final double scale = args.optdouble(2, 1);
				final double bias = args.optdouble(3, 0);
				final double floor = args.optdouble(4, Double.NEGATIVE_INFINITY);
				return new ProbeableFloat() {
					@Override
					protected float value() {
						return (float) Math.max(floor, (src.get() + bias) * scale);
					}
				};
			}
		});
		table.set("key_log_int", new VarArgFunction() {
			@Override
			public Varargs invoke(Varargs args) {
				final Source src = sourceOf(args.arg(1));
				final String part = args.optjstring(2, "int");
				final double unit = Math.pow(10, args.optint(3, 2));
				final boolean fraction;
				if (part.equals("int")) {
					fraction = false;
				} else if (part.equals("frac")) {
					fraction = true;
				} else {
					throw new LuaError("key_log_int: part must be \"int\" or \"frac\": " + part);
				}
				return new ProbeableInteger() {
					@Override
					protected int value() {
						final double v = src.get();
						final double whole = Math.floor(v);
						return (int) (fraction ? Math.floor((v - whole) * unit) : whole);
					}
				};
			}
		});
		table.set("key_log_value_timer", new VarArgFunction() {
			@Override
			public Varargs invoke(Varargs args) {
				final Source src = sourceOf(args.arg(1));
				final double microPerUnit = args.checkdouble(2) * 1000;
				final double bias = args.optdouble(3, 0);
				return new TimerUtility.ProbeableTimer() {
					@Override
					protected long micro() {
						return state.timer.getNowMicroTime() - (long) ((src.get() + bias) * microPerUnit);
					}

					@Override
					protected boolean isDefinitelyOff() {
						return false;
					}

					@Override
					protected boolean isRepeatable() {
						return true;
					}
				};
			}
		});
	}

	/**
	 * 計算の登録先。プレイ画面以外では、進まない(値が0のままの)登録先を返す。
	 * Where computations register; outside play, a registry that never advances, so values stay 0.
	 */
	private static KeyDensityRegistry registry(MainState state) {
		if (state instanceof BMSPlayer player && player.getKeyDensity() != null) {
			return player.getKeyDensity();
		}
		return new KeyDensityRegistry();
	}

	private static long micros(LuaValue ms, double fallback) {
		return (long) (ms.optdouble(fallback) * 1000);
	}

	private static LuaValue source(Source src) {
		return LuaValue.userdataOf(src);
	}

	private static Source sourceOf(LuaValue value) {
		final Object o = value.isuserdata() ? value.touserdata() : null;
		if (o instanceof Source s) {
			return s;
		}
		throw new LuaError("key_log: expected a density, trend or distribution value");
	}

	private static Density density(LuaValue value) {
		if (value.isuserdata() && value.touserdata() instanceof Density d) {
			return d;
		}
		throw new LuaError("key_log: expected a density from key_log_density");
	}

	private static Trend trend(LuaValue value) {
		if (value.isuserdata() && value.touserdata() instanceof Trend t) {
			return t;
		}
		throw new LuaError("key_log: expected a trend from key_log_trend");
	}

	private static Renda renda(LuaValue value) {
		if (value.isuserdata() && value.touserdata() instanceof Renda r) {
			return r;
		}
		throw new LuaError("key_log: expected a distribution from key_log_renda");
	}
}

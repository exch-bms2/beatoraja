package bms.player.beatoraja.skin.lua;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import bms.player.beatoraja.MainState;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.*;

/**
 * Lua用のタイマー関連の便利関数集
 */
public class TimerUtility {

	/**
	 * Observed functions that are the same code over the same upvalues, and store-free,
	 * share one result per frame (skins create them in loops, e.g. ModernChic sidemenu.lua).
	 * Opt-in only: indirect side effects and same-frame changes cannot be ruled out.
	 * Enable with {@code -Dbeatoraja.skin.shareObservedValues=true} after checking the skin.
	 */
	static final boolean SHARE_OBSERVED_VALUES =
			Boolean.getBoolean("beatoraja.skin.shareObservedValues");

	private final MainState state;
	private final Map<ObservedKey, ObservedValue> observedValues = new HashMap<>();

	public TimerUtility(MainState state) {
		this.state = state;
	}

	/** The same prototype over the same upvalue cells: equal results while nothing is stored. */
	private static final class ObservedKey {
		private final Prototype prototype;
		private final UpValue[] upvalues;

		ObservedKey(LuaClosure f) {
			prototype = f.p;
			upvalues = f.upValues.clone();
		}

		@Override public boolean equals(Object o) {
			if (!(o instanceof ObservedKey k) || k.prototype != prototype || k.upvalues.length != upvalues.length) return false;
			for (int i = 0; i < upvalues.length; i++) if (k.upvalues[i] != upvalues[i]) return false;
			return true;
		}

		@Override public int hashCode() {
			int h = System.identityHashCode(prototype);
			for (UpValue u : upvalues) h = h * 31 + System.identityHashCode(u);
			return h;
		}
	}

	/** One observed function's result, computed at most once per frame (timer now-time). */
	private final class ObservedValue {
		private final LuaFunction f;
		private long frame = Long.MIN_VALUE;
		private boolean value;

		ObservedValue(LuaFunction f) {
			this.f = f;
		}

		boolean get() {
			final long now = state.timer.getNowMicroTime();
			if (frame != now) {
				value = f.call().toboolean();  // not cached if it throws
				frame = now;
			}
			return value;
		}
	}

	private ObservedValue sharedObservedValue(LuaFunction f, boolean storeFree) {
		if (!SHARE_OBSERVED_VALUES || !storeFree || !(f instanceof LuaClosure closure)
				|| Arrays.asList(closure.upValues).contains(null)) return null;
		return observedValues.computeIfAbsent(new ObservedKey(closure), k -> new ObservedValue(f));
	}

	public void export(LuaTable table) {
		table.set("now_timer", new now_timer());
		table.set("is_timer_on", new is_timer_on());
		table.set("is_timer_off", new is_timer_off());
		table.set("timer_function", this.new timer_function());
		table.set("timer_observe_boolean", this.new timer_observe_boolean());
		table.set("new_passive_timer", this.new new_passive_timer());
	}

	/** A timer function implemented in Java, readable without Lua number boxing. */
	public abstract static class ProbeableTimer extends ZeroArgFunction {
		/** The timer value in microseconds, or {@code Long.MIN_VALUE} if off: what call() returns. */
		protected abstract long micro();

		/** True only if this timer is off now and calling it would change nothing. */
		protected abstract boolean isDefinitelyOff();

		/** True if a second micro() right after the first returns the same value and changes nothing. */
		protected abstract boolean isRepeatable();

		@Override
		public final LuaValue call() {
			return LuaTimerValue.valueOf(micro());
		}
	}

	/**
	 * タイマーの経過時間を取得する
	 * arg luaValue: タイマーの値 (タイマーIDではない)
	 * return: ONになってからの経過時間 (micro sec) | 0 (OFFのとき)
	 */
	private class now_timer extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			long time = luaValue.tolong();
			return LuaNumber.valueOf(time != Long.MIN_VALUE ? state.timer.getNowMicroTime() - time : 0);
		}
	}

	/**
	 * タイマーの値がONかどうか
	 * arg luaValue: タイマーの値 (タイマーIDではない)
	 */
	private static class is_timer_on extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			return LuaBoolean.valueOf(luaValue.tolong() != Long.MIN_VALUE);
		}
	}

	/**
	 * タイマーの値がOFFかどうか
	 * arg luaValue: タイマーの値 (タイマーIDではない)
	 */
	private static class is_timer_off extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue luaValue) {
			return LuaBoolean.valueOf(luaValue.tolong() == Long.MIN_VALUE);
		}
	}

	/**
	 * ID指定のタイマーを観測するタイマー関数を作成する
	 * arg timerId: TIMER_* or custom timer ID
	 * return: function (() -> number)
	 * equivalent to:
	 *   function()
	 *     return main_state.timer(timerId)
	 *   end
	 */
	private class timer_function extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue timerId) {
			final int id = timerId.toint();
			return new ProbeableTimer() {
				@Override
				protected long micro() {
					return state.timer.getMicroTimer(id);
				}

				@Override
				public boolean isDefinitelyOff() {
					return !state.timer.isTimerOn(id);
				}

				@Override
				protected boolean isRepeatable() {
					return true;
				}
			};
		}
	}

	/**
	 * 与えられた関数の実行結果がtrueになった瞬間にON、falseになった瞬間にOFFになるタイマー関数を作成する
	 * arg func: 観測対象の関数 (() -> boolean)
	 * return: タイマー関数 (() -> number)
	 */
	private class timer_observe_boolean extends OneArgFunction {
		@Override
		public LuaValue call(LuaValue func) {
			LuaFunction f = func.checkfunction();
			State observerState = new State();
			observerState.timerValue = Long.MIN_VALUE;
			final boolean probeSafe = LuaSideEffects.isStoreFree(f);
			final ObservedValue shared = sharedObservedValue(f, probeSafe);
			return new ProbeableTimer() {
				private boolean observe() {
					return shared != null ? shared.get() : f.call().toboolean();
				}

				@Override
				protected long micro() {
					boolean on = observe();
					if (on && observerState.timerValue == Long.MIN_VALUE) {
						observerState.timerValue = state.timer.getNowMicroTime();
					} else if (!on && observerState.timerValue != Long.MIN_VALUE) {
						observerState.timerValue = Long.MIN_VALUE;
					}
					return observerState.timerValue;
				}

				@Override
				public boolean isDefinitelyOff() {
					// Off now and the observed value false: call() would leave the state as it is.
					return probeSafe && observerState.timerValue == Long.MIN_VALUE && !observe();
				}

				@Override
				protected boolean isRepeatable() {
					// The first call already moved the state to match f(); a pure f gives the same answer.
					return shared != null;
				}
			};
		}
		private class State {
			long timerValue;
		}
	}

	/**
	 * 受動的なタイマーを生成し、タイマー関数およびタイマーをON/OFFにするイベント関数を返す
	 * return: {
	 *     timer: タイマー関数 (() -> number)
	 *     turn_on: ONにする(既にONの場合はリセットしない)関数
	 *     turn_on_reset: ONにする(既にONの場合も時刻をリセットする)関数
	 *     turn_off: OFFにする関数
	 * }
	 * NOTE: 受動的なカスタムタイマーでも同様のことが可能
	 */
	private class new_passive_timer extends ZeroArgFunction {
		@Override
		public LuaValue call() {
			State s = new State();
			s.timerValue = Long.MIN_VALUE;
			LuaTable table = new LuaTable();
			table.set("timer", new ProbeableTimer() {
				@Override
				protected long micro() {
					return s.timerValue;
				}

				@Override
				public boolean isDefinitelyOff() {
					return s.timerValue == Long.MIN_VALUE;
				}

				@Override
				protected boolean isRepeatable() {
					return true;
				}
			});
			table.set("turn_on", new ZeroArgFunction() {
				@Override
				public LuaValue call() {
					if (s.timerValue == Long.MIN_VALUE) {
						s.timerValue = state.timer.getNowMicroTime();
					}
					return TRUE;
				}
			});
			table.set("turn_on_reset", new ZeroArgFunction() {
				@Override
				public LuaValue call() {
					s.timerValue = state.timer.getNowMicroTime();
					return TRUE;
				}
			});
			table.set("turn_off", new ZeroArgFunction() {
				@Override
				public LuaValue call() {
					s.timerValue = Long.MIN_VALUE;
					return TRUE;
				}
			});
			return table;
		}
		private class State {
			long timerValue;
		}
	}
}

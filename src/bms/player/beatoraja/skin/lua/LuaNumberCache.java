package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.skin.property.FloatProperty;
import bms.player.beatoraja.skin.property.IntegerProperty;
import org.luaj.vm2.LuaDouble;
import org.luaj.vm2.LuaInteger;
import org.luaj.vm2.LuaValue;

/**
 * main_state.number / float_number の結果を、プロパティごとに「前回の値とその Lua 値」として持つ。
 * 値が変わっていなければ前回の Lua 値を返し、毎回の LuaInteger / LuaDouble 生成をなくす。プロパティ自体は毎回評価する。
 * Lua の数値は値で比較されるので、同じオブジェクトを返しても観測できる違いはない。
 *
 * Keeps, per property, the last main_state.number / float_number value and its Lua value. An unchanged value
 * returns the previous Lua value instead of allocating a LuaInteger / LuaDouble; the property is still evaluated
 * on every call. Lua numbers compare by value, so returning the same object is not observable.
 */
public final class LuaNumberCache {

	private LuaNumberCache() {
	}

	public static final class IntegerSlot {
		public final IntegerProperty property;
		private int last;
		private LuaValue value;

		public IntegerSlot(IntegerProperty property) {
			this.property = property;
		}

		public LuaValue valueOf(int v) {
			final LuaValue cached = value;
			if (cached != null && last == v) {
				return cached;
			}
			last = v;
			return value = LuaInteger.valueOf(v);
		}
	}

	public static final class FloatSlot {
		public final FloatProperty property;
		private int lastBits;
		private LuaValue value;

		public FloatSlot(FloatProperty property) {
			this.property = property;
		}

		public LuaValue valueOf(float v) {
			// ビット列で比べる: -0.0 と 0.0 を区別し、NaN も再利用できる。 / Compare bits: keeps -0.0 apart from 0.0 and reuses NaN.
			final int bits = Float.floatToRawIntBits(v);
			final LuaValue cached = value;
			if (cached != null && lastBits == bits) {
				return cached;
			}
			lastBits = bits;
			return value = LuaDouble.valueOf(v);
		}
	}
}

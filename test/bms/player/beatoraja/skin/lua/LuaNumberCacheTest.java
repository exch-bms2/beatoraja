package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import java.util.concurrent.atomic.AtomicInteger;

import bms.player.beatoraja.skin.property.FloatProperty;
import bms.player.beatoraja.skin.property.IntegerProperty;
import org.luaj.vm2.LuaDouble;
import org.luaj.vm2.LuaInteger;
import org.luaj.vm2.LuaString;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;

/** Numeric results are reused while unchanged, but every property is still evaluated and results keep their Lua type. */
public final class LuaNumberCacheTest {

	private LuaNumberCacheTest() {
	}

	public static void main(String[] args) {
		// luaj は LuaInteger より先に LuaValue を初期化しないと内部の小整数表が null になる(ゲームでは常に LuaValue が先)。
		// luaj needs LuaValue initialized before LuaInteger, or its small-integer table stays null (the game always does this first).
		check(LuaValue.NIL.isnil(), "luaj initialized");
		integers();
		floats();
		api();
		System.out.println("LuaNumberCacheTest passed");
	}

	private static void integers() {
		AtomicInteger calls = new AtomicInteger();
		int[] current = { 123456 };
		IntegerProperty property = state -> { calls.incrementAndGet(); return current[0]; };
		var slot = new LuaNumberCache.IntegerSlot(property);
		LuaValue first = slot.valueOf(property.get(null));
		check(first.isint() && first.toint() == 123456, "integer value");
		check(slot.valueOf(property.get(null)) == first, "unchanged value reuses the Lua number");
		check(calls.get() == 2, "property is evaluated every call");
		current[0] = 123457;
		LuaValue changed = slot.valueOf(property.get(null));
		check(changed != first && changed.toint() == 123457 && first.toint() == 123456, "change makes a new value");
		check(slot.valueOf(Integer.MIN_VALUE).toint() == Integer.MIN_VALUE, "extreme value");
		check(slot.valueOf(0) == LuaInteger.valueOf(0), "small ints stay the shared luaj instances");
	}

	private static void floats() {
		FloatProperty property = state -> 0.5f;
		var slot = new LuaNumberCache.FloatSlot(property);
		LuaValue half = slot.valueOf(0.5f);
		check(half.todouble() == 0.5 && slot.valueOf(0.5f) == half, "float reuse");
		LuaValue integral = slot.valueOf(2f);
		check(integral.isint() == LuaDouble.valueOf(2f).isint() && integral.toint() == 2, "integral floats keep luaj's type");
		// luaj は -0.0 も 0.0 も共有の整数 0 にする。結果が luaj 自身の変換と一致することを確かめる。
		// luaj turns both -0.0 and 0.0 into the shared integer 0; results must match luaj's own conversion.
		check(slot.valueOf(-0f).raweq(LuaDouble.valueOf(-0f)) && slot.valueOf(0f).raweq(LuaDouble.valueOf(0f)),
				"zero signs match luaj's conversion");
		LuaValue nan = slot.valueOf(Float.NaN);
		check(Double.isNaN(nan.todouble()) && slot.valueOf(Float.NaN) == nan, "NaN is reused");
		check(slot.valueOf(1.25f).todouble() == 1.25, "changes after NaN");
	}

	private static void api() {
		LuaTable api = new LuaTable();
		new MainStatePropertyLuaApiExporter(null).export(api);
		LuaValue number = api.get("number");
		LuaValue floatNumber = api.get("float_number");
		check(number.call(LuaString.valueOf("no-such-property")).toint() == 0, "unknown number name is 0");
		check(number.call(LuaValue.valueOf(-1)).toint() == 0, "invalid number id is 0");
		check(number.call(LuaValue.TRUE).toint() == 0, "non-number, non-string argument is 0");
		check(floatNumber.call(LuaString.valueOf("no-such-property")).todouble() == 0, "unknown float name is 0");
		check(floatNumber.call(LuaValue.valueOf(-1)).todouble() == 0, "invalid float id is 0");
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

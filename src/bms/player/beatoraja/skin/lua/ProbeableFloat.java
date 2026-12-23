package bms.player.beatoraja.skin.lua;

import org.luaj.vm2.LuaDouble;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.ZeroArgFunction;

/**
 * Java で実装した小数関数。スキンの小数プロパティとして渡されると、Lua の数値に包まずに直接読まれる。
 *
 * A float function implemented in Java. Given to a skin as a float property, it is read directly,
 * without boxing the value into a Lua number.
 */
public abstract class ProbeableFloat extends ZeroArgFunction {
	/** 現在の値。call() が返すものと同じ / The current value: what call() returns */
	protected abstract float value();

	@Override
	public final LuaValue call() {
		return LuaDouble.valueOf(value());
	}
}

package bms.player.beatoraja.skin.lua;

import org.luaj.vm2.LuaInteger;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.ZeroArgFunction;

/**
 * Java で実装した整数関数。スキンの整数プロパティとして渡されると、Lua の数値に包まずに直接読まれる。
 *
 * An integer function implemented in Java. Given to a skin as an integer property, it is read
 * directly, without boxing the value into a Lua number.
 */
public abstract class ProbeableInteger extends ZeroArgFunction {
	/** 現在の値。call() が返すものと同じ / The current value: what call() returns */
	protected abstract int value();

	@Override
	public final LuaValue call() {
		return LuaInteger.valueOf(value());
	}
}

package bms.player.beatoraja.skin.lua;

import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.OsLib;

/**
 * プログラムの実行やファイルの削除など、スキンに不要な機能を外した os ライブラリ。
 *
 * The os library without the functions a skin must not have, such as running programs or deleting files.
 */
final class SafeOsLib extends OsLib {
	@Override
	public LuaValue call(LuaValue modname, LuaValue env) {
		LuaValue os = super.call(modname, env);
		os.set("execute", LuaValue.NIL);
		os.set("exit", LuaValue.NIL);
		os.set("getenv", LuaValue.NIL);
		os.set("remove", LuaValue.NIL);
		os.set("rename", LuaValue.NIL);
		os.set("tmpname", LuaValue.NIL);
		return os;
	}
}

package bms.player.beatoraja.skin.lua;

import java.nio.file.Files;
import java.nio.file.Path;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.OneArgFunction;

/** Exercise the bundled VM through the same restricted globals used by skins. */
public final class LuaRuntimeCompatibilityTest {
    public static void main(String[] args) throws Exception {
        var root = Files.createTempDirectory("lua-runtime-compatibility-");
        var lua = new SkinLuaAccessor(false);
        try {
            lua.setDirectory(root);
            var globals = lua.exec("return _G");
            globals.set("host_reenter", new OneArgFunction() {
                @Override public LuaValue call(LuaValue argument) {
                    return globals.get("nested").call(argument);
                }
            });
            lua.exec("""
                    assert(_VERSION == 'Luaj-jse 3.0.2')
                    function nested(n)
                        local number, text = n, tostring(n)
                        if n == 0 then return 0 end
                        local result = host_reenter(n - 1)
                        assert(number == n and text == tostring(n), 'reentrant stack overwritten')
                        return result + number
                    end
                    for i = 1, 10 do assert(nested(64) == 2080) end
                    local function pack(...) return { n = select('#', ...), ... } end
                    local function forward(...) return ... end
                    local result = pack(forward(1, nil, 'text', nil))
                    assert(result.n == 4 and result[1] == 1 and result[2] == nil and result[3] == 'text')
                    local functions = {}
                    for i = 1, 128 do local value = i; functions[i] = function() return value end end
                    for i = 1, 128 do assert(functions[i]() == i) end
                    local changing = 1
                    local read = function() return changing end
                    assert(read() == 1); changing = 2; assert(read() == 2)
                    local environment = setmetatable({}, {__index = function(_, key)
                        assert(key == 'value'); return 37
                    end})
                    assert(assert(load('return value', 'metatable-environment', 't', environment))() == 37)
                    local handlers = 0
                    assert(xpcall(function()
                        assert(not pcall(function() error('inner') end))
                    end, function() handlers = handlers + 1 end))
                    assert(handlers == 0, 'outer handler ran for an inner protected error')
                    local co = coroutine.create(function()
                        local value = coroutine.yield(1, 'yield')
                        return value, 'finished'
                    end)
                    local ok, a, b = coroutine.resume(co)
                    assert(ok and a == 1 and b == 'yield')
                    ok, a, b = coroutine.resume(co, 9)
                    assert(ok and a == 9 and b == 'finished' and coroutine.status(co) == 'dead')
                    local java = require('luajava')
                    assert(type(java.bindClass('java.io.File')) == 'table')
                    for _, name in ipairs({'java.lang.System', 'java.lang.Runtime', 'java.lang.Class',
                            'java.lang.ProcessBuilder', 'bms.player.beatoraja.MainController'}) do
                        assert(not pcall(java.bindClass, name), 'unrestricted Java access')
                    end
                    assert(java.createProxy == nil and package.loadlib == nil)
                    assert(os.execute == nil and debug.sethook == nil)
                    assert(not pcall(require, 'org.luaj.vm2.lib.jse.LuajavaLib'))
                    """);
        } finally { lua.dispose(); }
        reloadedFiles(root);
        var sandbox = new SkinLuaAccessor(false, root);
        try {
            sandbox.exec("""
                    assert(luajava == nil and os == nil and debug == nil)
                    assert(package.loadlib == nil)
                    assert(not pcall(require, 'luajava'))
                    assert(not pcall(require, 'org.luaj.vm2.lib.jse.LuajavaLib'))
                    local count = 0
                    local function f(...) count = count + 1; return ... end
                    assert(f(42) == 42 and count == 1)
                    """);
        } finally { sandbox.dispose(); Files.delete(root); }
        System.out.println("LuaRuntimeCompatibilityTest passed (reentrant calls, varargs, upvalues, protected errors, coroutines, facade, sandbox boundaries and reloaded files)");
    }

    /** The VM reuses the compiled code of an unchanged file: no state may carry over, and an edit must take effect. */
    private static void reloadedFiles(Path root) throws Exception {
        var main = root.resolve("main.lua");
        var part = root.resolve("part.lua");
        try {
            Files.writeString(main, "local p = require('part'); count = (count or 0) + 1; return p.next() .. ':' .. count");
            Files.writeString(part, "local n = 0; return { next = function() n = n + 1; return 'one' .. n end }");
            expectLoad(root, main, "one1:1", "one2:2");
            expectLoad(root, main, "one1:1", "one2:2");
            var modified = Files.getLastModifiedTime(part);
            Files.writeString(part, Files.readString(part).replace("one", "two"));
            Files.setLastModifiedTime(part, modified);
            expectLoad(root, main, "two1:1", "two2:2");
            Files.writeString(main, Files.readString(main).replace("+ 1", "+ 5"));
            expectLoad(root, main, "two1:5", "two2:10");
        } finally { Files.deleteIfExists(main); Files.deleteIfExists(part); }
    }

    private static void expectLoad(Path root, Path file, String... results) {
        var lua = new SkinLuaAccessor(false);
        try {
            lua.setDirectory(root);
            for (String expected : results) {
                String actual = lua.execFile(file).tojstring();
                if (!actual.equals(expected)) throw new AssertionError("expected " + expected + " but was " + actual);
            }
        } finally { lua.dispose(); }
    }
}

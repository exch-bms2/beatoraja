package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.keylog.KeyDensityRegistry;
import bms.player.beatoraja.play.keylog.KeyPressLog;
import bms.player.beatoraja.skin.property.BooleanProperty;
import bms.player.beatoraja.skin.property.FloatProperty;
import bms.player.beatoraja.skin.property.IntegerProperty;
import bms.player.beatoraja.skin.property.TimerProperty;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaValue;

/**
 * main_state.key_log_density などが、スキンの読み込み時に計算を登録し、Java の関数で値を返すこと。
 *
 * main_state.key_log_density and friends register computations while the skin loads and return values
 * through Java functions.
 */
public final class KeyDensityLuaApiTest {
    private static final String MS = "local main_state = require('main_state') ";

    public static void main(String[] args) throws Exception {
        var player = KeyboardQueueTestSupport.allocate(BMSPlayer.class);
        var players = new BMSPlayer.PlayerProperty[1];
        KeyboardQueueTestSupport.set(player, BMSPlayer.class, "players", players);
        var registry = new KeyDensityRegistry();
        KeyboardQueueTestSupport.set(player, BMSPlayer.class, "keyDensity", registry);
        var timer = new TimerManager();
        KeyboardQueueTestSupport.set(player, MainState.class, "timer", timer);
        var lua = new SkinLuaAccessor(false);
        lua.exportMainStateAccessor(player);

        // スキンの読み込み: プレイヤー登録の前に計算を登録する / skin load: computations registered before the player exists
        lua.exec(MS + "D = main_state.key_log_density{ kind = 'instant', offset = 1 } "
                + "S = main_state.key_log_density{ kind = 'smooth', offset = 1 } "
                + "T = main_state.key_log_trend{ density = D, samples = 4, interval_ms = 10 } "
                + "R = main_state.key_log_renda{ min = 1, max = 10, fineness = 5 }");
        check(lua.exec("return type(D)").tojstring().equals("userdata"), "Computations are handed back as handles");
        FloatProperty value = floatOf(lua, "main_state.key_log_float(D)");
        FloatProperty scaled = floatOf(lua, "main_state.key_log_float(D, 0.1, -0.5)");
        IntegerProperty whole = intOf(lua, "main_state.key_log_int(D)");
        IntegerProperty frac = intOf(lua, "main_state.key_log_int(D, 'frac', 2)");
        FloatProperty peak = floatOf(lua, "main_state.key_log_float(main_state.key_log_density_peak(D))");
        FloatProperty after = floatOf(lua, "main_state.key_log_float(main_state.key_log_density_after_press(D, 1, 7))");
        FloatProperty sample = floatOf(lua, "main_state.key_log_float(main_state.key_log_trend_sample(T, 4))");
        FloatProperty avg = floatOf(lua, "main_state.key_log_float(main_state.key_log_trend_avg(T))");
        IntegerProperty bin = intOf(lua, "main_state.key_log_int(main_state.key_log_renda_bin(R, 46))");
        IntegerProperty rendaPeak = intOf(lua, "main_state.key_log_int(main_state.key_log_renda_peak(R))");
        LuaValue timerFn = lua.exec(MS + "return main_state.key_log_value_timer(D, 1000)");
        check(timerFn instanceof TimerUtility.ProbeableTimer, "The value timer is a Java timer function");
        TimerProperty valueTimer = lua.loadTimerProperty((LuaFunction) timerFn);
        BooleanProperty maxUpdated = lua.loadBooleanProperty((LuaFunction) lua.exec(MS + "return main_state.key_log_trend_max_updated(T)"));
        check(lua.exec(MS + "return main_state.key_log_trend_size(T)").toint() == 4
                && lua.exec(MS + "return main_state.key_log_renda_size(R)").toint() == 46, "Sizes");

        check(value.get(player) == 0 && peak.get(player) == 0 && after.get(player) == 7f && rendaPeak.get(player) == 1,
                "Before any press: zero, the given fallback, and a distribution peak of 1");

        var property = new BMSPlayer.PlayerProperty(null, null, null, null);
        players[0] = property;
        var log = property.keyPressLog;
        log.configure(new int[]{0, 0}, new int[]{0, 1});
        registry.update(log, 0);
        log.recordPress(1, 1, 1_000, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(1, 1, 101_000, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 0, 101_000, KeyPressLog.JUDGE_NONE, 0); // 皿は offset 1 に入らない / scratch is not offset 1
        log.drain(0);
        long now = 101_000;
        registry.update(log, now);
        KeyboardQueueTestSupport.set(timer, TimerManager.class, "nowmicrotime", now);

        double expected = Math.exp(-0.1) + 1;
        check(close(value.get(player), expected), "key_log_float reads the density, got " + value.get(player));
        check(close(scaled.get(player), (expected - 0.5) * 0.1), "key_log_float applies bias then scale");
        check(whole.get(player) == 1 && frac.get(player) == (int) Math.floor((expected - 1) * 100), "Integer and fraction digits");
        check(close(peak.get(player), expected) && close(after.get(player), 1), "Peak and the value after the previous press");
        check(valueTimer.getMicro(player) == now - (long) (expected * 1_000_000), "The value timer is now minus the value in ms");
        // 10ms ごとの記録のうち、最新4件は 70〜100ms の時点 / of the 10 ms samples, the newest four are at 70-100 ms
        check(close(sample.get(player), Math.exp(-0.099)), "The newest sample is the density at 100 ms, got " + sample.get(player));
        check(close(avg.get(player), (Math.exp(-0.069) + Math.exp(-0.079) + Math.exp(-0.089) + Math.exp(-0.099)) / 4),
                "The trend average covers the kept samples");
        check(!maxUpdated.get(player), "Falling samples do not update the max");
        check(bin.get(player) == 1 && rendaPeak.get(player) == 1, "A 100 ms interval goes to the 10 presses/s bin");

        for (String bad : new String[]{"main_state.key_log_density{ kind = 'fast' }", "main_state.key_log_float(1)",
                "main_state.key_log_trend{ density = R }", "main_state.key_log_int(D, 'half')"}) {
            boolean failed;
            try {
                lua.exec(MS + "return " + bad);
                failed = false;
            } catch (LuaError e) {
                failed = true;
            }
            check(failed, "Bad arguments fail while the skin loads: " + bad);
        }

        // プレイ画面以外では値が0のまま / outside play the values stay at 0
        var other = KeyboardQueueTestSupport.allocate(BMSPlayer.class);
        var lua2 = new SkinLuaAccessor(false);
        lua2.exportMainStateAccessor(other);
        FloatProperty detached = floatOf(lua2, "main_state.key_log_float(main_state.key_log_density{})");
        check(detached.get(other) == 0, "Without a registry the density is 0");
        lua2.dispose();
        lua.dispose();
        System.out.println("KeyDensityLuaApiTest passed");
    }


    private static FloatProperty floatOf(SkinLuaAccessor lua, String expr) {
        LuaValue fn = lua.exec(MS + "return " + expr);
        check(fn instanceof ProbeableFloat, expr + " is a Java float function");
        return lua.loadFloatProperty((LuaFunction) fn);
    }

    private static IntegerProperty intOf(SkinLuaAccessor lua, String expr) {
        LuaValue fn = lua.exec(MS + "return " + expr);
        check(fn instanceof ProbeableInteger, expr + " is a Java integer function");
        return lua.loadIntegerProperty((LuaFunction) fn);
    }

    private static boolean close(double a, double b) {
        return Math.abs(a - b) < 1e-5;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package bms.player.beatoraja.property.lua;

import bms.player.beatoraja.skin.lua.TimerUtility;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.lua.ProbeableInteger;
import bms.player.beatoraja.skin.lua.ProbeableFloat;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.BMSPlayer;
import bms.player.beatoraja.play.keylog.KeyPressLog;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.skin.property.FloatProperty;
import bms.player.beatoraja.skin.property.IntegerProperty;
import bms.player.beatoraja.skin.property.TimerProperty;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaValue;

/**
 * main_state.key_log_* が、タイマーIDを使わずに打鍵ログのスロットを Java の関数として渡すこと。
 * スキン読み込み時(プレイヤー登録前)に作った関数が、登録後とレーン構成の変更後に正しいレーンを読むこと。
 *
 * main_state.key_log_* hand key press log slots to the skin as Java functions, without timer IDs.
 * Functions made while the skin loads, before the player is registered, read the right lane once it
 * is registered and after the lane layout changes.
 */
public final class KeyPressLogLuaApiTest {
    private static final long OFF = Long.MIN_VALUE;
    /** スキンと同じく require で読む / loads main_state with require, as skins do */
    private static final String MS = "local main_state = require('main_state') ";

    public static void main(String[] args) throws Exception {
        encoding();

        var player = KeyboardQueueTestSupport.allocate(BMSPlayer.class);
        var players = new BMSPlayer.PlayerProperty[1];
        KeyboardQueueTestSupport.set(player, BMSPlayer.class, "players", players);
        var lua = new SkinLuaAccessor(false);
        lua.exportMainStateAccessor(player);

        check(lua.exec(MS + "return main_state.key_log_slots").toint() == KeyPressLog.SLOTS, "Slot count is exported");
        LuaValue timerFn = lua.exec(MS + "return main_state.key_log_timer(0, 7, 2)");
        LuaValue releaseFn = lua.exec(MS + "return main_state.key_log_release_timer(0, 7, 2)");
        LuaValue judgeFn = lua.exec(MS + "return main_state.key_log_judge(0, 7, 2)");
        check(timerFn instanceof TimerUtility.ProbeableTimer && releaseFn instanceof TimerUtility.ProbeableTimer,
                "Timers are Java timer functions, read without calling into Lua");
        check(judgeFn instanceof ProbeableInteger, "The judgement is a Java integer function");
        TimerProperty timer = lua.loadTimerProperty((LuaFunction) timerFn);
        TimerProperty release = lua.loadTimerProperty((LuaFunction) releaseFn);
        IntegerProperty judge = lua.loadIntegerProperty((LuaFunction) judgeFn);

        // スキン読み込み中: プレイヤー未登録 / while the skin loads, before the player is registered
        check(timer.getMicro(player) == OFF && timer.isDefinitelyOff(player) && judge.get(player) == 0,
                "Before the player is registered the slot is off");

        var property = new BMSPlayer.PlayerProperty(null, null, null, null);
        players[0] = property;
        var log = property.keyPressLog;
        log.configure(new int[]{0, 0}, new int[]{0, 7});
        check(timer.getMicro(player) == OFF && timer.isDefinitelyOff(player), "An empty slot is off");

        log.recordPress(1, 3, 100, 0, 0);              // スロット1 / slot 1
        log.recordPress(1, 3, 200, 1, -5_000);         // スロット2: GREAT SLOW / slot 2: GREAT SLOW
        log.drain(1_000);
        check(timer.getMicro(player) == 1_200 && !timer.isDefinitelyOff(player), "Slot 2 reads the second press");
        check(judge.get(player) == 3, "GREAT SLOW encodes to 3, got " + judge.get(player));
        check(release.getMicro(player) == OFF && release.isDefinitelyOff(player), "Held press has no release time");
        log.recordRelease(1, 3, 260);
        log.drain(1_000);
        check(release.getMicro(player) == 1_260, "Release timer reads the release time");
        check(lua.exec(MS + "return main_state.key_log_timer(0, 7, 2)()").tolong() == 1_200,
                "Calling the function from Lua returns the same time");

        // レーン構成の変更: offset 7 が判定レーン0に移る / layout change: offset 7 moves to judge lane 0
        log.configure(new int[]{0, 0}, new int[]{7, 0});
        log.recordPress(0, 1, 50, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 1, 70, 5, 1_000);
        log.drain(2_000);
        check(timer.getMicro(player) == 2_070, "Cached lanes are looked up again after the layout changes");
        check(judge.get(player) == 10, "Empty POOR FAST encodes to 10, got " + judge.get(player));

        for (String bad : new String[]{"0, 7, 0", "0, 7, 17", "1, 7, 1", "0, 5, 1"}) {
            TimerProperty t = lua.loadTimerProperty((LuaFunction) lua.exec(MS + "return main_state.key_log_timer(" + bad + ")"));
            IntegerProperty j = lua.loadIntegerProperty((LuaFunction) lua.exec(MS + "return main_state.key_log_judge(" + bad + ")"));
            check(t.getMicro(player) == OFF && t.isDefinitelyOff(player) && j.get(player) == 0,
                    "Unknown slots and lanes are always off: " + bad);
        }

        totals(lua, player, property);

        players[0] = null;
        check(timer.getMicro(player) == OFF && judge.get(player) == 0, "Reads fall back to off once the player is gone");
        lua.dispose();
        System.out.println("KeyPressLogLuaApiTest passed");
    }

    private static IntegerProperty integer(SkinLuaAccessor lua, String expr) {
        LuaValue fn = lua.exec(MS + "return " + expr);
        check(fn instanceof ProbeableInteger, expr + " is a Java integer function");
        return lua.loadIntegerProperty((LuaFunction) fn);
    }

    private static FloatProperty rate(SkinLuaAccessor lua, String expr) {
        LuaValue fn = lua.exec(MS + "return " + expr);
        check(fn instanceof ProbeableFloat, expr + " is a Java float function");
        return lua.loadFloatProperty((LuaFunction) fn);
    }

    private static void setNow(BMSPlayer player, long micro) throws Exception {
        KeyboardQueueTestSupport.set(player.timer, TimerManager.class, "nowmicrotime", micro);
    }

    private static void totals(SkinLuaAccessor lua, BMSPlayer player, BMSPlayer.PlayerProperty property) throws Exception {
        var log = property.keyPressLog;
        KeyboardQueueTestSupport.set(player, bms.player.beatoraja.MainState.class, "timer", new TimerManager());
        // 1P: 皿(offset 0) と 鍵盤1 (offset 1)、2P: 鍵盤1 / 1P scratch and key 1, 2P key 1
        log.configure(new int[]{0, 0, 1}, new int[]{0, 1, 1});
        // 作るのは記録の前。比率のキャッシュが変更番号で作り直されることも確かめる / made before any press, so the rate cache must follow the change number
        var press = integer(lua, "main_state.key_log_count(0, 1, 'press')");
        var judged = integer(lua, "main_state.key_log_count(0, 1, {'pg', 'gr', 'gd', 'bd'})");
        var fast = integer(lua, "main_state.key_log_count(0, 1, 'fast')");
        var badRate = rate(lua, "main_state.key_log_rate{offset = 1, kinds = 'bd', of = {'pg', 'gr', 'gd', 'bd'}}");
        var withoutPg = rate(lua, "main_state.key_log_rate{offset = 1, kinds = {'gr', 'gd', 'bd'}, of = {'gr', 'gd', 'bd'}, scale = 'max_lane'}");
        var scratchBar = rate(lua, "main_state.key_log_rate{side = 0, offset = 0, kinds = 'press', scale = 'max_lane'}");
        var interval = integer(lua, "main_state.key_log_interval(0, 1)");
        var hits = integer(lua, "main_state.key_log_hits(1000)");
        var hitsEverySecond = integer(lua, "main_state.key_log_hits(1000, 1000)");
        LuaValue chatterFn = lua.exec(MS + "return main_state.key_log_chatter_timer(0, 1, 30)");
        check(chatterFn instanceof TimerUtility.ProbeableTimer, "The chattering alert is a Java timer function");
        TimerProperty chatter = lua.loadTimerProperty((LuaFunction) chatterFn);

        check(press.get(player) == 0 && badRate.get(player) == 0f && interval.get(player) == Integer.MIN_VALUE
                && chatter.isDefinitelyOff(player), "Nothing before any press");

        setNow(player, 2_000_000);
        log.recordPress(1, 1, 100_000, 0, 1_000);       // PG
        log.recordPress(1, 1, 300_000, 1, 2_000);       // GR FAST
        log.recordPress(1, 1, 320_000, 3, -5_000);      // BD SLOW, 20ms 後 / 20 ms later
        log.recordPress(1, 1, 400_000, KeyPressLog.JUDGE_NONE, 0);
        log.recordPress(0, 2, 410_000, KeyPressLog.JUDGE_NONE, 0);   // 皿 / scratch
        log.recordPress(2, 1, 420_000, 3, -1);          // 2P 側 BD / 2P BD
        log.recordPress(2, 1, 430_000, 3, -1);
        log.recordPress(2, 1, 440_000, 3, -1);
        log.drain(1_000_000);

        check(press.get(player) == 4 && judged.get(player) == 3 && fast.get(player) == 1, "Counts sum their kinds");
        check(Math.abs(badRate.get(player) - 1f / 3) < 1e-6, "Lane rate divides by the lane's total, got " + badRate.get(player));
        check(withoutPg.get(player) == 1f, "max_lane looks only at lanes on the same side (2P has more BADs)");
        check(Math.abs(scratchBar.get(player) - 0.25f) < 1e-6, "max_lane divides by the busiest lane on the side");
        check(interval.get(player) == 80, "Interval is in milliseconds, got " + interval.get(player));
        check(chatter.getMicro(player) == 1_320_000 && !chatter.isDefinitelyOff(player),
                "The alert starts at the press that came under the threshold");

        // 直近1秒(1.44s から 2.44s の窓) / the last second
        setNow(player, 2_405_000);
        check(hits.get(player) == 4, "Hits count presses on all lanes in the window, got " + hits.get(player));
        check(hitsEverySecond.get(player) == 4, "The first read takes a value at once");
        log.recordPress(1, 1, 1_500_000, 0, 0);
        log.drain(1_000_000);
        setNow(player, 2_600_000);
        check(hits.get(player) == 1, "A rolling window follows the clock, got " + hits.get(player));
        check(hitsEverySecond.get(player) == 4, "With update_ms the value holds until the interval passes");
        setNow(player, 3_405_000);
        check(hitsEverySecond.get(player) == 1, "After update_ms the value is taken again");
        check(Math.abs(badRate.get(player) - 1f / 4) < 1e-6, "The cached rate is recomputed after new presses");
        check(chatter.getMicro(player) == 1_320_000, "A later normal press keeps the alert time");

        // 保存される打鍵数: データベースなしなら、このプレイの押下だけ / saved presses: without a database, this play's alone
        var total = integer(lua, "main_state.key_log_total(0, 1)");
        var today = integer(lua, "main_state.key_log_total(0, 1, 'today')");
        check(total.get(player) == 0, "A play that does not count shows the saved count alone");
        property.keyPressStats.load(null, true);
        check(total.get(player) == 5 && today.get(player) == 5, "A counting play adds its presses, got " + total.get(player));

        for (String bad : new String[]{"main_state.key_log_count(0, 1, 'cool')", "main_state.key_log_total(0, 1, 'week')", "main_state.key_log_count(0, 1, {})",
                "main_state.key_log_rate{offset = 1, kinds = 'pg', scale = 'all'}", "main_state.key_log_rate{kinds = 'pg'}"}) {
            boolean failed;
            try {
                lua.exec(MS + "return " + bad);
                failed = false;
            } catch (org.luaj.vm2.LuaError e) {
                failed = true;
            }
            check(failed, "Bad arguments fail while the skin loads: " + bad);
        }
    }

    private static void encoding() {
        check(KeyPressLogLuaFunctions.encodeJudge(KeyPressLog.JUDGE_NONE, 0) == 0, "No judgement is 0");
        check(KeyPressLogLuaFunctions.encodeJudge(0, 9_000) == 1 && KeyPressLogLuaFunctions.encodeJudge(0, -9_000) == 1,
                "PGREAT is 1 either way");
        int[][] cases = {{1, 1, 2}, {1, -1, 3}, {2, 1, 4}, {2, -1, 5}, {3, 1, 6}, {3, -1, 7}, {4, 1, 8}, {4, -1, 9}, {5, 1, 10}, {5, -1, 11}};
        for (int[] c : cases) {
            check(KeyPressLogLuaFunctions.encodeJudge(c[0], c[1]) == c[2], "Judgement " + c[0] + " fast=" + c[1] + " encodes to " + c[2]);
        }
        check(KeyPressLogLuaFunctions.encodeJudge(1, 0) == 3, "Zero offset counts as SLOW, as VALUE_JUDGE_* does");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

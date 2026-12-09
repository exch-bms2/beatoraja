package bms.player.beatoraja.skin.lua;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaFunction;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.ZeroArgFunction;
import org.luaj.vm2.lib.jse.JsePlatform;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.property.TimerProperty;

/**
 * Skin objects read their timer once per frame through getOrOff. Java timers whose second
 * evaluation cannot differ are evaluated once; every other timer keeps the old two evaluations.
 */
public final class SingleTimerEvaluationTest {
    public static void main(String[] args) throws Exception {
        System.setProperty("beatoraja.skin.shareObservedValues", "true");
        State state = KeyboardQueueTestSupport.allocate(State.class);
        TimerManager timer = new TimerManager();
        KeyboardQueueTestSupport.set(state, MainState.class, "timer", timer);
        SkinLuaAccessor lua = new SkinLuaAccessor(true);
        try {
            Globals g = JsePlatform.standardGlobals();
            LuaTable util = new LuaTable();
            new TimerUtility(state).export(util);
            g.set("timer_util", util);
            int[] calls = {0};
            boolean[] open = {false};
            g.set("observed", new ZeroArgFunction() {
                @Override public LuaValue call() { calls[0]++; return LuaValue.valueOf(open[0]); }
            });

            // Pure observed function: one evaluation per frame, same values as isOff + get.
            TimerProperty pure = lua.loadTimerProperty(
                    g.load("return timer_util.timer_observe_boolean(function() return observed() end)").call().checkfunction());
            calls[0] = 0;
            check(pure.getOrOff(state) == Long.MIN_VALUE, "off");
            check(calls[0] == 1, "off read evaluates once: " + calls[0]);
            open[0] = true;
            nextFrame(timer);
            calls[0] = 0;
            long on = pure.getOrOff(state);
            check(on != Long.MIN_VALUE && on == pure.getMicro(state) / 1000, "on value equals get");
            check(calls[0] == 1, "evaluated once in the frame (store-free values are shared): " + calls[0]);
            open[0] = false;
            nextFrame(timer);
            check(pure.getOrOff(state) == Long.MIN_VALUE, "turns off");

            // Observed function with side effects: keeps both evaluations.
            TimerProperty impure = lua.loadTimerProperty(g.load(
                    "return timer_util.timer_observe_boolean(function() n = (n or 0) + 1 return observed() end)").call().checkfunction());
            open[0] = true;
            calls[0] = 0;
            check(impure.getOrOff(state) != Long.MIN_VALUE, "impure on");
            check(calls[0] == 2, "impure observed function evaluated twice: " + calls[0]);

            // Arbitrary Lua timer: keeps both evaluations.
            g.set("t0", LuaValue.valueOf(5_000_000L));
            TimerProperty plain = lua.loadTimerProperty(g.load("return function() k = (k or 0) + 1 return t0 end").call().checkfunction());
            check(plain.getOrOff(state) == 5_000, "plain value");
            check(g.get("k").toint() == 2, "plain Lua timer evaluated twice: " + g.get("k"));

            // Passive timers and Lua-visible values are unchanged.
            LuaTable passive = g.load("return timer_util.new_passive_timer()").call().checktable();
            TimerProperty passiveTimer = lua.loadTimerProperty(passive.get("timer").checkfunction());
            check(passiveTimer.getOrOff(state) == Long.MIN_VALUE, "passive off");
            check(passive.get("timer").call().tolong() == Long.MIN_VALUE, "Lua sees the off value");
            passive.get("turn_on").call();
            check(passiveTimer.getOrOff(state) == passive.get("timer").call().tolong() / 1000, "passive on");

            // A skin object reads its observer timer once per frame.
            open[0] = true;
            nextFrame(timer);
            Probe object = new Probe();
            object.setDestination(0, 0, 0, 10, 10, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, pure, new int[0]);
            calls[0] = 0;
            object.prepare(0, state);
            check(calls[0] == 1, "prepare evaluates the observer once: " + calls[0]);

            LuaFunction direct = g.load("return timer_util.timer_function(41)").call().checkfunction();
            long expected = state.timer.isTimerOn(41) ? state.timer.getMicroTimer(41) / 1000 : Long.MIN_VALUE;
            check(lua.loadTimerProperty(direct).getOrOff(state) == expected, "timer_function matches the timer manager");
        } finally {
            lua.dispose();
        }
        System.out.println("SingleTimerEvaluationTest passed");
    }

    private static void nextFrame(TimerManager timer) throws InterruptedException {
        long before = timer.getNowMicroTime();
        do {
            Thread.sleep(1);
            timer.update();
        } while (timer.getNowMicroTime() == before);
    }

    private static final class Probe extends SkinObject {
        @Override public void draw(SkinObjectRenderer renderer) { }
        @Override public void dispose() { }
    }

    private static final class State extends MainState {
        private State() { super(null, null); }
        @Override public void create() { }
        @Override public void render() { }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

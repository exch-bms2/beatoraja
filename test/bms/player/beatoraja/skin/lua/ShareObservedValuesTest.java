package bms.player.beatoraja.skin.lua;

import org.luaj.vm2.Globals;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.VarArgFunction;
import org.luaj.vm2.lib.jse.JsePlatform;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.skin.property.TimerProperty;

/**
 * Store-free observed functions with the same code and upvalue cells share one result per
 * frame. Each observer still keeps its own on-time, and nothing else is shared.
 */
public final class ShareObservedValuesTest {
    public static void main(String[] args) throws Exception {
        check(System.getProperty("beatoraja.skin.shareObservedValues") == null, "test must run without the property");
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
            boolean[] fail = {false};
            g.set("observed", new VarArgFunction() {
                @Override public Varargs invoke(Varargs a) {
                    calls[0]++;
                    if (fail[0]) throw new LuaError("observed failed");
                    return LuaValue.valueOf(open[0]);
                }
            });

            TimerProperty[] same = timers(lua, g, "function() return observed() end");
            TimerProperty[] perIteration = timers(lua, g, "function() return observed(i) end");
            TimerProperty[] impure = timers(lua, g, "function() n = (n or 0) + 1 return observed() end");

            // One evaluation per frame for the shared group, whatever the number of observers.
            nextFrame(timer);
            calls[0] = 0;
            for (TimerProperty t : same) check(t.isDefinitelyOff(state), "off");
            for (TimerProperty t : same) check(t.getOrOff(state) == Long.MIN_VALUE, "still off");
            check(calls[0] == 1, "shared group evaluated once per frame: " + calls[0]);
            nextFrame(timer);
            calls[0] = 0;
            for (TimerProperty t : same) t.isDefinitelyOff(state);
            check(calls[0] == 1, "evaluated again in the next frame: " + calls[0]);

            // Different upvalue cells (loop variable) or side effects: one evaluation each.
            calls[0] = 0;
            for (TimerProperty t : perIteration) t.isDefinitelyOff(state);
            check(calls[0] == perIteration.length, "captured loop variables are not shared: " + calls[0]);
            calls[0] = 0;
            for (TimerProperty t : impure) t.getOrOff(state);
            check(calls[0] == impure.length, "impure observers are not shared: " + calls[0]);

            // The observed value is shared; each observer's on-time is its own.
            open[0] = true;
            nextFrame(timer);
            long first = same[0].getOrOff(state);
            check(first != Long.MIN_VALUE, "turns on");
            nextFrame(timer);
            long second = same[1].getOrOff(state);
            check(second > first, "an observer first read later turns on later: " + first + " " + second);
            check(same[0].getOrOff(state) == first, "the first one keeps its time");
            open[0] = false;
            check(same[0].getOrOff(state) == first, "same frame: shared value is not recomputed");
            nextFrame(timer);
            check(same[0].getOrOff(state) == Long.MIN_VALUE && same[1].getOrOff(state) == Long.MIN_VALUE, "both turn off");

            // A failing evaluation is not cached: the next read in the same frame tries again.
            nextFrame(timer);
            fail[0] = true;
            calls[0] = 0;
            check(same[0].getOrOff(state) == Long.MIN_VALUE, "error reads as off");
            fail[0] = false;
            open[0] = true;
            check(same[1].getOrOff(state) != Long.MIN_VALUE, "re-evaluated after the error");
            check(calls[0] == 2, "error then retry: " + calls[0]);
        } finally {
            lua.dispose();
        }
        System.out.println("ShareObservedValuesTest passed");
    }

    private static TimerProperty[] timers(SkinLuaAccessor lua, Globals g, String observed) {
        LuaTable list = g.load("local t = {} for i = 1, 5 do t[i] = timer_util.timer_observe_boolean(" + observed
                + ") end return t").call().checktable();
        TimerProperty[] timers = new TimerProperty[list.length()];
        for (int i = 0; i < timers.length; i++) timers[i] = lua.loadTimerProperty(list.get(i + 1).checkfunction());
        return timers;
    }

    private static void nextFrame(TimerManager timer) throws InterruptedException {
        long before = timer.getNowMicroTime();
        do {
            Thread.sleep(1);
            timer.update();
        } while (timer.getNowMicroTime() == before);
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

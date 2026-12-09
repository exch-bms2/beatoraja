package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.TimerManager;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.property.BooleanProperty;
import bms.player.beatoraja.skin.property.TimerProperty;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.jse.JsePlatform;

/** Default settings preserve indirect side effects and same-frame changes in existing skins. */
public final class LuaEvaluationCompatibilityTest {
    public static void main(String[] args) throws Exception {
        check(System.getProperty("beatoraja.skin.shareObservedValues") == null, "default sharing setting");
        check(System.getProperty("beatoraja.skin.skipDrawWhenTimerOff") == null, "default draw setting");
        State state = KeyboardQueueTestSupport.allocate(State.class);
        KeyboardQueueTestSupport.set(state, MainState.class, "timer", new TimerManager());
        SkinLuaAccessor lua = new SkinLuaAccessor(true);
        try {
            Globals g = JsePlatform.standardGlobals();
            LuaTable util = new LuaTable(); new TimerUtility(state).export(util);
            g.set("timer_util", util);
            LuaTable observers = g.load("""
                    count = 0; open = true
                    function update() count = count + 1 end
                    function observed() update() return open end
                    local t = {}
                    for i = 1, 2 do
                        t[i] = timer_util.timer_observe_boolean(function() return observed() end)
                    end
                    return t
                    """).call().checktable();
            TimerProperty first = lua.loadTimerProperty(observers.get(1).checkfunction());
            TimerProperty second = lua.loadTimerProperty(observers.get(2).checkfunction());
            check(first.getOrOff(state) != Long.MIN_VALUE, "first on");
            check(g.get("count").toint() == 2, "indirect update keeps both legacy on-timer evaluations");
            check(second.getOrOff(state) != Long.MIN_VALUE, "second on");
            check(g.get("count").toint() == 4, "observers do not share side effects");
            g.set("open", LuaValue.FALSE);
            check(first.getOrOff(state) == Long.MIN_VALUE, "same-frame change turns the timer off immediately");
            check(g.get("count").toint() == 5, "off timer evaluates once");

            // A wrapper contains no stores, but the function it calls changes skin state.
            Probe object = new Probe();
            object.setDestination(0, 0, 0, 10, 10, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0,
                    new TimerProperty() {
                        public long getMicro(MainState s) { return Long.MIN_VALUE; }
                        public boolean isDefinitelyOff(MainState s) { return true; }
                    }, new int[0]);
            object.setDrawCondition(new BooleanProperty[] {lua.loadBooleanProperty(
                    g.load("return function() update() return true end").call().checkfunction())});
            object.prepare(0, state); object.prepare(0, state);
            check(!object.draw && g.get("count").toint() == 7, "hidden objects still run indirect draw updates");

            LuaValue changing = util.get("timer_observe_boolean").call(g.load("""
                    local flip = false
                    local function nextValue() flip = not flip return flip end
                    return function() return nextValue() end
                    """).call());
            check(changing.call().tolong() != Long.MIN_VALUE && changing.call().tolong() == Long.MIN_VALUE,
                    "changing return values are not cached within a frame");
        } finally { lua.dispose(); }
        System.out.println("LuaEvaluationCompatibilityTest passed (default call counts, indirect updates, live changes)");
    }
    private static final class State extends MainState {
        private State() { super(null, null); }
        public void create() { }
        public void render() { }
    }
    private static final class Probe extends SkinObject {
        public void draw(SkinObjectRenderer renderer) { }
        public void dispose() { }
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

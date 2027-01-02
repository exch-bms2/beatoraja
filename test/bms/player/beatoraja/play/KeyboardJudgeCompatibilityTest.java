package bms.player.beatoraja.play;

import java.lang.reflect.Proxy;
import java.nio.file.Path;

import com.badlogic.gdx.utils.Json;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.audio.AudioDriver;
import bms.player.beatoraja.input.*;
import bms.player.beatoraja.result.CourseResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/** Exercises the real AbstractJudgeManager with inert application/audio fixtures, never player data. */
public final class KeyboardJudgeCompatibilityTest {
    private static int eventSource;
    public static void main(String[] args) throws Exception {
        testSplitJudgeOptionNames();
        testGuideSEConfigRoundTrip();
        testLongNoteProvisionalGuideSE();
        testLongNoteAutoplayGuideSE();
        for (eventSource = 0; eventSource < 3; eventSource++) {
            testNormalAndShortTap();
            testTimingWindows();
            for (int type : new int[] {LongNote.TYPE_LONGNOTE, LongNote.TYPE_CHARGENOTE, LongNote.TYPE_HELLCHARGENOTE})
                testLongNote(type);
            testSameTimeChord();
            testScratchEnds();
            testReplayLegacy();
            testSplitJudgeDisplay();
            testDoublePlaySplitJudges();
        }
        System.out.println("KeyboardJudgeCompatibilityTest passed (normal/LN/CN/HCN, chords, legacy/new replay paths)");
    }

    private static void testSplitJudgeOptionNames() {
        int[] earlyIds = {1244, 1264, 1364, 1246, 1266, 1366};
        for (int slot = 0; slot < earlyIds.length; slot++) {
            String name = "judge_" + (slot < 3 ? "k" : "s") + (slot % 3 + 1);
            int earlyId = earlyIds[slot];
            check(BooleanPropertyFactory.getBooleanProperty(earlyId) != null
                    && BooleanPropertyFactory.getBooleanProperty(earlyId) == BooleanPropertyFactory.getBooleanProperty(name + "_early"),
                    name + "_early resolves to " + earlyId);
            check(BooleanPropertyFactory.getBooleanProperty(earlyId + 1) != null
                    && BooleanPropertyFactory.getBooleanProperty(earlyId + 1) == BooleanPropertyFactory.getBooleanProperty(name + "_late"),
                    name + "_late resolves to " + (earlyId + 1));
        }
    }

    private static void testDoublePlaySplitJudges() throws Exception {
        var model = model();
        model.setMode(Mode.BEAT_14K);
        var chord = new TimeLine(0.5, 1_000_000, model.getMode().key);
        for (int lane : new int[]{0, 7, 8, 15}) chord.setNote(lane, new NormalNote(0));
        model.setAllTimeLine(new TimeLine[]{chord});
        var f = new Fixture(model, true);
        ((PlaySkin) f.player.getSkin()).setJudgeregion(2);
        f.judge.init(model, f.resource);
        f.input.setKeyState(0, true, 960_000);
        f.input.setKeyState(16, true, 960_000);
        f.judge.update(960_000);
        check(f.player.timer.isTimerOn(240) && f.player.timer.isTimerOn(244)
                && !f.player.timer.isTimerOn(241) && !f.player.timer.isTimerOn(243),
                "DP left key and right scratch have independent timers");
        f.input.setKeyState(7, true, 1_040_000);
        f.input.setKeyState(9, true, 1_040_000);
        f.judge.update(1_040_000);
        for (int id : new int[]{1244, 1247, 1265, 1266}) {
            check(BooleanPropertyFactory.getBooleanProperty(id).get(f.player), "DP region option " + id);
        }
        checkSplitCounts(f.player, 1, 1, 1, 1);
    }

    private static void checkSplitCounts(MainState state, int... expected) {
        String[] names = {"totalearly_keys", "totallate_keys", "totalearly_scratch", "totallate_scratch"};
        for (int i = 0; i < names.length; i++) {
            var property = IntegerPropertyFactory.getIntegerProperty(names[i]);
            check(property == IntegerPropertyFactory.getIntegerProperty(534 + i) && property.get(state) == expected[i],
                    state.getClass().getSimpleName() + " " + names[i] + " should be " + expected[i]);
        }
        for (int i = 0; i < 2; i++) {
            check(IntegerPropertyFactory.getIntegerProperty(423 + i).get(state) == expected[i] + expected[i + 2],
                    "Split counts add up to the legacy total");
        }
    }

    private static void testSplitJudgeDisplay() throws Exception {
        var model = model();
        var scratch = line(1_000_000);
        var key = line(2_000_000);
        scratch.setNote(7, new NormalNote(0));
        key.setNote(0, new NormalNote(1));
        model.setAllTimeLine(new TimeLine[] {scratch, key});
        var f = new Fixture(model, true);
        var player = f.player;
        ((PlaySkin) player.getSkin()).setJudgeregion(1);
        f.judge.init(model, player.resource);

        var scratchDuration = IntegerPropertyFactory.getIntegerProperty("judge_duration_s1");
        var keyDuration = IntegerPropertyFactory.getIntegerProperty(528);
        var scratchFast = BooleanPropertyFactory.getBooleanProperty(1246);
        var keySlow = BooleanPropertyFactory.getBooleanProperty(1245);
        var legacySlow = BooleanPropertyFactory.getBooleanProperty(1243);
        check(!player.timer.isTimerOn(240) && !player.timer.isTimerOn(243)
                && scratchDuration.get(player) == Integer.MIN_VALUE
                && !scratchFast.get(player), "Split properties are inactive before the first judgement");

        f.input.setKeyState(7, true, 960_000);
        f.judge.update(960_000);
        check(scratchFast.get(player) && scratchDuration.get(player) == 40
                && player.timer.isTimerOn(243) && !player.timer.isTimerOn(240),
                "Scratch FAST only starts the scratch channel");
        player.timer.setMicroTimer(243, 123);

        f.input.setKeyState(0, true, 2_030_000);
        f.judge.update(2_030_000);
        check(keySlow.get(player) && keyDuration.get(player) == -30 && player.timer.isTimerOn(240),
                "Key SLOW starts the key channel");
        check(scratchFast.get(player) && scratchDuration.get(player) == 40
                && player.timer.getMicroTimer(243) == 123, "Key judgement leaves the scratch channel intact");
        check(legacySlow.get(player) && IntegerPropertyFactory.getIntegerProperty(525).get(player) == -30
                && player.timer.isTimerOn(46), "Legacy properties still follow the latest judgement");

        checkSplitCounts(player, 0, 1, 1, 0);
        ScoreData stage = f.judge.getScoreData();
        f.resource.setScoreData(stage);
        var result = KeyboardQueueTestSupport.allocate(MusicResult.class);
        set(result, MainState.class, "resource", f.resource);
        checkSplitCounts(result, 0, 1, 1, 0);
        check(!new Json().toJson(stage).contains("splitTimingCounts"), "Split counts are not persisted");

        var course = new ScoreData();
        course.recordJudge(5, true, false);
        course.recordJudge(4, false, true);
        course.addSplitTimingCounts(stage);
        for (int i = 0; i < 6; i++) {
            course.addJudgeCount(i, true, stage.getJudgeCount(i, true));
            course.addJudgeCount(i, false, stage.getJudgeCount(i, false));
        }
        f.resource.setCourseScoreData(course);
        var courseResult = KeyboardQueueTestSupport.allocate(CourseResult.class);
        set(courseResult, MainState.class, "resource", f.resource);
        checkSplitCounts(courseResult, 1, 1, 1, 1);

        var practiceModel = model();
        var practiceNote = line(1_000_000);
        practiceNote.setNote(0, new NormalNote(0));
        practiceModel.setAllTimeLine(new TimeLine[]{practiceNote});
        player.resource.setPlayMode(BMSPlayerMode.PRACTICE);
        f.judge.init(practiceModel, player.resource);
        check(f.judge instanceof JudgeManager && f.judge.getPastNotes() == 0
                && !player.timer.isTimerOn(240) && !player.timer.isTimerOn(243)
                && keyDuration.get(player) == Integer.MIN_VALUE && !scratchFast.get(player),
                "Practice reinitializes the same default judge and clears split display state");
        f.input.setKeyState(0, false, 900_000);
        f.input.setKeyState(0, true, 1_000_000);
        f.judge.update(1_000_000);
        checkSplitCounts(player, 0, 0, 0, 0);
        checkSplitCounts(result, 0, 1, 1, 0);
        check(f.judge.getJudgeCount(0) == 1 && player.timer.isTimerOn(240),
                "Practice scores and displays judgments for the replacement chart");
    }

    private static void testNormalAndShortTap() throws Exception {
        var legacy = normal(false);
        var queued = normal(true);
        for (var f : new Fixture[] {legacy, queued}) {
            f.input.setKeyState(0, true, 1_000_000);
            f.judge.update(1_000_000);
            f.input.setKeyState(0, false, 1_020_000);
            f.judge.update(1_020_000);
        }
        check(queued.judge.getPastNotes() == legacy.judge.getPastNotes()
                && queued.judge.getJudgeCount(0) == legacy.judge.getJudgeCount(0), "Ordinary input result unchanged");
        var shortTap = normal(true);
        shortTap.input.setKeyState(0, true, 1_000_000);
        shortTap.input.setKeyState(0, false, 1_000_000);
        shortTap.judge.update(1_200_000);
        check(shortTap.judge.getJudgeCount(0) == 1, "Same-poll press/release is judged once with its original time");
        shortTap.judge.update(1_500_000);
        check(shortTap.judge.getPastNotes() == 1, "No duplicate judgment from a lingering time slot");
    }

    private static void testLongNote(int type) throws Exception {
        var legacy = longNote(false, type);
        var queued = longNote(true, type);
        legacy.input.setKeyState(0, true, 1_000_000);
        legacy.judge.update(1_000_000);
        if (type == LongNote.TYPE_LONGNOTE) checkGuideSounds(legacy, "Default LN start");
        legacy.input.setKeyState(0, false, 2_000_000);
        legacy.judge.update(2_000_000);
        legacy.judge.update(3_000_000);
        if (type == LongNote.TYPE_LONGNOTE) checkGuideSounds(legacy, "Default LN end", "play[0, true]");
        queued.input.setKeyState(0, true, 1_000_000);
        queued.input.setKeyState(0, false, 2_000_000);
        queued.judge.update(3_000_000);
        check(queued.judge.getJudgeCount(0) == legacy.judge.getJudgeCount(0)
                && queued.judge.getJudgeCount(4) == legacy.judge.getJudgeCount(4)
                && queued.judge.getPastNotes() == legacy.judge.getPastNotes(), "Backlogged LN edges retain judgment times: " + type);

        var early = longNote(true, type);
        early.playerConfig.setGuideSEAtLNStart(true);
        early.judge.init(early.model, early.resource);
        early.input.setKeyState(0, true, 1_000_000);
        early.judge.update(1_000_000);
        checkGuideSounds(early, "Long note start, type=" + type, "play[0, true]");
        early.input.setKeyState(0, false, 1_500_000);
        early.input.setKeyState(0, true, 1_500_000);
        early.judge.update(1_500_000);
        checkGuideSounds(early, "Long note re-press, type=" + type, "play[0, true]");
        early.input.setKeyState(0, false, 2_000_000);
        early.judge.update(2_000_000);
        early.judge.update(3_000_000);
        check(early.judge.getPastNotes() == legacy.judge.getPastNotes(), "Release/repress margin does not duplicate LN endpoints: " + type);
        if (type == LongNote.TYPE_LONGNOTE) {
            checkGuideSounds(early, "LN end", "play[0, true]");
        } else {
            checkGuideSounds(early, "CN/HCN end, type=" + type, "play[0, true]", "play[0, true]");
        }
    }

    private static void testGuideSEConfigRoundTrip() {
        var json = new Json();
        var config = json.fromJson(PlayerConfig.class, "{\"isGuideSE\":true}");
        check(config.isGuideSE() && !config.isGuideSEAtLNStart(), "Existing profiles default to LN end Guide SE");
        config.setGuideSEAtLNStart(true);
        check(json.fromJson(PlayerConfig.class, json.toJson(config)).isGuideSEAtLNStart(), "LN start Guide SE is saved");
    }

    private static void testLongNoteProvisionalGuideSE() throws Exception {
        var fixture = longNote(true, LongNote.TYPE_LONGNOTE);
        fixture.playerConfig.setGuideSEAtLNStart(true);
        fixture.judge.init(fixture.model, fixture.resource);
        fixture.input.setKeyState(0, true, 1_030_000);
        fixture.judge.update(1_030_000);
        checkGuideSounds(fixture, "LN start 30 ms late", "play[1, false]");
        check(fixture.judge.getPastNotes() == 0, "LN start does not finalize the score");

        fixture.input.setKeyState(0, false, 1_500_000);
        fixture.judge.update(1_500_000);
        fixture.judge.update(2_000_001);
        check(fixture.judge.getJudgeCount(3) == 1, "An early release is still graded BAD");
        checkGuideSounds(fixture, "LN early release", "play[1, false]");
    }

    private static void testLongNoteAutoplayGuideSE() throws Exception {
        for (boolean atStart : new boolean[] {false, true}) {
            var fixture = longNote(true, LongNote.TYPE_LONGNOTE);
            fixture.playerConfig.setGuideSEAtLNStart(atStart);
            fixture.resource.setPlayMode(BMSPlayerMode.AUTOPLAY);
            fixture.judge.init(fixture.model, fixture.resource);
            fixture.judge.update(1_000_000);
            if (atStart) checkGuideSounds(fixture, "Autoplay LN start", "play[0, true]");
            else checkGuideSounds(fixture, "Autoplay LN start with the end setting");
            fixture.judge.update(2_000_001);
            check(fixture.judge.getJudgeCount(0) == 1, "Autoplay LN is still graded PG");
            checkGuideSounds(fixture, "Autoplay LN end", "play[0, true]");
        }
    }

    private static void checkGuideSounds(Fixture fixture, String phase, String... expected) {
        var guideSounds = fixture.audioEvents.stream()
                .filter(event -> event.matches("play\\[[0-5], (?:true|false)\\]"))
                .toList();
        check(guideSounds.equals(java.util.List.of(expected)), phase + " expected Guide SE " + java.util.List.of(expected) + ", got " + fixture.audioEvents);
    }

    private static void testSameTimeChord() throws Exception {
        var model = model();
        var line = line(1_000_000);
        line.setNote(0, new NormalNote(0));
        line.setNote(1, new NormalNote(1));
        model.setAllTimeLine(new TimeLine[] {line});
        var f = new Fixture(model, true);
        if (eventSource == 2) f.input.beginInputJudge(new int[]{0}, null, new int[]{1}, true);
        else f.input.beginInputJudge(new int[]{0}, new int[]{1}, true);
        f.input.setKeyState(0, true, 1_000_000);
        f.input.setKeyState(1, true, 1_000_000);
        f.input.setKeyState(0, false, 1_000_000);
        f.input.setKeyState(1, false, 1_000_000);
        f.judge.update(1_000_000);
        check(f.judge.getJudgeCount(0) == 2 && f.judge.getPastNotes() == 2, "Same-time chord edges are neither reordered nor merged away");
    }

    private static void testReplayLegacy() throws Exception {
        var f = normal(false);
        f.input.setKeyState(0, true, 1_000_000);
        f.input.setKeyState(0, false, 1_000_000);
        f.judge.update(1_000_000);
        check(f.judge.getPastNotes() == 0, "Legacy replay keeps the original last-state semantics");
        f.judge.update(1_500_000);
        check(f.judge.getJudgeCount(4) == 1, "Legacy replay's original miss is not silently reinterpreted");
    }

    private static void testTimingWindows() throws Exception {
        for (long offset : new long[] {-120000, -30000, -1, 0, 1, 30000, 120000, 180000}) {
            var legacy = normal(false);
            var queued = normal(true);
            for (var f : new Fixture[] {legacy, queued}) {
                f.input.setKeyState(0, true, 1_000_000 + offset);
                f.judge.update(1_000_000 + offset);
                f.judge.update(1_500_000);
            }
            for (int rank = 0; rank <= 5; rank++) check(legacy.judge.getJudgeCount(rank) == queued.judge.getJudgeCount(rank),
                    "Keep judgment-window classification at offset=" + offset + ", rank=" + rank);
        }
        var future = normal(true);
        var oldFuture = normal(false);
        for (var f : new Fixture[] {future, oldFuture}) {
            f.input.setKeyState(0, true, 1_005_000);
            f.judge.update(1_000_000);
        }
        check(future.judge.getJudgeCount(0) == oldFuture.judge.getJudgeCount(0),
                "Keep poll-time judgment even if the gameplay clock is slightly behind");
    }

    private static void testScratchEnds() throws Exception {
        for (int type : new int[] {LongNote.TYPE_LONGNOTE, LongNote.TYPE_CHARGENOTE, LongNote.TYPE_HELLCHARGENOTE}) {
            Fixture[] fixtures = new Fixture[2];
            for (int i = 0; i < 2; i++) {
                BMSModel model = model();
                TimeLine a = line(1_000_000), b = line(2_000_000);
                LongNote start = new LongNote(0), end = new LongNote(0);
                start.setType(type);
                end.setType(type);
                a.setNote(7, start);
                b.setNote(7, end);
                start.setPair(end);
                model.setAllTimeLine(new TimeLine[] {a, b});
                var f = fixtures[i] = new Fixture(model, i == 1);
                f.input.setKeyState(7, true, 1_000_000);
                f.judge.update(1_000_000);
                f.input.setKeyState(7, false, 2_000_000);
                f.input.setKeyState(8, true, 2_000_000);
                f.judge.update(2_000_000);
                f.judge.update(3_000_000);
            }
            for (int rank = 0; rank <= 5; rank++) check(fixtures[0].judge.getJudgeCount(rank) == fixtures[1].judge.getJudgeCount(rank),
                    "Keep scratch-end and opposite-direction judgment rules: type=" + type + ", rank=" + rank);
        }
    }

    private static Fixture normal(boolean queued) throws Exception {
        BMSModel model = model();
        TimeLine line = line(1_000_000);
        line.setNote(0, new NormalNote(0));
        model.setAllTimeLine(new TimeLine[] {line});
        return new Fixture(model, queued);
    }

    private static Fixture longNote(boolean queued, int type) throws Exception {
        BMSModel model = model();
        TimeLine start = line(1_000_000), end = line(2_000_000);
        LongNote a = new LongNote(0), b = new LongNote(0);
        a.setType(type);
        b.setType(type);
        start.setNote(0, a);
        end.setNote(0, b);
        a.setPair(b);
        model.setAllTimeLine(new TimeLine[] {start, end});
        return new Fixture(model, queued);
    }

    private static BMSModel model() {
        var model = new BMSModel();
        model.setMode(Mode.BEAT_7K);
        model.setJudgerank(100);
        model.setTotal(300);
        model.setBpm(120);
        model.setSHA256("0".repeat(64));
        model.setChartInformation(new ChartInformation(Path.of("synthetic.bms"), BMSModel.LNTYPE_LONGNOTE, new int[0]));
        return model;
    }

    private static TimeLine line(long time) {
        // At 120 BPM one measure spans two seconds.
        return new TimeLine(time / 2_000_000.0, time, Mode.BEAT_7K.key);
    }

    static final class Fixture {
        final BMSPlayerInputProcessor input;
        final AbstractJudgeManager judge;
        final AbstractGrooveGauge gauge;
        final TestPlayer player;
        final PlayerConfig playerConfig;
        final java.util.List<String> audioEvents = new java.util.ArrayList<>();
        final PlayerResource resource;
        final BMSModel model;
        Fixture(BMSModel model, boolean queued) throws Exception {
            this(model, queued, BMSPlayerRule.getBMSPlayerRule(model.getMode()), null, GrooveGauge.NORMAL);
        }

        Fixture(BMSModel model, boolean queued, BMSPlayerRule rule,
                BMSPlayerRule.ChartParameters chart, int gaugeType) throws Exception {
            this.model = model;
            var config = new Config();
            config.setAudioConfig(new AudioConfig());
            playerConfig = new PlayerConfig();
            playerConfig.setGauge(gaugeType);
            playerConfig.setNotesDisplayTimingAutoAdjust(false);
            var mode = model.getMode();
            var lanes = new LaneProperty(mode);
            input = KeyboardQueueTestSupport.input(playerConfig.getPlayConfig(mode).getKeyboardConfig());
            int[] keys = queued ? java.util.stream.IntStream.range(0, lanes.getKeyLaneAssign().length).toArray() : null;
            if (eventSource == 2) input.beginInputJudge(null, null, keys, true);
            else if (eventSource == 1) input.beginInputJudge(null, keys, true);
            else input.beginKeyboardJudge(keys, true);
            var audio = (AudioDriver) Proxy.newProxyInstance(AudioDriver.class.getClassLoader(), new Class<?>[] {AudioDriver.class},
                    (proxy, method, values) -> {
                        if (method.getName().equals("play") || method.getName().equals("stop") || method.getName().equals("setVolume")) {
                            var args = java.util.Arrays.stream(values).map(v -> v instanceof Note note
                                    ? note.getClass().getSimpleName() + ":" + note.getMicroTime() : String.valueOf(v)).toList();
                            audioEvents.add(method.getName() + args);
                        }
                        if (method.getReturnType() == boolean.class) return false;
                        if (method.getReturnType() == float.class) return 1f;
                        return null;
                    });
            var controller = KeyboardQueueTestSupport.allocate(MainController.class);
            set(controller, MainController.class, "input", input);
            set(controller, MainController.class, "audio", audio);
            set(controller, MainController.class, "config", config);
            set(controller, MainController.class, "player", playerConfig);
            resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
            set(resource, PlayerResource.class, "config", config);
            set(resource, PlayerResource.class, "pconfig", playerConfig);
            set(resource, PlayerResource.class, "orgmode", mode);
            set(resource, PlayerResource.class, "mode", BMSPlayerMode.PLAY);
            set(resource, PlayerResource.class, "chartRuleParameters", chart);
            player = KeyboardQueueTestSupport.allocate(TestPlayer.class);
            set(player, MainState.class, "main", controller);
            set(player, MainState.class, "timer", new TimerManager());
            set(player, MainState.class, "resource", resource);
            set(player, MainState.class, "skin", KeyboardQueueTestSupport.allocate(PlaySkin.class));
            player.lanes = lanes;
            player.gauge = gauge = AbstractGrooveGauge.create(model, gaugeType, resource, rule);
            player.input = KeyboardQueueTestSupport.allocate(TestKeyInput.class);
            judge = player.judge = AbstractJudgeManager.create(player, rule);
            judge.init(model, resource);
        }
    }

    private static final class TestPlayer extends BMSPlayer {
        LaneProperty lanes;
        AbstractGrooveGauge gauge;
        TestKeyInput input;
        AbstractJudgeManager judge;
        private TestPlayer() { super(null, null); }
        @Override public void update(int judge, long time) { gauge.updateJudgment(judge, this.judge.lastJudgmentDelta()); }
        @Override public LaneProperty getLaneProperty() { return lanes; }
        @Override public AbstractGrooveGauge getGauge() { return gauge; }
        @Override public KeyInputProccessor getKeyinput() { return input; }
        @Override public AbstractJudgeManager getJudgeManager(int player) { return player == 0 ? judge : null; }
        @Override public boolean isPlayerReady(int player) { return player == 0 && judge != null && gauge != null; }
    }

    private static final class TestKeyInput extends KeyInputProccessor {
        private TestKeyInput() { super(null, null); }
        @Override public void inputKeyOn(int lane) {}
    }

    private static void set(Object target, Class<?> owner, String name, Object value) throws Exception {
        KeyboardQueueTestSupport.set(target, owner, name, value);
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

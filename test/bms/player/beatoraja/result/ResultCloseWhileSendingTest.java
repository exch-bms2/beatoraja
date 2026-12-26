package bms.player.beatoraja.result;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.BMSPlayerInputProcessor;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.play.PrimaryScoringSelection;
import bms.player.beatoraja.play.judge.*;
import bms.player.beatoraja.result.skin.*;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.song.SongData;

/** A slow IR must not keep a result screen open, and its late answer must not reach the next result. */
public final class ResultCloseWhileSendingTest {

    /** Holds the first song's score until released; every ranking has one entry for the requested chart. */
    private static final class SlowIR extends TestIRConnectionBase {
        final CountDownLatch received = new CountDownLatch(1), release = new CountDownLatch(1);

        @Override public IRResponse<Object> sendPlayData(IRChartData chart, IRScoreData score) {
            if (chart.title.equals("first")) {
                received.countDown();
                try { release.await(20, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            }
            return response(null);
        }

        @Override public IRResponse<IRScoreData[]> getPlayData(IRPlayerData player, IRChartData chart) {
            var score = new ScoreData();
            score.setSha256(chart.sha256);
            score.setEpg(chart.title.equals("first") ? 11 : 22);
            return response(new IRScoreData[] {new IRScoreData(score)});
        }

        private static <T> IRResponse<T> response(T data) {
            return new IRResponse<>() {
                public boolean isSucceeded() { return true; }
                public String getMessage() { return ""; }
                public T getData() { return data; }
            };
        }
    }

    private static final Config CONFIG = new Config();
    private static final PlayerConfig PLAYER = new PlayerConfig();
    private static final TimerManager timer = new TimerManager();
    private static PlayerResource resource;
    private static BMSPlayerInputProcessor input;
    private static IRStatus[] ir;

    public static void main(String[] args) throws Exception {
        Gdx.input = (Input) Proxy.newProxyInstance(Input.class.getClassLoader(), new Class<?>[] {Input.class},
                (proxy, method, values) -> method.getReturnType() == boolean.class ? false : method.getReturnType() == int.class ? 0 : null);
        set(timer, TimerManager.class, "nowmicrotime", 1_000_000L);
        input = KeyboardQueueTestSupport.input(PLAYER.getPlayConfig(Mode.BEAT_7K).getKeyboardConfig());
        resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
        var sound = KeyboardQueueTestSupport.allocate(SystemSoundManager.class);
        set(sound, SystemSoundManager.class, "soundmap", new com.badlogic.gdx.utils.ObjectMap<>());
        var rivals = new RivalDataAccessor();
        CONFIG.setAudioConfig(new AudioConfig());
        var main = (GameContext) Proxy.newProxyInstance(GameContext.class.getClassLoader(), new Class<?>[] {GameContext.class},
                (proxy, method, values) -> switch (method.getName()) {
                    case "getConfig" -> CONFIG;
                    case "getPlayerConfig" -> PLAYER;
                    case "getInputProcessor" -> input;
                    case "getIRStatus" -> ir;
                    case "getSoundManager" -> sound;
                    case "getRivalDataAccessor" -> rivals;
                    case "getMessageRenderer" -> null;
                    default -> throw new AssertionError("Unexpected: " + method);
                });

        closes(main);
        lateAnswer(main);
        System.out.println("ResultCloseWhileSendingTest passed (chart and course results, late IR answers)");
        System.exit(0);
    }

    /** Keys close both result screens in every IR state. */
    private static void closes(GameContext main) throws Exception {
        result("closing");
        var music = new MusicResult(main, timer, resource);
        set(music, MainState.class, "skin", KeyboardQueueTestSupport.allocate(MusicSkin.class));
        set(music, MusicResult.class, "property", ResultKeyProperty.get(Mode.BEAT_7K));
        var course = new CourseResult(main, timer, resource);
        set(course, MainState.class, "skin", KeyboardQueueTestSupport.allocate(CourseSkin.class));
        set(course, CourseResult.class, "property", ResultKeyProperty.get(Mode.BEAT_7K));
        for (var screen : List.of(music, course)) {
            for (int state : new int[] {AbstractResult.STATE_OFFLINE, AbstractResult.STATE_IR_PROCESSING, AbstractResult.STATE_IR_FINISHED}) {
                timer.setTimerOff(TIMER_FADEOUT);
                timer.setTimerOn(TIMER_STARTINPUT);
                screen.state = state;
                screen.input();
                check(!timer.isTimerOn(TIMER_FADEOUT), "Stays open without a key");
                input.setKeyState(0, true, 1);
                screen.input();
                input.setKeyState(0, false, 2);
                input.resetKeyChangedTime(0);
                check(timer.isTimerOn(TIMER_FADEOUT), screen.getClass().getSimpleName() + " closes in state " + state);
            }
        }
        timer.setTimerOff(TIMER_FADEOUT);
    }

    private static void lateAnswer(GameContext main) throws Exception {
        var slow = new SlowIR();
        var account = new IRConfig();
        account.setIrname("slow");
        ir = new IRStatus[] {new IRStatus(account, slow, new IRPlayerData("me", "me", ""))};
        var screen = new MusicResult(main, timer, resource);
        var chart = MusicResult.class.getDeclaredField("resultChart");
        chart.setAccessible(true);

        timersOff();
        var first = result("first");
        chart.set(screen, MusicResult.createResultChart(resource.getSongdata(), resource.getBMSModel()));
        screen.prepare();
        check(slow.received.await(10, TimeUnit.SECONDS), "The first score is being sent");
        check(screen.getState() == AbstractResult.STATE_IR_PROCESSING && timer.isTimerOn(TIMER_IR_CONNECT_BEGIN), "And the screen shows it");
        screen.shutdown();

        // Another screen starts with clean timers while the first score is still on its way.
        timersOff();
        var second = result("second");
        chart.set(screen, MusicResult.createResultChart(resource.getSongdata(), resource.getBMSModel()));
        screen.prepare();
        await(() -> screen.getState() == AbstractResult.STATE_IR_FINISHED, "The second result does not wait for the first");
        check(timer.isTimerOn(TIMER_IR_CONNECT_SUCCESS) && second.getScore(0).getExscore() == 44, "The second result has its own ranking");
        check(first.getState() == RankingData.NONE, "The first ranking is still to come");

        screen.shutdown();
        timersOff();
        screen.state = AbstractResult.STATE_OFFLINE;
        slow.release.countDown();
        await(() -> first.getState() == RankingData.FINISH, "The first ranking arrives after its screen was closed");
        check(first.getScore(0).getExscore() == 22 && first.getScore(0).sha256.equals("first"), "It belongs to the first chart");
        Thread.sleep(100);
        check(second.getScore(0).getExscore() == 44 && second.getScore(0).sha256.equals("second"), "The second ranking is untouched");
        check(screen.getState() == AbstractResult.STATE_OFFLINE && !timer.isTimerOn(TIMER_IR_CONNECT_BEGIN)
                && !timer.isTimerOn(TIMER_IR_CONNECT_SUCCESS) && !timer.isTimerOn(TIMER_IR_CONNECT_FAIL), "Nothing reaches the open screen");
    }

    private static void timersOff() {
        for (int id : new int[] {TIMER_IR_CONNECT_BEGIN, TIMER_IR_CONNECT_SUCCESS, TIMER_IR_CONNECT_FAIL}) timer.setTimerOff(id);
    }

    /** Makes the resource hold the result of one song, and returns that song's ranking. */
    private static RankingData result(String title) throws Exception {
        var model = new BMSDecoder().decode("#PLAYER 1\n#BPM 120\n#TOTAL 400\n#WAV01 a.wav\n#00111:01\n#00211:01\n"
                .getBytes(StandardCharsets.UTF_8), title + ".bme", false, new int[0]);
        model.setSHA256(title);
        var song = new SongData();
        song.setTitle(title);
        song.setSha256(title);
        var score = new ScoreData();
        score.setSha256(title);
        score.setEpg(1);
        score.setClear(ClearType.Normal.id);
        var ranking = new RankingData();
        set(resource, PlayerResource.class, "model", model);
        set(resource, PlayerResource.class, "config", CONFIG);
        set(resource, PlayerResource.class, "pconfig", PLAYER);
        resource.setUpdateScore(true);
        resource.setSongdata(song);
        resource.setPlayMode(BMSPlayerMode.PLAY);
        resource.setReplayData(new ReplayData());
        resource.setScoreData(score);
        resource.setRankingData(ranking);
        resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());
        resource.setGrooveGauge(new GrooveGauge(model, AbstractGrooveGauge.NORMAL, GaugeProperty.SEVENKEYS));
        var gauges = new FloatArray[resource.getGrooveGauge().getGaugeTypeLength()];
        java.util.Arrays.setAll(gauges, i -> FloatArray.with(80));
        resource.setGauge(gauges);
        return ranking;
    }

    private static final class MusicSkin extends MusicResultSkin {
        MusicSkin() { super(null); }
    }

    private static final class CourseSkin extends CourseResultSkin {
        CourseSkin() { super(null); }
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(5);
        check(condition.getAsBoolean(), message);
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

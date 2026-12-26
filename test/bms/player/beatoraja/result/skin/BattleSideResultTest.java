package bms.player.beatoraja.result.skin;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.GdxNativesLoader;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.play.skin.SkinNoteDistributionGraph;
import bms.player.beatoraja.property.ScreenObjectDefinitions;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.skin.MockTextureEnvironment;
import bms.player.beatoraja.skin.SkinApi;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.song.SongData;

/** BATTLE results keep 1P and 2P apart in graphs and Lua; a plain double play still counts both hands together. */
public final class BattleSideResultTest {
    private static final int[] AREA = {-20, 20, -60, 60, -150, 150, -280, 280, -280, 280};

    public static void main(String[] args) throws Exception {
        GdxNativesLoader.load();
        var directory = Files.createTempDirectory("battle-side-result-");
        try {
            check(directory);
        } finally {
            TestFiles.deleteTree(directory);
        }
        check(SkinApi.supports("result.player"), "skins can ask for 2P results");
        System.out.println("BattleSideResultTest passed");
    }

    /** Apart from main: the score databases must be unreachable before TestFiles.deleteTree on Windows. */
    private static void check(Path directory) throws Exception {
        try (var gl = new MockTextureEnvironment()) {
            var config = new Config();
            config.setPlayerpath(directory.toString());
            config.setPlayername("test");
            Files.createDirectories(directory.resolve("test"));
            // 1P: two notes, 2P: three notes
            var model = new BMSDecoder().decode(("#PLAYER 2\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n"
                    + "#00118:01\n#00218:01\n#00128:01\n#00228:01\n#00328:01\n").getBytes(StandardCharsets.UTF_8),
                    "battle.bms", false, new int[0]);
            check(model.getMode() == Mode.BEAT_14K, "double chart");
            judge(model, 5, 1, 10);
            judge(model, 13, 3, -40);

            var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
            var song = new SongData();
            song.setBMSModel(model);
            set(resource, PlayerResource.class, "model", model);
            set(resource, PlayerResource.class, "songdata", song);
            set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
            resource.setPlayMode(BMSPlayerMode.PLAY);
            resource.setUpdateScore(false);
            resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());
            resource.setScoreData(score(model, 2, 0));
            resource.setTargetScoreData(score(model, 0, 3));
            var gauge = new GrooveGauge(model, AbstractGrooveGauge.NORMAL, GaugeProperty.SEVENKEYS);
            resource.setGrooveGauge(gauge);
            resource.setGauge(log(gauge, 20, 30));
            var gauge2P = new GrooveGauge(model, AbstractGrooveGauge.HARD, GaugeProperty.SEVENKEYS);
            gauge2P.setValue(64f);
            resource.setBattleGauge(gauge2P, log(gauge2P, 100, 80, 64));
            resource.setReplayData(replay(KeyModeConvert.BATTLE));
            var main = KeyboardQueueTestSupport.allocate(MainController.class);
            set(main, MainController.class, "resource", resource);
            set(main, MainController.class, "playdata", new PlayDataAccessor(config));
            set(main, MainController.class, "player", resource.getPlayerConfig());

            battle(result(main), resource);
            doublePlay(main, resource);
        }
    }

    private static void battle(MusicResult result, PlayerResource resource) throws Exception {
        // Without recorded timings, only the notes of 1P count.
        check(result.getTimingDistribution().getAverage() == 10, "1P notes only: " + result.getTimingDistribution().getAverage());
        lua(result, "m.result_context().mean == 10 and m.result_context().timing_distribution[-40] == 0");
        lua(result, "m.result_context(2).mean == nil and m.result_context(2).current.exscore == 3");
        check(!prepared(graphs(2)[2], result), "no 2P distribution without its timings");

        resource.setScoringTiming("beatoraja", new PlayerResource.TimingData(new int[] {4, 6}, AREA));
        resource.setBattleTiming(new PlayerResource.TimingData(new int[] {-30, -30, -60}, AREA));
        lua(result, "m.result_context().mean == 5 and m.result_context(2).mean == -40");
        lua(result, "m.result_context(2).timing_distribution[-30] == 2 and m.result_context(1).timing_distribution[-30] == 0");
        lua(result, "m.result_context().battle and m.result_context().player_count == 2");
        lua(result, "m.result_context(2).previous == nil and m.result_context(2).exscore_diff == nil and m.result_context().previous ~= nil");
        lua(result, "m.result_context(2).current.judges[1].fast == 3 and m.result_context(3) == nil and m.result_context(0) == nil");
        lua(result, "m.gauge_info(2).type == 3 and m.gauge_info(2).value == 64 and #m.gauge_info(2).history == 3");
        lua(result, "m.gauge_info().type == 2 and #m.gauge_info(1).history == 2 and m.gauge_info(3) == nil");

        for (int player = 1; player <= 2; player++) {
            for (SkinObject graph : graphs(player)) {
                check(prepared(graph, result), graph.getClass().getSimpleName() + " of " + player + "P is shown");
            }
        }
        check(result.getBattleTimingDistribution() == result.getBattleTimingDistribution(), "the graph image is not rebuilt every frame");
        check(Arrays.equals(judged(1, SkinNoteDistributionGraph.TYPE_JUDGE, result), new int[] {0, 2, 0, 0, 0, 0}), "1P judgments");
        check(Arrays.equals(judged(2, SkinNoteDistributionGraph.TYPE_JUDGE, result), new int[] {0, 0, 0, 3, 0, 0}), "2P judgments");
        check(judged(2, SkinNoteDistributionGraph.TYPE_EARLYLATE, result)[7] == 3, "2P SLOW judgments");
        check(Arrays.equals(judged(1, SkinNoteDistributionGraph.TYPE_NORMAL, result), judged(2, SkinNoteDistributionGraph.TYPE_NORMAL, result)),
                "the note distribution belongs to the chart, not to a player");
    }

    /** The same chart played by one player. */
    private static void doublePlay(MainController main, PlayerResource resource) throws Exception {
        resource.setReplayData(replay(KeyModeConvert.OFF));
        resource.setBattleGauge(null, null);
        resource.setBattleTiming(null);
        resource.setScoringTiming("beatoraja", null);
        var result = result(main);
        check(result.getTimingDistribution().getAverage() == -20, "both hands: " + result.getTimingDistribution().getAverage());
        lua(result, "not m.result_context().battle and m.result_context().player_count == 1");
        lua(result, "m.result_context(2) == nil and m.gauge_info(2) == nil and m.gauge_info() ~= nil");
        for (SkinObject graph : graphs(1)) check(prepared(graph, result), graph.getClass().getSimpleName() + " outside BATTLE");
        for (SkinObject graph : graphs(2)) check(!prepared(graph, result), graph.getClass().getSimpleName() + " has no 2P outside BATTLE");
        check(Arrays.equals(judged(1, SkinNoteDistributionGraph.TYPE_JUDGE, result), new int[] {0, 2, 0, 3, 0, 0}), "both hands are judged");
    }

    private static SkinObject[] graphs(int player) {
        var json = new com.badlogic.gdx.utils.Json();
        String field = player == 1 ? "" : ",player:" + player;
        var objects = new ScreenObjectDefinitions();
        return new SkinObject[] {
                objects.gaugeGraph(json.fromJson(JsonSkin.GaugeGraph.class, "{id:a" + field + "}")),
                objects.noteDistributionGraph(json.fromJson(JsonSkin.JudgeGraph.class, "{id:a,type:1" + field + "}")),
                objects.timingDistributionGraph(json.fromJson(JsonSkin.TimingDistributionGraph.class, "{id:a" + field + "}"))};
    }

    private static boolean prepared(SkinObject graph, MainState state) {
        graph.setDestination(0, 0, 0, 100, 50, 0, 255, 255, 255, 255, 0, 0, 0, 0, -1, 0, 0, 0, 0, 0);
        graph.draw = true;
        graph.prepare(0, state);
        return graph.draw;
    }

    /** Total of every second, by judgment. */
    private static int[] judged(int player, int type, MainState state) throws Exception {
        var graph = new SkinNoteDistributionGraph(type, 0, 0, 0, 0, 0);
        graph.setPlayer(player - 1);
        set(graph, SkinNoteDistributionGraph.class, "state", state);
        graph.draw(null); // Builds the images; a transparent object then draws nothing.
        var field = SkinNoteDistributionGraph.class.getDeclaredField("data");
        field.setAccessible(true);
        int[][] seconds = (int[][]) field.get(graph);
        int[] total = new int[seconds[0].length];
        for (int[] second : seconds) for (int i = 0; i < total.length; i++) total[i] += second[i];
        return total;
    }

    private static MusicResult result(MainController main) throws Exception {
        var result = new MusicResult(main);
        var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
        save.setAccessible(true);
        save.invoke(result);
        set(result, bms.player.beatoraja.result.AbstractResult.class, "gaugeType", AbstractGrooveGauge.NORMAL);
        return result;
    }

    private static void judge(BMSModel model, int lane, int state, int timing) {
        for (TimeLine line : model.getAllTimeLines()) {
            Note note = line.getNote(lane);
            if (note != null) {
                note.setState(state);
                note.setMicroPlayTime(timing * 1000L);
            }
        }
    }

    private static FloatArray[] log(GrooveGauge gauge, float... values) {
        var log = new FloatArray[gauge.getGaugeTypeLength()];
        for (int i = 0; i < log.length; i++) log[i] = new FloatArray(values);
        return log;
    }

    private static ReplayData replay(KeyModeConvert convert) {
        var replay = new ReplayData();
        new KeyModeConvert.Setting(convert, 3, 0, 0).writeTo(replay);
        return replay;
    }

    private static ScoreData score(BMSModel model, int pg, int gr) {
        var score = new ScoreData(Mode.BEAT_7K);
        score.setSha256(model.getSHA256());
        score.setNotes(pg + gr);
        score.setPassnotes(pg + gr);
        score.setEpg(pg);
        score.setEgr(gr);
        score.setClear(ClearType.LightAssistEasy.id);
        score.setGauge(AbstractGrooveGauge.NORMAL);
        score.setRule(BMSPlayerRule.Beatoraja_7);
        return score;
    }

    private static void lua(MainState state, String expression) throws Exception {
        var lua = new SkinLuaAccessor(false);
        try {
            lua.exportMainStateAccessor(state);
            check(lua.exec("local m=require('main_state') return " + expression).toboolean(), expression);
        } finally {
            lua.dispose();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

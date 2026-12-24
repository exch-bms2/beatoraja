package bms.player.beatoraja.result.skin;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.skin.SkinProperty.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import com.badlogic.gdx.utils.FloatArray;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataProperty;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;
import bms.player.beatoraja.skin.property.EventFactory;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

/**
 * LR2 スキンの BATTLE 用の値: OPTION 10〜13、2P の現在の判定・POOR BGA・リザルトのランク、NUMBER 120〜134、
 * BUTTON 56、リザルトの 2P ゲージグラフ、#FLIPSIDE による 1P/2P の入力の入れ替え。
 */
public final class LR2BattleSkinPropertyTest {

    public static void main(String[] args) throws Exception {
        flipSide();
        point();
        idsResolve();
        battleResult();
        System.out.println("LR2BattleSkinPropertyTest passed");
    }

    /** #FLIPSIDE: 1P の入力キーが 2P のレーンを、2P の入力キーが 1P のレーンを操作する */
    private static void flipSide() {
        var dp = new LaneProperty(Mode.BEAT_14K);
        check(dp.swapPlayerSides(), "14KEYS swaps");
        // 入力キー 0〜8 が 1P(7 鍵 + 皿 2 つ)、9〜17 が 2P。レーン 0〜7 が 1P、8〜15 が 2P
        check(dp.getKeyLaneAssign()[0] == 8 && dp.getKeyLaneAssign()[9] == 0, "key 1 of each side plays the other side");
        check(dp.getKeyLaneAssign()[7] == 15 && dp.getKeyLaneAssign()[16] == 7, "scratch keys play the other scratch");
        check(Arrays.equals(dp.getLaneKeyAssign()[0], new int[] { 9 }) && Arrays.equals(dp.getLaneKeyAssign()[8], new int[] { 0 }),
                "lane to key follows");
        check(Arrays.equals(dp.getScratchKeyAssign()[0], new int[] { 16, 17 })
                && Arrays.equals(dp.getScratchKeyAssign()[1], new int[] { 7, 8 }), "scratch keys follow");
        check(dp.getLanePlayer()[0] == 0 && dp.getLaneSkinOffset()[0] == 1, "lanes and skin positions stay");

        var tenKeys = new LaneProperty(Mode.BEAT_10K);
        check(tenKeys.swapPlayerSides() && tenKeys.getKeyLaneAssign()[0] == 6 && tenKeys.getKeyLaneAssign()[7] == 0,
                "10KEYS swaps at 7 keys per side");
        var sp = new LaneProperty(Mode.BEAT_7K);
        check(!sp.swapPlayerSides() && sp.getKeyLaneAssign()[0] == 0, "single play is left as is");
    }

    /** SCORE の計算を取り出しても 1P の値は変わらない */
    private static void point() {
        var score = new ScoreData(Mode.BEAT_7K);
        score.setNotes(4);
        score.setEpg(2);
        score.setEgr(1);
        score.setCombo(3);
        var property = new ScoreDataProperty();
        property.update(score, 4);
        check(ScoreDataProperty.computePoint(score) == property.getNowScore(), "same as the 1P SCORE");
        check(ScoreDataProperty.computePoint(score) == (150000 * 2 + 100000) / 4 + 50000 * 3 / 4, "7KEYS SCORE");
        check(ScoreDataProperty.computePoint(null) == 0, "no score");
    }

    private static void idsResolve() {
        for (int id : new int[] { 10, 11, 12, 13, 242, 243, 244, 245, 246, 247, 248, 262, 263, 264, 265, 266, 267, 268,
                310, 311, 312, 313, 314, 315, 316, 317, 350, 351 }) {
            check(BooleanPropertyFactory.getBooleanProperty(id) != null, "OPTION " + id);
            check(BooleanPropertyFactory.getBooleanProperty(-id) != null, "OPTION !" + id);
        }
        for (int id : new int[] { 120, 124, 125, 126, 127, 130, 131, 132, 133, 134 }) {
            check(IntegerPropertyFactory.getIntegerProperty(id) != null, "NUMBER " + id);
        }
        check(IntegerPropertyFactory.getImageIndexProperty(56) != null, "BUTTON 56 image");
        check(EventFactory.getEvent("battle") != null, "BUTTON 56 event");
    }

    private static void battleResult() throws Exception {
        var directory = Files.createTempDirectory("lr2-battle-skin-");
        var config = new Config();
        config.setPlayerpath(directory.toString());
        config.setPlayername("test");
        Files.createDirectories(directory.resolve("test"));
        var model = new BMSDecoder().decode(("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#00111:01\n#00211:01\n")
                .getBytes(StandardCharsets.UTF_8), "battle.bme", false, new int[0]);

        var replay = new ReplayData();
        new KeyModeConvert.Setting(KeyModeConvert.BATTLE, 3, 0, 0).writeTo(replay);
        var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "model", model);
        set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
        resource.setPlayMode(BMSPlayerMode.PLAY);
        resource.setUpdateScore(false);
        resource.setScoreData(score(model, 2, 0, 2));
        // 2P: PG 1 / GR 1 / コンボ 1。EX SCORE 3 / 4 = 75% は A
        resource.setTargetScoreData(score(model, 1, 1, 1));
        resource.setReplayData(replay);
        resource.setGrooveGauge(new GrooveGauge(model, AbstractGrooveGauge.NORMAL, GaugeProperty.SEVENKEYS));
        var gauge2P = new GrooveGauge(model, AbstractGrooveGauge.HARD, GaugeProperty.SEVENKEYS);
        gauge2P.setValue(64f);
        var log2P = new FloatArray[gauge2P.getGaugeTypeLength()];
        for (int i = 0; i < log2P.length; i++) {
            log2P[i] = new FloatArray(new float[] { 100f, 64f });
        }
        resource.setBattleGauge(gauge2P, log2P);
        resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());
        var main = KeyboardQueueTestSupport.allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        set(main, MainController.class, "playdata", new PlayDataAccessor(config));
        set(main, MainController.class, "player", resource.getPlayerConfig());

        var result = new MusicResult(main);
        var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
        save.setAccessible(true);
        save.invoke(result);

        check(!option(OPTION_PLAYSTYLE_DOUBLE, result) && option(OPTION_PLAYSTYLE_BATTLE, result)
                && option(OPTION_PLAYSTYLE_DOUBLE_OR_BATTLE, result) && option(OPTION_PLAYSTYLE_BATTLE_OR_GHOST_BATTLE, result),
                "BATTLE result is a battle, not a double play");
        check(number(NUMBER_2P_PERFECT, result) == 1 && number(NUMBER_2P_GREAT, result) == 1
                && number(NUMBER_2P_GOOD, result) == 0 && number(NUMBER_2P_POOR, result) == 0, "2P judge counts");
        check(number(NUMBER_2P_MAXCOMBO, result) == 1 && number(NUMBER_2P_TOTALNOTES, result) == 2, "2P combo and notes");
        check(number(NUMBER_2P_POINT, result) == ScoreDataProperty.computePoint(resource.getTargetScoreData()), "2P SCORE");
        check(number(NUMBER_2P_GROOVEGAUGE, result) == 64, "2P gauge: " + number(NUMBER_2P_GROOVEGAUGE, result));
        check(number(NUMBER_2P_COMBO, result) == Integer.MIN_VALUE, "no running combo on the result");
        for (int id = OPTION_RESULT_AAA_2P; id <= OPTION_RESULT_F_2P; id++) {
            check(option(id, result) == (id == OPTION_RESULT_A_2P), "2P result rank " + id);
        }
        check(option(OPTION_DISABLE_RESULTFLIP, result) && !option(OPTION_ENABLE_RESULTFLIP, result), "result flip is off");
        check(!option(OPTION_1P_POORBGA_ON, result) && !option(OPTION_1P_POORBGA_OFF, result), "POOR BGA only while playing");

        var graph2P = new SkinGaugeGraphObject();
        graph2P.setPlayer(1);
        check(graph2P.updateGraphData(result), "2P gauge graph reads the 2P gauge");

        // BATTLE でなければ 2P の値は出さない
        var mirror = new ReplayData();
        new KeyModeConvert.Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0).writeTo(mirror);
        resource.setReplayData(mirror);
        resource.setBattleGauge(null, null);
        var single = new MusicResult(main);
        check(!option(OPTION_PLAYSTYLE_BATTLE, single) && !option(OPTION_PLAYSTYLE_DOUBLE_OR_BATTLE, single),
                "not a battle (the chart itself is SP)");
        check(number(NUMBER_2P_PERFECT, single) == Integer.MIN_VALUE && number(NUMBER_2P_GROOVEGAUGE, single) == Integer.MIN_VALUE,
                "no 2P numbers outside BATTLE");
    }

    private static boolean option(int id, MainState state) {
        return BooleanPropertyFactory.getBooleanProperty(id).get(state);
    }

    private static int number(int id, MainState state) {
        return IntegerPropertyFactory.getIntegerProperty(id).get(state);
    }

    private static ScoreData score(BMSModel model, int pg, int gr, int combo) {
        var score = new ScoreData(model.getMode());
        score.setSha256(model.getSHA256());
        score.setNotes(2);
        score.setPassnotes(2);
        score.setEpg(pg);
        score.setEgr(gr);
        score.setCombo(combo);
        score.setMinbp(0);
        score.setClear(ClearType.LightAssistEasy.id);
        score.setGauge(AbstractGrooveGauge.NORMAL);
        score.setRule(BMSPlayerRule.Beatoraja_7);
        return score;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

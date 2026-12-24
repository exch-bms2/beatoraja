package bms.player.beatoraja.result;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyInputLog;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.skin.SkinProperty;
import bms.player.beatoraja.skin.property.BooleanPropertyFactory;

/**
 * BATTLE(KEY MODE CONVERT)の結果: スコアデータベースに書かない、IR に送らない、リプレイは手動でだけ保存できる、
 * ターゲットは 2P で 1P/2P の勝敗が出る。比較として、BATTLE でないアシストプレイはリプレイを保存できない。
 */
public final class BattleResultTest {

    public static void main(String[] args) throws Exception {
        var directory = Files.createTempDirectory("battle-result-");
        var config = new Config();
        config.setPlayerpath(directory.toString());
        config.setPlayername("test");
        Files.createDirectories(directory.resolve("test"));
        var data = new PlayDataAccessor(config);
        var model = new BMSDecoder().decode(("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#00111:01\n#00211:01\n")
                .getBytes(StandardCharsets.UTF_8), "battle.bme", false, new int[0]);

        var score1P = score(model, 2, 0);
        var score2P = score(model, 1, 1);
        var replay = new ReplayData();
        new KeyModeConvert.Setting(KeyModeConvert.BATTLE, 3, 0, 0).writeTo(replay);
        replay.keylog = new KeyInputLog[] { new KeyInputLog(1000, 0, true), new KeyInputLog(1100, 0, false) };

        var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
        set(resource, PlayerResource.class, "model", model);
        set(resource, PlayerResource.class, "pconfig", new PlayerConfig());
        resource.setPlayMode(BMSPlayerMode.PLAY);
        resource.setUpdateScore(false); // BATTLE はアシスト扱い
        resource.setScoreData(score1P);
        resource.setTargetScoreData(score2P);
        resource.setReplayData(replay);
        resource.setGrooveGauge(new GrooveGauge(model, AbstractGrooveGauge.NORMAL, GaugeProperty.SEVENKEYS));
        resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());
        var main = KeyboardQueueTestSupport.allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        set(main, MainController.class, "playdata", data);
        set(main, MainController.class, "player", resource.getPlayerConfig());

        var result = new MusicResult(main);
        check(result.isBattleResult(), "battle result");
        var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
        save.setAccessible(true);
        save.invoke(result);
        check(data.readScoreData(model, 0) == null, "BATTLE does not touch the SP chart's score, lamp or play count");
        check(result.selectIRScore() == null, "BATTLE is not sent to IR");

        check(result.getScoreDataProperty().getNowEXScore() == 4 && result.getScoreDataProperty().getRivalScore() == 3,
                "1P score against 2P as the target");
        check(result.getScoreDataProperty().getRivalRateInt() == 75, "2P rate uses one side's notes: "
                + result.getScoreDataProperty().getRivalRateInt());
        check(BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_1PWIN).get(result)
                && !BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_2PWIN).get(result)
                && !BooleanPropertyFactory.getBooleanProperty(SkinProperty.OPTION_DRAW).get(result), "1P wins");

        check(!data.existsReplayData(model, 0, 0), "no replay before saving");
        result.saveReplayData(0);
        check(data.existsReplayData(model, 0, 0), "BATTLE replays can be saved by hand");
        var saved = data.readReplayData(model, 0, 0);
        check(saved != null && KeyModeConvert.isBattle(saved), "the saved replay plays BATTLE again");

        // BATTLE でないアシストプレイは従来どおりリプレイを保存しない
        var assistReplay = new ReplayData();
        new KeyModeConvert.Setting(KeyModeConvert.DOUBLE_MIRROR, 3, 0, 0).writeTo(assistReplay);
        assistReplay.keylog = new KeyInputLog[] { new KeyInputLog(1000, 0, true), new KeyInputLog(1100, 0, false) };
        resource.setReplayData(assistReplay);
        var assist = new MusicResult(main);
        check(!assist.isBattleResult(), "DOUBLE MIRROR is not a battle");
        assist.saveReplayData(1);
        check(!data.existsReplayData(model, 0, 1), "other assist plays still cannot save replays");
        System.out.println("BattleResultTest passed");
    }

    private static ScoreData score(BMSModel model, int pg, int gr) {
        var score = new ScoreData(model.getMode());
        score.setSha256(model.getSHA256());
        score.setNotes(2);
        score.setPassnotes(2);
        score.setEpg(pg);
        score.setEgr(gr);
        score.setCombo(2);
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

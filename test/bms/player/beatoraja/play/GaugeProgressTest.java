package bms.player.beatoraja.play;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.List;
import java.util.Objects;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.TestFiles;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.GaugeConditions;
import bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest.Fixture;
import bms.player.beatoraja.play.judge.SecondaryJudgingGroup;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.GaugeProgress;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.property.IntegerPropertyFactory;

import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;
import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.*;

/** How far each gauge got, from the judgments of a play to the databases. */
public final class GaugeProgressTest {
    private static final int NOTES = 80;
    private static final int KEY = 6;

    public static void main(String[] args) throws Exception {
        checkDepletionPoint();
        checkFinishedPlay();
        checkLimits();
        for (var primary : List.of(SecondaryScoringRule.BEATORAJA, SecondaryScoringRule.LR2)) checkSavedFromPlay(primary);
        System.out.println("GaugeProgressTest passed (depletion point, finished and stopped plays, rules, and saving from a play)");
    }

    /** ゲージが尽きた時点のノーツ数を残し、その後は変えない。 */
    private static void checkDepletionPoint() {
        var play = new Play(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), BMSPlayerRule.Beatoraja_7));
        for (int i = 0; i < 5; i++) play.judge(0);
        while (play.gauge.getValue(EXHARD) > 0) play.judge(4);
        int exhard = play.passed;
        while (play.gauge.getValue(HARD) > 0) play.judge(4);
        int hard = play.passed;
        check(exhard > 5 && hard > exhard, "EX HARD runs out before HARD");
        for (int i = 0; i < 5; i++) play.judge(0);
        var progress = play.progress(ClearType.Failed);
        check(progress.exhard() == exhard && progress.hard() == hard, "The note that emptied each gauge counts, and later notes do not");
        check(progress.assistEasy() == null && progress.easy() == null && progress.normal() == null && progress.possibleClear() == null,
                "A play stopped halfway leaves the final values and the lamp unknown");

        var mine = new Play(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), BMSPlayerRule.Beatoraja_7));
        mine.judge(0);
        mine.gauge.addValue(-100);
        mine.judge(0);
        check(mine.progress(ClearType.Failed).hard() == 1, "Damage without a judged note, such as a mine, is recorded where it happened");
        var hcn = new Play(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), BMSPlayerRule.Beatoraja_7));
        hcn.judge(0);
        while (hcn.gauge.getValue(HARD) > 0) hcn.gauge.update(3, 0.5f);
        hcn.judge(0);
        check(hcn.progress(ClearType.Failed).hard() == 1, "So is the drain of a released hell charge note");
    }

    private static void checkFinishedPlay() {
        var play = new Play(AbstractGrooveGauge.create(chart(), EASY, conditions(null), BMSPlayerRule.Beatoraja_7));
        play.judge(4);
        while (play.passed < NOTES) play.judge(0);
        var progress = play.progress(ClearType.Easy);
        check(progress.notes() == NOTES && progress.hard() == NOTES && progress.exhard() == NOTES, "Surviving gauges reach the last note");
        check(progress.normal() == play.gauge.getValue(NORMAL) && progress.easy() == play.gauge.getValue(EASY)
                && progress.assistEasy() == play.gauge.getValue(ASSISTEASY), "The final values are kept");
        check(progress.possibleClear() == ClearType.ExHard.id, "An EASY play shows that EX HARD would have been cleared");

        // 最後のノーツで尽きた場合、到達数は総ノーツ数と同じでも、クリアにはならない。
        var last = new Play(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), BMSPlayerRule.Beatoraja_7));
        while (last.passed < NOTES - 1) last.judge(0);
        last.gauge.setValue(HARD, 1);
        last.gauge.setValue(EXHARD, 1);
        last.judge(4);
        progress = last.progress(ClearType.Normal);
        check(progress.hard() == NOTES && progress.possibleClear() == ClearType.Normal.id, "Running out on the last note is not a clear");

        var low = new Play(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), BMSPlayerRule.Beatoraja_7));
        while (low.passed < NOTES) low.judge(4);
        check(low.progress(ClearType.Failed).possibleClear() == ClearType.Failed.id, "A finished play that no gauge clears is known to be failed");
        check(play.progress(ClearType.Max).possibleClear() == ClearType.Max.id, "The lamp is never below the one that was earned");
    }

    private static void checkLimits() {
        var lr2 = new Play(AbstractGrooveGauge.create(chart(), HARD, conditions(null), BMSPlayerRule.LunaticRave2));
        while (lr2.passed < NOTES) lr2.judge(0);
        var progress = lr2.progress(ClearType.Hard);
        check(progress.assistEasy() == null && progress.exhard() == null && progress.easy() != null && progress.hard() == NOTES,
                "LR2 has no ASSIST EASY or EX HARD gauge");
        check(progress.possibleClear() == ClearType.FullCombo.id, "LR2's best gauge is recorded with the lamp it gives");
        for (var rule : List.of(BMSPlayerRule.Pulsus, BMSPlayerRule.Angolmois)) {
            check(AbstractGrooveGauge.create(chart(), NORMAL, conditions(null), rule).getProgress(NOTES, NOTES, ClearType.Normal) == null,
                    rule + " gauges work differently and are not recorded");
        }
        check(AbstractGrooveGauge.create(chart(), HARD, conditions(new CourseDataConstraint[]{CourseDataConstraint.CLASS}), BMSPlayerRule.Beatoraja_7)
                .getProgress(NOTES, NOTES, ClearType.Failed) == null, "Course gauges are not recorded");
    }

    /** 実際の判定からリザルトの保存までを通す。主の判定方式と、同時に判定した方式のそれぞれに残る。 */
    private static void checkSavedFromPlay(SecondaryScoringRule primary) throws Exception {
        Path directory = Files.createTempDirectory("gauge-progress-play-");
        try {
            savedFromPlay(primary, directory);
        } finally {
            TestFiles.deleteTree(directory);
        }
    }

    /** DB を使う処理は、フォルダを消すメソッドに参照を残さないように分ける。 / Keeps the databases out of the method that deletes the folder. */
    private static void savedFromPlay(SecondaryScoringRule primary, Path directory) throws Exception {
        Files.createDirectories(directory.resolve("test"));
        var config = new Config();
        config.setPlayerpath(directory.toString());
        config.setPlayername("test");
        var data = new PlayDataAccessor(config);
        var model = chart();
        play(primary, model, data, 12);
        play(primary, model, data, 30);
        play(primary, model, data, 20);
        for (var rule : List.of(SecondaryScoringRule.BEATORAJA, SecondaryScoringRule.LR2)) {
            String suffix = rule == SecondaryScoringRule.BEATORAJA ? "" : rule.databaseSuffix();
            String name = primary.id() + " primary, " + rule.id();
            GaugeProgress best = Objects.requireNonNull(new ScoreDatabaseAccessor(directory.resolve("test/score" + suffix + ".db").toString())
                    .getGaugeProgress(model.getSHA256(), 0), name + " has a record");
            var hard = new java.util.ArrayList<Integer>();
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + directory.resolve("test/scoredatalog" + suffix + ".db"));
                    var rows = connection.createStatement().executeQuery("SELECT hard, normal, notes FROM scoredatalog ORDER BY rowid")) {
                while (rows.next()) {
                    hard.add(rows.getInt(1));
                    check(rows.getObject(2) == null && rows.getInt(3) == NOTES, name + " leaves the final value of a stopped play empty");
                }
            }
            check(hard.size() == 3 && hard.get(0) > 12 && hard.get(1) > 30 && hard.get(2) > 20 && hard.get(1) < NOTES,
                    name + " keeps each play in the history: " + hard);
            check(best.notes() == NOTES && best.hard().equals(hard.get(1)) && best.normal() == null && best.possibleClear() == null,
                    name + " keeps the best play: " + best);
        }
    }

    /** 最初の hits 個だけ拾い、残りは見逃して HARD で閉店する。 */
    private static void play(SecondaryScoringRule primary, BMSModel source, PlayDataAccessor data, int hits) throws Exception {
        var model = chart();
        check(model.getSHA256().equals(source.getSHA256()), "Each play uses the same chart");
        var selection = new PrimaryScoringSelection(primary, primary, "");
        var fixture = new Fixture(model, true, selection.isStandard() ? BMSPlayerRule.Beatoraja_7 : primary.scoreRule(),
                new BMSPlayerRule.ChartParameters(2, model.getTotal()), HARD);
        var player = (BMSPlayer) fixture.player;
        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players", new BMSPlayer.PlayerProperty[]{new BMSPlayer.PlayerProperty(null, fixture.judge, fixture.gauge, null)});
        set(player, BMSPlayer.class, "playTimeTracker", new BMSPlayer.PlayTimeTracker());
        set(player, BMSPlayer.class, "playinfo", new ReplayData());
        set(player.getSkin(), Skin.class, "header", new SkinHeader());
        set(fixture.resource, PlayerResource.class, "replay", new ReplayData());
        set(fixture.resource, PlayerResource.class, "model", model);
        fixture.resource.setUpdateScore(true);
        fixture.resource.setPrimaryScoringSelection(selection);
        fixture.playerConfig.setGauge(HARD);
        fixture.playerConfig.setSecondaryScoringRuleIds(new String[]{"lr2"});
        var group = SecondaryJudgingGroup.create(player, model, fixture.resource, 60_000_000, HARD);

        long time = 0;
        int hit = 0;
        for (var line : model.getAllTimeLines()) {
            if (line.getNote(KEY) == null) continue;
            time = line.getMicroTime();
            if (hit++ < hits) {
                fixture.input.setKeyState(KEY, true, time);
                fixture.judge.update(time + 1, group);
                fixture.input.setKeyState(KEY, false, time + 20_000);
            }
            fixture.judge.update(time + 21_000, group);
            if (fixture.gauge.isFailed()) break;
        }
        check(fixture.gauge.isFailed(), "The play closes on HARD");
        set(player, BMSPlayer.class, "state", BMSPlayer.STATE_FAILED);
        var results = new PlayResultBuilder(main(fixture, data), fixture.resource, model, new ReplayData(), 0, 1000, () -> "")
                .saveSecondary(group.finish(false));
        fixture.resource.setAlternateResultScores(results);
        ScoreData score = player.createScoreData();
        fixture.resource.setScoreData(score);
        fixture.resource.setGrooveGauge(fixture.gauge);
        var result = new MusicResult(main(fixture, data));
        var save = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
        save.setAccessible(true);
        save.invoke(result);
        checkResultScreen(result, primary, hits, data);
    }

    /** リザルトに、今回のプレイの到達数と、今回を含めた自己最高から次に狙うランプを出す。 */
    private static void checkResultScreen(MusicResult result, SecondaryScoringRule primary, int hits, PlayDataAccessor data) throws Exception {
        var prepare = MusicResult.class.getDeclaredMethod("prepareScoreDisplay");
        var read = MusicResult.class.getDeclaredMethod("readNextClears");
        prepare.setAccessible(true);
        read.setAccessible(true);
        prepare.invoke(result);
        read.invoke(result);
        int reached = result.getDisplayScore().getGaugeProgress().hard();
        var next = result.getDisplayNextClear();
        check(reached > hits && next != null && next.clear() == (primary == SecondaryScoringRule.LR2 ? ClearType.Easy : ClearType.LightAssistEasy)
                && next.rate() == null, "The first lamp after a failed play, with no final gauge on record: " + next);
        check(number(result, "reached_notes_hard") == reached && number(result, "next_clear") == next.clear().id
                && number(result, "next_clear_rate") == Integer.MIN_VALUE && number(result, "next_clear_rest") == Integer.MIN_VALUE,
                "Numbers on the result screen");
        if (primary == SecondaryScoringRule.BEATORAJA) {
            var resource = result.resource;
            var original = resource.getOriginalMode();
            resource.setOriginalMode(Mode.POPN_9K);
            read.invoke(result);
            check(next.goal() == 60 && result.getDisplayNextClear().goal() == 65, "The border is the one of the original chart, not of the played model");
            resource.setOriginalMode(original);
            read.invoke(result);
        }
        var lua = new SkinLuaAccessor(false);
        try {
            lua.exportMainStateAccessor(result);
            check(lua.exec("local r = require('main_state').result_context(); return r.current.gauge_progress.hard == " + reached
                    + " and r.current.gauge_progress.normal == nil and r.next_clear.clear == " + next.clear().id
                    + " and r.next_clear.unit == 'percent' and not r.next_clear.ready and r.next_clear.rate == nil").toboolean(), "Lua on the result screen");
        } finally {
            lua.dispose();
        }
    }

    private static int number(MusicResult result, String name) {
        return IntegerPropertyFactory.getIntegerProperty(name).get(result);
    }

    private static MainController main(Fixture fixture, PlayDataAccessor data) throws Exception {
        var main = KeyboardQueueTestSupport.allocate(MainController.class);
        set(main, MainController.class, "resource", fixture.resource);
        set(main, MainController.class, "playdata", data);
        set(main, MainController.class, "player", fixture.playerConfig);
        set(main, MainController.class, "input", fixture.input);
        return main;
    }

    private static BMSModel chart() {
        var text = new StringBuilder("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n");
        for (int i = 0; i < NOTES / 4; i++) text.append(String.format("#%03d19:01010101\n", i + 1));
        var model = new BMSDecoder().decode(text.toString().getBytes(StandardCharsets.UTF_8), "gauge-progress.bme", false, new int[0]);
        BMSPlayerRule.validate(model);
        check(model.getTotalNotes() == NOTES, "Notes in the test chart: " + model.getTotalNotes());
        return model;
    }

    private static GaugeConditions conditions(CourseDataConstraint[] course) {
        return new GaugeConditions(new BMSPlayerRule.ChartParameters(2, 400), course, null);
    }

    private static final class Play {
        final AbstractGrooveGauge gauge;
        int passed;

        Play(AbstractGrooveGauge gauge) {
            this.gauge = gauge;
            gauge.trackDepletion(() -> passed);
        }

        void judge(int judge) {
            passed++;
            gauge.update(judge);
        }

        GaugeProgress progress(ClearType clear) {
            return gauge.getProgress(passed, NOTES, clear);
        }
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

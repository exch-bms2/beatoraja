package bms.player.beatoraja.skin.lua;

import bms.player.beatoraja.property.lua.MainStatePropertyLuaApiExporter;
import java.lang.reflect.Array;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.*;
import com.badlogic.gdx.Application;
import com.badlogic.gdx.Gdx;
import java.util.HashMap;
import java.util.Map;
import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.decide.MusicDecide;
import bms.player.beatoraja.ir.*;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.result.*;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.PlayerData;
import bms.player.beatoraja.score.PlayerInformation;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.RivalDataAccessor;
import bms.player.beatoraja.score.ScoreDataCache;
import bms.player.beatoraja.score.ScoreDatabaseAccessor;
import bms.player.beatoraja.song.SongData;
import com.badlogic.gdx.utils.FloatArray;
import org.luaj.vm2.*;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.*;

public final class DecideCoursePropertyLuaApiTest {
    public static void main(String[] args) throws Exception {
        verifyDecide();
        verifyCourse(false);
        verifyCourse(true);
        verifyTargets();
        verifyResultReuse();
        verifySingleTargets();
        verifyDelayedTargets();
        System.out.println("DecideCoursePropertyLuaApiTest passed");
    }

    private static void verifyDecide() throws Exception {
        var f = fixture();
        var song = f.course.getSong()[0]; f.resource.setSongdata(song);
        var pc = f.player.getPlayConfig(Mode.BEAT_7K).getPlayconfig();
        var api = api(new MusicDecide(f.main));
        for (boolean enabled : new boolean[]{true, false}) {
            pc.setEnableConstant(enabled);
            eq(index(api, 400), enabled ? 1 : 0, "decide CONSTANT ID");
            check(api.get("option").call(value(400)).toboolean() == enabled, "decide CONSTANT boolean ID");
            check(api.get("option").call(value("constant")).toboolean() == enabled, "decide CONSTANT name");
        }
        f.player.setLnmode(2);
        for (int i = 0; i < 3; i++) {
            song.setFeature(new int[]{SongData.FEATURE_LONGNOTE, SongData.FEATURE_CHARGENOTE, SongData.FEATURE_HELLCHARGENOTE}[i]);
            eq(index(api, 308), i, "chart-defined LN mode");
        }
        song.setFeature(SongData.FEATURE_UNDEFINEDLN);
        eq(index(api, 308), 2, "undefined LN follows player preference");
        var rival = score(2, 3); rival.setPlayer("Chosen rival");
        f.resource.setRivalScoreData(rival);
        var staleTarget = score(2, 4); staleTarget.setPlayer("Old target");
        f.resource.setTargetScoreData(staleTarget);
        eq(text(api, 1), "Chosen rival", "decide reads chosen rival, not an old target");
        eq(text(api, "rival"), "Chosen rival", "rival name alias");
        f.resource.setRivalScoreData(null);
        eq(text(api, 1), "", "no chosen rival");
        var options = new ReplayData(); options.randomoption = 2; options.randomoption2 = 8; options.doubleoption = 1;
        f.player.setRandom(0); f.player.setRandom2(0); f.player.setDoubleoption(0);
        f.resource.setChartOption(options);
        eq(index(api, 42), 2, "replicated 1P option");
        eq(index(api, 43), 8, "replicated 2P option");
        eq(index(api, 54), 1, "replicated DP option");
        f.resource.setChartOption(null);
        f.player.setRandom(1); f.player.setRandom2(3); f.player.setDoubleoption(2);
        eq(index(api, 42), 1, "ordinary 1P setting remains available");
        eq(index(api, 43), 3, "ordinary 2P setting remains available");
        eq(index(api, 54), 2, "ordinary DP setting remains available");
        eq(text(api, "title"), "Course", "course decide title remains a course title");
    }

    private static void verifyCourse(boolean failedEarly) throws Exception {
        var f = fixture();
        int[][] times = {{-10, 0}, {10, 20}, {30, 40}};
        int stages = failedEarly ? 2 : 3;
        var update = MusicResult.class.getDeclaredMethod("updateScoreDatabase"); update.setAccessible(true);
        var music = new MusicResult(f.main);
        for (int i = 0; i < stages; i++) {
            set(f.resource, PlayerResource.class, "courseindex", i);
            // Actual played models differ from the preparation models stored in course[].
            var played = model(i, times[i], true);
            set(f.resource, PlayerResource.class, "model", played);
            f.resource.setSongdata(f.course.getSong()[i]);
            var songScore = score(2, 4);
            long duration = (Math.abs(times[i][0]) + Math.abs(times[i][1])) * 1000L;
            songScore.setTotalDuration(duration); songScore.setAvgjudge(duration / 2);
            f.resource.setScoreData(songScore);
            update.invoke(music);
            int[] bins = f.resource.getCourseTimingDistribution();
            eq(java.util.Arrays.stream(bins).sum(), (i + 1) * 2, "every played stage publishes its histogram");
            f.resource.setCourseTimingDistribution(music.getTimingDistribution().getTimingDistribution());
            eq(java.util.Arrays.stream(f.resource.getCourseTimingDistribution()).sum(), (i + 1) * 2, "replacing a stage does not double count");
            bins[0] = 123;
            eq(f.resource.getCourseTimingDistribution()[0], 0, "histogram getter returns an independent aggregate");
        }
        if (failedEarly) {
            var score = f.resource.getCourseScoreData();
            score.setTotalDuration(score.getTotalDuration() + 2_000_000L); // Existing unplayed-note penalty.
            score.setClear(ClearType.Failed.id);
        }
        f.resource.setMaxcombo(stages * 2);
        var course = new SilentCourseResult(f.main);
        course.updateScoreDatabase();
        var api = api(course);
        eq(number(api, "score"), stages * 4, "course score, not last-song score");
        eq(number(api, "target_score"), 12, "MAX target covers all stages, including unplayed stages");
        near(floating(api, "target_rate"), 1, "course MAX target rate");
        near(floating(api, "targetscorerate_now"), 1, "course MAX current target rate");
        eq(number(api, "diff_exscore"), stages * 4 - 12, "course target difference after aggregate target update");
        eq(text(api, "target"), "MAX", "course target label");
        near(floating(api, 372), failedEarly ? 340 : 18.333, "course average absolute timing");
        near(floating(api, 374), failedEarly ? 5 : 15, "combined signed timing mean");
        near(floating(api, 376), Math.sqrt(failedEarly ? 125 : 291.6666667), "combined timing standard deviation");
        eq(java.util.Arrays.stream(course.getTimingDistribution().getTimingDistribution()).sum(), stages * 2, "unplayed stages add no fake timing samples");
        near(floating(api, "rate_exscore"), stages / 3.0, "course EX score rate remains correct");
        if (!failedEarly) {
            check(api.get("option").call(value(1336)).toboolean(), "course MAX tie uses aggregate score");
            f.player.setTargetid("RATE_75");
            course.updateScoreDatabase();
            eq(number(api, "target_score"), 9, "course percentage target");
            near(floating(api, "targetscorerate_now"), .75, "changed course current target rate");
            eq(number(api, "diff_exscore"), 3, "changed course target difference");
            check(api.get("option").call(value(336)).toboolean(), "course target update uses aggregate score");
            check(!api.get("option").call(value(1336)).toboolean(), "final-song score cannot produce a false tie");
        }

        var songRanking = ranking("Song ranking", 4, 2);
        var courseRanking = ranking("Course ranking", 11, 7);
        f.cache.put(f.course, f.player.getLnmode(), courseRanking);
        f.resource.setRankingData(songRanking);
        course.prepare();
        check(course.getRankingData() == courseRanking, "course preparation selects course cache");
        eq(text(api, 120), "Course ranking", "ranking property displays course data");
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        course.prepare();
        check(course.getRankingData() != songRanking, "missing course cache never falls back to last song");
        check(f.cache.get(f.course, f.player.getLnmode()) == course.getRankingData(), "new course ranking is cached");
        f.resource.clear();
        check(f.resource.getCourseTimingDistribution() == null, "new play clears course timing snapshots");
    }

    private static void verifyTargets() throws Exception {
        var f = fixture();
        f.resource.setCourseScoreData(score(6, 10));
        var old = score(6, 8);
        eq(TargetProperty.getTargetProperty("MAX").getCourseTarget(f.main, old).getExscore(), 12, "course MAX");
        eq(TargetProperty.getTargetProperty("RATE_75").getCourseTarget(f.main, old).getExscore(), 9, "course fixed rate");
        eq(TargetProperty.getTargetProperty("RANK_NEXT").getCourseTarget(f.main, old).getExscore(), 9, "next rank uses course previous best");
        eq(TargetProperty.getTargetProperty("MAX").getTarget(f.main).getExscore(), 4, "single-song target is unchanged");
        var ranking = ranking("Course IR", 11, 7, 3);
        f.cache.put(f.course, f.player.getLnmode(), ranking);
        f.resource.setRankingData(ranking("Song IR", 4));
        eq(TargetProperty.getTargetProperty("IR_RANK_2").getCourseTarget(f.main, old).getExscore(), 7, "IR rank reads course ranking");
        eq(TargetProperty.getTargetProperty("IR_NEXT_1").getCourseTarget(f.main, old).getExscore(), 11, "IR next uses course best");
        eq(TargetProperty.getTargetProperty("IR_RANKRATE_50").getCourseTarget(f.main, old).getExscore(), 7, "IR percentile");
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        eq(TargetProperty.getTargetProperty("IR_RANK_1").getCourseTarget(f.main, old).getPlayer(), "NO DATA", "missing course IR does not use last-song IR");

        installRivals(f);
        eq(TargetProperty.getTargetProperty("RIVAL_1").getCourseTarget(f.main, old).getExscore(), 6, "rival sums every stage");
        eq(TargetProperty.getTargetProperty("RIVAL_RANK_1").getCourseTarget(f.main, old).getExscore(), 9, "rival ranking uses aggregated scores");
        old.setEgd(2);
        eq(TargetProperty.getTargetProperty("RIVAL_RANK_2").getCourseTarget(f.main, old).getJudgeCount(2), 2,
                "course rival rank preserves judgments when selecting the previous best");
        f.resource.getCourseScoreData().setNotes(0);
        eq(TargetProperty.getTargetProperty("MAX").getCourseTarget(f.main, old).getExscore(), 0, "empty course target");
        var course = new SilentCourseResult(f.main);
        f.resource.getCourseScoreData().setTotalDuration(0);
        course.updateScoreDatabase();
        near(floating(api(course), 372), 0, "zero-note average is finite");
        near(floating(api(course), "target_rate"), 0, "zero-note target rate is finite");
    }

    private static void verifyResultReuse() throws Exception {
        var f = fixture();
        var music = new MusicResult(f.main);
        var course = new SilentCourseResult(f.main);
        var update = MusicResult.class.getDeclaredMethod("updateScoreDatabase"); update.setAccessible(true);
        for (AbstractResult result : new AbstractResult[]{music, course}) {
            var heldProperties = result.getScoreDataProperty();
            var heldTiming = result.getTimingDistribution();
            var first = score(6, 8); first.setAvgjudge(20_000); first.setTotalDuration(120_000);
            f.resource.setScoreData(first); f.resource.setCourseScoreData(result == music ? null : first);
            if (result == music) update.invoke(music); else course.updateScoreDatabase();
            result.getTimingDistribution().add(25); result.getTimingDistribution().statisticValueCalcuate();
            check(heldProperties.getScoreData() != null, "first result has a score");
            set(result, AbstractResult.class, "ranking", ranking("previous chart", 8));
            set(result, AbstractResult.class, "state", AbstractResult.STATE_IR_FINISHED);
            f.resource.setScoreData(null); f.resource.setCourseScoreData(null);
            if (result == music) update.invoke(music); else course.updateScoreDatabase();
            var api = api(result);
            check(heldProperties == result.getScoreDataProperty(), "skin-held Property object survives result reuse");
            check(heldTiming == result.getTimingDistribution(), "skin-held timing distribution survives result reuse");
            check(heldProperties.getScoreData() == null && heldProperties.getRivalScoreData() == null, "missing result clears score references");
            eq(api.get("exscore").call().toint(), 0, "missing result clears Lua EX score");
            eq(number(api, "score"), Integer.MIN_VALUE, "missing result retains unavailable number sentinel");
            check(api.get("float_number").call(value("score_rate")).tofloat() == Float.MIN_VALUE, "missing result retains unavailable float sentinel");
            near(floating(api, "scorerate"), 0, "missing result clears derived score rate");
            near(floating(api, 372), 0, "missing result clears average duration");
            near(floating(api, 374), 0, "missing result clears timing mean");
            near(floating(api, 376), 0, "missing result clears timing deviation");
            eq(java.util.Arrays.stream(result.getTimingDistribution().getTimingDistribution()).sum(), 0, "missing result clears timing samples");
            eq(heldProperties.getBestScore(), 0, "missing result clears previous target");
            check(!heldProperties.qualifyBestRank(0) && !heldProperties.qualifyRank(0), "missing result clears rank flags");
            check(result.getRankingData() == null && result.getState() == AbstractResult.STATE_OFFLINE, "missing result clears prior IR display");
            // Missing scores must not be submitted even when IR is configured.
            set(f.main, MainController.class, "ir", new IRStatus[]{null});
            result.prepare();
            eq(result.getState(), AbstractResult.STATE_OFFLINE, "missing result skips IR submission");
            set(f.main, MainController.class, "ir", new IRStatus[0]);
            var next = score(6, 6); f.resource.setScoreData(next); f.resource.setCourseScoreData(result == music ? null : next);
            if (result == music) update.invoke(music); else course.updateScoreDatabase();
            eq(api.get("exscore").call().toint(), 6, "reused result accepts subsequent score");
        }
        // Clearing a result also drops ghost progress and rank state from its previous session.
        var properties = music.getScoreDataProperty();
        properties.setTargetScore(4, new int[]{0, 0}, 4, new int[]{0, 0}, 2);
        properties.update(score(2, 4), 2); properties.clear();
        properties.setTargetScore(2, 2, 2); properties.update(score(2, 2), 1);
        eq(properties.getNowBestScore(), 1, "clear resets best ghost progress");
        eq(properties.getNowRivalScore(), 1, "clear resets target ghost progress");
    }

    private static void verifySingleTargets() throws Exception {
        var f = fixture(); installRivals(f);
        var result = new MusicResult(f.main); var api = api(result);
        for (String id : new String[]{"MAX", "RATE_75", "RANK_NEXT"}) {
            var target = TargetProperty.getTargetProperty(id).getTarget(f.main);
            f.resource.setTargetScoreData(target);
            eq(target.getNotes(), 2, "single target notes " + id);
            check(floating(api, "rival_perfect_rate") != Float.MIN_VALUE, "single target has a judgment denominator " + id);
        }
        var source = f.main.getRivalDataAccessor().getRivalScoreDataCache(0).readScoreData(f.resource.getSongdata(), f.player.getLnmode());
        source.setNotes(100); source.setCombo(17); source.setMinbp(13); source.setOption(321);
        for (int judge = 0; judge < 6; judge++) {
            source.addJudgeCount(judge, true, judge + 1 - source.getJudgeCount(judge, true));
            source.addJudgeCount(judge, false, judge + 2 - source.getJudgeCount(judge, false));
        }
        var property = TargetProperty.getTargetProperty("RIVAL_1");
        var target = property.getTarget(f.main); f.resource.setTargetScoreData(target);
        check(source != target, "target does not alias the rival cache");
        for (int judge = 0; judge < 6; judge++) {
            eq(target.getJudgeCount(judge, true), source.getJudgeCount(judge, true), "early rival judgment " + judge);
            eq(target.getJudgeCount(judge, false), source.getJudgeCount(judge, false), "late rival judgment " + judge);
            if (judge < 5) {
                eq(api.get("number").call(value(280 + judge)).toint(), judge * 2 + 3, "skin rival judgment count");
                near(floating(api, 285 + judge), (judge * 2 + 3) / 100.0, "skin rival judgment rate");
            }
        }
        eq(target.getCombo(), 17, "rival target combo"); eq(target.getMinbp(), 13, "rival target misses");
        eq(target.getOption(), 321, "rival target options");
        var missing = new SongData(); missing.setSha256("missing-chart"); f.resource.setSongdata(missing);
        check(property.getTarget(f.main) == target, "legacy target object identity is retained");
        eq(target.getExscore(), 0, "missing rival clears prior EX score");
        eq(target.getJudgeCount(2), 0, "missing rival clears non-EX judgments");
        eq(target.getNotes(), 0, "missing rival retains unavailable denominator");
        eq(source.getJudgeCount(2), 7, "target reset does not alter cached rival data");
        var ranked = score(100, 11); ranked.setEgd(4); ranked.setLbd(3); ranked.setEms(2); ranked.setCombo(9);
        var data = new RankingData(); set(data, RankingData.class, "state", RankingData.FINISH);
        set(data, RankingData.class, "scores", new IRScoreData[]{new IRScoreData(ranked)}); set(data, RankingData.class, "irtotal", 1);
        f.resource.setRankingData(data);
        var ir = TargetProperty.getTargetProperty("IR_RANK_1"); target = ir.getTarget(f.main);
        eq(target.getNotes(), 100, "IR target copies notes"); eq(target.getJudgeCount(2), 4, "IR target copies GOOD");
        eq(target.getJudgeCount(3), 3, "IR target copies BAD"); eq(target.getJudgeCount(5), 2, "IR target copies MISS");
        eq(target.getExscore(), 11, "IR target preserves EX score");
        f.cache.put(f.course, f.player.getLnmode(), data);
        target = ir.getCourseTarget(f.main, null); eq(target.getJudgeCount(2), 4, "course IR target preserves judgments");
        f.resource.setRankingData(null); target = ir.getTarget(f.main);
        eq(target.getExscore(), 0, "missing IR clears previous target"); eq(target.getJudgeCount(2), 0, "missing IR clears previous judgments");
    }

    private static void verifyDelayedTargets() throws Exception {
        var previousApplication = Gdx.app;
        try {
            for (String scenario : new String[]{"same chart", "new chart", "changed target", "left result", "null state", "queued transition", "secondary", "next rank"}) {
                var f = fixture();
                var pending = scenario.equals("next rank")
                        ? new DelayedRanking(new IRScoreData(score(2, 4)), new IRScoreData(score(2, 3)), new IRScoreData(score(2, 1)))
                        : new DelayedRanking(new IRScoreData(score(2, 3)));
                f.database.previousSong = score(2, 2);
                var queue = new LinkedBlockingQueue<Runnable>();
                Gdx.app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(), new Class<?>[]{Application.class},
                        (proxy, method, arguments) -> { if (method.getName().equals("postRunnable")) queue.add((Runnable) arguments[0]); return null; });
                var owner = new MusicDecide(f.main); set(f.main, MainController.class, "current", owner);
                f.resource.setRankingData(pending);
                var originalSong = f.resource.getSongdata();
                var target = TargetProperty.getTargetProperty(scenario.equals("next rank") ? "IR_NEXT_1" : "IR_RANK_1").getTarget(f.main);
                f.resource.setTargetScoreData(target);
                try {
                    check(pending.started.await(3, TimeUnit.SECONDS), "IR request started");
                    check(pending.rivals == f.main.getRivalDataAccessor() && pending.song == originalSong, "IR load uses captured request context");
                    var result = new MusicResult(f.main);
                    var own = score(2, 2); own.setSha256(f.models[0].getSHA256());
                    result.getPrimaryScoreDataProperty().setTargetScore(0, 0, 2);
                    result.getPrimaryScoreDataProperty().update(own);
                    set(f.main, MainController.class, "current", result);
                    if (scenario.equals("secondary")) {
                        set(f.resource, PlayerResource.class, "course", null);
                        f.resource.setScoreData(own);
                        var alternate = score(2, 1); alternate.setSha256(own.getSha256());
                        f.resource.setAlternateResultScores(List.of(new PlayerResource.AlternateResultScore("lr2", "LR2", alternate, null, null)));
                        var prepare = MusicResult.class.getDeclaredMethod("prepareScoreDisplay"); prepare.setAccessible(true); prepare.invoke(result);
                        showScore(result, 1);
                    }
                    if (scenario.equals("new chart")) {
                        set(f.resource, PlayerResource.class, "model", f.models[1]);
                        f.resource.setSongdata(f.course.getSong()[1]);
                        f.resource.setRankingData(new RankingData());
                        f.resource.setTargetScoreData(score(2, 1));
                        result.getPrimaryScoreDataProperty().updateTargetScore(1);
                    }
                    f.database.previousSong = score(2, 4); // Rank selection must use the score captured when this request started.
                    pending.release.countDown();
                    Runnable complete = queue.poll(3, TimeUnit.SECONDS);
                    check(complete != null, "IR completion posted to application thread");
                    eq(target.getExscore(), 0, "worker does not mutate target data before application callback");
                    if (scenario.equals("changed target")) {
                        f.resource.setTargetScoreData(score(2, 4)); result.getPrimaryScoreDataProperty().updateTargetScore(4);
                    } else if (scenario.equals("left result")) {
                        var other = new bms.player.beatoraja.config.KeyConfiguration(f.main);
                        other.getScoreDataProperty().updateTargetScore(7);
                        set(f.main, MainController.class, "current", other);
                    } else if (scenario.equals("null state")) {
                        set(f.main, MainController.class, "current", null);
                    } else if (scenario.equals("queued transition")) {
                        set(f.resource, PlayerResource.class, "model", f.models[1]);
                        f.resource.setSongdata(f.course.getSong()[1]);
                        var other = new MusicResult(f.main); other.getScoreDataProperty().updateTargetScore(9);
                        set(f.main, MainController.class, "current", other);
                    }
                    complete.run();
                    if (scenario.equals("same chart") || scenario.equals("secondary") || scenario.equals("next rank")) {
                        eq(target.getExscore(), 3, "same-chart completion updates target");
                        eq(target.getNotes(), 2, "delayed target includes notes");
                        eq(result.getPrimaryScoreDataProperty().getRivalScore(), 3, "normal decide-to-result transition accepts completion");
                        eq(result.getPrimaryScoreDataProperty().getNowRivalScore(), 3, "completion updates derived target values");
                        if (scenario.equals("secondary")) eq(result.getScoreDataProperty().getRivalScore(), 0, "completion leaves alternate-rule properties isolated");
                    } else {
                        eq(target.getExscore(), 0, "stale completion leaves abandoned target unchanged " + scenario);
                        if (scenario.equals("new chart")) eq(result.getPrimaryScoreDataProperty().getRivalScore(), 1, "new chart keeps its target");
                        if (scenario.equals("changed target")) eq(result.getPrimaryScoreDataProperty().getRivalScore(), 4, "replacement target is preserved");
                        if (scenario.equals("left result")) eq(f.main.getCurrentState().getScoreDataProperty().getRivalScore(), 7, "unrelated screen is unchanged");
                        if (scenario.equals("queued transition")) eq(f.main.getCurrentState().getScoreDataProperty().getRivalScore(), 9, "transition after posting is checked at application time");
                    }
                } finally { pending.release.countDown(); }
            }
        } finally { Gdx.app = previousApplication; }
    }

    private static final class DelayedRanking extends RankingData {
        final CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        final IRScoreData[] scores;
        volatile boolean finished;
        RivalDataAccessor rivals;
        Object song;
        DelayedRanking(IRScoreData... scores) { this.scores = scores; }
        @Override public void load(bms.player.beatoraja.ir.IRStatus[] ir, RivalDataAccessor rivals, int lnmode, Object song, ScoreData localScore) {
            this.rivals = rivals; this.song = song; started.countDown();
            try { if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("test IR release timed out"); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
            finished = true;
        }
        @Override public int getState() { return finished ? FINISH : NONE; }
        @Override public int getTotalPlayer() { return scores.length; }
        @Override public IRScoreData getScore(int index) { return scores[index]; }
    }

    private static void installRivals(Fixture f) throws Exception {
        var record = Class.forName(RivalDataAccessor.class.getName() + "$RivalData");
        var constructor = record.getDeclaredConstructor(PlayerInformation.class, ScoreDataCache.class); constructor.setAccessible(true);
        var values = Array.newInstance(record, 2);
        for (int i = 0; i < 2; i++) {
            var info = new PlayerInformation(); info.setName("Rival " + i);
            Map<String, ScoreData> scores = new HashMap<>();
            for (var song : f.course.getSong()) scores.put(song.getSha256(), score(2, i + 2));
            var cache = new ScoreDataCache() {
                @Override protected ScoreData readScoreDatasFromSource(SongData song, int lnmode) { return scores.get(song.getSha256()); }
                @Override protected void readScoreDatasFromSource(ScoreDatabaseAccessor.ScoreDataCollector collector, SongData[] songs, int lnmode) { throw new AssertionError(); }
            };
            Array.set(values, i, constructor.newInstance(info, cache));
        }
        var rivals = allocate(RivalDataAccessor.class); set(rivals, RivalDataAccessor.class, "rivals", values);
        set(f.main, MainController.class, "rivals", rivals);
    }

    private static Fixture fixture() throws Exception {
        var f = new Fixture();
        f.player = new PlayerConfig(); f.player.setTargetid("MAX");
        f.resource = allocate(PlayerResource.class);
        set(f.resource, PlayerResource.class, "pconfig", f.player);
        var config = new Config(); config.setAudioConfig(new AudioConfig());
        set(f.resource, PlayerResource.class, "config", config);
        set(f.resource, PlayerResource.class, "courseReplay", new com.badlogic.gdx.utils.Array<ReplayData>());
        set(f.resource, PlayerResource.class, "coursegauge", new com.badlogic.gdx.utils.Array<FloatArray[]>());
        f.models = new BMSModel[]{model(0, new int[]{0, 0}, false), model(1, new int[]{0, 0}, false), model(2, new int[]{0, 0}, false)};
        set(f.resource, PlayerResource.class, "course", f.models);
        set(f.resource, PlayerResource.class, "model", f.models[0]);
        f.course = new CourseData(); f.course.setName("Course");
        SongData[] songs = new SongData[3];
        for (int i = 0; i < songs.length; i++) {
            songs[i] = new SongData(); songs[i].setMode(7); songs[i].setNotes(2);
            songs[i].setSha256(f.models[i].getSHA256()); songs[i].setPath("fixture" + i + ".bms");
        }
        f.course.setSong(songs); f.resource.setCourseData(f.course);
        f.resource.setSongdata(songs[0]); f.resource.setPlayMode(BMSPlayerMode.PLAY);
        var gauge = new GrooveGauge(f.models[0], 2, GaugeProperty.SEVENKEYS);
        FloatArray[] history = new FloatArray[gauge.getGaugeTypeLength()];
        for (int i = 0; i < history.length; i++) history[i] = new FloatArray(new float[]{80});
        f.resource.setGrooveGauge(gauge); f.resource.setGauge(history);
        f.main = allocate(MainController.class);
        set(f.main, MainController.class, "resource", f.resource); set(f.main, MainController.class, "player", f.player);
        set(f.main, MainController.class, "ir", new IRStatus[0]);
        var database = allocate(TestScoreDatabase.class); f.database = database; database.previousCourse = score(6, 8); database.player = new PlayerData();
        var playData = allocate(PlayDataAccessor.class);
        set(playData, PlayDataAccessor.class, "scoredb", database);
        set(f.main, MainController.class, "playdata", playData);
        f.cache = new RankingDataCache(); set(f.main, MainController.class, "ircache", f.cache);
        return f;
    }

    private static BMSModel model(int id, int[] times, boolean played) {
        var model = new BMSModel(); model.setMode(Mode.BEAT_7K); model.setSHA256(Integer.toString(id + 1).repeat(64)); model.setTotal(100);
        var line = new TimeLine(0, 1_000_000, Mode.BEAT_7K.key); line.setBPM(120);
        for (int i = 0; i < times.length; i++) { var note = new NormalNote(0); note.setState(played ? 1 : 0); note.setPlayTime(times[i]); line.setNote(i, note); }
        model.setAllTimeLine(new TimeLine[]{line}); return model;
    }
    private static ScoreData score(int notes, int exscore) {
        var score = new ScoreData(Mode.BEAT_7K); score.setNotes(notes); score.setEpg(exscore / 2); score.setEgr(exscore % 2);
        score.setRule(BMSPlayerRule.Beatoraja_7); score.setJudgeAlgorithm(JudgeAlgorithm.Combo); score.setClear(ClearType.Normal.id); score.setMinbp(0);
        return score;
    }
    private static RankingData ranking(String name, int... points) throws Exception {
        var data = new RankingData(); var scores = new IRScoreData[points.length];
        for (int i = 0; i < points.length; i++) { var score = score(6, points[i]); score.setPlayer(name); scores[i] = new IRScoreData(score); }
        set(data, RankingData.class, "scores", scores); set(data, RankingData.class, "irtotal", scores.length); set(data, RankingData.class, "state", RankingData.FINISH); return data;
    }
    private static LuaTable api(MainState state) { var api = new LuaTable(); new MainStatePropertyLuaApiExporter(state).export(api); return api; }
    private static LuaValue value(int id) { return LuaValue.valueOf(id); }
    private static LuaValue value(String name) { return LuaValue.valueOf(name); }
    private static int index(LuaTable api, int id) { return api.get("event_index").call(value(id)).toint(); }
    private static int number(LuaTable api, String name) { return api.get("number").call(value(name)).toint(); }
    private static double floating(LuaTable api, int id) { return api.get("float_number").call(value(id)).todouble(); }
    private static double floating(LuaTable api, String name) { return api.get("float_number").call(value(name)).todouble(); }
    private static String text(LuaTable api, int id) { return api.get("text").call(value(id)).tojstring(); }
    private static String text(LuaTable api, String name) { return api.get("text").call(value(name)).tojstring(); }
    private static void eq(Object actual, Object expected, String message) { check(expected.equals(actual), message + ": expected " + expected + ", got " + actual); }
    private static void near(double actual, double expected, String message) { check(Math.abs(actual - expected) < 0.00001, message + ": expected " + expected + ", got " + actual); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static final class Fixture { PlayerConfig player; PlayerResource resource; MainController main; CourseData course; BMSModel[] models; RankingDataCache cache; TestScoreDatabase database; }
    private static final class SilentCourseResult extends CourseResult {
        SilentCourseResult(MainController main) { super(main); }
        @Override public String getSound(SystemSoundManager.SoundType type) { return null; }
        @Override public void play(SystemSoundManager.SoundType type, boolean loop) {}
    }
    private static final class TestScoreDatabase extends ScoreDatabaseAccessor {
        ScoreData previousCourse;
        ScoreData previousSong;
        PlayerData player;
        private TestScoreDatabase() throws ClassNotFoundException { super(":memory:"); }
        @Override public ScoreData findScoreData(String hash, int mode) { return hash.length() > 64 ? previousCourse : previousSong; }
        @Override public bms.player.beatoraja.score.GaugeProgress getGaugeProgress(String sha256, int mode) { return null; }
        @Override public boolean setScoreData(ScoreData score) { return true; }
        @Override public PlayerData getPlayerData() { return player; }
        @Override public void setPlayerData(PlayerData player) { this.player = player; }
    }
}

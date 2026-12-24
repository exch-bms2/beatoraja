package bms.player.beatoraja.result;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyInputLog;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.launcher.PlayConfigurationView;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.play.judge.AbstractJudgeManager;
import bms.player.beatoraja.play.judge.GaugeProperty;
import bms.player.beatoraja.play.judge.GrooveGauge;
import bms.player.beatoraja.preview.PreviewGuard;
import bms.player.beatoraja.preview.PreviewSandbox;
import bms.player.beatoraja.score.PlayDataAccessor;
import bms.player.beatoraja.score.ReplayData;
import bms.player.beatoraja.score.ScoreDataLogDatabaseAccessor;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.SkinHeader;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.Json;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import static bms.player.beatoraja.input.KeyboardQueueTestSupport.set;

/** Verifies opt-in per-play replay log persistence, DB schema compatibility and MusicResult wiring. */
public final class ReplayLogPersistenceTest {
    private static final String LEGACY_SCOREDATALOG_DDL = """
            CREATE TABLE [scoredatalog] (
            [sha256] TEXT NOT NULL,[mode] INTEGER,[clear] INTEGER,
            [epg] INTEGER,[lpg] INTEGER,[egr] INTEGER,[lgr] INTEGER,
            [egd] INTEGER,[lgd] INTEGER,[ebd] INTEGER,[lbd] INTEGER,
            [epr] INTEGER,[lpr] INTEGER,[ems] INTEGER,[lms] INTEGER,
            [notes] INTEGER,[combo] INTEGER,[minbp] INTEGER,
            [avgjudge] INTEGER NOT NULL DEFAULT 2147483647,
            [playcount] INTEGER,[clearcount] INTEGER,[trophy] TEXT,[ghost] TEXT,
            [option] INTEGER,[seed] INTEGER,[random] INTEGER,
            [date] INTEGER,[state] INTEGER,[scorehash] TEXT)
            """;

    public static void main(String[] args) throws Exception {
        verifyPlayerConfigRoundTrip();
        verifyWriteReplayLog();
        verifyScoredatalogSchemaCompatibility();
        verifyMusicResultPersistence();
        verifyRetryResetsStaleKeyinput();
        verifyLauncherResourcesAndFxml();
        System.out.println("ReplayLogPersistenceTest passed (config, replaylog paths/collisions/guards, DB compatibility, MusicResult wiring and UI resources)");
    }

    private static void verifyPlayerConfigRoundTrip() {
        var json = new Json();
        var defaults = new PlayerConfig();
        check(!defaults.isSaveReplayLog(), "saveReplayLog defaults to false");

        var legacy = json.fromJson(PlayerConfig.class, "{}");
        legacy.validate();
        check(!legacy.isSaveReplayLog(), "Legacy config JSON defaults saveReplayLog to false");

        defaults.setSaveReplayLog(true);
        var enabled = json.fromJson(PlayerConfig.class, json.toJson(defaults));
        enabled.validate();
        check(enabled.isSaveReplayLog(), "saveReplayLog=true survives JSON round-trip");

        enabled.setSaveReplayLog(false);
        var disabled = json.fromJson(PlayerConfig.class, json.toJson(enabled));
        disabled.validate();
        check(!disabled.isSaveReplayLog(), "saveReplayLog=false survives JSON round-trip");
    }

    private static void verifyWriteReplayLog() throws Exception {
        var root = Files.createTempDirectory("replay-log-writer-");
        try {
            var config = new Config();
            config.setPlayerpath(root.toString());
            config.setPlayername("test");
            Path profileDir = root.resolve("test");
            Files.createDirectories(profileDir);
            var data = new PlayDataAccessor(config);
            var model = decodeChart("writer.bme");
            String sha = model.getSHA256();

            var replaysField = PlayDataAccessor.class.getDeclaredField("replays");
            replaysField.setAccessible(true);
            Object replays = replaysField.get(data);
            Method writeMethod = replays.getClass().getDeclaredMethod("writeLog", ReplayData.class, ZoneId.class);
            writeMethod.setAccessible(true);
            Method readMethod = replays.getClass().getDeclaredMethod("readFile", Path.class, Class.class);
            readMethod.setAccessible(true);

            // 2026-12-15T18:30:00Z -> 2026-12-16 03:30:00 in Asia/Tokyo (+09:00)
            long epoch = Instant.parse("2026-12-15T18:30:00Z").getEpochSecond();
            ZoneId tokyo = ZoneId.of("Asia/Tokyo");
            ZonedDateTime expectedZdt = Instant.ofEpochSecond(epoch).atZone(tokyo);
            String expectedMonth = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT).format(expectedZdt);
            String expectedDay = DateTimeFormatter.ofPattern("dd", Locale.ROOT).format(expectedZdt);
            String expectedTs = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT).format(expectedZdt);
            String expectedPrefix = "replaylog/" + expectedMonth + "/" + expectedDay + "/" + expectedTs;

            var replay = sampleReplay(sha, epoch, 1, 777);
            String firstPath = (String) writeMethod.invoke(replays, replay, tokyo);
            check((expectedPrefix + ".brd").equals(firstPath), "Expected replaylog path: " + firstPath);
            Path firstFile = profileDir.resolve(firstPath);
            check(Files.isRegularFile(firstFile), "Saved replay file exists");

            var restored = (ReplayData) readMethod.invoke(null, firstFile, ReplayData.class);
            check(restored != null && restored.validate(), "Saved replay validates cleanly");
            check(restored.sha256.equals(sha) && restored.date == epoch
                    && restored.randomoption == 1 && restored.randomoptionseed == 777
                    && restored.gauge == AbstractGrooveGauge.HARD && restored.keylog.length == 2,
                    "Saved replay retains keylog and metadata");

            // Same timestamp must collide-suffix instead of overwriting (both shrunk and fresh ReplayData).
            String secondPath = (String) writeMethod.invoke(replays, replay, tokyo);
            check((expectedPrefix + "_1.brd").equals(secondPath), "Second collision uses _1: " + secondPath);
            var freshSecond = sampleReplay(sha, epoch, 2, 888);
            String thirdPath = (String) writeMethod.invoke(replays, freshSecond, tokyo);
            check((expectedPrefix + "_2.brd").equals(thirdPath), "Third collision uses _2: " + thirdPath);
            check(Files.isRegularFile(profileDir.resolve(secondPath)) && Files.isRegularFile(profileDir.resolve(thirdPath)),
                    "Collision files both exist");
            var restoredFirst = (ReplayData) readMethod.invoke(null, firstFile, ReplayData.class);
            var restoredThird = (ReplayData) readMethod.invoke(null, profileDir.resolve(thirdPath), ReplayData.class);
            check(restoredFirst != null && restoredFirst.validate() && restoredFirst.randomoptionseed == 777,
                    "Original file was not overwritten");
            check(restoredThird != null && restoredThird.validate() && restoredThird.randomoptionseed == 888,
                    "Collision file keeps its own metadata");

            // Empty input guard.
            var empty = new ReplayData();
            empty.sha256 = sha;
            empty.date = epoch;
            check(writeMethod.invoke(replays, empty, tokyo) == null, "Empty keylog is skipped");
            check(countBrdFiles(profileDir.resolve("replaylog")) == 3, "Empty input creates no file");

            // PreviewGuard blocks writes.
            var sandbox = new PreviewSandbox();
            var guarded = sampleReplay(sha, epoch + 10, 0, 111);
            String blockedPath = PreviewGuard.call(sandbox, () -> {
                try {
                    return (String) writeMethod.invoke(replays, guarded, tokyo);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            check(blockedPath == null && sandbox.blockedCount("replay write") == 1,
                    "PreviewGuard blocks replaylog write");
            check(countBrdFiles(profileDir.resolve("replaylog")) == 3, "PreviewGuard creates no file");

            // Idempotency with existing 4-slot wrireReplayData on the same ReplayData.
            var dual = sampleReplay(sha, epoch + 20, 0, 999);
            String logPath = (String) writeMethod.invoke(replays, dual, tokyo);
            check(logPath != null && data.wrireReplayData(dual, model, 0, 0),
                    "4-slot replay write succeeds after writeReplayLog on same ReplayData");
            var slotReplay = data.readReplayData(model, 0, 0);
            var logReplay = (ReplayData) readMethod.invoke(null, profileDir.resolve(logPath), ReplayData.class);
            check(slotReplay != null && slotReplay.keylog.length == 2
                    && logReplay != null && logReplay.validate() && logReplay.keylog.length == 2,
                    "Both history and 4-slot .brd files remain valid");
        } finally {
            deleteRecursively(root);
        }
    }

    private static void verifyScoredatalogSchemaCompatibility() throws Exception {
        var root = Files.createTempDirectory("scoredatalog-compat-");
        try {
            Path dbPath = root.resolve("scoredatalog.db");
            String sha = "a".repeat(64);
            try (var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
                 var stmt = conn.createStatement()) {
                stmt.execute(LEGACY_SCOREDATALOG_DDL);
                stmt.execute("""
                        INSERT INTO scoredatalog (sha256, mode, clear, epg, lpg, egr, lgr, egd, lgd,
                        ebd, lbd, epr, lpr, ems, lms, notes, combo, minbp, avgjudge, playcount, clearcount,
                        trophy, ghost, option, seed, random, date, state, scorehash)
                        VALUES ('%s', 0, 5, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 10, 10, 0, 1000, 1, 1, '', '', 0, 1, 0, 1700000000, 0, 'legacyhash')
                        """.formatted(sha));
            }

            var accessor = new ScoreDataLogDatabaseAccessor(dbPath.toString());
            boolean hasReplayFileColumn = false;
            try (var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
                 var rs = conn.createStatement().executeQuery("PRAGMA table_info('scoredatalog')")) {
                while (rs.next()) {
                    if ("replay_file".equals(rs.getString("name"))) {
                        hasReplayFileColumn = true;
                        check(rs.getInt("notnull") == 0, "replay_file must be nullable for 0.8.9 forward compatibility");
                    }
                }
            }
            check(hasReplayFileColumn, "Legacy scoredatalog.db gains replay_file column via ALTER TABLE");

            var newScore = score(decodeChart("compat.bme"), 2, 0, BMSPlayerRule.Beatoraja_7);
            String rel = "replaylog/2026-12/16/20261216_033000.brd";
            newScore.setReplayFile(rel);
            newScore.setDate(1797391800L);
            accessor.setScoreDataLog(newScore);

            // Simulate an older 0.8.9 client inserting only the original 29 columns into the migrated DB.
            try (var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
                 var stmt = conn.createStatement()) {
                stmt.execute("""
                        INSERT INTO scoredatalog (sha256, mode, clear, epg, lpg, egr, lgr, egd, lgd,
                        ebd, lbd, epr, lpr, ems, lms, notes, combo, minbp, avgjudge, playcount, clearcount,
                        trophy, ghost, option, seed, random, date, state, scorehash)
                        VALUES ('%s', 0, 4, 8, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 10, 10, 0, 1500, 2, 2, '', '', 0, 2, 0, 1797391900, 0, 'oldclient')
                        """.formatted(sha));
                try (var rows = stmt.executeQuery("SELECT scorehash, replay_file FROM scoredatalog ORDER BY rowid")) {
                    check(rows.next() && "legacyhash".equals(rows.getString(1)) && rows.getString(2) == null,
                            "Legacy row has NULL replay_file");
                    check(rows.next() && rel.equals(rows.getString(2)),
                            "New row persists replay_file");
                    check(rows.next() && "oldclient".equals(rows.getString(1)) && rows.getString(2) == null,
                            "0.8.9-style 29-column INSERT succeeds on migrated DB with NULL replay_file");
                    check(!rows.next(), "Expected exactly 3 rows");
                }
            }
        } finally {
            deleteRecursively(root);
        }
    }

    private static void verifyMusicResultPersistence() throws Exception {
        var model = decodeChart("music-result.bme");
        Method updateScoreDb = MusicResult.class.getDeclaredMethod("updateScoreDatabase");
        updateScoreDb.setAccessible(true);

        // A: saveReplayLog=true normal play -> saved + written to scoredatalog.db.
        runMusicResultCase("normal-on", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.PLAY, true, ClearType.Normal, BMSPlayerRule.Beatoraja_7);
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            String rel = resource.getScoreData().getReplayFile();
            check(rel != null && rel.matches("replaylog/\\d{4}-\\d{2}/\\d{2}/\\d{8}_\\d{6}(_\\d+)?\\.brd"),
                    "Normal play records relative replay path: " + rel);
            check(Files.isRegularFile(dir.resolve("test").resolve(rel)), "Saved .brd exists");
            check(readReplayFiles(dir.resolve("test/scoredatalog.db")).equals(List.of(rel)),
                    "scoredatalog.db contains exact replay_file");
            check(countBrdFiles(dir.resolve("test/replaylog")) == 1, "Exactly 1 replaylog file");
        });

        // B: saveReplayLog=false -> not saved, scoredatalog.db has NULL.
        runMusicResultCase("normal-off", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, false, BMSPlayerMode.PLAY, true, ClearType.Normal, BMSPlayerRule.Beatoraja_7);
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            check(resource.getScoreData().getReplayFile() == null, "Disabled setting leaves replayFile null");
            check(readReplayFiles(dir.resolve("test/scoredatalog.db")).equals(Collections.singletonList(null)),
                    "scoredatalog.db has NULL replay_file when disabled");
            check(countBrdFiles(dir.resolve("test/replaylog")) == 0, "No replaylog file created when disabled");
        });

        // C: assist play (updateScore=false) with saveReplayLog=true -> saved & recorded.
        runMusicResultCase("assist-on", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.PLAY, false, ClearType.LightAssistEasy, BMSPlayerRule.Beatoraja_7);
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            String rel = resource.getScoreData().getReplayFile();
            check(rel != null && Files.isRegularFile(dir.resolve("test").resolve(rel)),
                    "Assist play still saves replaylog .brd");
            check(readReplayFiles(dir.resolve("test/scoredatalog.db")).equals(List.of(rel)),
                    "Assist play records replay_file in scoredatalog.db");
        });

        // D: course mode stage -> saved as single-song .brd & recorded in scoredatalog.db.
        runMusicResultCase("course-stage", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.PLAY, true, ClearType.Normal, BMSPlayerRule.Beatoraja_7);
            resource.setCourseBMSModels(new BMSModel[] { model, model });
            var gauges = new FloatArray[resource.getGrooveGauge().getGaugeTypeLength()];
            for (int i = 0; i < gauges.length; i++) gauges[i] = FloatArray.with(80f);
            resource.setGauge(gauges);
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            String rel = resource.getScoreData().getReplayFile();
            check(rel != null && Files.isRegularFile(dir.resolve("test").resolve(rel)),
                    "Course stage saves replaylog .brd");
            check(readReplayFiles(dir.resolve("test/scoredatalog.db")).equals(List.of(rel)),
                    "Course stage records replay_file in scoredatalog.db");
        });

        // E: BATTLE -> not saved.
        runMusicResultCase("battle", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.PLAY, false, ClearType.LightAssistEasy, BMSPlayerRule.Beatoraja_7);
            new KeyModeConvert.Setting(KeyModeConvert.BATTLE, 3, 0, 0).writeTo(resource.getReplayData());
            var result = newResult(resource, data);
            check(result.isBattleResult(), "Fixture represents BATTLE result");
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            check(resource.getScoreData().getReplayFile() == null, "BATTLE does not set replayFile");
            check(countBrdFiles(dir.resolve("test/replaylog")) == 0, "BATTLE creates no replaylog file");
        });

        // F: REPLAY mode -> not saved.
        runMusicResultCase("replay-mode", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.REPLAY_1, true, ClearType.Normal, BMSPlayerRule.Beatoraja_7);
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            check(resource.getScoreData().getReplayFile() == null, "REPLAY playback does not set replayFile");
            check(countBrdFiles(dir.resolve("test/replaylog")) == 0, "REPLAY playback creates no replaylog file");
        });

        // G: Non-standard primary rule (ANGOLMOIS) + concurrent BEATORAJA -> 1 .brd, both DBs get same replay_file.
        runMusicResultCase("primary-angolmois", dir -> {
            var data = createData(dir);
            var resource = newResultResource(model, true, BMSPlayerMode.PLAY, true, ClearType.Normal, BMSPlayerRule.Angolmois);
            var primary = resource.getScoreData();
            primary.setNativeScore(700);
            primary.setNativeMaxScore(750);
            resource.setPrimaryScoringSelection(new PrimaryScoringSelection(
                    SecondaryScoringRule.ANGOLMOIS, SecondaryScoringRule.ANGOLMOIS, ""));
            var standard = score(model, 1, 1, BMSPlayerRule.Beatoraja_7);
            var standardGauge = new FloatArray[] { new FloatArray(), new FloatArray(), FloatArray.with(80f) };
            resource.setAlternateResultScores(List.of(new PlayerResource.AlternateResultScore(
                    "beatoraja", "beatoraja", standard, null,
                    new PlayerResource.GaugeHistory(null, standardGauge, null, 0), true)));
            var result = newResult(resource, data);
            result.saveReplayLog();
            updateScoreDb.invoke(result);
            String rel = primary.getReplayFile();
            check(rel != null && Files.isRegularFile(dir.resolve("test").resolve(rel)),
                    "Primary Angolmois play saves replaylog .brd");
            check(countBrdFiles(dir.resolve("test/replaylog")) == 1,
                    "Primary Angolmois + alternate beatoraja saves only 1 .brd file");
            check(readReplayFiles(dir.resolve("test/scoredatalog_angolmois.db")).equals(List.of(rel)),
                    "scoredatalog_angolmois.db records replay_file");
            check(readReplayFiles(dir.resolve("test/scoredatalog.db")).equals(List.of(rel)),
                    "Canonical scoredatalog.db also records the same replay_file");
        });
    }

    private static void verifyRetryResetsStaleKeyinput() throws Exception {
        var model = decodeChart("retry-reset.bme");
        var parameters = BMSPlayerRule.ChartParameters.fromBms(model);
        BMSPlayerRule.validate(model);

        Class<?> fixtureClass = Class.forName("bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest$Fixture");
        var fixtureCtor = fixtureClass.getDeclaredConstructor(BMSModel.class, boolean.class, BMSPlayerRule.class,
                BMSPlayerRule.ChartParameters.class, int.class);
        fixtureCtor.setAccessible(true);
        Object fixture = fixtureCtor.newInstance(
                model, true, BMSPlayerRule.Beatoraja_7, parameters, AbstractGrooveGauge.NORMAL);

        var playerField = fixtureClass.getDeclaredField("player");
        playerField.setAccessible(true);
        var player = (BMSPlayer) playerField.get(fixture);
        var judgeField = fixtureClass.getDeclaredField("judge");
        judgeField.setAccessible(true);
        var judge = (AbstractJudgeManager) judgeField.get(fixture);
        var gaugeField = fixtureClass.getDeclaredField("gauge");
        gaugeField.setAccessible(true);
        var gauge = (AbstractGrooveGauge) gaugeField.get(fixture);
        var inputField = fixtureClass.getDeclaredField("input");
        inputField.setAccessible(true);
        var input = (bms.player.beatoraja.input.BMSPlayerInputProcessor) inputField.get(fixture);
        var resourceField = fixtureClass.getDeclaredField("resource");
        resourceField.setAccessible(true);
        var resource = (PlayerResource) resourceField.get(fixture);

        Class<?> trackerClass = Class.forName("bms.player.beatoraja.play.BMSPlayer$PlayTimeTracker");
        var trackerCtor = trackerClass.getDeclaredConstructor();
        trackerCtor.setAccessible(true);

        set(player, BMSPlayer.class, "model", model);
        set(player, BMSPlayer.class, "players",
                new BMSPlayer.PlayerProperty[] { new BMSPlayer.PlayerProperty(null, judge, gauge, null) });
        set(player, BMSPlayer.class, "playTimeTracker", trackerCtor.newInstance());
        set(player, BMSPlayer.class, "playinfo", new ReplayData());
        set(player, BMSPlayer.class, "state", BMSPlayer.STATE_FINISHED);
        set(player.getSkin(), Skin.class, "header", new SkinHeader());

        var reusedReplay = new ReplayData();
        reusedReplay.keyinput = "stale-from-previous-play";
        set(resource, PlayerResource.class, "replay", reusedReplay);
        set(resource, PlayerResource.class, "model", model);
        resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());

        input.setKeyState(6, true, 2_000_000);
        judge.update(2_000_001);
        var score = player.createScoreData();
        check(score != null, "Retry play produced a valid score");
        check(reusedReplay.keyinput == null, "createScoreData clears stale keyinput even when keylog is empty");
        check(reusedReplay.keylog != null && reusedReplay.keylog.length == 0,
                "createScoreData replaces keylog with the empty new log");

        Method keyChanged = bms.player.beatoraja.input.BMSPlayerInputProcessor.class
                .getDeclaredMethod("keyChanged", bms.player.beatoraja.input.BMSPlayerInputDevice.class,
                        long.class, int.class, boolean.class);
        keyChanged.setAccessible(true);
        keyChanged.invoke(input, null, 2_000_000L, 5, true);
        reusedReplay.keyinput = "stale-from-previous-play";
        score = player.createScoreData();
        check(score != null && reusedReplay.keyinput == null,
                "createScoreData clears stale keyinput when new keylog is recorded");
        check(reusedReplay.keylog != null && reusedReplay.keylog.length == 1
                && reusedReplay.keylog[0].getKeycode() == 5,
                "createScoreData replaces keylog with the new play's input");
    }

    private static void verifyLauncherResourcesAndFxml() throws Exception {
        for (Locale locale : new Locale[] { Locale.ROOT, Locale.JAPAN }) {
            var bundle = ResourceBundle.getBundle("resources.UIResources", locale);
            String group = bundle.getString("OPTIONS_REPLAY");
            String label = bundle.getString("SAVE_REPLAY_LOG");
            String tooltip = bundle.getString("SAVE_REPLAY_LOG_TOOLTIP");
            check(!group.isBlank() && !label.isBlank() && !tooltip.isBlank(),
                    "Launcher resource strings exist for " + locale);
        }
        try (var fxml = PlayConfigurationView.class.getResourceAsStream("PlayConfigurationView.fxml")) {
            check(fxml != null, "PlayConfigurationView.fxml is present on classpath");
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(fxml);
            var checkboxes = doc.getElementsByTagName("CheckBox");
            org.w3c.dom.Node saveReplayNode = null;
            for (int i = 0; i < checkboxes.getLength(); i++) {
                var attrs = checkboxes.item(i).getAttributes();
                var fxId = attrs.getNamedItem("fx:id");
                if (fxId != null && "saveReplayLog".equals(fxId.getNodeValue())) {
                    saveReplayNode = checkboxes.item(i);
                    var text = attrs.getNamedItem("text");
                    check(text != null && "%SAVE_REPLAY_LOG".equals(text.getNodeValue()),
                            "saveReplayLog CheckBox uses %SAVE_REPLAY_LOG");
                }
            }
            check(saveReplayNode != null, "PlayConfigurationView.fxml defines CheckBox fx:id=\"saveReplayLog\"");
            var groupChildren = ((org.w3c.dom.Element) saveReplayNode.getParentNode()).getChildNodes();
            boolean hasGroupLabel = false;
            boolean hasAutoSave1 = false;
            for (int i = 0; i < groupChildren.getLength(); i++) {
                if (groupChildren.item(i) instanceof org.w3c.dom.Element el) {
                    if ("Label".equals(el.getTagName()) && "%OPTIONS_REPLAY".equals(el.getAttribute("text"))) {
                        hasGroupLabel = true;
                    }
                    if ("ComboBox".equals(el.getTagName()) && "autosavereplay1".equals(el.getAttribute("fx:id"))) {
                        hasAutoSave1 = true;
                    }
                }
            }
            check(hasGroupLabel && hasAutoSave1,
                    "Replay settings are grouped under %OPTIONS_REPLAY with autosavereplay1 and saveReplayLog");
        }
    }

    @FunctionalInterface
    private interface CaseRunner {
        void run(Path root) throws Exception;
    }

    private static void runMusicResultCase(String name, CaseRunner action) throws Exception {
        var dir = Files.createTempDirectory("replay-log-" + name + "-");
        try {
            Files.createDirectories(dir.resolve("test"));
            action.run(dir);
        } finally {
            deleteRecursively(dir);
        }
    }

    private static PlayDataAccessor createData(Path dir) throws Exception {
        var config = new Config();
        config.setPlayerpath(dir.toString());
        config.setPlayername("test");
        return new PlayDataAccessor(config);
    }

    private static PlayerResource newResultResource(BMSModel model, boolean saveReplayLog, BMSPlayerMode mode,
            boolean updateScore, ClearType clear, BMSPlayerRule rule) throws Exception {
        var resource = KeyboardQueueTestSupport.allocate(PlayerResource.class);
        var pconfig = new PlayerConfig();
        pconfig.setSaveReplayLog(saveReplayLog);
        set(resource, PlayerResource.class, "model", model);
        set(resource, PlayerResource.class, "pconfig", pconfig);
        resource.setPlayMode(mode);
        resource.setUpdateScore(updateScore);
        resource.setScoreData(score(model, 2, 0, rule, clear));
        resource.setReplayData(sampleReplay(model.getSHA256(), 1797391800L, 0, 123));
        resource.setGrooveGauge(new GrooveGauge(model, AbstractGrooveGauge.NORMAL, GaugeProperty.SEVENKEYS));
        resource.setPrimaryScoringSelection(PrimaryScoringSelection.standard());
        return resource;
    }

    private static MusicResult newResult(PlayerResource resource, PlayDataAccessor data) throws Exception {
        var main = KeyboardQueueTestSupport.allocate(MainController.class);
        set(main, MainController.class, "resource", resource);
        set(main, MainController.class, "playdata", data);
        set(main, MainController.class, "player", resource.getPlayerConfig());
        return new MusicResult(main);
    }

    private static List<String> readReplayFiles(Path dbPath) throws Exception {
        var results = new ArrayList<String>();
        try (var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
             var rows = conn.createStatement().executeQuery("SELECT replay_file FROM scoredatalog ORDER BY rowid")) {
            while (rows.next()) {
                results.add(rows.getString(1));
            }
        }
        return results;
    }

    private static long countBrdFiles(Path dir) throws IOException {
        if (!Files.exists(dir)) return 0;
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".brd")).count();
        }
    }

    private static BMSModel decodeChart(String name) {
        return new BMSDecoder().decode(
                ("#PLAYER 1\n#BPM 120\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#00119:01\n#00219:01\n")
                        .getBytes(StandardCharsets.UTF_8),
                name, false, new int[0]);
    }

    private static ReplayData sampleReplay(String sha256, long date, int randomOption, long seed) {
        var replay = new ReplayData();
        replay.player = "test";
        replay.sha256 = sha256;
        replay.date = date;
        replay.gauge = AbstractGrooveGauge.HARD;
        replay.randomoption = randomOption;
        replay.randomoptionseed = seed;
        replay.keylog = new KeyInputLog[] { new KeyInputLog(1000, 0, true), new KeyInputLog(1100, 0, false) };
        return replay;
    }

    private static ScoreData score(BMSModel model, int pg, int gr, BMSPlayerRule rule) {
        return score(model, pg, gr, rule, ClearType.Normal);
    }

    private static ScoreData score(BMSModel model, int pg, int gr, BMSPlayerRule rule, ClearType clear) {
        var score = new ScoreData(model.getMode());
        score.setSha256(model.getSHA256());
        score.setNotes(2);
        score.setPassnotes(2);
        score.setEpg(pg);
        score.setEgr(gr);
        score.setCombo(2);
        score.setMinbp(0);
        score.setClear(clear.id);
        score.setGauge(AbstractGrooveGauge.NORMAL);
        score.setRule(rule);
        return score;
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

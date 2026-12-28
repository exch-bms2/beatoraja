package bms.player.beatoraja.launcher;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.IRConfig;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.controller.ControllerBackend;
import bms.player.beatoraja.song.SongUpdateTask;
import bms.player.beatoraja.tool.PreviewSetting;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import javafx.event.ActionEvent;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** Real FXML injection and per-mode commits, run on the launcher smoke test's JavaFX thread. */
public final class PlayConfigurationViewTest {
    public static void verify() throws Exception {
        for (Locale locale : new Locale[]{Locale.ROOT, Locale.JAPAN}) {
            verifyCrashDialog(ResourceBundle.getBundle("resources.UIResources", locale));
            var view = new PlayConfigurationView() {
                @Override public void initialize(URL location, ResourceBundle resources) {
                    // This fixture only edits play settings, without loading players or checking versions online.
                    initSecondaryScoringRules(resources);
                }
            };
            var loader = new FXMLLoader(PlayConfigurationView.class.getResource("PlayConfigurationView.fxml"),
                    ResourceBundle.getBundle("resources.UIResources", locale));
            loader.setControllerFactory(type -> {
                if (type == PlayConfigurationView.class) return view;
                try { return type.getDeclaredConstructor().newInstance(); }
                catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
            });
            loader.load();
            if (!(loader.getNamespace().get("discordWebhookController") instanceof DiscordConfigurationView))
                throw new AssertionError("Discord Webhook settings missing from launcher");
            var external = (TabPane) loader.getNamespace().get("externalToolsTabs");
            if (!external.getTabs().stream().map(Tab::getText).toList().equals(List.of("OBS", "Discord", "Stream",
                    ResourceBundle.getBundle("resources.UIResources", locale).getString("TOOL_PLUGINS"))))
                throw new AssertionError("External tools must be grouped in their own tabs");
            verifyDiscordWebhookSettings(locale);
            verifySongUpdatePanel(loader);
            verifyDownloaderSelection(loader, locale);
            verifyReviewSyncSettings(locale);
            var player = new PlayerConfig();
            var field = PlayConfigurationView.class.getDeclaredField("player");
            field.setAccessible(true); field.set(view, player);
            verifyControllerBackendSwitch(view, loader, player);
            verifySecondaryScoring(view, loader, player, locale);
            verifyReplayLogSetting(view, loader, player, locale);
            verifyKeyModeConvertNames(loader, locale);
            var option = (CheckBox) loader.getNamespace().get("analogScratchHispeed");
            if (option == null || option.getText().contains("%") || option.getTooltip().getText().isBlank())
                throw new AssertionError("Localized checkbox and tooltip missing: " + locale);
            @SuppressWarnings("unchecked")
            var modes = (ComboBox<Object>) loader.getNamespace().get("playconfig");
            Object[] values = Class.forName(PlayConfigurationView.class.getName() + "$PlayMode").getEnumConstants();
            modes.getItems().setAll(values);
            Object seven = null, fourteen = null;
            for (Object value : values) {
                if (((Enum<?>) value).name().equals("BEAT_7K")) seven = value;
                if (((Enum<?>) value).name().equals("BEAT_14K")) fourteen = value;
            }
            if (seven == null || fourteen == null) throw new AssertionError("Missing play modes");
            modes.setValue(seven);
            modes.fireEvent(new ActionEvent());
            if (option.isSelected()) throw new AssertionError("Default must retain cover controls");
            option.setSelected(true); modes.setValue(fourteen);
            modes.fireEvent(new ActionEvent());
            if (!player.getMode7().getPlayconfig().isAnalogScratchHispeed() || option.isSelected())
                throw new AssertionError("Mode change must save 7K and restore the 14K setting");
            modes.setValue(seven);
            modes.fireEvent(new ActionEvent());
            if (!option.isSelected()) throw new AssertionError("Saved selection was not restored");
            option.setSelected(false); view.updatePlayConfig();
            if (player.getMode7().getPlayconfig().isAnalogScratchHispeed())
                throw new AssertionError("Explicitly selecting existing cover controls must persist");
        }
        System.out.println("PlayConfigurationViewTest passed (real FXML, English/Japanese, mode-specific checkbox save/restore)");
    }

    /** The one-player and the two-player battle must be told apart by name and explanation. */
    private static void verifyKeyModeConvertNames(FXMLLoader loader, Locale locale) {
        var names = List.of(PlayConfigurationView.KEY_MODE_CONVERT_NAMES);
        var converts = bms.player.beatoraja.pattern.KeyModeConvert.values();
        if (names.size() != converts.length
                || !names.get(bms.player.beatoraja.pattern.KeyModeConvert.DOUBLE_MIRROR.id()).equals("DOUBLE BATTLE")
                || !names.get(bms.player.beatoraja.pattern.KeyModeConvert.BATTLE.id()).equals("BATTLE"))
            throw new AssertionError("Key mode convert names must follow the enum: " + names);
        var help = ((ComboBox<?>) loader.getNamespace().get("keymodeconvert")).getTooltip().getText();
        if (!help.lines().map(line -> line.split(":")[0]).toList().equals(names.subList(1, names.size())))
            throw new AssertionError("Each conversion needs its own explanation: " + locale + " " + help);
        if (((ComboBox<?>) loader.getNamespace().get("doublemirrorscratch")).getTooltip().getText().contains("%"))
            throw new AssertionError("Scratch explanation missing: " + locale);
    }

    /** Song loading reports inside the window, which stays usable, and unfinished updates go to the game. */
    private static void verifyCrashDialog(ResourceBundle bundle) {
        var owner = new javafx.stage.Stage();
        var preview = new java.util.concurrent.atomic.AtomicReference<String>();
        boolean implicitExit = javafx.application.Platform.isImplicitExit();
        javafx.application.Platform.setImplicitExit(false);
        try {
            javafx.application.Platform.runLater(() -> {
                for (var window : List.copyOf(javafx.stage.Window.getWindows())) {
                    if (window instanceof javafx.stage.Stage dialog
                            && bundle.getString("CRASH_REPORT").equals(dialog.getTitle())) {
                        try {
                            var area = (javafx.scene.control.TextArea) dialog.getScene().lookup(".text-area");
                            var send = (javafx.scene.control.Button) dialog.getScene().lookup("#sendCrashReport");
                            if (area != null && area.isEditable() && send != null && !send.isDisabled()
                                    && send.getText().equals(bundle.getString("CRASH_SEND"))) preview.set(area.getText());
                        } finally {
                            dialog.close();
                        }
                    }
                }
            });
            CrashReportDialog.show(owner, bundle, "PortAudio initialize\n");
            if (preview.get() == null || !preview.get().contains("PortAudio initialize"))
                throw new AssertionError("Missing editable crash preview");
        } finally {
            javafx.application.Platform.setImplicitExit(implicitExit);
        }
    }

    private static void verifySongUpdatePanel(FXMLLoader loader) {
        var panel = (javafx.scene.layout.HBox) loader.getNamespace().get("songUpdatePanel");
        if (panel == null || panel.isVisible() || panel.isManaged()
                || !(loader.getNamespace().get("songUpdateProgress") instanceof javafx.scene.control.ProgressBar)
                || !(loader.getNamespace().get("songUpdateStatus") instanceof Label)
                || ((javafx.scene.control.Button) loader.getNamespace().get("songUpdateCancel")).getText().contains("%"))
            throw new AssertionError("Song update panel must exist, localized and hidden while idle");
        var diff = new SongUpdateTask("songs", new String[]{"songs"}, SongUpdateTask.DIFFERENTIAL, () -> false);
        var rebuild = new SongUpdateTask(null, new String[]{"songs"}, 1234, () -> false);
        if (PlayConfigurationView.songUpdateText(diff).isBlank()) throw new AssertionError("Progress text");
        if (!List.of(PlayConfigurationView.gameArguments(false, List.of())).equals(List.of("-s"))
                || !List.of(PlayConfigurationView.gameArguments(true, List.of())).equals(List.of("-s", "--song-updated"))
                || !List.of(PlayConfigurationView.gameArguments(false, List.of(diff)))
                        .equals(List.of("-s", "--song-updated", "--continue-song-update=0"))
                || !List.of(PlayConfigurationView.gameArguments(false, List.of(diff, rebuild)))
                        .equals(List.of("-s", "--song-updated", "--continue-song-update=1234")))
            throw new AssertionError("Unfinished song updates must be passed to the game");
    }

    private static void verifySecondaryScoring(PlayConfigurationView view, FXMLLoader loader,
                                               PlayerConfig player, Locale locale) {
        var group = (VBox) loader.getNamespace().get("secondaryScoringRules");
        var section = (VBox) group.getParent();
        var tabContent = (VBox) section.getParent();
        var mode = (ComboBox<?>) loader.getNamespace().get("playconfig");
        var bundle = loader.getResources();
        if (tabContent.getChildren().indexOf(section) >= tabContent.getChildren().indexOf(mode.getParent())
                || !((Label) section.getChildren().get(0)).getText().equals(bundle.getString("PRIMARY_SCORING"))
                || !(section.getChildren().get(1) instanceof ComboBox<?>)
                || !group.getChildren().stream().map(javafx.scene.Node::getId).toList().equals(
                        java.util.Arrays.stream(bms.player.beatoraja.play.SecondaryScoringRule.values())
                                .filter(rule -> rule != bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA)
                                .map(rule -> "secondaryScoring-" + rule.id()).toList()))
            throw new AssertionError("Scoring settings must list the supported secondary rules: " + locale);
        var lr2 = (CheckBox) group.getChildren().get(0);
        var bemuse = (CheckBox) group.getChildren().get(3);
        var angolmois = (CheckBox) group.lookup("#secondaryScoring-angolmois");
        if (angolmois == null || !angolmois.getText().contains("1 ms"))
            throw new AssertionError("Angolmois frame period must be visible: " + locale);
        view.updateSecondaryScoring(player);
        if (group.getChildren().stream().anyMatch(node -> ((CheckBox) node).isSelected()))
            throw new AssertionError("All secondary rules are opt-in");
        lr2.setSelected(true);
        bemuse.setSelected(true);
        angolmois.setSelected(true);
        view.commitSecondaryScoring(player);
        if (!List.of(player.getSecondaryScoringRuleIds()).equals(List.of("lr2", "bemuse", "angolmois"))) throw new AssertionError("Store stable IDs");
        view.updateSecondaryScoring(new PlayerConfig());
        if (lr2.isSelected()) throw new AssertionError("Switching profiles must not inherit a previous selection");
        view.updateSecondaryScoring(player);
        if (!lr2.isSelected() || !bemuse.isSelected() || !angolmois.isSelected()) throw new AssertionError("Restore the player's selections");
        lr2.setSelected(false);
        bemuse.setSelected(false);
        angolmois.setSelected(false);
        view.commitSecondaryScoring(player);
        if (player.getSecondaryScoringRuleIds().length != 0) throw new AssertionError("Unchecking turns off secondary scoring");
        @SuppressWarnings("unchecked")
        var primary = (ComboBox<bms.player.beatoraja.play.SecondaryScoringRule>) loader.getNamespace().get("primaryScoringRule");
        if (!primary.getItems().equals(List.of(
                bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA,
                bms.player.beatoraja.play.SecondaryScoringRule.LR2,
                bms.player.beatoraja.play.SecondaryScoringRule.PULSUS,
                bms.player.beatoraja.play.SecondaryScoringRule.ANGOLMOIS)))
            throw new AssertionError("Primary choices must exclude timing-only comparisons: " + locale);
        for (var comparison : List.of(bms.player.beatoraja.play.SecondaryScoringRule.RAINDROP,
                bms.player.beatoraja.play.SecondaryScoringRule.BEMUSE)) {
            var checkbox = (CheckBox) group.lookup("#secondaryScoring-" + comparison.id());
            String description = locale.equals(Locale.JAPAN) ? "判定幅比較のみ" : "Timing window comparison only";
            if (checkbox == null || !checkbox.getText().contains(description))
                throw new AssertionError("Timing-only comparison must remain selectable and labeled: " + locale);
            checkbox.setSelected(true);
            view.commitSecondaryScoring(player);
            view.updateSecondaryScoring(player);
            if (!checkbox.isSelected() || !List.of(player.getSecondaryScoringRuleIds()).contains(comparison.id()))
                throw new AssertionError("Timing-only comparison must persist and restore");
        }
        if (primary.getValue() != bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA
                || group.lookup("#secondaryScoring-beatoraja") != null)
            throw new AssertionError("beatoraja defaults to primary and has no secondary checkbox");
        primary.setValue(bms.player.beatoraja.play.SecondaryScoringRule.ANGOLMOIS);
        if (group.lookup("#secondaryScoring-angolmois") != null
                || player.getPrimaryScoringRule(bms.model.Mode.BEAT_7K) != bms.player.beatoraja.play.SecondaryScoringRule.ANGOLMOIS)
            throw new AssertionError("Primary selection is persisted and excluded from additional scoring");
        view.updateSecondaryScoring(new PlayerConfig());
        if (primary.getValue() != bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA)
            throw new AssertionError("New profiles default to beatoraja");
        view.updateSecondaryScoring(player);
        if (primary.getValue() != bms.player.beatoraja.play.SecondaryScoringRule.ANGOLMOIS)
            throw new AssertionError("Restore configured primary");
        primary.setValue(bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA);
        for (var comparison : List.of(bms.player.beatoraja.play.SecondaryScoringRule.RAINDROP,
                bms.player.beatoraja.play.SecondaryScoringRule.BEMUSE)) {
            player.setPrimaryScoringRule(bms.model.Mode.BEAT_7K, comparison);
            view.updateSecondaryScoring(player);
            if (primary.getValue() != bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA
                    || player.getPrimaryScoringRule(bms.model.Mode.BEAT_7K) != bms.player.beatoraja.play.SecondaryScoringRule.BEATORAJA
                    || !((CheckBox) group.lookup("#secondaryScoring-" + comparison.id())).isSelected())
                throw new AssertionError("Legacy timing-only primary must normalize without losing comparison choices");
        }
    }

    private static void verifyControllerBackendSwitch(PlayConfigurationView view, FXMLLoader loader,
                                                      PlayerConfig player) throws Exception {
        var config = new Config();
        var field = PlayConfigurationView.class.getDeclaredField("config");
        field.setAccessible(true);
        field.set(view, config);
        var input = (InputConfigurationView) loader.getNamespace().get("inputController");
        input.update(player);
        var original = player.getMode7().getController();
        @SuppressWarnings("unchecked")
        var backend = (ComboBox<ControllerBackend>) loader.getNamespace().get("controllerBackend");
        backend.getItems().setAll(ControllerBackend.values());
        backend.setValue(ControllerBackend.SDL_ASYNC);
        backend.fireEvent(new ActionEvent());
        var sdl = player.getMode7().getController();
        if (config.getControllerBackend() != ControllerBackend.SDL_ASYNC || sdl == original)
            throw new AssertionError("Selecting SDL_ASYNC must switch the active binding bank");
        backend.setValue(ControllerBackend.SDL);
        backend.fireEvent(new ActionEvent());
        if (player.getMode7().getController() != sdl)
            throw new AssertionError("SDL and SDL_ASYNC must share their binding bank");
        backend.setValue(ControllerBackend.JINPUT);
        backend.fireEvent(new ActionEvent());
        if (player.getMode7().getController() != original)
            throw new AssertionError("Switching back must restore the original binding bank");
    }

    private static void verifyReviewSyncSettings(Locale locale) throws Exception {
        var loader = new FXMLLoader(IRConfigurationView.class.getResource("IRConfigurationView.fxml"),
                ResourceBundle.getBundle("resources.UIResources", locale));
        loader.load();
        IRConfigurationView view = loader.getController();
        var sync = (CheckBox) loader.getNamespace().get("syncReviewLevel");
        @SuppressWarnings("unchecked")
        var names = (ComboBox<String>) loader.getNamespace().get("irname");
        names.getItems().setAll("review-test-primary", "review-test-secondary");
        var player = new PlayerConfig();
        var primary = reviewAccount("review-test-primary");
        var secondary = reviewAccount("review-test-secondary");
        player.setIrconfig(new IRConfig[]{primary, secondary});
        view.update(player);
        if (sync.isSelected() || sync.isDisable() || sync.getText().contains("%"))
            throw new AssertionError("Primary review sync must be localized and opt-in");
        sync.setSelected(true);
        names.setValue(secondary.getIrname());
        view.updateIRConnection();
        if (sync.isDisable() || sync.isSelected())
            throw new AssertionError("Each connection has its own review sync setting, off by default");
        view.commit();
        if (!player.getIrconfig()[0].isSyncReviewLevel() || player.getIrconfig()[1].isSyncReviewLevel())
            throw new AssertionError("Review sync is stored on the connection it was selected for");

        var other = new PlayerConfig();
        other.setIrconfig(new IRConfig[]{reviewAccount(secondary.getIrname())});
        view.update(other);
        names.setValue(primary.getIrname());
        view.updateIRConnection();
        if (sync.isSelected()) throw new AssertionError("Review opt-in cannot carry over from another player");
    }

    private static IRConfig reviewAccount(String name) {
        var config = new IRConfig();
        config.setIrname(name);
        config.setUserid("fixture");
        return config;
    }

    /** The downloader choice keeps a configured but missing downloader visible instead of silently dropping it. */
    private static void verifyDownloaderSelection(FXMLLoader parent, Locale locale) throws Exception {
        if (!(parent.getNamespace().get("externalToolsController") instanceof ExternalToolsView))
            throw new AssertionError("Plugin settings missing from launcher");
        var resources = ResourceBundle.getBundle("resources.UIResources", locale);
        var loader = new FXMLLoader(ExternalToolsView.class.getResource("ExternalToolsView.fxml"),resources);
        loader.load();
        ExternalToolsView view = loader.getController();
        var fields = loader.getNamespace();
        @SuppressWarnings("unchecked")
        var downloader = (ComboBox<String>) fields.get("downloader");
        var open = (javafx.scene.control.Button) fields.get("openDownloader");
        if (fields.containsKey("allowDownload") || fields.containsKey("allowPreview"))
            throw new AssertionError("Unexpected permission control");
        var config = new Config();
        config.setDownloader("missing-downloader");
        var root = java.nio.file.Files.createTempDirectory("plugin-ui");
        try {
            view.update(config,root);
            if (!"missing-downloader".equals(downloader.getValue()) || !open.isDisable()
                    || !downloader.getConverter().toString("missing-downloader").contains(resources.getString("TOOL_MISSING")))
                throw new AssertionError("Missing plugin state: "+locale);
            config.setDownloader("");
            view.update(config,root);
            if (!"".equals(downloader.getValue())) throw new AssertionError("Disabled selection");
            var dir = java.nio.file.Files.createDirectories(root.resolve("tools/demo"));
            String os = bms.player.beatoraja.tool.ToolRegistry.currentOs();
            java.nio.file.Files.writeString(dir.resolve("tool.json"), """
                {"manifestVersion":1,"id":"demo","name":"Demo","version":"1","lifecycle":"persistent",
                 "capabilities":{"song.download":[1]},"rpc":{"protocol":[1],"command":{"%s":["java","-version"]}},
                 "gui":{"%s":["java","-version"]}}
                """.formatted(os,os));
            view.rescan();
            downloader.setValue("demo");
            view.commit(config);
            view.rescan();
            if (open.isDisable() || !"demo".equals(config.getDownloader()))
                throw new AssertionError("Selected downloader");
            downloader.setValue("");
            view.commit(config);
            if (!open.isDisable() || !config.getDownloader().isEmpty())
                throw new AssertionError("Cleared downloader");
            var brewer = java.nio.file.Files.createDirectories(root.resolve("tools/bmsbrewer"));
            java.nio.file.Files.writeString(brewer.resolve("tool.json"), """
                {"manifestVersion":1,"name":"BMSBrewer","version":"1","capabilities":{"preview.generate":[1]},
                 "gui":{"%1$s":["java","-version"]},
                 "rpc":{"protocol":[1],"command":{"%s":["java","-version"]}}}
                """.formatted(os));
            view.rescan();
            @SuppressWarnings("unchecked")
            var generator = (ComboBox<String>) fields.get("generator");
            if (!generator.getValue().isEmpty() || generator.getItems().contains("demo")
                    || downloader.getItems().contains("bmsbrewer")) throw new AssertionError("Capability filter");
            generator.setValue("bmsbrewer");
            var check = (javafx.scene.control.Button) fields.get("checkPreview");
            var editor = (javafx.scene.control.Button) fields.get("openPreview");
            view.commit(config);
            if (!config.isBmsBrewerEnabled() || check.isDisable() || editor.isDisable() || editor.getText().isBlank())
                throw new AssertionError("Selected AUTO");
            var other = java.nio.file.Files.createDirectories(root.resolve("tools/other"));
            java.nio.file.Files.writeString(other.resolve("tool.json"), """
                {"manifestVersion":1,"id":"other","name":"Other","version":"1","lifecycle":"on-demand",
                 "capabilities":{"preview.generate":[1]},"rpc":{"protocol":[1],"command":{"%s":["java","-version"]}}}
                """.formatted(os));
            view.rescan();
            if (!generator.getItems().contains("other") || downloader.getItems().contains("other"))
                throw new AssertionError("Alternative generator missing");
            generator.setValue("other");
            view.commit(config);
            view.update(config,root);
            if (!"other".equals(generator.getValue()) || check.isDisable()
                    || !editor.isDisable() || config.isBmsBrewerEnabled()) throw new AssertionError("Alternate selection");
            generator.setValue("bmsbrewer");
            if (check.isDisable() || editor.isDisable()) throw new AssertionError("Reselected generator");
            view.commit(config);
            config.selectPreview("bmsbrewer",PreviewSetting.OFF);
            view.update(config,root);
            if (!check.isDisable() || !editor.isDisable()) throw new AssertionError("OFF blocks diagnostics");
            java.nio.file.Files.delete(brewer.resolve("tool.json"));
            config.selectPreview("bmsbrewer",PreviewSetting.ON);
            view.update(config,root);
            if (!check.isDisable() || !((Label) fields.get("previewStatus")).getText()
                    .contains(resources.getString("TOOL_WARNING"))) throw new AssertionError("Unavailable ON");
            view.commit(config);
            if (!"bmsbrewer".equals(config.getPreviewProvider())) throw new AssertionError("Missing tool must keep settings");
            java.nio.file.Files.writeString(brewer.resolve("tool.json"),"{");
            view.rescan();
            if (!check.isDisable() || !((Label)fields.get("report")).getText().contains("bmsbrewer"))
                throw new AssertionError("Broken registration must remain diagnosable");
            generator.setValue("");
            view.commit(config);
            if (config.isPreviewGenerationEnabled() || !config.getPreviewProvider().isEmpty())
                throw new AssertionError("Empty selection");
        } finally {
            try (var files = java.nio.file.Files.walk(root)) {
                for (var file : files.sorted(java.util.Comparator.reverseOrder()).toList())
                    java.nio.file.Files.deleteIfExists(file);
            }
        }
    }

    private static void verifyDiscordWebhookSettings(Locale locale) throws Exception {
        var loader = new FXMLLoader(DiscordConfigurationView.class.getResource("DiscordConfigurationView.fxml"),
                ResourceBundle.getBundle("resources.UIResources", locale));
        loader.load();
        DiscordConfigurationView view = loader.getController();
        var config = new Config();
        view.update(config);
        var fields = loader.getNamespace();
        var richPresence = (CheckBox) fields.get("richPresence");
        richPresence.setSelected(!config.isUseDiscordRPC());
        boolean expectedRichPresence = richPresence.isSelected();
        var mode = (ComboBox<?>) fields.get("mode");
        var url = (PasswordField) fields.get("url");
        var destinations = (ListView<?>) fields.get("destinations");
        if (mode.getSelectionModel().getSelectedIndex() != 0 || mode.getItems().size() != 3)
            throw new AssertionError("Discord Webhook is opt-in and has three post formats");
        mode.getSelectionModel().select(2);
        ((TextField) fields.get("name")).setText("リザルト");
        url.setText("https://discord.com/api/webhooks/123/token");
        url.fireEvent(new ActionEvent());
        url.setText("https://discord.com/api/webhooks/456/token");
        view.commit(config);
        config.validate();
        view.update(config);
        if (mode.getSelectionModel().getSelectedIndex() != 2 || destinations.getItems().size() != 2
                || !config.getWebhookName().equals("リザルト") || !url.getText().isEmpty()
                || config.isUseDiscordRPC() != expectedRichPresence || richPresence.isSelected() != expectedRichPresence)
            throw new AssertionError("Discord Webhook settings did not round-trip: " + locale);
    }

    private static void verifyReplayLogSetting(PlayConfigurationView view, FXMLLoader loader,
                                               PlayerConfig player, Locale locale) {
        var check = (CheckBox) loader.getNamespace().get("saveReplayLog");
        var replay1 = (ComboBox<?>) loader.getNamespace().get("autosavereplay1");
        if (check == null || replay1 == null || check.getParent() != replay1.getParent())
            throw new AssertionError("Replay log checkbox must be placed with auto-save replay settings: " + locale);
        var groupLabelText = ResourceBundle.getBundle("resources.UIResources", locale).getString("OPTIONS_REPLAY");
        boolean hasGroupHeader = ((javafx.scene.layout.GridPane) check.getParent()).getChildren().stream()
                .anyMatch(node -> node instanceof Label label && groupLabelText.equals(label.getText()));
        if (!hasGroupHeader)
            throw new AssertionError("Replay group header missing: " + locale);
        if (check.isSelected() || check.getText().isBlank() || check.getText().contains("%")
                || check.getTooltip() == null || check.getTooltip().getText().isBlank()
                || check.getTooltip().getText().contains("%"))
            throw new AssertionError("Replay log checkbox and tooltip must be localized and opt-in: " + locale);
        view.updateReplayLogSetting(player);
        if (check.isSelected() || player.isSaveReplayLog())
            throw new AssertionError("Replay log defaults to off");
        check.setSelected(true);
        view.commitReplayLogSetting(player);
        if (!player.isSaveReplayLog())
            throw new AssertionError("Committing must persist saveReplayLog=true");
        view.updateReplayLogSetting(new PlayerConfig());
        if (check.isSelected())
            throw new AssertionError("Switching profiles must reset saveReplayLog selection");
        view.updateReplayLogSetting(player);
        if (!check.isSelected())
            throw new AssertionError("Updating must restore saveReplayLog=true");
        check.setSelected(false);
        view.commitReplayLogSetting(player);
        if (player.isSaveReplayLog())
            throw new AssertionError("Committing must persist saveReplayLog=false");
    }
}

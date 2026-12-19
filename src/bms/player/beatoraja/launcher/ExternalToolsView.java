package bms.player.beatoraja.launcher;

import bms.player.beatoraja.Config;
import bms.player.beatoraja.external.DesktopActions;
import bms.player.beatoraja.select.BrewerCache;
import bms.player.beatoraja.tool.ExternalToolManager;
import bms.player.beatoraja.tool.ExternalToolManager.PreviewSetting;
import bms.player.beatoraja.tool.ToolRegistry;
import bms.player.beatoraja.tool.ToolRegistry.*;
import bms.player.beatoraja.tool.ToolSettings;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.StringConverter;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class ExternalToolsView {
    @FXML private ComboBox<String> downloader, generator, quality;
    @FXML private ComboBox<PreviewSetting> policy;
    @FXML private CheckBox allowDownload, allowPreview, upgrade;
    @FXML private Spinner<Integer> seconds, cache;
    @FXML private Button clearPreview, openDownloader, openPreview, checkDownload, checkPreview;
    @FXML private Label downloadStatus, previewStatus, report;
    @FXML private ResourceBundle resources;

    private final Map<String,Entry> entries = new LinkedHashMap<>();
    private String approved = "";
    private final Set<String> previewApprovals = new HashSet<>();
    private Config config;
    private Path root = Path.of(".");
    private boolean scanning, busy;

    @FXML private void initialize() {
        policy.getItems().setAll(PreviewSetting.values());
        quality.getItems().setAll("fast","standard","quality");
        seconds.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(5,30,30));
        cache.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(32,8192,512,32));
        generator.valueProperty().addListener((o,old,id) -> refresh());
        downloader.valueProperty().addListener((o,old,id) -> refresh());
        policy.valueProperty().addListener((o,old,value) -> refresh());
        allowDownload.setOnAction(e -> {
            Tool tool = selected(false);
            approved = allowDownload.isSelected() && tool!=null ? ToolSettings.registration(tool) : "";
            refresh();
        });
        allowPreview.setOnAction(e -> {
            String id = generator.getValue();
            if (!allowPreview.isSelected()) previewApprovals.remove(id);
            else if (selected(true)!=null) previewApprovals.add(id);
            refresh();
        });
    }

    void update(Config config) {
        update(config,Path.of("."));
    }

    void update(Config config, Path root) {
        this.root = root;
        this.config = config;
        approved = config.getDownloaderApproval();
        previewApprovals.clear();
        previewApprovals.addAll(config.getPreviewApprovals());
        policy.setValue(config.getPreviewMode());
        quality.setValue(config.getBrewerQuality());
        upgrade.setSelected(config.isBrewerUpgrade());
        seconds.getValueFactory().setValue(config.getBrewerSeconds());
        cache.getValueFactory().setValue(config.getBrewerCacheMiB());
        scan(config.getDownloader(),config.getPreviewProvider());
    }

    void commit(Config config) {
        String id = downloader.getValue();
        if (id==null) return;
        config.selectDownloader(id,approved);
        config.selectPreview(generator.getValue(),policy.getValue(),previewApprovals);
        config.setBrewerOptions(seconds.getValue(),cache.getValue(),quality.getValue(),upgrade.isSelected());
    }

    @FXML void rescan() { scan(downloader.getValue(),generator.getValue()); }

    private void scan(String id, String provider) {
        scanning = true;
        entries.clear();
        report.setText("");
        try {
            var issues = new StringJoiner("\n");
            for (Entry entry : new ToolRegistry().discover(root)) {
                entries.put(entry.id(),entry);
                if (entry.tool()==null) issues.add(entry.id()+" · "+entry.error());
                else if (!ToolSettings.compatible(entry.tool(),true) && !ToolSettings.compatible(entry.tool(),false))
                    issues.add(entry.id()+" · "+text("INVALID"));
            }
            report.setText(issues.toString());
        } catch (IOException | DirectoryIteratorException ex) {
            report.setText(ex.getMessage());
        }
        populate(downloader,id,false);
        populate(generator,provider,true);
        scanning = false;
        refresh();
    }

    private void populate(ComboBox<String> selector, String id, boolean preview) {
        var ids = new LinkedHashSet<String>();
        ids.add("");
        for (Entry entry : entries.values()) {
            if (ToolSettings.compatible(entry.tool(),preview)) ids.add(entry.id());
        }
        // Keep the configured ID visible when a plugin is missing or incompatible.
        if (id!=null) ids.add(id);
        selector.setConverter(new StringConverter<>() {
            public String fromString(String value) { return value; }
            public String toString(String value) {
                if (value==null || value.isEmpty()) return "-";
                var entry = entries.get(value);
                if (entry==null) return value+" ("+text("MISSING")+")";
                return entry.tool()==null ? value : entry.tool().name()+" "+entry.tool().version()+" ("+value+")";
            }
        });
        selector.getItems().setAll(ids);
        selector.setValue(id==null ? "" : id);
    }

    private String text(String key) { return resources.getString("TOOL_"+key); }

    private Entry entry(boolean preview) {
        return entries.get(preview ? generator.getValue() : downloader.getValue());
    }

    private Tool selected(boolean preview) {
        Entry entry = entry(preview);
        return entry!=null && ToolSettings.compatible(entry.tool(),preview) ? entry.tool() : null;
    }

    private String status(boolean preview, boolean allowed) {
        Entry e = entry(preview);
        if ("".equals(preview ? generator.getValue() : downloader.getValue())) return text("DISABLED");
        if (e==null) return text("MISSING");
        if (e.tool()==null) return e.id()+" · "+e.error();
        Tool tool = e.tool();
        String prefix = ToolSettings.registration(tool)+" · "+tool.name()+" "+tool.version()+" · ";
        if (selected(preview)==null) return prefix+text("INVALID");
        if (preview && policy.getValue()==PreviewSetting.OFF) return prefix+text("DISABLED");
        return prefix+text(allowed ? "READY" : "APPROVAL");
    }

    private void refresh() {
        if (scanning) return;
        Tool download = selected(false);
        boolean allowed = download!=null && ToolSettings.registration(download).equals(approved);
        allowDownload.setSelected(allowed);
        allowDownload.setDisable(download==null);
        allowPreview.setSelected(previewApprovals.contains(generator.getValue()));
        clearPreview.setDisable(busy || !ToolRegistry.validId(generator.getValue()));
        allowPreview.setDisable(selected(true)==null && !allowPreview.isSelected());
        openDownloader.setDisable(!allowed || download.gui().isEmpty() || busy);
        checkDownload.setDisable(!allowed || busy);
        checkPreview.setDisable(selected(true)==null || !allowPreview.isSelected() || busy
                || policy.getValue()==PreviewSetting.OFF);
        openPreview.setDisable(checkPreview.isDisable() || selected(true).gui().isEmpty());
        downloadStatus.setText(status(false,allowed));
        boolean warn = policy.getValue()==PreviewSetting.ON && (selected(true)==null || !allowPreview.isSelected());
        previewStatus.setText((warn ? text("WARNING")+" · " : "")+status(true,allowPreview.isSelected()));
    }

    @FXML private void folder() {
        try {
            if (!DesktopActions.openPath(Files.createDirectories(root.resolve("tools")).toAbsolutePath()))
                report.setText(text("FAILED"));
        } catch (IOException ex) { report.setText(ex.getMessage()); }
    }

    @FXML private void openEditor() { launch(true,true); }
    @FXML private void openGui() { launch(false,true); }
    @FXML private void testDownload() { launch(false,false); }
    @FXML private void testPreview() { launch(true,false); }

    private void launch(boolean preview, boolean gui) {
        Tool tool = selected(preview);
        if (tool==null || busy || (preview ? checkPreview.isDisabled() : checkDownload.isDisabled())) return;
        if (gui && tool.gui().isEmpty()) return;
        String mode = quality.getValue();
        String[] roots = config.getBmsroot();
        Path base = root;
        run(() -> {
            if (new ToolRegistry().discover(base).stream().noneMatch(e -> tool.equals(e.tool())))
                throw new IOException(text("CHANGED"));
            if (gui) ExternalToolManager.launchGui(tool);
            else ToolSettings.check(tool,preview,roots,mode);
        });
    }

    @FXML private void clearCache() {
        String id = generator.getValue();
        if (busy || !ToolRegistry.validId(id)) return;
        Path directory = root.resolve("cache").resolve(id);
        if (new Alert(Alert.AlertType.CONFIRMATION,text("CONFIRM").formatted(id),ButtonType.OK,ButtonType.CANCEL)
                .showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)
            run(() -> BrewerCache.clear(directory));
    }

    private interface Action { void execute() throws Exception; }

    private void run(Action action) {
        busy = true;
        refresh();
        report.setText(text("BUSY"));
        CompletableFuture.supplyAsync(() -> {
            try { action.execute(); return text("OK"); }
            catch (Exception ex) { return text("FAILED")+" · "+ex.getMessage(); }
        }).thenAccept(message -> Platform.runLater(() -> {
            busy = false;
            report.setText(message);
            refresh();
        }));
    }
}

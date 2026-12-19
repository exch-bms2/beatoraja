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
    @FXML private ComboBox<String> downloader, quality;
    @FXML private ComboBox<PreviewSetting> policy;
    @FXML private CheckBox allowDownload, allowPreview, upgrade;
    @FXML private Spinner<Integer> seconds, cache;
    @FXML private Button openDownloader, openPreview, checkDownload, checkPreview;
    @FXML private Label downloadStatus, previewStatus, report;
    @FXML private ResourceBundle resources;

    private final Map<String,Entry> entries = new LinkedHashMap<>();
    private String approved = "";
    private Config config;
    private Path root = Path.of(".");
    private boolean scanning, busy;

    @FXML private void initialize() {
        policy.getItems().setAll(PreviewSetting.values());
        quality.getItems().setAll("fast","standard","quality");
        seconds.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(5,30,30));
        cache.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(32,8192,512,32));
        downloader.valueProperty().addListener((o,old,id) -> refresh());
        policy.valueProperty().addListener((o,old,value) -> refresh());
        allowDownload.setOnAction(e -> {
            Tool tool = selected(false);
            approved = allowDownload.isSelected() && tool!=null ? ToolSettings.registration(tool) : "";
            refresh();
        });
        allowPreview.setOnAction(e -> refresh());
    }

    void update(Config config) {
        update(config,Path.of("."));
    }

    void update(Config config, Path root) {
        this.root = root;
        this.config = config;
        approved = config.getDownloaderApproval();
        allowPreview.setSelected(config.isBrewerApproved());
        policy.setValue(config.getPreviewMode());
        quality.setValue(config.getBrewerQuality());
        upgrade.setSelected(config.isBrewerUpgrade());
        seconds.getValueFactory().setValue(config.getBrewerSeconds());
        cache.getValueFactory().setValue(config.getBrewerCacheMiB());
        scan(config.getDownloader());
    }

    void commit(Config config) {
        String id = downloader.getValue();
        if (id==null) return;
        config.selectDownloader(id,approved!=null && approved.endsWith("/"+id) ? approved : "");
        config.setPreviewPolicy(policy.getValue(),allowPreview.isSelected());
        config.setBrewerOptions(seconds.getValue(),cache.getValue(),quality.getValue(),upgrade.isSelected());
    }

    @FXML void rescan() { scan(downloader.getValue()); }

    private void scan(String id) {
        scanning = true;
        entries.clear();
        report.setText("");
        try {
            for (Entry entry : new ToolRegistry().discover(root)) entries.put(entry.id(),entry);
        } catch (IOException | DirectoryIteratorException ex) {
            report.setText(ex.getMessage());
        }
        var ids = new LinkedHashSet<String>();
        ids.add("");
        for (Entry entry : entries.values()) {
            if (!entry.id().equals("bmsbrewer") || ToolSettings.compatible(entry.tool(),false)) ids.add(entry.id());
        }
        if (id!=null) ids.add(id);
        downloader.setConverter(new StringConverter<>() {
            public String fromString(String value) { return value; }
            public String toString(String value) {
                if (value==null || value.isEmpty()) return "-";
                var entry = entries.get(value);
                if (entry==null) return value+" ("+text("MISSING")+")";
                return entry.tool()==null ? value : entry.tool().name()+" "+entry.tool().version()+" ("+value+")";
            }
        });
        downloader.getItems().setAll(ids);
        downloader.setValue(id==null ? "" : id);
        scanning = false;
        refresh();
    }

    private String text(String key) { return resources.getString("TOOL_"+key); }

    private Entry entry(boolean preview) {
        return entries.get(preview ? "bmsbrewer" : downloader.getValue());
    }

    private Tool selected(boolean preview) {
        Entry entry = entry(preview);
        return entry!=null && ToolSettings.compatible(entry.tool(),preview) ? entry.tool() : null;
    }

    private String status(boolean preview, boolean allowed) {
        Entry e = entry(preview);
        if (!preview && "".equals(downloader.getValue())) return text("DISABLED");
        if (e==null) return text("MISSING");
        String prefix = e.duplicate() ? text("DUP")+" · " : "";
        if (e.tool()==null) return prefix+e.id()+" · "+e.error();
        Tool tool = e.tool();
        prefix += ToolSettings.registration(tool)+" · "+tool.name()+" "+tool.version()+" · ";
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
        if (!busy && new Alert(Alert.AlertType.CONFIRMATION,text("CONFIRM"),ButtonType.OK,ButtonType.CANCEL)
                .showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)
            run(() -> BrewerCache.clear(root.resolve("cache/bmsbrewer")));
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

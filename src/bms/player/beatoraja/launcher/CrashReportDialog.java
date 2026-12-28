package bms.player.beatoraja.launcher;

import bms.player.beatoraja.util.DesktopActions;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

final class CrashReportDialog {
    private static final URI ENDPOINT = URI.create("https://mocha-repository.info/api/v1/crash-reports");
    private static final String ISSUES = "https://github.com/exch-bms2/beatoraja/issues/new";

    static void show(Window owner, ResourceBundle bundle, String report) {
        Dialog<Void> dialog = new Dialog<>();
        if (owner.isShowing()) dialog.initOwner(owner);
        dialog.setTitle(bundle.getString("CRASH_REPORT"));
        dialog.setHeaderText(bundle.getString(report.isEmpty() ? "CRASH_NONE" : "CRASH_FOUND"));
        var body = new TextArea(bundle.getString("CRASH_TEMPLATE")
                + (report.isEmpty() ? "" : "\n\n```text\n" + report + "```"));
        body.setPrefColumnCount(68);
        body.setPrefRowCount(16);
        var notice = new Label(bundle.getString("CRASH_NOTICE"));
        notice.setWrapText(true);
        notice.setMaxWidth(540);
        var status = new Label();
        status.setWrapText(true);
        status.setMaxWidth(540);
        var open = new Button(bundle.getString("CRASH_OPEN"));
        open.setOnAction(event -> {
            var content = new ClipboardContent();
            content.putString(body.getText());
            try {
                if (!Clipboard.getSystemClipboard().setContent(content)) {
                    status.setText(bundle.getString("CRASH_COPY_FAILED"));
                    return;
                }
            } catch (RuntimeException unavailable) {
                status.setText(bundle.getString("CRASH_COPY_FAILED"));
                return;
            }
            status.setText(bundle.getString("CRASH_COPIED"));
            DesktopActions.openUri(ISSUES);
        });
        var send = new Button(bundle.getString("CRASH_SEND"));
        send.setId("sendCrashReport");
        send.setOnAction(event -> {
            String text = body.getText();
            if (text.isBlank() || text.equals(bundle.getString("CRASH_TEMPLATE"))
                    || text.getBytes(StandardCharsets.UTF_8).length > CrashReportSender.MAX_BYTES) {
                status.setText(bundle.getString("CRASH_INVALID"));
                return;
            }
            send.setDisable(true);
            open.setDisable(true);
            body.setEditable(false);
            status.setText(bundle.getString("CRASH_SENDING"));
            CompletableFuture.supplyAsync(() -> {
                try {
                    return CrashReportSender.send(ENDPOINT, text);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return "CRASH_FAILED";
                } catch (java.io.IOException unavailable) {
                    return "CRASH_FAILED";
                }
            }).orTimeout(15, TimeUnit.SECONDS).whenComplete((result, error) -> Platform.runLater(() -> {
                boolean sent = "CRASH_SENT".equals(result);
                status.setText(bundle.getString(error == null ? result : "CRASH_FAILED"));
                send.setDisable(sent);
                open.setDisable(false);
                body.setEditable(!sent);
            }));
        });
        var url = new TextField(ISSUES);
        url.setEditable(false);
        dialog.getDialogPane().setContent(new VBox(8, notice, body,
                new HBox(8, send, new Label(ENDPOINT.getHost())), status, new Separator(), open, url));
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setOnCloseRequest(event -> {
            if (open.isDisabled()) event.consume();
        });
        dialog.showAndWait();
    }
}

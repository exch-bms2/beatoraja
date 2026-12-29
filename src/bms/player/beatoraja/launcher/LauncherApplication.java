package bms.player.beatoraja.launcher;

import bms.player.beatoraja.diagnostics.CrashReport;
import java.io.IOException;
import java.util.ResourceBundle;
import java.util.logging.Logger;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.Config;
import bms.player.beatoraja.MainController;
import bms.player.beatoraja.song.SongDatabaseAccessorProvider;

/**
 * ランチャー(設定画面)の JavaFX アプリケーション
 *
 * @author exch
 */
public class LauncherApplication extends Application {

	private final SongDatabaseAccessorProvider songDatabaseAccessorProvider = new SongDatabaseAccessorProvider();

	/** 画面が閉じるまで戻らない。呼び出し側は JavaFX に触れずに済む。 / Returns when the window closes; callers need no JavaFX type. */
	public static void open(String[] args) {
		launch(LauncherApplication.class, args);
	}

	@Override
	public void start(Stage primaryStage) throws Exception {
		ResourceBundle bundle = ResourceBundle.getBundle("resources.UIResources");
		String report = CrashReport.recover();
		if (report != null) {
			// Closing the report must not terminate JavaFX before the launcher is shown.
			Platform.setImplicitExit(false);
			CrashReportDialog.show(primaryStage, bundle, report);
		}
		Config config = Config.read();
		final AudioConfig audio = config.getAudioConfig();
		CrashReport.audio(audio.getDriver(), audio.getSampleRate(), audio.getDeviceBufferSize(), audio.getDriverName());

		try {
//			final long t = System.currentTimeMillis();
			FXMLLoader loader = new FXMLLoader(
					LauncherApplication.class.getResource("PlayConfigurationView.fxml"), bundle);
			VBox stackPane = (VBox) loader.load();
			PlayConfigurationView bmsinfo = (PlayConfigurationView) loader.getController();
			bmsinfo.setSongDatabaseAccessorResolver(songDatabaseAccessorProvider::get);
			bmsinfo.update(config);
			Scene scene = new Scene(stackPane, stackPane.getPrefWidth(), stackPane.getPrefHeight());
			primaryStage.setScene(scene);
			primaryStage.setTitle(MainController.getVersion() + " configuration");
			primaryStage.setOnCloseRequest((event) -> {
				if (!bmsinfo.requestExit()) {
					event.consume();
				}
			});
			primaryStage.show();
			if (report != null) Platform.setImplicitExit(true);
			CrashReport.step("launcher ready");
//			Logger.getGlobal().info("初期化時間(ms) : " + (System.currentTimeMillis() - t));

		} catch (IOException e) {
			Logger.getGlobal().severe(e.getMessage());
			throw e;
		}
	}
}

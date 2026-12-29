package bms.player.beatoraja;

import bms.player.beatoraja.diagnostics.CrashReport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.logging.ConsoleHandler;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Logger;

import javax.swing.JOptionPane;

import bms.player.beatoraja.diagnostics.DistributionDiagnostics;
import bms.player.beatoraja.ir.IRConnectionManager;
import bms.player.beatoraja.launcher.LauncherApplication;
import bms.player.beatoraja.song.IllegalSongs;

/**
 * 起動用クラス。引数を見て、ゲームかランチャーのどちらかを起動する。
 * ゲームは JavaFX なしで動くので、ここから JavaFX のクラスを参照しない。
 *
 * Starts the game or the launcher. The game runs without JavaFX, so nothing here may refer to it.
 *
 * @author exch
 */
public final class MainLoader {

	private static final boolean ALLOWS_32BIT_JAVA = false;

	private MainLoader() {
	}

	public static void main(String[] args) {
		bms.player.beatoraja.ir.IRProcessSupport.ensureParentClasspath(DesktopLauncher.class.getName(), args);
		DistributionDiagnostics.start(Boolean.getBoolean(DesktopLauncher.GAME_PROCESS) ? "game" : "launcher");

		if(!ALLOWS_32BIT_JAVA && !System.getProperty( "os.arch" ).contains( "64")) {
			JOptionPane.showMessageDialog(null, "This Application needs 64bit-Java.", "Error", JOptionPane.ERROR_MESSAGE);
			System.exit(1);
		}

		BMSPlayerMode auto = null;
		Path bmsPath = null;
		long continuedSongUpdate = -1;
		boolean gameRequested = Arrays.asList(args).contains("--game");
		for (String s : args) {
			if (s.startsWith("-")) {
				if (s.startsWith(DesktopLauncher.CONTINUE_SONG_UPDATE)) {
					try {
						continuedSongUpdate = Long.parseLong(s.substring(DesktopLauncher.CONTINUE_SONG_UPDATE.length()));
					} catch (NumberFormatException e) {
						continuedSongUpdate = bms.player.beatoraja.song.SongUpdateTask.DIFFERENTIAL;
					}
				}
				if (s.equals("-a")) {
					auto = BMSPlayerMode.AUTOPLAY;
				}
				if (s.equals("-p")) {
					auto = BMSPlayerMode.PRACTICE;
				}
				if (s.equals("-r") || s.equals("-r1")) {
					auto = BMSPlayerMode.REPLAY_1;
				}
				if (s.equals("-r2")) {
					auto = BMSPlayerMode.REPLAY_2;
				}
				if (s.equals("-r3")) {
					auto = BMSPlayerMode.REPLAY_3;
				}
				if (s.equals("-r4")) {
					auto = BMSPlayerMode.REPLAY_4;
				}
				if (s.equals("-s")) {
					auto = BMSPlayerMode.PLAY;
				}
			} else {
				bmsPath = Paths.get(s);
				if(auto == null) {
					auto = BMSPlayerMode.PLAY;
				}
			}
		}

		if (gameRequested || (Files.exists(Config.configpath) && (bmsPath != null || auto != null))) {
			if (!Boolean.getBoolean(DesktopLauncher.GAME_PROCESS)) {
				try {
					System.exit(DesktopLauncher.startGame(args).waitFor());
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (IOException e) {
					e.printStackTrace();
				}
				return;
			}
			CrashReport.start(MainController.getVersion(), true);
			configureLogger();
			try {
				IRConnectionManager.getAllAvailableIRConnectionName();
				GameRunner.play(bmsPath, auto == null ? BMSPlayerMode.PLAY : auto, true, null, null,
					bmsPath != null || Arrays.asList(args).contains("--song-updated"), continuedSongUpdate);
			} catch (RuntimeException | Error error) {
				CrashReport.failure(error);
				throw error;
			}
		} else {
			configureLogger();
			CrashReport.start(MainController.getVersion(), false);
			try {
				LauncherApplication.open(args);
				CrashReport.complete();
			} catch (RuntimeException | Error error) {
				CrashReport.failure(error);
				throw error;
			}
		}
	}

	// 外部IRのために残している。中身は IllegalSongs にある。 / Kept for external IRs; the list is in IllegalSongs.
	public static void putIllegalSong(String hash) {
		IllegalSongs.add(hash);
	}

	public static String[] getIllegalSongs() {
		return IllegalSongs.getAll();
	}

	public static int getIllegalSongCount() {
		return IllegalSongs.count();
	}

	private static void configureLogger() {
		Logger logger = Logger.getGlobal();
		try {
			AsyncLogHandler consoleHandler = new AsyncLogHandler(new ConsoleHandler());
			AsyncLogHandler fileHandler = new AsyncLogHandler(new FileHandler(Boolean.getBoolean(DesktopLauncher.GAME_PROCESS)
					? "beatoraja_log.xml" : "beatoraja_launcher_log.xml"));
			logger.setUseParentHandlers(false);
			logger.addHandler(consoleHandler);
			logger.addHandler(fileHandler);
			Runtime.getRuntime().addShutdownHook(new Thread(() -> closeLogHandlers(logger), "beatoraja-log-shutdown"));
		} catch (Throwable e) {
			e.printStackTrace();
		}
	}

	private static void closeLogHandlers(Logger logger) {
		for (Handler handler : logger.getHandlers()) {
			handler.close();
		}
	}
}

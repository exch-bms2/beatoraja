package bms.player.beatoraja;

import bms.player.beatoraja.diagnostics.CrashReport;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.logging.Logger;

import javax.swing.JOptionPane;

import com.badlogic.gdx.ApplicationListener;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Input;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Window;
import com.badlogic.gdx.graphics.glutils.HdpiMode;

import bms.player.beatoraja.AudioConfig.DriverType;
import bms.player.beatoraja.diagnostics.DistributionDiagnostics;
import bms.player.beatoraja.diagnostics.FramePacingDiagnostics;
import bms.player.beatoraja.diagnostics.StartupDiagnostics;
import bms.player.beatoraja.input.PollingLwjgl3Input;
import bms.player.beatoraja.input.controller.ControllerManagers;
import bms.player.beatoraja.ir.IRStartup;
import bms.player.beatoraja.song.IllegalSongs;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongDatabaseAccessor;
import bms.player.beatoraja.song.SongDatabaseAccessorProvider;
import bms.player.beatoraja.song.SongUtils;
import bms.player.beatoraja.util.FrameLimiter;
import bms.player.beatoraja.util.Lwjgl3GameApplication;

/**
 * ゲームプロセスの本体を起動する。JavaFX には依存しない。 / Runs the game in its own process, without JavaFX.
 *
 * @author exch
 */
final class GameRunner {

	private GameRunner() {
	}

	public static void play(Path f, BMSPlayerMode auto, boolean forceExit, Config config, PlayerConfig player, boolean songUpdated,
			long continuedSongUpdate) {
		if(config == null) {
			config = Config.read();
		}
		final AudioConfig audio = config.getAudioConfig();
		CrashReport.audio(audio.getDriver(), audio.getSampleRate(), audio.getDeviceBufferSize(), audio.getDriverName());
		if(player == null) {
			player = PlayerConfig.readPlayerConfig(config.getPlayerpath(), config.getPlayername(), config.getControllerBackend());
		}

		SongDatabaseAccessor songdb;
		try {
			songdb = new SongDatabaseAccessorProvider().get(config, player.getId());
		} catch (ClassNotFoundException e) {
			CrashReport.failure(e);
			e.printStackTrace();
			Logger.getGlobal().severe("楽曲データベース初期化中の例外:" + e.getMessage());
			return;
		}

		final MainController main;
		try (var irStartup = new IRStartup(player.getIrconfig())) {
			try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.IR_CHART_CHECK)) {
				timing.outcome(detectIllegalSongs(songdb, irStartup));
			}
			if(IllegalSongs.count() > 0) {
				irStartup.close();
				String message = "This Application detects " + IllegalSongs.count()
						+ " illegal BMS songs. Remove them, update song database and restart.";
				Logger.getGlobal().severe(message);
				if (!Boolean.getBoolean(DesktopLauncher.GAME_PROCESS))
					JOptionPane.showMessageDialog(null, message, "Error", JOptionPane.ERROR_MESSAGE);
				CrashReport.complete();
				System.exit(1);
			}

			ControllerManagers.select(config.getControllerBackend());
			player.selectControllerBackend(config.getControllerBackend());
			main = new MainController(f, config, player, auto, songUpdated, songdb, irStartup);
			main.continueSongUpdate(continuedSongUpdate);
		}

		final boolean[] listenerDisposed = { false };
		try {

			CrashReport.step("graphics startup");
			Lwjgl3ApplicationConfiguration cfg = createApplicationConfiguration(config);
			FramePacingDiagnostics frames = FramePacingDiagnostics.createIfEnabled(config.isVsync(), config.getMaxFramePerSecond());
			try {
				new Lwjgl3GameApplication(FramePacingDiagnostics.wrap(new ApplicationListener() {

					public void resume() {
						main.resume();
					}

					public void resize(int width, int height) {
						main.resize(width, height);
					}

					public void render() {
						main.render();
					}

					public void pause() {
						main.pause();
					}

					public void dispose() {
						CrashReport.step("game dispose");
						main.dispose();
						listenerDisposed[0] = true;
						DistributionDiagnostics.event("game-dispose-complete");
					}

					public void create() {
						main.create();
						CrashReport.step("game running");
						DistributionDiagnostics.event("game-create-complete");
					}
				}, frames, () -> main.getCurrentState() != null ? main.getCurrentState().type.name() : "STARTUP"), cfg) {
					@Override public Lwjgl3Input createInput(Lwjgl3Window window) { return new PollingLwjgl3Input(window, frames); }
				};
			} finally {
				main.disposeInput();
			}
			if (!listenerDisposed[0]) main.closeIRConnections();
			CrashReport.complete();
			if (forceExit) System.exit(0);
		} catch (Throwable e) {
			CrashReport.failure(e);
			if (!listenerDisposed[0]) main.closeIRConnections();
			e.printStackTrace();
			Logger.getGlobal().severe(e.getClass().getName() + " : " + e.getMessage());
			if (forceExit) System.exit(1);
		}
	}

	static Lwjgl3ApplicationConfiguration createApplicationConfiguration(Config config) {
		var cfg = new Lwjgl3ApplicationConfiguration();
		int width = config.getResolution().width;
		int height = config.getResolution().height;
		cfg.setWindowedMode(width, height);
		cfg.setDecorated(config.getDisplaymode() != Config.DisplayMode.BORDERLESS);
		StartupMonitor.configure(cfg, config);
		cfg.useVsync(config.isVsync());
		FrameLimiter.configure(cfg, config.getMaxFramePerSecond());
		cfg.setIdleFPS(Math.max(1, config.getMaxFramePerSecond()));
		cfg.setPauseWhenMinimized(false);
		cfg.setHdpiMode(HdpiMode.Logical);
		cfg.setTitle(MainController.getVersion());
		AudioConfig audio = config.getAudioConfig();
		int buffer = audio.getDriver() == DriverType.AudioDevice
				? Math.max(audio.getDeviceBufferSize() * 4, 4096) : audio.getDeviceBufferSize();
		cfg.setAudioConfig(audio.getDeviceSimultaneousSources(), buffer, 9);
		cfg.disableAudio(audio.getDriver() == DriverType.PortAudio);
		return cfg;
	}

	private static StartupDiagnostics.Outcome detectIllegalSongs(SongDatabaseAccessor songdb, IRStartup irStartup) {
		IllegalSongs.clear();

		Set<String> hashes = new LinkedHashSet<>();
		addIllegalSongHashes(hashes, SongUtils.illegalsongs);
		boolean failed = irStartup.collectIllegalSongs(candidates -> addIllegalSongHashes(hashes, candidates));

		if(hashes.isEmpty()) {
			return failed ? StartupDiagnostics.Outcome.FAILED : StartupDiagnostics.Outcome.OK;
		}
		SongData[] matches;
		try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.IR_CHART_DB_LOOKUP)) {
			matches = songdb.getSongDatas(hashes.toArray(String[]::new));
			timing.outcome(StartupDiagnostics.Outcome.OK);
		}
		for(SongData song : matches) {
			if(song != null && song.getSha256() != null && song.getSha256().length() > 0) {
				IllegalSongs.add(song.getSha256());
			}
		}
		return failed ? StartupDiagnostics.Outcome.FAILED : StartupDiagnostics.Outcome.OK;
	}

	private static void addIllegalSongHashes(Set<String> hashes, String[] candidates) {
		if(candidates == null) {
			return;
		}
		for(String candidate : candidates) {
			if(candidate != null && candidate.length() == 64) {
				hashes.add(candidate);
			}
		}
	}
}

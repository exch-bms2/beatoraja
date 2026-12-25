package bms.player.beatoraja;

import bms.player.beatoraja.diagnostics.DistributionDiagnostics;
import bms.player.beatoraja.diagnostics.PackagedRuntimeProbe;
import bms.player.beatoraja.diagnostics.StartupDiagnostics;
import bms.player.beatoraja.util.GlfwWindowSupport;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.utils.Json;

/** Non-JavaFX entry point; keeps the GLFW event loop out of the Launcher JVM. */
public final class DesktopLauncher {
    static final String GAME_PROCESS = "beatoraja.gameProcess";
    static final String GAME_JFR = "beatoraja.gameJfr";
    private static final String NVIDIA_THREADED_OPTIMIZATIONS = "__GL_THREADED_OPTIMIZATIONS";

    /** ランチャーで中断した楽曲更新をゲームで続ける引数。後ろに SongUpdateTask の rebuildTime が付く。 / Continues an update the launcher stopped; followed by its rebuildTime. */
    public static final String CONTINUE_SONG_UPDATE = "--continue-song-update=";

    private static ScreenInfo launcherScreenInfo;

    private DesktopLauncher() { }

    public static void main(String[] args) {
        bms.player.beatoraja.ir.IRProcessSupport.ensureParentClasspath(DesktopLauncher.class.getName(), args);
        if (Arrays.asList(args).contains("--runtime-smoke")) {
            PackagedRuntimeProbe.main(args);
            return;
        }
        DistributionDiagnostics.start(Arrays.asList(args).contains("--display-modes") ? "display-probe"
                : Boolean.getBoolean(GAME_PROCESS) ? "game" : "launcher");
        if (Arrays.asList(args).contains("--display-modes")) {
            try {
                var info = new ScreenInfo();
                var monitors = Lwjgl3ApplicationConfiguration.getMonitors();
                info.windowPositionSupported = GlfwWindowSupport.hasWindowPosition();
                info.monitors = StartupMonitor.snapshot(monitors, info.windowPositionSupported);
                int primary = StartupMonitor.resolve(null, info.monitors);
                if (primary < 0) throw new IllegalStateException("No connected monitors");
                info.desktop = info.monitors[primary].desktop;
                info.available = info.monitors[primary].available;
                System.out.println(new Json().toJson(info));
            } finally {
                org.lwjgl.glfw.GLFW.glfwTerminate();
            }
            return;
        }
        if (Boolean.getBoolean(GAME_PROCESS)) {
            StartupDiagnostics.gameEntry();
            bms.player.beatoraja.skin.SkinLoadRecording.startIfRequested();
        }
        MainLoader.main(args);
    }

    public static Graphics.DisplayMode[] getAvailableDisplayMode() {
        return Arrays.stream(getLauncherScreenInfo().available).map(ModeData::toDisplayMode)
                .toArray(Graphics.DisplayMode[]::new);
    }

    public static Graphics.DisplayMode getDesktopDisplayMode() {
        return getLauncherScreenInfo().desktop.toDisplayMode();
    }

    public static synchronized ScreenInfo getLauncherScreenInfo() {
        if (launcherScreenInfo == null) {
            if (Boolean.getBoolean("java.awt.headless")) return launcherScreenInfo = fallbackScreenInfo();
            try {
                launcherScreenInfo = queryScreenInfo();
                if (launcherScreenInfo == null || launcherScreenInfo.desktop == null || launcherScreenInfo.available == null
                        || launcherScreenInfo.available.length == 0) throw new IOException("Empty display-mode probe result");
            } catch (IOException | RuntimeException | InterruptedException error) {
                if (error instanceof InterruptedException) Thread.currentThread().interrupt();
                Logger.getGlobal().log(Level.WARNING, "Display-mode probe failed; using fallback resolution", error);
                launcherScreenInfo = fallbackScreenInfo();
            }
        }
        return launcherScreenInfo;
    }

    private static ScreenInfo fallbackScreenInfo() {
        var info = new ScreenInfo();
        info.desktop = new ModeData(fallbackDisplayMode());
        info.available = new ModeData[]{info.desktop};
        return info;
    }

    private static Graphics.DisplayMode fallbackDisplayMode() {
        return new Graphics.DisplayMode(1280, 720, 60, 32) { };
    }

    static ScreenInfo queryScreenInfo() throws IOException, InterruptedException {
        Path output = Files.createTempFile("beatoraja-display-modes-", ".json");
        Process process = null;
        try {
            process = new ProcessBuilder(gameCommand(System.getProperty("java.home"), System.getProperty("java.class.path"),
                    System.getProperty("os.name"), ManagementFactory.getRuntimeMXBean().getInputArguments(), "--display-modes"))
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            DistributionDiagnostics.observe(process, "display-probe");
            if (!process.waitFor(15, TimeUnit.SECONDS) || process.exitValue() != 0)
                throw new IOException("Display-mode probe did not complete successfully");
            return new Json().fromJson(ScreenInfo.class, Files.readString(output));
        } finally {
            if (process != null && process.isAlive()) { process.destroyForcibly(); process.waitFor(); }
            Files.deleteIfExists(output);
        }
    }

    public static final class ScreenInfo {
        public ModeData desktop;
        public ModeData[] available;
        public StartupMonitor.Info[] monitors = new StartupMonitor.Info[0];
        public boolean windowPositionSupported = true;
    }

    public static final class ModeData {
        public int width, height, refreshRate, bitsPerPixel;
        public ModeData() { }
        ModeData(Graphics.DisplayMode mode) {
            width = mode.width;
            height = mode.height;
            refreshRate = mode.refreshRate;
            bitsPerPixel = mode.bitsPerPixel;
        }
        public Graphics.DisplayMode toDisplayMode() {
            return new Graphics.DisplayMode(width, height, refreshRate, bitsPerPixel) { };
        }
    }

    public static Process startGame(String... args) throws IOException {
        return startGame(Config.readSystemConfig(), args);
    }

    public static void markGameStart() { StartupDiagnostics.start(); }

    public static Process startGame(Config config, String... args) throws IOException {
        String os = System.getProperty("os.name");
        var child = new ProcessBuilder(gameCommand(System.getProperty("java.home"), System.getProperty("java.class.path"),
                os, ManagementFactory.getRuntimeMXBean().getInputArguments(), args))
                .directory(Path.of(System.getProperty("user.dir")).toFile()).inheritIO();
        if (configureGameEnvironment(child.environment(), os, config.isNvidiaWaylandWorkaroundEnabled())) {
            DistributionDiagnostics.event("NVIDIA Wayland workaround applied to game child: " + NVIDIA_THREADED_OPTIMIZATIONS + "=0");
        }
        StartupDiagnostics.configureGameEnvironment(child.environment());
        Process process;
        try (var timing = StartupDiagnostics.measure(StartupDiagnostics.Step.GAME_CHILD_START)) {
            process = child.start();
            timing.worker(process.pid());
            timing.outcome(StartupDiagnostics.Outcome.OK);
        }
        return DistributionDiagnostics.observe(process, "game");
    }

    static boolean configureGameEnvironment(Map<String, String> environment, String os, boolean workaroundEnabled) {
        if (!workaroundEnabled || !os.equals("Linux") || "x11".equals(environment.get("XDG_SESSION_TYPE"))
                || environment.getOrDefault("WAYLAND_DISPLAY", "").isBlank()) {
            return false;
        }
        // The NVIDIA driver reads this at load time; do not modify the launcher or display probe.
        return environment.putIfAbsent(NVIDIA_THREADED_OPTIMIZATIONS, "0") == null;
    }

    static List<String> gameCommand(String javaHome, String classpath, String os, List<String> vmArgs, String... args) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(javaHome, "bin", os.startsWith("Windows") ? "java.exe" : "java").toString());
        for (int i = 0; i < vmArgs.size(); i++) {
            String arg = vmArgs.get(i);
            // Do not duplicate debugger ports/agents or carry JavaFX's first-thread setup over.
            if (List.of("--module-path", "-p", "--add-modules", "--add-opens", "--add-exports").contains(arg)) {
                command.add(arg);
                if (i + 1 < vmArgs.size()) command.add(vmArgs.get(++i));
            } else if ((arg.startsWith("-D") || arg.startsWith("-Xms") || arg.startsWith("-Xmx")
                    || arg.startsWith("-Xss") || arg.startsWith("-XX:") || arg.startsWith("--add-opens=")
                    || arg.startsWith("--add-exports=") || arg.startsWith("--add-modules=")
                    || arg.startsWith("--module-path="))
                    && !arg.startsWith("-D" + GAME_PROCESS + "=") && !arg.startsWith("-Djava.class.path=")) {
                command.add(arg);
            }
        }
        if (os.startsWith("Mac")) command.add("-XstartOnFirstThread");
        // -Dbeatoraja.gameJfr=<StartFlightRecording options>: record the game process from its start,
        // for when attaching jcmd later is not possible.
        String gameJfr = System.getProperty(GAME_JFR, "");
        if (!gameJfr.isBlank()) command.add("-XX:StartFlightRecording=" + gameJfr);
        command.add("-D" + GAME_PROCESS + "=true");
        command.add("-cp");
        command.add(classpath);
        command.add(DesktopLauncher.class.getName());
        command.add("--game");
        command.addAll(Arrays.asList(args));
        return List.copyOf(command);
    }
}

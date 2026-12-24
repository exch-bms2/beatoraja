package bms.player.beatoraja.build;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.zip.ZipFile;

import bms.player.beatoraja.skin.lua.SkinLuaAccessor;
import bms.player.beatoraja.skin.LibGdxCompatibilityTest;
import bms.player.beatoraja.song.archive.RarSongArchiveTest;
import bms.player.beatoraja.input.controller.JInputControllerCompatibilityTest;
import bms.player.beatoraja.util.DesktopActionsTest;
import bms.player.beatoraja.input.InputDiagnosticsTest;
import bms.player.beatoraja.input.keyboard.KeyboardEventQueueTest;
import bms.player.beatoraja.play.judge.KeyboardJudgeCompatibilityTest;

/** Verify the thin-JAR distribution without opening windows or using player data. */
public final class DistributionSmokeTest {
    private static final Map<String, String> CONTROLLER_JARS = Map.of(
            "gdx-controllers-core-2.2.4.jar", "04da67627b1a3646ef8f214c91d296742a7c05597dbc2167aaab09cbdcc77470",
            "gdx-controllers-desktop-2.2.4.jar", "8e390e59c6211ed23e0a6fd4018cefa37f8b9865dee69995699053496b801d6c",
            "jamepad-2.30.0.0.jar", "65b90692053b2a0a799840c06e9c31b5bfb648c0cf50cb6b238f99747fbcb9f2");
    private static final Map<String, String> JINPUT_JARS = Map.of(
            "jinput-2.0.10.jar", "84386ea57160c17558a162761b4ca651f036933d0aabbc4892b0d3aaf6d92193",
            "jinput-2.0.10-natives-all.jar", "8ab7bbb4345c36a5e667a4b435a0cc506bb1e3857dba9bda799210603a12d66a");
    private static final List<String> GRAPHICS_JARS = graphicsJars();

    private static List<String> graphicsJars() {
        var names = new java.util.ArrayList<>(List.of(
            "gdx-1.14.2.jar", "gdx-freetype-1.14.2.jar", "gdx-backend-lwjgl3-1.14.2.jar",
            "gdx-platform-1.14.2-natives-desktop.jar", "gdx-freetype-platform-1.14.2-natives-desktop.jar",
            "gdx-jnigen-loader-2.5.2.jar", "gdx-controllers-core-2.2.4.jar", "gdx-controllers-desktop-2.2.4.jar",
            "jamepad-2.30.0.0.jar"));
        for (String module : List.of("lwjgl", "lwjgl-glfw", "lwjgl-jemalloc", "lwjgl-openal", "lwjgl-opengl", "lwjgl-stb", "lwjgl-sdl")) {
            names.add(module + "-3.4.3.jar");
            for (String platform : List.of("windows", "linux", "macos", "macos-arm64"))
                names.add(module + "-3.4.3-natives-" + platform + ".jar");
        }
        return List.copyOf(names);
    }
    // SHA-256 of the selected Maven Central artifacts, including required Commons dependencies.
    private static final Map<String, String> CENTRAL_JARS = Map.ofEntries(
            Map.entry("jlayer-1.0.2-gdx.jar", "db9eb448c1ae50a6e5acd2fea398b06d186c87546a914cebcffd8ab37128e15b"),
            Map.entry("junrar-8.1.2.jar", "6f8204a7fa257af3fb127d0d71176bc5f55d9a572fc576d02d67bf79def19b15"),
            Map.entry("commons-compress-1.28.0.jar", "e1522945218456f3649a39bc4afd70ce4bd466221519dba7d378f2141a4642ca"),
            Map.entry("commons-dbutils-1.8.1.jar", "e64501edba68fb4e674a3c350955e743b1f55a878c8fd348adf0ebffc008e7b0"),
            Map.entry("commons-io-2.20.0.jar", "df90bba0fe3cb586b7f164e78fe8f8f4da3f2dd5c27fa645f888100ccc25dd72"),
            Map.entry("commons-codec-1.19.0.jar", "5c3881e4f556855e9c532927ee0c9dfde94cc66760d5805c031a59887070af5f"),
            Map.entry("commons-lang3-3.18.0.jar", "4eeeae8d20c078abb64b015ec158add383ac581571cddc45c68f0c9ae0230720"),
            Map.entry("sqlite-jdbc-3.54.1.0.jar", "f8dce420a6016278497f4f0560f65602b9db858de141b541cf91a4644ebe4639"),
            Map.entry("slf4j-api-2.0.20.jar", "7e1446499b359675d8aabe6af2de86b85e72ae8a2a932c0b40d0e5ba57097439"),
            Map.entry("javacpp-1.5.14.jar", "cb95a82ce1c337690436017eb8886597de71c1463dc16a3570f6a96b7c98a82b"),
            Map.entry("javacv-1.5.14.jar", "bb421c3d3476843e78f62768a3a3b3e1bdc373efd019dc02987035d0ea036810"),
            Map.entry("javacv-platform-1.5.14.jar", "a25a1f875097826144d30a6c71e51eb6657e76f7510a02e28b990eac260d6e84"),
            Map.entry("ffmpeg-8.1.2-1.5.14.jar", "1bc7d6db5ef4d8fee1b3be8cd6b2e3ef8409cb7be630f290c4d5d82d2a2fa079"),
            Map.entry("ffmpeg-platform-8.1.2-1.5.14.jar", "c699d647b07e01959afba8a12cd6ad3c337206fe35803592c5d3d39f71540a81"),
            Map.entry("javacpp-1.5.14-linux-x86_64.jar", "1efab617735a44529bb85daaaefabe46c8686582989c46593c36569e9786fdaa"),
            Map.entry("javacpp-1.5.14-windows-x86_64.jar", "69bb4b0322aa807199485a9bf394ffe2117bb9ef5c34762b7d6567d7053087b5"),
            Map.entry("javacpp-1.5.14-macosx-x86_64.jar", "ce2e642c0317d08f08fc97ba44b2c18d2a22a85516fdec6b9854f3a930c5127b"),
            Map.entry("javacpp-1.5.14-macosx-arm64.jar", "75d755656d3ddafaa51c5d2d8d340c731a0bf2d742b033a37641a905aa2a7332"),
            Map.entry("ffmpeg-8.1.2-1.5.14-linux-x86_64.jar", "6d0f000c4ddede3b669aa7c5c585e9b71f69b7f621fed7ab28ec01045dc336d0"),
            Map.entry("ffmpeg-8.1.2-1.5.14-windows-x86_64.jar", "67ebc3e6940add83b1b8a9dfd337a5c67556f2b72cb3225efe91a26874445c8e"),
            Map.entry("ffmpeg-8.1.2-1.5.14-macosx-x86_64.jar", "b5a8f5124fb2d04412bd01eb5ca469d153d1c396fd0c67a33d3f9a1501c94c0c"),
            Map.entry("ffmpeg-8.1.2-1.5.14-macosx-arm64.jar", "af57468c0bb7b2e9c8c93547e6d599e2b4faa4117118555be92675850972420c"));

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--probe")) {
            probeRuntime();
            return;
        }
        Path install = Path.of(args[0]);
        bms.player.beatoraja.ir.IRWorkerSecurityTest.verifyDistribution(Path.of(args[3]));
        verifyCentralJars(install, Path.of(args[3]));
        verifyGraphicsJars(install, Path.of(args[3]));
        verifyJInputJars(install, Path.of(args[3]));
        Path appJar;
        try (var jars = Files.list(install.resolve("lib"))) {
            appJar = jars.filter(p -> p.getFileName().toString().startsWith("beatoraja-")).findFirst().orElseThrow();
        }
        try (JarFile jar = new JarFile(appJar.toFile())) {
            check(jar.getManifest().getMainAttributes().getValue("Main-Class")
                    .equals("bms.player.beatoraja.DesktopLauncher"), "Non-JavaFX desktop entry point");
            check(jar.getEntry("bms/player/beatoraja/MainLoader.class") != null, "Missing application class");
            check(jar.getEntry("bms/player/beatoraja/ir/IRReview.class") != null, "Missing IR review API");
            check(jar.getEntry("bms/player/beatoraja/ir/IRReviewSync.class") != null, "Missing IR review synchronizer");
            check(jar.getEntry("bms/player/beatoraja/StartupMonitor.class") != null, "Missing startup monitor resolver");
            for (String resource : List.of("resources/UIResources.properties", "resources/UIResources_ja_JP.properties")) {
                String text;
                try (var input = jar.getInputStream(jar.getJarEntry(resource))) {
                    text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
                check(text.contains("STARTUP_MONITOR=") && text.contains("MONITOR_AUTO="), "Missing monitor translations: " + resource);
            }
            check(jar.getEntry("org/lwjgl/glfw/GLFW.class") == null
                    && jar.getEntry("bms/build/FatJarContent.class") == null, "Ordinary distribution must keep the thin application JAR");
            check(jar.getEntry("bms/player/beatoraja/build/PackagedGameAgent.class") == null, "Never ship the test observer agent");
            check(jar.stream().noneMatch(e -> e.getName().startsWith("audio/mp3/")
                    || e.getName().startsWith("bms/player/beatoraja/audio/Mp3CompatibilityTest")
                    || e.getName().equals("bms/player/beatoraja/audio/Mp3TestAssets.class")), "Never ship MP3 test fixtures/classes");
            for (String type : List.of("WindowsImeBridge", "WindowsImeSession", "WindowsImeNative",
                    "WindowsImePlatform", "WindowsImeCallback", "WindowsImeCallbackI"))
                check(jar.getEntry("bms/player/beatoraja/input/text/ime/" + type + ".class") != null, "Missing Windows IME component: " + type);
            check(jar.getEntry("bms/player/beatoraja/input/text/ime/WindowsImeTestSupport.class") == null, "Never ship fake IMM transport");
            check(jar.getEntry("bms/player/beatoraja/audio/AudioDiagnostics.class") != null, "Missing audio diagnostics");
            check(jar.getEntry("bms/player/beatoraja/diagnostics/FramePacingDiagnostics.class") != null, "Missing frame pacing diagnostics");
            check(jar.getEntry("bms/player/beatoraja/input/controller/JInputControllerManager.class") != null, "Missing JInput manager");
            for (String type : List.of("SdlRawControllerManager", "SdlRawAsyncControllerManager", "SdlRawMapping", "SdlRawNative", "SdlRawSource"))
                check(jar.getEntry("bms/player/beatoraja/input/controller/" + type + ".class") != null, "Missing SDL_RAW component: " + type);
            for (String type : List.of("SdlAsyncControllerManager", "SdlGamepadNative", "SdlGamepadCompatibility"))
                check(jar.getEntry("bms/player/beatoraja/input/controller/" + type + ".class") != null, "Missing SDL_ASYNC component: " + type);
            check(jar.getEntry("bms/player/beatoraja/input/InputDiagnostics.class") != null, "Missing input diagnostics");
            check(jar.getEntry("bms/player/beatoraja/input/InputPollingThread.class") != null, "Missing input polling lifecycle");
            for (String type : List.of("ObsController", "ObsWebSocket", "ObsTransport", "ObsControlCommand")) {
                check(jar.getEntry("bms/player/beatoraja/external/obs/" + type + ".class") != null, "Missing OBS component: " + type);
                check(jar.getEntry("bms/player/beatoraja/obs/" + type + ".class") == null, "Stale OBS component: " + type);
            }
            check(jar.getEntry("bms/player/beatoraja/input/midi/MidiInputProcessor.class") != null, "Missing MIDI input processor");
            check(jar.getEntry("bms/player/beatoraja/input/MidiInputProcessor.class") == null, "Stale MIDI input processor");
            check(jar.getEntry("bms/player/beatoraja/skin/SkinRenderTarget.class") != null, "Missing preview render target scope");
            check(jar.getEntry("bms/player/beatoraja/skin/text/SkinTextClipboard.class") != null, "Missing guarded text clipboard");
            for (String type : List.of("MacOsIme", "X11ImeBridge", "X11ImeSession", "X11ImePlatform"))
                check(jar.getEntry("bms/player/beatoraja/input/text/ime/" + type + ".class") != null, "Missing IME component: " + type);
            for (String type : List.of("MacOsImeBridge", "X11ImeNative"))
                check(jar.getEntry("bms/player/beatoraja/input/" + type + ".class") != null, "Missing legacy JNI entry point: " + type);
            check(jar.getEntry("bms/player/beatoraja/diagnostics/MemoryDiagnostics$Snapshot.class") != null, "Missing structured memory diagnostics");
            check(jar.getEntry("bms/player/beatoraja/video/BgrFrameConverter.class") != null, "Missing aligned movie conversion");
            check(jar.getEntry("bms/player/beatoraja/input/controller/ControllerInputDiagnostics.class") != null,
                    "Missing controller diagnostics");
            check(jar.getEntry("bms/player/beatoraja/input/mouse/MouseScratchDiagnostics.class") != null,
                    "Missing mouse scratch diagnostics");
            check(jar.getEntry("bms/player/beatoraja/input/mouse/MouseMotionQueue.class") != null, "Missing sampled mouse FIFO");
            check(jar.getEntry("bms/player/beatoraja/input/WindowDiagnostics.class") != null, "Missing window diagnostics");
            check(jar.getEntry("bms/player/beatoraja/util/GlfwWindowSupport.class") != null, "Missing Wayland window capability policy");
            check(jar.getEntry("bms/player/beatoraja/input/mouse/MouseScratchPosition.class") != null, "Missing Wayland endpoint sampler");
            check(jar.getEntry("bms/player/beatoraja/input/Lwjgl3InputCallbacks.class") != null,
                    "Missing native callback diagnostics");
            check(jar.getEntry("bms/player/beatoraja/input/keyboard/KeyboardEventQueue.class") != null
                    && jar.getEntry("bms/player/beatoraja/input/KeyboardJudgeQueue.class") != null, "Missing keyboard queues");
            check(jar.getEntry("bms/player/beatoraja/input/controller/ControllerEventQueue.class") != null
                    && jar.getEntry("bms/player/beatoraja/input/JudgeEventQueue.class") != null, "Missing shared/controller queues");
            check(jar.getEntry("bms/player/beatoraja/input/Lwjgl2ControllerManager.class") == null, "Retired raw manager remains");
            for (var entry : jar.stream().filter(e -> e.getName().startsWith("bms/player/beatoraja/input/controller/JInputControllerManager")
                    && e.getName().endsWith(".class")).toList()) {
                try (var in = jar.getInputStream(entry)) {
                    check(!new String(in.readAllBytes(), StandardCharsets.ISO_8859_1).contains("org/lwjgl/"),
                            "JInput manager must not reference LWJGL: " + entry.getName());
                }
            }
            check(jar.getEntry("bms/player/beatoraja/external/ScreenShotTwitterExporter.class") == null,
                    "Do not ship retired Twitter exporter");
            check(jar.getEntry("bms/player/beatoraja/external/ScreenShotFileExporter.class") != null,
                    "Screenshot file export must remain available");
            check(jar.getEntry("bms/player/beatoraja/build/DistributionSmokeTest.class") == null, "Do not ship tests");
            check(jar.getEntry("bms/player/beatoraja/audio/AudioBackendTestAssets.class") == null
                    && jar.getEntry("bms/player/beatoraja/build/AudioTestDistributionTest.class") == null,
                    "Do not ship audio fixture generator or verification classes");
            try (InputStream in = jar.getInputStream(jar.getEntry("bms/player/beatoraja/MainLoader.class"))) {
                byte[] header = in.readNBytes(8);
                check(header.length == 8 && header[6] == 0 && header[7] == 61, "Application must target Java 17");
            }
        }
        for (String file : List.of("bin/beatoraja", "bin/beatoraja.bat", "skin/default/select.json",
                "docs/windows-ime.md", "docs/external-tools-ja.md", "random/default.json",
                "docs/ci.md",
                "docs/ir-worker-recovery.md",
                "docs/ir-worker-isolation.md",
                "docs/wayland-compatibility.md",
                "docs/x11-ime.md", "native/linux/x11-ime.c", "scripts/prepare-x11-ime.py", "scripts/build-x11-ime.sh",
                "docs/macos-ime.md",
                "docs/audio-backend-measurement.md",
                "docs/distribution-smoke.md",
                "skin/default/play/play7.luaskin", "font/VL-Gothic-Regular.ttf", "folder/default.json",
                "defaultsound/guide-pg.wav", "natives/libjportaudio.dylib", "natives/libjportaudio.so", "LICENSE",
                "docs/input-diagnostics.md", "docs/input-shutdown.md", "docs/window-input-lifecycle.md", "docs/stage-framebuffer-hidpi.md", "docs/text-input-ime-clipboard.md", "docs/state-endurance.md", "docs/ffmpeg-decoder-alignment.md", "docs/keyboard-events.md", "docs/controller-events.md",
                "docs/mouse-scratch-diagnostics.md", "docs/mouse-scratch-events.md", "docs/window-hidpi-diagnostics.md",
                "docs/audio-diagnostics.md", "docs/frame-pacing-diagnostics.md", "docs/gl-bga-skin-integration.md")) {
            check(Files.isRegularFile(install.resolve(file)), "Missing distribution file: " + file);
        }
        for (String path : List.of("config_sys.json", "config.json", "songdata.db", "songinfo.db", "player", "test", "gl-integration", "build-gradle",
                "skin/default/select/background/Weaponhuman_BGA.wmv")) {
            check(!Files.exists(install.resolve(path)), "Private/local data in distribution: " + path);
        }
        check(Files.isDirectory(install.resolve("table")), "Initial launcher needs a table directory");
        if (System.getProperty("os.name").startsWith("Mac")) {
            byte[] nativeHeader = Files.readAllBytes(install.resolve("natives/libbeatoraja-ime.dylib"));
            int magic = java.nio.ByteBuffer.wrap(nativeHeader).getInt();
            check(magic == 0xcafebabe || magic == 0xcafebabf, "macOS IME must be a universal binary");
        }
        try (var zip = new ZipFile(args[3])) {
            check(zip.stream().noneMatch(e -> e.getName().matches(".*/beatoraja-[^/]+-all\\.jar")), "Fat JAR is a separate opt-in artifact");
            check(zip.stream().noneMatch(e -> e.getName().contains("packaged-game-test-agent")), "Never distribute the observer agent JAR");
            check(zip.stream().noneMatch(e -> e.getName().contains("/audio/mp3/")), "Never distribute MP3 regression fixtures");
            check(zip.stream().noneMatch(e -> e.getName().contains("ime-test.dylib")), "Never ship test-only AppKit JNI hooks");
            verifyAudioTestAssets(install, zip, args.length > 4 && Boolean.parseBoolean(args[4]));
            check(zip.stream().noneMatch(e -> e.getName().contains("/gl-integration/")
                    || e.getName().endsWith("/Lwjgl3BgaSkinIntegrationTest.class")), "Do not ship generated GL test media or tests");
        }
        try (var tables = Files.list(install.resolve("table"))) {
            check(tables.findAny().isEmpty(), "Do not ship local table data");
        }
        check(Files.readString(install.resolve("bin/beatoraja")).contains("cd \"$APP_HOME\""), "Unix working directory");
        check(Files.readString(install.resolve("bin/beatoraja.bat")).contains("cd /d \"%APP_HOME%\""), "Windows working directory");
        check(!Files.readString(install.resolve("bin/beatoraja")).contains("-XstartOnFirstThread"),
                "JavaFX parent must not inherit GLFW's Mac first-thread option");
        // To a file: a child whose output nobody reads stops once the pipe is full (4 KB on Windows).
        Path log = Files.createTempFile("distribution-probe", ".log");
        Process child = new ProcessBuilder(args[2], "-cp", args[1] + File.pathSeparator + install.resolve("lib") + File.separator + "*",
                DistributionSmokeTest.class.getName(), "--probe")
                .directory(install.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            boolean exited = child.waitFor(90, TimeUnit.SECONDS);
            System.out.print(new String(Files.readAllBytes(log), StandardCharsets.UTF_8));
            check(exited, "Packaged runtime probe timed out");
            check(child.exitValue() == 0, "Packaged runtime probe failed");
        } finally {
            if (child.isAlive()) child.destroyForcibly().waitFor();
            Files.deleteIfExists(log);
        }
        System.out.println("DistributionSmokeTest passed");
    }

    static void verifyAudioTestAssets(Path install, ZipFile zip, boolean included) throws Exception {
        Path root = install.resolve("audio-test");
        if (!included) {
            check(!Files.exists(root), "Audio fixtures must be opt-in in installDist");
            check(zip.stream().noneMatch(e -> e.getName().contains("/audio-test/")
                    || e.getName().endsWith("/audio-test")), "Audio fixtures must be opt-in in ZIP");
            return;
        }
        for (String name : List.of("README.txt", "measurements.csv", "SHA256SUMS")) {
            check(Files.isRegularFile(root.resolve(name)), "Missing audio fixture metadata: " + name);
            verifyAudioZipFile(zip, name, Files.readAllBytes(root.resolve(name)));
        }
        List<String> manifest = Files.readAllLines(root.resolve("SHA256SUMS"));
        check(manifest.size() == 12, "Audio fixture manifest must contain both sample rates");
        for (int rate : new int[] {44100, 48000}) {
            for (String name : List.of("timeline.wav", "silence.wav", "trigger.wav", "timeline.bms", "trigger.bms", "markers.csv")) {
                String path = rate + "/" + name;
                check(Files.isRegularFile(root.resolve(path)), "Missing audio fixture: " + path);
                byte[] installed = Files.readAllBytes(root.resolve(path));
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(installed));
                check(manifest.contains(hash + "  " + path), "Installed audio fixture hash: " + path);
                verifyAudioZipFile(zip, path, installed);
            }
        }
    }

    private static void verifyAudioZipFile(ZipFile zip, String path, byte[] installed) throws Exception {
        var entries = zip.stream().filter(e -> e.getName().endsWith("/audio-test/" + path)).toList();
        check(entries.size() == 1, "ZIP audio fixture: " + path);
        try (var input = zip.getInputStream(entries.get(0))) {
            check(java.util.Arrays.equals(installed, input.readAllBytes()), "ZIP audio fixture content: " + path);
        }
    }

    private static void probeRuntime() throws Exception {
        check(Runtime.version().feature() == 17, "Runtime probe must use Java 17");
        verifyClassOrigin("com.badlogic.gdx.Gdx", "gdx-1.14.2.jar");
        verifyClassOrigin("com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator", "gdx-freetype-1.14.2.jar");
        verifyClassOrigin("com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application", "gdx-backend-lwjgl3-1.14.2.jar");
        verifyClassOrigin("javazoom.jl.decoder.MP3Decoder", "jlayer-1.0.2-gdx.jar");
        verifyClassOrigin("javazoom.jl.decoder.Bitstream", "jlayer-1.0.2-gdx.jar");
        bms.player.beatoraja.audio.Mp3CompatibilityTest.main(new String[0]);
        bms.player.beatoraja.song.preview.PreviewMusicProcessorTest.main(new String[0]);
        verifyClassOrigin("org.lwjgl.glfw.GLFW", "lwjgl-glfw-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.system.MemoryUtil", "lwjgl-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.opengl.GL11", "lwjgl-opengl-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.openal.ALC10", "lwjgl-openal-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.system.jemalloc.JEmalloc", "lwjgl-jemalloc-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.stb.STBImage", "lwjgl-stb-3.4.3.jar");
        verifyClassOrigin("org.lwjgl.sdl.SDLJoystick", "lwjgl-sdl-3.4.3.jar");
        LwjglRuntimeCompatibilityTest.main(new String[0]);
        for (String retired : List.of("org.lwjgl.Sys", "org.lwjgl.input.Controllers", "com.badlogic.gdx.backends.lwjgl.LwjglApplication")) {
            try {
                Class.forName(retired, false, DistributionSmokeTest.class.getClassLoader());
                throw new AssertionError("LWJGL2 remains in installed runtime: " + retired);
            } catch (ClassNotFoundException expected) { }
        }
        verifyClassOrigin("com.badlogic.gdx.controllers.Controllers", "gdx-controllers-core-2.2.4.jar");
        verifyClassOrigin("com.badlogic.gdx.controllers.desktop.JamepadControllerManager", "gdx-controllers-desktop-2.2.4.jar");
        verifyClassOrigin("com.studiohartman.jamepad.ControllerManager", "jamepad-2.30.0.0.jar");
        verifyClassOrigin("net.java.games.input.ControllerEnvironment", "jinput-2.0.10.jar");
        verifyClassOrigin("net.java.games.util.plugins.Plugins", "jinput-2.0.10.jar");
        try {
            Class.forName("com.badlogic.gdx.controllers.desktop.OisControllers");
            throw new AssertionError("Do not ship the old OIS backend");
        } catch (ClassNotFoundException expected) {
            // The raw adapter must not share a classpath with the retired backend.
        }
        JInputControllerCompatibilityTest.main(new String[]{"--packaged"});
        bms.player.beatoraja.input.controller.JInputQueueRecoveryTest.main(new String[0]);
        bms.player.beatoraja.input.controller.ControllerLibraryCompatibilityTest.main(new String[0]);
        LibGdxCompatibilityTest.main(new String[0]);
        bms.player.beatoraja.SkinProjectionTest.main(new String[0]);
        bms.player.beatoraja.WindowModeControllerTest.main(new String[0]);
        bms.player.beatoraja.input.mouse.MouseScratchGeometryTest.main(new String[0]);
        DesktopActionsTest.main(new String[0]);
        InputDiagnosticsTest.main(new String[0]);
        bms.player.beatoraja.input.mouse.MouseScratchDiagnosticsTest.main(new String[0]);
        bms.player.beatoraja.input.mouse.MouseMotionQueueTest.main(new String[0]);
        KeyboardEventQueueTest.main(new String[0]);
        bms.player.beatoraja.input.keyboard.WindowsKeyboardMappingTest.main(new String[0]);
        bms.player.beatoraja.input.controller.ControllerEventQueueTest.main(new String[0]);
        bms.player.beatoraja.input.controller.SdlRawControllerTest.main(new String[0]);
        KeyboardJudgeCompatibilityTest.main(new String[0]);
        for (String name : List.of("org.apache.commons.compress.archivers.zip.ZipFile",
                "org.apache.commons.dbutils.QueryRunner", "org.apache.commons.io.IOUtils",
                "org.apache.commons.codec.digest.DigestUtils", "org.apache.commons.lang3.ArrayUtils",
                "org.sqlite.JDBC", "org.slf4j.LoggerFactory",
                "org.bytedeco.javacpp.Pointer", "org.bytedeco.javacv.FFmpegFrameGrabber",
                "org.bytedeco.ffmpeg.global.avcodec", "com.github.junrar.Archive")) {
            Class<?> type = Class.forName(name, false, DistributionSmokeTest.class.getClassLoader());
            String resource = name.replace('.', '/') + ".class";
            var resources = type.getClassLoader().getResources(resource);
            check(resources.hasMoreElements(), "Missing runtime class: " + name);
            resources.nextElement();
            check(!resources.hasMoreElements(), "Duplicate runtime class: " + name);
            String jarName = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .getFileName().toString();
            check(CENTRAL_JARS.containsKey(jarName), "Unexpected runtime JAR for " + name + ": " + jarName);
        }
        try {
            Class.forName("twitter4j.Twitter", false, DistributionSmokeTest.class.getClassLoader());
            throw new AssertionError("Do not ship Twitter4J");
        } catch (ClassNotFoundException expected) {
            // The retired dependency must not be present in the packaged runtime.
        }
        for (String name : List.of("bms.player.beatoraja.MainLoader", "bms.player.beatoraja.ir.IRWorkerMain",
                "javafx.fxml.FXMLLoader", "com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application",
                "org.bytedeco.javacv.FFmpegFrameGrabber")) {
            Class.forName(name, false, DistributionSmokeTest.class.getClassLoader()).getDeclaredMethods();
        }
        var mapper = Class.forName("com.fasterxml.jackson.databind.ObjectMapper").getConstructor().newInstance();
        RarSongArchiveTest.main(new String[0]);
        bms.player.beatoraja.song.archive.ZipSongArchiveTest.main(new String[0]);
        CommonsCompatibilityTest.main(new String[0]);
        DatabaseRuntimeCompatibilityTest.main(new String[0]);
        check(mapper != null, "Bundled Jackson initialization");
        Class.forName("org.sqlite.JDBC");
        try (var connection = DriverManager.getConnection("jdbc:sqlite::memory:")) {
            check(connection.isValid(1), "Bundled SQLite runtime");
        }
        var lua = new SkinLuaAccessor(false);
        try {
            lua.setDirectory(Path.of("skin/default"));
            lua.exec("assert(1 + 2 == 3)");
        } finally {
            lua.dispose();
        }
        for (String resource : List.of("bms/player/beatoraja/launcher/PlayConfigurationView.fxml",
                "resources/UIResources.properties", "glsl/ffmpeg.frag")) {
            check(DistributionSmokeTest.class.getClassLoader().getResource(resource) != null, "Missing JAR resource: " + resource);
        }
        System.out.println("Packaged Java 17 runtime, JavaFX, LWJGL3, JInput, Jackson, SQLite, Lua and resources OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void verifyCentralJars(Path install, Path archive) throws Exception {
        try (var files = Files.list(install.resolve("lib")); var zip = new ZipFile(archive.toFile())) {
            var names = files.map(p -> p.getFileName().toString()).toList();
            var entries = zip.stream().toList();
            var prefixes = List.of("commons-", "sqlite-jdbc-", "slf4j-api-",
                    "javacpp-", "javacv-", "ffmpeg-", "junrar-", "jlayer-");
            var expectedNames = CENTRAL_JARS.keySet().stream().sorted().toList();
            check(names.stream().filter(n -> prefixes.stream().anyMatch(n::startsWith)).sorted().toList()
                    .equals(expectedNames), "Installed Central dependency/native set changed");
            check(entries.stream().filter(e -> e.getName().contains("/lib/"))
                    .map(e -> e.getName().substring(e.getName().lastIndexOf('/') + 1))
                    .filter(n -> prefixes.stream().anyMatch(n::startsWith)).sorted().toList()
                    .equals(expectedNames), "ZIP Central dependency/native set changed");
            for (var expected : CENTRAL_JARS.entrySet()) {
                String name = expected.getKey();
                try (var in = Files.newInputStream(install.resolve("lib").resolve(name))) {
                    check(expected.getValue().equals(sha256(in)), "Installed dependency changed: " + name);
                }
                var matching = entries.stream().filter(e -> e.getName().endsWith("/lib/" + name)).toList();
                check(matching.size() == 1, "Missing or duplicate ZIP dependency: " + name);
                try (var in = zip.getInputStream(matching.get(0))) {
                    check(expected.getValue().equals(sha256(in)), "ZIP dependency changed: " + name);
                }
            }
            for (String obsolete : List.of("commons-dbutils.jar", "sqlite-jdbc.jar", "javacpp.jar",
                    "javacv.jar", "javacv-platform.jar", "ffmpeg.jar", "ffmpeg-platform.jar", "junrar.jar")) {
                check(!names.contains(obsolete), "Local duplicate in install: " + obsolete);
                check(entries.stream().noneMatch(e -> e.getName().endsWith("/lib/" + obsolete)),
                        "Local duplicate in ZIP: " + obsolete);
            }
        }
        System.out.println("Central dependencies match pinned versions and hashes in install and ZIP");
    }

    private static String sha256(InputStream in) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        for (int read; (read = in.read(buffer)) != -1;) digest.update(buffer, 0, read);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void verifyClassOrigin(String name, String expectedJar) throws Exception {
        ClassLoader loader = DistributionSmokeTest.class.getClassLoader();
        var type = Class.forName(name, false, loader);
        var resources = loader.getResources(name.replace('.', '/') + ".class");
        check(resources.hasMoreElements(), "Missing runtime class: " + name);
        resources.nextElement();
        check(!resources.hasMoreElements(), "Duplicate runtime class: " + name);
        check(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).getFileName()
                .toString().equals(expectedJar), "Wrong dependency version for " + name);
        type.getDeclaredMethods();
    }

    private static void verifyGraphicsJars(Path install, Path archive) throws Exception {
        try (var files = Files.list(install.resolve("lib")); var zip = new ZipFile(archive.toFile())) {
            var expected = GRAPHICS_JARS.stream().sorted().toList();
            var names = files.map(p -> p.getFileName().toString()).filter(DistributionSmokeTest::isGraphicsJar)
                    .sorted().toList();
            check(names.equals(expected), "Wrong/duplicate installed libGDX, controller or LWJGL JARs: " + names);
            var entries = zip.stream().filter(e -> e.getName().contains("/lib/"))
                    .filter(e -> {
                        String name = e.getName().substring(e.getName().lastIndexOf('/') + 1);
                        return isGraphicsJar(name);
                    }).toList();
            check(entries.stream().map(e -> e.getName().substring(e.getName().lastIndexOf('/') + 1))
                    .sorted().toList().equals(expected), "Wrong libGDX/LWJGL ZIP dependencies");
            for (var entry : entries) {
                String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                try (var installed = Files.newInputStream(install.resolve("lib").resolve(name));
                        var zipped = zip.getInputStream(entry)) {
                    String hash = sha256(installed);
                    check(hash.equals(sha256(zipped)), "ZIP graphics JAR differs: " + name);
                    if (CONTROLLER_JARS.containsKey(name)) {
                        check(hash.equals(CONTROLLER_JARS.get(name)), "Controller dependency changed: " + name);
                    }
                }
            }
        }
    }

    private static boolean isGraphicsJar(String name) {
        return name.startsWith("gdx") || name.startsWith("lwjgl") || name.startsWith("jamepad");
    }

    private static void verifyJInputJars(Path install, Path archive) throws Exception {
        try (var files = Files.list(install.resolve("lib")); var zip = new ZipFile(archive.toFile())) {
            var expected = JINPUT_JARS.keySet().stream().sorted().toList();
            check(files.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("jinput") || n.startsWith("jutils"))
                    .sorted().toList().equals(expected), "JInput runtime set changed");
            var entries = zip.stream().filter(e -> e.getName().contains("/lib/"))
                    .filter(e -> {
                        String name = e.getName().substring(e.getName().lastIndexOf('/') + 1);
                        return name.startsWith("jinput") || name.startsWith("jutils");
                    }).toList();
            check(entries.stream().map(e -> e.getName().substring(e.getName().lastIndexOf('/') + 1))
                    .sorted().toList().equals(expected), "JInput ZIP set changed");
            for (var entry : entries) {
                String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
                try (var installed = Files.newInputStream(install.resolve("lib").resolve(name));
                        var zipped = zip.getInputStream(entry)) {
                    check(JINPUT_JARS.get(name).equals(sha256(installed)), "JInput runtime binary changed: " + name);
                    check(JINPUT_JARS.get(name).equals(sha256(zipped)), "JInput ZIP binary changed: " + name);
                }
            }
        }
    }
}

package bms.player.beatoraja.diagnostics;

import bms.player.beatoraja.AudioConfig;
import bms.player.beatoraja.MainController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local breadcrumbs survive native faults, including termination without a shutdown hook. */
public final class CrashReport {
    private static final Path DIRECTORY = Path.of("diagnostics", "crashes");
    private static final Pattern SESSION = Pattern.compile("session-(\\d+)-(\\d+)\\.txt");
    private static final Pattern SIGNAL = Pattern.compile("(?m)^# +((?:EXCEPTION_|SIG)[A-Z_]+|Internal Error)\\b");
    private static final Pattern MODULE = Pattern.compile(
            "(?im)^# Problematic frame:\\R# [CV] +\\[([a-z0-9_.-]+(?:\\.dll|\\.so(?:\\.[0-9]+)*|\\.dylib))\\s*\\+\\s*(0x[0-9a-f]+)]");
    private static Path current;

    private CrashReport() {}

    public static synchronized void start(boolean game) {
        try {
            Files.createDirectories(DIRECTORY);
            var process = ProcessHandle.current();
            long start = process.info().startInstant().orElseGet(Instant::now).toEpochMilli();
            Path file = DIRECTORY.resolve("session-" + process.pid() + "-" + start + ".txt");
            Files.writeString(file, MainController.getVersion() + " / " + (game ? "game" : "launcher")
                    + "\nOS: " + property("os.name") + " " + property("os.version") + " " + property("os.arch")
                    + "\nJava: " + property("java.version") + "\n", StandardOpenOption.CREATE_NEW);
            current = file;
            step("startup");
        } catch (IOException | RuntimeException ignored) {
            // Read-only distributions must still run.
        }
    }

    private static String property(String name) {
        String value = System.getProperty(name, "");
        return value.matches("[a-zA-Z0-9 ._+-]{1,64}") ? value : "unknown";
    }

    public static void audio(AudioConfig config) {
        step("configured " + config.getDriver() + " rate=" + config.getSampleRate()
                + " buffer=" + config.getDeviceBufferSize() + asio(config.getDriverName()));
    }

    public static String asio(String name) {
        return name != null && name.toUpperCase(Locale.ROOT).contains("ASIO4ALL") ? " ASIO4ALL" : "";
    }

    /** Only pass fixed labels and numeric settings. Never log paths, device names or user input. */
    public static synchronized void step(String label) {
        if (current == null) return;
        try {
            if (Files.size(current) < 8192)
                Files.writeString(current, Instant.now() + " " + label + "\n", StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {}
    }

    public static void failure(Throwable error) {
        for (int depth = 0; error != null && depth < 4; depth++, error = error.getCause()) {
            step(error.getClass().getName());
            int count = 0;
            for (var frame : error.getStackTrace()) {
                if (count++ == 8) break;
                step("  " + frame.getClassName() + "." + frame.getMethodName() + ":" + frame.getLineNumber());
            }
        }
    }

    public static synchronized void complete() {
        if (current == null) return;
        try {
            Files.deleteIfExists(current);
        } catch (IOException | RuntimeException ignored) {}
        current = null;
    }

    public static String recover() {
        return recover(DIRECTORY, Path.of("."));
    }

    // Keep only the newest interrupted run. A live sibling may still be using the same installation.
    static String recover(Path directory, Path workingDirectory) {
        Path latest = directory.resolve("latest.txt");
        String report = null;
        long newest = -1;
        try (var files = Files.newDirectoryStream(directory, "session-*.txt")) {
            for (Path file : files) {
                var match = SESSION.matcher(file.getFileName().toString());
                if (!match.matches() || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    long pid = Long.parseLong(match.group(1));
                    long start = Long.parseLong(match.group(2));
                    var live = ProcessHandle.of(pid);
                    if (live.isPresent() && live.get().info().startInstant()
                            .map(time -> time.toEpochMilli() == start).orElse(true)) continue;
                    long modified = Files.getLastModifiedTime(file).toMillis();
                    if (modified > newest) {
                        String body = prefix(file, 10000);
                        Path fatal = workingDirectory.resolve("hs_err_pid" + pid + ".log");
                        if (Files.isRegularFile(fatal, LinkOption.NOFOLLOW_LINKS)
                                && Files.getLastModifiedTime(fatal).toMillis() >= start) {
                            body += nativeSummary(prefix(fatal, 16384));
                        }
                        Files.writeString(latest, body, LinkOption.NOFOLLOW_LINKS, StandardOpenOption.CREATE,
                                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                        report = body;
                        newest = modified;
                    }
                    Files.deleteIfExists(file);
                } catch (IOException | RuntimeException ignored) {}
            }
        } catch (IOException | RuntimeException ignored) {}
        return report;
    }

    private static String nativeSummary(String header) {
        var signal = SIGNAL.matcher(header);
        var module = MODULE.matcher(header);
        return (signal.find() ? "JVM: " + signal.group(1) + "\n" : "")
                + (module.find() ? "Frame: " + module.group(1) + "+" + module.group(2) + "\n" : "");
    }

    private static String prefix(Path file, int limit) throws IOException {
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            return new String(input.readNBytes(limit), StandardCharsets.UTF_8);
        }
    }

    public static String latest() {
        try {
            return prefix(DIRECTORY.resolve("latest.txt"), 11000);
        } catch (IOException | RuntimeException ignored) {
            return "";
        }
    }
}

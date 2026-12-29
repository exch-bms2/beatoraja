package bms.player.beatoraja.diagnostics;

import bms.player.beatoraja.AudioConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class CrashReportTest {
    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            CrashReport.start("test version", true);
            if (CrashReport.recover() != null) throw new AssertionError("active session");
            if ("clean".equals(args[0])) {
                CrashReport.complete();
                return;
            }
            CrashReport.audio(AudioConfig.DriverType.PortAudio, 48000, 256, "private device Asio4All v2");
            CrashReport.failure(new IllegalStateException("private message"));
            Files.writeString(Path.of("hs_err_pid" + ProcessHandle.current().pid() + ".log"),
                    "#  EXCEPTION_ACCESS_VIOLATION (0xc0000005) at pc=0x1234\r\n"
                    + "# Problematic frame:\r\n# C  [asio4all64.dll+0x12ab]\r\nCommand Line: private token");
            Runtime.getRuntime().halt(23);
        }

        Path root = Files.createTempDirectory("crash-report");
        Path directory = root.resolve("diagnostics/crashes");
        try {
            run(root, "clean", 0);
            assert CrashReport.recover(directory, root) == null;
            run(root, "crash", 23);
            String report = CrashReport.recover(directory, root);
            assert report != null && report.contains("ASIO4ALL") && report.contains("PortAudio rate=48000 buffer=256")
                    && report.startsWith("test version / game") : report;
            assert report.contains("IllegalStateException") && report.contains("CrashReportTest.main") : report;
            assert report.contains("EXCEPTION_ACCESS_VIOLATION") && report.contains("asio4all64.dll+0x12ab") : report;
            assert !report.contains("private") && !report.contains("0x1234") : report;
            assert CrashReport.recover(directory, root) == null;
            assert Files.readString(directory.resolve("latest.txt")).equals(report);
        } finally {
            try (var files = Files.walk(root)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }

    private static void run(Path root, String mode, int expected) throws Exception {
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), CrashReportTest.class.getName(), mode)
                .directory(root.toFile()).inheritIO().start();
        if (process.waitFor() != expected) throw new AssertionError(mode);
    }
}

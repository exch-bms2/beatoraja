"""CI-only preflight and coverage reporting. No player configuration or environment dump."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shlex
import sys

ROOT = Path(__file__).resolve().parents[2]
STAGES = {
    "java": "Java 17 / JavaFX setup",
    "gradle": "Gradle setup and wrapper validation",
    "preflight": "Build inputs and CI helper regressions",
    "build": "Java build, standalone regressions and distribution contents",
    "zip": "Extracted-ZIP native loading and probe process exit (no GUI/device)",
    "native": "Pinned X11 native compilation and fake-server C/JNI regressions",
    "artifact": "X11 ELF/dependencies/exports and extracted-ZIP JNI ABI",
    "gl": "Xvfb/Mesa GL pixels, editing, synthetic focus, short lifetimes and packaged Launcher/game lifecycle",
}
MANUAL = (
    "Normal immediate Launcher exit timing, physical-device/IR-process shutdown and additional user configurations",
    "Physical audio playback, speed/dropouts/latency and PortAudio ASIO/CoreAudio/ALSA",
    "Physical JInput/keyboard/mouse timing, assignments, POV/JKOC and scratch feel",
    "Physical GPU/driver rendering, wider BGA codec coverage, real gameplay and long memory/VRAM endurance",
    "Japanese IME server/OS conversion, cancellation, candidates and rapid focus changes",
    "Mixed-monitor HiDPI, fullscreen, native Wayland and compositor pointer locking",
    "ARM-native, 32-bit, other OS versions and release signing/Gatekeeper",
)


def jdk_release(home):
    values = {}
    for line in (Path(home) / "release").read_text(encoding="utf-8").splitlines():
        key, sep, value = line.partition("=")
        if sep:
            parsed = shlex.split(value)
            values[key] = parsed[0] if parsed else ""
    return values


def preflight(root, java_home, x11=False, gl=False):
    required = ["gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar",
                "gradle/wrapper/gradle-wrapper.properties", "build.gradle.kts", "settings.gradle.kts",
                "test/bms/player/beatoraja/build/DistributionSmokeTest.java",
                "test/bms/player/beatoraja/build/PackagedZipSmokeTest.java"]
    for line in (root / "gradle/distribution-files.txt").read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            required.append(line)
    required += [f"lib/{name}" for name in (
        "java-discord-rpc-2.0.1-all.jar", "jbms-parser.jar", "jbmstable-parser.jar",
        "jflac-codec-1.5.3.jar", "jportaudio.jar", "tarsosdsp-latest.jar")]
    if not any((root / "lib" / name).is_file() for name in ("luaj-jse-3.0.2-custom.jar", "luaj-jse.jar")):
        required.append("lib/luaj-jse.jar (or luaj-jse-3.0.2-custom.jar)")
    if x11:
        required += ["scripts/build-x11-ime.sh", "scripts/prepare-x11-ime.py", "native/linux/x11-ime.c",
                     "test/native/linux/x11-ime-test.c", "test/native/linux/test-prepare.py",
                     "test/bms/player/beatoraja/build/X11ImeArtifactTest.java"]
    if gl:
        required += [".github/scripts/linux-gl.sh", "test/bms/player/beatoraja/build/GlTestDiagnostics.java",
                     "test/bms/player/beatoraja/build/GlTestDiagnosticsTest.java",
                     "test/bms/player/beatoraja/build/GlTestDiagnosticsFailureTest.java",
                     "test/bms/player/beatoraja/build/PackagedGameAgent.java",
                     "test/bms/player/beatoraja/build/PackagedGameSupport.java",
                     "test/bms/player/beatoraja/build/PackagedGameIntegrationTest.java",
                     "test/bms/player/beatoraja/build/PackagedGameFixtureTest.java",
                     "test/bms/player/beatoraja/video/Lwjgl3BgaSkinIntegrationTest.java",
                     "test/bms/player/beatoraja/video/Lwjgl3StateEnduranceTest.java",
                     "test/bms/player/beatoraja/skin/text/Lwjgl3StageFramebufferTest.java",
                     "test/bms/player/beatoraja/skin/text/Lwjgl3TextInputTest.java",
                     "test/bms/player/beatoraja/input/Lwjgl3WindowInputLifecycleTest.java"]
    missing = [name for name in required if not (root / name).is_file()]
    if missing:
        raise ValueError("Missing checkout inputs; commit the required sources/assets/wrapper: " + ", ".join(missing))
    if java_home is None:
        raise ValueError("JAVA_HOME must point to a JavaFX-enabled JDK 17")
    home = Path(java_home)
    values = jdk_release(home)
    if not re.fullmatch(r"17(?:[.+-].*)?", values.get("JAVA_VERSION", "")):
        raise ValueError("CI requires Java 17, not " + values.get("JAVA_VERSION", "unknown"))
    for module in ("javafx.controls.jmod", "javafx.fxml.jmod"):
        if not (home / "jmods" / module).is_file():
            raise ValueError("Missing JavaFX jmod: " + module)
    if values.get("OS_ARCH", "").lower() not in ("amd64", "x86_64"):
        raise ValueError("This CI matrix validates x64 only; existing native coverage does not establish ARM support")
    print(f"Preflight passed: {len(required)} checkout inputs, Java {values['JAVA_VERSION']}, JavaFX, x64")


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def report(root, environ):
    job = environ.get("CI_JOB_LABEL", "local")
    if not re.fullmatch(r"[a-z0-9-]+", job):
        raise ValueError("Invalid CI job label")
    statuses = {}
    job_outcome = environ.get("CI_JOB_OUTCOME", "")
    if job_outcome not in ("success", "failure", "cancelled", ""):
        raise ValueError("Invalid job outcome")
    for stage in STAGES:
        outcome = environ.get("CI_" + stage.upper() + "_OUTCOME", "")
        if outcome not in ("success", "failure", "skipped", "cancelled", ""):
            raise ValueError("Invalid step outcome: " + stage)
        statuses[stage] = {"success": "PASS", "failure": "FAIL", "cancelled": "CANCELLED"}.get(outcome, "NOT_RUN")
    # Inventories are not success evidence: a stale/partial ZIP must never imply a passing stage.
    archives = [{"file": path.name, "sha256": sha256(path), "bytes": path.stat().st_size}
                for path in sorted((root / "build-gradle/distributions").glob("*.zip"))]
    try:
        java = jdk_release(environ["JAVA_HOME"]) if environ.get("JAVA_HOME") else {}
    except (OSError, ValueError):
        java = {}
    payload = {"job": job, "os": platform.system(), "hostArchitecture": platform.machine(),
               "statusAtReport": {"success": "PASS", "failure": "FAIL", "cancelled": "CANCELLED"}.get(job_outcome, "NOT_CONFIRMED"),
               "javaArchitecture": java.get("OS_ARCH", "unknown"), "javaVersion": java.get("JAVA_VERSION", "unknown"),
               "commit": environ.get("GITHUB_SHA", ""), "runId": environ.get("GITHUB_RUN_ID", ""),
               "checks": statuses, "archives": archives,
               "manualChecks": [{"item": item, "status": "NOT_TESTED"} for item in MANUAL]}
    lines = [f"## Java 17 CI: {job}", "", "CI-only evidence; not a real-device acceptance report.",
             "Verification status at reporting (before artifact upload): " + payload["statusAtReport"], "",
             "| Check | Status |", "| --- | --- |"]
    lines += [f"| {label} | {statuses[stage]} |" for stage, label in STAGES.items()]
    lines += ["", "### Requires Target-Machine Testing", ""]
    lines += [f"- NOT TESTED: {item}" for item in MANUAL]
    if archives:
        lines += ["", "### ZIP Inventory (Not Pass Evidence)", ""]
        lines += [f"- `{item['file']}` SHA-256 `{item['sha256']}`" for item in archives]
    text = "\n".join(lines) + "\n"
    output = root / "build-gradle/ci"
    output.mkdir(parents=True, exist_ok=True)
    (output / "coverage.json").write_text(json.dumps(payload, ensure_ascii=True, indent=2) + "\n", encoding="utf-8")
    (output / "coverage.md").write_text(text, encoding="utf-8")
    if environ.get("GITHUB_STEP_SUMMARY"):
        with Path(environ["GITHUB_STEP_SUMMARY"]).open("a", encoding="utf-8") as stream:
            stream.write(text)
    print(text)
    return payload


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    check = commands.add_parser("preflight")
    check.add_argument("--x11", action="store_true")
    check.add_argument("--gl", action="store_true")
    commands.add_parser("report")
    args = parser.parse_args()
    try:
        if args.command == "preflight":
            preflight(ROOT, os.environ.get("JAVA_HOME"), args.x11, args.gl)
        else:
            report(ROOT, os.environ)
    except (OSError, ValueError) as failure:
        print(str(failure), file=sys.stderr)
        sys.exit(1)

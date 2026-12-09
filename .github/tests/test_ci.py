import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("ci_helper", ROOT / ".github/scripts/ci.py")
CI = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CI)


class CiTest(unittest.TestCase):
    def fixture(self, root):
        paths = ["gradlew", "gradlew.bat", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties",
                 "build.gradle.kts", "settings.gradle.kts", "font/fixture.ttf",
                 "test/bms/player/beatoraja/build/DistributionSmokeTest.java", "test/bms/player/beatoraja/build/PackagedZipSmokeTest.java"]
        paths += ["lib/" + name for name in ("java-discord-rpc-2.0.1-all.jar", "jbms-parser.jar", "jbmstable-parser.jar",
                                            "jflac-codec-1.5.3.jar", "jportaudio.jar", "tarsosdsp-latest.jar", "luaj-jse.jar")]
        for name in paths:
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b"fixture")
        (root / "gradle/distribution-files.txt").write_text("# allowlist\nfont/fixture.ttf\n", encoding="utf-8")
        home = root / "jdk"
        (home / "jmods").mkdir(parents=True)
        (home / "release").write_text('JAVA_VERSION="17.0.12"\nOS_ARCH="x86_64"\n', encoding="utf-8")
        for name in ("javafx.controls.jmod", "javafx.fxml.jmod"):
            (home / "jmods" / name).touch()
        return home

    def test_preflight_and_legacy_lua_choice(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            home = self.fixture(root)
            with contextlib.redirect_stdout(io.StringIO()):
                CI.preflight(root, home)
                (root / "lib/luaj-jse.jar").rename(root / "lib/luaj-jse-3.0.2-custom.jar")
                CI.preflight(root, home)

    def test_missing_checkout_inputs(self):
        for name in ("gradlew", "gradle/wrapper/gradle-wrapper.jar", "font/fixture.ttf",
                     "test/bms/player/beatoraja/build/DistributionSmokeTest.java", "lib/jbms-parser.jar", "lib/luaj-jse.jar"):
            with self.subTest(name=name), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                home = self.fixture(root)
                (root / name).unlink()
                with self.assertRaisesRegex(ValueError, "Missing checkout inputs"):
                    CI.preflight(root, home)

    def test_wrong_jdk_and_missing_fx(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            home = self.fixture(root)
            (home / "release").write_text('JAVA_VERSION="21.0.1"\n', encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "Java 17"):
                CI.preflight(root, home)
            (home / "release").write_text('JAVA_VERSION="17.0.12"\n', encoding="utf-8")
            (home / "jmods/javafx.fxml.jmod").unlink()
            with self.assertRaisesRegex(ValueError, "JavaFX"):
                CI.preflight(root, home)

    def test_x11_inputs_are_required(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            home = self.fixture(root)
            with self.assertRaisesRegex(ValueError, "x11-ime.c"):
                CI.preflight(root, home, True)

    def test_gl_inputs_are_required(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            home = self.fixture(root)
            with self.assertRaisesRegex(ValueError, "GlTestDiagnostics.java"):
                CI.preflight(root, home, gl=True)

    def test_gl_report_requires_successful_step_not_image_existence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            images = root / "build-gradle/ci/gl"
            images.mkdir(parents=True)
            (images / "failure.png").write_bytes(b"old image")
            for outcome, expected in (("success", "PASS"), ("failure", "FAIL"), ("skipped", "NOT_RUN")):
                with self.subTest(outcome=outcome), contextlib.redirect_stdout(io.StringIO()):
                    result = CI.report(root, {"CI_GL_OUTCOME": outcome})
                    self.assertEqual(result["checks"]["gl"], expected)
                    self.assertTrue(all(check["status"] == "NOT_TESTED" for check in result["manualChecks"]))

    @unittest.skipIf(os.name == "nt", "Unix shell runner; tested on Linux/macOS, not Windows")
    def test_gl_shell_preserves_failures_through_tee(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            script = root / ".github/scripts/linux-gl.sh"
            script.parent.mkdir(parents=True)
            shutil.copyfile(ROOT / ".github/scripts/linux-gl.sh", script)
            tools = root / "tools"
            tools.mkdir()
            for name, body in {"uname": "echo Linux", "glxinfo": "echo fixture-glx; exit 0"}.items():
                path = tools / name
                path.write_text("#!/usr/bin/env bash\n" + body + "\n", encoding="utf-8")
                path.chmod(0o700)
            (root / "gradlew").write_text("echo expected-gradle-failure\nexit 23\n", encoding="utf-8")
            env = {"PATH": str(tools) + os.pathsep + os.environ["PATH"], "DISPLAY": ":99",
                   "LIBGL_ALWAYS_SOFTWARE": "true", "GALLIUM_DRIVER": "llvmpipe"}
            result = subprocess.run(["bash", str(script)], env=env, capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 23, result.stderr)
            self.assertIn("expected-gradle-failure", (root / "build-gradle/ci/gl-tests.log").read_text())
            # A display/GLX startup failure must stop before Gradle and must not turn into a skip/pass.
            (tools / "glxinfo").write_text("#!/usr/bin/env bash\necho expected-glx-failure\nexit 19\n", encoding="utf-8")
            result = subprocess.run(["bash", str(script)], env=env, capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 19, result.stderr)
            env.pop("DISPLAY")
            result = subprocess.run(["bash", str(script)], env=env, capture_output=True, text=True, timeout=15)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("failure, not a skip", result.stderr)

    def test_report_never_promotes_manual_or_skipped_checks(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            summary = root / "summary.md"
            env = {"CI_JOB_LABEL": "linux-x64", "CI_BUILD_OUTCOME": "success", "CI_ZIP_OUTCOME": "skipped",
                   "GITHUB_STEP_SUMMARY": str(summary)}
            with contextlib.redirect_stdout(io.StringIO()):
                result = CI.report(root, env)
            self.assertEqual(result["checks"]["build"], "PASS")
            self.assertEqual(result["checks"]["zip"], "NOT_RUN")
            self.assertEqual(result["checks"]["native"], "NOT_RUN")
            self.assertTrue(all(item["status"] == "NOT_TESTED" for item in result["manualChecks"]))
            self.assertEqual(json.loads((root / "build-gradle/ci/coverage.json").read_text()), result)
            self.assertIn("NOT TESTED", summary.read_text())

    def test_stale_zip_is_not_success_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            output = root / "build-gradle/distributions"
            output.mkdir(parents=True)
            (output / "old.zip").write_bytes(b"stale")
            with contextlib.redirect_stdout(io.StringIO()):
                result = CI.report(root, {"CI_JOB_LABEL": "windows-x64", "CI_BUILD_OUTCOME": "failure", "CI_ZIP_OUTCOME": "cancelled"})
            self.assertEqual(result["checks"]["build"], "FAIL")
            self.assertEqual(result["checks"]["zip"], "CANCELLED")
            self.assertEqual(result["archives"][0]["sha256"], CI.sha256(output / "old.zip"))

    def test_setup_failure_is_visible_without_running_build(self):
        with tempfile.TemporaryDirectory() as directory:
            with contextlib.redirect_stdout(io.StringIO()):
                result = CI.report(Path(directory), {"CI_JOB_OUTCOME": "failure", "CI_GRADLE_OUTCOME": "failure"})
            self.assertEqual(result["statusAtReport"], "FAIL")
            self.assertEqual(result["checks"]["gradle"], "FAIL")
            self.assertEqual(result["checks"]["build"], "NOT_RUN")

    def test_arm_jdk_is_not_mislabeled_x64(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            home = self.fixture(root)
            (home / "release").write_text('JAVA_VERSION="17.0.12"\nOS_ARCH="aarch64"\n', encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "x64"):
                CI.preflight(root, home)

    def test_invalid_report_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            with self.assertRaises(ValueError):
                CI.report(Path(directory), {"CI_JOB_LABEL": "unsafe\nlabel"})
            with self.assertRaises(ValueError):
                CI.report(Path(directory), {"CI_BUILD_OUTCOME": "PASS"})

    def test_workflow_security_and_coverage_policy(self):
        # Policy checks, not a substitute for actionlint/GitHub's YAML/schema validation.
        text = (ROOT / ".github/workflows/java17.yml").read_text(encoding="utf-8")
        for forbidden in ("pull_request_target", "secrets.", "contents: write", "continue-on-error", "self-hosted"):
            self.assertNotIn(forbidden, text)
        uses = re.findall(r"uses:\s*(\S+)", text)
        self.assertGreaterEqual(len(uses), 4)
        self.assertTrue(all(re.fullmatch(r"(?:actions/(?:checkout|setup-java|upload-artifact)|gradle/actions/setup-gradle)@[0-9a-f]{40}", item) for item in uses))
        for required in ("windows-2022", "ubuntu-24.04", "macos-15-intel", "java-package: jdk+fx", "architecture: x64",
                         "fail-fast: false", "contents: read", "persist-credentials: false", "validate-wrappers: true",
                         "packagedZipSmokeTest", "x11ImeArtifactTest -Px11Ime=true", "x11ImeNativeTest", "x11ImePatchTest",
                         "set -o pipefail", "if: always()", "CI_ARTIFACT_OUTCOME", "CI_ZIP_OUTCOME"):
            self.assertIn(required, text)
        for required in ("linux-gl:", "xvfb-run", "libgl1-mesa-dri", "GALLIUM_DRIVER: llvmpipe",
                         "LIBGL_ALWAYS_SOFTWARE: 'true'", "CI_GL_OUTCOME", "preflight --gl",
                         "build-gradle/state-endurance/*.csv", "build-gradle/gl-integration/*.png"):
            self.assertIn(required, text)
        self.assertIn("build-gradle/packaged-game/diagnostics/", text)
        self.assertIn("libgtk-3-0t64", text)
        runner = (ROOT / ".github/scripts/linux-gl.sh").read_text(encoding="utf-8")
        for required in ("set -euo pipefail", "glxinfo -B", "--continue --no-parallel", "linuxGlIntegrationTest",
                         "-PglTestRequireMesa=true", "-PglIntegrationCycles=3", "-PenduranceCycles=6", "-PenduranceTimeoutMinutes=3"):
            self.assertIn(required, runner)


if __name__ == "__main__":
    unittest.main()

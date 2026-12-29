# Java 17 CI and verification boundaries

## OS matrix

`.github/workflows/java17.yml` runs on push, pull_request and workflow_dispatch.
Windows 2022 x64, Ubuntu 24.04 x64 and macOS 15 Intel use Liberica Java 17
**jdk+fx**. The existing FFmpeg/JInput/native set does not establish ARM-native
support. JDK 17 patches may advance; application dependency versions do not.

Each ordinary matrix leg runs the existing tasks:

```sh
bash ./gradlew --no-daemon --stacktrace --console=plain --continue build
bash ./gradlew --no-daemon --stacktrace --console=plain packagedZipSmokeTest
```

`build` includes standalone main()-based regressions and installed/ZIP content
checks. The ZIP task extracts into a path containing spaces, loads the production
`lib/*` runtime and waits for its native probe PID to exit. No GL window, Launcher
UI or sound device is opened. Test subprocesses also use Java 17. Individual
programs may skip platform/privilege-specific cases: inspect logs, rather than
assuming that suite success proves every optional case ran.

Matrix fail-fast is disabled. Token access is contents:read, checkout credentials
are not retained, and Actions use full commit SHAs. Wrapper JAR validation is
enabled. Gradle caches are writable only on default-branch push runs; PR/fork/
manual runs use read-only caches. No secrets, self-hosted runners, push-back,
release publication or dependency graph submission are used. `pipefail` preserves
Gradle failures through tee; no continue-on-error hides failures.

## Layer check

`regressionLayerDependencyTest` (part of `build`) stops a class from using a layer above
its own. The layers are in `test/resources/architecture/layers.txt`. Uses that existed
when the check was added are in `reverse-dependencies.txt` beside it. A new one fails, and
so does a listed one that is gone: delete its line, so that the list only shrinks.
A new class directly in `bms.player.beatoraja` must be given a layer; prefer a feature package.
Constants that javac inlines are not seen.

## Skin property check

`regressionSkinPropertyCompatibilityTest` (part of `build`) compares the property IDs and names that
skins can use with `test/resources/skin/property-names.tsv`: which can be written, and on which screens
an option is decided once at load. Existing skins depend on every line, so never change or delete one.
After adding a property, run the class with that path as its argument and check that lines were only added.

Each screen's package loads its own skins: `ScreenSkinLoaders` implementations listed in `src/META-INF/services`.
`regressionScreenSkinLoadersTest` pins the loader of every skin type.
The `skin` package itself uses no screen. What it needs from them also comes through `src/META-INF/services`:
`PropertyDefinitions` (properties, events and the `main_state` Lua functions, in `property`) and `ScreenObjects`
(gauges, graphs and other parts any skin may place). Data for JSON lists comes from `ScreenSkinLoaders.listSources()`.

## Separate Linux X11 IME job

This independent job never changes the ordinary Linux ZIP. It installs the
compiler/CMake/X11/Python/binutils dependencies and runs:

```sh
bash ./gradlew --no-daemon --stacktrace --console=plain buildX11Ime x11ImeNativeTest x11ImePatchTest
bash ./gradlew --no-daemon --stacktrace --console=plain x11ImeArtifactTest -Px11Ime=true
```

No DISPLAY/Xvfb/IME server is required:

- The existing source archive checksum/revision is enforced before native build.
- Production C/JNI regressions use fake Xlib server/window calls; source-hook
  regressions reject wrong/repeated patch inputs.
- Artifact checks require ELF64/little-endian/x86-64/shared-object metadata,
  GLFW/JNI exports (nm), and resolved dependencies/relocations (ldd -r).
- The .so, GLFW license and altered-revision notice must occur exactly once in
  the opt-in ZIP and match the build outputs by SHA-256.
- A fresh child loads ONLY that extracted ZIP runtime and selects the SAME .so
  for GLFW and JNI. It checks the JNI ABI version and exits, without test or
  development classes in its classpath. This is not an XIC/IME-server test.

The production diagnostic `--runtime-smoke --x11-ime` enables only the explicit
load/ABI check, not skin editing. Both org.lwjgl.glfw.libname and
beatoraja.x11Ime.library must select the same absolute file. Ordinary probes
and game launches are unchanged. A missing selected GLFW is a failure, not fallback.

Negative fixtures for ELF/symbol/dependency/ZIP inspection run on every OS via
`x11ImeArtifactInspectorTest`, included in regressionTest/build. Such synthetic
fixtures are NOT Linux native-load evidence.

## Linux Xvfb / Mesa GL job

The independent `linux-gl` job uses Xvfb (1280x1024, 24-bit) and Mesa llvmpipe,
with audio disabled in every test window. It does not modify the normal build,
distribution ZIP, game configuration or optional X11 IME library. No window
manager, Japanese input server, physical GPU or real input device is used.

`LIBGL_ALWAYS_SOFTWARE=true` / `GALLIUM_DRIVER=llvmpipe` select software GL.
`glxinfo -B` is saved, and **each test's actual GLFW context** records its backend,
GL vendor/renderer/version, JVM architecture and logical/framebuffer dimensions.
Wrong backend/renderer, unavailable display, native loading failure and timeouts
are failures, not successful skips. No GL version/extension override hides errors.

`.github/scripts/linux-gl.sh` runs `linuxGlIntegrationTest --continue` with:

| Existing test | CI coverage |
| --- | --- |
| lwjgl3BgaSkinIntegrationTest (3 lifetimes) | Raw/narrow compressed video pixels, forward seek/restart/loop, two BGA areas, fonts, Scissor, queued-upload disposal and GL/native ownership |
| lwjgl3MovieUploadBuffersTest | Movie frames written by one thread while another uploads, resizes and disposes; complete frames in order and no leftover GL state |
| lwjgl3StageFramebufferTest | Scene2D field pixels/edge hitboxes, nonuniform resize, nested preview FBO/Viewport/Scissor and restoration after injected failure |
| lwjgl3TextInputTest | Unicode callbacks, property commits, field focus, isolated clipboard and fake IME boundaries |
| lwjgl3FontPageSizeTest | Bilinear text from bitmap fonts whose pages differ in size, pixel-compared with equal pages |
| lwjgl3WindowInputLifecycleTest | Synthetic GLFW focus/iconify callbacks, stale FIFO removal, release/resume and replay compatibility |
| lwjgl3StateEnduranceTest (6 cycles) | Synthetic SELECT/PLAY/RESULT, visible pixels, resource baselines, MemoryDiagnostics/timing CSVs |
| lwjgl3StateEnduranceFailureTest | Expected missing-frame failure detection, image output and cleanup |
| glDiagnosticFailureTest | Expected assertion, real failure PNG/trace, original exception and delegate cleanup |
| packagedGameIntegrationTest | Extracted ZIP, real JavaFX START/MainController lifecycle with synthetic key callbacks, screen PNGs, actual child exit and observed input shutdown |

The missing-frame and diagnostic-failure tests are **negative fixtures**, not real suite failures. Ordinary task
failures still produce a nonzero Gradle exit. Independent tests continue after a
failure, bounded by per-task and job timeouts; compile/setup failure can prevent
them from starting. Ordinary `build` remains headless and does not invoke this suite.

Diagnostics go to `build-gradle/ci/gl/<test>/`: environment.txt, first/last-frame.png
and callback failure.png/failure.txt. Native fatal logs use `ci/gl/hs_err_pid*.log`.
The job always uploads these alongside Xvfb/GLX/Gradle logs, BGA screenshots and
endurance PNG/CSV/TXT files and packaged-game/diagnostics (14 days). Generated video files are not uploaded.
The opt-in test-only listener captures exceptions before unwinding; an OS kill,
native crash, context creation failure or timeout may prevent a failure screenshot.
Existing first-frame images/logs remain useful but are not proof of a passing test.

Reproduce on Linux after installing the workflow's Xvfb/Mesa packages:

```sh
mkdir -p build-gradle/ci
env -u WAYLAND_DISPLAY LIBGL_ALWAYS_SOFTWARE=true GALLIUM_DRIVER=llvmpipe LP_NUM_THREADS=2 \
  xvfb-run --auto-servernum --error-file=build-gradle/ci/xvfb.log \
  --server-args='-screen 0 1280x1024x24 -nolisten tcp' bash .github/scripts/linux-gl.sh
```

For local host-GL diagnostics without requiring Linux/llvmpipe:

```sh
./gradlew --continue linuxGlIntegrationTest -PglTestOutput=build-gradle/ci/gl \
  -PglIntegrationCycles=3 -PenduranceCycles=6 -PenduranceTimeoutMinutes=3
```

The GL primitive/endurance tasks use synthetic states. The additional packaged
game task drives the actual Launcher/MainController with isolated generated data
and an explicit test-only agent (see distribution-smoke.md). It does not test
ordinary immediate Launcher exit timing, OS-generated focus or minimization,
Japanese conversion, system clipboard, fullscreen/mixed-monitor
HiDPI, native Wayland, hardware GPU/VRAM, audio latency or long-session evidence.
Software rendering timings are not gameplay performance benchmarks. Keep the
target-machine acceptance checks below even when this job passes.

## Outputs and interpretation

Artifacts are separated by OS and optional X11 variant. Original ZIP filenames,
layout, libraries, default configuration and opt-in semantics remain unchanged;
Ant is untouched. These are test artifacts, not automatic releases (14-day retention).

- ZIP/native artifacts upload only after job success. Logs and coverage JSON/
  Markdown are retained on failure when reporting steps can still execute.
- Reports use step outcomes, not ZIP existence or matching text: missing/skipped
  stages are NOT_RUN, failures FAIL and cancelled stages CANCELLED. Reporting
  does not replace the original build exit status.
- `build-gradle/ci/coverage.json` / `coverage.md` record checks and ZIP SHA-256.
  ZIP inventory is identity evidence, not success evidence. Host and JDK
  architectures are separate, including Rosetta cases.
- Native inspection logs/report are under build-gradle/x11-artifact-check.
- Uploads allowlist CI outputs only, never the whole workspace, extracted
  runtime, Gradle home, player folders, DBs/configs or private skins.

Every automatic report explicitly leaves the following NOT_TESTED:

| Target-machine acceptance | Why CI is insufficient |
| --- | --- |
| Normal Launcher exit timing, additional configs/IR/device processes | Packaged game test uses a diagnostic parent wait, generated config and no IR |
| ASIO/CoreAudio/ALSA, sound speed/dropouts/output latency | No physical playback/capture |
| Controllers, POV/JKOC/scratch feel and input latency | Synthetic regression events |
| Hardware GPU/drivers, wider BGA codecs, long gameplay and memory/VRAM endurance | Linux CI runs only software GL and short synthetic lifetimes |
| Japanese IME conversion/candidates and rapid focus changes | Fake server or load/ABI-only tests |
| Native Wayland and mixed-monitor HiDPI/fullscreen | No compositor/display matrix |
| ARM-native, 32-bit, signing/Gatekeeper and other OS versions | Only the listed Java 17 x64 matrix |

Use distribution-smoke.md, audio-backend-measurement.md, state-endurance.md,
macos-ime.md, windows-ime.md, x11-ime.md and wayland-compatibility.md for separate
acceptance. Green CI is not proof of full OS/device support.

## Clean-checkout prerequisites

Actions receives committed files only. Include wrapper scripts/JAR, test sources/
fixtures, native/scripts, required docs/assets and local JARs when committing
this migration. The preflight fails early with missing filenames; developer
caches/untracked files are not CI inputs. Do not blindly stage the entire tree:
local DBs and player data must remain private.

The preflight checks the selected JDK's release metadata and JavaFX jmods, not
the host Python architecture. Hosted images provide Python 3 (`python` on
Windows, `python3` on Unix); no Python packages are required. `preflight --gl`
also checks the GL test/support sources and runner script are present.

```sh
python3 -m unittest discover -s .github/tests -v
JAVA_HOME=/path/to/full-jdk17 python3 .github/scripts/ci.py preflight
./gradlew x11ImeArtifactInspectorTest build packagedZipSmokeTest
```

CI helper tests check reporting and workflow security/coverage policy, not the
complete YAML schema. Use actionlint for static workflow validation. Hosted
workflow execution requires committing/pushing; local checks do not execute
Windows/Linux jobs.

## References and local limits

- [Hosted runner labels](https://docs.github.com/en/actions/how-tos/write-workflows/choose-where-workflows-run/choose-the-runner-for-a-job)
- [JavaFX JDK packages](https://github.com/actions/setup-java/blob/main/docs/advanced-usage.md)
- [Gradle cache and wrapper validation](https://github.com/gradle/actions/blob/main/docs/setup-gradle.md)
- [Mesa environment variables](https://docs.mesa3d.org/envvars.html)
- [LLVMpipe software renderer](https://docs.mesa3d.org/drivers/llvmpipe.html)

Authored on macOS. Hosted Windows/Linux jobs, Linux Xvfb/Mesa and real Linux X11
library build/load have not been executed from this workspace. Record hosted CI results
separately from local static/regression evidence.

Local validation of the GL-CI addition: Java 17.0.12 x86_64/Rosetta on macOS,
Apple M1 OpenGL 2.1/Metal, including a 2x framebuffer. Ordinary build/regressions,
distribution and extracted-ZIP checks, all seven GL-suite tasks, the expected
failure PNG/trace fixtures, 13 Python helper tests and actionlint passed. This is
host-GL evidence, not a Linux Xvfb/Mesa or physical mixed-monitor/IME acceptance result.

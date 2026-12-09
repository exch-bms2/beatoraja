# Distribution ZIP smoke test (Java 17 / LWJGL3)

## Scope and safety

Use a newly extracted Gradle distribution ZIP, not installDist, IDE classes or an
existing player directory. Keep the ZIP checksum and use a separate writable
directory with spaces in its name. Do not copy IR credentials for this test.
Use the same Java 17 architecture as the native libraries; JavaFX is not bundled
for every possible OS/CPU combination. Do not assume ARM support from a successful
x86_64/Rosetta run. Ant definitions and dependency versions are unchanged.

The native probe below does not start JavaFX, create a GL context, open an audio
device, enumerate physical controllers, read player config, contact IR, or play
video. A PASS proves only that the tested native entry points load and execute.
JInput devices and PortAudio must be tested in the real game; a native file merely
existing in natives/ is not evidence of a working driver or its dependencies.

## Automated ZIP-native check

From the source checkout, on an OS/CPU with matching existing FFmpeg natives:

```sh
./gradlew clean build packagedZipSmokeTest
```

The explicit packagedZipSmokeTest extracts distZip into a path containing spaces
under build-gradle/packaged-smoke, starts a separate Java 17 process using ONLY
the extracted lib/* classpath, waits up to 90 seconds and checks its actual exit
code. It retains native-probe.log and per-PID diagnostics in the extracted tree.
No source/test classes are added to that child. It verifies libGDX, FreeType,
GLFW, OpenAL (without an audio device), FFmpeg and in-memory SQLite. Failure of
one component does not hide the other load results; any failure returns exit 1.
The ordinary build retains headless/package checks without requiring every
FFmpeg native architecture. A timeout is a failure, not a successful exit.

From an extracted release, the equivalent command is available via its scripts.
Run the commands from the extracted root, not bin/:

Windows PowerShell:

```powershell
Get-FileHash ..\beatoraja-0.9.0.zip -Algorithm SHA256
java -version
$env:JAVA_OPTS='-Dbeatoraja.distributionDiagnostics=true'
& .\bin\beatoraja.bat --runtime-smoke *> native-probe.log
$LASTEXITCODE
```

macOS / Linux:

```sh
# macOS: shasum -a 256 ../beatoraja-0.9.0.zip
# Linux: sha256sum ../beatoraja-0.9.0.zip
java -version
export JAVA_OPTS='-Dbeatoraja.distributionDiagnostics=true'
sh ./bin/beatoraja --runtime-smoke > native-probe.log 2>&1
echo $?
```

Set JAVA_HOME to the selected Java 17 before either command if needed. Inspect
diagnostics for the actual Java home and architecture. Do not put
-XstartOnFirstThread in JAVA_OPTS on macOS: JavaFX Launcher must not receive it;
DesktopLauncher adds it to GLFW game/display-probe children only.

## Launcher -> game -> exit (manual, per OS)

For startup performance, add `-Dbeatoraja.startupDiagnostics=true` to
`JAVA_OPTS` (off by default). Filter Launcher/game logs or console output for
`Startup diagnostics:`. Match `trace` across processes; `sinceStartMs` uses the
wall clock from the START action and may be affected by a clock adjustment.
`durationUs` uses the process-local monotonic clock. `SELECT_FIRST_FRAME`
marks completion of selection draw calls, not compositor presentation;
`SELECT_INPUT_READY` marks the selection skin's `TIMER_STARTINPUT` milestone.
Local initialization spans cover `SYSTEM_FONT` (font generation),
`INPUT_DEVICES` (input processor construction), `SELECT_BAR_INIT` (bar manager
and local table setup), `SELECT_BAR_BUILD` (first visible bar list), and
`SELECT_SKIN_LOAD` (first selection skin load, including fallback if needed).
The bar and skin spans are not emitted on later returns to song selection.
IR timings separate process spawn, pipe/response wait (including worker JVM
initialization on its first request), and termination waits. Metadata response
wait includes reading through EOF. No account fields or response text are logged
by this diagnostic. Compare the same skin and database with IR off and on.

1. With JAVA_OPTS still set, run bin/beatoraja.bat (Windows) or
   `sh ./bin/beatoraja` (macOS/Linux), redirecting stdout/stderr to console.log.
   Verify that Launcher appears, its controls work and screen modes populate.
   Close Launcher without starting. Confirm its PID and display-probe PID exit.
2. Start again. Use a dedicated test profile and small known song set if needed.
   Click the Launcher's normal start button. Verify the game reaches selection.
   Launcher exiting after starting the game is EXPECTED; it is not meant to stay
   alive. A child-exit event in the parent log may therefore be absent.
3. Confirm diagnostic game-create-complete, visible text/images, keyboard/mouse,
   and controller recognition. Exercise normal exit and window close separately.
   Wait at least 10 seconds and verify all recorded PIDs have exited. Repeat
   the sequence at least three times; no accumulated game/display/IR workers.
4. For each supported audio backend, confirm device creation, audible output and
   clean exit using existing audio diagnostics. Test PortAudio on the target OS
   (ASIO/CoreAudio/ALSA as applicable); the native probe deliberately skips it.
5. In another disposable extraction, force an invalid native search path using
   the backend's documented override, or test on a deliberately unsupported JVM
   architecture. Record the error and verify processes exit; do not modify system
   libraries. A missing optional driver must not be mistaken for a GLFW failure.
   Never deliberately remove DLLs from a user's live installation.

Each diagnostics/process-<pid>.log includes UTC, PID, parent PID, role, OS/CPU,
Java version/home and working directory. It records game/display child creation,
observed child exit codes while the parent is alive, game create/dispose completion
and shutdown-hook entry. It does NOT log command-line arguments, player config or
credentials. Paths can still identify a user: review/redact before sharing.
Diagnostics are disabled by default and do not change process ownership or kill
children. Remove JAVA_OPTS when finished (PowerShell: Remove-Item Env:JAVA_OPTS;
Unix: unset JAVA_OPTS). Keep diagnostics outside the next clean test extraction.

## Process residue: independent OS evidence

A shutdown-hook or dispose-complete line is NOT proof of process exit: another
hook can hang, or a native failure can prevent hooks from running. Save OS process
snapshots while Launcher/game/IR children are alive, then again after exit.
Also inspect the Java process list for workers not covered by the process logs.

Windows PowerShell:

```powershell
Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^java(w)?\.exe$' } |
  Select-Object ProcessId,ParentProcessId,Name,CommandLine | Out-File processes.txt
# Replace 12345 with each PID recorded above; absence after exit is expected.
Get-Process -Id 12345 -ErrorAction SilentlyContinue
```

macOS / Linux:

```sh
ps -axo pid,ppid,stat,etime,args > processes.txt
ps -p 12345 -o pid,ppid,stat,etime,args
```

`jcmd -l` is useful with a JDK on all platforms (it may omit other-user processes).
If a PID remains, collect `jcmd 12345 Thread.print` before any manual termination.
Check the executable/start time to avoid PID-reuse false positives. Record any
intentional force-kill as a FAIL, not a clean shutdown. Do not kill unrelated Java
applications. Process listings and thread dumps may contain private paths or
arguments; redact unrelated entries and secrets before uploading.

For native load failures, retain full stderr/stacktrace and hs_err_pid*.log if
present. Optional LWJGL loader tracing can be enabled with
`-Dorg.lwjgl.util.Debug=true -Dorg.lwjgl.util.DebugLoader=true` in JAVA_OPTS.
Do not enable verbose tracing for latency measurements. Inspect driver-specific
logs for PortAudio/JInput; GLFW loading alone does not test them.

## Result checklist and current verification limits

Record ZIP SHA256, OS version, JVM vendor/version/CPU (and Rosetta status), GPU
and driver, display scaling, audio backend/device, controller model, each PID,
exit codes, elapsed shutdown time, and PASS/FAIL/NOT TESTED for:

| Item | Automated coverage | Still requires target machine |
| --- | --- | --- |
| ZIP-only classpath, spaces, native probe exit | packagedZipSmokeTest | Other OS/CPU combinations |
| Diagnostic enable/disable, child exit/failure reporting | DistributionDiagnosticsTest | Native abort / OS kill behavior |
| Launcher controls -> game selection -> normal exit | packagedGameIntegrationTest below (explicit observer agent) | Normal immediate Launcher exit timing and target-OS acceptance |
| Physical JInput and PortAudio native/device initialization | Not exercised by native probe | Each device/backend/architecture |
| GL rendering, audible playback, IME, multi-monitor | Separate tests/diagnostics exist | Actual OS/driver/peripherals |
| No whole-game/display/IR process residue | Packaged game test tracks its descendants and real input worker; no IR configured | IR plugins and additional hardware/native workers |

Do not report an OS as passed merely because its launcher script or JAR inventory
was checked on another OS. The ZIP-native run in this change was verified on
macOS x86_64/Rosetta Java 17; Windows/Linux, macOS ARM-native, actual Launcher UI
and physical devices remain NOT TESTED by the no-UI native probe.

## Real packaged Launcher/game integration

```sh
./gradlew packagedGameIntegrationTest
```

This opt-in desktop task extracts a fresh distribution ZIP into a path containing
spaces. It generates a dedicated player, songdata.db, a five-note BMS,
silent PCM WAV and BGA image, inside that extraction only. HOME/user.home/temp
paths are isolated. No existing player config, song DB, IR JAR or external skin
is copied. IPFS, Discord, requests, preview and IR accounts are disabled. The
Launcher version-check extension is stubbed by the **test agent** to avoid GitHub
network access. OpenAL uses `ALSOFT_DRIVERS=null` and zero volumes; no audible
playback or output latency is tested. Actual input-device enumeration can occur;
disconnect controllers/MIDI devices for a controlled unattended run.

The separate, generated `test-agents/packaged-game-test-agent.jar` is enabled
explicitly via JAVA_TOOL_OPTIONS in supervised JVMs only. It contains observer
classes, not replacements for production classes, and does not transform bytecode.
The Launcher and game retain the extracted `lib/*` runtime classpath; source
locations of MainLoader/MainController must be inside the extracted lib directory.
The observer agent is **never included in the distribution** or ordinary launches.

On the JavaFX thread it snapshots the actual FXML scene and fires its START
button. The existing production action saves the isolated config and starts
DesktopLauncher's real game JVM. On the GL thread, a test-only reflective adapter
locates the real MainController through its ApplicationListener. After observing
SELECT pixels it loads the generated chart, enters DECIDE, sends synthetic Z
press/release callbacks through the normal keyboard/FIFO/judge path in manual
play, lets production reach RESULT naturally, then returns to SELECT and calls
MainController.exit(). No ScoreData is fabricated. Autoplay is not used because
it normally skips RESULT. This is a real game lifecycle, but chart selection/result
return use public controller APIs, not OS-wide keyboard/mouse automation.

All five screenshots (Launcher, SELECT before/after, active PLAY, RESULT) must
exist and have nonblack samples; PLAY requires the production play timer, not
just a loading screen. Input polling must be observed running before exit. A
shutdown observer records whether that same worker is still alive and whether
production input-device release ran. It never calls dispose/stop/join itself,
so forced JVM termination cannot disguise an unclosed polling worker as a pass.

`beatoraja.distributionDiagnostics.awaitChildren=true` is used only together with
distributionDiagnostics in this test. A bounded shutdown hook retains the
Launcher's actual Process object until its child exits, recording the child's
**OS exit code**. It does not stop the child. Ordinary Launcher exit timing is
unchanged when the flag is absent. The test requires both actual Launcher exit 0
and recorded game exit 0, production create/dispose markers, input shutdown
evidence and no surviving observed descendants. A shutdown hook alone is not
process-exit proof. The diagnostic wait changes Launcher lifetime intentionally;
normal immediate parent exit remains a separate manual acceptance check.

Reports are under `build-gradle/packaged-game/diagnostics/<run>/` (latest.txt
identifies the most recent run; previous failures are not mixed into its evidence): merged stdout/stderr,
application XML logs, PNGs, observer milestones, shutdown properties, thread
snapshots, native fatal logs if any and a PID ledger. On failure the supervisor
attempts bounded jcmd Thread.print before cleaning up only its own process tree.
The ledger distinguishes processes alive **before** and **after** forced cleanup;
forced cleanup never converts failure to success. Native abort/startup failure
or a blocked GL thread can prevent a fresh screenshot. Configs/DBs/extracted
runtime are intentionally excluded from CI uploads.

The task has a five-minute Gradle timeout and a shorter supervisor deadline. It
is not part of headless `build`; it is included in Linux's optional
linuxGlIntegrationTest under Xvfb/Mesa. See ci.md for renderer checks and artifacts.

Still requires real machines: Windows/macOS/Linux UI behavior, normal Launcher
exit timing without the observer wait, audible sound/latency, physical input,
third-party IR child processes, custom skins, IME, native Wayland, mixed-monitor
HiDPI and long gameplay. Null audio and generated default-skin autoplay do not
establish those. A macOS result is not evidence of Linux/Xvfb or Windows success.

Known finding from the first real packaged run: default skins reference
skin/default/VL-Gothic-Regular.ttf, while this ZIP contains font/VL-Gothic-Regular.ttf.
Skin Font load failed warnings are retained unchanged in logs; the test does not
copy an alias into the skin or silently repair it. Nonblank screenshots do not
prove text/font completeness. This pre-existing default-skin resource-path issue
needs separate correction/acceptance; the lifecycle test alone does not certify it.

Local execution: the packaged Launcher/game test and input/child-exit regression
fixtures passed on macOS x86_64/Rosetta Java 17. Windows and Linux/Xvfb executions
remain unverified from this workspace. See the [Java 17 agent API](https://docs.oracle.com/en/java/javase/17/docs/api/java.instrument/java/lang/instrument/package-summary.html)
for the explicit premain bootstrap mechanism; this test does not transform classes.

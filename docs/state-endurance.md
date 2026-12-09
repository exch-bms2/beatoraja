# State-transition endurance diagnostics

## Two different verification paths

1. **Actual gameplay:** `MemoryDiagnostics` samples the real MainController's
   existing resource pools and JVM beans. It does not automate play or change
   game state. Enable `memoryDiagnostics: true` in the existing Config to use it.
2. **Synthetic GL endurance:** a separate Gradle verification task repeats
   MUSICSELECT -> PLAY -> RESULT -> MUSICSELECT resource lifetimes with generated
   videos, real BGA/image caches, fonts/cached layouts, clips and framebuffers.
   These are synthetic screens, not the real MusicSelector/BMSPlayer/Result UI.
   It never opens player databases, IR, MIDI/controller devices or audio devices.

The synthetic test cannot establish stability for every real Lua skin, song,
audio backend, IR implementation, input driver or GPU. Use both paths.

## Actual gameplay capture

With Config's existing `memoryDiagnostics` enabled, normal logs now include:

- `transition`: wall-clock time from before state disposal/construction through
  state preparation and input listener setup (`transitionNs`).
- `first-frame`: elapsed wall time until the first matching CPU draw completes.
  This is not thread CPU usage, GPU presentation, or asynchronous asset readiness.
  A state change during drawing does not mark a different state's frame complete.
- `settled`: one additional sample if the same state remains drawn for five
  seconds. A timeout is not proof that all background assets are loaded.
- Deltas from the preceding sample and from the preceding **same state/event**.
  Compare returned MUSICSELECT/settled samples instead of comparing PLAY to SELECT.

CSV is optional. Add this VM option in IntelliJ or the installed launcher's Java
options (the Launcher forwards it to the game child process):

```
-Dbeatoraja.memoryDiagnostics.output=/absolute/path/memory-run.csv
```

For Gradle, with the Config flag enabled:

```
./gradlew run -PmemoryDiagnosticsOutput=/absolute/path/memory-run.csv
```

`memoryDiagnosticsSettleMillis` / `beatoraja.memoryDiagnostics.settleMillis` sets
the stable-state sampling delay (default 5000, clamped to 0..600000 milliseconds).
No new Launcher control or Config attribute is required.

Rows contain run/sample IDs, context/event, per-state iteration, elapsed and
transition/first-frame nanoseconds, GC count/time, and category count/bytes/deltas.
Names/details are CSV-quoted; song titles, paths and credentials are not included.
Runs append under distinct run IDs; existing incompatible files are not modified.
An output error disables further CSV writes for that recorder and warns once;
it does not stop gameplay. Files are opened/closed for each low-frequency sample,
so there is no retained output handle. State-comparison history is bounded.

Heap used/committed, nonheap, direct and mapped buffers are separate categories.
Resource dimensions/backing arrays remain estimates. These categories overlap
and must **not** be summed as process memory. Committed heap/mapped capacity are
not resident memory. JavaCV/FFmpeg malloc allocations and driver/Metal GPU memory
are not fully measured by these beans. Correlate the run with OS process-memory
monitoring and optional JFR/NMT; neither replaces actual native/GPU accounting.

Diagnostics remain off by default. Enabled sampling/logging/CSV adds allocation
and game-thread work, so timing reports include diagnostic overhead. There is no
forced GC, altered judgment clock, automated input or changed disposal ordering.

## Synthetic endurance task

Quick default (20 completed play cycles):

```
./gradlew lwjgl3StateEnduranceTest
```

At least one minute and 60 cycles, with more frames per screen:

```
./gradlew lwjgl3StateEnduranceTest -PenduranceCycles=60 -PenduranceSeconds=60 -PenduranceSettleFrames=12
```

Example one-hour run (not automatically run by `build`):

```
./gradlew lwjgl3StateEnduranceTest -PenduranceCycles=100 -PenduranceSeconds=3600 -PenduranceSettleFrames=120
```

The task stops after **both** minimum cycles and minimum duration are satisfied.
Cycles default to 20 (2..10000), seconds to 0 (0..86400), warmup to 3, and settled
frames to 4 (2..600). Warmup is limited to leave two measured cycles. A 10000-cycle
safety cap fails rather than silently ending before the requested duration;
increase settled frames for longer runs. Per-screen readiness has a 20-second
timeout. The Gradle task timeout defaults to 120 minutes; override with
`-PenduranceTimeoutMinutes=...`. Keep the test window visible during the run.

`-PenduranceOutput=/absolute/folder` selects the report directory; default is
`build-gradle/state-endurance`. `clean` deletes that default directory.

Artifacts:

- `memory.csv`: structured MemoryDiagnostics snapshots, including test GL live
  object counts and retained movie data. `first-visible` events use a real pixel
  readback readiness check; unlike production `first-frame`, this includes the
  test's readback wait and asynchronous decode readiness.
- `summary.csv`: warmup-excluded first/last/min/max/mean/p95, least-squares slope
  per iteration, and first/last five-sample means. Memory is bytes, latency is
  nanoseconds, GC time is milliseconds; names identify counts and units.
- `run.txt`: cycles, warmup, elapsed duration, OS/JVM/architecture and framebuffer
  dimensions. No forced GC, resident-memory or physical GPU-byte measurement.
- Initial/final SELECT screenshots; `failure.png` and `failure.txt` on a detected
  rendering/readiness failure, when capture remains possible.

The readback buffer and metric storage are reused/bounded. Only scalar readings
are retained, not past screens, textures or snapshots. Heap growth before a
natural collection is expected; slopes alone are **not** a heap-leak verdict.
Look at GC counts/minima, committed memory and matching state categories together.
Do not interpret a short run as proof of hour-long stability or impose universal
heap thresholds across machines.

Hard assertions cover visible BGA/marker/font pixels, clipping restoration, GL
errors, identical SELECT GL-object ownership after each return, GL baseline
restoration between screens, final zero test-owned GL objects, video worker/input
stream cleanup, and disposed font/image backing Pixmaps. This detects missing
pixels and tracked-resource leaks, not every visual defect or native allocation.

## Detector and regression checks

```
./gradlew regressionMemoryDiagnosticsTest regressionEnduranceStatisticsTest
./gradlew lwjgl3StateEnduranceFailureTest
./gradlew clean build
```

The failure test deliberately omits a previously visible PLAY frame, requires
the pixel detector to reject it and produce a screenshot, and verifies cleanup.
Its expected injected failure is reported as a successful detector test. The
ordinary endurance task never injects failure. Native tasks require a real GL
display and use `-XstartOnFirstThread` on macOS; ordinary `build` remains headless.

For real-game reproduction, use a controlled song/skin set, fixed audio/window/
VSync settings, and record those choices with the logs. Repeat normal selection,
play and result returns (including archive resources and different BGA formats),
stay on SELECT long enough for settled samples, and compare early/late matching
samples plus OS memory. Actual gameplay is intentionally not driven by this test.

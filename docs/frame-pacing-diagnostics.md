# Frame pacing diagnostics

## Enable

Disabled by default; no Config/launcher UI or pacing settings have changed.
Use these game VM options (DesktopLauncher forwards them to the child process):

```text
-Dbeatoraja.frameDiagnostics=true
-Dbeatoraja.frameDiagnostics.intervalMillis=5000
-Dbeatoraja.frameDiagnostics.longFrameMillis=50
```

Or with Gradle:

```sh
./gradlew run -PframeDiagnostics=true -PframeDiagnosticsIntervalMillis=5000 -PframeDiagnosticsLongFrameMillis=50
```

The reporting interval is clamped to 1000-60000 ms; long-frame threshold to
5-1000 ms. Malformed numbers fall back to the defaults above. Also enable
`beatoraja.inputDiagnostics=true` and `beatoraja.audioDiagnostics=true` to correlate
input queue/callback observations and audio mix/write timing. WindowDiagnostics
and MemoryDiagnostics/JFR can help distinguish monitor changes and GC pauses.

## Local code / backend findings

The app passes Config.vsync to LWJGL3 unchanged. Idle FPS is max(1, configured
FPS), and pauseWhenMinimized remains false. No new sleeps, render requests, VSync
overrides, frame limiter or judgment-clock conversions are introduced by
diagnostics.

maxFramePerSecond is applied by the game's own FrameLimiter, and libGDX's
foreground limit is set to 0. libGDX sleeps only while the time left exceeds the
average of its last 10 sleeps, and only a sleep updates that average, so at a high
limit one slow sleep left the render thread spinning on up to a full CPU core.
FrameLimiter subtracts the median extra time of its last 9 sleeps, spins for the
rest, and tries to sleep again after one second without a sleep. It waits at the
start of a window update, after GLFW events were polled and before input is
published, so the order within a frame is the same. To compare with libGDX's
limiter, use `-PframeLimiter=false` or `-Dbeatoraja.frameLimiter=false`.

Inspection of libGDX 1.14.2's LWJGL3 backend bytecode shows:

1. The application loop updates libGDX audio, then updates each window.
2. A window processes its posted work, publishes input (unless iconified), runs
   listener.render and swaps buffers. Resize paths can also render/swap.
3. The application polls GLFW events, runs application-posted work, then applies
   its foreground FPS sync when rendering occurred and the limit is positive
   (only with FrameLimiter disabled).
   Idle sleep is a separate path when no window rendered.

Consequently VSync swap waiting and the FPS limiter can both affect intervals.
A positive cap is not automatically ignored with VSync on. Their interaction,
OS scheduling, compositor, refresh rate and driver can cause irregular intervals;
the diagnostics do not assume perfect 60/120/144 Hz delivery or an effective swap
interval equal to the request. A limit of zero adds no wait.

GLFW event dispatch and keyboard/mouse publication depend on this owner loop.
Long renders/swaps therefore can delay delivery even after input queueing was
added. The existing input polling thread is separate, but cannot invent native
callbacks not yet dispatched or a mouse position not yet sampled. Queues preserve
already observed transitions; they cannot establish a physical input timestamp.
Controller JInput polling is independent of GLFW dispatch but can still suffer
CPU/GC contention. MainController's skin/UI input handling runs inside render.

PortAudio and GdxAudioDevice have separate PCM mixer threads: a long render does
not by itself prove a dropout. Shared CPU, locks, GC or scheduling can delay those
threads. OpenAL Sound uses preloaded buffers; libGDX's backend audio.update
(including streaming Music maintenance) belongs to the owner loop. Correlate
actual audio diagnostics/errors; do not infer an underrun from a frame spike.

## Metrics and limits

One daemon reporter emits cumulative snapshots, with normal XML log timestamps
and a monotonic `sampleNanos`. GLFW queries occur only on the owner thread.
No GPU queries, glFinish, swap calls or native callback replacements are added.

- `focused`, `unfocused`, `minimized`: separate groups. `interval` is successive
  render-start spacing. `render` is CPU wall time in the original listener
  (including its work/locks/GL calls, not completed GPU execution).
- `outsideRender`: previous render return to next render entry. This includes
  swap, limiter/idle waits, event processing, runnables, audio.update, scheduling
  and diagnostic observation overhead. It is **not isolated VSync wait time**.
- Each timing includes count, mean, population standard deviation, maximum and
  approximate p50/p95/p99 upper bounds in milliseconds. Histogram bins are 0.125
  ms through 127.875 ms; the overflow bucket uses the observed maximum as its
  upper bound. Average observed render cadence can be estimated as
  1000 / interval.meanMs; it is not a display presentation FPS measurement.
- `intervalDelta`: absolute difference between adjacent stable intervals, not
  signed drift. `overNominal` counts stable intervals exceeding 1.5 times the
  larger of configured cap period and requested-VSync refresh period. This is a
  heuristic, not a confirmed dropped display frame. Uncapped/VSync-off has no
  nominal-period threshold. Refresh rate is sampled at most once a second.
- State, focus, minimized/fullscreen, size or refresh changes, and resize/pause/
  resume boundaries, break steady interval/delta chains. `transitions` counts
  these exclusions. Raw long-frame events still retain gaps crossing boundaries.
  Groups remain cumulative; use separate runs for comparisons of settings/states.
- `inputUpdateGap`, `inputUpdateTime`: owner-thread input publication spacing and
  CPU wall time including existing publication/diagnostic work.
- `workerPollGap`, `publicationAgeAtPoll`: game input poll spacing and age of the
  most recent completed publication. Age is snapshot staleness, not physical
  input-to-judgment latency. When minimized, the backend may skip publication;
  the resulting large age is not automatically a gameplay bug.
- `longFrames` counts renders whose duration or start interval reaches the
  threshold; `recentLongFrames` retains only the newest 16 events with monotonic
  start/end, interval/render/outside timings and context. Sequence numbers allow
  repeated cumulative reports to be deduplicated. `evictedLongFrames` counts old
  events no longer retained, not lost input. No chart paths, PCM or accounts are
  logged. Startup has no preceding interval.

Collection uses fixed storage (about 128 KiB of histogram counters plus a small
event ring) and no per-frame allocations in steady state. Context objects are
created only on changes; display-mode queries can allocate at most once per
second. Formatting/snapshot allocation occurs on the reporter, outside playback
and outside the collector lock for formatting. Brief synchronized collection and
snapshot copying still have diagnostic overhead: compare enabled/disabled runs.
When disabled the original listener is returned unchanged, and no diagnostic
timestamps, collector, reporter or locks run on the frame/input paths.

## Verification / comparison procedure

Keep chart, skin, output device, audio buffer, resolution and monitor identical.
Compare VSync off/on with FPS limits 0, 60, 120/144 and 240, including a cap below
refresh, equal to refresh and above refresh. Record at least 30 seconds of steady
play plus selection/loading/result transitions. Repeat in WINDOW/FULLSCREEN,
with focus loss, minimization and monitor changes; use separate logs per setting.

Compare interval standard deviation/max/delta and long events, then input update
gaps/age and existing callback/queue timings. Match frame spikes by log time with
audio mix/gap/write failures and GC logs. A long outsideRender alone cannot
separate GPU waiting, limiter waiting and OS stalls. Physical input/display/audio
latency needs external measurement; these logs show CPU-side timing only.

`regressionFramePacingDiagnosticsTest` uses synthetic clocks to check units,
variance/percentiles, bounded events, transitions, input age, concurrency, disabled
mode and listener callback/exception/lifecycle preservation.

Optional desktop smoke test (opens an isolated window, no player data/audio):

```sh
./gradlew lwjgl3FramePacingSmokeTest -PframeTestVsync=false -PframeTestFps=60
./gradlew lwjgl3FramePacingSmokeTest -PframeTestVsync=true -PframeTestFps=240
```

This injects one 60 ms render stall, observes real owner-thread publication and
an independent **synthetic** polling probe. It does not assert the monitor's
physical cadence, run the actual judgment loop or measure acoustic latency.

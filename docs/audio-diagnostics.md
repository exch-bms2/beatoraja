# Audio backend diagnostics

For shipped WAV/BMS reference signals and physical recording procedures, see
[Audio backend measurement fixtures](audio-backend-measurement.md). The fixture
tests validate data, not acoustic speed, dropouts or input-to-output latency.

## Enable

Diagnostics are disabled by default. Add these VM options to the game process
(the desktop launcher forwards them to its child game process):

```text
-Dbeatoraja.audioDiagnostics=true
-Dbeatoraja.audioDiagnostics.intervalMillis=5000
```

With Gradle:

```sh
./gradlew run -PaudioDiagnostics=true -PaudioDiagnosticsIntervalMillis=5000
```

The interval defaults to 5000 ms and is clamped to 1000-60000 ms. There is no new
Config or launcher setting. Existing driver, source count, buffers, sample rate,
pitch and time-stretch settings remain unchanged. Ant definitions are unchanged.

## Migration findings

The immediate LWJGL2 predecessor already used libGDX 1.14.2. Comparison against
that revision shows no change to the AudioDevice/PortAudio mixing math, block
sizes, write units or sample-rate selection during the LWJGL3 migration. The
audio package's migration change was the OggInputStream backend import. Neither
stereo sample counts nor frame counts were doubled or halved by that change.

There is an important older-version distinction: the bundled legacy
`lib/gdx-backend-lwjgl.jar` returned AudioDevice latency in milliseconds, whereas
both the LWJGL2 and LWJGL3 **1.14.2** backends return it in sample frames. This is
a libGDX-version difference, not a LWJGL3-specific change. The old generic
`latency=` log is retained; the diagnostic log explicitly uses `apiLatencyFrames`
and converts it to `nominalQueueMs`. Do not compare the raw numbers across those
libGDX versions as if the units were identical.

The AudioDevice Java mixer still uses at least 1024 frames and stereo 16-bit
samples. `writeSamples(short[], offset, length)` takes interleaved sample count,
so a 1024-frame stereo block has length 2048. PortAudio writes stereo float data
but its native write length is **frames**, i.e. float-array length divided by two.
Neither conversion is modified by diagnostics.

MainLoader still configures nine backend AudioDevice buffers. For AudioDevice,
each backend buffer is `max(configuredFrames * 4, 4096)` bytes, unchanged from
LWJGL2. At 44100 Hz, 4096 bytes of stereo 16-bit PCM represent 1024 frames;
9216 queued frames represent about 209 ms nominal capacity. This is **not a
measurement of actual audible latency**, and the capacity predates LWJGL3.

OpenAL native binaries and backend implementation have changed. Device/provider,
OS mixing, queue scheduling and native buffering can therefore affect timing
even with identical app settings. Diagnostics log OpenAL vendor, renderer,
version and context mixing frequency on the existing context owner thread.
Context frequency is not necessarily the physical hardware sample rate.
No device switching, extra context creation or native error consumption is used.

## Reading the logs

Each driver has one daemon reporter. Cumulative summaries are logged periodically
and on close; only numeric observations are collected during playback. Timing
histograms are fixed-size, and per-observation collection allocates no objects.
When disabled there is no reporter, collector, timing clock or diagnostic lock
on the playback path. When enabled, collection uses a short synchronized section;
formatting and logging occur outside that section on the reporter thread.

- `writes`, `returned`, `failed`, `cancelled`: write attempts and outcomes.
  A normal return is **not proof of audible output**: AudioDevice returns void
  and may fail to acquire a native source without throwing. PortAudio outcomes
  also distinguish shutdown cancellation from a thrown write failure.
- `returnedFrames`, `submittedSeconds`: data handed to normally returning writes,
  in frames and frames/sample-rate seconds. Not a playback-position counter.
- `producerElapsedSeconds`, `submissionRatio`: time from first mix to last write
  completion and submitted duration divided by that time. Initial queue filling
  can make this ratio greater than one. It is a supply-rate clue, not a playback
  speed measurement; compare long steady-state runs, not a short startup sample.
- `mix`, `write`, `producerGap`: cumulative count, mean, maximum and approximate
  p95 upper bound in microseconds. Mix time includes existing lock waits; write
  time includes native blocking and PortAudio's existing startup readiness wait.
  Producer gap is time between the previous write end and next mix start.
- `mixOverBudget`, `producerGapOverBudget`: observations exceeding one Java
  block's duration. These identify possible supply delays, **not confirmed native
  underruns**; already queued audio may absorb a delay.
- `playAttempts`, `playRejected`, `playExceptions`, `play`: OpenAL Sound play/loop
  call observations. Rejection is a returned sound ID of -1. Existing exceptions
  still propagate. Source stealing, restarts and actual sound start time cannot
  be inferred from these public API results. Sound uses preloaded buffers rather
  than the app's continuously fed Java PCM mixer.
- `lastPitch`, `lastStretch`: most recently observed speed controls. For Sound,
  pitch is the value passed to the play API, not the decoded buffer sample rate.

PortAudio's existing selected-device, actual stream sample-rate/output-latency,
ASIO buffer constraints and native write logs remain available. Match these with
the new mixer/write summary. Reported stream latency is a native API estimate,
not an acoustic measurement. PortAudio startup waits and steady-state native
blocking writes retain the existing settings and pacing.

## Failure and shutdown behavior

AudioDevice stops after the first thrown write/mixer failure instead of retrying
indefinitely. Initialization failures dispose an already acquired device and
retain the original exception (cleanup errors are suppressed). A volatile stop
request prevents new playback; normal rate, sample format, buffer size, pitch,
source count and successful-write pacing are unchanged.

Shutdown interrupts the AudioDevice mixer and joins for up to one second. Only
the stopped mixer releases the device and its input references, exactly once.
If the backend ignores interruption and remains inside writeSamples, shutdown
logs a warning and defers disposal until the call returns. AudioDevice has no
abort API: this avoids racing a native write with native disposal, but cannot
guarantee termination of an indefinitely hung native call. Do not treat the
warning as proof that cleanup has already completed.

PortAudio aborts once to unblock pending I/O, but defers stream close and runtime
release until all in-flight start/write/info/abort calls have returned. Failed
abort or repeated close requests never force-close a stream still in use. New
native calls are rejected after shutdown is requested. Stream start/write failure
cleanup and steady-state native blocking writes remain supported.

OpenAL Sound shutdown prevents further play calls, attempts disposal even when
stop fails, clears tracked instances, and continues releasing other cached sounds
when an individual sound fails to dispose. Shutdown calls are idempotent.
No driver silently restarts a device or changes its sample rate to mask failures.

## Reproducible checks

1. Keep the same machine, output device, chart, source count, buffer setting and
   pitch/time-stretch settings when comparing old/new builds and diagnostics
   enabled/disabled. Test each backend separately at 44100 and 48000 Hz where
   supported. Also test the configured-rate-zero default path.
2. Capture startup and at least 30 seconds of steady playback. Repeat with low
   and normal buffers, loading transitions, resize/fullscreen changes and a long
   session. Keep the existing MemoryDiagnostics/input logs if GC or input delays
   may explain stalls.
3. A rising mix maximum suggests app-side work/lock contention; a producer-gap
   spike suggests scheduling; long writes may simply be correct blocking pacing.
   Correlate with native failure/underrun messages and audible symptoms rather
   than identifying every long write as an underrun.
4. Verify actual speed with a known-duration signal and an independent recording.
   Measure audible latency with physical loopback/recording. Java write timings,
   OpenAL nominal queue capacity and PortAudio stream info alone cannot provide
   end-to-end input-to-sound latency or prove absence of audible dropouts.

`regressionAudioDiagnosticsTest` checks disabled mode, synthetic accounting,
latency units, concurrency/shutdown and fake-device ON/OFF compatibility, without
audible output. Existing PortAudio lifecycle tests check startup/steady write and
cleanup contracts without requiring a physical PortAudio device.
`regressionAudioBackendLifecycleTest` injects AudioDevice creation/setup/thread
startup/write/disposal failures and checks blocked/interrupted/repeated shutdown
with diagnostics both enabled and disabled. PortAudio tests also request close
while native start/write/info calls are blocked and abort fails.
Actual Windows
ASIO, Linux ALSA and macOS CoreAudio performance still needs target-machine tests.

`lwjgl3AudioDiagnosticsSmokeTest` is an optional real-window/OpenAL test using
only zero-valued PCM: Sound source acceptance, 44100/48000 Hz AudioDevice writes
and mixer shutdown. It requires an available audio device and desktop session.
It does not initialize PortAudio or open player data, and is not an acoustic
speed/latency test.

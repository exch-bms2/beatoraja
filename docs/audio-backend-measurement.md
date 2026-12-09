# Audio backend measurement fixtures

## What is included

The opt-in Gradle ZIP includes audio-test/44100 and audio-test/48000, generated
offline from deterministic math, not third-party recordings. Ordinary distributions
do not include these fixtures. Nothing plays automatically.
Normal driver/configuration/mixing code, defaults, gain and pacing are unchanged.
The generator lives in test sources and is not shipped as application code.

| File | Purpose |
| --- | --- |
| timeline.wav | 32 seconds, stereo signed PCM16 little endian, 44100 or 48000 frames/s |
| timeline.bms | BGM at chart time zero, 16 silent lane-1 notes; use AUTOPLAY |
| markers.csv | Source marker starts at seconds 1..30 in source frames |
| trigger.wav | 50-ms stereo trigger, left 1200 Hz / right 1800 Hz, short attack/release |
| trigger.bms | 16 lane-1 notes at BPM 120, no BGM; use MANUAL input |
| silence.wav | Silent key sound used only by timeline.bms |

The timeline has low-level continuous left 440 Hz / right 880 Hz tones and
simultaneous 20-ms 1800 Hz marker bursts on both channels. It fades in/out over
10 ms; markers have a smooth envelope. Marker start is NOT the peak or the first
full-amplitude sample. The first marker starts at 1 s and the last at 30 s:
**the reference interval is 29 s, not 30 or 32 s**. PCM peaks remain below 0.1
full scale; hardware gain can still make output loud. Start with low volume.

SHA256SUMS covers the WAV/BMS/marker files. measurements.csv is an empty results
template, NOT a successful measurement report. Keep recordings and completed
results in a separate directory. Do not ship personal recordings/configuration.

## Generate and verify

```sh
./gradlew generateAudioBackendTestAssets regressionAudioBackendTestAssetsTest
./gradlew clean build packagedZipSmokeTest -PincludeAudioTestAssets=true
```

Assets are generated under build-gradle/generated/audio-test and included in
installDist, distZip and distTar only with `-PincludeAudioTestAssets=true`.
Running the generator alone does not enable packaging, and old generated files
are not copied by ordinary distributions. Default distribution tasks do not
depend on test sources; the opt-in generator requires them. Only the owned generated output is recreated by the
Gradle generator task. The Java helper itself refuses an existing target.
Regression checks parse WAV headers/sample layout, duration, marker count and
signal peaks, stereo frequencies, silence, trigger length, manifest hashes and
actual BMS decoding/resource resolution. DistributionSmokeTest checks every
manifest file in both the installed distribution and ZIP against the hash when
enabled, and rejects any bundled audio-test directory when disabled.
These are deterministic data checks, not audible-output measurements.

## Controlled setup (all backends)

1. Extract the generated ZIP to a fresh writable directory. Use a dedicated
   local player without IR credentials. Register audio-test/ as a song root in
   Launcher and update the song database. Four charts should appear: timeline
   and trigger for each source rate. Do not use the preview player as a substitute
   for the gameplay backend. These synthetic charts are not IR submissions.
2. Use the existing Launcher audio settings to select OpenAL, AudioDevice
   (GdxAudioDeviceDriver), or PortAudio. Restart between backend/rate/buffer
   changes. Select the same physical output device where each backend supports
   it; otherwise record the difference rather than claiming an equal comparison.
3. First test source=44100/configured=44100 and source=48000/configured=48000.
   Then test rate=0 (device default), and optionally cross-rate conversion.
   Log requested AND actual stream/context rates where available. OpenAL context
   frequency is not necessarily the hardware clock or a forced Sound rate.
4. Hold master/key/BGM volume, pitch=1, time stretch=1, effects, OS enhancements,
   spatial audio, VSync/FPS, skin, output route, recording setup and background
   load constant. Do not change judge offset between latency runs. Exclude
   Practice speed modifications. Do not use Bluetooth for the baseline; compare
   it as a separate route if needed. Record diagnostic ON/OFF comparisons too.
5. Test at least a normal and low supported buffer setting. Use existing
   validation/ASIO minimum clamping; do not bypass it to force invalid sizes.
   AudioDevice uses at least 1024 Java mixer frames and its existing backend
   buffering. OpenAL Sound does not share that streaming-buffer model. A setting
   of 64 therefore does NOT establish equivalent buffering across drivers.
6. Enable the existing diagnostics via JAVA_OPTS on the distributed launch script:
   `-Dbeatoraja.audioDiagnostics=true -Dbeatoraja.audioDiagnostics.intervalMillis=5000`.
   For allocation/scheduling investigations optionally enable existing memory,
   input and frame diagnostics, recording their overhead as a changed condition.
   Do not enable verbose per-native-call tracing for baseline timing runs.

Retain ZIP SHA256, build revision, Java/OS/architecture, audio driver versions,
device/output route, configured/actual rate and buffers, OS mixer settings and
the complete recording format. ASIO constraints/output latency and actual stream
rate remain in PortAudio logs. Use [audio-diagnostics.md](audio-diagnostics.md)
to distinguish Java submission counters from what actually reaches the speakers.

## Playback speed

Use timeline.bms in AUTOPLAY so only the BGM carries the reference signal. Record
the output from before playback until after its end. A physical line output to a
proper audio input is preferable for device-level evidence; software loopback
may observe an earlier OS stage, and microphones add room/acoustic effects.
Use equipment designed for loopback, avoid clipping and feedback, and never
connect unknown controller voltages directly to an audio interface.

Locate the same marker feature in each burst (for example, correlation with the
source burst), using the first and thirtieth markers, not chart start/result time.
For recording sample rate R and positions a,b in recorded frames:

```text
observed_span_seconds = (b - a) / R
speed_ratio = 29 / observed_span_seconds
speed_error_percent = (speed_ratio - 1) * 100
```

Half-speed yields about 58 s / ratio 0.5; double-speed about 14.5 s / ratio 2.
Repeat at least three times. Report values, not an arbitrary universal tolerance:
capture/output clock mismatch and resampling influence fine error estimates.
Check both channel identity and sustained pitch as well. An unchanged pitch
does not prove unchanged duration if time stretching is involved. Do not use
Java submittedSeconds or Sound API return time as the audible playback clock.

## Dropouts / discontinuities

Inspect/listen to the continuous-tone sections between markers on each channel.
Record unexpected silence, repeated/missing waveform sections, clicks or a step
in successive marker intervals. Inspect short-window level and phase; isolated
zero crossings are normal sine-wave samples, not dropouts. Markers, fades,
manual triggers and chart transitions are intentional and must be excluded.
Do not require bit-identical capture: resampling, gain and analog noise alter it.

Save each event's recording frame/time and duration (or an estimate), plus a
waveform excerpt. Correlate with audio diagnostics, GC/memory/transition logs;
Java write/gap budget overruns suggest risk but are not confirmed underruns.
Record native failure messages separately from audible defects. Repeat timeline
playback for at least 10 minutes, including selection/loading/resize transitions.
Gaps between different chart runs are expected; do not count them as within-run
dropouts. This low-source-count fixture does not establish polyphony capacity:
repeat with a controlled dense real chart as a separate stress condition.

## Input-to-output latency

Use trigger.bms in MANUAL play, with lane 1 assigned to the same physical input
for all runs. Use a no-fail/practice setting at speed 1 if necessary, unchanged
between comparisons. Press once near each note; do not use AUTOPLAY, which removes
the input path. A fresh trigger is not guaranteed for unlimited extra presses
away from notes. Collect at least 30 successful isolated presses across runs.

Record an independent input reference and the audio onset in the SAME capture
clock, for example an appropriate hardware trigger/tap sensor on one channel
and the chosen output channel on the other. Keep sensor threshold, trigger
definition and audio-onset detection constant. An acoustic key click is only an
approximation of electrical actuation; a microphone output includes acoustic
propagation. Document those components, do not label the result pure driver latency.

```text
latency_ms = (audio_onset_frame - reference_frame) * 1000 / recording_rate
```

Use correlation/consistent onset detection on trigger.wav; its attack is not an
ideal impulse, so absolute onset threshold adds a systematic offset. Inspect
outliers, report sample count, median, p95 (nearest rank ceil(0.95*n)), min/max
and reference method. Preserve raw captures. Negative/implausible values indicate
a reference/detection problem, not a negative driver latency. Do not directly
subtract Java nanoTime from recording sample positions: those clocks are not
automatically synchronized. Without a common-clock reference, mark latency
NOT MEASURED, even if the API reports outputLatency or queue capacity.

## Comparison and current limits

Use the same fixtures, setup and matrix with the LWJGL2 baseline distribution and
the new distribution; fixtures can be copied into a separate baseline test root.
Compare each backend against itself first, then compare backends with the actual
device/rate/buffer differences visible. Keep original configs and account data
out of test reports. Do not tune defaults based only on an offline fixture test.

Current automated evidence: waveform/BMS regression, lifecycle/diagnostics
regressions, clean build, ZIP inventory/content validation and the separate
ZIP-native probe on macOS x86_64/Rosetta Java 17. No sound is emitted by fixture
generation or these data tests. Existing silent native audio tests, where run,
still do not establish acoustic timing.

**NOT TESTED / NOT MEASURED in this change:** audible fixture playback through
OpenAL/GdxAudioDevice/PortAudio, physical capture, speed error, dropout rate,
input-to-output latency, real ASIO/CoreAudio/ALSA, controller actuation timing,
Windows/Linux/macOS ARM-native, or a measured LWJGL2-versus-LWJGL3 comparison.
Complete the above matrix on target machines before claiming those pass.

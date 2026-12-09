# Controller Backends

Set the machine-wide selector in `config_sys.json` and restart the game:

```json
{"controllerBackend": "SDL"}
```

Merge this field into the existing configuration; do not replace the whole file.
`JINPUT` is the default for missing/null values. `SDL_RAW` and `SDL_RAW_ASYNC`
select the raw SDL3 joystick API (see below). `SDL_ASYNC` selects SDL3 Gamepad
with SDL/Jamepad-compatible logical IDs and the SDL binding bank. `SDL` selects SDL/Jamepad using
the already bundled gdx-controllers 2.2.4/Jamepad dependencies; it does not restore
the legacy OIS backend. There is no Launcher selection widget or live switch.
Initialization failure leaves keyboard input available and logs an explicit
warning, without switching backends or borrowing another backend's bindings.

## Library Versions

Gradle selects JInput **2.0.10** and Jamepad **2.30.0.0**. JInput's main JAR embeds
JUtils and platform plugins; `jinput-2.0.10-natives-all.jar` replaces the three old
`jinput-platform` native JARs. Do not add a separate old JUtils JAR. Windows natives
are all x86_64, Linux is x86_64, and the macOS JInput library contains both x86_64
and arm64 slices. The Java 17 dylib alias and explicit native-path override remain.
Jamepad keeps its published native bundle; gdx-jnigen-loader resolves to 2.5.2.
Ant's old definitions/local JARs are not changed.

The Jamepad button/axis enum order and configuration defaults match 2.26.5.0.
Saved banks/IDs, polling-time timestamps, FIFO/replay handling and scratch logic
are not migrated or renumbered. Native device names/order and the SDL mapping DB
can nevertheless change upstream: verify real PS2/USB adapters and scratch
encoders, rather than treating synthetic parity as proof for every device.

## Bindings

Every PlayModeConfig retains the existing `controller` array as the JInput bank.
The optional `sdlController` array stores SDL bindings independently, including
device name, START/SELECT, duration, JKOC Hack and analog scratch options.
These banks and the separate `sdlRawController` bank persist in
`player/<id>/config_player.json`.

The selected bank is activated before player validation, Launcher input-settings
editing and game key configuration. Existing `getController`/`setController`
callers operate on that bank. The active selection is transient and is not
written into player files. Existing two-argument player-file reads still select
JInput; the application passes Config's backend explicitly.

New SDL banks start with empty device names and all play/START/SELECT assignments
disabled. Configure them in the existing key configuration screen. No automatic
raw-to-gamepad number conversion is attempted. Keyboard/MIDI/mouse settings remain
shared, not duplicated per backend. Legacy axis-ID migration affects only JInput.
Malformed arrays are repaired and both banks retain mode-specific SP/DP lengths.

## FIFO and Timing

Both adapters implement QueuedController and feed the same fixed-capacity
ControllerEventQueue, duration processing and common judgment FIFO. The accepted
time remains the input poll's existing microsecond clock. No SDL/native timestamp
is substituted and equal-time events are not artificially spaced.

JInput retains its native polling rate and axis normalization. Its upstream event
queue is requested at 1024 entries instead of JInput's default 32, including the
native buffer where supported. Startup logs whether the Java queue was replaced;
JInput may swallow a native resize failure, so an unconfirmed resize is warned.
After draining events, button/first-POV states are reconciled with polled state on
event-free channels. DirectInput reads state before collecting events: channels
with events defer correction until an event-free poll, avoiding phantom releases
from an older snapshot. Observed short-tap edges remain in the common FIFO.
Absolute axes without an event also refresh their normalized snapshot; relative
axis deltas retain legacy event-driven handling, since JInput resets them each poll.
A correction uses
the usual duration gate/judgment poll time, not a fabricated historical time.

SDL initializes,
updates and quits on the application's render/owner thread, not from the judgment
thread. It uses Jamepad's low-allocation indexed controllers and caches all states.
Only those cached states/FIFOs are read by the input thread. Observed press/release
transitions from several SDL updates survive until consumed, even if the last
sample is released. Updates run independently of whether controller bindings are
currently enabled. Native calls are never duplicated from both threads.

**SDL limitation:** the current Jamepad API exposes sampled gamepad state, not
every native button edge. A press and release completed before the next render
update cannot be reconstructed. Thus SDL acquisition remains render/FPS paced;
using the same FIFO does not imply the same sampling latency or hardware
recognition as JInput. Logs explicitly identify this limitation. Frame stalls,
low FPS and real rapid taps require device testing.

SDL mapped buttons use their backend-specific IDs. D-pad directions additionally
appear as the legacy HAT aliases 28/29/30/31 (left/up/right/down), ORed with physical
buttons at those slots; diagonals activate two directions. Axis directions still
use IDs 32-47. Missing axes are neutral and nonfinite samples are rejected.
JKOC's axis-0/3 OR and analog-scratch v1/v2 algorithms are unchanged. Backend axis
ordering, native dead zones and available controls can differ, so physical PS2
adapters/scratch encoders may need reassignment or may be unmapped by SDL.

Focus loss/regain, configuration/clock reset, disconnect and overflow use the
shared FIFO boundaries. Overflow requests application exit rather than silently
dropping judgment events. Device inventory is fixed at startup: restart after
plugging in a new/reconnected device. No new hotplug/vibration support is added.
Polling is stopped/joined before backend release; SDL native destruction is
marshaled back to the owner thread and runs once. Deferred release is retained
if a poll has not stopped. Unobserved native events cannot be recovered by this
change. Snapshot reconciliation can recover a missing final held/released state,
but not an entire unobserved press/release round trip. Increasing capacity cannot
guarantee the absence of OS/native loss or lower hardware latency.

## Replays and Diagnostics

### KeyConfig assignment tracing

Use 4 (Controller 1) or 5 (Controller 2, when available) to select a device by
pressing a physical button. Axes, POV/D-pad and buttons already held are ignored.
Esc cancels without changing the device. Selection updates only the slot's device
name; it leaves the slot's button numbers, START and SELECT unchanged.
The existing 2/3 device cycling is still available.

Enter starts assignment capture. A controller press shows the device name,
logical input number and assignment result. A press from an unselected device
does not clear the existing binding or exit capture. Press Esc to cancel capture,
then use 2/3 to select the device and try again. Leaving KeyConfig normally saves
the player configuration.

With `-Dbeatoraja.inputDiagnostics=true`, filter the game log for `KeyConfig controller`.
Match the enumeration and event lines by `device=`: the log records devices visible to
the current backend, received inputs, logical button numbers, whether the assignment
was accepted, and whether the player config was written. JInput and SDL_RAW modes
can log received button/axis/POV events; in the mapped SDL modes the D-pad appears
as mapped directions rather than a physical hat index. Detailed input lines
are bounded per device and capture session; config assignment and save results
remain visible even if the input trace limit is reached.

SDL and JInput record the same logical key stream and `controllerEventKeys` mask.
There is no new replay format or backend-dependent replay math. Playback uses the
saved logical times/masks, not today's backend, bindings, duration or scratch
conversion. Legacy and keyboard-only replays keep their previous paths.

`-Dbeatoraja.inputDiagnostics=true` enables both backends' existing timing/edge
statistics. SDL device IDs are labeled `SDL:<slot>`; poll statistics describe SDL
render-thread sampling, not a 1000 Hz hardware guarantee. Backend/device logs
always identify selection, mapping limitations and absence of automatic fallback.

JInput adds cumulative `buttonSnapshotMismatches`, `povSnapshotMismatches`,
`axisSnapshotMismatches`, `snapshotDeferred` and `snapshotCorrections`. Mismatches
count channel observations per poll, not unique missing events. Deferred values
can simply be an older DirectInput snapshot, not lost input. The first correction
per device also emits a warning without requiring diagnostics.
`jinputEvents`/`jinputMaxEvents` count drained Java events; `jinputSaturatedPolls`
counts polls reaching a confirmed requested Java capacity. Saturation is only a
candidate: neither it nor a mismatch proves native overflow. Resize failure leaves
the effective capacity unknown, so no saturation count is inferred in that case.
No per-event logging/allocation is added to the production polling path; optional
diagnostics retain their existing counters/reporter overhead.

Regression: `./gradlew regressionJInputQueueRecoveryTest` uses the real JInput
AbstractController/EventQueue with a synthetic native event source, including
resize failure, pressure above 32/1024 events, missing presses/releases/axes,
snapshot/event ordering races, POV/physical-button OR, duration and replay parity.
PS2/USB adapter behavior and end-to-end latency still require real hardware tests.

## Verification

```sh
./gradlew regressionControllerBackendTest regressionSdlControllerManagerTest \
  regressionControllerEventQueueTest regressionJInputControllerCompatibilityTest \
  regressionKeyboardJudgeCompatibilityTest regressionWindowInputLifecycleTest regressionInputShutdownTest
./gradlew build distZip packagedZipSmokeTest
./gradlew regressionControllerLibraryCompatibilityTest controllerNativeSmokeTest
./gradlew packagedGameIntegrationTest
./gradlew packagedGameIntegrationTest -PcontrollerBackendTest=SDL
```

The SDL unit tests use synthetic controller states; they cover shared FIFO/time,
duration, POV/OR, JKOC and analog-scratch parity traces, focus/reset/disconnect,
replay versions, overflow, thread ownership and failed/deferred/normal cleanup.
The configuration tests cover old/default/null selection, independent banks,
legacy migration, corrupted data and file/JSON round trips.
The library compatibility test additionally checks native formats/CPU types,
extracted/alias bytes, stable SDL enums/defaults and embedded JUtils uniqueness.
The opt-in native smoke test initializes the host JInput plugin and SDL without
changing bindings; it does not simulate or measure physical input. Some macOS HID
devices may be inaccessible under the current OS permissions; enumeration warnings
must be reviewed separately from whether JNI loading itself succeeded.
On the tested macOS x86_64 / Java 17 host, JInput 2.0.5 and 2.0.10 in separate JVMs
both reported `Device open failed: -536870174` for two HID entries and enumerated
zero devices. The new plugin's support check and two SDL init/update/quit cycles
passed. This comparison does not establish the exact reason a HID could not be
opened, nor validate a physical gamepad; no OS permissions were changed.

The optional packaged-game test selects the requested backend only in its isolated
generated configuration. SDL runs require successful native initialization and
owner-thread shutdown, not merely an error-to-keyboard fallback. Passing without
a physical gamepad verifies lifecycle only, not device recognition or latency.
Windows/Linux and physical PS2-to-USB adapters, mapped/unmapped gamepads, scratch
encoders, low-FPS taps and native unplug/replug must be verified on real devices.

SDL thread constraint: https://wiki.libsdl.org/SDL2/SDL_PumpEvents

## SDL_RAW

Select `"controllerBackend": "SDL_RAW"` in `config_sys.json` and restart.
JInput remains the default and the existing `SDL` backend is unchanged. SDL_RAW
uses `org.lwjgl:lwjgl-sdl:3.4.3` with Windows/Linux x86_64 and macOS x86_64/arm64
natives. It uses SDL3's joystick API, not SDL GameController/Gamepad mappings.
This is separate from SDL2 inside Jamepad: Jamepad's Windows DLL exposes JNI
entry points but does not export the raw SDL functions needed by this backend.
No Ant definitions or existing library versions are changed.

On first selection, each mode deep-copies its JInput `controller` bank into
`sdlRawController`, including names, play/START/SELECT assignments, duration,
JKOC Hack and analog scratch settings. A **same-name device activates
automatically**, using the existing device-name matching rules. Entries with no
configured name start with assignments disabled. Once created, the raw bank is
independent: switching backends or editing raw bindings never edits JInput or
mapped SDL bindings. Existing version-0 axis IDs are migrated once on the copy.
This inherits configuration, not a guarantee of physical equivalence: SDL and
JInput names, button order, axis order/sign and dead zones can differ by OS/driver.
Different names require selecting the device in the existing key configuration;
verify every input before playing even when its name matches.

Logical button IDs remain 0-31. The first POV contributes left/up/right/down at
28/29/30/31, ORed with physical buttons at those logical slots. Diagonal POV
events preserve both directions. Axis directions remain 32-47 (eight axes).
By default logical button/axis indices use the same physical index. A raw-bank
ControllerConfig can optionally translate them without changing play-key IDs:

```json
{
  "sdlRawButtonMap": [3, 1, 2, 0],
  "sdlRawAxisMap": [3, 1, 2, 0],
  "sdlRawAxisInverted": [true, false, false, false]
}
```

In this example logical button 0 reads physical button 3 and logical button 3
reads physical button 0; axis 0 reads physical axis 3 and reverses its sign.
Omitted maps and entries use identity mapping; `-1` disables an entry. Maximum
map lengths are 32 buttons and eight axes. Physical indices must be 0-255 and
within the device's component count; invalid/unavailable entries are neutral.
Inversion applies after axis mapping, before unchanged JKOC/analog algorithms.
These optional tables are edited in JSON; no new mapping editor is added.

The render/owner thread pumps SDL3 events and publishes cached states. Only cached
state and the common FIFO are read by the judgment/input thread. Observed raw
button and first-POV transitions are queued in arrival order, including a complete
tap in one producer update. Snapshot reconciliation supplies missing final state;
it cannot reconstruct edges SDL/OS never reported. Axes intentionally remain
final snapshots per update, preserving the existing JKOC/analog update behavior;
intra-update axis reversals are not reconstructed. Native acquisition is still
render-paced, so stalls/low FPS can delay delivery; the FIFO is not a promise of
lower end-to-end latency. Poll-time microsecond judgment timestamps, duration,
common FIFO capacity/overflow policy and new/legacy replay paths are unchanged.

Focus/reset/disconnect clears the common FIFO using existing generation/baseline
boundaries. On focus changes, pending native edges are discarded until the next
producer snapshot establishes a fresh baseline; final held state is reconciled.
Do not expect a complete tap inside that focus boundary to become a game input.
Inventory is fixed at startup; restart after changing devices. Input
polling is stopped/joined before native release on the owner thread. Native
initialization/polling failures disable this backend with a warning; no silent
backend fallback occurs. `-Dbeatoraja.inputDiagnostics=true` labels these devices
`SDL_RAW:<slot>` and measures producer/consumer activity, not hardware latency.

```sh
./gradlew regressionSdlRawControllerTest sdlRawNativeTest
./gradlew sdlRawFatJarTest -PincludeTrustedIr=true
./gradlew packagedGameIntegrationTest fatJarGameIntegrationTest \
  -PcontrollerBackendTest=SDL_RAW -PincludeTrustedIr=true
```

The regression test covers bank migration/JSON, button/axis conversion, POV OR,
short taps, duration, unchanged timing/replays, JKOC/analog v1/v2 parity and
failure/deferred/normal release. Native tests use an isolated SDL virtual joystick
to exercise actual SDL3 button/hat/axis APIs and event FIFOs, including native
extraction from the Fat JAR. Virtual devices and packaged-game lifecycle tests
do **not** certify physical PS2-to-USB adapters, device naming/order, native input
quality, real rapid taps or Windows/Linux hardware latency. Verify those on the
target machine. SDL3 API: https://wiki.libsdl.org/SDL3/SDL_Joystick

## SDL_RAW_ASYNC

Select `"controllerBackend": "SDL_RAW_ASYNC"` in `config_sys.json` and restart.
No `async` boolean is used. `SDL_ASYNC` is the separate mapped variant below.
JInput remains the default.
Both raw selectors use the **same `sdlRawController` arrays**, including names,
play/START/SELECT assignments, duration, button/axis conversion, inversion, JKOC
and analog settings. Switching between them never creates a second raw bank or
copies JInput again. First-ever raw selection, including the async selector,
still deep-copies JInput and automatically activates a matching device name.
JInput and mapped SDL bindings remain independent.

SDL_RAW_ASYNC initializes/enumerates on the owner/main thread, then updates and
reads on the existing `Input polling` thread before BM judgment processing. It
does not create another acquisition thread or post render-loop acquisition jobs.
`SDL_UpdateJoysticks` updates manually; `SDL_PeepEvents(SDL_GETEVENT)` consumes
only the joystick event range without calling main-thread-only `SDL_PollEvent`
or `SDL_PumpEvents`. SDL3 automatic joystick updates are disabled for this
backend's lifetime and the previous hint is restored at cleanup. SDL2/Jamepad is
unaffected. The source/event buffer is accessed by one serialized poll at a time.

The existing input-thread cadence targets roughly 1 ms, not a hard realtime or
USB polling guarantee. Poll-time microseconds are sampled at their original
location; SDL timestamps are not substituted or used for interpolation. Digital
edges keep the same FIFO order/duration handling, logical IDs, POV OR and replay
format. Axes remain final snapshots per input poll, with unchanged normalization,
JKOC thresholds and analog v1/v2 algorithm calls. More frequent axis sampling can
observe movements previously hidden between frames, so live results/feel need
not be identical to render-paced capture; saved replays still use saved events.

Focus loss/regain clears FIFO and pending-native-event boundaries as before;
inactive input is drained but not forwarded as game input. Normal shutdown first
stops/joins input polling, then frees SDL resources on the owner thread. A native
read that has not returned defers release. An acquisition failure disables the
backend and excludes further reads before owner-thread cleanup, without stopping
shared keyboard/MIDI polling. No silent fallback or live switching is performed.

Startup logs include `acquisition=input-thread` and the first worker update logs
`SDL_RAW_ASYNC input polling started: thread=Input polling`. Optional diagnostics
use `SDL_RAW_ASYNC:<slot>` and measure actual poll gaps/duration. Buffers, arrays
and mapping tables are reused; no per-event Java allocation is added when
listeners/diagnostics are disabled.

```sh
./gradlew regressionSdlRawControllerTest regressionSdlRawAsyncControllerTest \
  sdlRawNativeTest sdlRawAsyncNativeTest
./gradlew sdlRawFatJarTest sdlRawAsyncFatJarTest -PincludeTrustedIr=true
./gradlew packagedGameIntegrationTest fatJarGameIntegrationTest \
  -PcontrollerBackendTest=SDL_RAW_ASYNC -PincludeTrustedIr=true
```

Both acquisition variants run the same synthetic mapping/POV/duration/time,
JKOC/analog v1/v2, focus and replay traces. Additional real Java input-thread
tests cover no-render progress, native reads pending at shutdown, owner release
and backend-only failure. The SDL3 virtual-device test also drives actual native
press/release/focus boundaries on the background input worker with no renderer,
checks non-joystick events are left untouched and verifies hint restoration.
Virtual/native loading tests on macOS do not certify physical controller latency,
macOS IOKit/RunLoop disconnect behavior, Windows device notification paths, Linux
drivers, or PS2-to-USB button/axis order. Test these on each target OS/device,
especially low-FPS/render stalls, rapid chords, scratching and unplug/replug.

Thread contracts: https://wiki.libsdl.org/SDL3/SDL_UpdateJoysticks and
https://wiki.libsdl.org/SDL3/SDL_PeepEvents (any thread); initialization and event
pumping retain their documented main-thread constraints.

## SDL_ASYNC

Select `"controllerBackend": "SDL_ASYNC"` in `config_sys.json` and restart.
This uses the existing LWJGL SDL3 Gamepad binding, not Jamepad on another thread.
The unchanged `SDL` selector still uses SDL2/Jamepad and render-paced capture.
Both selectors read/write the **same `sdlController` arrays**; there is no new
binding bank, copy or renumbering. Existing name, play/START/SELECT assignments,
duration, JKOC and analog options survive switching, JSON and player-file reads.
First selection without an existing SDL bank starts unassigned, just like SDL;
JInput bindings are not silently copied. Raw conversion profiles are ignored by
the mapped backend even if those optional fields occur in its ControllerConfig.

The source converts SDL3 buttons into exactly the 21 Jamepad 2.30 logical IDs,
including BACK=4, GUIDE=5, START=6, sticks=7/8, shoulders=9/10, D-pad=11/12/13/14,
MISC1=15, paddles=16-19 and TOUCHPAD=20. Explicit constant tables are used instead
of assuming enum ordinals or exposing newer SDL3 extras. D-pad left/up/right/down
also produce the existing OR aliases 28/29/30/31. Unavailable controls are neutral.
Axes retain LEFTX/LEFTY/RIGHTX/RIGHTY/left-trigger/right-trigger at 0-5 and judgment
direction IDs 32-43. Unsupported trailing axes are trimmed as with Jamepad;
missing axes read zero. Both signed axis endpoints use division by **32767**
followed by [-1,1] clamping, matching Jamepad plus the existing SDL adapter, not
raw input's negative divisor of 32768. No extra Y inversion or dead zone is added;
SDL mapped triggers retain their 0..1 range.

Before enumeration, SDL3 imports the **same bundled `gamecontrollerdb.txt`** used
by Jamepad. Startup logs the imported count, mapped/joystick names and resolved
mapping for each device. This reduces differences but does not guarantee SDL2
and SDL3 recognize every physical device, GUID or mapping identically. Saved
names are not guessed or overwritten when different; choose the device in key
configuration and verify physical bindings. Imported mappings are SDL3-local;
SDL2/Jamepad and its library version/native build are not changed.

Native initialization/open/close remain on the owner/main thread. The existing
input worker manually calls `SDL_UpdateGamepads`, drains joystick/gamepad events
with `SDL_PeepEvents`, and forwards mapped button transitions in arrival order.
Underlying joystick events must also be drained: SDL generates mapped events via
an event watcher, and leaving raw events unread would grow its native queue.
Non-controller event ranges (e.g. user events) are not consumed. No PollEvent or
window pump runs on the worker. SDL3 auto-update is disabled/restored as with
SDL_RAW_ASYNC. Native/event buffers and primitive state arrays are reused.

Shared FIFO, generation/focus boundaries, overflow fail-closed policy and
stop/join/owner cleanup are the same as SDL_RAW_ASYNC. Existing judgment poll
timestamps, duration, JKOC thresholds, analog v1/v2 call frequency and replay
formats/playback paths are unchanged. More frequent sampling and native edge
history may change live accepted times and reveal movement/taps previously
hidden between frames; it does not reproduce historical hardware timestamps or
promise identical live results/latency. Axes remain one final snapshot per poll.

```sh
./gradlew regressionControllerBackendTest regressionSdlGamepadCompatibilityTest \
  regressionSdlControllerManagerTest regressionSdlRawAsyncControllerTest
./gradlew sdlGamepadNativeTest sdlGamepadFatJarTest -PincludeTrustedIr=true
./gradlew packagedGameIntegrationTest fatJarGameIntegrationTest \
  -PcontrollerBackendTest=SDL_ASYNC -PincludeTrustedIr=true
```

Regression tests compare the unchanged SDL producer with the new logical adapter
for all legacy buttons, D-pad aliases, duration, axis/JKOC/analog traces and
judgment key/state/time order. All 65,536 int16 normalization inputs are checked.
Separate tests cover shared bank identity/setters/disk persistence, raw-profile
isolation, short native taps, existing compressed/legacy replays, focus and
failure/deferred shutdown. A real SDL3 virtual Gamepad uses deliberately swapped
physical buttons/axes and a custom mapping to verify standard mapping (not raw
IDs), native D-pad/triggers, START/SELECT, no-render worker capture, focus/unplug,
hint restoration and non-controller-event isolation in normal/Fat JAR runtimes.

Physical PS2-to-USB adapters, SDL2/SDL3 device names/GUID/mapping differences,
driver dead zones/Guide timing, actual latency, rapid chords/scratching, Windows
and Linux native behavior and macOS physical IOKit/RunLoop paths still require
real-device/OS validation. Virtual-device success is not hardware certification.

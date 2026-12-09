# Input polling lifecycle

`BMSPlayerInputProcessor` owns one `InputPollingThread`. `MainController.create()`
starts it at the same point as before. The millisecond-change gate and
`Thread.sleep(0, 500000)` are unchanged. Judgment timestamps still come from the
existing microsecond clock inside `poll()`; assignments, duration, POV, JKOC Hack,
analog scratch and replay event formats are not changed by shutdown handling.

## Shutdown order

1. Mark input as closing, request polling stop and interrupt its idle sleep.
2. Join the worker outside the keyboard/controller polling monitors (up to two seconds).
3. Stop accepting MIDI callbacks and wait for an in-flight callback to finish.
4. Close acquired MIDI transmitters, then their opened devices. One close failure
   does not prevent the remaining resources from being closed.
5. Disable local input state and judgment queues; detach the controller poll runner,
   release controller event queues/listeners/diagnostics and clear device references.

LWJGL3 disposes lifecycle listeners before the application's `dispose()`. The
JInput manager therefore invokes the same stop/join hook before releasing its
resources, without holding its polling monitor. `MainController.dispose()` stops
input before destroying states and other application resources. `MainLoader`
also closes input in `finally` when application startup/rendering fails.
Repeated shutdown, shutdown before start, and partial initialization are safe.

If a native poll does not return within the join timeout (or the joining thread
is interrupted), cleanup is deferred to the worker after that poll returns.
Devices are never forcibly closed while a poll is using them. A permanently
stuck native call cannot be safely terminated by Java; this is logged and is not
a guarantee of bounded JVM termination. A controller-only poll failure disables
that backend without stopping keyboard/MIDI polling.

GLFW callbacks and `PollingLwjgl3Input` remain owned by the LWJGL3 backend and are
disposed by it on the window thread. JInput 2.0.5 exposes no public environment
close API; its native handles remain owned by its JVM shutdown hooks. This change
releases application references/queues rather than attempting private native APIs.

## Verification

```
./gradlew regressionInputShutdownTest regressionMidiInputLifecycleTest
./gradlew lwjgl3InputShutdownSmokeTest
./gradlew clean build
```

The regressions use synthetic clocks, blocked polls and fake MIDI devices to
check stop/join/release order, timeout/interruption, self-close, startup/poll
failure, late callbacks and idempotence without enumerating host devices.
The optional smoke test uses a real GLFW window with synthetic controller/MIDI
devices and checks the actual backend-first lifecycle order. macOS runs it with
`-XstartOnFirstThread`. Physical device unplug/driver stalls and MIDI-driver
shutdown behavior still require real-hardware verification on each target OS.

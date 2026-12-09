# Window input lifecycle

Keyboard, controller and mouse-scratch gameplay input is suspended while the
GLFW window is unfocused or iconified. This is an input boundary, not a new
game pause or a change to chart/judgment clocks.

## Boundary behavior

- Focus/iconify callbacks always forward the original LWJGL3 window callbacks.
  They are attached on the first input update because the backend installs its
  window callbacks after creating its input object. A snapshot check in update
  also reconciles the initial focus state. Loss/regain within one frame is not
  collapsed into the final focused snapshot.
- Boundaries serialize with the input poll using its existing keyboard monitor.
  No GLFW calls are added to the worker. Diagnostics locks are not held while
  invoking the boundary listener.
- On loss, unconsumed keyboard raw edges and sampled mouse movement are cleared.
  Detached mouse batches are invalidated. Keyboard/control state and scratch
  algorithms are reset; live held game keys receive a release using the existing
  microsecond clock origin, without waiting for the configured minimum duration.
  START/SELECT, pending mouse actions and analog scroll state are cleared.
- Controller native polling continues while inactive so driver queues are
  drained, but raw FIFO capture/gameplay translation is gated. On the first
  active poll, button/POV/digital-axis states and analog scratch positions become
  the new baseline. Existing held buttons must be released before another press;
  a background axis-position jump is not interpreted as a scratch. New motion
  after this baseline uses the unchanged algorithms and sensitivity.
- Keyboard held snapshots at a boundary are suppressed until release. Mouse
  geometry is rebased and the cursor recentered before further motion delivery.
  Pure resize/monitor-movement behavior remains unchanged: only focus/minimize
  boundaries discard the old movement FIFO.

Already accepted logical judgment events are **not** discarded: their original
timestamps/order are retained, followed by the boundary release. The replay log
contains those same releases. Discarding a logical press after it had already
been logged would make live judgment differ from replay. Only unaccepted raw
events are discarded. Recorded replay streams themselves are not rewritten or
given synthetic focus releases; old/new replay formats and key metadata remain
unchanged. Ordinary focused polling still uses the previous clocks, durations,
key assignments, POV mapping and JKOC/analog scratch algorithms.

## Verification

```
./gradlew regressionWindowInputLifecycleTest
./gradlew lwjgl3WindowInputLifecycleTest
./gradlew clean build
```

The hardware-free regression uses the real BMS/JInput adapters with fake devices
for held buttons/POV, JKOC, both analog scratch modes, raw FIFO disposal and
replay isolation. The native integration invokes the installed GLFW callbacks
in a real window, including same-frame loss/regain and minimization without a
focus-loss callback. It exercises keyboard holds, accepted-event/replay parity,
pending keyboard taps, both mouse-scratch versions and post-resume input.
It does not inject OS-wide input or prove physical hardware latency.

On Windows/Linux/macOS, also test actual Alt+Tab, minimize/restore, fullscreen
switches and mixed-DPI monitor movement while holding gameplay and START/SELECT
inputs. Check repeated transitions, low rendering FPS, controller driver stalls,
and long-note release behavior with actual devices. Operating-system synthetic
key releases on focus loss cannot be distinguished from physical releases.

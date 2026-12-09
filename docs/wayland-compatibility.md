# Native Wayland window/input compatibility

## Scope and findings

The backend is detected with glfwGetPlatform, NOT XDG_SESSION_TYPE or
WAYLAND_DISPLAY. An XWayland window is the X11 backend and keeps the old path.
No dependency/native-library versions or default backend selection are changed.
The opt-in X11 IME library remains X11-only and must not be selected for native
Wayland. A Wayland IME bridge is not part of this change.

The pinned GLFW source is revision 3eaf1255b29fdf5c2895856c7be7d7185ef2b241
(from lwjgl-glfw 3.3.3's Linux native metadata). Relevant upstream sources:

- https://github.com/glfw/glfw/blob/3eaf1255b29fdf5c2895856c7be7d7185ef2b241/src/wl_window.c
- https://github.com/glfw/glfw/blob/3eaf1255b29fdf5c2895856c7be7d7185ef2b241/src/input.c
- libGDX gdx-backend-lwjgl3 1.14.2 sources: Lwjgl3Graphics, DefaultLwjgl3Input.

Findings: global window position get/set are unavailable on this backend.
DefaultLwjgl3Input.setCursorPosition invokes a synthetic cursor callback even
after an unsupported physical warp; centering repeatedly in normal cursor mode
can therefore manufacture movement. In GLFW_CURSOR_DISABLED, GLFW instead
changes its virtual cursor position without invoking the unsupported physical
warp. libGDX's getMonitor, fullscreen setter and windowed-size setter internally
query window position, so avoiding only beatoraja's direct calls is insufficient.

## NVIDIA EGL workaround

If native Wayland on the NVIDIA proprietary driver reports `EGL: Failed to clear
current context` at startup or exit, enable **NVIDIA Wayland EGL workaround**
in the Launcher's Video settings on Linux. The preference is saved in
`config.json`. An explicit JVM option overrides it for the current run only
(`true` enables it and `false` disables it):

```sh
JAVA_OPTS='-Dbeatoraja.nvidiaWaylandWorkaround=true' sh ./bin/beatoraja
```

The option is off by default. On Linux with a nonempty `WAYLAND_DISPLAY` and no
explicit `XDG_SESSION_TYPE=x11`, it adds `__GL_THREADED_OPTIMIZATIONS=0` to the
game child's environment before the driver loads. It does not modify the
Launcher or display probe, select a GLFW backend, detect the GPU, or override an
existing value of the NVIDIA variable. The window diagnostics still report the
actual GLFW backend. To compare frame pacing, use the same configuration with
the option on and off.

## Implemented policy

- WindowModeController saves/restores logical client size on Wayland but never
  queries/sets desktop position, work areas or decoration offsets for placement.
  The compositor chooses position. Without windowed history, Config size is
  bounded by the known logical fullscreen size; compositor constraints still win.
- Wayland transitions bypass libGDX's position-dependent mode setters and use
  glfwSetWindowMonitor on the existing window/EGL context. Framebuffer/configure
  callbacks update libGDX asynchronously. No synchronous configure size is assumed.
  No reflection, replacement Graphics object or fake framebuffer callback is used.
  Swap interval/configured VSync is not overridden. Fullscreen entry requests the
  primary output because this GLFW exposes no current output for a windowed
  surface; it does NOT claim to preserve the current physical output.
- Window/input/frame diagnostics no longer call getMonitor/getWindowPos on
  Wayland. Unknown desktop positions/output/refresh are labelled unknown (zero
  placeholders must not be read as real coordinates/Hz). In fullscreen the
  requested monitor's reported video-mode rate is available, not a measured
  presentation cadence. Diagnostic changes do not change FPS/VSync settings.
- Captured mouse scratch keeps the old logical `position - center` and virtual
  reset per publish. No framebuffer/content-scale factor or raw-motion policy
  is added. During play, enabled Wayland scratch requests capture immediately
  when focused and hovered, rather than waiting for cursor-idle hiding.
- Outside capture, Wayland uses consecutive integer endpoint differences and
  NEVER requests a warp. Normal UI cursor positions are retained. This bounded
  path can stop at window edges; it is not equivalent to continuous locked input.
  Configuration/selection/text screens are not automatically captured for scratch.
- Capture/refocus/size/framebuffer/content-scale transitions re-prime the origin,
  discarding the ambiguous boundary sample only. Valid pre-boundary FIFO records
  survive; no algorithm reset, timing conversion, threshold, key mapping or replay
  format is introduced. Physical motion coinciding with re-prime is not separable.
- A synchronous GLFW refusal of Wayland capture restores normal mode, warns once
  and avoids repeated capture attempts until the native window handle changes.
  Existing error callbacks are forwarded/restored. Requested DISABLED mode is
  NOT an acknowledgement of compositor pointer-lock activation; actual protocol
  activation/latency still needs a real server. No global error suppression.

The endpoint sampler and diagnostics allocate no additional per-frame buffers.
The temporary capture-error observer is allocated only on capture transitions.
MouseScratchInput's poll clock and both old/new replay handling remain unchanged.

## HiDPI and compositor limitations

Use logical width/height for input, skin clicks and scratch units. Framebuffer
dimensions/content scale are geometry-change signals, not sensitivity multipliers.
Do not infer monitor movement from nonexistent global coordinates. Captured
relative/virtual motion does not need the global window origin; uncaptured
window relocation without a size/focus/scale event cannot be identified from
this API, so title-bar dragging while using bounded input remains a real-machine
check. The compositor may choose a different output or restore size/position.

The pinned GLFW Wayland backend uses integer wl_surface buffer scale; this
change does NOT add fractional-scale/viewport protocol support or upgrade GLFW.
125/150% synthetic math tests do not prove compositor image sharpness/physical
sensitivity. On this source version iconification is not observable via xdg-shell:
the GLFW iconified attribute returns false; diagnostics mark that limitation.
Focus loss still gates input, but minimization with unusual focus behavior needs
real GNOME/KDE/wlroots testing. No promise of global cursor positioning is made.

## Automated checks

```sh
./gradlew regressionWindowModeControllerTest regressionWaylandCompatibilityTest regressionMouseMotionQueueTest
./gradlew lwjgl3WaylandPolicyTest lwjgl3MouseScratchGeometrySmokeTest
./gradlew lwjgl3StageFramebufferTest lwjgl3WindowInputLifecycleTest
./gradlew build distZip packagedZipSmokeTest
```

Headless tests cover compositor-controlled size restoration without forbidden
position/work-area calls; positioned desktop behavior remains tested. Pure
sampler tests cover capture transitions, stationary endpoints, reversals, FIFO
retention and 1/1.25/1.5/2 scale math. Existing real scratch converters compare
sampled paths with the legacy path for key/analog states, microsecond event
times, and both replay generations.

lwjgl3WaylandPolicyTest runs the no-position input policy on an actual host GL
window with synthetic cursor callbacks. It tests bounded/captured sampling,
capture release and resize; it does NOT make a macOS window into Wayland.
Other existing GL tests cover click/Scissor/FBO geometry and focus/FIFO behavior.

On a Linux machine with a working native Wayland compositor (not an X11-only
GLFW override), use:

```sh
./gradlew nativeWaylandWindowTest
./gradlew nativeWaylandWindowTest -PwaylandFullscreen=true
```

This task requests GLFW_PLATFORM_WAYLAND before initialization and asserts the
actual backend. On Linux failure to initialize Wayland is a FAIL, not an X11
fallback/pass. Other OSes SKIP. Fullscreen checks are optional to avoid changing
the desktop unexpectedly; only this test window's mode/size is requested.
It requires window focus/pointer entry; do not move the mouse during synthetic
samples. Capture refusal is reported separately, not as continuous-input success.

## Manual acceptance matrix

Repeat a known song/skin/config on Xorg, XWayland and native Wayland. Record OS,
compositor/version, GPU/driver, JVM, actual GLFW backend and the distribution hash.
Enable window/input diagnostics; add frame diagnostics for pacing comparisons.

1. Resize, fullscreen entry/exit, fullscreen startup and repeated round trips.
   Check requested/actual logical size; position is compositor-controlled.
2. Use monitors at 100/125/150/200%, move between them and repeat fullscreen.
   Check click hitboxes, Scissor, font/BGA placement, framebuffer dimensions and
   content-scale changes; neither a native scale nor framebuffer ratio alone
   proves correct compositor fractional scaling.
3. Configure scratch distances/directions identically. Check slow motion,
   reversals, stopped input, edge behavior, automatic capture and clean release
   on return to selection. Compare real motion with the X11 baseline.
4. Alt-Tab, minimize/restore, pointer leave/re-enter and rapid mode/scale changes:
   no stuck keys, burst of stale FIFO records or geometry-induced scratch.
5. Verify normal selection/text clicks remain usable and exiting while captured
   releases the window/process. Test compositors without pointer-lock protocols
   and confirm explicit bounded fallback rather than repeated warnings/warps.

**Not verified on this host:** native Linux Wayland initialization/protocols,
GNOME/KDE/wlroots, real output selection/fullscreen configure order, pointer-lock
activation, physical sensitivity/latency, mixed-monitor fractional scaling or
minimize behavior. Host-GL policy checks are not substitutes for that matrix.

Executed on macOS x86_64/Rosetta Java 17: full build/standalone regressions,
distribution/ZIP-native-load/exit checks, the host-GL Wayland-input policy test,
existing scratch geometry, Stage/FBO/Scissor and text-input/focus-lifecycle tests.
The desktop geometry and Stage/FBO tests were also repeated with real fullscreen
round trips enabled. The host observed 2x framebuffer scaling; other fractional
scales were synthetic math checks only. nativeWaylandWindowTest was SKIPPED,
not passed. No native Wayland compositor or physical sensitivity/latency was tested.

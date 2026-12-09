# Window / HiDPI verification

## Coordinate contract

The game uses `HdpiMode.Logical`. GLFW cursor coordinates, mouse scratch distances
and `Graphics.getWidth()/getHeight()` are logical pixels. Skin mouse coordinates
use the configured resolution, stretching X and Y independently:

```
skinX = cursorX * skinWidth / logicalWidth
skinY = skinHeight - cursorY * skinHeight / logicalHeight
```

Integer rounding is preserved. Using backbuffer dimensions here would shrink or
displace click targets on Retina displays. Move, click and drag share this mapping;
zero-size windows ignore these events. Multiplication uses long intermediates.
MainController explicitly initializes the SpriteBatch projection from Config's
resolution, not from the initial logical window size. The projection stays fixed
on resize, preserving the existing stretch-to-window skin coordinate contract.

`SkinObjectRenderer.pushClip` projects skin coordinates through its camera and
SpriteBatch transform. `ScissorStack` uses libGDX HiDPI conversion to apply the
logical rectangle to the framebuffer. Do not multiply the clip by DPI again.
This assumes the normal full-window viewport; custom viewports/framebuffers
need separate checks.

Mouse scratch still uses logical pixel distances, without new sensitivity
adjustments. Ten logical pixels remain ten input units at 1x and 2x. Equal
physical mouse travel is not guaranteed across OS acceleration/display settings.
Callback-only movement remains out of scope; see [mouse FIFO](mouse-scratch-events.md).

## Enable observations

Add this VM option (forwarded to the game child of the JavaFX Launcher):

```
-Dbeatoraja.windowDiagnostics=true
```

Or use Gradle:

```
./gradlew run -PwindowDiagnostics=true
```

Owner-thread observations log changes in logical/backbuffer size, window position,
monitor origin, focus, fullscreen and iconified state. Records include GLFW content
scale, monitor name, refresh rate and backbuffer-per-logical ratio. Content scale
and backbuffer ratio are separate measurements. Cursor positions, typed characters
and account data are not logged; window/monitor positions are. This does not
measure hardware latency. Intermediate changes between samples can be missed.

No reporter thread or per-frame Snapshot allocation is added. Enabled native
geometry queries have overhead; dragging may produce many logs. For scratch
investigation, also enable `-Dbeatoraja.inputDiagnostics=true` and compare geometry
with sample/warp counts and delivered path. Fullscreen requests log requested
mode/size, result and actual mode. Failed switches warn even without diagnostics
and no longer change Config to a mode that was not selected.
The initial SpriteBatch projection is also compared with the configured skin
resolution (`Window skin projection`, `matchesConfigured`).

## Automated checks

```
./gradlew regressionWindowDiagnosticsTest
./gradlew regressionSkinProjectionTest
./gradlew regressionWindowModeControllerTest
./gradlew regressionMouseScratchGeometryTest
./gradlew lwjgl3HiDpiSmokeTest
./gradlew lwjgl3HiDpiSmokeTest -PhidpiTestFullscreen=true
./gradlew lwjgl3HiDpiSmokeTest -PhidpiTestFullscreen=true -PhidpiTestStartFullscreen=true
./gradlew lwjgl3MouseScratchGeometrySmokeTest -PhidpiTestFullscreen=true
```

The regression checks 1x/1.25x/1.5x/2x geometry, click rectangles, real
move/click/drag handlers, zero-size inputs and integer overflow.
SkinProjectionTest checks the production projection for every Resolution, with
smaller/larger and different-aspect windows, framebuffer scales and inverse
mouse mapping. It also runs against the installed distribution's application JAR.

The native test starts a 480x360 window with a 320x240 skin projection, resizes it repeatedly,
and reads framebuffer pixels from the production skin clip renderer. It checks
clip interior/exterior, nested push/pop, GL errors, logical cursor coordinates
and synthetic ten-pixel movement. Drawn and clickable clip edges are compared,
including immediately after startup with mismatched sizes. It uses the same
projection builder as MainController, rather than independently configuring the
test projection. It never reads game config, charts or IR data.

Fullscreen is separately opt-in because it affects the desktop temporarily. It
uses the current monitor's current mode, then restores the previous 400x300 logical
window twice through the same WindowModeController used by MainController. The
startup-fullscreen option also exercises the history-free Config-based fallback
(640x480 for this test). It does not synthesize the MainController hotkey or every
video mode. Actual DPI is tested
only on the monitor containing the test window. Synthetic scale tests do not
replace mixed-DPI hardware testing.

## Manual matrix

Use Windows (100/125/150/200%), macOS Retina plus external display, and Linux on
supported desktop sessions. Record OS, GPU/driver, JDK architecture, monitor
sizes/scales, display mode and logs.

1. Repeatedly resize the selection window and change its aspect ratio. Click
   search input, song bars and skin buttons at center/edges; also test dragging.
2. Toggle WINDOW/FULLSCREEN with the game shortcut on each monitor. Include
   focus changes and minimize/restore, with visible clipped skin objects.
3. Move slowly and quickly between different-DPI monitors, also straddling both.
   Recheck click edges, clip edges, image sharpness and cursor alignment.
4. Enable mouse scratch with unchanged distance/threshold. Compare ordinary and
   reverse movement on each display. Without moving the mouse, resize/switch
   screens and look for a false scratch due to the changed center.
5. Repeat select -> play -> result -> select, with/without video BGA. Correlate
   freezes with geometry logs. For a macOS Metal command-encoder assertion,
   collect the native crash report as well as Java logs.

## Findings and remaining risks

- Fixed initial projection mismatch: SpriteBatch previously used the initial
  logical window size whereas skin destinations/input used Config resolution.
  The projection now uses Config resolution as well. Initial logical size can
  differ due to fullscreen DPI scaling or OS size constraints without changing
  the skin coordinate system. Diagnostics should report matchesConfigured=true.

- Fixed a reproduced nested-clip bug: the renderer reused the outer rectangle
  for an inner push, corrupting stack restoration (e.g. destination clip plus
  SkinHidden). Rectangles are now retained and reused separately at each depth.
  The native regression failed before the fix and verifies restoration afterward.

- Fullscreen exit now restores the last windowed logical client size, captured
  immediately before each entry, rather than the display mode/framebuffer size.
  No DPI multiplier is applied. Saved sizes are preserved even for windows that
  span monitors. Positions are clamped to a current work area, selected by largest
  overlap and then nearest center if the old monitor was disconnected. The work
  area and frame insets are queried after exiting, once the desktop video mode is
  restored. Saved positions may be adjusted by the OS/window manager as well.
- Starting fullscreen has no window history: use Config resolution, fit this
  fallback to the selected work area including window decorations, and center it.
  A subsequent entry captures the actual window dimensions as usual. State is
  per game session; Config resolution, skin projection and input sensitivity are
  not changed by toggling. Window decorations are not changed. Switch failures
  retain the saved bounds for retries; if only post-switch positioning fails,
  Config still follows the actual window/fullscreen state.
  Transitions and MainController rendering are guarded against reentry from
  synchronous resize callbacks (observed on macOS); native smoke tests use the
  same guard to avoid recursively switching while GLFW is still changing mode.
- Scratch center changes are now rebased instead of interpreted as motion. The
  sampler compares logical/framebuffer sizes, window position, content scale,
  fullscreen monitor, handle and active state; a boundary sample is not queued,
  and the cursor is recentered when focused with usable dimensions. Fullscreen
  transitions explicitly invalidate the baseline before and after native calls.
  Stable subsequent movement retains the original units and poll timestamps.
  Valid pre-transition FIFO records are preserved; geometry changes alone do not
  reset the algorithms, timers or replay metadata. Actual movement coinciding
  with a boundary sample cannot be distinguished and is also omitted. This is
  not callback-level motion capture or a hardware-latency guarantee.
- Skins stretch instead of letterboxing. Aspect changes affect X/Y differently;
  input mapping follows the same rule.
- Scene2D stages and custom skin framebuffers/viewports need separate checks.
- Passing pixel tests does not rule out driver faults, native resize crashes,
  focus bugs, physical input latency or mixed-monitor issues.

Ant definitions and native dependency versions are unchanged.

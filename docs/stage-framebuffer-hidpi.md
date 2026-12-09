# Scene2D and preview framebuffer coordinates

## Findings and fixes

The game stretches its configured skin resolution to the logical window. The
editable `SkinText` overlay previously used `FitViewport`, which letterboxed
instead, and its viewport was not updated on window resizing. A newly created
Stage could therefore disagree with the skin's drawing and click coordinates.

The overlay now uses `StretchViewport` with the same configured skin resolution.
Its viewport is initialized when focused and updated by `MainState.resize()`.
`MainController` also checks before drawing, covering reused/inactive stages and
missed resize notifications. Zero-sized minimized windows do not replace valid
viewport bounds. Stage drawing applies that viewport so the physical GL viewport
is refreshed even when only framebuffer DPI changes. Mouse coordinates remain
logical; they are not multiplied by DPI before Stage unprojection. The input
multiplexer retains the skin mouse observer when the editor is activated.

`SkinPreview` had another coordinate mismatch: its FBO uses skin-sized pixels,
but skin scissors used the window viewport and its DPI conversion. An outer
window clip could also affect the preview clear/draw, and `FrameBuffer.end()`
restored the default framebuffer rather than a nested caller's framebuffer and
viewport.

`SkinRenderTarget` now scopes preview FBO work, including buffer creation. It
captures/restores the actual framebuffer binding, viewport, scissor enable/box
and clear color in `finally`, including rendering failures. Skin rendering into
this target calculates clips in target pixels, intersects its own nested clips,
and calls raw `glScissor` without applying window DPI again. The caller's global
`ScissorStack` remains untouched. Ordinary on-screen skin clipping continues to
use the existing libGDX ScissorStack/HiDPI path. Preview matrices and state buffers
are reused rather than allocated every frame. No skin destination coordinates,
JSON/Lua definitions, texture resolution or aspect-ratio policy are changed.

JavaFX Launcher stages are separate JavaFX windows, not libGDX Scene2D stages;
they are not modified by this change.

## Verification

```
./gradlew regressionStageViewportTest
./gradlew lwjgl3StageFramebufferTest -PviewportFullscreen=true
./gradlew clean build
```

The hardware-free regression checks nonuniform window sizes and 1x/1.25x/1.5x/2x
framebuffer scales against production skin click conversion. The real GLFW test
uses the actual SkinTextInput, FreeType font, Stage hit testing/property commit,
and SkinPreview rendering path. It verifies text pixels and both horizontal hit
edges, resize/fullscreen/window restoration, a preview inside a nondefault parent
FBO/viewport/scissor, nested clips, transparent outside pixels, and exception
restoration. Synthetic state objects avoid player databases, MIDI and IR access.

The fullscreen flag is optional because window-system policy may prevent mode
switches in CI. Native pixel tests on one macOS machine do not establish behavior
on all Windows/Linux drivers or mixed-DPI monitors. Those environments still
need real monitor-movement and resize tests. IME behavior is outside this test.

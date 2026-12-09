# Real GL BGA / skin lifetime verification

## Run

```sh
./gradlew lwjgl3BgaSkinIntegrationTest
./gradlew lwjgl3BgaSkinIntegrationTest -PglIntegrationCycles=24
```

This optional desktop test opens a 640x480 LWJGL3 window with audio disabled.
It requires a working OpenGL desktop and the bundled JavaCV/FFmpeg/FreeType
natives for the running JVM architecture. macOS uses `-XstartOnFirstThread` via
the Gradle task. Unsupported/missing native libraries fail the test, not silently
skip it. Default: eight lifetimes, alternating two video encodings; cycles are
clamped to 2-100.

The test does not start MainController or JavaFX, read player configuration,
connect to an IR, use a user's chart/video/skin, or modify song databases.
Small color-coded movies and a transparent PNG are generated under
`build-gradle/gl-integration/`. Movies are 20 FPS, 24 frames: red, green,
then blue. Raw BGR24 AVI (66x48) and MPEG4/YUV420P AVI (80x48 and 66x48) are generated with the existing
FFmpeg recorder, without downloading assets or requiring an external ffmpeg CLI.
The odd RGB row byte count exercises row padding/stride handling.

The first and last lifetimes save `scene-0.png` / `scene-<last>.png` for visual
inspection. Test media and screenshots are not included in the distribution ZIP.

The compressed AVI can report zero stream bitrate. The existing openGrabber
compatibility probe may then print missing-stream exceptions before selecting
the default stream. This behavior is unchanged: the test still requires decoded
pixels, completed playback phases and cleanup assertions to pass, rather than
using the absence of stderr output as its success criterion.

## Production paths exercised

- BGAProcessor.setModel loads generated video and image via SongResource and
  the existing movie/image resource pools. BGAProcessor.prepare/prepareBGA and
  drawBGA drive decoding and the production BGA stretch/shader path.
- Two SkinBGA destinations draw the same processor/texture in different regions.
  Pixel reads verify both locations and the right edge, not just non-null frames.
- Movie time advances to the green/blue ranges, then BGA prepare resets playback.
  Stop must make the frame inactive; play resumes it. Loop playback must reach
  EOF and return from blue to red. These checks follow the existing API:
  getFrame changes the requested playback clock; a backward seek/restart uses
  prepare/play, not a nonexistent arbitrary seek API.
- Skin's private drawObject boundary is invoked through a test-only reflective
  adapter so destination clipping is the actual implementation, not copied test
  clipping code. SkinImage.prepare/draw and real SkinObjectRenderer are used.
  Nested ScissorStack pushes/pops verify intersection/restoration with pixel
  samples and assert no residual scissor test state.
- SkinTextFont and shared SkinFontSource generate Latin, Japanese and
  supplementary fallback glyphs using real FreeType. Direct and cached layouts
  must produce nonblank pixels; cached green/50%-alpha text is checked against
  framebuffer channel ranges. This is not an assertion that the font contains a
  native emoji glyph: the production missing-glyph fallback is valid.
- Each synthetic transition disposes its Skin and BGAProcessor, repeats disposal
  to check idempotence, and waits for its captured decoder thread to end. Font
  atlas Pixmaps, the BGA image-cache Pixmap, shared font source, native grabber,
  video Pixmap, compressed movie bytes and row-copy buffer are checked for release.
  JavaCV's static InputStream registry must return to its initial size as well.
- The test temporarily defers actual worker-posted GL upload runnables. It
  disposes the owner with uploads queued, then executes those runnables on the
  real GL thread. They must not resurrect textures or cause GL errors.
- A test-only GL20 forwarding proxy delegates to the real driver and tracks
  texture, vertex/index buffer, shader and program creation/deletion. Scene
  cleanup must return to the shared-renderer baseline; final renderer cleanup
  must return the ledger to zero. Deleted scene texture names are also checked
  with glIsTexture. GL names may be reused, so ownership is tracked by live name
  and object category, not historic counts alone.

Failures have phase/cycle timeouts and stop movie workers during cleanup.
There are no production diagnostic flags, GL wrappers or waits added by this
test. Test-only reflection avoids expanding production APIs merely for testing.

## Regression and release checks

```sh
./gradlew regressionVideoFrameCopyTest regressionSkinResourceLifecycleTest
./gradlew clean build lwjgl3BgaSkinIntegrationTest
```

VideoFrameCopyTest is included in the ordinary regression suite and needs no
OpenGL window. Synthetic RGB/RGBA frames exercise odd width, extra row padding,
right-edge pixels and repeated ByteBuffer position/limit resetting. The skin
resource regression also checks that BGAProcessor's black placeholder texture
is deleted exactly once. Real GL testing exposed that previously missing
disposal; normal BGA rendering, timing, file formats and settings remain unchanged.

Final renderer cleanup also exposed a bilinear shader compile failure on the
legacy GL context: textureSize() is unavailable in GLSL 1.20. The shader now
receives the same texture dimensions through u_textureSize; its filtering math
is unchanged. The renderer flushes before updating this per-texture uniform.
The native test checks compilation and actual bilinear output pixels, as well
as final shader/program deletion.

The build checks the distribution's application classes/documentation and
exclusion of test/generated data. Existing FreeType, skin loader, video queue,
input, HiDPI and audio regression tests remain enabled.

## What this does not prove

These are repeated **synthetic skin/BGA lifetimes**, not a complete automated
MusicSelect -> Decide -> BMSPlayer -> Result workflow. They verify the actual
resource owners and rendering primitives without unrelated game/IR/database
state. Full user-skin/MainController transitions still need long-session testing.

The GL ledger measures object lifetime/deletion requests, not physical VRAM,
Metal driver caches, process RSS, arbitrary FFmpeg native allocations or Java
heap retention. A driver may defer freeing deleted GPU objects. JVM GC/RSS is
not used as a deterministic pass/fail criterion. Run MemoryDiagnostics/JFR and
OS GPU/process monitoring for long real-game sessions.

Coverage is limited to generated raw/MPEG4 AVI and the existing software decode
path. Other containers/codecs, variable frame rates, audio-bearing videos,
corrupt/very large files, full-screen changes and mixed-DPI monitors require
additional platform/media tests. Existing lwjgl3HiDpiSmokeTest remains the
separate real resize/clip/input-coordinate test. Actual Windows/Linux/GPU-driver
behavior must be checked on those machines; a macOS pass is not a cross-platform
performance or leak guarantee.

### Legacy native conversion and RAW ownership findings

During test development, a 66x48 MPEG4/YUV420P fixture showed right-edge corruption
in an independent CPU COLOR decode, before any GL upload. A RAW Y-plane decode
of the same fixture retained the expected edge values. The isolated probe also
terminated in native malloc code on this macOS x86_64/Rosetta Java 17 setup with
JavaCV 1.3.3 / FFmpeg 3.2.1. This implicates the old color-conversion/native path,
but does not establish the precise native root cause or every affected platform.

The isolated investigation subsequently separated narrow packed-output corruption
from a RAW-processed borrowed-buffer release crash. Production now bypasses both
legacy image-processing paths and converts a borrowed decoded AVFrame into an
aligned, worker-owned BGR buffer. The compressed 80-pixel fixture is retained and
a 66-pixel compressed fixture is added. No native library/CPU flags or image size
are changed. See `docs/ffmpeg-decoder-alignment.md` for evidence, reproduction,
ownership and compatibility details. Passing fixtures do not establish safety
for every codec/platform or arbitrary malformed native input.

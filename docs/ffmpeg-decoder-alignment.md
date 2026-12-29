# FFmpeg decoder alignment and playback compatibility

## Current stack

Gradle uses JavaCPP/JavaCV **1.5.14** and FFmpeg **8.1.2-1.5.14**. Bindings now
live under `org.bytedeco.ffmpeg` / `org.bytedeco.ffmpeg.global`, not the old
`org.bytedeco.javacpp.avutil` classes. Matching JavaCPP JNI and FFmpeg natives
are selected explicitly for Linux/Windows x86_64 and macOS x86_64/arm64.
No camera/OpenCV/GPU dependency graph or GPL FFmpeg extension is imported.
Ant and its existing local JARs are unchanged.

The worker still uses RAW decoded AVFrames, a reusable 32-byte-aligned
destination and SWS_BILINEAR conversion. The destination is BGRA: its colors are
identical to the former BGR24, but GL drivers do not have to widen the rows to
32 bits during the upload on the render thread. Alpha from sources that have it
is ignored in `glsl/ffmpeg.frag`, so movies stay opaque. The first frame is
uploaded from a Pixmap. After that `MovieUploadBuffers` lets the worker write into
two mapped pixel buffer objects, and the render thread only issues the upload.
Without OpenGL 2.1 / `GL_ARB_pixel_buffer_object`, or if mapping fails, all frames
keep using the Pixmap (`-Dbeatoraja.movieUploadBuffers=false` forces this). Frame dimensions, Pixmap row copying,
timing, resource-backed InputStream decoding, seek/loop commands and GL upload
ownership are preserved. JavaCV 1.5.14 only exposes `Frame.opaque`'s AVFrame after
image processing, so `grabDecodedFrame` now calls `grabImage()` with RAW mode.
Its release path explicitly avoids freeing borrowed RAW plane pointers; the
old 1.3.3 workaround that disabled processing cannot simply be retained.

The isolated matrix checks five widths through file and stream inputs, then
FFV1/Matroska and WMV2/AVI with PCM audio tracks. Safe-conversion children also
verify the actual FFmpeg version, rewind to frame zero, forward video seek and
three repeated EOF/rewind cycles before closing. Each native probe remains in
its own process. Real GL tests still check visible colors/edges, loop/restart,
multiple destinations, queued uploads and native/GL resource cleanup.

The findings below describe the **old** binary stack, not an assertion that the
same native bugs exist in FFmpeg 8.1.2. Current acceptance on each OS/CPU remains
necessary; bundled native files alone do not prove real playback on that OS.

On macOS x86_64 / Java 17, the upgraded stack passed the converter matrix, all
24 isolated decoder cases (including audio tracks), and eight real-GL BGA/skin
lifetimes. Windows, Linux and macOS arm64 playback have not been run here.

## Movie command notification and failure logs

PLAY, LOOP, STOP and HALT are signaled through the bounded command deque, never
through `Thread.interrupt()`. Interrupting the worker during JavaCPP native/cache
initialization can raise `FileLockInterruptionException` and poison class
initialization for the rest of that JVM. A first-use Fat JAR test reproduced this
on macOS; that does not establish the exact Windows failure without its exception.

EOF/stopped workers block on `takeFirst()`. A worker waiting for a future video
timestamp uses a timed `pollFirst()` on the same queue instead of `Thread.sleep()`.
Commands therefore wake both waits promptly without interrupting file or native
work. The existing four-command FIFO behavior is retained. HALT sets its terminal
flag, clears the backlog and enqueues a wakeup marker under the producer lock, so
it cannot be lost to a full queue. Finished workers reject further commands.

Disposal remains nonblocking for the render thread: the worker releases Pixmap,
grabber, converter and compressed bytes after the current resource/native call
returns. This is cooperative shutdown, not forced cancellation of stuck native
code. GL textures retain their existing render-thread ownership.

Failures use JUL WARNING records with the source path, phase, last command,
frame count and exception. The message also includes the complete stack trace,
including causes and suppressed failures, because Java 17 XMLFormatter only
serializes the outer exception in its structured exception element. Decode,
initialization, seek fallback, cleanup and asynchronous texture-upload errors
therefore reach the XML log as well as stderr. Upload failures request worker
HALT and preserve the existing render-thread exception propagation.

The existing `動画リソースの開放` record now includes `reason`, `phase`,
`lastCommand`, `frameCount`, `uploads`, `restarts`, `waitMillis`, `haltRequested`
and `cleanupFailed`. Reasons distinguish `disposed`, `halt`, `failure`,
`interrupted` and `upload-failure`; EOF and STOP are waits rather than termination.

```sh
./gradlew regressionFFmpegProcessorLifecycleTest ffmpegColdStartTest -PincludeTrustedIr=true
./gradlew ffmpegFatJarColdStartTest -PincludeTrustedIr=true
```

Cold-start tests generate their fixture in the parent, then start separate child
JVMs with empty JavaCPP caches. Each child sends PLAY immediately without warming
FFmpeg in that JVM. They check actual native decode/Pixmap/Texture creation with
mock GL, timed/EOF wakeups, STOP/restart/forward seek/loop, upload failure XML,
queued uploads after disposal and complete worker resource release. The Fat JAR
variant uses only test output plus the Fat JAR, not the Gradle runtime JARs.
These tests complement, rather than replace, real-GL pixel tests and Windows
playback acceptance. Keep `-PincludeTrustedIr=true` on subsequent Fat JAR/ZIP
verification builds when bundled IR is required; an option-free build overwrites
the same artifact names without bundled IR.

## Findings: two different failures

The historical tests used JavaCV 1.3.3 / FFmpeg 3.2.1 natives. Each decoder/converter
probe runs in its own JVM without GL, Pixmap, Texture or audio initialization.
Generated MPEG4/YUV420P fixtures use direct planar YUV input, so fixture generation
does not depend on the BGR-to-YUV color conversion under investigation.

On the tested macOS x86_64/Rosetta Java 17 environment:

| Width | RAW AVFrame planes, no processing | Legacy COLOR | Tight-stride guarded conversion | Aligned guarded/converter |
| --- | --- | --- | --- | --- |
| 64 / 80 | correct | correct | correct | correct |
| 66 / 68 / 70 | correct | corrupt right edge | corrupt/unwritten right edge | correct |

File and ByteArrayInputStream inputs behave alike. For width 66, legacy COLOR
has BGR stride 198 and corrupt pixels from x=64; an otherwise equivalent guarded
conversion with stride 224 produces correct pixels. The guard experiment fills
the output with a sentinel before conversion and checks a 4096-byte tail guard.
The narrow tight-stride conversion leaves visible right-edge bytes incorrect;
the observed tail guard is unchanged. This supports a packed-output stride issue
in the old conversion path, **not** a demonstrated write beyond the allocation.
No GL upload or Java row-copy operation is involved in this reproduction.

Inspection of the actual resolved JavaCV bytecode confirms that COLOR allocates
with `av_image_get_buffer_size(..., 1)` and fills arrays with alignment 1, then
uses `sws_scale` with SWS_BILINEAR. The exact architecture-specific swscale
assembly branch has not been identified; the controlled stride comparison is
the evidence for the workaround, not a claim about every FFmpeg build.

The native crash is separate: `ImageMode.RAW` **with** `grabImage()`/image
processing stores the decoder's borrowed data-plane pointer in `image_ptr`.
JavaCV 1.3.3's release path then calls `av_free` on that pointer as if it owned
it, before releasing the decoder's frames/context. The isolated RAW-processed
probes abort during close, including at widths 64 and 80. Available hs_err logs
point into `free_small.cold.1` / `av_buffer_pool_uninit` /
`avcodec_free_context` from `FFmpegFrameGrabber.releaseUnsafe`. An allocator trap
may appear as SIGILL; it is not evidence that CPU SIMD instructions need disabling.

The previously reported RAW diagnostic crash is therefore reproducible as an
ownership/release problem, not a width-66-only decoding failure. Legacy COLOR
right-edge corruption is reproduced here, but a native crash in the old COLOR
path itself was **not** reproduced. Do not conflate these two results or infer
that all historical production crashes have the same cause.

## Historical production workaround

`FFmpegProcessor` keeps FFmpegFrameGrabber and its existing InputStream/resource,
stream selection, timestamp, seek/restart, loop and frame-skipping behavior.
It selects RAW to avoid the old packed COLOR allocation and calls the public
`grabFrame(false, true, false, false)` image-only decode without image processing.
This exposes the borrowed AVFrame through `Frame.opaque` without populating
JavaCV's unsafe RAW `image_ptr` ownership path.

Worker-owned `BgrFrameConverter` allocates its destination through
`av_frame_alloc` / `av_frame_get_buffer(..., 32)` and reuses it across stable
dimensions. It converts using the same BGR24 and SWS_BILINEAR policy as before,
with actual decoded dimensions/format/plane line sizes. Pixmap row-copy and the
existing BGR shader path remain unchanged. Buffer padding is not visible image
padding: texture dimensions/aspect are not rounded or scaled.

Conversion occurs only for the frame chosen for display after catch-up, rather
than converting every discarded frame. Timestamp/frame-count selection is not
changed. Dimension changes recreate the destination; format changes update the
cached conversion context. Native conversion storage is never shared with GL
callbacks and is explicitly freed by the worker on normal exit, HALT and error.
Borrowed input planes are never freed by this converter. There is no private
JavaCV reflection, native version change, CPU flag override or decoder scaling
in the production workaround.

## Verification commands

Safe CPU regression matrix (matching FFmpeg natives required, no display):

```
./gradlew ffmpegFrameConverterTest ffmpegDecoderIsolationTest
```

The converter checks small/odd sizes, RGB24/BGR24/BGRA/GRAY8, planar/full-range
YUV and NV12, negative source stride, stable-buffer reuse, layout/format changes,
metadata, invalid input and idempotent shutdown. The isolated safe matrix checks
64/66/68/70/80-pixel compressed fixtures through file and stream inputs. These
native tasks are explicit rather than making ordinary builds require an FFmpeg
native for unsupported architectures.

**Unsafe historical-path investigation**, intentionally able to crash child JVMs:

```
./gradlew ffmpegDecoderIsolationTest -PdecoderUnsafeProbes=true -PdecoderWidth=66
```

Omit decoderWidth for the five-width matrix. It accepts even widths 2..4096;
0 selects the matrix. Do not use unsafe probes as a regular playback mode.
Core dumps are disabled in children. Reports go to `build-gradle/decoder-isolation`:
results.csv, child stdout/stderr logs and available hs_err logs. Unsafe legacy
failures are observations, not requirements on every OS. RAW-unprocessed,
aligned and safe conversion failures always fail the parent task; each child has
a timeout. `clean` removes these reports, so preserve investigation evidence
before running a clean build.

GL/playback compatibility:

```
./gradlew lwjgl3BgaSkinIntegrationTest lwjgl3StateEnduranceTest
./gradlew clean build
```

The BGA test now includes raw 66x48, MPEG4/YUV420P 80x48 **and 66x48**, preserving
the previous wide fixture as well. It checks first frames, restart/forward seek,
loop, multiple-region texture sharing, right-edge pixels, unchanged texture
dimensions, queued-upload disposal, worker/converter/native-input-stream cleanup
and GL ownership. Existing synthetic padded RGB/RGBA row-copy tests remain.

These controlled fixtures do not cover every codec, corrupt file, color matrix,
variable-resolution stream or driver. Windows/Linux and other CPU/native builds
still need the same matrix plus representative real BGA playback. This workaround
is not a security sandbox for native decoding. The current stack has been upgraded
as described above; the historical comparison is retained to explain the aligned
conversion and ownership constraints.

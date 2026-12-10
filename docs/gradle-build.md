# Gradle Build

Window/HiDPI diagnostics and native resize/fullscreen pixel checks:
[verification guide](window-hidpi-diagnostics.md).

This build keeps `src/`, `test/`, the unrelated local custom/native JARs in `lib/`,
and the unrelated native libraries. Gradle now uses libGDX **1.14.2** (core,
FreeType, LWJGL3 backend and matching natives) with LWJGL **3.4.3**, explicitly
overriding the backend's original 3.3.3 dependency. All six Java modules and their
four desktop native variants stay aligned; libGDX itself remains 1.14.2.
gdx-controllers core/desktop are **2.2.4**, connected directly to JInput rather
than SDL's standardized gamepad mapping. Ant's old LWJGL2 definition is untouched.
Other standard dependencies come from Maven Central. Commons Compress is **1.28.0**
and Commons DbUtils is **1.8.1**. SQLite JDBC is **3.54.1.0**, SLF4J API is
**2.0.20**, and Junrar is **8.1.2**. Junrar's runtime SLF4J 2.0.17 request resolves
to the explicitly selected 2.0.20. No SLF4J provider is added, preserving the
previous NOP behavior for library logging; the application's JUL logging is unchanged.
Compress's required transitive dependencies are Commons IO **2.20.0**, Commons Codec
**1.19.0** and Commons Lang3 **3.18.0**, resolved from its POM. Optional compression
libraries (XZ, Brotli, Zstandard) are not added. DbUtils has no production dependencies.
JavaCPP/JavaCV are **1.5.14** and FFmpeg is **8.1.2-1.5.14** under `org.bytedeco`.
Only their explicit desktop native dependencies are selected; no OpenCV, camera,
GPU/GPL FFmpeg extension or Android runtime is imported.
Gradle writes to `build-gradle/`; Ant still owns `build/` and `release/`.

The legacy `build.xml` dependency definitions and existing local JARs are retained.
Ant is **not synchronized with this libGDX upgrade**: its old classpath cannot
compile the updated libGDX API calls. Use Gradle for this source revision. Updating
Ant's dependency definitions, if needed, is a separate task.

## Requirements

- A 64-bit **JDK 17 with JavaFX**, such as Liberica Full JDK 17, matching the
  current Ant development environment. A standard OpenJDK without JavaFX is not
  sufficient for this initial migration.
- The existing JARs in `lib/` and runtime assets listed in
  `gradle/distribution-files.txt`.
- Internet access for the first Gradle Wrapper download (Gradle 9.3.0) and initial
  Maven Central dependency resolution. Later builds can use `--offline` once cached.

Set `JAVA_HOME` to the JavaFX-enabled JDK 17. If Gradle selects another installed
JDK, add `-Dorg.gradle.java.installations.paths="<JDK home>"` and disable automatic
detection with `-Dorg.gradle.java.installations.auto-detect=false`.
JDK paths belong in personal settings or the command line, not in Git.

```sh
export JAVA_HOME=/path/to/jdk-17-with-javafx
./gradlew --version
./gradlew clean build
./gradlew check
./gradlew run
./gradlew run --args="-s"
./gradlew distZip
```

On Windows use `gradlew.bat`. `run` uses the project root as its working directory
and therefore uses your normal configuration/player files. For an isolated run,
set `-PrunWorkingDir=/absolute/path/to/a/runtime-directory` containing the required
assets. The usual JVM defaults are `-Xms1g -Xmx4g` and
`-Djava.library.path=./natives`.

The entry point is `bms.player.beatoraja.DesktopLauncher`, not the JavaFX
Application subclass. Do not add `-XstartOnFirstThread` to the JavaFX Launcher JVM.
The Launcher saves configuration and starts a separate game JVM, then exits.
Direct `-s`/chart invocations also bootstrap a game JVM and propagate its exit code.
Only the macOS game child receives `-XstartOnFirstThread`; JavaFX is never launched
there. The Java executable, classpath, working directory, heap settings, system
properties and `-XX:` settings are inherited. Debugger ports/agents are not copied.
Game logs remain `beatoraja_log.xml`; Launcher logs use `beatoraja_launcher_log.xml`.
On macOS the Launcher caches display modes from a short-lived GLFW probe process,
avoiding both GLFW-on-FX-thread and JavaFX/AWT native-class conflicts. Other OSes
use AWT display queries. The game resolves fullscreen modes through GLFW on its main thread.
For direct game debugging in an IDE, use DesktopLauncher, program arguments
`--game -s`, and `-Dbeatoraja.gameProcess=true`; add `-XstartOnFirstThread` on macOS.

## Tests

`test` and `check` execute the existing main-method regression programs as
separate Java 17 processes. No JUnit migration is required. A non-zero exit fails
the build; these programs are not merely compiled. Run one with, for example:

```sh
./gradlew regressionSkinLuaIoSymlinkTest
./gradlew distributionSmokeTest
```

The explicit `regressionClasses` list in `build.gradle.kts` must be extended when
adding tests. `distributionSmokeTest` checks the installed thin-JAR distribution,
its resources and launchers, then launches a separate Java process using only the
test probe plus the **installed** application/dependency JARs. It initializes Lua,
Jackson and an in-memory SQLite database without opening a GUI or using IR
credentials. Real graphics/audio devices still require manual smoke testing.
`CommonsCompatibilityTest` checks GZIP/TAR streaming with long Japanese paths,
SQLite parameter binding, batch writes, null/bean/map handling and application
SongReview schema migration/read/write and score persistence (including 64-bit
timestamps, seeds and avgjudge). `ZipSongArchiveTest` checks UTF-8 and
CP932 ZIP listing, stored/deflated entries, sizes, byte/stream reads, extraction,
missing entries, path containment and archive closure. Both also run against
the installed runtime. Distribution checks pin all five Commons artifacts to
their Central SHA-256 hashes and reject old or duplicate Commons JARs.
`LibGdxCompatibilityTest` loads the real libGDX/FreeType natives with a mock GL20
context, generates Japanese and supplementary fallback glyphs, and checks cached
glyph colors/alpha without relayout. It also runs inside the installed-runtime
probe. Distribution checks enforce libGDX 1.14.2/LWJGL3 3.4.3, reject old/duplicate
graphics JARs, and verify the new controller/Jamepad artifacts against their
Central SHA-256 hashes. `JInputControllerCompatibilityTest` exercises mocked JInput
devices through the real adapter and BMS controller processor, including POV
diagonals, small axis movements, both scratch algorithms, saved IDs and cleanup.
The normal regression run compares the actual previous LWJGL2 wrapper with the direct adapter for
component order, first-POV mapping, driver dead zones and axis maximum normalization.
LWJGL2 2.9.3 is a **test-only** oracle dependency, without its native/transitive
dependencies; it is not in application runtime, launch scripts or distribution ZIPs.
The installed-runtime probe uses `--packaged` to exercise JInput without this oracle.
JInput 2.0.10, its natives-all JAR and Jamepad 2.30.0.0 are pinned to their Central
SHA-256 hashes. JUtils is embedded in JInput; its old separate JAR and the old
platform native JARs must not be shipped. This is not a real
window/GPU/controller test.
`Lwjgl3MigrationTest` checks process arguments, fullscreen selection, audio/HiDPI
configuration and accumulated mouse motion without opening a window. The opt-in
`./gradlew lwjgl3WindowSmokeTest` opens an isolated window, checks real GL texture
pixels, resizing, polling-thread input access and shutdown without user data.
`./gradlew lwjgl3LauncherSmokeTest` starts a JavaFX test parent and a real GLFW
child simultaneously to validate the macOS process/thread arrangement without
reading player settings or IR credentials.
Input latency/coalescing diagnostics are opt-in via
`./gradlew run --args="-s" -PinputDiagnostics=true`; see
`docs/input-diagnostics.md` for findings, counters, limitations and comparison steps.
`regressionInputDiagnosticsTest` uses deterministic timestamps;
`lwjgl3InputDiagnosticsSmokeTest` opens an isolated window to test callback forwarding,
reinstallation and cleanup. Neither measures physical device latency.
Keyboard gameplay edges now use bounded queues without changing poll-time timestamps.
Old replays retain the legacy path; new replays identify queued logical keys.
See `docs/keyboard-events.md` and the opt-in `lwjgl3KeyboardQueueSmokeTest`.
Controller button/POV buffering and mixed-device replay compatibility are described in
`docs/controller-events.md`; verify them with `regressionControllerEventQueueTest`.
Mouse-scratch motion/cancellation/HiDPI observations share the input diagnostic switch;
see `docs/mouse-scratch-diagnostics.md` and `lwjgl3MouseScratchDiagnosticsSmokeTest`.
Sampled mouse motion now uses a FIFO and shared judgment stream; see `docs/mouse-scratch-events.md`
and `lwjgl3MouseScratchQueueSmokeTest`. Cursor callbacks are not queued as gameplay motion.
`RarSongArchiveTest` also runs against the installed runtime. It covers generated
stored RAR4/RAR5, embedded upstream compressed/non-solid RAR4 and nine-file
solid RAR4/RAR5 fixtures. It verifies listing, entry sizes, byte/stream reads, virtual
paths, reverse-order access, extraction, missing entries and corrupt data/header
failures. RAR5 is now supported by Junrar 8; the removed UnsupportedRarV5Exception
is no longer referenced. The adapter caps RAR5 dictionaries at **256 MiB** and
rejects redirection/link entries, password protection, split entries and broken
headers. Synthetic RAR5 fixtures check the dictionary/link/split guards and an
upstream password fixture verifies rejection. Real multi-volume archives and
password-based extraction are not tested. No external RAR utility or network
is needed; fixture provenance and license are under the archive test's `fixtures/`.
`DatabaseRuntimeCompatibilityTest` exercises the actual SQLite native version,
WAL, attached-DB joins, transactions/rollback, 64-bit integers, NULL/BLOB data and
database reopening. It checks both legacy and fluent SLF4J APIs and absence of
unexpected providers. It also runs against the installed runtime.

## Distribution

`installDist` creates `build-gradle/install/beatoraja/`; `distZip` creates
`build-gradle/distributions/beatoraja-0.9.0.zip`. Override the archive
version with `-PreleaseVersion=<version>`. The default archive version and the
application display version in `MainController` are both **0.9.0** for this release.
An archive override does not change the application display version.

The ZIP contains `bin/beatoraja`, `bin/beatoraja.bat`, a thin application JAR and
unchanged dependency JARs in `lib/`, plus the explicitly listed runtime assets.
Ordinary `distZip`, `distTar` and `installDist` do not compile or require `test/`.
Audio measurement fixtures are excluded by default. To include generated WAV/BMS
files under `audio-test/`, use `./gradlew distZip -PincludeAudioTestAssets=true`
(or the same option with `installDist` / `distTar`). This opt-in variant compiles
test sources to run the fixture generator, but never ships test classes.
`build`, `check` and explicit verification tasks still require `test/` and run
their existing checks. `verifyDistributionTaskGraph` checks the distribution
dependency graphs for both property values; `distributionSmokeTest` verifies
fixture absence or required files/hashes according to the selected option.
An empty `table/` directory is generated for the launcher's initial save; existing
local table definitions and caches are not copied.
Launchers change to the install root before starting Java, preserving relative
skin/config/native paths and the IR child-process working directory. Java 17
with JavaFX must also be installed on the user's machine; no JRE is bundled.
This is not a replacement for the Ant-generated Launch4j EXE, and the thin JAR
alone is not a standalone `java -jar` distribution. Use the supplied scripts.

Only files in `gradle/distribution-files.txt` are added as runtime assets. This
avoids shipping local DBs, player credentials, private skins or extra test BGAs.
Add intended release assets explicitly when necessary. User `config*.json` and
player folders are never copied. `clean` does not touch Ant output or user data.

## Optional Fat JAR

```sh
./gradlew fatJar
```

This creates `build-gradle/libs/beatoraja-0.9.0-all.jar`, with
DesktopLauncher as its executable entry point. It merges only the resolved
production runtime dependencies, including their existing native resources.
It does not require `test/`, bundle JavaFX/JRE, include IR plugins, or change the
existing thin JAR, `distZip`, `distTar` and `installDist`. No packaging plugin or
dependency-version update is introduced; first-time dependency resolution still
uses the existing Gradle repositories.
The Fat JAR is not automatically added to the ordinary distribution ZIP.

Use the usual distribution assets and a matching Java 17 with JavaFX. With the
Fat JAR placed in the distribution's `lib/` directory, run from the distribution
root (not `lib/`):

```sh
java -Xms1g -Xmx4g -Djava.library.path=./natives -jar lib/beatoraja-0.9.0-all.jar
```

No other dependency JAR needs to be on the classpath for this command. Skins,
fonts, sounds and the external PortAudio/optional IME natives are still needed
when used. FFmpeg now includes macOS arm64 natives, but this does not establish
Apple Silicon support for the remaining JInput/PortAudio stack. macOS still starts JavaFX
without `-XstartOnFirstThread` and starts the GLFW child with that option.

Keep IR JARs in `ir/` or the existing explicit IR classpath, never in the Fat
JAR inputs. Dependency archives containing the IR package, including versioned
entries, are rejected. Dependency Manifest Class-Path entries are not followed
or inherited; they cannot pull plugins or undeclared libraries into the bundle.
Metadata and IR calls still execute in separate worker JVMs. This is process
isolation, not OS-level filesystem/network sandboxing.

The merger preserves application-first and then Gradle runtime-classpath order
for duplicate classes/resources (notably the repacked Jackson classes). It
flattens each dependency's effective Java 17 Multi-Release view rather than
activating previously inactive versioned classes. Dependency versions remain
unchanged. Service providers are merged/deduplicated in order. Stale signatures,
JAR indexes and module descriptors are removed. Conflicting native resources
fail the build. Original dependency manifests/licenses/notices are retained under
`META-INF/beatoraja/dependencies/`; the application license is also embedded.

```sh
./gradlew regressionFatJarContentTest verifyDistributionTaskGraph
./gradlew fatJarSmokeTest
./gradlew fatJarGameIntegrationTest
```

The smoke test checks actual merged dependency/native bytes and service files,
then runs `java -jar ... --runtime-smoke` with only the Fat JAR and verifies the
legacy IR marker plugin in separate workers. The desktop integration test
extracts the ordinary ZIP, replaces its libraries with only the Fat JAR, and
uses `java -jar` for the real JavaFX START -> GLFW game -> RESULT -> SELECT ->
exit sequence. It uses the same explicitly enabled test agent, generated data,
null audio and shutdown observations as `packagedGameIntegrationTest`. Neither
test changes the ordinary launch path or ZIP. These explicit tasks require test
sources; the desktop task requires a working display. Diagnostics are written
under `build-gradle/fat-jar-smoke/` and `build-gradle/fat-jar-game/`.

Native probes do not test physical controllers, PortAudio devices or audible
latency. Real Japanese IME conversion, other OS/CPU combinations and normal
Launcher exit timing without the observer wait still need manual acceptance.

## Dependencies

The following dependencies use exact Maven Central versions. Compress and Junrar
resolve their required transitive dependencies; the Bytedeco platform dependencies
remain disabled to preserve the selected native set:

| Coordinate | Scope |
| --- | --- |
| `org.apache.commons:commons-compress:1.28.0` | implementation |
| `commons-dbutils:commons-dbutils:1.8.1` | implementation |
| `commons-io:commons-io:2.20.0` | transitive |
| `commons-codec:commons-codec:1.19.0` | transitive |
| `org.apache.commons:commons-lang3:3.18.0` | transitive |
| `org.xerial:sqlite-jdbc:3.54.1.0` | implementation |
| `org.slf4j:slf4j-api:2.0.20` | runtimeOnly / Junrar transitive |
| `com.github.junrar:junrar:8.1.2` | implementation |
| `org.bytedeco:javacpp:1.5.14` | implementation |
| `org.bytedeco:javacv:1.5.14` | implementation |
| `org.bytedeco:javacv-platform:1.5.14` | runtimeOnly |
| `org.bytedeco:ffmpeg:8.1.2-1.5.14` | implementation |
| `org.bytedeco:ffmpeg-platform:8.1.2-1.5.14` | runtimeOnly |
| `org.bytedeco:javacpp:1.5.14:<classifier>` (four below) | runtimeOnly |
| `org.bytedeco:ffmpeg:8.1.2-1.5.14:<classifier>` (four below) | runtimeOnly |

JavaCPP and FFmpeg native classifiers are `linux-x86_64`, `macosx-x86_64`,
`macosx-arm64` and `windows-x86_64`, matching the selected LWJGL3 desktop targets.
The latest FFmpeg no longer publishes the old Linux/Windows 32-bit x86 artifacts;
they are not part of the existing LWJGL3 runtime targets. Platform JARs are retained,
but transitive dependencies remain disabled: no OpenCV, FlyCapture, GPU/GPL build,
Android or additional native platforms are added. JavaCPP JNI natives are now
explicit dependencies rather than relying on the old FFmpeg JAR layout.
`ffmpegFrameConverterTest` and `ffmpegDecoderIsolationTest` verify native pixels,
RAW AVFrame ownership, file/InputStream reads, seek/rewind, repeated EOF and
MPEG4/FFV1/WMV2 including PCM audio tracks. `lwjgl3BgaSkinIntegrationTest` verifies
actual GL playback, loop, multiple destinations, narrow-frame edges and cleanup.
See `ffmpeg-decoder-alignment.md`; other OS/CPU builds and real BGA collections
still require acceptance testing.
SQLite's optional SLF4J dependency and provided GraalVM native-image tooling are
not imported. SLF4J API 2.0.20 is the only resolved SLF4J artifact; no provider,
SLF4J-to-JUL bridge or JUL-to-SLF4J bridge is added.

Their local JARs remain in `lib/` for Ant, but Gradle does not add those copies to
its classpaths or ZIP. Distribution verification checks the installed and zipped
JARs against the selected Central SHA-256 hashes and checks runtime classes for duplicates.
Run `./gradlew dependencies --configuration runtimeClasspath` to inspect resolution.

The build explicitly names the existing bundled JARs rather than loading every
JAR someone happens to place in `lib/`. It selects
`lib/luaj-jse.jar` by default. The old `luaj-jse-3.0.2-custom.jar` filename is
not selected automatically. Use `-PluajJar=<path>` to explicitly select another
VM JAR for comparison; only that JAR is added to the runtime classpath.
The graphics upgrade separately resolves `gdx`, `gdx-freetype`, and
`gdx-backend-lwjgl3` at 1.14.2. The backend's broad transitive native set is
disabled; its required Java dependencies and the intended native classifiers
are explicitly declared to avoid adding unrequested 32-bit/Linux ARM binaries.
`gdx-platform` and `gdx-freetype-platform` explicitly use the 1.14.2
`natives-desktop` classifier. The backend's original LWJGL 3.3.3 is overridden
with 3.4.3 for core, GLFW, jemalloc,
OpenAL, OpenGL and STB modules, plus JLayer 1.0.2-gdx and JOrbis 0.0.17. Each LWJGL module explicitly
includes `natives-windows`, `natives-linux`, `natives-macos` and `natives-macos-arm64`.
JInput 2.0.10 and its natives-all classifier are explicitly declared; JUtils/plugin
classes are embedded in the main JInput JAR. Jamepad is explicitly selected at 2.30.0.0.
The gdx JNI loader is resolved at 2.5.2. Do not re-add the old gdx/backend/FreeType
Java or native bundles to Gradle: they contain overlapping classes/resources.

LWJGL3 now includes Apple Silicon graphics natives, but this is not full native
Apple Silicon support for the application: JInput/Jamepad now include macOS arm64
natives, but physical-device support and the existing PortAudio/other custom native
libraries still require validation.
Use a matching x86_64 JDK under Rosetta where those libraries require it.
No ANGLE/Metal renderer or OpenGL3 core-profile migration is performed.

### JLayer 1.0.2-gdx compatibility

Gradle selects `com.badlogicgames.jlayer:jlayer:1.0.2-gdx` without transitive
dependencies. Ant and its existing local JARs remain unchanged. The published
1.0.1-gdx and 1.0.2-gdx source JARs have identical Java sources (only the source
JAR manifest differs), but compiled artifacts differ; PCM behavior is tested
instead of assuming binary identity. Upstream: https://github.com/libgdx/jlayer-gdx.

`regressionMp3CompatibilityTest` verifies old-version golden PCM samples for
mono/stereo, MPEG1/2, CBR/VBR and tagged/untagged MP3, including the MP3-in-WAV
and public PCM loader paths. `regressionPreviewMusicProcessorTest` also decodes
real MP3 previews selected via extension fallback in local folders, ZIP and RAR4,
without materializing archived resources. The installed-runtime probe runs both
tests and verifies the unique JLayer class origin and pinned JAR hash.

`mp3FatJarSmokeTest` decodes with only the Fat JAR plus test classes/resources;
it is also a prerequisite of `fatJarSmokeTest`. The checked-in synthetic MP3
fixtures live under `test/resources/audio/mp3` and never enter ordinary artifacts.
Neither distZip nor fatJar depends on test compilation/resource processing.

`./gradlew mp3OpenALSmokeTest` is an opt-in actual OpenAL test: MP3 Sound upload,
muted key-sound/loop playback, Music streaming PCM hashes, reset, loop, seek and
disposal. It requires an available OpenAL context; all playback uses volume zero.
Run it on each target OS/audio device. Passing this test does not certify
acoustic quality, physical latency, or every third-party MP3 file.

### LWJGL 3.4.3 compatibility

Java 17 continues to use LWJGL's JNI/libffi backend, not the JDK 25+ FFM backend.
The Windows IME six-argument SUBCLASSPROC now uses the Callback Descriptor API,
retaining UINT message and pointer-sized parameters/results. Its host-ABI test
checks 64 native round-trips, closure lookup/free and signed/pointer-width results;
this is not a Windows IME server test. `LwjglRuntimeCompatibilityTest` runs during
ordinary regressions and the installed-runtime probe: version/JNI memory,
jemalloc, STB PNG decoding, OpenAL library loading without a device and callback ABI.

Stock Linux x86_64 natives now require **glibc 2.28 or newer**, up from 2.17.
Other OS/CPU compatibility must be validated on those systems; a bundled native
is not evidence of successful playback or physical input. OpenAL/AudioDevice
settings, PortAudio, controller backends, input FIFOs/timestamps and replay formats
are unchanged. Use the existing desktop tasks to verify real GL/window/input/audio:

```sh
./gradlew regressionLwjglRuntimeCompatibilityTest
./gradlew lwjgl3WindowSmokeTest lwjgl3HiDpiSmokeTest lwjgl3StageFramebufferTest
./gradlew lwjgl3KeyboardQueueSmokeTest lwjgl3MouseScratchQueueSmokeTest lwjgl3WindowInputLifecycleTest
./gradlew lwjgl3AudioDiagnosticsSmokeTest lwjgl3BgaSkinIntegrationTest
./gradlew build fatJarSmokeTest packagedZipSmokeTest
```

The opt-in X11 IME GLFW source pin/hash is upgraded with LWJGL; its inspector
checks the pin against the stock Linux native JAR metadata. Linux native build,
real Japanese conversion, physical devices, acoustic latency and mixed-monitor
scaling still require target-system acceptance testing.

On macOS x86_64 / Java 17, the upgrade was checked with real GL/BGA/font/clip
pixels, input FIFO/focus tests, Scene2D/FBO/editor hitboxes, JavaFX parent/GLFW
child startup, actual Retina fullscreen/windowed restoration, and silent OpenAL
Sound/AudioDevice writes at 44100/48000 Hz. The pinned GLFW source archive's hash,
eight X11 hooks and repeated-patch rejection were checked on macOS, not compiled
as a Linux shared library. Windows/Linux/macOS arm64 still need native acceptance.

Skin/input coordinates remain logical (`HdpiMode.Logical`); framebuffer pixel
dimensions remain separate. GL11 blend constants are replaced by GL20 constants.
PCM uses the LWJGL3 OggInputStream. PortAudio disables backend audio; AudioDevice
keeps its prior buffer-size calculation and backend buffer count of nine.
`PollingLwjgl3Input` publishes keyboard/mouse state to the polling thread; GLFW
mouse warping happens only on the game main thread. Mouse-scratch deltas are
accumulated and consumed once, rather than repeated at the polling frequency.
Keyboard/mouse event acquisition still follows GLFW's event loop; polling the
snapshot faster does not create a higher hardware sampling rate. JInput polling
remains independent of rendering. Real IME, audio latency, controllers, fullscreen,
HiDPI and repeated play/result/select transitions need target-machine validation.
Game text copies use the libGDX/GLFW clipboard on the game thread. Browser links
use `Gdx.net.openURI` and accept HTTP(S) only; Lua additionally retains its URL
validation, user-action requirement, rate limit and sandbox restrictions.
`DesktopActions` uses `/usr/bin/open` for macOS file/folder actions and a fixed
JXA/AppKit script through `/usr/bin/osascript` for screenshot image copies. Paths
are separate absolute arguments, never shell commands or interpolated scripts.
The helper publishes PNG and TIFF image data and has a 10-second timeout with
termination on timeout/interruption. Failed clipboard copies are logged and do
not invalidate the saved PNG. Screenshot Pixmaps are disposed exactly once.
The JavaFX Launcher's browser/folder actions also use this service, with native
`open` on macOS where no libGDX backend exists. These macOS actions do not initialize
AWT. Windows/Linux keep their existing AWT file/image behavior (and Launcher
browser behavior) in a separate fallback class; this is not a removal of
all AWT dependencies (for example, image decoding and other-OS Launcher queries).

`DesktopActionsTest` covers mocked clipboard/browser APIs, unsafe URLs, quoted
Unicode paths, helper failures/timeouts and direct AWT references in game callers.
The opt-in `lwjgl3WindowSmokeTest` also copies a generated image to a private
macOS pasteboard and verifies PNG/TIFF roundtrips from the GLFW game thread.
It never changes the user's general clipboard or opens user documents/browser
windows. Pasting into target applications and actual browser/document launches
still require manual target-machine checks.

Other custom libraries remain local. See
`docs/local-jar-inventory.md` for migration candidates and retention reasons.

## Controllers

Config now supports startup selection of JInput (default) or SDL/Jamepad, with
separate controller bindings and a common judgment FIFO. See
`docs/controller-backends.md` for selection, migration, timing limits and tests.
The JInput-specific description below applies to the default configuration.

Gradle resolves `com.badlogicgames.gdx-controllers:gdx-controllers-core:2.2.4`
and `gdx-controllers-desktop:2.2.4` with their transitive dependencies. libGDX
still resolves to 1.14.2; its Jamepad 2.26.5.0 request is overridden with 2.30.0.0, but
the application selects `JInputControllerManager` through `Controllers.preferredManager`
before input initialization. SDL/Jamepad is not initialized for application input
when the default JInput backend is selected.
The three old controller JARs remain on disk for Ant but are excluded from Gradle
compilation, execution and distributions.

JInput 2.0.10 and its `natives-all` classifier are explicitly declared, without
LWJGL2's transitive dependencies. This version embeds JUtils and the platform plugin
classes; the old jutils/jinput-platform JARs are removed from the Gradle runtime,
not from Ant's local libraries. Windows natives are dx8_64/raw_64/wintab (all PE64),
Linux uses linux64, and macOS's jnilib is universal x86_64/arm64. Jamepad's existing
native bundle is retained as published, including macOS x86_64/arm64. Its loader
dependency 2.2.0 resolves to the existing gdx-jnigen-loader 2.5.2, not a duplicate.

The adapter polls JInput on the existing input polling thread, not once per
rendering frame. The OIS-specific `postRunnable` interception is removed. Key IDs
remain physical buttons 0-27, first-POV left/up/right/down 28-31, and positive/negative
axes 32-47. Diagonal POV activates both directions. Physical buttons 28-31 remain
ORed with POV for compatibility. Missing axes/buttons return neutral values.
The component ordering, child-device expansion, keyboard/mouse exclusion and
axis maximum normalization match the previous LWJGL2 wrapper. No extra LWJGL dead
zone is applied; JInput driver/component dead zones still apply. A reusable Event
drains JInput's queue without allocating LWJGL ControllerEvents. Scratch algorithms and saved
assignment arrays are unchanged. Normal Unicode device names and the previous
encoding fallback are both recognized.

OIS and JInput do not guarantee identical device names or physical button/axis
ordering on every OS/device. Verify assignments, START/SELECT, POV and scratch
directions on actual controllers after migration; reassignment may be necessary.
Devices are enumerated at startup; restart after connecting/reconnecting a device.
This adapter does not add hotplug, vibration or player-index support. A failed
device poll neutralizes that device without stopping other controllers; subsequent
polls retry so a temporary focus/device error does not permanently disable input. Disposal
stops polling, clears callbacks and releases adapter references. JInput's
default environment has no public disposal API; its native resources are managed
by JInput and its JVM shutdown hooks (LWJGL2's Controllers.destroy was a no-op).
Keyboard input remains available if native discovery fails. Native device enumeration
and upstream SDL mappings still need physical-device testing after a library upgrade.
JInput natives are extracted from `natives-all` before discovery (including a
Java 17 `.dylib` alias on macOS); an explicit
`-Dnet.java.games.input.librarypath=...` is respected.

`ControllerLibraryCompatibilityTest` checks the previous SDL button/axis ordinals
and configuration defaults, PE64/ELF64/Mach-O CPU layouts, both macOS JInput slices,
absence of old natives and duplicate JUtils. It also runs in the installed-runtime
probe. `controllerNativeSmokeTest` is opt-in: it checks the host JInput plugin's
support flag/enumeration and two owner-thread SDL init/update/quit cycles, then
exits the dedicated JVM to exercise JInput's shutdown hooks. Passing with zero
controllers is native/lifecycle evidence, not proof of physical input compatibility.

The Wrapper scripts/JAR are generated by Gradle and the distribution download is
pinned to the official SHA-256. Dependency publication/upgrades, JavaFX Maven
dependencies, JUnit, native rebuilding and bundled-JRE packaging are
separate future changes.

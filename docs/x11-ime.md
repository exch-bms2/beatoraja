# X11 IME prototype (opt-in)

Launcher > Input enables the bridge by default, but it only attaches with the
compatible, explicitly selected GLFW library on Linux/X11 (including XWayland).
The setting does not install or select a GLFW replacement. An explicit
`-Dbeatoraja.x11Ime=true/false` overrides the Launcher setting.
Stock GLFW and native Wayland continue to use the existing editor.
Existing keyboard judgement clocks, assignment, FIFOs and replay formats are unchanged.

## Build and enable

On Linux, install a JavaFX-enabled JDK 17, C compiler, CMake, Python 3, curl,
and X11 development headers/libraries. Debian/Ubuntu typically require
`build-essential cmake python3 curl libx11-dev libxrandr-dev libxinerama-dev
libxcursor-dev libxi-dev libxext-dev`.

```sh
./gradlew buildX11Ime
./gradlew run -Px11Ime=true
./gradlew build distZip -Px11Ime=true
```

The optional task downloads exactly GLFW revision
`d9d6f0f1f967807ffade6598ea9a631ebaf37a56`, recorded in the selected
LWJGL 3.4.3 Linux native JAR (GLFW 3.5.1). It verifies the archive SHA-256
`96722514789b1aa1ad9c4debd874450156ea457aea691e546ffaf5b53892d5a3`, applies guarded
hooks and builds an altered **X11-only** GLFW with JNI entry points.
`GLFW_X11_IME_ARCHIVE=/path/to/archive.tar.gz` permits an offline source archive;
the same checksum is mandatory. No existing JAR/Ant definition is overwritten.
Unchanged builds do not download/build or select this optional native library.
The artifact inspector also checks this source pin against the stock native JAR's
`.git` metadata and both build scripts. Stock LWJGL Linux x86_64 natives now need
glibc 2.28 or newer; a custom X11 build also inherits its build host's runtime
library requirements. A macOS source-hook check is not a Linux C build or IME test.

In the extracted Linux opt-in distribution, use absolute paths:

```sh
LIB="$PWD/natives/libglfw-beatoraja-x11-ime.so"
export JAVA_OPTS="-Dbeatoraja.x11Ime=true -Dorg.lwjgl.glfw.libname=$LIB -Dbeatoraja.x11Ime.library=$LIB"
./bin/beatoraja
unset JAVA_OPTS
```

For paths containing spaces, configure the three VM arguments in the IDE or
another launcher which preserves each argument, rather than relying on shell
JAVA_OPTS splitting. The existing Launcher forwards the VM arguments to its child.
Both GLFW and JNI must load the SAME absolute library path; there is never a
second GLFW instance. The normal distribution ships the source/build recipes,
not a Linux binary built on macOS. `-Px11Ime=true` distributions built on Linux
also ship the library and upstream GLFW license/revision notice.

## Native integration and editing

The patch extends GLFW's own XFilterEvent/Xutf8LookupString loop. It does not
start an XNextEvent thread, open another Display, or install another reader.
Only while an editor is attached, it suspends the original XIC and selects a
new XIMPreeditCallbacks | XIMStatusNothing XIC on the same GLFW window.
Unsupported styles fail attachment and restore the legacy text editor.
On close, the temporary XIC/global JNI reference/preedit storage are released
and the original XIC is restored. Window destruction cleans up before GLFW
destroys the window. An IM-server failure preserves the committed draft; finish
and refocus to reconnect. A replacement XIC installed by GLFW after reconnection
must not be overwritten by cleanup of the old session.

XIM draw deltas (character offsets, not UTF-16 offsets) are validated and applied
to a bounded code-point buffer. Wide/multibyte strings become UTF-8 notifications;
the Java adapter validates UTF-8 and maps the preedit caret to UTF-16. Native
callbacks enqueue into the existing session-scoped UI queue. Preedit is displayed
and underlined in SkinTextInput without writing the property. Commit plus new
preedit from one XLookup operation is ordered as commit then preedit. Legacy GLFW
character insertion is bypassed while the bridge owns the field, preventing duplicates.

Filtered/composition-used Return/Escape stay consumed through release, even when
end/commit precedes the key notification. Keys already down at attachment cannot
edit/submit until released. GLFW physical key bookkeeping remains active; existing
IME editing mode blocks game controls/function keys and suppresses held game
controls after editing. No typed text/clipboard data is logged.

Normal navigation/selection, code-point deletion, Ctrl+A/C/X/V and bounded undo/
redo are handled in the adapter. Clipboard failures preserve selection/text.
Word/grapheme behavior is not promised to be identical to every native toolkit.

## Focus / commit policy

XIM reset does not portably mean conversion confirmation. A real IME must handle
Return to commit its conversion. Only a separate, unconsumed Return submits the
field. Escape consumed by the IME must not exit the game or submit the field.
Field focus-out/transfer saves **committed text only** and resets/discards preedit;
Xutf8ResetIC's returned string is deliberately NOT inserted as a confirmed result.
Window focus loss cancels preedit but leaves the committed draft/editor open.
Screen disposal never waits for a future native acknowledgement. Each attachment
has a new Java listener/native token; old callbacks cannot edit the next document.
Late XIM traffic, rapid switching and server restarts still require real-server
testing: synthetic session-ID checks alone do not prove OS event ordering.

## Candidate window / HiDPI limitation

The shared glyph caret is provided in top-left logical client units, including
the initial empty-field caret and horizontal text scrolling. Convert exactly once
using actual GLFW native window dimensions / supplied logical dimensions, not
framebuffer DPI or a fixed 96-DPI factor. Native XPoint coordinates are clamped
to the signed-short range. Draw updates refresh after resizing/monitor movement.

Spot location is sent through XSetICValues, **best effort only**. The XIM standard
specifies XNSpotLocation for XIMPreeditPosition, not XIMPreeditCallbacks. An IME may
ignore it even when no error is returned. Attachment logs this limitation once;
correct candidate placement at the caret is NOT guaranteed for IBus/Fcitx.
If actual tests show it cannot follow the caret, an IBus/Fcitx client-API adapter
or a different preedit presentation will be needed. Do not enable this prototype
by default based only on coordinate-math tests.

## Verification / actual-machine checklist

```sh
./gradlew regressionX11ImeBridgeTest lwjgl3TextInputTest
./gradlew x11ImeNativeTest
./gradlew x11ImePatchTest
./gradlew x11ImeWindowTest -Px11Ime=true
./gradlew build distZip packagedZipSmokeTest
```

X11ImeBridgeTest uses a fake platform on any OS. Lwjgl3TextInputTest connects that
production state machine to the real GL/Scene2D editor, testing display, property
writes, duplicate callbacks, focus, cleanup and legacy fallback. X11ImeNativeIntegrationTest
compiles the production C against real Xlib/JNI declarations but replaces server/
GLFW calls with fakes: delta replacement/deletion, wide/multibyte supplementary
characters, consumed Enter, reset/discard, destroy/restore and restart cleanup.
It does not prove Linux ABI/runtime or IME-server behavior. Non-Linux native
testing requires explicit `-Px11Headers=/path/libX11/include:/path/xorgproto/include`.

On a Linux machine, verify Xorg and XWayland separately with IBus+Mozc and
Fcitx5+Mozc, a UTF-8 locale and the appropriate XMODIFIERS/server configuration:

- Japanese preedit, candidate selection, conversion Return and cancellation Escape.
- A separate Return submits exactly once; no game navigation/F-key action leaks.
- Mouse selection, paste failure, switching fields rapidly, clicking outside.
- Alt-Tab, minimize/restore, IM server stop/restart, screen transitions/exit.
- 100/125/200% scaling, mixed-scale monitors, text scrolling, fullscreen/resize;
  visually check candidate placement rather than assuming successful XSetICValues.
- Opt-out/stock GLFW/unsupported XIM style restores the old editor. If an
  explicitly selected GLFW library itself is missing/invalid, window startup
  fails before editor fallback: remove the GLFW override to recover.

**Not verified here:** Linux native build/link/load, real Xorg/XWayland/IBus/Fcitx,
real candidate placement, physical mixed-monitor HiDPI and real-server event order.
Native Wayland is deliberately unsupported. With stock Wayland GLFW, the flag
falls back to the old editor. The optional altered library is X11-only and
requires a working DISPLAY (Xorg or XWayland); it cannot itself open a native
Wayland window. Remove the GLFW override to return to the stock backend.

X11ImeWindowTest is an opt-in Linux-only smoke for a real GLFW window and thirty
temporary-XIC attach/finish/restore cycles. It fails if the requested bridge/XIM
style is unavailable; other OSes or opt-out SKIP. It does not switch input sources
or automate Japanese conversion. The guarded source-hook test also checks that
wrong/repeated sources are rejected before any partial edits.

Executed here on macOS x86_64 Java 17: full standalone regression/build and
distribution checks; real GL SkinTextInput with the fake XIM boundary; existing
AppKit integration; production XIM C/JNI with actual Xlib headers and fake server
calls; patch-guard tests; extracted-ZIP native-load/exit smoke. The Linux-only
real-window task was SKIPPED, not passed. The Linux opt-in binary/distribution
variant has not been built on this host.

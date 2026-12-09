# macOS IME prototype

## Configuration and scope

The bridge is enabled by default and can be disabled in Launcher > Input.
An explicit `-Dbeatoraja.macosIme=true/false` overrides the saved setting.
GLFW/Scene2D remains the fallback if the bridge is unavailable.

For a macOS-built extracted Gradle ZIP, start from its root:

```sh
export JAVA_OPTS='-Dbeatoraja.macosIme=true'
sh ./bin/beatoraja
# After testing:
unset JAVA_OPTS
```

The Launcher forwards the option to the game. Do not add -XstartOnFirstThread to
the JavaFX Launcher yourself; the existing game-child startup supplies it.
For development: `./gradlew run -PmacosIme=true`. This builds the JNI library and
passes its absolute path to the game. An explicit development override is
`-Dbeatoraja.macosIme.library=/absolute/path/libbeatoraja-ime.dylib`.
Only load a trusted library; this is native executable code, not skin content.

The bridge requires a current LWJGL3 Cocoa window and the GLFW/main thread.
Missing/unsupported native loading or attachment falls back to existing input
with a warning. It is not automatically enabled on a successful library load.

## Search diagnostics

To compare the field display, committed IME document and submitted search query:

```sh
./gradlew run -PmacosIme=true -PtextInputDiagnostics=true
```

For a packaged application, add both VM options (also forwarded to the game):

```text
-Dbeatoraja.macosIme=true -Dbeatoraja.textInputDiagnostics=true
```

Reproduce once with `as`, then with Japanese text (conversion Return followed by
a separate Return), and exit normally. Share the `Text input diagnostics` entries
in `beatoraja_log.xml`. Repeat without the IME option but keep diagnostics enabled
to compare the GLFW path. This switch works with all common IME/editor paths;
no skin changes are needed.

Diagnostics are OFF by default and **include typed text, queries and preedit**.
Review logs before sharing and remove the option after testing. Text fields are
bounded to 1024 UTF-16 units without splitting surrogate pairs; original lengths
and truncation flags are included. JSON encoding escapes line breaks/control
characters within each existing XML log message.

Records include session IDs, bridge names, IME enqueue/apply order, composition
and finish flags, focus/Enter, and these key checkpoints:

- `writer-submit`: `display`, `committed`, `submitted` and equality flags.
- `search-received`: the actual string received by `MusicSelector.search()`.
- `search-skipped-blank`: an empty/blank query was deliberately ignored.
- `search-results`: number of matching chart bars before mode/difficulty filters.
- `search-db-failure` / `writer-failure`: a DB or property callback failed.
- `search-bar-added` / `search-bar-selected`: search-bar insertion/selection.
- `writer-returned`: the property callback completed without throwing.

Search records use session 0 because the search API can also be called without an
editor; correlate them with the enclosing writer-submit/writer-returned records
on the same log thread. `display != committed` alone is not a failure: a native
commit and Return can arrive in one batch before the field redraws. In that case,
`submitted == committed` and the expected `search-received` query are decisive.
These diagnostics do not change finish ordering, replace a missing commit with
preedit, or otherwise change input/search behavior.

## Architecture and behavior

MacOsImeBridge attaches a non-drawing NSTextView to the game's existing content
view. That view is first responder while editing. AppKit owns IME composition,
text editing and selected ranges; SkinTextInput continues to render text/caret
and now underlines the preedit span. The native view is not hidden (which would
prevent normal input), but draws no text, background or insertion caret and does
not intercept mouse hit testing. Its native layout does not dictate skin glyph
positions or font metrics. JNI entry points have their own autorelease pools;
Java global references and event observers are explicitly released on detach.

Native committed snapshots and preedit changes feed TextInputSession's existing
ordered/session-scoped queue. Copy/cut/paste use plain strings; paste removes CR/LF
for the existing single-line behavior. Failed cut/paste does not delete selected
text. Native selection/deletion supports AppKit's text handling, including
supplementary characters; exact undo/word-boundary behavior can differ from
Scene2D and requires manual compatibility checks.

An app-local event monitor handles keys ONLY for this key game window. It does
not monitor other applications or install a global event tap. Keys are delivered
once to the native editor, not also to GLFW character input. Game keyboard control
keys, including F6-F10, remain suppressed by the common IME text-input mode.
Key-up events keep GLFW's pre-existing held-key bookkeeping updated. After editor
close, only keys pressed during that session remain guarded until release; their
autorepeat cannot become a game submit/navigation action. Window resignation or
closure clears/removes the guard. Existing controller/mouse-scratch algorithms
and gameplay timing are unchanged; full cross-device UI arbitration is not new.

Return which began during composition is consumed even if unmark/commit precedes
the command callback. It confirms conversion without submitting the field; a
separate Return submits. Escape cancels marked text back to the committed draft;
Escape without composition keeps the editor open, matching existing behavior.
Clicking another field/outside requests native completion before the common
session saves the property. Alt+Tab/key-window loss cancels only preedit and
keeps the committed draft/editor; it does not auto-submit. Screen disposal uses
the existing nonblocking committed-draft save/detach path.

## Caret and HiDPI

SkinTextInput derives the caret from TextField's current glyph positions,
horizontal scroll offset and font metrics after layout/draw, independent of
blink visibility. An initial rectangle is published on focus, including for an
empty field, before the first draw. Actor/Stage/Viewport conversion produces a top-left logical
client rectangle. The bridge scales that once into Cocoa content-view bounds,
flips Y only for a non-flipped view, then uses convertRect:toView: and
convertRectToScreen:. Native NSTextView.firstRectForCharacterRange returns this
screen rectangle. Framebuffer pixels/backingScaleFactor are NOT multiplied in.

Geometry is refreshed during editor draws, so resizing, caret motion and monitor
movement use current native window geometry. The native text input context is
notified that character coordinates changed. This requests an appropriate
candidate position; the IME controls the actual placement and may move a popup
to keep it on screen. Selection inside an active preedit, reconversion with
arbitrary replacement ranges and per-clause styling are not complete in this
prototype; clicking within marked text is not a full native text-view mouse UI.

## Build and package

`buildMacOsIme` uses Xcode command-line tools/clang, Java 17 JNI headers and the
system AppKit framework (prototype deployment target: macOS 11+). On a macOS build it produces a universal x86_64/arm64
library and includes it as natives/libbeatoraja-ime.dylib in installDist/distZip.
No generated dylib is written into the source natives directory. Ant is unchanged.
Builds on other OSes do not create or include this optional macOS native. A
cross-OS release pipeline must obtain the macOS-built artifact; absence is a
fallback, not evidence of working IME support. Signing/notarization and quarantined
ZIP behavior on recipient machines still need release-environment verification.

The separately compiled test dylib includes synthetic JNI hooks; it is NOT shipped.
The production dylib has only the bridge entry points. The packaged native probe
checks that a shipped AppKit dylib loads, without opening an editor or testing IME.

## Verification and limitations

```sh
./gradlew regressionMacOsImeBridgeTest regressionTextInputSessionTest regressionTextInputDiagnosticsTest
./gradlew macOsImeIntegrationTest
./gradlew clean build lwjgl3TextInputTest macOsImeIntegrationTest packagedZipSmokeTest
```

The macOS integration test uses a real GLFW window, real NSTextView and the
production JNI implementation. Test-only hooks call marked-text/insert/cancel and
command methods directly; this is NOT automation of a Japanese input source.
It checks native callbacks reaching SkinTextInput, preedit without property writes,
conversion/field-submit separation, cancellation, supplementary deletion, private
native pasteboard paste/cut/failures, focus transfer, detached notifications,
held-submit guard removal and JNI-global-reference/event-monitor release.
It queries firstRectForCharacterRange in the observed Retina (backingScale=2)
environment and checks logical scaling/Y conversion. An isolated pasteboard is
used; the user's system clipboard is not read or replaced by these tests.
Common headless tests and all existing legacy editor regressions remain enabled.
The search trace checks ASCII `as`, Japanese conversion and commit/Return in one
batch from an initially empty editor through the standard ID 30 StringWriter and
the real MusicSelector search entry point, with an isolated empty-result database
stub. It does not exercise ModernChic rendering, real search-bar insertion or a
user's DB; those require a reproduction log from the application.

Current execution environment: macOS x86_64/Rosetta Java 17. Both native slices
are compiled; arm64 Java execution is NOT verified. The universal-binary check
and ZIP test enforce production-native inclusion on macOS and test-dylib exclusion.

Manual acceptance still required with macOS Japanese IME (and optional third-party
IME): type hiragana -> convert -> select candidates -> confirm -> submit; cancel
conversion; F6-F10; repeated Return; mouse focus changes; Alt+Tab/minimize; copy,
cut/paste and undo with real shortcuts; moving/resizing/fullscreen across mixed-DPI
monitors; clean exit while composing. Confirm cursor/candidate visual alignment,
including horizontal scrolling and empty fields. Repeat with the option OFF.

**NOT VERIFIED by this change:** actual Japanese IME candidate navigation/selection,
popup visual placement, physical mixed-DPI/fullscreen transitions, real keyboard
repeat timing, user-clipboard integration, reconversion/dictation/accessibility,
macOS ARM-native runtime or release signing/Gatekeeper behavior. A passing synthetic
test does not establish full IME support.

# Windows IMM bridge prototype

## Enable explicitly

The bridge is enabled by default and can be disabled in Launcher > Input.
An explicit `-Dbeatoraja.windowsIme=true/false` overrides the saved setting.

For focus-related hangs, add `-Dbeatoraja.windowsImeDiagnostics=true`
(`-PwindowsImeDiagnostics=true` with Gradle run) and look for
`Windows IME lifecycle:` in `beatoraja_log.xml`. The trace records session IDs,
Enter release, Win32 and GLFW focus transitions, and hook attach/detach results.
It does not record typed text or composition contents. GLFW focus logging works
even after the IME hook has been detached. This option defaults to off and is
independent of text input diagnostics.
If the native bridge cannot attach, the editor falls back to GLFW/Scene2D input.
For a Launch4j distribution, remove any explicit override from the executable's
`.l4j.ini` to use the Launcher setting.
It targets 64-bit Windows with a usable IMM context on the GLFW game window.
It is not a TSF text-store implementation and does not establish compatibility
with every version/mode of Microsoft IME or third-party IMEs.

In PowerShell, from a fresh extracted distribution root:

```powershell
$env:JAVA_OPTS='-Dbeatoraja.windowsIme=true'
& .\bin\beatoraja.bat
# After testing:
Remove-Item Env:JAVA_OPTS
```

Development: `gradlew.bat run -PwindowsIme=true`. The existing Launcher forwards
the VM option to its game child. There is no new Config/launcher control or skin
definition. Failed native binding/context/hook attachment logs a warning and
falls back to the existing editor. The macOS option/implementation is unchanged.

## Implementation

WindowsImeBridge creates a separate WindowsImeSession per focus. The session
owns its document, selection, history and IME state; an old/passive native hook
never reads the next session's mutable state. ImeBridge/TextInputSession still
deliver native changes through their ordered, ID-scoped queue to SkinTextInput.
Preedit is displayed/underlined without writing a property. Only field completion
writes the final committed document; screen disposal excludes preedit.

WindowsImeNative uses existing LWJGL 3.3.3 JNI/function-pointer/libffi facilities
to call user32/imm32/comctl32. No JNA, extra native DLL, compiler or library update
is required. kernel32 is loaded as a Windows KnownDLL; GetSystemDirectoryW supplies
absolute System32 paths for the other DLLs, rather than searching cwd/PATH.
Only the GLFW owner's HWND/thread may attach. No global keyboard hook, foreign
window hook, keyboard-layout switch, process DPI policy change, AWT or JavaFX
embedding is installed.

SetWindowSubclass/DefSubclassProc/RemoveWindowSubclass preserve GLFW's existing
window procedure and any other subclass chain. The callback has the full
six-argument SUBCLASSPROC ABI, including pointer-sized IDs/refdata and return value.
It is strongly rooted while installed. Removal from a callback defers libffi/DLL
release to a later game runnable, not the currently executing trampoline stack.
If removal fails, storage is retained until destruction rather than freed while
Windows can still call it. If the game exits before deferred cleanup is pumped,
remaining storage is reclaimed with that JVM; this is not proof of an earlier free.

The DLL set is resolved anew per session and each borrowed HIMC is released.
Composition strings are read with two ImmGetCompositionStringW calls, exact UTF-16
byte counts, bounded allocation and a length check. There is no per-frame logging
of text or clipboard contents. Native errors are reported without typed text.

## IME, keys and focus

- WM_IME_STARTCOMPOSITION starts preedit, including the empty-preedit case.
- WM_IME_COMPOSITION handles GCS_RESULTSTR before GCS_COMPSTR when both occur in
  one message. GCS_CURSORPOS is normalized to a UTF-16 code-point boundary.
- The handled result is not passed to DefWindowProc to generate a duplicate
  character stream. WM_IME_CHAR is consumed; normal WM_CHAR/WM_UNICHAR delivery
  updates the native session document, not the legacy TextField callback too.
- WM_IME_SETCONTEXT hides only the OS composition-text window; system candidates
  remain enabled. Candidate open/change notifications refresh the position.
- IME-used Return/Escape are guarded through release. VK_PROCESSKEY is resolved
  from its scan code. Physical Return/Escape state also covers result/end arriving
  ahead of the key message. Field submission uses a separate WM_CHAR Return;
  composition Return must not double as field submission.
- Ordinary selection/navigation, code-point deletion, Ctrl+A/C/X/V and bounded
  undo/redo are handled by the session. Paste keeps the single-line policy; thrown
  clipboard read/write failures do not delete selection. AltGr is not treated as
  a plain Ctrl shortcut. Word/grapheme editing can still differ from OS controls.
- Existing IME text-input mode prevents control/F-key game actions. Native raw
  key events may still flow through GLFW for its bookkeeping and IME processing;
  SkinTextInput does not apply those a second time.
- Focus transfer requests CPS_COMPLETE and waits for final result/end. Completion
  refusal/error or a two-second pending timeout cancels preedit and saves only the
  committed draft, with a warning. `ImeBridge.poll` checks this on actor updates;
  it does not block rendering or wait on a native thread.
- Window focus loss cancels only preedit, retaining the draft/editor. After close,
  a passive key guard consumes held-key repeats/characters until release or window
  focus loss/destruction. Gameplay timing/key assignment/replay math is unchanged.
  Mouse buttons are not seeded as held keyboard keys; aggregate Shift/Ctrl/Alt
  states are not duplicated alongside left/right virtual keys. Fresh unrelated
  keys are forwarded even while an old passive guard is waiting for release.

These are the implemented policies, NOT a claim that every real IME orders its
messages the same way. In particular, late OS messages are HWND-based rather than
Java session-ID messages; verify rapid field switching with a real IME. The common
ID/sink checks prevent old Java callbacks from entering another field, but cannot
alone identify an OS message retargeted to a newly active context.

## HiDPI candidate position

The shared SkinTextInput publishes its actual scrolled glyph caret in top-left
logical client coordinates, including an initial rectangle for an empty field.
The Windows adapter converts this once using actual GetClientRect dimensions.
It does not multiply by GetDpiForWindow/96 or add the window's screen origin.
CANDIDATEFORM uses HWND-client coordinates, CFS_EXCLUDE and the caret rectangle
as its exclusion area. The IME/OS may reposition its own popup to remain on screen.
Caret requests repeat after draw/resize and candidate notifications. A refused
position request logs once per native session instead of once per frame.

Actual GLFW logical/client units may already match on Windows even at 200%; in
that case the ratio is one. Synthetic 125/200% math tests do not prove physical
monitor behavior. Mixed-monitor DPI, window movement, fullscreen, candidate visual
placement and modern TSF-only behavior require real Windows validation.

## Verification

```sh
./gradlew regressionWindowsImeBridgeTest windowsImeCallbackTest
./gradlew lwjgl3TextInputTest
./gradlew windowsImeWindowTest
./gradlew clean build lwjgl3TextInputTest macOsImeIntegrationTest windowsImeCallbackTest windowsImeWindowTest packagedZipSmokeTest
```

- WindowsImeBridgeTest injects a fake Win32 boundary: preedit/result/cancel,
  result+next-preedit, consumed Return ordering, surrogate pairs, selection,
  cut/paste failure, finish acknowledgement/refusal/error/timeout, passive held
  guards, focus loss/destruction, late old callbacks and 100/125/200% geometry.
- Lwjgl3TextInputTest connects that production state machine through the fake
  boundary to actual SkinTextInput/GL. It checks preedit without property writes,
  final-text focus transfer/out, old callback isolation, nonblocking disposal,
  initial-hook-failure fallback and the unchanged legacy tests.
- WindowsImeCallbackTest invokes the actual six-argument libffi callback through
  an LWJGL native call, checking all pointer-sized arguments/result. On macOS this
  validates only the host ABI, not Windows' ABI or native APIs.
- WindowsImeWindowTest is Windows-only. It creates a real GLFW HWND/IMM context,
  sends synthetic Unicode/composition-start/end/Return messages, queries candidate
  metadata and checks deferred callback release. It requires a working IMM context.
  It does not activate a Japanese input source or synthesize real IME result data.
  Other OSes SKIP it; a skip must never be reported as a Windows pass.
- Distribution checks ensure the production classes/docs are shipped without test
  classes; the existing packaged-runtime probe does not create an IMM window.

**Executed here:** macOS x86_64/Rosetta Java 17 mock/GL/host-FFI regressions, existing
macOS AppKit regression, clean build and packaged ZIP validation. **NOT EXECUTED:**
Windows DLL loading/calling, Windows ABI/subclass lifetime in the OS, actual IMM
strings/context/candidate APIs, WindowsImeWindowTest, real Microsoft/third-party
IME, real clipboard/physical key repeat, mixed-DPI/fullscreen, Windows ARM-native,
or TSF text-store/reconversion integration.

Manual acceptance on Windows 10/11: repeat with option OFF/ON, plain English and
Japanese input, hiragana -> conversion -> candidate selection -> confirm -> second
Return, Escape, F6-F10, long Return, clipboard/undo, rapid field switching, Alt+Tab,
minimize/restore, 100/125/150/200% monitors, fullscreen and shutdown while composing.
Collect the existing window/input diagnostics and native warnings without sharing
private typed text. A passing mock test is not evidence of working Windows IME.

API references: [WM_IME_COMPOSITION](https://learn.microsoft.com/en-us/windows/win32/intl/wm-ime-composition),
[SetWindowSubclass](https://learn.microsoft.com/en-us/windows/win32/api/commctrl/nf-commctrl-setwindowsubclass),
[ImmNotifyIME](https://learn.microsoft.com/en-us/windows/win32/api/imm/nf-imm-immnotifyime),
[CANDIDATEFORM](https://learn.microsoft.com/en-us/windows/win32/api/imm/ns-imm-candidateform).

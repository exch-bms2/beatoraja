# Skin text input, IME and clipboard

An opt-in macOS AppKit prototype is now available; see [macOS IME](macos-ime.md).
An opt-in Windows IMM prototype is also available; see [Windows IME](windows-ime.md).
The notes below describe the common foundation and the default GLFW path.

## Common session foundation

`TextInputSession` and `ImeBridge` now separate committed document state, transient
preedit and field submission. Production SkinTextInput defaults to `ImeBridge.NONE`:
the existing GLFW/Scene2D text/clipboard path and deferred Enter behavior remain.
No platform-native adapter, native dependency or skin definition is added.

An available bridge owns text delivery and emits full committed EditorState
snapshots, preedit overlays, cancellation, semantic commands and a terminal finish
acknowledgement. It must suppress duplicate GLFW characters and mark an IME-used
Enter as consumed even when its commit/end notification precedes that command.
It also owns native editing/clipboard commands; raw Scene2D keyboard edits are
disabled on that path. A command during composition confirms/cancels composition,
not the field. Cancellation restores committed text and its original selection.
Ranges are UTF-16 boundaries; adapters must translate OS byte/code-point indices.

Callbacks enqueue immutable messages only. UI-thread drain applies them in order.
Each session has a process-wide unique ID and an isolated sink/queue. Old IDs,
old sinks and post-close messages cannot mutate a new field. Producers must
preserve event order and detach on close; native callbacks must not access Scene2D.

Normal focus-out requests finish and keeps text-mode suppression until final
committed text and acknowledgement arrive. Another field opens only afterward;
click/drag skin actions are blocked during that transaction. Repeated finish
requests are idempotent. An available bridge reserves function/control keys too,
including held-key suppression after exit; NONE retains legacy F-key shortcuts.
Writer failures still clean up focus/input mode and propagate to the caller.
Screen disposal detaches immediately without waiting, saving only the currently
committed draft and excluding preedit. It drops any pending focus transfer.

This is a foundation, not full native IME support. Candidate/caret geometry,
preedit underline/clause styling, window focus-loss policy, OS hook installation,
native callback key ordering and bounded native finish-failure policy still need
platform implementation/validation. An adapter that never acknowledges normal
finish leaves the editor pending; screen disposal is the nonblocking abort path.
Do not enable a native adapter until it implements the complete ownership and
finish protocol. JavaFX/AWT is not initialized by this foundation.

Verification:

```
./gradlew regressionTextInputSessionTest regressionTextEditingControlTest
./gradlew lwjgl3TextInputTest
./gradlew clean build packagedZipSmokeTest
```

The headless mock tests cover deferred cross-thread delivery, composition
commit/cancel, consumed Enter after commit, terminal acknowledgement, unique IDs,
old-sink/wrong-ID/post-disposal rejection, surrogate boundaries and NONE fallback.
The real-GL SkinTextInput test injects a mock bridge, checks preedit display without
property writes, duplicate-character rejection, focus transfer/out, stale events,
disposal, IME function-key suppression/release and the unchanged legacy tests.
Neither test drives an operating-system IME or positions its candidate window.

## Scope and backend findings

The resolved libGDX 1.14.2 LWJGL3 backend delivers GLFW character callbacks to
Scene2D as `keyTyped(char)`. GLFW character input is a Unicode code-point stream,
distinct from physical key presses:
https://www.glfw.org/docs/3.3.9/group__input.html

Inspection of the actual dependency bytecode showed these limitations:

- The backend narrows each code point to one Java `char`. Supplementary Japanese
  characters were therefore truncated before reaching a TextField.
- `openTextInputField`/`closeTextInputField` do nothing on this backend. The
  legacy `getTextInput` implementation immediately calls `canceled()`; it is not
  an IME-capable native dialog fallback. This also affects the separate legacy
  NUM0 search-dialog route, which is not changed here.
- The default GLFW path has no preedit/composition/candidate-selection notification.
  Calling the desktop onscreen-keyboard API does not add one. It cannot reliably
  tell an IME conversion-confirmation Enter from a form-submission Enter, or
  place a native candidate window at the skin caret.

This change does **not** implement a platform IME bridge. It makes committed
character delivery, editor sessions and clipboard operations safer; it does not
establish full OS IME composition support. No AWT/Swing initialization, JavaFX
embedding, native dependency upgrade or new skin definition is introduced.

## Changes

- Supplementary code points are forwarded as a surrogate pair through the same
  backend event queue. Ordinary BMP characters and physical press/release queue
  timing are unchanged. Supplementary repeats retain both UTF-16 units.
- TextFields retain text even when the configured font lacks a glyph. Rendering
  may still use a missing-glyph fallback. Backspace/forward-delete at a complete
  supplementary character removes both units; full Unicode grapheme-cluster
  navigation/editing is not provided by this patch.
- Enter requests submission on the next Stage actor update, after the current
  input batch has drained. Committed characters arriving after Enter in that
  same batch are included. This is not a composition-state detector and cannot
  guarantee that a later-frame IME commit is included.
- Clicking the same editor preserves the current draft, cursor and selection.
  Switching editable skin targets commits the previous target first. A font-size
  change refreshes TextField style/layout metrics.
- Commit/focus cleanup and resource disposal still run when the property's
  writer throws. Writer errors themselves retain their existing propagation
  behavior; they are not silently discarded.
- Arrows, Delete and Escape are suppressed as game controls while editing, as
  are the existing numeric/Enter editing controls. Held editing keys remain
  suppressed until release on exit. F-key shortcuts are unchanged. Escape is
  not newly bound to discarding the whole editor: IME cancellation must not
  accidentally become game navigation.
- Clipboard access remains the existing game-thread libGDX clipboard. Failed
  paste is a no-op, not an empty-string replacement. Failed copy aborts cut
  before selected text is removed. Shortcut failures are handled without
  logging clipboard contents. Existing single-line paste/newline handling and
  platform Ctrl/Command shortcuts remain in use.

## Automated verification

```
./gradlew regressionSkinTextClipboardTest regressionTextEditingControlTest
./gradlew lwjgl3TextInputTest
./gradlew clean build
```

The native test uses the installed GLFW character/key callbacks, production
SkinTextInput and actual Scene2D shortcut processing. It checks Japanese BMP and
supplementary characters, repeat/backspace, Enter-batch ordering, repeated focus,
different field sizes, focus-out commit, writer failure and control restoration.
A private in-memory clipboard checks copy/paste/cut and injected failures. It
never reads, writes or replaces the user's system clipboard. These are synthetic
committed characters, **not** automation of an operating-system Japanese IME.

## Remaining manual checks

For each supported OS and IME, test hiragana/katakana/kanji conversion, candidate
navigation, Enter confirmation, Escape cancellation, clicking another input or
outside the editor, window focus loss and return, and mixed-DPI caret/candidate
placement. Confirm whether Enter reaches the editor while composition is still
active. Preserve drafts while testing focus changes and confirm that no game
navigation occurs while arrows/Escape are used by the IME.

Test real Ctrl/Command+C/X/V with Japanese/multiline text and non-text clipboard
contents, checking the existing single-line behavior. Clipboard shortcuts were
automated with an isolated clipboard; OS pasteboard integration and actual IME
composition remain target-machine validation work. Full composition-aware
submission/cancellation needs a separate platform-native or isolated native-UI
design rather than timing guesses in the skin editor.

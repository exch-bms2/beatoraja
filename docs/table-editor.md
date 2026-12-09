# Local table editor

Open **Table > Open Table Editor** in the Launcher. The editor is a separate
window: start the game normally and the Launcher closes, but the editor stays open.
Open it before starting the game.

- **Save** writes the local table (`default.json` in the configured table folder).
  Launcher saves and game startup do not save table edits.
- **Cancel** or the window close button can discard unsaved edits. The editor
  refuses to overwrite a file that changed since it was opened or last saved.
- **F2** in Music Select reloads the local table when it is selected or open.
  If already browsing it, return to the root and reopen it. To load a newly
  created table for the first time, select **COURSE** at the root and press F2.
  F2 retains its normal update behavior on songs, folders, and other tables.
  A missing, malformed or invalid file does not replace the loaded table.

Chart searches use a read-only connection to the configured song database.
Select a folder or course on the left, then search by title, artist or hash on
the right. Use Ctrl (Command on macOS) or Shift to select multiple search results
and **Add Selected** to append them in displayed order. Folders skip duplicate
charts; courses can include the same chart multiple times. The center pane
supports removing and reordering charts. **Course Settings** opens the selected
course's constraints, release flag, and trophy settings.

Drag selected search results to the center pane to insert them at the marked
position. Drag selected rows within the center pane to move them without changing
their relative order. Dropping below the last row inserts at the end.

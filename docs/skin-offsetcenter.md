# Destination offsetcenter

JSON and Lua skin destinations accept `offsetcenter`. It selects the anchor used when applying width/height offsets, independently of the existing rotation `center`.

```lua
skin.destination = {
    {id = "notes", offset = 30, offsetcenter = 2},
    {id = "image", offset = 100, offsetcenter = 5, center = 1,
        dst = {{x = 100, y = 100, w = 200, h = 50, angle = 30}}}
}
```

The second destination resizes around the center, then rotates around the bottom-left corner of the resulting rectangle. Note rendering retains its existing handling of rotation; this property does not add note rotation.

## Values

```text
7 top-left     8 top-center     9 top-right
4 middle-left  5 center         6 middle-right
1 bottom-left  2 bottom-center  3 bottom-right
```

- Omitted or `0`: preserve each object's existing behavior. This is not an explicit synonym for `5`.
- `1` through `9`: use the selected anchor for offset size changes.
- Other integer values: fall back to `0`.

For explicit anchors, horizontal/vertical anchor fractions are 0, 0.5, or 1. Offset application uses:

```text
x += offset.x - offset.w * anchorX
y += offset.y - offset.h * anchorY
w += offset.w
h += offset.h
```

`offset.w` and `offset.h` are additive size changes, not multiplicative scale factors. Multiple offsets use the same destination anchor. Both enlargement and reduction are supported. The destination's clip rectangle receives the same offset translation and size adjustments as the drawn region.

Relative child objects continue to inherit translation rather than applying it twice. Their legacy `0` behavior is unchanged; an explicit anchor additionally positions their own width/height changes.

## Notes

`SkinNote` forwards the setting to `LaneRenderer`. Normal notes, mines, LN/CN/HCN endpoints and bodies support explicit anchors, including CONSTANT and held notes. Hidden-note and PMS missed-note displays also apply note offsets when an anchor is explicit; `0` retains their legacy behavior.

For normal notes without a beat-expansion animation, legacy `0` preserves left/bottom position while increasing width/height. `2` explicitly preserves bottom-center, `5` preserves center, and `8` preserves top-center. When only height changes, `5` restores center-based height adjustment; it does not promise to reproduce every older version's animation quirks.

The beat-driven `expansionrate` animation remains a separate center-based animation of the resized note. For explicit anchors, offset anchoring is applied once before that animation. `0` retains the previous animation calculations, including the existing treatment of offset sizes.

Judgment windows, input timestamps, scoring, chart timing, and replay processing are unchanged.

## Launcher Notes Offset Center

The Launcher inserts `Notes Offset Center` immediately below the play skin's
standard `Notes offset` row. Its choices are `Skin default`, `2 (Bottom)`,
`5 (Center)` and `8 (Top)`. Selection is saved in the skin's `SkinConfig.Property`
as `notesOffsetCenter`, including skin history. Missing/0 follows the skin;
other configuration values except 2/5/8 are normalized to 0.

JSON/Lua skins specify the note anchor on the destination matching `skin.note.id`,
not on `skin.note` itself or its per-lane `dst` entries:

```lua
skin.destination = {
    {id = skin.note.id, offset = 30, offsetcenter = 5},
    -- Other destinations...
}
```

The effective runtime `SkinNote.offsetcenter` follows this precedence:

1. Explicit Launcher selection (2, 5 or 8).
2. The matching note destination's `offsetcenter` (1..9).
3. Omitted/0 retains the legacy behavior.

`skin.note.offsetcenter` is not a supported property. The destination definition
is not mutated by the user's selection. Other skin objects and rotation `center`
are unaffected. The existing `SkinNote -> LaneRenderer` path applies the chosen
anchor to normal notes, mines, hidden notes and LN/CN/HCN rendering, with no
additional per-frame allocation. The standard Notes offset edits only height,
so the visible difference is the vertical anchor. `expansionrate` remains the
separate beat-driven animation described above.

LR2 skins have no new CSV syntax. An explicit Launcher selection overrides their
runtime note anchor too; Skin default retains their original behavior.

## Verification

```sh
./gradlew regressionSkinObjectOffsetCenterTest regressionOffsetCenterLoaderTest regressionNoteOffsetCenterTest
./gradlew regressionNotesOffsetCenterConfigTest regressionNotesOffsetCenterLoaderTest
./gradlew lwjgl3LauncherSmokeTest
./gradlew regressionKeyboardJudgeCompatibilityTest
./gradlew build distZip packagedZipSmokeTest
./gradlew lwjgl3HiDpiSmokeTest lwjgl3BgaSkinIntegrationTest
```

The standalone regressions cover all nine anchors, legacy/invalid values, growth and shrinkage, multiple offsets, fixed/interpolated geometry and clips, relative children, independent rotation, JSON/Lua conversion, root/nested/note destinations, normal/mine/hidden notes, LN/CN/HCN, held/CONSTANT notes, beat animation boundaries, and PMS missed notes. Note regressions capture production `SkinNote -> LaneRenderer` draw calls with inert player/audio/GL fixtures; they are not physical gameplay or screenshot evidence.

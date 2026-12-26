# Missing chart resources

beatoraja checks whether the files a chart refers to exist, so that players can
notice an incomplete download before playing (discussion #667). Play is never
blocked: whether to play a chart with missing files is the player's choice.

## What is checked

- `#WAV` files used by a note, hidden note, layered note or BG note.
- `#BMP` files used by the BGA, layer or POOR layer.
- `#STAGEFILE`, `#BANNER`, `#BACKBMP` (reported in the details only; they do not
  count as "missing" for options, numbers or the command folder).

Definitions that no note uses are ignored. Charts with `#RANDOM` count every
definition, because the branch chosen while decoding varies.

A file counts as present when it would load: the same extension fallbacks as the
loaders apply (`.wav/.flac/.ogg/.mp3` for sounds, movie then picture extensions
for BGA). An exact name is preferred; without one, a file whose name differs only
in letter case or Unicode normalization (NFC/NFD) is used, on every OS and inside
ZIP/RAR archives. Both the loaders and the check use `ResourceResolver`.

## When it is checked

| Situation | Check |
|---|---|
| Chart added or changed | While it is parsed for songdata.db |
| Chart unchanged, files of its folder added/removed/renamed | Decoded again (adddate is kept) |
| Chart unchanged, recorded as missing files | Recorded names are resolved again on every update (finds files added to subfolders) |
| Chart registered before this feature | Background backfill in batches of 20, paused during play and song updates |
| Chart loaded for play | Checked again; songdata.db is corrected (finds files deleted from subfolders) |

The legacy updater checks added and changed charts only; the backfill and the
play-time check cover the rest.

Measured on a 1,116-chart library (Apple Silicon, warm): checking costs about
0.33 ms per chart with one directory listing per folder (per-file `exists` was
2.8 ms). A full update took about 1.1–1.4 s instead of 0.9–1.0 s; incremental
updates were within noise. The backfill of all 1,116 charts took 2.5 s.

## Storage (songdata.db)

`song.content` bits:

| Bit | Meaning |
|---|---|
| 8 | A `#WAV` file is missing |
| 16 | A `#BMP` file is missing |
| 32 | `#STAGEFILE` / `#BANNER` / `#BACKBMP` is missing |
| 64 | Resources have been checked |

Table `song_resource` holds details only for charts with something missing:
`path` (key), `version`, `checkdate`, `sound_events`, `sound_missing_events`,
`bga_refs`, `bga_missing` and `files`, a JSON list such as
`{"v":1,"missing":[{"t":"wav","id":164,"name":"Snare_000.wav","n":1}]}`
(`n`: sound events using the file; `case`: a file differing only in letter case
exists, found mostly in older records because such a file now counts as present).
At most 500 entries are kept.

## Skin properties

Not static: they follow the play-time check.

| Type | ID | Name | Meaning |
|---|---|---|---|
| OPTION | 1185 | `chart_resource_complete` | Checked, no `#WAV`/`#BMP` missing |
| OPTION | 1186 | `chart_resource_missing` | A `#WAV` or `#BMP` is missing |
| OPTION | 1187 | `chart_resource_sound_missing` | A `#WAV` is missing |
| OPTION | 1188 | `chart_resource_bga_missing` | A `#BMP` is missing |
| NUMBER | 355 | `chart_resource_soundrate` | Sound availability, % of sound events |
| NUMBER | 356 | `chart_resource_soundrate_afterdot` | First decimal of 355 |
| NUMBER | 357 | `chart_resource_bgarate` | BGA availability, % of referenced `#BMP` |
| NUMBER | 358 | `chart_resource_bgarate_afterdot` | First decimal of 357 |
| NUMBER | 359 | `chart_resource_missingfiles` | Missing `#WAV` + `#BMP` files |

Unchecked charts give false for 1185/1186 and no value for the numbers. A chart
with any missing sound event never shows 100.0%.

## Other notices

- Decide screen: a message when missing key sounds reach
  `missingResourceNoticeThreshold` percent of sound events (config.json, default
  1; 0 for any missing key sound). `missingResourceNotice: false` turns it off.
  Shown once per chart per session. Missing BGA alone is left to skins.
- Command folder `MISSING RESOURCES` in `folder/default.json`
  (`content & 24 != 0`).
- The log prints the number of charts with missing resources after each update.

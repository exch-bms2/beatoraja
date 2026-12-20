# Comparing the LunaticRave2 rule with OpenLR2

Plays random inputs through beatoraja's experimental LunaticRave2 rule and through OpenLR2's own
code, then compares every judgment, combo and gauge value without tolerance. It is opt-in and not
part of `regressionTest`.

```sh
git clone --branch v261101 https://github.com/GOMazk/OpenLR2.git
./gradlew openLr2Compare -PopenLr2=/path/to/OpenLR2 -Pcount=3000 -Pseed=1
./gradlew openLr2Compare -PopenLr2=/path/to/OpenLR2 -Pcount=3000 -Pcharts=/path/to/bms
```

It needs a C++20 compiler (`CXX`, default `c++`). It has been run on macOS only; `build.sh` has an
untested Linux branch and there is no Windows build. No songs, window, audio or song database of
OpenLR2 are needed. `-Pcharts` only reads the charts; the inputs are random.

## How it works

- `build.sh` compiles `LR2_bmsload.cpp`, `Scene04_Play.cpp` and four helper files from the given
  checkout, unmodified. `shim/` replaces the graphics, audio and XML headers with inert ones.
  OpenLR2 has no license statement, so none of its code is copied here: do not add any.
- `oracle.cpp` loads a chart with `ParseBmsFile`, calls `ProcNoteOnTiming` for all lanes every
  millisecond, and prints each judgment and the gauges after it.
- `OpenLr2Comparison` generates 5/7/9/10/14KEY charts and inputs from a seed, plays them in both and
  compares them. It repeats matching plays with uneven frames of 1 to 34 ms.

Cases that differ stay in `build-gradle/openlr2-compare/cases` as a chart and a list of edges. Run
`openlr2-oracle CHART KEYMODE GAUGE END_MS < CASE.edges` there to see the OpenLR2 side.

## Results

| Outcome | Meaning | Fails the run |
| --- | --- | --- |
| `MATCH` | Every poll agrees | |
| `ORDER` | Some polls differ; the final judgments, combo and gauges agree | |
| `ROUNDING` | The result differs, and a note time falls in another millisecond | |
| `CHART` | The charts were loaded differently | generated charts only |
| `JUDGE` | The final result differs | yes |
| `FRAME` | Uneven frames change the judgments or the maximum combo | yes |
| `SKIPPED` | Outside the comparison; the reason is counted | |

## Known differences

- beatoraja adds up whole microseconds and OpenLR2 uses `double`, so a note can fall in the
  neighbouring millisecond (`ROUNDING`, and `ORDER` when the result ends up the same).
- OpenLR2 ignores the fraction of `#STOP` values, and extreme BPM changes can add up to more than 20 us of
  rounding (`CHART`).
- OpenLR2 adds an empty measure before a chart with a note at its very start (`SKIPPED`).
- Not compared: `#RANDOM`, arrangements, courses, lanes with mines only (OpenLR2 then judges unused
  array slots), both scratch directions, and the real polling interval of OpenLR2, which can exceed 1 ms.

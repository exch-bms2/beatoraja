# Comparing the LunaticRave2 rule with LR2

Plays random inputs through beatoraja's experimental LunaticRave2 rule and through LR2's loader, judging
and gauges, then compares every judgment, combo and gauge value without tolerance. It is opt-in and not
part of `regressionTest`.

The reference is the original LR2 beta3 100201, as reconstructed in the branch `LR2Beta3-v100201` of
OpenLR2. That branch takes no improvements, only corrections of reverse-engineering mistakes. Its newest
commits (from `583a385`) lack a brace and do not compile, so use `c7e4c9f`:

```sh
git clone --branch LR2Beta3-v100201 https://github.com/GOMazk/OpenLR2.git LR2-original
git -C LR2-original checkout c7e4c9f
./gradlew openLr2Compare -PopenLr2=/path/to/LR2-original -Pcount=3000 -Pseed=1
./gradlew openLr2Compare -PopenLr2=/path/to/LR2-original -Pcount=3000 -Pcharts=/path/to/bms
```

A checkout of an OpenLR2 release such as `v261101` works in the same way.

It needs Clang with C++20 (`CXX`, default `c++`), and Python 3 for the original. It has been run on macOS only; `build.sh` has an
untested Linux branch and there is no Windows build. No songs, window, audio or song database of
LR2 are needed. `-Pcharts` only reads the charts; the inputs are random.

## How it works

- For the original, `original/extract.py` copies the functions it needs from `LR2f.cpp`, unmodified, into
  the build directory. For a release, `build.sh` compiles `LR2_bmsload.cpp`, `Scene04_Play.cpp` and four
  helper files. Inert headers replace Windows, graphics, audio and XML.
  OpenLR2 has no license statement, so none of its code is copied here: do not add any.
- `oracle.cpp` and `original/oracle.cpp` load a chart with `ParseBmsFile`, call `ProcNoteOnTiming` for all
  lanes every millisecond, and print each judgment and the gauges after it. `oracle.h` is their shared part.
- LR2 was a 32-bit program that calculated `float` expressions in double precision and rounded them when
  storing. `build.sh` reproduces this. OpenLR2 releases divide gauge recovery in single precision
  instead (a difference of about 0.00001%), which the comparison leaves out.
- `OpenLr2Comparison` generates 5/7/9/10/14KEY charts and inputs from a seed, plays them in both and
  compares them. It repeats matching plays with uneven frames of 1 to 34 ms.

Cases that differ stay in `build-gradle/openlr2-compare/cases` as a chart and a list of edges. Run
`openlr2-oracle CHART KEYMODE GAUGE END_MS < CASE.edges` there to see the LR2 side.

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

- LR2 rounds the position of a note within its measure to single precision, and beatoraja adds up whole
  microseconds. `LunaticRave2NoteTimes` finds the notes that LR2 places in another millisecond, and the rule judges
  those by LR2's time. Display and sound keep beatoraja's time. Other references can calculate differently
  (OpenLR2 `v261101` does), which shows up as `ORDER` or `ROUNDING`.
- LR2 adds an empty measure before a chart with a note at its very start. The runner takes its whole
  milliseconds off LR2's times; the rule includes the fraction.
- LR2 ignores the fraction of `#STOP` values. The rule does not, because the judging would no longer fit the
  sound and the display by up to several milliseconds (`CHART`).
- beatoraja keeps `#STOP` as whole microseconds. With BPMs in the millions the original value is lost, and the
  differences can add up to a millisecond (`CHART`).
- Not compared: `#RANDOM`, arrangements, courses, lanes with mines only (LR2 then judges unused
  array slots), both scratch directions, and the real polling interval of LR2, which can exceed 1 ms.
- The reconstruction has not been checked against the original executable here.

# IRScoreData.playtime

`IRScoreData.playtime` is a `public final long` containing the real performance
duration in milliseconds. `-1` means unknown (legacy data); `0` is a measured
zero-length performance, not an unknown value.

## Measurement

- Measurement starts when BMSPlayer enters STATE_PLAY, excluding loading and GET READY.
- The clock is the monotonic main-state clock, independent of the speed-adjusted chart timer.
- Normal completion stops measurement at the chart endpoint before TIME_MARGIN.
  For ordinary play this is the last note time already used by BMSPlayer.
- A frame crossing that endpoint is interpolated to exclude its margin portion.
  This is frame-based timing, not an audio-sample-accurate measurement.
- FAILED/manual stop freezes the elapsed time at interruption, capped by that endpoint.
- Closing/fadeout animations and result-screen time are excluded.
- Microseconds are kept internally and truncated to milliseconds when producing ScoreData.
- Playback offsets are not added to the elapsed duration; speed changes affect
  real duration rather than reporting the original chart length.
- Course scores sum measured stage durations, excluding inter-stage waiting.
  If any played stage has unknown duration, the aggregate is unknown. Unplayed
  stages after interruption do not add time.

## IR API and Compatibility

`new IRScoreData(scoreData)` copies `ScoreData.getPlaytime()`.
The existing all-fields constructor remains unchanged and initializes playtime
to `-1`, preserving its binary signature for existing IR JARs. A new overload
appends `long playtime` after the existing final `String skin` parameter.

The worker JSON score DTO transfers playtime in both directions. Missing fields
default to `-1`. IR implementations can read `score.playtime` when uploading a
score; including it in the remote IR request remains the IR implementation's
responsibility. Older IR implementations can continue to ignore the new field.

## Persistence

This addition carries the current performance's duration to IR. It does not
change the score database schema or the existing PlayerData cumulative playtime.
Scores loaded from the current database therefore have unknown playtime (`-1`).
No duration-selection rule is introduced for merged personal-best records.

## Regression Tests

- PlayTimeTrackerTest: endpoint/margin crossing, interruption, speed changes,
  offsets, reset, millisecond truncation, and no-start/zero-length cases.
- IRScorePlaytimeTest: ScoreData conversion, JSON round trip, missing-field
  defaults, course totals, and loading a test IR JAR compiled against an API
  stub that exposes only the original constructor.

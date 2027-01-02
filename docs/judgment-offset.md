# 判定オフセット / Judgment offset

ランチャーのプレイオプションで、プレイヤーごとに判定の中心を調整します。全モードの鍵盤とスクラッチに共通で、範囲は −500 ～ +500 ms、初期値は 0 ms です。正の値で判定が遅くなります。例えば +12 ms なら、譜面上の 1000 ms に対して 1012 ms の入力がずれ 0 になります。判定幅は変わりません。

ノーツ表示・BGM の再生位置は変更せず、キー音を遅延させることもありません。曲中の変更や自動調整はありません。従来のノーツ表示タイミング自動調整は表示だけを変更します。リプレイでは記録時の値を使用し、旧リプレイとオートプレイでは 0 ms として扱います。

In the launcher's Play Options, set **Judgment (ms, + if SLOW)** once per player profile. It applies to keys and scratches in all modes and stays fixed during play. Range: −500 to +500 ms in 1 ms steps; default: 0. For example, if hits consistently register 12 ms late, try +12 ms. An input at 1012 ms will then be on time for a note at 1000 ms. Negative values move the center earlier.

The judge subtracts the setting from both input timestamps and its clock, including hold processing and missed-note deadlines. It does not widen any judgment window, reschedule BGM, delay key sounds, or move displayed notes. [Notes display auto adjust](notes-display-timing-auto-adjust.md) still changes only the visual setting. Disable it while calibrating if you want a stationary reference.

Replays retain raw input times and store `judgmentOffsetMs` in their scoring settings. Playback uses the recorded value without changing the current profile. Older replays and autoplay use zero.

## Skin number / スキン数値

`judgmentoffset` (`ref = 538`) is read-only, in signed milliseconds. Increase it for SLOW, decrease it for FAST. In selection it shows the profile setting; during gameplay it shows the frozen value. Results use the run's scoring settings (last stage for courses). Replays use the recorded value, and autoplay uses zero. `notesdisplaytiming` (12) remains the independent visual offset. There is no event for changing the judgment offset.

`judgmentoffset`（538）は読み取り専用です。SLOW が多いときはプラス、FAST が多いときはマイナスに調整します。選曲中は設定値、プレイ中とリザルトでは適用値を表示します。従来のノーツ表示タイミング（12）とは別の値です。

Run `./gradlew regressionJudgmentOffsetTest regressionReplayScoringSettingsTest` to check timing translation and replay compatibility.

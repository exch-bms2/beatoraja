# Keys and scratch / 鍵盤・スクラッチ別の判定表示

In the [default 7-key Lua skin](../skin/default/play/play7main.lua), select **Judge Detail → EARLY/LATE (Keys & Scratch)**. The key indicator sits above the middle key and the scratch indicator above the turntable, following **Scratch Side**. Each has its own 500 ms lifetime. The previous options and the mixed judge timer (46 in region 1) are unchanged.

標準 7 鍵 Lua スキンの **Judge Detail → EARLY/LATE (Keys & Scratch)** で、鍵盤中央と皿レーンにそれぞれ 500 ms 表示します。皿の左右設定にも対応します。既存の表示は変更しません。

## Live feedback / プレイ中

These existing channels are indexed by **skin judge region**, not by input device. A one-region DP skin combines both sides by type; with two regions the left and right sides have separate pairs. With no judge image the first region is used. Classification follows the played lane after lane changes.

| Region | Lane | Timer | EARLY / LATE options | Signed ms |
|---|---|---:|---|---:|
| 1 | Keys | 240 | 1244 / 1245 | 528 |
| 1 | Scratch | 243 | 1246 / 1247 | 531 |
| 2 | Keys | 241 | 1264 / 1265 | 529 |
| 2 | Scratch | 244 | 1266 / 1267 | 532 |
| 3 | Keys | 242 | 1364 / 1365 | 530 |
| 3 | Scratch | 245 | 1366 / 1367 | 533 |

For example, region 1 uses `judge_k1_early`, `judge_k1_late`, `judge_duration_k1` and their `s1` counterparts. A new judgement restarts only its own timer. A skin must limit visibility using that timer: the last value remains until the next judgement in the channel. Signed milliseconds truncate toward zero; positive is EARLY, negative is LATE. Neither option is set for PGREAT or a displayed 0 ms. Before the first hit the timer is off and the number is unavailable.

```lua
-- Use the skin's own image ID. Scratch LATE, region 1.
{id = "judge-late", timer = 243, op = {1247}, loop = -1, dst = {
    {time = 0, x = 30, y = 290, w = 50, h = 20}, {time = 500}
}}
```

## Counts / プレイ・リザルト・コースリザルト

| Number | Property | Counts |
|---:|---|---|
| 534 | `totalearly_keys` | Key FAST |
| 535 | `totallate_keys` | Key SLOW |
| 536 | `totalearly_scratch` | Scratch FAST |
| 537 | `totallate_scratch` | Scratch SLOW |

Use `ref = 536` on a number for scratch FAST, for example. Totals follow the displayed score, not the skin region. In DP both sides count together; in BATTLE these are the primary player's counts, like 423/424. Course results sum the stages. The same rules as `totalearly` (423) and `totallate` (424) apply: GREAT through MISS, excluding PGREAT, using the score's sign before rounding (zero counts as early). Thus **534 + 536 = 423** and **535 + 537 = 424** for a played score, even if a judgement did not show an indicator.

The counts exist only for the current run. They reset on retry, are not stored in the score database and are unavailable in song selection. No chart, score or replay format changes are needed.

累計値は従来の 423 / 424 と同じ集計条件です。判定表示領域ごとではなく、表示中のスコア単位で集計します。DP は両側合計、BATTLE は 1P、コースリザルトはステージ合計です。データベースには保存しません。

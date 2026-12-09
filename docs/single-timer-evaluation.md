# タイマーを1フレームに1回だけ評価する

2026-11-27。採用した（速さの効果はほぼ無いが、評価の食い違いを防げる）。

## 何をするか

`SkinObject.prepareRegion`、`SkinSourceImage`、`SkinSourceImageSet` は、`timer.isOff(state)` のあとに `timer.get(state)` を呼んでいた。
タイマーがオンのとき、Luaのタイマー関数（`timer_observe_boolean` なら監視対象の関数 `f` も）が毎フレーム2回評価されていた。

`TimerProperty.getOrOff` を追加し、上の3か所で使う。戻り値はミリ秒で、オフのときは `Long.MIN_VALUE` である。
- 既定の実装は従来どおり `isOff` と `get` で2回評価する。
- Javaで実装された `timer_function`、`new_passive_timer` のタイマーは1回にする。
- `timer_observe_boolean` は既定では従来どおりオン時に2回評価する。`-Dbeatoraja.skin.shareObservedValues=true` を明示した場合だけ、共有対象の監視関数を1回にする。代入が無いことだけでは、呼び出し先の副作用や値の不変性は保証できないためである。
- 任意のLua関数のタイマーと、代入を含む `f` の `timer_observe_boolean` は、従来どおり2回評価する。

あわせて、Javaで実装されたタイマーの値は、Luaの数値オブジェクトに包まずにJavaへ渡す（`ProbeableTimer.micro`）。Luaから呼んだときの値は変わらない。

## 結果（ModernChic選曲画面、luajは単純な関数の高速化を含むjar、各1回）

| 項目 | 変更前 | 変更後 |
| --- | ---: | ---: |
| Lua時間/フレーム（平均） | 121.3 µs | 117.9 µs |
| Lua時間/フレーム（中央値） | 110.5 µs | 112.7 µs |
| `timer_observe_boolean` の呼び出し/フレーム | 326 | 313 |

選曲画面でタイマーがオンになっているオブジェクトは13個だけだった。差は実機のばらつきの範囲内である。
採用したのは、同じフレームの1回目と2回目の評価で結果が食い違い、オフ判定のあとに `Long.MIN_VALUE / 1000` を時刻として使う余地をなくせるためである。

## テスト

`SingleTimerEvaluationTest`（`./gradlew regressionSingleTimerEvaluationTest`）：評価の回数、従来の `isOff` + `get` との値の一致、受動タイマーと `timer_function` の値、`prepare` で1回だけ評価すること。

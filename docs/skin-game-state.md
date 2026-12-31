# Lua からゲーム情報を取得する

スキン API 2 の `main_state` にある読み取り専用の関数です。各関数名をヘッダーの `requires` または `optional` に指定できます。既存の数値 ID や `main_state.gauge()` も引き続き使えます。

~~~lua
local m = require("main_state")
local function lane_status()
    local lane = m.lane(1)
    if not lane or lane.judge == nil then return "—" end
    return string.format("%d / %d  %+.1f ms",
        lane.hit_count, lane.note_count, lane.last_timing)
end
~~~

描画時のコールバック内で呼び出してください。返されたテーブルは呼び出した時点のコピーです。画面が違う場合、初期化前、範囲外のレーンやバーの参照では nil を返します。番号は特記のない限り 1 始まりです。履歴は必要な件数だけ取得し、同じフレームの中で使い回せます。

## プレイと左右の区別

`play_context()` は変換前の譜面モード ID を `mode`、実際のモード ID を `lane_mode`、スクラッチを含むレーン数を `lane_count` に返します。`play_mode` は PLAY、REPLAY、PRACTICE など、`key_mode_convert` は OFF、SEVEN_TO_NINE、DOUBLE_MIRROR、BATTLE などの変換名です。DOUBLE_MIRROR はランチャーでは「DOUBLE BATTLE」と表示します（1人で両側をプレイ。BATTLE は 1P 対 2P）。

| 例 | side_count | player_count | battle | scores |
|---|---:|---:|---|---|
| 7KEYS | 1 | 1 | false | 1人分 |
| 14KEYS | 2 | 1 | false | 左右合算 |
| BATTLE | 2 | 2 | true | 左右別 |

- `side` は使用中のプレイサイド（1 または 2）、`independent_sides` はサイド別設定の有効状態です。SP のプレイサイドと、譜面内のレーンの左右は別々です。
- `sides[i]` は描画準備後に hispeed、lane_cover、bpm を返します。通常の DP では共通の描画設定を参照します。
- `scores[i]` は判定準備後に combo、exscore、past_notes、notes を返します。

## レーンと判定履歴

`lane(n)` は実際の譜面の先頭から数えます。14KEYS の 8 と 16 は各側のスクラッチです。

| フィールド | 意味 |
|---|---|
| side / offset | 譜面の左右とスキン用番号。スクラッチの offset は 0 |
| pressed / analog / holding | 押下中（自動押下を含む）、アナログ入力の有無、LN 処理中 |
| scratch / scratch_direction | スクラッチかどうか。割り当ての第1方向が +1、第2方向が −1、両方またはどちらも押していないときは 0 |
| note_count | 譜面上のノーツ数。CN、HCN では終点も数える |
| hit_count / miss_count | PGREAT〜GOOD の合計と BAD・見逃し POOR の合計。空 POOR はどちらにも含めない |
| judge / last_judge_time / last_timing | 最新の判定番号、曲内時刻、判定のズレ。判定前は nil |
| fast / slow / mean / stddev | PGREAT〜BAD の正・負の件数、平均、母標準偏差。ズレ 0 は平均と標準偏差にのみ含める |

`judge_history(limit)` は新しい順の配列です。既定は 16 件、上限は 256 件です。各要素は lane、side、judge、time、timing を持ちます。時刻とズレはミリ秒で、小数部分を含みます。ズレが正なら FAST、負なら SLOW です。見逃しや空 POOR の timing は精度の計算から除外してください。

判定番号は 0 PGREAT、1 GREAT、2 GOOD、3 BAD、4 見逃し POOR、5 空 POOR です。LR2 判定の地雷は 5 として記録します。履歴が一周してもレーン別の集計は残り、判定の再初期化で両方をリセットします。副判定は記録しません。

~~~lua
local function latest_for_side(side)
    for _, event in ipairs(m.judge_history(32) or {}) do
        if event.side == side then return event end
    end
end
~~~

## ゲージ

`gauge_info(player)` は type（本体のゲージ ID）、value、max、border、history を返します。引数の既定値は 1 です。BATTLE では、プレイ中もリザルトでも 2 で対戦相手のゲージを取得できます。リザルトの 1 は表示中のゲージ、2 は終了時のゲージです。history はそのゲージのサンプルを直近 256 点まで古い順に並べます。

### BATTLE の 2P のゲージと判定のズレ

JSON と Lua のスキンは、BATTLE のプレイ画面に 2P のゲージと判定のズレを表示できます。どちらも BATTLE 以外では表示しません。

- 2P のゲージは `gauge2P` に、`gauge` と同じ項目で指定します。リザルト画面でも使えます。
- hiterrorvisualizer と timingvisualizer は、`player = 2` で 2P の判定だけを表示します。省略時は 1 です。BATTLE の 1 は 1P の判定だけ、BATTLE 以外の 1 は全レーンの判定です。

~~~lua
skin.gauge = {id = "gauge", nodes = nodes}
skin.gauge2P = {id = "gauge2p", nodes = nodes}
skin.hiterrorvisualizer = {{id = "hiterror1p"}, {id = "hiterror2p", player = 2}}
skin.destination = {
    {id = "gauge", dst = {{x = 210, y = 30, w = 390, h = 30}}},
    {id = "gauge2p", dst = {{x = 680, y = 30, w = 390, h = 30}}}
}
~~~

- 以前の本体は `gauge2P` を読まず、`player` を無視して両方の判定を一つのバーに混ぜて表示します。必要なら `requires` に `play.player` を指定してください。

## 選曲

`select_context()` は現在のバー数 count、選択番号 index、位置 position（0 以上 1 未満）、ソート番号 sort、階層の表示文字列 directory、選択中のバー selected を返します。選択がなければ index と selected は nil です。

`select_bar(index)` は現在の並びで指定位置のバーを返します。先頭や末尾で折り返しません。読み込み済みのデータだけを使用します。

- 共通項目は type（SongBar など）、title、score、rival です。リプレイ対応バーでは replay が各スロットの有無を示します。
- 楽曲バーには artist、genre、level、difficulty、mode、notes、min_bpm、max_bpm、sha256 が加わります。未取得の項目は nil の場合があります。

## リザルト

`result_context(player)` は表示対象の current と previous、両方があれば exscore_diff を返します。引数の既定値は 1 です。BATTLE なら battle が true、player_count が 2 になります。タイミング集計があれば mean、stddev、timing_distribution も取得できます。分布のキーは 0 や負の値を含むミリ秒です。参照には `timing_distribution[-5]` のように時差を直接指定します。

選曲とリザルトのスコアには exscore、score、max_score、clear、notes、max_combo、min_bp、judges が入ります。score と max_score は使用中の採点方式の値です。`judges[0]` から `judges[5]` は各判定の fast と slow を返します。ここではスコア本体の集計に従い、ズレ 0 は fast に含まれます。

### 次に狙うランプ

選曲のバーのスコア（自己最高）には `next_clear`、`result_context()` には今回のプレイを含めた自己最高から求めた `next_clear` が入ります。決まりは[ゲージの進み具合の記録](gauge-progress.md#次に狙うランプ)を参照してください。

| 項目 | 内容 |
| --- | --- |
| clear | 狙うランプの番号（`score.clear` と同じ） |
| ready | true なら、対応するゲージを選んでいれば取れていた |
| unit | value、goal、rest の単位。HARD と EX HARD は `"notes"`、それ以外は `"percent"` |
| value | これまでの最高。到達ノーツ数、またはゲージの最終残量 |
| goal | value の目標。総ノーツ数、またはクリアに必要な残量 |
| rest | 目標までの残り（切り上げ） |
| rate | 近さ（0 から 1）。1 は ready のときだけ |

- 狙うランプがなければ `next_clear` 自体が nil です。記録がない譜面では clear だけがあり、value、rest、rate は nil です。
- スコアには、各ゲージの値を持つ `gauge_progress`（notes、assist_easy、easy、normal、hard、exhard、possible_clear）も入ります。自己最高では記録の値、リザルトの current では今回のプレイの値です。値がない項目は nil です。
- リザルトの next_clear は、コース、BATTLE、リプレイ、オートプレイでは nil です。

Lua を使わないスキンでは、同じ内容を次の番号と名前で参照できます。数値は、値がなければ表示されません。

| 種類 | 番号 | 名前 | 内容 |
| --- | --- | --- | --- |
| 数値 | 1165 | next_clear | 狙うランプの番号 |
| 数値 | 1166 | next_clear_value | これまでの最高 |
| 数値 | 1167 | next_clear_rest | 目標までの残り |
| 数値 | 1168 | next_clear_rate | 近さ（0 から 100） |
| 数値 | 1169 | reached_notes_hard | HARD ゲージで到達したノーツ数。リザルトでは今回の値 |
| 数値 | 1170 | reached_notes_exhard | EX HARD ゲージで到達したノーツ数。リザルトでは今回の値 |
| 画像の切り替え | 372 | next_clear | 狙うランプ（cleartype と同じ並び） |
| グラフ | 148 | next_clear_rate | 近さ（0 から 1）。値がなければ 0 |

~~~lua
local next = m.select_context().selected.score.next_clear
if next and next.ready then
    -- ゲージを変えるだけで取れる
elseif next and next.rest then
    -- あと next.rest ノーツ、または %
end
~~~

### BATTLE の 2P のリザルト

BATTLE のリザルトでは、`result_context(2)` と `gauge_info(2)` で 2P の結果を取得できます。BATTLE 以外では nil です。2P は自己ベストを記録しないので、previous と exscore_diff はありません。1P 側の値（mean、stddev、timing_distribution を含む）は 1P のレーンだけを数えます。

~~~lua
local function winner()
    local p1, p2 = m.result_context(), m.result_context(2)
    if not p1 or not p2 then return "" end
    local diff = p1.current.exscore - p2.current.exscore
    return diff > 0 and "1P WIN" or diff < 0 and "2P WIN" or "DRAW"
end
~~~

JSON と Lua の gaugegraph、judgegraph、timingdistributiongraph に `player = 2` を指定すると、2P のグラフになります。省略時は 1 です。2P のグラフは BATTLE 以外では表示しません。

~~~lua
skin.gaugegraph = {{id = "gauge1p"}, {id = "gauge2p", player = 2}}
~~~

- gaugegraph と timingdistributiongraph の 2P は、リザルト画面だけで表示します。ゲージの種類や採点方式の切り替え（F7 など）は 1P だけに効きます。
- judgegraph の `player` は判定の内訳（type 1 と 2）に効き、プレイ画面でも使えます。type 0 は譜面のノーツ分布なので、どちらを指定しても同じ内容です。
- 以前の本体は `player` を無視して 1P のグラフを描き、`result_context(2)` にも 1P の値を返します。必要なら `requires` に `result.player` を指定してください。

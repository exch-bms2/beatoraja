# スキン設定と動的リスト

JSON と Lua の API 2 で使えます。[既定キーコンフィグ](../skin/default/keyconfig/keyconfigmain.lua) に全機能の使用例があります。LR2 CSV の仕様は変わりません。

## 設定の宣言

Lua のヘッダーに以下の項目を置きます。JSON でも同じフィールド名です。

~~~lua
apiVersion = 2,
requires = {"setting_id", "setting_color", "setting_string", "visible_when", "preset"},
property = {{id="layout", name="表示", item={
    {id="controller", name="コントローラー", op=901},
    {id="list", name="一覧", op=900}
}}},
number = {{id="rows", name="一覧の行数", min=12, max=20, def=16,
           visibleWhen={layout="list"}}},
setting = {
    {id="accent", name="アクセント色", type="color", def="#E9B98F"},
    {id="title", name="見出し", type="string", def="キーコンフィグ"}
},
preset = {{id="compact", name="コンパクト一覧",
           values={layout="list", rows=20, accent="#92D9CC"}}}
~~~

- 保存キーは property、number、filepath で `id`、数値 ID を持つ offset で `saveId` です。省略時は従来の `name` です。設定とプリセットには重複しないキーを指定します。
- 既存スキンは表示名を変えずに ID を追加すると、保存済みの表示名から移行できます。ID と表示名が両方保存されていれば ID が優先です。選択肢にも項目内で一意の ID を付けると、移行後は表示名や op を変えても選択が復元されます。
- `visibleWhen` はすべての条件が一致したときに項目を表示します。比較には選択肢 ID（省略時は op）、数値、色、文字列を使えます。非表示の値も保持されます。
- プリセットは指定した値だけを更新します。ファイルとオフセットの変更には対応していません。上の例では見出しが残ります。
- 色は `#RRGGBB` または `#RRGGBBAA` です。ランチャーではカラーピッカーを使います。ゲーム内は左右で候補色を選択でき、値の中央をクリックすると色コードや文字列を入力できます。独自の設定画面では text の ref 110〜119 を使用してください。

Lua 本体では `skin_config.choice.layout` が選択肢 ID、`skin_config.option.layout` が op です。ほかの値は `skin_config.number.rows`、`skin_config.color.accent`、`skin_config.string.title` で取得できます。ヘッダー読み込み時は skin_config がない場合があります。JSON 本体では color の `setting` に色の ID、text の `setting` に文字列の ID を指定します。

## キーコンフィグの一覧

`requires` に `keyconfig.list` を追加します。以下はフォント 0 を定義済みのスキンで、対象名をクリックして選択する例です。

~~~lua
skin.text = {{id="label", font=0, size=16, ref="$item.name"}}
skin.rowTemplate = {{id="row", destination={
    {id="label", action="select", dst={{x=4, y=2, w=160, h=20}}}
}}}
skin.list = {{id="keys", source="keyconfig.keys", template="row",
              x=24, y=580, rowHeight=24, visibleRows=20, scroll=true}}
skin.destination = {{id="keys", op={900}}}
~~~

- 一覧 ID の destination が描画順と共通 op を決めます。先頭行の原点は list の x、y です。テンプレートの座標は各行の原点からの相対値で、次の行は rowHeight だけ下がります。
- visibleRows は 1〜64 です。存在しない行は描画されません。scroll は既定で有効で、カーソルに追従し、ホイールで選択を動かします。false にすると先頭からの固定表示です。
- text.ref は `$item.name`、`$item.keyboard`、`$item.controller1`、`$item.controller2`、`$item.midi` に対応します。
- 行内の destination に指定する action は `select` またはデバイス名（keyboard、controller1、controller2、midi）です。デバイス名を指定するとその入力を待ちます。
- 行内の when は `selected`、`waiting`、`even`、`odd` です。偶奇は先頭を 1 とする対象の通し番号で判定します。

## 選曲バーとランキングの一覧

同じ `list` と `rowTemplate` で、選曲バーと IR ランキングも表示できます。`requires` に `list.select` または `list.ranking` を追加し、`source` でデータを選びます。次の例は、選択中の曲を中央の行に固定した選曲バーです。フォント 0、画像 lamp0〜lamp10、数字画像 num は定義済みとします。

~~~lua
skin.text = {{id="title", font=0, size=20, ref="$item.title"}}
skin.value = {{id="level", src="num", x=0, y=0, w=240, h=24, divx=10, digit=2, ref="$item.level"}}
skin.imageset = {{id="lamp", ref="$item.clear", images={
    "lamp0","lamp1","lamp2","lamp3","lamp4","lamp5","lamp6","lamp7","lamp8","lamp9","lamp10"}}}
skin.shape = {
    {id="row", type="rect", color="#26222B"},
    {id="cursor", type="rect", color="#E9B98F40"}
}
skin.rowTemplate = {{id="bar", destination={
    {id="row", action="open", dst={{w=500, h=30}}},
    {id="lamp", dst={{x=4, y=4, w=8, h=22}}},
    {id="level", when="song", dst={{x=20, y=4, w=16, h=22}}},
    {id="title", dst={{x=64, y=5, w=420, h=20}}},
    {id="cursor", when="selected", dst={{w=500, h=30}}}
}}}
skin.list = {{id="bars", source="select.bars", template="bar",
              x=0, y=320, rowHeight=32, visibleRows=11, cursorRow=6, wrap=true}}
skin.group = {{id="panel", clip=true, children={"bars"}}}
skin.destination = {
    {id="bars"},
    {id="panel", dst={{x=700, y=180, w=500, h=352}}}
}
~~~

| source | 使える画面 | 内容 |
|---|---|---|
| keyconfig.keys | キーコンフィグ | 上の「キーコンフィグの一覧」を参照 |
| select.bars | 選曲 | 今開いているフォルダのバー |
| ranking | 選曲、リザルト、コースリザルト | 表示中の曲・コースの IR ランキング |

- **値の指定**: text、value、imageset の `ref` に `$item.項目名` を書きます。数値の項目は text にも使えます。値がない行では、文字は空、数字と imageset は非表示になります。`index` は 1 から始まる通し番号で、どの source でも使えます。
- **グループ**: 一覧の ID を `group.children` に入れると、すべての行がグループの移動や変形、切り抜きに従います。座標はグループの左下が基準です。
- **カーソル行の固定**: `cursorRow` は選択中の項目を置く行で、一番上が 1 です。省略すると、選択が範囲外に出る分だけスクロールします。`wrap = true` で一覧の端と端をつなげます。項目が行数より少ないときは同じ項目を繰り返して表示し、`when = "selected"` はカーソルの行だけに反応します。どちらも select.bars 専用で、wrap には cursorRow が必要です。
- **行送りの補間**: `requires` に `list.motion` を追加し、`duration` に時間（ミリ秒、10000 まで）を指定すると、行がなめらかに流れます。例: `duration=150, easing="easeOutCubic"`。`easing` の既定は easeOutCubic です。keyconfig.keys を含むどの source でも使えます。
  - 選択や操作の対象は従来どおりすぐに切り替わり、表示だけが追いかけます。`when = "selected"` の部品は、選択した行と一緒に流れてきます。位置を動かしたくないカーソル枠は、一覧の外に別の部品として置いてください。
  - 流れている間は、はみ出す行を一覧の上端と下端で切り抜きます。角度の付いたグループの中では切り抜けないので、グループのマスクを使ってください。
  - 一度に `visibleRows` 行を超えて移動したときは、最後の 1 画面分だけ流れます。フォルダの移動や一覧の読み込み直しでは流れません。
  - `duration` を省略すると、行はすぐに切り替わります。

### select.bars

| 種類 | 名前 |
|---|---|
| 文字 | title、artist、genre |
| 数値 | kind、level、difficulty、mode、notes、min_bpm、max_bpm、clear、exscore、max_combo、min_bp、rival_clear、rival_exscore |
| when | selected、song、folder、course、missing（未所持）、played（スコアあり）、even、odd |
| action | select、open、back |

- kind は従来の songlist と同じ番号です。0 は曲、1 はフォルダ、2 は難易度表など、3 はコース、4 は未所持、5 はコマンド、6 は検索です。
- clear と rival_clear はクリアランプの番号です。フォルダでは中の曲のうち最も低いランプになります。
- action の `select` はカーソルを移動し、選択中の行では開きます。`open` は移動と同時に開きます。曲とコースではプレイを開始します。`back` は一つ上の階層に戻ります。
- ホイールは画面全体で選択を動かす従来の動作のままです。

### ranking

| 種類 | 名前 |
|---|---|
| 文字 | name |
| 数値 | rank、exscore、diff_exscore（自己ベストとの EXSCORE の差）、clear、player_type（0 は一般、1 は自分、2 はライバル）、notes、max_combo、min_bp |
| when | you、rival、other（ライバルを含む自分以外）、even、odd |

- diff_exscore は、その行のスコアが自己ベストより高いと正、低いと負です。リザルトでは今回のスコアも自己ベストに含めます。自分のスコアがなければ値なしです。

選曲では一覧の上で、リザルトでは画面のどこでも、ホイールを回すとスクロールします。位置は従来のランキング表示（ranking_exscore1 など）やスライダー（ranking_position）と共有します。スライダーは、最後の行が一番下に来た位置で終端に着きます。`scroll = false` では常に 1 位から表示します。

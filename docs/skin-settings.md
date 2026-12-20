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

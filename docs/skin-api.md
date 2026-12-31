# スキン API 第2世代

[設定と動的リスト](skin-settings.md) では `setting_id`、`setting_color`、`setting_string`、`visible_when`、`preset`、`keyconfig.list` の宣言と使用例を説明します。

## 互換性の宣言

JSON と Lua のヘッダーで、スキンが必要とする機能を指定できます。次の例は Lua 用です。

```lua
local header = {
    type = 8, name = "Key layout", w = 1280, h = 720,
    apiVersion = 2,
    requires = {"named_ref", "keyconfig.per_key"},
    optional = {"property_probe"}
}
```

- `apiVersion` は必要な仕様の世代です。省略時は 1 です。現在は 1 と 2 を読み込みます。
- `requires` の機能が一つでも足りない場合や、世代が範囲外の場合、読み込みを中止してログにパスと理由を出します。ヘッダーに書くとスキン一覧の走査時にも判定できます。
- `optional` は任意機能の宣言です。スキン側で利用可否を確認し、代替表示を用意してください。
- 旧バージョンの本体がこの宣言を解釈できる保証はありません。Lua で旧版にも対応する場合は、まずグローバルの `skin_api` が存在するかを確認してください。
- LR2 CSV の構文と ID は従来どおりです。

```lua
local version = skin_api and skin_api.version() or 1
local named = skin_api and skin_api.supports("named_ref")
local modeText = {id = "mode", font = 0, size = 18, ref = named and "keyconfig_mode" or 3100}
```

`skin_api` はヘッダー走査時にも使えます。同じテーブルを `require("skin_api")` でも取得できます。

| 機能名 | 内容 |
|---|---|
| named_ref | オブジェクトの名前付き参照 |
| named_event | イベント名を act と event_exec で使用 |
| property_probe | main_state の has_* による登録確認 |
| keyconfig.per_key | [キー単位の参照と操作](keyconfig-skin.md) |
| shape / color | 図形と名前付きカラー |
| group / easing | 相対配置、透明度、表示条件、補間 |
| group.nested / group.transform / group.clip | [グループの入れ子、拡大縮小と回転、切り抜きの継承](skin-ui.md#グループの変形と切り抜き) |
| group.layout | 子を縦横に並べる [自動レイアウト](skin-ui.md#グループの自動レイアウト) |
| group.layout.motion | 自動レイアウトの duration と easing |
| pointer / ninepatch | マウスイベント、クリック領域、9 スライス |
| anchor | 画面比率に追従する配置と余白 |
| mask / shader / composite | 幾何・画像マスク、組み込みシェーダー、描画合成 |
| effect.layer | 文字・9 スライス・グループ全体への mask、shader、composite |
| play_context / lane / judge_history | プレイ状態、レーン別集計、直近の判定 |
| play.player | BATTLE の 2P の[ゲージと判定のズレ](skin-game-state.md#battle-の-2p-のゲージと判定のズレ) |
| gauge_info | プレイ・リザルトのゲージと履歴 |
| list.select / list.ranking | [選曲バーとランキングの一覧](skin-settings.md#選曲バーとランキングの一覧) |
| list.motion | 一覧の行送りの duration と easing |
| select_context / select_bar | 選曲カーソルとバー |
| result_context | 表示中のリザルトと前回ベスト |
| next_clear | [次に狙うランプ](skin-game-state.md#次に狙うランプ)とゲージの進み具合 |
| result.player | BATTLE の 2P の[リザルトとグラフ](skin-game-state.md#battle-の-2p-のリザルト) |

詳細は [描画とマウス操作](skin-ui.md) と [ゲーム情報の取得](skin-game-state.md) を参照してください。

## サンプルスキン

[選曲画面のサンプル](../skin/default/select/selectmain.lua) は、これらの機能を組み合わせた実例です。スキン設定で選曲の
「beatoraja sample select (lua)」を選ぶと使えます。別のスキンを作るときは、`skin/default/select` の
select.luaskin、selectmain.lua、panel.png を `skin` の下の新しいフォルダに写し、name と、フォントと lamp.png のパスを変えてください。

| 見たい使い方 | selectmain.lua の部品 |
|---|---|
| カーソル行を固定した選曲バーと行送りの補間 | right、bars、cursor |
| 上のカードの伸び縮みに合わせて下のカードが動く並び | left、song、score、ranking |
| 文字の長さに合わせて伸びる角丸のボタン | chip、rounded |
| IR ランキングの一覧 | ranking、players |
| 画面比率に追従する配置 | left、right、tools の anchor |
| ジャケットの角丸 | cover の mask |
| クリックで開くオプション画面 | panel、dim |
| 色と動きの時間をスキン設定で変える | header の setting と number |

## 名前と ID の一覧

JDK 17 で `./gradlew skinApiCatalog` を実行すると、登録の検証後に
`build-gradle/reports/skin-api/catalog.tsv` を生成します。
列は API 世代、種類、ID、名前、登録方法です。名前は大文字と小文字を区別します。
`primary` は Factory や連番定義の名前、`alias` は定数や互換名などから付けた別名、
`name-only` は数値 ID を持たない名前です。個別のスキンが定義するカスタム ID は含みません。
同じ ID でも種類や画面により意味が変わります。例えば IMAGE_INDEX 386〜388 は
スキン設定では 24 鍵系の選択状態、選曲とリザルトではランキングの 7〜9 行目のプレイヤー種別です。

| 参照先 | 種類 | 例 |
|---|---|---|
| destination.op | OPTION | `{"keyconfig_waiting_input", "!keyconfig_shortcut_editor"}` |
| text.ref | TEXT | `"keyconfig_mode"` |
| value.ref | NUMBER | `"score"` |
| floatvalue.ref | FLOAT、次に RATE | `"perfect_rate"` |
| image.ref、imageset.ref | IMAGE_INDEX | `"keyconfig_mode"` |
| slider.type、graph.type | RATE。isRefNum が true なら NUMBER | `"music_progress"` |
| image.act、imageset.act | EVENT | `"keyconfig_assign"` |
| timer | TIMER | `"timer_ready"` |
| destination.offset、offsets の各要素 | OFFSET | `"offset_all"` |

表の例は Lua 表記です。JSON の配列は角括弧で囲みます。従来の数値指定も使用できます。
`ref` の未知の名前は読み込みエラーになります。関数・スクリプトも指定できる
`act` や `op` では、登録名を先に検索し、該当しない文字列は従来のスクリプトとして解釈します。

## Lua からの照会と操作

```lua
local state = require("main_state")
if state.has_event and state.has_event("keyconfig_cursor") then
    state.event_exec("keyconfig_cursor", -1)
end
```

`has_option`、`has_number`、`has_float_number`、`has_text`、`has_event_index`、
`has_timer`、`has_offset`、`has_event` は名前または数値で照会できます。
値の取得やイベントの実行は行いません。現在の画面での値や動作までは保証しません。
数値のオフセットは利用できる枠（0〜199）、カスタムタイマー・イベントは
現在のスキンに登録された ID が対象です。読み込み中はまだ登録されていない場合があります。

`event_exec` は act と同じ組み込み処理へ引数を最大 2 個渡し、省略時は 0 を渡します。
true は処理への引き渡しを表します。未登録、プレビューによる書き込み禁止、
外部アプリを開く操作（17、210、212、213）の場合は false を返します。
これらの外部操作にはクリック用の act を使います。
同じカスタムイベントの実行中に再びそのイベントを呼び出しても、処理は再入しません。
タイマーの読み取りには名前も使えます。書き込みは従来どおりカスタムタイマー ID のみです。

## 開発時の検証

JDK 17 で次のコマンドを実行します。

```sh
./gradlew validateSkins
```

`SkinConfig.Default` に登録された 13 種と選曲画面のサンプルを既定の設定で読み込みます。実際の JSON と Lua のローダーを使い、
条件分岐やファイルの展開後、描画リソースを作る前の定義を検証します。問題があると、対象ファイルと
`destination[12] (keys).id: unknown object` のような配列位置（0 始まり）・ID・理由を表示します。

- 描画オブジェクトの ID 重複、参照先がない画像・フォント・描画先
- 解像度、画像の分割数、アニメーションの時刻順、通常の描画先の空の dst
- OPTION、数値・文字列などの参照、イベント ID、カスタムタイマーとカスタムイベントの範囲・重複
- 未知のフィールドは警告。コメント用の comment は除外

本体の JVM に `-Dbeatoraja.skin.validate=true` を指定すると、通常の読み込みでも検証結果をログに出します。
検証による警告だけで通常の読み込みを止めることはありません。[プレビューの再読み込み](skin-preview.md) では、
定義のエラーや使用画像の読み込み失敗を検出すると更新を中止します。

一括検証では全オプションの組み合わせ、画像やフォントの実データ、各画面でのイベントの有効性、
実行時の Lua 関数や表示位置までは確認しません。スキン選択画面のプレビューでも確認してください。

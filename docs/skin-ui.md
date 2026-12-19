# JSON・Lua スキンの描画とマウス操作

[スキン API](skin-api.md) の `apiVersion = 2` で使える拡張です。必要な機能をヘッダーの
`requires` に列挙します。以下は Lua で書いた例です。JSON ではリストに配列を使います。
LR2 CSV の構文は変更していません。

## 使用例

キーコンフィグで、上半円をクリックすると割り当てを開始する例です。
`destination` の子は親の左下からの相対座標で配置します。

```lua
local header = {
    type = 8, name = "Disc", w = 1280, h = 720, apiVersion = 2,
    requires = {"shape", "color", "group", "easing", "pointer", "named_event"}
}
if not skin_config then return header end
local skin = header
skin.color = {
    {id = "face", value = "#3B2F29"},
    {id = "accent", value = "#E9B98F"}
}
skin.group = {{id = "deck", children = {"forward", "hub"}}}
skin.shape = {
    {id = "forward", type = "arc", startAngle = 0, sweep = 180,
     color = "face", borderColor = "accent", borderWidth = 4,
     onClick = "keyconfig_assign"},
    {id = "hub", type = "circle", color = "accent"}
}
skin.destination = {
    {id = "deck", loop = 200, dst = {
        {time = 0, x = 100, y = 180, a = 0},
        {time = 200, x = 100, y = 200, a = 255, easing = "easeOutCubic"}
    }},
    {id = "forward", dst = {{x = 0, y = 0, w = 160, h = 160}}},
    {id = "hub", dst = {{x = 74, y = 74, w = 12, h = 12}}}
}
return skin
```

## 図形と色

`shape` に定義した図形は画像と同じように `destination.id` で参照します。
色は `#RRGGBB`、`#RRGGBBAA`、または `skin.color` で定義した名前です。
枠は `borderWidth` と `borderColor` で指定します。

| type | 形状と追加指定 |
|---|---|
| rect | 矩形。`radius` を指定すると角を丸める |
| roundrect | 角丸矩形。既定の半径は 8 |
| circle / ellipse | 短辺に合わせた円 / 領域に合わせた楕円 |
| arc | 扇形。右を 0 度、反時計回りを正とする `startAngle` と `sweep`。負の角度で時計回り。枠は外周のみ |
| line | 細い矩形。幅・高さと `angle` で線を配置 |
| polygon | `points = {0,0, 1,0, 0.5,1}` のように左下を原点とする 0〜1 の座標対を指定。塗りつぶしのみ |
| gradient | 下端の `color` から上端の `endColor` へ変化する矩形 |

図形は読み込み時に描画サイズに応じてラスタライズします（各辺最大 2048）。
同じ ID・生成サイズのテクスチャを共有します。縦横比をアニメーションで変えると図形も伸縮します。

`dst` の各フレームにも `color` を指定できます。従来の r・g・b に優先し、明示した a は色のアルファに優先します。
画像や図形の色に乗算されるため、元の色で描く場合は白を指定するか、フレームの色を省略します。

## グループとアニメーション

- `group.children` には描画オブジェクトの ID を列挙します。同じ ID を使うすべての配置が対象です。
- 親の `destination` は 1 件です。親の移動、透明度の乗算、表示条件、タイマーを子に適用します。子の描画順は元の `destination` 順です。
- 親の移動に合わせて子のクリック領域も移動します。親の拡大縮小・回転・クリッピングの継承、入れ子、複数親は未対応です。
- `easing` は直前のフレームから指定したフレームまでの補間です。
  `linear`、`easeInQuad`、`easeOutQuad`、`easeInOutQuad`、
  `easeInCubic`、`easeOutCubic`、`easeInOutCubic` を使えます。
  Quad は末尾を省略できます。Cubic の部分は Quart、Sine、Expo、Back、Elastic、Bounce にも変更できます。
  任意の曲線は `cubicBezier(0.25,0.1,0.25,1)` のように指定し、制御点の x は 0〜1 に収めます。従来の `acc` との混在は避けてください。

## 9 スライス

画像に `ninepatch` を追加します。順序は左・上・右・下、単位は元画像のピクセルです。

```lua
{id = "panel", src = "ui", x = 0, y = 0, w = 64, h = 64, ninepatch = {12, 12, 12, 12}}
```

四隅を保ち、辺と中央を伸ばします。中央には最低 1 ピクセル必要です。描画先が枠より小さい場合は
枠も縮小します。回転中は通常の画像描画に戻ります。

## マウス操作

`image`、`shape` または個別の `destination` にイベントを指定します。配置側の指定を優先します。
イベント名・数値 ID・Lua 関数は従来の `act` と同様に指定できます。

| イベント | 発火条件 | 引数 |
|---|---|---|
| onClick / onRightClick | 左 / 右ボタンを領域内で押して同じ領域内で離す | 1 / -1、0 |
| onDoubleClick | 同じ対象で 350 ms 以内に 2 回目の左クリック。初回は onClick | 1、0 |
| onPress / onRelease | 押下 / 解放。領域外での解放も通知 | 画面上の x、y |
| onDrag | 押下中に移動。領域外でも元の対象に通知 | 画面上の x、y |
| onMouseEnter / onMouseLeave | ポインターが領域に入る / 出る | 画面上の x、y |
| onWheel | 対象上でホイールを回す。画面側のスクロールは消費 | スクロール量、0 |
| onFocus / onBlur | マウス押下で対象を取得 / 他の対象や余白を押す、または非表示になる | 画面上の x、y |

`hitRect = {x = -4, y = -4, w = 108, h = 48}` は描画領域の左下に対する相対矩形です。
`hitShape` は rect、circle、ellipse を指定できます。未指定時は円・楕円・扇形・多角形の図形に合わせて判定します。
角丸は矩形判定です。回転は判定に反映しません。`mouseRect` は従来のホバー時表示用です。

従来の `act` と `click` は押下時に動作します。同じボタンに新しい押下・クリック操作も設定すると新しい操作を優先します。
`act` と `onWheel` は併用できます。フォーカスはマウス用で、キーボードの Tab 移動は行いません。

実用例は [キーコンフィグの皿](../skin/default/keyconfig/keyconfigmain.lua) と
[スキン設定の見出し・スキン切り替え](../skin/default/skinselect/skinselectmain.lua) を参照してください。

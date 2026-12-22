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
- 親の移動に合わせて子のクリック領域も移動します。入れ子、拡大縮小、回転、切り抜きは [グループの変形と切り抜き](#グループの変形と切り抜き) を参照してください。一つの部品を複数の親に入れることはできません。
- `easing` は直前のフレームから指定したフレームまでの補間です。
  `linear`、`easeInQuad`、`easeOutQuad`、`easeInOutQuad`、
  `easeInCubic`、`easeOutCubic`、`easeInOutCubic` を使えます。
  Quad は末尾を省略できます。Cubic の部分は Quart、Sine、Expo、Back、Elastic、Bounce にも変更できます。
  任意の曲線は `cubicBezier(0.25,0.1,0.25,1)` のように指定し、制御点の x は 0〜1 に収めます。従来の `acc` との混在は避けてください。

## グループの変形と切り抜き

`requires` に使用する機能を追加します。次の例は、中央から開くパネルの中で、文字盤だけが回り続けます。

~~~lua
local skin = {
    type = 8, name = "Panel", w = 1280, h = 720, apiVersion = 2,
    requires = {"shape", "group", "easing", "group.nested", "group.transform", "group.clip"}
}
if not skin_config then return skin end
skin.shape = {
    {id = "back", type = "rect", color = "#3B2F29"},
    {id = "hand", type = "rect", color = "#E9B98F"}
}
skin.group = {
    {id = "panel", clip = true, children = {"back", "dial"}},
    {id = "dial", children = {"hand"}}
}
skin.destination = {
    {id = "panel", loop = 300, dst = {
        {time = 0, x = 440, y = 210, w = 400, h = 300, scale = 0.5, a = 0},
        {time = 300, scale = 1, a = 255, easing = "easeOutCubic"}
    }},
    {id = "dial", dst = {
        {time = 0, x = 100, y = 50, w = 200, h = 200, angle = 0},
        {time = 4000, angle = -360}
    }},
    {id = "back", dst = {{x = 0, y = 0, w = 400, h = 300}}},
    {id = "hand", dst = {{x = 96, y = 100, w = 8, h = 90}}}
}
return skin
~~~

- **入れ子**（group.nested）: `children` に別のグループの ID を書けます。子の座標は直接の親の左下が基準です。移動、透明度、表示条件、アンカーは外側から順に引き継ぎます。循環する指定はエラーになります。アンカーは一番外側のグループにだけ指定できます。
- **拡大縮小と回転**（group.transform）: グループの `dst` に `scale`（1 が等倍）、または `scaleX` と `scaleY` を指定します。省略したフレームは直前の値を引き継ぎます。負の値で反転し、0 では子も含めて非表示になります。回転は従来の `angle` で、反時計回りが正です。軸は destination の `center`（テンキー配置、既定は中央）とグループの w、h で決まります。w と h だけを変えても子は拡大縮小しません。
- **切り抜き**（group.clip）: `clip = true` で、子をグループの w、h の範囲に切り抜きます。別の範囲にする場合は代わりに `dst` の `clip_x`、`clip_y`、`clip_w`、`clip_h` を使います。座標は x、y と同じ基準です。入れ子では共通部分だけを表示し、範囲の幅か高さが 0 になると子を非表示にします。
- 文字、数値、9 スライス、マスクなど、種類を問わず子の描画に反映します。クリック領域と `mouseRect` も変形に追従し、切り抜かれた部分は反応しません。イベントに渡す x、y は従来どおり画面上の座標です。
- 切り抜き範囲は画面に平行な矩形です。90 度単位で固定した回転とは併用できますが、斜めの回転や回転アニメーションをするグループの内側（そのグループ自身を含む）で切り抜きを指定するとエラーになります。上の例のように、切り抜くグループの内側で回すことはできます。
- 拡大縮小したグループの中の入力欄は、位置と大きさは追従しますが、編集中の文字の大きさは変わりません。
- 変形の異なるグループを切り替えるたびに描画命令が増えます。同じグループの子は `destination` で続けて並べてください。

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

## グループの自動レイアウト

`requires` に `group.layout` を追加し、グループに `layout` を指定すると、子を横（row）または縦（column）に順番に並べます。非表示の子の分は詰め、文字の長さに合わせてグループを伸ばせます。次の例は、長い曲名を折り返し、その下にタグを並べるカードです。タグは曲を選んでいるときだけ表示します。フォント 0 は定義済みとします。

~~~lua
skin.requires = {"shape", "group", "group.nested", "group.layout"}
skin.shape = {
    {id="back", type="gradient", color="#625390", endColor="#3A3346"},
    {id="tag", type="rect", color="#50596A"}
}
skin.text = {
    {id="title", font=0, size=34, ref="title", wrapping=true},
    {id="genre", font=0, size=20, ref="genre"}
}
skin.group = {
    {id="card", children={"back", "title", "chip"}, layout={
        type="column", gap=14, fit="height", padding={left=24, right=24, top=24, bottom=24}}},
    {id="chip", children={"tag", "genre"}, layout={
        type="row", fit="both", padding={left=14, right=14, top=8, bottom=8}}}
}
skin.destination = {
    {id="card", dst={{x=60, y=620, w=560}}},
    {id="back", fill=true, dst={{w=560, h=200}}},
    {id="title", dst={{w=512, h=34}}},
    {id="chip", op={2}, dst={{}}},
    {id="tag", fill=true, dst={{w=1, h=1}}},
    {id="genre", autoWidth=true, dst={{h=20}}}
}
~~~

`layout` の項目は次のとおりです。

| 項目 | 内容 | 既定 |
|---|---|---|
| type | row は左から右、column は上から下 | row |
| gap | 子と子の間隔 | 0 |
| padding | グループの内側の余白。left、right、top、bottom | 0 |
| justify | 並べる方向の位置。start（左または上）、center、end（右または下）、between（両端に寄せて均等に空ける） | start |
| align | 並べる方向と直角の位置。start（左または上）、center、end（右または下） | start |
| fit | 中身に合わせて伸ばす辺。none、width、height、both | none |
| duration | 並びが変わったときに移動する時間（ミリ秒、10000 まで）。`requires` に `group.layout.motion` が必要 | 0（即時） |
| easing | 移動の補間 | easeOutCubic |

- **順番と位置**: 並ぶ順は `children` の順、重なりの順は従来どおり `destination` の順です。子の `x` と `y` は並べた位置からの移動量になります。
- **伸びる向き**: `fit` の辺は、`dst` の w、h を最小値として中身に合わせます。justify と align が start なら左上、center なら中央、end なら右下の位置を保ったまま伸びます。アンカーを付けたグループは、伸びてもアンカーと余白の位置を保ちます。
- **非表示の子**: 表示条件、タイマー、空の文字、値のない数字、画像のない部品は、その分の幅と間隔を詰めます。`fit` を指定した入れ子のグループは、並べる子が全部消えると背景も含めて消えます。`mouseRect` で消えている部品の場所は詰めません。
- **背景**: `fill = true` を付けた shape と image は、並びには加わらず、余白を含むグループ全体に広がります。その `dst` の w、h は図形の画像を作る大きさとして使います。伸ばしても角が崩れないようにするには、9 スライスの画像か、グループの roundrect マスクを使ってください。
- **文字の幅**: 文字に `autoWidth = true` を付けると、実際の文字の幅を使います。`dst` の w は上限で、超えた分は `overflow` の指定に従います。w を省略すると上限はありません。`value` に付けると、表示している桁だけの幅になります。
- **折り返し**: `wrapping = true` の文字は、行数分の高さを使います。`dst` の h は 1 行分です。空白がない文は文字の途中でも折り返します。行頭の句読点などの調整はありません。
- **動き**: 子の w、h をアニメーションさせると、後ろの子も一緒に動きます。`duration` を指定すると、部品の増減や文字の長さの変化で動く分を、今見えている位置からなめらかに移します。`fit` で変わるグループと背景の大きさも一緒に動きます。現れる部品はその場でフェードインし、消える部品と文字の内容はすぐに切り替わります。グループ自体が現れるときは動きません。入れ子のグループは、外側と内側に同じ `duration` と `easing` を指定すると、端がずれずに動きます。子のグループの拡大縮小と回転は、並べる大きさには影響しません。
- 入れ子のグループには、w と h または `fit` が必要です。`list` を並びに入れるときは、大きさを指定した別のグループに入れてください。

## 画面比率に追従する配置と画像効果

Lua と JSON で同じフィールドを使えます。次の例は右上にグラデーションの円を表示します。
背景に重なる部分はスクリーン合成で明るくなります。画面の縁からの距離は、共通の余白 16 と個別の余白 8 を足した 24 です。

~~~lua
local skin = {
    type = 8, name = "Corner light", w = 1280, h = 720, apiVersion = 2,
    requires = {"shape", "anchor", "mask", "shader", "composite"},
    safeArea = {left = 16, right = 16, top = 16, bottom = 16}
}
if not skin_config then return skin end
skin.shape = {
    {id = "light", type = "gradient", color = "#F3AD78", endColor = "#625390"}
}
skin.destination = {
    {id = "light", anchor = "top-right", margin = {right = 8, top = 8},
     mask = "circle", shader = "grayscale", strength = 0.25, composite = "screen",
     dst = {{w = 96, h = 96}}}
}
return skin
~~~

### アンカー

`destination.anchor` は部品と画面のどの点を合わせるかを指定します。省略した部品は従来の座標変換を使います。

| 左 | 中央 | 右 |
|---|---|---|
| top-left | top | top-right |
| left | center | right |
| bottom-left | bottom | bottom-right |

- `dst.x`、`dst.y` はアンカーからの移動量です。右と上が正です。
- `safeArea` はスキン共通、`margin` は部品ごとの余白です。左下を原点とするスキンの単位で、left、bottom、right、top を指定します。省略した辺は 0 です。
- `fit` は既定で true です。描画先の幅と高さから小さい方の拡大率を選び、ウィンドウのリサイズやプレビューのサイズ変更に合わせて配置と寸法を計算します。false では従来どおり縦横を別々に拡大します。
- グループは親にアンカーを付け、親の dst に幅と高さを指定してください。子の配置は親の左下が基準です。子には個別のアンカーを指定できません。
- 文字の形と揃え、クリップ、マウスの判定領域にも配置を反映します。部品を順番に並べる方法は [グループの自動レイアウト](#グループの自動レイアウト) を参照してください。画面の空きに応じた並べ替えはスキン側で行います。

### マスク

image、imageset、shape、text、グループの destination に指定します。マスクは部品の描画領域に合わせます。文字、9 スライス、グループでの動作は [文字・9 スライス・グループへの効果](#文字9-スライスグループへの効果) を参照してください。

| mask | 内容 |
|---|---|
| circle | 短辺を直径とする円 |
| ellipse | 幅と高さに合わせた楕円 |
| roundrect | 角丸。maskRadius は短辺に対する半径の割合で 0〜0.5、既定 0.15 |
| alpha | maskSource で指定した静止画像全体のアルファ値 |

`invertMask = true` で部品内のマスクを反転します。幾何マスクは回転前の矩形を基準にクリック領域も制限します。画像のアルファ値は描画にのみ使用します。必要に応じて hitShape や hitRect を指定してください。

~~~json
{
  "source": [{"id":"cutout","path":"mask.png"},{"id":"photo","path":"photo.png"}],
  "image": [{"id":"jacket","src":"photo","x":0,"y":0,"w":256,"h":256}],
  "destination": [{
    "id":"jacket","mask":"alpha","maskSource":"cutout",
    "anchor":"center","shader":"blur","strength":0.8,
    "dst":[{"w":256,"h":256}]
  }]
}
~~~

### シェーダーと合成

`shader` は grayscale（白黒）、invert（反転）、sepia（セピア）、blur（3×3 のぼかし）、none から選択します。`strength` は 0 で元画像、1 で効果のみです。既定は 1 です。ぼかしは画像の切り出し範囲を越えて隣のパーツを参照しません。

`composite` は normal（通常）、add（加算）、multiply（乗算）、screen（スクリーン）です。既定は normal です。画像にシェーダーを適用し、部品の色・透明度とマスクを反映して、先に描いた内容と合成します。

これらの描画効果は組み込みシェーダーで部品ごとに処理します。独自 GLSL、画面全体の後処理、動画の部品への直接の指定、数字、グラフ、スライダーは対象外です。数字やグラフには、グループに入れて効果を付けられます。効果を使う部品では従来の blend は未指定または 0 にし、合成は composite に指定してください。従来の filter 用シェーダーも重ねて適用されません。

### 文字・9 スライス・グループへの効果

`requires` に `effect.layer` を追加すると、文字、9 スライスの画像、グループにも mask、shader、composite を指定できます。対象をいったん透明な画像に描き、1 枚の画像として効果を適用します。次の例は、曲名を含むパネル全体を角丸に切り抜き、少し白黒に近づけて半透明で表示します。フォント 0 は定義済みとします。

~~~lua
skin.requires = {"shape", "mask", "shader", "composite", "effect.layer"}
skin.shape = {
    {id="back", type="gradient", color="#F3AD78", endColor="#625390"},
    {id="stripe", type="rect", color="#FFFFFF40"}
}
skin.text = {{id="title", font=0, size=28, ref="title"}}
skin.group = {{id="card", children={"back", "stripe", "title"}}}
skin.destination = {
    {id="card", mask="roundrect", maskRadius=0.2, shader="grayscale", strength=0.4,
     dst={{x=100, y=100, w=400, h=120, a=200}}},
    {id="back", dst={{w=400, h=120}}},
    {id="stripe", dst={{y=20, w=400, h=40}}},
    {id="title", composite="screen", dst={{x=24, y=26, w=350, h=28}}}
}
~~~

- **グループ**: 効果は子をすべて重ねた結果に 1 回だけ適用します。`dst` の透明度も同様で、重なった部品の下が透けて見えません。グループの w と h は必須です。その範囲の外に出た子は表示されず、クリックにも反応しません。
- グループの移動、拡大縮小、回転にはマスクも追従します。斜めに回転したグループでも、角丸や円のマスクで切り抜けます。
- 効果を付けたグループの子は、destination で続けて並べてください。間に別の部品を挟むと読み込み時にエラーになります。入れ子のグループにも、それぞれ効果を付けられます。
- 効果を付けたグループの中では、子の composite や従来の blend は、そのグループの中で先に描いた内容とだけ合成します。背景と合成するには、グループに composite を指定してください。
- **文字**: マスクは destination の範囲（align を反映した x、y、w、h）に合わせます。マスクがなければ、影、縁取り、折り返しなど範囲の外に出た部分にも効果が付きます。
- **ぼかし**: 画面上の隣の画素を使うため、画像に直接付けた場合とは幅が変わり、ウィンドウの解像度にも左右されます。
- 1 つの効果ごとに画面と同じ大きさの描画先を切り替えます。1 行ずつの文字など多数の部品に付けず、グループにまとめてください。

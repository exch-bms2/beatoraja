# SocialSkin向け beatoraja 0.8.9系 Lua API移行ガイド

更新日: 2026-10-18

SocialSkinで使用されているJava APIのうち、必要な機能を限定的に提供する互換facadeと、代替の`main_state` APIを追加しました。
任意のJavaクラスやJavaオブジェクトへのアクセスを再び許可する変更ではありません。

本資料は、今回のAPI拡張を取り込んだ0.8.9系の開発コードを対象としています。
既に配布されているすべての0.8.9系ビルドに新APIが含まれている、という意味ではありません。
配布時には、対応ビルドやコミットを併記してください。

## 1. 対応内容の一覧

対象ファイルは`skin/SocialSkin/lua/`からの相対パスです。

| 対象 | スキン側の対応 | 本体側の状況 |
| --- | --- | --- |
| `modules/commons/input.lua` | 下記の範囲内なら基本的に現状の呼び出しを維持できます | マウス座標・移動量・ボタン・キー入力の互換facadeを追加済み |
| `modules/select/background.lua` | `listFiles()`→`isFile()`・`getName()`を維持できます。ただしパスの許可範囲は別途確認が必要です | File相当の互換facadeを追加済み |
| `modules/commons/desktop.lua` | `Desktop`・`URI`経由を`main_state.open_url`へ変更してください | 新API追加済み |
| `modules/commons/http.lua` | Javaの`Thread`・`Runnable`を使用せず、非同期HTTP APIを利用してください | 開始・結果取得・キャンセルAPI追加済み |
| `modules/commons/sound.lua` | `Gdx.app`経由のAudioProcessor取得を`main_state.audio_*`へ変更してください | 既存APIを利用できます |
| `modules/result/graphs.lua`、`modules/result2/groove.lua` | `os.remove`を`main_state.file_delete`へ変更してください | 新API追加済み。ただし許可範囲内の通常ファイルに限定されます |
| `modules/select/search_box.lua` | `ref = 30`は維持できます。`editable=true`の明示は任意です | 書き込み可能なプロパティから編集機能を自動設定します |
| `modules/commons/image.lua`、`modules/play/life_image.lua`、`modules/result/lamps.lua` | AWT画像処理への依存を除去するか、該当機能を一時的に無効化してください | 画像生成用APIは未実装です |
| `../userdata`、`../generated`、`../sounds`などへのアクセス | 現状の許可範囲に合わせた配置変更、または本体側の許可ルート対応が別途必要です | 親ディレクトリへの許可拡張は今回実装していません |

**今回の追加だけでSocialSkin全機能の動作を保証するものではありません。特に、ファイル配置と動的画像生成が残課題です。**

## 2. 入力取得

以下の呼び出しを提供します。いずれも入力状態の参照のみです。

```lua
local j = require("luajava")
local Gdx = j.bindClass("com.badlogic.gdx.Gdx")
local Input = j.bindClass("com.badlogic.gdx.Input")

local held = Gdx.input:isKeyPressed(Input.Keys.UP)
local pressed = Gdx.input:isKeyJustPressed(Input.Keys.ENTER)
local left = Gdx.input:isButtonPressed(Input.Buttons.LEFT)
local right = Gdx.input:isButtonPressed(Input.Buttons.RIGHT)
local x, y = Gdx.input:getX(), Gdx.input:getY()
local dx, dy = Gdx.input:getDeltaX(), Gdx.input:getDeltaY()
```

- `Input.Buttons`は`LEFT`・`RIGHT`・`MIDDLE`・`BACK`・`FORWARD`に対応します。
- `Input.Keys`は`UP`や`ENTER`などのJava定数名に対応します。既存コードの`Enter`も解決します。
- 入力を利用できない場面では、状態取得は`false`、座標・移動量は`0`になります。
- 座標系をスキン解像度へ変換する機能を追加したものではありません。従来のスケーリング処理は維持してください。
- InputProcessorの変更、入力注入、Javaの入力オブジェクト自体の取得は提供しません。

## 3. File互換facade

```lua
local j = require("luajava")
local File = j.bindClass("java.io.File")
local directory = j.new(File, allowedDirectoryPath)
local files = directory:listFiles()

if files then
    for _, file in ipairs(files) do
        if file:isFile() then
            local name = file:getName()
            local path = file:getPath()
            -- name/pathを使ってスライドショー素材を登録します。
        end
    end
end
```

提供する操作は`isFile()`・`isDirectory()`・`getName()`・`getPath()`・`mkdir()`・`listFiles()`です。
`j.newInstance("java.io.File", path)`による生成にも対応します。

- `listFiles()`の戻り値は、1始まりのLua配列です。要素は本物のJava Fileではなく、限定機能のLuaテーブルです。
- `tostring(file)`はパス文字列を返します。明示的に文字列化する既存コードは維持できます。
- 要素そのものを文字列として`string.match(file, ...)`へ渡すコードは、`tostring(file)`または`file:getPath()`へ変更してください。
- アクセス拒否・走査失敗・列挙上限超過などでは`nil`になるため、必ず確認してください。
- シンボリックリンクは一覧から除外します。列挙は最大4,096件です。
- 新しいFile操作と`main_state.file_*`は、許可範囲外およびシンボリックリンクを経由するパスを拒否します。
- `main_state.file_list`は従来どおり「改行区切りの文字列と件数」を返します。File配列へ変更したのは互換facade側だけです。

## 4. URLをブラウザーで開く

`java.awt.Desktop`・`java.net.URI`の取得は削除し、次の形式へ置き換えてください。

```lua
local main_state = require("main_state")

local function openUrlByBrowser(url)
    if not url or url == "" then return false end
    return main_state.open_url(url)
end
```

- HTTP／HTTPSの絶対URLのみ対応します。認証情報を含むURL、`file:`などは拒否します。
- URLは最大2,048文字です。
- クリックなどのユーザー操作に結び付いたイベントから呼び出してください。
- 呼び出し時点でマウス／タッチの押下、またはEnter／Spaceの押下が確認できない場合は`false`になります。押下フレームから遅延させると拒否される場合があります。
- 1スキンにつき1秒間に1回までです。初期化処理や自動タイマーからの起動には使用しないでください。
- 起動できない環境、失敗時、Preview用Sandboxでは`false`になります。

## 5. HTTP取得

### 共通の容量制限

| 項目 | 仕様 |
| --- | --- |
| デフォルトの応答上限 | 1MiB（1,048,576バイト） |
| 指定可能な応答上限 | 1～8MiB（1～8,388,608バイト）の整数 |
| 行数制限 | ありません |
| 数え方 | 受信本文のバイト数。UTF-8の日本語や改行も含みます |
| 容量超過時 | エラー。途中までのデータは返しません |
| タイムアウト指定 | 省略時1,000ms、指定値は1～5,000msへ補正 |

上限超過や不正な容量指定を考慮し、取得失敗時はキャッシュを維持する、対象機能を非表示にするなどのフォールバックを用意してください。

### 同期取得

```lua
local main_state = require("main_state")
local lines, err = main_state.http_get_lines(url, 1000, 4 * 1024 * 1024)
if not lines then
    print("HTTP取得失敗: " .. tostring(err))
end
```

- 戻り値は成功時`lines, true`、失敗時`nil, エラー文字列`です。
- `main_state.http_get`は同じ引数で文字列を返します。従来どおり行区切りはLFへ正規化され、末尾改行は保持されません。
- 第2・第3引数は省略または`nil`でデフォルトになります。
- 同期呼び出しはLua実行スレッドを待たせます。描画・入力の更新処理では、次の非同期APIを推奨します。

### 非同期取得への移行

`luajava.createProxy("java.lang.Runnable", ...)`と`java.lang.Thread`は利用できません。
通信処理は本体側に任せ、Lua側の通常更新処理から結果を確認してください。

```lua
local main_state = require("main_state")
local requestId = nil

local function cancelRequest()
    if requestId then
        main_state.http_cancel(requestId)
        requestId = nil
    end
end

local function startRequest(url)
    cancelRequest()
    local err
    requestId, err = main_state.http_get_async(url, 5000, 4 * 1024 * 1024)
    if not requestId then
        print("HTTP開始失敗: " .. tostring(err))
    end
end

local function updateRequest()
    if not requestId then return end
    local result = main_state.http_poll(requestId)
    if result.status == "pending" then return end
    requestId = nil

    if result.status == "completed" then
        -- result.linesを既存のparseMusicDataなどへ渡します。
        -- 必要なら、この通常更新処理内で既存のcallbackを呼び出します。
    else
        print("HTTP取得失敗: " .. result.error)
    end
end
```

このコードは処理の分担を示す例です。`startRequest`を取得開始イベントへ、`updateRequest`を既存の更新処理やcustomTimerへ接続してください。
`getMusicDataAsync`を維持する場合は、リクエストID・callback・接続中フラグをオブジェクトに保持し、完了確認時に接続中フラグを解除してcallbackを呼ぶ形へ変更できます。

- `http_poll`の戻り値は`{status, status_code, lines, error}`です。
- `status`は`pending`・`completed`・`failed`です。`lines`は1始まりのUTF-8行配列です。
- 完了または失敗の結果は一度取得すると破棄されます。同じIDで繰り返し取得しないでください。
- 待機ループで`http_poll`を連続実行せず、通常更新のたびに確認してください。
- 楽曲選択が変わったら古い取得をキャンセルし、別の楽曲へ結果を適用しないようにしてください。
- HTTPの2xx以外は失敗です。応答を受け取れた場合は`status_code`で確認でき、通信失敗などでは`0`です。
- 非同期のタイムアウトは、待ち行列・通信・本文取得を含む全体時間の制限です。
- 非同期取得先は公開HTTP／HTTPSに限定されます。localhost・プライベートIP・リンクローカルなどへの接続は拒否します。リダイレクトは最大3回で、HTTPSからHTTPへの遷移も拒否します。
- 本体からLuaのcallbackを別スレッドで呼ぶことはありません。

### 非同期結果の保持上限

- 処理中・未回収結果は、合計16件までです。
- 受信容量の予約と未回収本文の合計上限は、1スキンあたり16MiBです。
- 開始時は指定した最大容量を予約し、完了後は実際の本文サイズへ縮小します。8MiB指定の取得を2件並べると、予約だけで上限に達する場合があります。
- 完了結果の取得、キャンセル、失敗、スキン破棄で容量を解放します。キャンセル済みでもワーカーが実際に停止するまでは予約を維持します。
- 上限不足時、開始APIは`nil, エラー文字列`を返します。毎フレーム再試行するのではなく、時間を空けるか、他の結果を回収してから再試行してください。
- スキン破棄時は本体側でキャンセル・結果破棄を行います。
- Luaへ返した後にスキンが保持する文字列・テーブルは、この16MiB制限の対象外です。不要になったデータの参照はスキン側で外してください。

### URL互換facadeを維持する場合

同期通信のURL・Reader呼び出しは限定的に維持できます。容量が1MiBを超える場合は明示してください。

```lua
local j = require("luajava")
local connection = j.newInstance("java.net.URL", url):openConnection()
connection:setResponseLimitBytes(4 * 1024 * 1024)
local reader = j.newInstance("java.io.BufferedReader",
    j.newInstance("java.io.InputStreamReader", connection:getInputStream(), "utf8"))
-- reader:readLine()で読み込みます。
reader:close()
```

EOFまで読み切るか`close()`を呼ぶことで、保持していた応答への参照を解放します。
容量指定の範囲外はLuaエラーになるため、必要に応じて`pcall`で処理してください。
新しい非同期APIの通信先制限や全体タイムアウトは、既存の同期API・URL互換facadeへ同一に適用したものではありません。

難易度推定表についても容量指定できますが、ダウンロードしたLuaをそのまま実行する構成は、配信元の内容をコードとして信頼することになります。
可能ならJSONなどのデータとして取得・検証する形も検討してください。

## 6. 効果音

`gdx.app:getApplicationListener():getAudioProcessor()`による取得は削除し、対応するAPIへ置き換えてください。

| 既存の処理 | 代替 |
| --- | --- |
| 通常再生 | `main_state.audio_play(path, volume)` |
| ループ再生 | `main_state.audio_loop(path, volume)` |
| 事前読み込み | `main_state.audio_preload(path)` |
| 停止 | `main_state.audio_stop(path)` |
| 解放 | `main_state.audio_dispose(path)` |

音量は省略時1、指定値は0～2へ補正し、本体のシステム音量を乗算します。音量をスキン側で二重に乗算しないでください。
パスは許可範囲内である必要があります。現在の`../sounds`配置は、後述の配置問題を解決してから使用してください。
`audio_is_playing`に相当するAPIは現時点では提供していません。

## 7. 生成ファイルの削除

```lua
local main_state = require("main_state")
local deleted = main_state.file_delete(path)
```

`os.remove(path)`の代替です。成功時`true`、不存在・拒否・失敗時は`false`になります。
ディレクトリの削除、再帰削除、範囲外、シンボリックリンクを経由する削除には対応しません。
現在の`../generated/custom_groove`は許可範囲外になるため、API名の置換だけでは解決しません。

## 8. ファイル配置の残課題

SocialSkinでは、エントリの`*.luaskin`を`SocialSkin/lua/`配下に置き、ユーザーデータ・生成画像・効果音をその隣に置いています。
現在のアクセス許可範囲はエントリファイルのあるディレクトリなので、次のパスは拒否されます。

```text
SocialSkin/lua/../userdata/
SocialSkin/lua/../generated/
SocialSkin/lua/../sounds/
SocialSkin/lua/../select/background/slideshow/
```

これらはSocialSkin自体の配下ですが、現在の許可範囲`SocialSkin/lua/`の外です。
`skin_config.get_path()`でパスを取得しても、ファイルアクセス権限が広がるわけではありません。
素材を本体のsource定義へ渡す処理と、Luaの`io`・File facadeなどで直接アクセスする処理は区別してください。

選択肢は、保存先・直接アクセス対象を許可範囲内へ移すか、相対パス基準とアクセス許可ルートを分離する本体側の追加対応です。
ユーザーデータを移す場合は、旧データの移行・バックアップも検討してください。無理に制限を回避する変更は不要です。
既存の`io.open`は引き続き使えますが、必ず戻り値の`nil`を確認し、開いたファイルを閉じてください。

## 9. 動的画像生成の残課題

`ImageIO`・`BufferedImage`・`java.awt.Color`・`RenderingHints`へのアクセスは提供していません。
`life_image.lua`のThreadによる画像生成も、新しいHTTP APIで代用できるものではありません。

- AWTクラスをモジュール先頭で取得する処理は、未対応クラスのエラーで画面全体の読み込みを止めます。
- 未対応機能を一時的に無効化する場合は、機能を使わない経路からも該当モジュールを無条件に`require`しないようにしてください。
- 代替案は、ゲージデータをスキンとして直接描画するか、用途を限定した画像生成APIを本体側へ追加する方法です。後者は未実装です。
- 単に`pcall`で画像生成を握りつぶすだけでなく、後続のPNG読み込みや削除も含めてフォールバックを用意してください。

## 10. 検索欄とその他の確認事項

現在の`search_box.lua`の`ref = 30`は、書き込み可能な検索プロパティに対応します。
本体が編集機能を自動設定するため、基本的にはそのまま利用できます。意図を明確にする場合は`editable = true`を追加できます。
旧`searchText`／`search`専用定義を追加する必要はありません。

```lua
local text = {
    id = "searchText", font = 0, size = 24,
    ref = 30, editable = true,
}
```

`songinfo.lua`には`fp.write(str)`・`fp.close()`という呼び出しがあります。
Luaのファイルメソッドとして使用する場合は`fp:write(str)`・`fp:close()`へ変更し、読み込み側も含めて確認してください。

新しいURL起動・削除・非同期HTTPは、Preview用Sandboxでは無効です。
プレビューではこれらが失敗しても画面の組み立てを続行できる構成を推奨します。
Sandboxが通常実行の全機能や、完全なセキュリティ隔離を提供するという意味ではありません。

## 11. 動作確認チェックリスト

- 選曲・決定・プレイ・各リザルトが、未対応クラスの読み込みエラーなしで開けること。
- 左右クリック、カーソル移動、キーの押下・押し続け、背景スライドショーが動作すること。
- ブラウザーは明示的な操作でだけ開き、起動できない場合もスキンが継続動作すること。
- 効果音の再生・停止・解放と、本体のシステム音量が反映されること。
- 通信失敗、容量超過、非2xx、キャンセル、素早い楽曲切り替えで古い情報を表示しないこと。
- 大きな応答・1,024行超の応答を取得でき、完了結果を二重取得しないこと。
- 選曲→プレイ→リザルト→選曲の繰り返しで、取得中フラグや保持データが残り続けないこと。
- ユーザーデータ保存・再読み込み・バックアップと、旧データ移行を確認すること。
- 動的画像生成を無効化した場合も、後続の表示が破綻しないこと。
- プレビューや通信不能環境でも、失敗を前提としたフォールバックが動作すること。

本体APIの詳細は[lua-main-state-api.md](lua-main-state-api.md)も参照してください。

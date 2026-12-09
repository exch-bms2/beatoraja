# キーボードの押下・解放イベント保持

## 入力経路

```text
GLFW key callback（元のlibGDX callbackへも転送）
  → KeyboardEventQueue（物理キーごとの固定長FIFO）
  → 従来と同じupdate境界で公開
  → 入力スレッドでアサイン・durationを適用
  → KeyboardJudgeQueue（論理キー、押下／解放、判定用時刻）
  → JudgeManagerが有限のバッチを取り出して処理
```

通常のUI入力と、押下状態を参照するAPIは残している。
キーボードのゲーム入力は、公開前に押して離しても、両方を保持する。
同じ物理キーの順序はFIFO。同一pollで複数キーが処理可能なら、従来の
キーアサイン順に受け付ける。OSの自動リピートは新しい押下に数えない。

## 判定時刻・duration

判定用時刻は従来どおりpoll開始時の
`System.nanoTime()/1000 - starttime`。callback時刻へ変更していない。
callbackのイベントは従来のsnapshot公開境界までは入力スレッドへ見せない。
同一pollで受け付けた押下・解放は同じ時刻で、人工的な1us加算は行わない。

`duration` は押下・解放の両方に最少間隔として適用する。
間隔内のイベントは捨てずに保留し、処理可能になったpoll時刻を付ける。
あるキーの保留が他のキーの入力を止めることはない。
従来取りこぼしていた入力は新たに処理されるため、そのケースの判定結果まで
旧方式と同一にはならない。特に最少間隔より速い連打は後続pollへ遅延する。
これは従来の「最終状態へ戻ると入力自体が消える」動作とは異なる。

判定側も最終状態だけに戻さず、同一時刻のバッチと、異なる時刻のバッチを
順番に処理する。押下・解放の判定処理を時間経過・通過判定から分離した。
同一時刻で時間経過を重複加算しない。判定窓やLNの判定条件自体は変更しない。
入力スレッドとゲームの時計がわずかに前後しても、判定用時刻は書き換えない。

## 既存入力との境界

- 保存済みキーIDやキーアサイン形式は変更しない。
- START/SELECTや予約コントロールキーは従来の状態参照を維持する。
- ゲームキーと予約キーが同じ場合でも、コントロール入力の消費でdurationを解除しない。
- テキスト入力中の文字入力はゲーム用キューへ蓄積しない。
- フォーカス喪失・アサイン変更では、古い未処理イベントを破棄して状態を同期する。
- 開始時刻変更と判定キュー開始を、キーボードpollと排他的に実行する。
  古い時計を取得したまま待っていたpollは、新しい時計への切り替え後には受け付けない。
- プレイ終了・disposeでは判定スレッドの停止を確認してからキューを終了する。
- コントローラー、MIDI、マウススクラッチの入力方式は切り替えない。
  マウススクラッチに割り当てられた論理キーは、キーボードの新しい判定経路から除外する。
  マウスの移動量処理・スクラッチアルゴリズムは変更していない。

## リプレイ

新しく保存するデータには `keyboardEventKeys`（イベント方式を使った論理キーID配列）
を追加する。元の `keylog` と9byte/イベントの圧縮形式は変更しない。
記録されるのはduration適用後の時刻なので、リプレイ時にdurationを再適用しない。

この属性がない旧リプレイは、従来の最終状態方式で再生する。
旧データを勝手にイベント方式へ解釈し直して、元のスコアを変えないためである。
属性があるリプレイは指定されたキーだけをイベント方式で再生し、
他デバイスの記録は既存経路に残す。空配列ならイベント方式のキーはない。
不正なIDは除外し、256要素を超える配列は検証に失敗する。

古い本体で新形式の短い押下を忠実に再現できることは保証しない。
旧リプレイを新しい本体で読み込めることと、新しい動作を旧本体で再現できることは別である。

## メモリと容量超過

固定長のプリミティブ配列を使い、入力イベントごとのオブジェクト生成は行わない。
物理キーごとに128エッジ、判定キューに8192エッジを保持する。
マルチスレッドのアクセスは短い排他区間で保護する。
診断用の時刻配列はInputDiagnostics有効時だけ確保する。

容量超過は復元不能な入力欠落としてログに重大エラーを出し、アプリ終了を要求する。
解放だけを黙って捨てたり、押しっぱなしの状態で継続したりはしない。
無制限のイベント保持を保証するものではない。

## 計測とテスト

InputDiagnosticsの `callbackToRead` / `snapshotToRead` は、キュー経由のイベントも測定する。
`keyCollapsed` などは引き続きsnapshotでの集約を表すが、
現在はキューに保持されるため、それだけでゲーム入力の欠落とは判断しない。
`gameSlotReplaced` も最終状態スロットの上書き候補であり、キューの欠落数ではない。

```sh
./gradlew regressionKeyboardEventQueueTest regressionKeyboardJudgeCompatibilityTest
./gradlew lwjgl3KeyboardQueueSmokeTest lwjgl3InputDiagnosticsSmokeTest
```

通常ノートの判定窓、短い押下、同時刻の連打・同時押し、LN/CN/HCNと逆方向スクラッチ、
旧／新リプレイ、圧縮、duration、フォーカス境界、時計・アサイン変更、テキスト入力、
容量超過、並行アクセスをテストする。GLFWテストは合成callbackと合成フォーカス通知を
使用するため、実デバイスや実OSフォーカスの確認を代替しない。
イベントを保持しても、OSイベント処理自体の描画ループ依存は解消されない。

## コントローラーとの共通化

判定FIFOは現在 `JudgeEventQueue` として共通化され、`KeyboardJudgeQueue` は互換名として残る。
キーボード固有の物理キーFIFOと時刻・durationの扱いは維持する。
コントローラーとリプレイの追加仕様は `docs/controller-events.md` を参照。

## WindowsのJISキー補完

WindowsでGLFWが `GLFW_KEY_UNKNOWN` を返す場合だけ、callbackのscancodeを使って
次の固定キー番号へ補完する。既知のGLFWキーや他OSには適用しない。

| 物理キー | Windows scancode | libGDX／保存キーID | キー設定の表示 |
| --- | --- | --- | --- |
| ろ（バックスラッシュ／アンダースコア） | `0x73` | `240` (`WORLD_1`) | `JIS Ro` |
| ￥（円記号／縦棒） | `0x7D` | `73` (`BACKSLASH`) | `Yen/\` |

￥は従来のBACKSLASH設定を維持する。「ろ」は現在のGLFW Windowsマッピングで
使われていないWORLD_1へ対応させる。ISOキーボードのWORLD_2 (`241`) は変更しない。
US配列の既知のBACKSLASHも従来どおり `73` で、￥の互換エイリアスとなる。
両方が同時に押された場合はORし、片方の解放で他方の押下を解除しない。
既存の数値アサインやUNKNOWN (`0`) を移行・推測変更しない。「ろ」を使う場合は
キー設定で登録する。他OSでは従来のWORLD_1等の物理キー対応を維持するため、
OSをまたいだ同一物理位置への自動変換を保証するものではない。

拡張ビットを削って照合したり、未知のscancodeへ動的に番号を割り当てたりはしない。
表にないキーは従来どおりUNKNOWNとなり、InputDiagnosticsの `unknownKeys` に計上する。

補完はFIFOへ保存する前だけでなく、元のlibGDX callbackへ渡すキーにも適用する。
そのためInputProcessorのkeyDown/keyUp、押下状態／just-pressed、キー設定、
公開snapshot、durationを通る判定FIFOが同じ番号を参照する。
GLFW自身はUNKNOWNキーの押下・リピート状態を保持しないため、補完対象に限り
重複したPRESSをREPEATへ正規化する。フォーカス喪失・最小化時には補完キーも解放し、
遅れて届いた物理解放を二重に適用しない。libGDXの押下数とFIFOを一致させる。
ウィンドウcallbackの付け替え・破棄時にも、旧callbackが保持した補完キーを解放する。
元のscancode・modsは維持し、actionは上記の重複押下・二重解放補正以外は変更しない。
文字callbackやIMEの文字列は変換・合成しない。
判定時刻・論理キー順序・新旧リプレイ形式も変更しない。イベントごとのnewは追加しない。

```sh
./gradlew regressionWindowsKeyboardMappingTest regressionKeyboardEventQueueTest regressionKeyboardJudgeCompatibilityTest
./gradlew lwjgl3WindowsKeyboardTest lwjgl3KeyboardQueueSmokeTest lwjgl3TextInputTest
```

`lwjgl3WindowsKeyboardTest` は実GLFW/libGDXへ合成したWindows scancodeを渡すテストで、
ホストOSの偽装やWindows DLLのロードはしない。キー設定・同時押し・独立した解放、
短押し・repeat・duration・フォーカス復帰・リプレイ・文字入力の分離を確認する。
Windows実機のJISキーボード、USB変換、配列変更、IME ON/OFFでの再確認は別途必要。

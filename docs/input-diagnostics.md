# キーボード・マウス・コントローラー入力の調査と計測

マウススクラッチの詳細な相殺・HiDPI診断は `docs/mouse-scratch-diagnostics.md` を参照。

以下の比較はsnapshot方式の調査記録。現在のキーボードは押下・解放をキューでも保持する。
実装と互換性は `docs/keyboard-events.md` を参照。
`keyCollapsed` / `keyUnread` はsnapshotの集約状況で、キュー化後の判定入力の欠落数ではない。

## 対象と結論

従来のローカルJAR（libGDX 1.9.9）、移行直前のLWJGL2 backend 1.14.2とコード、現在の
libGDX 1.14.2 / LWJGL 3.3.3を比較した。
判定方式・キーアサイン・入力時刻の計算は今回変更していない。

| 段階 | 移行直前のLWJGL2 / libGDX 1.14.2 | 現在 |
| --- | --- | --- |
| OSイベント処理 | 描画ループの `Display.processMessages()` | 描画・swap後の `glfwPollEvents()` |
| キー状態 | `Keyboard.next()` を読み出し `DefaultLwjglInput.pressedKeys[]` を更新 | GLFW callbackがlibGDXの状態を更新 |
| 入力スレッドへの公開 | libGDXのboolean配列を参照 | 次の `PollingLwjgl3Input.update()` でAtomicIntegerArrayへ公開 |
| ゲームへの入力時刻 | `BMSPlayerInputProcessor.poll()` 開始時の `System.nanoTime()/1000 - starttime` | 同じ |
| ポーリング頻度 | 約1ms刻みを目標とするループ | 同じ。OSのsleep・負荷の影響を受ける |
| マウススクラッチ | 入力スレッドから位置取得・中央へ移動 | 描画スレッドで取得・中央へ移動し、移動量を一度だけ消費 |

根拠はローカル1.9.9 JARの `LwjglInput.isKeyPressed/isButtonPressed`、
取得済み1.14.2 LWJGL2 JARの `DefaultLwjglInput.updateKeyboard` と継承元の `AbstractInput`、
両版の `LwjglApplication.mainLoop`、LWJGL2 2.9.3の `Display.processMessages/pollDevices`
のバイトコード、および取得済み1.14.2 sourcesの `DefaultLwjgl3Input`、
`Lwjgl3Application.loop`、`Lwjgl3Window.update`。
移行前のアプリコードは `4baa052d` と比較した。

さらに以前の1.9.9では `isKeyPressed()` が `Keyboard.isKeyDown()` を呼んでいた。
1.14.2のLWJGL2版ではすでにlibGDXの保持配列へ変わっているため、
「以前」を1.9.9と移行直前1.14.2のどちらにするかで比較対象が異なる。
1.14.2の旧版はイベントキューへ `Keyboard.getEventNanoseconds()` を渡し、
新版はcallback中の `System.nanoTime()` を渡す。ただし本体の判定入力時刻は
どちらのイベント時刻も使用していない。

新版では描画スレッドからの `Gdx.input.isKeyPressed()` はlibGDXの状態を、
別スレッドからは公開済みsnapshotを参照する。そのためUI側の直接参照と
ゲーム入力スレッドの参照が同時点の状態とは限らない。

旧版もキーボードをOSから独立に1msごとに取得していたわけではない。
新版にはcallbackからsnapshot公開までの待ちがあり、FPS制限のsleepや
次回の画面更新を待つ場合がある。両版の処理位相も違うため、差を一律
「常に何ms増加」とは断定できない。判定に使うのはcallback時刻ではなく
入力スレッドのpoll開始時刻である点にも注意する。

## 取りこぼし・遅延の候補

1. callback後、同じsnapshot公開前に押下と解放が完結する。
   最終状態しか公開されないため、入力スレッドには押下が見えない。
   旧版の状態参照にも類似の制約があり、新版だけの問題とはいえない。
2. 押下が公開されても、対象キーを入力スレッドが読む前に解放が公開される。
3. `KeyboardConfig.duration` の最少入力間隔で状態変化が保留される。
   待っている間に元の状態へ戻れば、後からもその押下を再現できない。
4. ゲーム側の `keystate[]/time[]` もイベントキューではなく最終状態のスロットである。
   判定側等の参照・リセット前に次の変化が書かれると、中間状態が上書きされ得る。
   これは旧版と共通。今回JudgeManagerや共有配列の同期方式は変更していない。
5. マウス皿の移動はsnapshot単位になる。消費前の逆方向の移動は相殺され得る。
   snapshotより前の往復やフレーム停止の影響は、この計測だけでは復元できない。
6. フォーカスを失うと公開状態を中立化する。これを通常の取りこぼしと混同しない。

通常のUIクリックはInputProcessorのイベント経路を通るため、
マウスの「押下状態snapshotが消えた」ことと「クリックイベントが届かなかった」
ことは同義ではない。Luaの `mouse_just_pressed` も別の押下保持経路を持つ。
キー音・画面描画・実際の判定結果までの遅延を、この機能で測ったとは扱わない。

## 有効化

既定は無効で、起動時にのみ有効化する。IntelliJ等のVMオプションに設定する。

```text
-Dbeatoraja.inputDiagnostics=true
-Dbeatoraja.inputDiagnostics.intervalMillis=5000
```

Launcherから起動しても `-D` オプションはゲーム子プロセスへ継承される。
Gradleのrunタスクでは次の指定を使う（Gradle自身への `-D` 指定だけではない）。

```sh
./gradlew run --args="-s" -PinputDiagnostics=true -PinputDiagnosticsIntervalMillis=5000
```

`beatoraja_log.xml` に `Input diagnostics` が出る。間隔は1～60秒に制限し、
無指定は5秒。値はプロセス内の累積で、画面遷移ではリセットしない。
終了時にも集計を出すが、強制終了では最後の出力が欠ける場合がある。
キー名・キーコード・文字列・マウス座標はログへ出力しない。

無効時は診断用の集計配列・時刻配列・マウス／カーソルcallback観測・レポートスレッドを作成しない。
キーボードイベントを保持するcallbackは、診断OFFでも常時使用する。
有効時は固定長配列とヒストグラムを使い、イベントごとのオブジェクトや
ログを生成しない。集計の排他制御・時刻取得には負荷があるため、
計測ON/OFF両方のプレイ感も確認する。
ON時は公開と読み取りの計測を整合させるため排他制御で直列化するので、
OFF時と完全に同じスレッド実行順序になることは保証しない。

## ログの読み方

時間単位はus。`count`、平均、最大、`p95UpperUs`（95%点を含むバケットの上限）
を表示する。p95は厳密な実測値ではない。最後のバケットの
`9223372036854775807` は1秒超を表す。

| 項目 | 内容 |
| --- | --- |
| updateGap | snapshot公開間隔。描画停止・FPS制限の影響を含む |
| pollGap | ゲーム入力pollの開始間隔。1msを保証する値ではない |
| callbackToSnapshot | 観測した状態変化のcallbackからsnapshot公開まで |
| snapshotToRead | 公開から別スレッドが状態変化を読むまで |
| callbackToRead | 同じ変化のcallbackから別スレッドの読み取りまで |
| callbackToKeyboardForward | キーボード側が最少間隔を通過して状態を転送する直前まで。ゲーム側で無効化される入力も含む |
| writeToGameRead | キーボード／マウス皿のゲーム側書き込みから `getKeyChangedTime` の最初の参照まで |
| scratchWait | 未消費移動量の最初の公開から消費まで |
| cursorToSnapshot | 最後のカーソルcallbackから公開まで。中央移動によるcallbackも含む |

| 件数 | 内容 |
| --- | --- |
| updates / polls | snapshot公開／ゲーム入力pollの回数 |
| keyEdges / buttonEdges | callbackで観測した状態変化。押下・解放を含み、連続同状態は除外 |
| repeats / unknownKeys | 自動リピート／libGDXキーIDへ変換できないcallback |
| cursorCallbacks | カーソルcallback。OSや中央への移動に伴うイベントを含み、物理移動数ではない |
| keyCollapsed / buttonCollapsed | snapshot公開前に押下が最終状態へ集約されて消えた候補数 |
| keyUnread / buttonUnread | 別スレッドが以前問い合わせたキー等で、公開した押下が状態変化として読まれず解放された候補数 |
| focusSuppressed | フォーカスなし／切り替え境界で通常の欠落集計から除外した押下数 |
| keyboardForwarded | キーボード側の最少間隔を通過した転送試行数 |
| debounceDeferrals | 最少間隔で保留した試行数。同じ押下を繰り返し数える場合がある |
| gameWrites | ゲーム側で受け入れたキーボード／マウス皿の状態変化数 |
| gameSlotReplaced | 前のキーボード／マウス皿の書き込みを記録している未リセットの時刻スロットを上書きした候補数。参照中の更新も含むため、判定取りこぼし確定数ではない |
| scratchBatches / scratchCancelled | 非ゼロ移動量の公開数／消費時に合計移動量がゼロになった数 |

snapshot関連の件数は未割当キー・テキスト入力等も含み、すべてが
ゲームプレイの取りこぼしではない。`gameSlotReplaced` は選曲・リザルト等でも
増える可能性がある。共有状態と計測の更新は完全に一体の処理ではないため、
ゲーム側の時間・件数は調査用の近似値として扱う。
フォーカスによる合成変化など、callbackと対応づけられない時間は集計しない。

## 計測できないもの

GLFW callbackの時刻はJava側への到着時刻で、物理キーの接点時刻やOSの
イベント発生時刻ではない。callback以前のOS待ち、USBポーリング、デバイス遅延、
モニター表示・音声出力の遅延は測れない。取りこぼした入力そのものの待ち時間も
時間ヒストグラムには入らないので、時間と欠落候補数を併せて見る。
物理入力からの旧版との遅延比較には外部装置・映像等による別測定が必要。

## 比較手順

1. OS・JDK・キーボード／マウス・表示Hz・ウィンドウモードを記録する。
2. 同じ譜面・スキン・入力最少間隔・オーディオ設定を使う。
3. 最大FPSを60／120／240／制限なし、VSyncをON／OFFとしてそれぞれ測る。
4. 通常の同時押し、短い押下、連打、マウスの往復と停止を試す。
5. BGAや重いスキン、読み込み、フォーカス切り替えで長いフレームを発生させる。
6. 各条件で新規起動し、ログと設定、症状が出た時刻・場面を併せて保存する。
7. 計測OFFでも比較する。旧版のlibGDXバージョンも記録して同じ設定で別途比較し、このログだけで旧版の
   数値を測定したことにはしない。

## 自動テスト

```sh
./gradlew regressionInputDiagnosticsTest
./gradlew lwjgl3InputDiagnosticsSmokeTest
```

前者は仮想時刻で、16msごとの公開の間に完結する押下の消失、公開後の未観測、
最少間隔の保留、ゲーム側スロット更新、フォーカス、マウス移動の相殺、
複数スレッドでの集計を検証する。
後者は専用GLFWウィンドウで合成callbackを発生させ、元のイベント転送、
短い押下のsnapshot消失、長い押下の入力スレッドへの伝達、
callback再登録・解放を確認する。ユーザーの譜面・IR設定にはアクセスしない。
OSのアプリ自動アクティブ化に依存しないようフォーカス通知も合成するため、
実OSのフォーカス切り替え確認は別途必要。どちらも物理デバイスの遅延測定ではない。

## コントローラー: LWJGL2との比較

以下はキュー導入前の調査記録。現在のボタン・POVは途中イベントも保持する。
実装・duration・リプレイ互換性は `docs/controller-events.md` を参照。
`buttonCollapsed` / `povCollapsed` / `gameSlotReplaced` はキュー化後の判定欠落数ではない。

現在は `JInputControllerManager` がJInput 2.0.5を直接読む。
移行前の `Lwjgl2ControllerManager`（コミット `4baa052d`）も、LWJGL2の
`JInputController` を介して同じJInputを読んでいた。
上記キーボードのGLFW callback経路とは別で、どちらも本体の入力スレッドから
pollする。描画フレームごとのGLFWイベント処理を待つ仕組みではないが、
OSスケジューリング・GC・デバイスのpoll所要時間の影響は受ける。

| 項目 | LWJGL2 raw経由 | 現在のJInput直接接続 |
| --- | --- | --- |
| 読み出し | `Controllers.poll()` → `JInputController.poll()` | 各JInputデバイスの `poll()` |
| 状態 | JInputイベントを処理した最終状態 | 同じ最終状態方式 |
| ボタン・軸番号 | componentの種類別の列挙順 | 同じ。SDLのマッピングは使わない |
| POV | 最初のPOVを28～31へ変換、物理ボタンとOR | 同じ。斜めは2方向 |
| 軸 | component dead zoneと観測最大値で正規化 | 同じ。有限値・範囲の保護を維持 |
| ゲーム時刻 | 入力poll開始時の `nanoTime()/1000 - starttime` | 同じ。ネイティブイベント時刻へは変更しない |
| 転送 | `BMControllerInputProcessor` でduration・JKOC・皿処理 | 同じ。判定用キューは今回追加しない |

旧LWJGL2が生成していたイベントオブジェクトは直接接続で不要になった。
既存テストは実際のLWJGL2 2.9.3の `JInputController` を比較対象とし、
ボタン32個・軸8個・POV全方向・小さい軸変化・折り返しを確認する。
機器列挙やドライバーの違いまで同一である保証ではない。

### 取りこぼし得る段階

1. デバイス／OS／JInputがJavaへ通知する前。今回の診断では観測不能。
   JInput EventQueueのネイティブ側を含む溢れ件数は公開APIから取得しない。
2. 1回のpollで押下→解放が完結すると、最終snapshotには押下が残らない。
   POVの往復も同様。軸は旧実装に合わせて `component.getPollData()` の
   最終値を使うため、中間の回転・逆転がスクラッチ処理へ届かない場合がある。
3. duration中に状態が戻ると、状態変化を受け付ける時点で入力が残らない。
   アナログスクラッチのアルゴリズムもdurationを通過した時にだけ呼ばれる。
   停止判定のカウンターは呼び出し回数ベースなのでpoll間隔も影響する。
4. `keystate[]/time[]` はコントローラーについては従来の最終状態スロット。
   判定側の処理前に次の変化が書かれると上書き候補になる。

これらはLWJGL2版にもある性質で、LWJGL3移行だけが原因とは断定できない。
今回は入力の保存方法・割り当て・POV・JKOC・アナログ皿のアルゴリズムを変更しない。

### 有効化とログ

同じ `-Dbeatoraja.inputDiagnostics=true` を使う。Gradleも前述の
`-PinputDiagnostics=true` で有効になる。デバイスごとに
`Controller input diagnostics [cumulative] device=0` 等が通常ログへ出る。
番号は起動時の列挙順（0始まり）。既存の初期化ログの列挙順と対応する。
周期的な集計には具体的なボタン番号・軸値・入力内容を出さない。
JInputの状態補正が起きた最初の1回のみ、通常の警告ログにデバイス名・channel・
補正先のsnapshot値を出す。この警告は診断OFFでも有効。
5秒間隔（共通設定で1～60秒）と解放時に累積値を出し、画面遷移ではリセットしない。
無効時は診断オブジェクト・配列・レポータースレッドを作らない。
有効時は固定配列とヒストグラムを使い、poll／イベントごとのオブジェクト生成・
ログ出力はしない。排他制御と時計の呼び出しによる計測負荷はある。

| 件数 | 意味 |
| --- | --- |
| polls / failures | 各デバイスのpoll回数／`poll()`がfalseを返した回数 |
| buttonEdges / povEdges / axisEvents | EventQueueで観測した値の変化数。連続同値は除外 |
| buttonCollapsed / povCollapsed / axisCollapsed | 同一componentで「poll内の変化数－初期値と最終値の差の有無」。押下・解放なら2、軸の往復も2等。物理的な押下欠落数ではない |
| gatedSamples | BM側の全48入力チャンネルでdurationによる状態更新待ちとなったサンプル数。割当なしも含み、欠落数ではない |
| acceptedEdges | BM側の全48チャンネルで受け付けた状態変化数。割当なしも含む |
| forwarded | ゲームplayキーへの `keyChanged` 呼び出し数。START/SELECTは含まない。ゲーム全体の入力無効化により不受理となる場合もある |
| gameWrites | 本体が受け入れたコントローラーのplayキー状態変化数 |
| gameSlotReplaced | その書き込み時に時刻スロットが未リセットだった回数。参照・リセットとの競合、他機器、選曲中等の影響もあるため判定欠落の確定数ではない |
| buttonSnapshotMismatches / povSnapshotMismatches / axisSnapshotMismatches | JInputのイベント由来状態と現在状態の不一致。pollごとの件数で、欠落イベント数ではない |
| snapshotDeferred / snapshotCorrections | 同じpollの新しいイベントを優先して補正を保留した件数／イベントのない項目で実際に補正した件数 |
| jinputEvents / jinputMaxEvents | JInputのJavaキューから回収したイベント総数／1pollの最大数 |
| jinputSaturatedPolls | 拡張を確認できたJavaキューの容量に到達したpoll数。native欠落の確定数ではない。容量が不明な場合は推定しない |

JInputの上流キュー容量拡張・現在状態との照合の仕様と制限は
`docs/controller-backends.md` を参照。DirectInputの取得順序のずれによる不一致も
含むため、`nativeQueueOverflowMeasured=false` は引き続き正しい。
補正は観測したnativeイベントではなく、`buttonEdges` 等へ水増ししない。

button/POV/axisの集約件数は未割当入力も含む。28～31の物理ボタンとPOVの
ORや軸のdead zone・正規化・閾値を適用する前の観測であり、
`axisCollapsed=0` でも中間軸値がアルゴリズムまで保存されたことにはならない。
ポーリング例外は既存の警告ログを確認する（`failures`はfalse戻りのみ）。

| 時間 | 意味（count / meanUs / maxUs / p95UpperUs） |
| --- | --- |
| pollGap | デバイスpoll開始間隔。長い入力スレッド停止の検出用 |
| pollDuration | デバイスpoll開始から最終状態公開まで。JInputの読み出し・イベント処理・リスナー登録時の通知予約を含む |
| bmGap | 有効なBM入力処理の開始間隔。無効期間を挟むと長い値になる |
| snapshotToBm | 最後に成功したデバイスpollの公開からBM処理開始まで。失敗後は古い公開からの経過時間 |
| bmDuration | BM入力変換・転送全体の所要時間 |

Javaで時刻を取得した区間のみ。JInputの `Event.getNanos()` は機器／OSごとの
時刻基準を保証できないので `System.nanoTime()` と差し引かない。
物理接点からの遅延・実判定までの遅延は測っていない。
従来の `Input diagnostics` のgame系集計はキーボード経路のままであり、
コントローラーの件数を足し合わせて解釈しない。

### 検証手順

デバイス名・OS・JDK・USB接続・duration・JKOC・アナログ皿モードと閾値を保存し、
ボタン短押し／連打／同時押し、POV斜め・往復、皿の低速／高速／逆回転／折り返しを試す。
重いBGA／スキン・低FPS・VSync・フォーカス切り替え・画面遷移でも比較し、
症状時刻とログを残す。診断ON/OFFと旧版を同条件で別々に測る。
旧版の物理遅延との比較は別の外部測定が必要。

```sh
./gradlew regressionControllerInputDiagnosticsTest regressionJInputControllerCompatibilityTest
```

合成イベントで短押し・POV／軸の往復の集約、duration、ゲームスロット上書き候補、
poll失敗、解放、無効時の未生成を検証する。既存の割り当て・JKOC・
アナログ皿v1/v2・LWJGL2正規化比較は診断ON/OFFの両方で実行する。
配布runtimeにはLWJGL2は含めず、比較用の旧APIはテスト時だけ使用する。
実機がない環境での自動テストは物理入力・OSドライバーの検証を代替しない。

## Windows conversion keys

With `-Dbeatoraja.inputDiagnostics=true`, conversion-key routing is logged without
text or composition contents. Compare IME ON/OFF using the same KeyConfig target.
Look for `Windows conversion key: stage=` entries:

- `callback`: GLFW key, scancode (`0x79` Henkan / `0x7b` Muhenkan), mapped ID, action, modifiers.
- `fifo`: edge accepted or suppressed by focus, overlay, or held-key reset.
- `keyDown`: delivery to the assignment capture, with text/IME mode flags.
- `ime-exit`: held conversion key suppressed until release.
- `assignment`: target (`-1` START / `-2` SELECT / nonnegative lane), accepted or rejection reason.

No callback means the event did not reach this observer; it does not identify the
Windows/IME cause by itself. Alias deduplication can intentionally stop repeats or
unmatched releases after the callback entry. These diagnostics do not change mapping,
judgment timestamps, FIFO ordering, or replay IDs. Windows hardware verification is required.

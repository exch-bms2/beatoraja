# マウススクラッチ: LWJGL2との差と診断

以下は移動量の合算方式の調査記録。現在は取得済み位置差をFIFOで保持する。
`betweenSampleCancellation` 等は合算した場合の相殺指標で、判定欠落数ではない。
`FIFO_RECORDS` / `deliveredPath` と新旧リプレイ仕様は `docs/mouse-scratch-events.md` を参照。

## 調査結果

比較対象は移行前の本体 `4baa052d`、取得済みlibGDX 1.14.2 LWJGL2 backend、
同梱されていた1.9.9 backend、および現在のlibGDX 1.14.2 LWJGL3 backendのソース。
ライブラリのバージョン更新、アサイン、スクラッチ変換、感度補正、入力保存方法の変更は行わない。

| 項目 | LWJGL2版 | 現在 |
| --- | --- | --- |
| 移動量 | 入力スレッドが `getX/Y - 画面中心` を読む | 描画側の `PollingLwjgl3Input.update()` が同じ位置差を読む |
| 中央移動 | 入力スレッドから `setCursorPosition` | GLFWを扱う描画側だけで実行 |
| 入力スレッドへの受け渡し | 現在位置を直接参照 | 描画側の位置差を加算し、入力側で1回だけdrain |
| OSイベント処理 | `Display.processMessages()` / Mouse.poll系 | 描画ループの `glfwPollEvents()` / cursor callback |
| 座標 | `Mouse.getX/Y` に `Display.getPixelScaleFactor()` を適用。Yは上下反転 | GLFWの左上原点の論理座標をintへ変換。現在の本体は `HdpiMode.Logical` |
| 判定時刻 | 入力pollのmicrotime。アルゴリズム内ではmsへ変換 | 同じ |
| v1/v2 | 中心差を循環位置へ加算して方向・停止を判定 | 同じコード・閾値・アナログ値の計算 |

旧版も相対移動イベントの全履歴を順番にスクラッチ判定へ渡してはいなかった。
またLWJGL2の `getX/Y()` 自体はMouseの保持状態を返し、OSから毎回取得する関数ではない。
旧版もイベント取得の描画ループ依存があるため、旧方式が物理入力を1msごとに完全取得した、
あるいは新版で一律何ms遅れた、とは結論づけられない。

旧backend 1.14.2は `getX/Y()` とGraphicsのサイズにpixel scaleを掛ける。
ただし旧Launcherは `useHDPI` を設定せず、そのbackendの既定値はfalseだった。
そのためコード中に倍率計算があることだけで「旧版は常に2倍、新版は半分」とは言えない。
旧backendの中央移動にも座標変換の違いがある。OS・ウィンドウ設定ごとの実測比較が必要。

## 取りこぼし・相殺の段階

1. デバイス／OS／GLFWに通知される前の往復・イベント集約。今回の診断では観測不能。
2. cursor callbackから最終位置の取得までに往復すると、位置差に途中経路が残らない。
   callback経路の絶対移動量と符号付き移動量の差から相殺候補を観測する。
3. 複数の描画サンプルが入力側で消費される前に逆方向へ動くと、加算値が相殺される。
   例: +10と-6は+4になり、絶対量合計16のうち12が相殺される。
4. 移動量のint加算には桁溢れの可能性がある。長時間消費されない場合の候補を測る。
5. `MouseToAnalog` の循環domainは `256 * max(1, distance / 2)`。
   半周以上の一度の移動は `computeDistanceDiff()` で短い方向へ解釈され、逆方向やゼロへ
   見えることがある。ウィンドウの端、低FPS、大きな移動、小さいdistance等を併せて調べる。
6. 設定変更で有効／無効を設定すると未消費移動量がclearされる。相殺とは別に集計する。
7. リサイズ・フォーカス復帰時の中心差は実移動と区別できないため境界候補として測る。
   現在の実装ではフォーカス喪失だけでは未消費移動量をclearしない。この動作も変更しない。

キーボードの `duration` はMouseScratchInputに保存されるが、マウス皿の変化の受付には
使われていない。今回追加適用しない。`clear()` による既存アルゴリズムのresetも変更しない。
マウス皿は従来の判定スロット経路のままで、今回キュー化はしない。

## HiDPIと感度

現在のdistanceは入力座標単位であり、framebufferの物理ピクセルやマウスのハードウェアcountではない。
診断ログでは以下を別々に出す。

- `logicalWidth/Height`: GLFWウィンドウの論理サイズ。
- `inputWidth/Height`: スクラッチ中心計算に使用するGraphicsサイズ。
- `bufferWidth/Height`: 描画framebufferサイズ。
- `bufferPerInputX/Y`: framebufferサイズ÷入力サイズ。現在のLogicalモードでは通常1や2等。
- `GEOMETRY_CHANGES`: 上記サイズの変化回数。モニター移動・リサイズ等を含む。

callbackの移動経路はGLFW論理単位、sample／consumeの移動量は実際の入力単位。
現在のLogicalモードでは同じ単位だが、Pixelsモードでは単純に差し引いてはいけない。
座標はintへ丸められるため、小数のcallbackがあっても入力上は0となる場合がある。
倍率を自動で掛けたり、distanceを変更したりはしない。
OSのポインター加速、マウスDPI、表示倍率の影響をこの比率だけから断定しない。

## 有効化

既存の診断スイッチとレポータースレッドを共用する。既定は無効で起動時に設定する。

```text
-Dbeatoraja.inputDiagnostics=true
-Dbeatoraja.inputDiagnostics.intervalMillis=5000
```

```sh
./gradlew run --args="-s" -PinputDiagnostics=true -PinputDiagnosticsIntervalMillis=5000
```

`beatoraja_log.xml` に `Mouse scratch diagnostics [cumulative` を出力する。
通常5秒、設定は1～60秒。終了時にも出す。画面遷移や設定変更で累積値は消さない。
絶対カーソル座標やキー番号をログに保存せず、移動量の集計、画面サイズ、設定値を出す。
`mode` は0=v2、1=v1、`distance` と `threshold` は最後の設定値。

無効時はこの診断の集計配列・ヒストグラム・cursor観測wrapper・レポータースレッドを作らない。
有効時もcallback／pollごとのログ・オブジェクト生成はしない。時計・排他制御の負荷はあるため、
計測OFFでも必ず比較する。診断用に経路の一部を直列化するのでスレッド順序の完全一致は保証しない。

## 主なログ項目

`counts` の件数はX/Y共通。`x` / `y` の距離・候補数は軸別。

| 項目 | 内容 |
| --- | --- |
| SAMPLES / NONZERO_SAMPLES | 有効かつfocus中の位置取得回数／非ゼロ回数 |
| callbackPath / callbackCancellation / callbackReversals | 有効な取得区間のcallback経路の絶対量／絶対量－net絶対値／符号反転数 |
| integerZeroSteps / FRACTIONAL_CALLBACKS | 小数の変化があってもint座標差が0となる軸の回数／小数座標callback数 |
| sampledPath / consumedPath | 公開／drainした入力移動量の絶対値の累積 |
| betweenSampleCancellation | 消費までのサンプル絶対量合計－net絶対値。+10/-10なら20 |
| CONSUMES / EMPTY_CONSUMES / CANCELLED_CONSUMES | 消費回数／非ゼロサンプルなし／非ゼロサンプルがあるのにXYともnet=0 |
| pendingBatches / peakPendingBatches | 未消費の非ゼロサンプル数／その最大値。イベントキュー長ではない |
| pendingNet / pendingPath | 現在の未消費の符号付き合計／絶対量合計 |
| WRAPPED_CONSUMES | 診断用long合計がintの範囲を越えた消費回数 |
| CONSUME_MISMATCHES | 実際のdrain値が診断用合計のint値と一致しなかった回数。診断の対応関係の確認用で、欠落確定数ではない |
| aliasReads / additionOverflowCandidates | 循環位置から復元した最短差が今回の入力差と異なる回数／位置加算のint溢れ候補 |
| RESETS / DISCARDED_BATCHES / discardedPath | 有効無効設定等のclear回数／clearした非ゼロサンプル数／その絶対量 |
| BOUNDARY_CALLBACKS / boundaryPath | resize・focus・設定・window callback再登録の境界で経路比較から除外したcallback数／その経路量 |
| BOUNDARY_SAMPLES | 初回／focus復帰／geometry変化等で非ゼロの中心差があった回数 |
| EDGE_SAMPLES / OUTSIDE_SAMPLES | 取得位置が端以上／ウィンドウ範囲外だった回数。クリップによる欠落の確定数ではない |
| WARP_REQUESTS / WARP_TARGET_MATCHES | 中央移動要求数／その目標と同じ位置のcallback候補数 |
| BASELINE_CALLBACKS / INVALID_CALLBACKS | 基準位置を確立したcallback数／診断計算から除いた非有限座標 |
| FOCUS_CHANGES / ENABLE_CHANGES | 位置取得時に観測したfocus／有効状態の変化回数 |
| ALGORITHM_POLLS / ALGORITHM_EDGES / FORWARD_ATTEMPTS | v1/v2更新回数／4方向の状態変化数／playキーへの転送試行数。ゲーム全体の無効化・重複状態で不受理になる場合も含む |

`timings` はcount / meanUs / maxUs / p95UpperUsを出す。
`sampleGap` は描画側の有効サンプル間隔、`consumeGap` は消費間隔、
`oldestSampleWait` / `newestSampleWait` は未消費サンプルの最初／最後から消費まで、
`callbackToSample` は区間内の最後の通常候補callbackから取得まで、
`algorithmDuration` はMouseScratchInput.pollの有効処理全体。
境界でsample間隔の基準をリセットする。p95はヒストグラムの上限値。

### 中央移動の限界

libGDXの `setCursorPosition()` はGLFWへの要求後に独自callbackを直接呼ぶ。
その直接呼び出しは今回のwrapperを経由しないため、要求時に診断用の基準を中央へ同期する。
後から届いた中央と同じ位置のcallbackは中央移動候補として経路量から除外する。
本物の移動が偶然中央へ戻った場合も同じ座標になるため、厳密な識別はできない。
逆に、他のコードやOSが動かしたカーソルを実移動として数える場合もある。
このためcallback系の値は物理経路や欠落数そのものではなく、参考となる候補の集計。
実入力からの遅延・USB sampling rate・OS側の取りこぼしは測定していない。

## 比較手順とテスト

旧版／新版でOS・JDK・マウス・DPI・ポインター速度／加速・表示倍率・ウィンドウサイズ・
distance・v1/v2・停止閾値を揃える。1倍／2倍や異倍率モニター間移動、低FPS／高FPS、
VSync、重いBGA／スキン、短い往復、片軸／斜め、端付近、大きな移動、focus切り替えを比較する。
各条件は新規起動し、ログと症状の発生時刻・設定を保存する。診断OFFのプレイ感も確認する。
感度の物理比較には同じ距離を動かす外部測定が必要で、このログだけで旧版との等価性は断定しない。

```sh
./gradlew regressionMouseScratchDiagnosticsTest regressionInputDiagnosticsTest
./gradlew lwjgl3MouseScratchDiagnosticsSmokeTest
```

前者は合成時刻・移動で2段階の相殺、warp候補、丸め、倍率、境界、overflow、domainの別方向解釈、
clearを検証し、実際のMouseScratchInput/v1/v2で診断ON/OFFの状態・アナログ値・アサイン・時刻を比較する。
後者は独立したGLFWウィンドウで合成cursor callbackを本物のwrapperへ送り、元callbackへの転送、
実accumulator、入力スレッドでの1回消費、callback再登録、clearと診断の一致を確認する。
物理マウスや実OSのfocus／Retina倍率変更を自動操作するテストではない。

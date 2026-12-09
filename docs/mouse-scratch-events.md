# マウススクラッチの位置差FIFO

## 対象

描画側が取得した中心からのX/Y位置差を、加算せず `MouseMotionQueue` に順番に保存する。
入力スレッドが有限のバッチを取り出し、既存のv1/v2変換を通して生成した押下・解放を
キーボード・コントローラーと共通の `JudgeEventQueue` へ渡す。

```text
GLFW / libGDXの現在位置
  → 従来どおり描画側で位置差を取得して中央移動
  → 位置差FIFO（X/Yの組を保持）
  → 入力pollでv1/v2変換
  → 論理キーの押下・解放FIFO
  → JudgeManager
```

callback単位の移動保持は行わない。位置取得より前に完結した往復は今回も復元できない。
例えばcallbackだけで右へ動いて中央へ戻り、取得時点では中心差0だった場合はFIFOへ入らない。

取得済みの `+20 → -20` は合計0へ潰さず2件として処理する。変換途中で発生した
押下・解放も最終状態へ潰さず保存する。UIやアナログ状態の参照は最新の状態のまま。

## 互換性

- キーアサイン、4方向の番号、重複時の最初のアサイン優先、START/SELECTの優先順位は維持する。
- 論理座標・HiDPI・中央移動の方式を変えず、感度の自動補正を追加しない。
- distance、停止閾値、v1/v2の閾値とアナログ値の計算は維持する。
- キーボードのdurationをマウス皿へ新しく適用しない。
- 一度の入力pollで取り出した移動にはすべてそのpoll開始時のmicrotimeを使う。
  callback時刻・取得時刻への置き換えや、人工的な1us加算は行わない。
- 通常の1サンプル入力の状態・アナログ値・記録時刻を旧位置差経路と比較する。
  従来相殺されていた入力を拾うケースは意図的に結果が変わる。

各軸は、そのpollで動いた軸なら各非ゼロの移動について順に更新し、最初の更新でのみ
前pollからの経過時間を計算する。以後は同じms時刻なので経過時間0となる。
動いていない軸は一度だけ更新する。後のレコードで動く軸を、それより前にidleとして更新しない。
これにより他軸のレコード数だけ停止処理が進んだり、同じpollの後半で動く軸に余分な
停止・再押下を挿入することを防ぐ。FIFOが空でも停止判定は入力pollごとに一度更新する。

v1/v2自体の停止境界の違いも維持する。v1ではremainingTimeが0になった次のidle更新で停止し、
v2では無移動時間が閾値へ達した更新で停止する。

### 今回変更しない制約

`MouseToAnalog` の循環domain／最短差計算は変更しない。
1件の位置差がdomainの半周以上なら逆方向・ゼロに見える可能性は引き続きある。
複数件を合算しないことでその段階の相殺・int合計の桁溢れは避けるが、1件内の大きな移動の
扱いを変える修正は感度互換性と切り離して別途検討する。

## リプレイ

キーイベント列と9byte単位の圧縮形式は維持する。
新たに `mouseScratchEventKeys` を追加し、マウス皿のキュー対象だった論理キーを記録する。
メタデータは機器そのものではなく論理キー単位の再生経路を示す。

| データ | 再生 |
| --- | --- |
| 全メタデータなし | 従来の最終状態方式 |
| `keyboardEventKeys` のみ | 対象のキーボードキーだけFIFO |
| `keyboardEventKeys` / `controllerEventKeys` | 両対象キーだけFIFO、旧マウス皿は従来方式 |
| `mouseScratchEventKeys` あり | 3種類のメタデータの対象キーを共通FIFOで再生 |

生の位置差や現在の感度から再計算せず、変換済みの押下・解放と保存済み時刻を使用する。
現在のアサイン・感度・durationを再適用しない。
旧メタデータだけのリプレイを、現在のマウス設定によって勝手にFIFO再生へ変えない。
新しいデータを古い本体で再生した場合の同一結果は保証しない。

## ライフサイクル・容量

位置差FIFOは4096件で、各レコードはX/Yのintの組。0/0の位置差は保存しない。
固定配列を使用し、バッチ配列はマウス皿有効化時に確保して再利用する。
入力イベント／pollごとのオブジェクト生成はしない。
描画側の生産者ロックはバッチコピー中だけ保持し、アルゴリズム処理中には保持しない。

設定変更、有効／無効設定、入力時計のreset時のclear、window handleの再登録、disposeで
未消費の位置差を破棄する。世代番号により、clear前に取り出したバッチも無効化する。
時計resetと実際の入力pollは既存のキーボードmonitorで直列化する。
focus喪失時のサンプリング停止と、既に取得した移動量の消費は従来どおりで、
focus喪失だけを理由とした新たな自動clearは追加しない。

FIFO溢れはログを出してアプリ終了を要求し、途中までの入力を通常処理として流さない。
overflowフラグはclearでは解除しない。共通判定FIFOの容量と溢れ時の停止も維持する。

`PollingLwjgl3Input.consumeMouseScratchDelta()` と `MouseDeltas.drain()` の単数形APIは
既存の集計プローブ／テスト向けに残すが、加算を行うためゲーム処理では使用しない。
実際の入力処理は `consumeMouseScratchDeltas(Batch)` を使用する。

## 診断

### 中心位置の再設定

ウィンドウの論理サイズ・実ピクセルサイズ・位置・content scale・全画面モニター・handleが
変わったサンプルでは、位置差をFIFOへ追加せず、新しい中心へカーソルを戻す。
有効化直後、フォーカス復帰、最小化／サイズ0からの復帰も同様とする。
全画面切り替え処理は前後で基準を無効化するため、同じgeometryへ戻る切り替えも対象になる。
通常のウィンドウ移動も含め、変更を観測したサンプルのみを除外し、安定した次サンプルから
従来の感度で処理する。境界サンプルに重なった本当の操作は区別できないため同時に除外される。
callback単位の保持、固定時間の待機、感度のDPI補正は追加しない。

geometry変更だけでは既に取得した正当なFIFOや取り出し済みバッチを無効化せず、
スクラッチアルゴリズムもresetしない。既存の停止閾値、入力poll時刻、判定FIFO、
リプレイの形式とメタデータは維持する。時計reset／設定変更／handle再登録時の既存clearは残す。
geometry比較はプリミティブ値と再利用配列で行い、診断OFFでも有効だが、
GLFWの追加geometry照会はスクラッチ有効時だけ行う。判定スレッドからGLFWは呼ばない。

`RECENTER_SAMPLES` は送出しなかった有効化・geometry等の境界／非活動サンプル数。
その位置差をpending移動量や`deliveredPath`へ加算しないため、破棄した中心差を
通常入力の欠落・相殺として扱わない。

既存の `-Dbeatoraja.inputDiagnostics=true` を使用する。
`FIFO_RECORDS` はFIFOから渡した位置差の件数、軸別の `deliveredPath` はその絶対量を示す。
`consumedPath` は従来どおり合計netの絶対量で、同じpollの+20/-20なら0になるが、
`deliveredPath` は40となる。`betweenSampleCancellation` と `CANCELLED_CONSUMES` も
合算したと仮定した場合の相殺指標として残し、FIFO化後の判定欠落数とは扱わない。
`WRAPPED_CONSUMES` も診断用合計のint範囲超過を示すもので、FIFOの各位置差は合算しない。
callbackから位置取得までの相殺候補やdomainのalias指標は引き続き残る。

## 検証

```sh
./gradlew regressionMouseMotionQueueTest regressionMouseScratchDiagnosticsTest \
  regressionKeyboardJudgeCompatibilityTest
./gradlew lwjgl3MouseScratchQueueSmokeTest
./gradlew regressionMouseScratchGeometryTest
./gradlew lwjgl3MouseScratchGeometrySmokeTest -PhidpiTestFullscreen=true
```

固定FIFO、X/Yの同時性、順序、並行生産・消費、v1/v2の往復、空poll、停止境界、
軸の独立性、通常入力の旧経路比較、アサイン、新旧リプレイ、時計／設定reset、overflowを検証する。
実際のJudgeManagerで通常ノーツ、LN/CN/HCN、同時押し、逆回転を3種類のメタデータで比較する。
GLFWテストでは合成位置を実際の描画側サンプリングへ通し、別スレッドで変換・転送を確認する。
物理マウスの操作感や実OSの入力遅延の検証を代替するものではない。

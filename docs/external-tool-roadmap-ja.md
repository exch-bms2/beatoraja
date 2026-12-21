# beatoraja 外部ツール開発ロードマップ

[共通設計](external-tool-integration-design-ja.md)を採用。Phase 5までのホスト連携と個別の配布ZIPを実装。Phase 6はmacOSで検証済み。Windows・Linuxでの実行が残る。

| 段階 | 主担当 | 完了条件 |
| --- | --- | --- |
| 1 共通仕様（実装済み） | beatoraja | 両製品のtool.json、旧定義、設定移行、機能版、プロセス寿命のテストデータを揃える |
| 2 共通基盤（実装済み） | beatoraja | ExternalToolManagerに登録・通信・起動を分離。既存のDownloaderProcessとBrewerClientの通信、通知、取消、異常終了の回帰試験に通る |
| 3 設定と移行（実装済み） | beatoraja | 外部ツール画面と機能別選択を実装。未選択時に起動せず、旧配置の無視、欠落、破損、無効設定を検証する |
| 4 ダウンローダー（実装済み） | BMSDripper | 新ZIPから常駐とGUIが動作し、履歴・楽曲を維持してDB更新が一度だけ反映される |
| 5 プレビュー（実装済み） | BMSBrewer | 新ZIPからパーサーを自動解決し、同梱優先とキャッシュ、オンデマンド生成を検証する |
| 6 統合試験（進行中） | 3者 | Windows・macOS・Linuxで片方のみ、両方、両方なし、更新、削除、再導入を試験。取得中の選曲・演奏開始、片方のクラッシュや応答停止でも他方とゲームを継続できる |
| 7 公開（準備中） | 3者 | 対応版の組合せ、移行・復旧手順、既知の制約を明示。各製品の配布条件を確認し、対応ホストを先に提供した上で両ZIPを個別に公開する |
| 8.1〜8.3 高速化（8.1〜8.3実装済み） | beatoraja・BMSBrewer | 計測、プロセス再利用、待機期限撤廃、演奏中の待機維持、選曲待機中の先行生成を順に検証する |

登録は `tools/<id>/tool.json` のみ。旧配置は検出せず、選択を実行許可とする。ツール本体の更新や削除は終了中に行い、旧フォルダーの自動削除や実行中ジョブの自動再送は行わない。

## Phase 1・2の検証

- `ExternalToolManagerTest` は旧配置の除外、新配置の破損、機能版と通信版、常駐・都度起動、設定の未指定・無効・有効を検証する。検出時に起動しない。
- `SongDownloadServiceTest` は偽の子プロセスでtools登録、楽曲追加通知、取消、パイプ閉塞、異常終了と再起動を検査する。`PreviewMusicProcessorTest` は同梱プレビューと、zip/rarから譜面と音源だけを取り出す処理を検査する。`brewerIntegrationTest` はzip/rarから生成した音がフォルダー版と一致すること、キャッシュ、中断時の後始末を実ツールで確認する。
- 実ツール連携にはプラグイン版の展開先、またはパーサー設定済みの旧版を指定する。未設定なら最後のタスクのみ省略する。異常終了ケースの MissingBrewerTestMain は意図したもの。

```sh
./gradlew regressionExternalToolManagerTest regressionSongDownloadServiceTest regressionPreviewMusicProcessorTest
./gradlew brewerIntegrationTest -PbrewerHome=/path/to/bmsbrewer
```

## Phase 3の設定と検証

「外部ツール連携」→「プラグイン」で再スキャンし、`song.download` と `preview.generate` の候補からそれぞれ選択する。選択後は保存前でも動作確認とGUI起動が可能。動作確認は別プロセスで initialize と shutdown を実行し、楽曲取得や生成を行わない。ゲーム起動時は保存された選択と互換性を確認する。

- `./gradlew regressionToolSettingsTest` で旧設定の読込・保存・再読込、実行元の切替、無効、欠落、破損、旧配置の除外、再導入、キャッシュ削除を検証する。
- `PlayConfigurationViewTest` はJavaFX上で英語と日本語のFXML、未選択・選択・解除と再スキャンを検証する。
- `brewerIntegrationTest` で生成時間別キャッシュと初回品質を確認する。
- `externalToolsIntegrationTest` では同じ生成エンジンを別ID・別名で登録し、選択の切り替え、生成・再生、選択したキャッシュだけの削除、元のIDに戻したときの再利用を確認する。

## Phase 4・5の配布物と検証

- 各製品の `./gradlew beatorajaZip` で作成した専用ZIPをホストのルートに展開する。BMSDripper側の `pluginSmoke` は新旧併存時の旧配置の除外、GUI導入通知、常駐ダウンロードとDB登録を一時環境で検証する。
- BMSBrewer側の `pluginCheck` は4形式の試聴素材、ホスト依存物、CLIとRPCの比較に対応する。圧縮素材の試験は `BMSBREWER_FIXTURE_FFMPEG` で素材生成用FFmpegを指定する。
- ホスト側では `./gradlew brewerIntegrationTest -PbrewerHome=/path/to/beatoraja/tools/bmsbrewer` を使う。依存物同梱版はホストの `lib/` がない一時環境で検証する。

## Phase 6の再実行手順

JavaFXを含むJDK 17で3プロジェクトを同じ親ディレクトリに置く。BMSDripperのリポジトリ名は `bmdownloader` とする。BMSBrewerとbmdownloaderの各ルートで `./gradlew beatorajaZip` を実行し、信頼できる専用ZIPを用意する。別の場所を使う場合は `-PbmsbrewerZip=絶対パス` と `-PbmsdripperZip=絶対パス` を指定する。WindowsのPowerShellでは各コマンドの `./gradlew` を `.\gradlew.bat` に置き換える。

以下をbeatorajaのルートで実行する。2行目はJavaFXとOpenGLが動作するデスクトップが必要。障害試験を含めて配布ZIPを5回別々に展開するので、数GBの空きを確保する。

```sh
./gradlew externalToolsIntegrationTest regressionPackagedGameFixtureTest regressionToolSettingsTest regressionExternalToolManagerTest regressionSongDownloadServiceTest
./gradlew packagedGameIntegrationTest -PexternalTools=true -PexternalToolsFaults=true
```

- 1行目は一時ホストの登録、両方なし、単独、共存、個別の無効化、取得中の試聴、重複拒否、異常終了後の再起動、DB登録後の生成、削除と再導入を検査する。実際に強制終了するのは、一時ホームの通知ファイルと試験JVMの直接の子の両方でPIDを照合したBMSDripperだけ。音声はAudioDriverへの再生・停止要求を観測する。
- 旧配置の除外と更新・切り戻しは1行目に `-PexternalToolsLegacy=true` を追加する。bmdownloaderの `./gradlew distZip` で作る `bmsdripper-0.1.0.zip` と、保存済みの `bmsbrewer-0.9.1.zip` を各製品の `build/distributions/` に置く。パスは `-PlegacyDripperZip` と `-PlegacyBrewerZip` でも指定可能。旧配置だけに戻すとBMSDripperは検出されない。
- 2行目は配布版のランチャーから実ゲームを起動する。通常時はlocalhostで取得要求を受け付け、生成音声の再生状態と演奏開始時の停止を確認した後に応答し、選曲復帰時にSHA-256で楽曲DBの1件を確認する。障害時は片方のRPC起動先だけを初期化時に終了または無応答になる試験用JVMへ差し替え、他方の機能と演奏・リザルト・選曲復帰・正常終了を検査する。通常時だけの実行は `-PexternalToolsFaults=true` を省く。
- 各回の `build-gradle/packaged-game/diagnostics/<実行名>/` に画面、ログ、`test-evidence-tools-pass`、`processes.txt` を保存する。後者で `status=PASS` と全PIDの `aliveBeforeCleanup=false` を確認する。OS・CPU・JDK、配布ZIPのSHA-256、旧版試験の有無、警告を記録する。音声出力は無効で、聴感や外部サイトとの通信は対象外。

### 2026-12-19の結果

旧配置の検出廃止前の記録。macOS 26.5.1 arm64、Liberica Full JDK 17.0.21.1、beatoraja 0.9.0、BMSDripper 0.1.0、BMSBrewer 1.0.0で、上記の両試験と旧版復帰、回帰試験4件が合格。再導入後も取得曲と導入履歴ID、生成WAVを維持した。実ゲーム5ケースで選曲復帰と監視対象の全プロセス終了を確認した。両ツールを入れない標準のゲーム試験でも既定スキンの `VL-Gothic-Regular.ttf` と `random/default.json` の欠落を確認した。Phase 7で下記の修正を行った。ZIPのSHA-256はBMSBrewerの `docs/release-1.0-ja.md` に記録した。

## Phase 7の公開準備

[利用者向けの導入・移行・復旧手順](external-tools-ja.md)を通常ZIPに同梱した。既定スキンは同梱済みの `font/VL-Gothic-Regular.ttf` を参照し、`random/default.json` を配布対象に追加した。2026-12-19のmacOS arm64で `distributionSmokeTest`、両ツールなしの起動、Phase 6の旧配置復帰と実ゲーム5ケースを再検査し、両警告が解消した。

Windows・Linuxでの共存と各配布物の条件を確認後、対応ソース、依存物の表示、OS別ハッシュとビルド識別子を揃えてホストを先に提供する。各プラグインは対応ホストへの案内を添えて個別に提供する。同じ0.9.0でもプラグイン画面を持たないビルドと区別する。今回の組合せとSHA-256はBMSBrewerの `docs/phase7-ja.md` に記録した。一般公開は未実施。

## Phase 8.1〜8.3　動的プレビュー高速化（8.1〜8.3実装済み）

[共通設計の第6節](external-tool-integration-design-ja.md)に従い、8.1 → 8.2 → 8.2.1 → 8.2.2 → 8.3の順に実装する。Phase 7の公開判定とは分け、各段階で同一条件の測定結果と回帰試験を残す。

| 段階 | 担当と変更 | 完了条件 |
| --- | --- | --- |
| 8.1 計測（実装済み） | beatorajaが選曲から再生要求まで、BMSBrewerが生成内部の内訳を記録 | 同梱・キャッシュ・新規起動・同一プロセス再利用を区別し、現行動作を基準に比較できる。再利用はこの段階では試験用クライアントで測る |
| 8.2 再利用（実装済み） | ホストでセッションと取消を管理し、生成器が対応を宣言 | 対応時は複数要求で初期化1回、非対応時は毎回終了。当時の60秒の待機終了、選択変更、演奏移行、異常終了・無応答後の復旧を検証し、子プロセスや作業ファイルが残らない |
| 8.2.1 待機期限撤廃（実装済み） | 未使用タイマーと選曲中の不要な終了を撤廃 | 60秒超の待機・フォルダ移動後も同じPIDで初期化1回。生成無効化・登録変更・画面離脱時は終了し、非対応版の動作を維持 |
| 8.2.2 演奏中の待機維持（実装済み） | ゲーム本体でセッションを管理し、選曲外の投入を禁止 | 演奏・リザルト中は生成ゼロ。復帰後は正常時に同じPIDを再利用。負荷比較に合格し、ゲーム終了後に子プロセス・作業ファイルが残らない |
| 8.3 先行生成（実装済み） | ホストで選曲後50msの照合、100〜150msの生成投入、400msの再生判定を分離 | 高速スクロール、A→B→A、同梱・キャッシュ命中、ZIP／RAR、OFF・NONE、ONCE・LOOP、演奏開始で誤再生・重複投入がない。高品質化が新規選曲を妨げない |

### Phase 8.1の測定手順

1. 計測対応の両製品をビルドする。BMSBrewerのルートで `./gradlew pluginCheck` を実行し、生成した専用ZIPを検証用ホストに展開する。
2. `BMS_PREVIEW_TIMING=1` を設定してゲームを起動し、標準エラーを含むログを保存する。通常時は未設定にする。生成器の標準エラーはホストのログにも転送される。ゲームの子プロセスのログを使い、同じ出力の二重取り込みを避ける。
3. beatorajaのルートから以下を実行する。2リポジトリは同じ親ディレクトリに置き、パスは実際のビルドに合わせる。

```sh
BMS_PREVIEW_TIMING=1 ./gradlew --console=plain regressionPreviewMusicProcessorTest brewerIntegrationTest \
  -PbrewerHome=/path/to/tools/bmsbrewer > preview.log 2>&1
python3 ../BMSBrewer/tools/preview-timing.py --log preview.log
```

`PREVIEW_TIMING` に続くJSONの `hostPid` と `selection` が選曲単位、`pid` と `id` が生成器プロセスとRPC要求の組。ホストは選曲からの経過μsを `us` に記録する。描画・音声スレッドからは容量4096件の非同期キューに渡し、満杯なら記録を捨てる。集計の `dropped` や `host.incomplete` があるログは完全な標本として扱わない。

- `selectionToPlay` は選曲から再生要求まで、`wait` は準備開始まで、`transition` は音声切替開始から再生要求まで。自動試験から直接 `start` を呼ぶ場合は実際の選曲待ちを含まない。継続再生は `continued` に分ける。
- `host.selectionTimer` はゲーム内の選曲タイマーの経過値。タイマーが無効なときは `host.timerOff` に計上する。選曲時刻との差に400msを足さない。実ゲームの合成譜面試験1件ではタイマーが無効で、選曲から準備まで194ms、準備から生成完了・保存まで356ms、音声切替に186ms、再生要求まで計744msだった。音声デバイスへの出力は無効。Phase 8.3でタイマーの再設定条件とフェードを再確認する。
- `host.cancelToClose` は取消後に生成プロセスを閉じた記録がある場合の経過時間。実際のCPU処理停止や実音の開始は別途測る。高品質化は初回再生に加算しない。

### Phase 8.2の検証手順（待機期限撤廃前）

- 8.1と同じコマンドで計測する。新規起動は `host.fresh`、再利用は `host.reused`。同じPIDで初期化が1回、異なる要求IDで2曲目が再生されることを確認する。`retained` は応答後もプロセスを保持した記録。保持中の時間は生成時間に含めない。`host.cancelToAck` は取消送信から終端応答まで。
- `BMS_TEST_PREVIEW_IDLE=1` を追加した旧 `brewerIntegrationTest` は待機終了を検証した。対応版で高品質化を無効にし、最後の応答から約60秒で終了することを確認した。通常の試験は待機を省略する。
- 同試験内の `PreviewSessionTest` は能力の省略・false・文字列・true、取消への応答と無応答、異常終了、応答ID不一致、登録削除を検証する。試験用生成器の取消応答時は同一PIDを維持し、500ms応答がない場合は停止して次の要求で新しいPIDに切り替わる。
- `externalToolsIntegrationTest` と `packagedGameIntegrationTest -PexternalTools=true` ではBMSDripperと併用し、演奏移行と終了後の子プロセス残存を確認する。Phase 8.3の先行生成は未適用。

### Phase 8.2.1〜8.2.2の検証手順

1. 8.2.1では8.1のコマンドに `BMS_TEST_PREVIEW_IDLE=1` を追加する。再利用対応版でQUALITYを切り、初回再生から62秒待ってフォルダを移動し、別の未生成曲を選ぶ。個別起動時の区間・WAVと照合する。`python3 ../BMSBrewer/tools/test-preview-timing.py --idle preview.log` で同じPIDの初期化1回と生成要求ID 2・3を確認する。同梱・キャッシュのみでは未起動、OFF・NONE・生成器変更時は終了することも確認する。
2. 8.2.2では配布版で選曲→演奏→リザルト→選曲を繰り返す。配布版では待機中に演奏に移り、復帰後の別譜面生成を確認する。`brewerIntegrationTest` の試験用生成器ではFASTと遅延QUALITYの処理中に選曲画面を終了させ、取消応答と古い再生要求の破棄を確認する。無応答時は500msで停止し、異常終了時も選曲復帰後の必要時まで再起動しない。
3. 同じ環境・譜面・音声設定で8.2.1の離脱時終了と8.2.2の待機維持を比較する。演奏開始時間、フレーム時間の中央値・95パーセンタイル・最大値、音切れ・バッファ不足、生成器CPU、常駐メモリ、GC停止時間、ハンドル数を記録する。演奏中の生成要求ゼロ、再現する描画・音声の悪化や継続的な資源増加がないことを確認して常駐を有効にする。

#### 8.2.2の比較試験

両プラグインのZIPを指定し、`BMS_PREVIEW_TIMING=1` と `BMS_TEST_PREVIEW_PLAY=baseline`（離脱時終了）または `reuse`（常駐）で `./gradlew packagedGameIntegrationTest -PexternalTools=true` をそれぞれ実行する。通常の試験は両変数を未設定にする。比較試験はOpenAL Softのwave出力が必要。実デバイスの音量設定には触れない。

各試験で `build-gradle/packaged-game/diagnostics/latest.txt` に記録されたサブディレクトリを控え、次のコマンドに指定する。

```sh
python3 ../BMSBrewer/tools/test-preview-timing.py --baseline "$BASELINE_DIR" --reuse "$REUSE_DIR"
```

各条件で2回演奏し、選曲復帰ごとに別の譜面を生成する。PID、要求順序、再生・生成の停止、終了時の子プロセス、3秒の連続音のWAV出力を確認する。演奏開始時間は選曲決定から演奏タイマーを最初に観測したフレームまで。フレーム間隔には試験の画面キャプチャも含む。GCはゲームと生成器を別々に集計する。macOSでは `PREVIEW_WORKER` に出た生成器のPIDについて、約1秒ごとに時刻（UNIX秒）、PID、累積CPU時間、RSS（KiB）、CPU使用率、ファイル記述子数を空白区切りで `resources.log` に記録して比較先ディレクトリに置くと、演奏区間の標本を集計できる。

macOS arm64・JDK 17の同一ビルドで各2回演奏した。常駐時は3譜面を同一PIDで処理し、選曲外の新規生成と終了後の子プロセス残存は0件。フレーム間隔の95パーセンタイルは常駐で21.42／21.30ms、離脱時終了で21.40／21.43ms。両条件で3秒の試験音に5ms単位の途切れは検出されなかった。実デバイスのバッファ不足と長時間の負荷は別途確認が必要。詳細はBMSBrewerの設計書「Phase 8.2.2の比較結果」を参照。

### Phase 8.3の検証結果

macOS arm64・JDK 17、合成BMS、FAST・30秒、60fps設定、BMSDripper併用。8.2.2の保存ログと同じ配布版試験で、選曲から `AudioDriver.play` 呼び出しまでを比較した。各行は初回1件・再利用2件で、単位はms。

| 試験 | 初回 | 再利用の中央値 |
| --- | ---: | ---: |
| 8.2.2 常駐 | 728.9 | 636.6 |
| 8.3 旧版試験と並行 | 512.1 | 456.7 |
| 8.3 単独 | 477.0 | 457.9 |

8.3では各試験で生成器の初期化は1回、生成要求は同一PIDで3回。選曲後400ms未満の再生、演奏・リザルト中の生成、終了後の子プロセス残存は0件。初回は目標の500msを超える場合がある。OpenAL SoftのWAV出力で演奏中の3秒の試験音を検査した。試行数は少なく、実曲・他OS・実デバイスの発音開始は未測定。

初期バーの構築中はプレビューを予約せず、画面準備完了後から受け付ける。`brewerIntegrationTest` でA→B→A、短い選曲の取消、同梱音源の追加、キャッシュ、OFF・NONE・ONCE・LOOP、ZIP／RAR、同じWAVの継続再生、QUALITY中の再選曲を確認した。8.3の `host.selectionTimer` は選曲から再生前の再検証までの単調時計による経過時間。

### 生成直後の重複検査の省略

生成したプレビューは、保存前と再生直前の2回、WAVのハッシュ・形式と全素材のサイズ・更新日時を検査していた。Windows実機のログ（FAST 5件）では2回目に平均133ms、最大196msかかった。

生成時の検査完了から500ms以内なら、生成した `BrewerCache` に限り2回目を省き、WAVの存在だけを確認する。500msは選曲から400msの再生判定を待つ間も含められる長さ。キャッシュから再生する場合と500msを過ぎた場合は、従来通り全項目を検査する。`BrewerCache` は選曲ごとに作るため、検査結果は次の選曲に残らない。

macOSで実曲29件をFASTで新規生成し、`gate` から `queued` までは平均32.4msから0.5msになり、再生したWAVは変更前と一致した。Windows実機のFAST 4件では平均8msだった。

### 起動の引き継ぎと検査の並列化

Windows実機のログで、次の2点が分かった。

- 起動から初期化の応答まで約0.4〜0.5秒かかる。その途中で選曲が変わるとプロセスを終了していたため、選曲を続けて切り替えると起動が繰り返された（3回連続で破棄）。
- 生成後の検査は平均241ms、1,196ファイルの曲で335ms。ファイル数にほぼ比例して延びた。

対応は次の通り。

- `initialize` の応答待ちをセッションに残す。待つ間に選曲が変わってもプロセスは終了せず、次の生成が同じ応答を待つ。応答がないまま10秒経つと終了する。生成無効化・登録変更・ゲーム終了時は従来通り終了する。`sessionReuse` のない生成器も初期化中は残し、生成を1回行った後に終了する。単発の利用では従来通り残さない。
- 起動中に選曲画面を離れた場合も初期化だけは続く。演奏中に生成を要求しない点は変わらない。
- 素材の検査は項目を減らさず、WAVの検査と合わせて最大4本の低優先度スレッドに分ける。種類・サイズ・更新日時は1回の属性取得で調べる。キャッシュ照合にも同じ処理を使う。

計測の `host.reused` には、前の選曲で起動し、初期化が終わっていないプロセスを引き継いだ場合も含まれる。

macOSで3曲を200msずつで切り替え、4曲目で止めた6回では、起動は4回から1回になり、4曲目の再生までは中央値1.34秒から0.94秒になった。実曲30件の新規生成では生成後の検査が平均47msから36msになり、WAVはすべて変更前と一致した。**この2点のWindows実機での効果は未計測。**

### 性能目標と試験条件

- 選曲から再生要求まで通常400〜500msを目指す。準備開始からキャッシュ再生可能まで30ms以内。キャッシュミス時は起動開始から初回FAST応答まで500ms以内、再利用時は要求からFAST応答まで100〜200msを目安とする。取消から処理停止まで100ms以内を目指し、演奏中の生成CPU使用率は0%を目標とする。これらは設計目標で、通信の強制終了期限とは分ける。
- FAST・30秒・WAVで、合成BMSのほか実譜面、BMSON、圧縮音源、アーカイブを区別する。OS・CPU・JDK・ビルド・素材数・試行数を記録し、同じ条件で中央値と95パーセンタイル、取消率、失敗数、メモリ使用量を比較する。待ち時間削減と併せて、描画や演奏への影響、出力音声の一致を確認する。
- 既存の生成器を選択する場合とBMSDripper併用時も回帰試験する。キャッシュ索引化、ミックス処理変更、PCM共有・並列化、隣接曲の先読みは今回の対象外。

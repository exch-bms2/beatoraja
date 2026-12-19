# beatoraja 外部ツール開発ロードマップ

[共通設計](external-tool-integration-design-ja.md)を採用。Phase 5までのホスト連携と個別の配布ZIPを実装。Phase 6はmacOSで検証済み。Windows・Linuxでの実行が残る。

| 段階 | 主担当 | 完了条件 |
| --- | --- | --- |
| 1 共通仕様（実装済み） | beatoraja | 両製品のtool.json、旧定義、設定移行、機能版、プロセス寿命のテストデータを揃える |
| 2 共通基盤（実装済み） | beatoraja | ExternalToolManagerに登録・通信・起動を分離。既存のDownloaderProcessとBrewerClientの通信、通知、取消、異常終了の回帰試験に通る |
| 3 設定と移行（実装済み） | beatoraja | 外部ツール画面と機能別選択を実装。未承認時に起動せず、旧配置の無視、欠落、破損、無効設定を検証する |
| 4 ダウンローダー（実装済み） | BMSDripper | 新ZIPから常駐とGUIが動作し、履歴・楽曲を維持してDB更新が一度だけ反映される |
| 5 プレビュー（実装済み） | BMSBrewer | 新ZIPからパーサーを自動解決し、同梱優先とキャッシュ、オンデマンド生成を検証する |
| 6 統合試験（進行中） | 3者 | Windows・macOS・Linuxで片方のみ、両方、両方なし、更新、削除、再導入を試験。取得中の選曲・演奏開始、片方のクラッシュや応答停止でも他方とゲームを継続できる |
| 7 公開（準備中） | 3者 | 対応版の組合せ、移行・復旧手順、既知の制約を明示。各製品の配布条件を確認し、対応ホストを先に提供した上で両ZIPを個別に公開する |

登録は `tools/<id>/tool.json` のみ。旧配置は検出せず、移行時には明示的な許可を求める。ツール本体の更新や削除は終了中に行い、旧フォルダーの自動削除や実行中ジョブの自動再送は行わない。

## Phase 1・2の検証

- `ExternalToolManagerTest` は旧配置の除外、新配置の破損、機能版と通信版、常駐・都度起動、設定の未指定・無効・有効を検証する。検出時に起動しない。
- `SongDownloadServiceTest` は偽の子プロセスでtools登録、楽曲追加通知、取消、パイプ閉塞、異常終了と再起動を検査する。`PreviewMusicProcessorTest` は同梱プレビューと、zip/rarから譜面と音源だけを取り出す処理を検査する。`brewerIntegrationTest` はzip/rarから生成した音がフォルダー版と一致すること、キャッシュ、中断時の後始末を実ツールで確認する。
- 実ツール連携にはプラグイン版の展開先、またはパーサー設定済みの旧版を指定する。未設定なら最後のタスクのみ省略する。異常終了ケースの MissingBrewerTestMain は意図したもの。

```sh
./gradlew regressionExternalToolManagerTest regressionSongDownloadServiceTest regressionPreviewMusicProcessorTest
./gradlew brewerIntegrationTest -PbrewerHome=/path/to/bmsbrewer
```

## Phase 3の設定と検証

「外部ツール連携」→「プラグイン」で再スキャンし、`song.download` と `preview.generate` の候補からそれぞれ選択し、個別に許可する。許可後は保存前でも動作確認とGUI起動が可能。動作確認は別プロセスで initialize と shutdown を実行し、楽曲取得や生成を行わない。ゲーム起動時は保存された選択と許可を確認する。

- `./gradlew regressionToolSettingsTest` で旧設定の読込・保存・再読込、実行元の切替、無効、欠落、破損、旧配置の除外、再導入、キャッシュ削除を検証する。
- `PlayConfigurationViewTest` はJavaFX上で英語と日本語のFXML、未承認・許可・取消と再スキャンを検証する。
- `brewerIntegrationTest` で生成時間別キャッシュと初回品質を確認する。
- `externalToolsIntegrationTest` では同じ生成エンジンを別ID・別名で登録し、許可の分離、生成・再生、選択したキャッシュだけの削除、元のIDに戻したときの再利用を確認する。

## Phase 4・5の配布物と検証

- 各製品の `./gradlew beatorajaZip` で作成した専用ZIPをホストのルートに展開する。BMSDripper側の `pluginSmoke` は新旧併存時の旧配置の除外、GUI導入通知、常駐ダウンロードとDB登録を一時環境で検証する。
- BMSBrewer側の `pluginCheck` は4形式の試聴素材、ホスト依存物、CLIとRPCの比較に対応する。圧縮素材の試験は `BMSBREWER_FIXTURE_FFMPEG` で素材生成用FFmpegを指定する。
- ホスト側では `./gradlew brewerIntegrationTest -PbrewerHome=/path/to/beatoraja/tools/bmsbrewer` を使う。専用ZIPの試験時には同じホストの `lib/jbms-parser.jar` と `lib/jflac-codec-1.5.3.jar` も一時環境へ複製する。運用時は両JARを元の場所から直接参照する。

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

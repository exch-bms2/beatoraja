# 外部ツール連携設計書

2026-12-13の調査を基に、BMSDripperとBMSBrewerの共通配置を採用した。ホストの登録、共通通信、設定移行を実装済み。各ツールの専用ZIPと連携済み。macOSで統合試験を実施。Windows・Linuxの確認と公開準備を進める。[導入・復旧手順](external-tools-ja.md)を通常ZIPに同梱する。[開発ロードマップ](external-tool-roadmap-ja.md)を参照。

## 1. 調査結果

### PREVIEW建設

- 公式ページ: https://www.lm-t.com/content/preview-builder/index.html
- 調査対象: 同ページから配布される `preview-builder-1.0.2.zip` のREADMEとファイル一覧。
- beatorajaの設定からBMSの場所を取得し、プレビューのない曲を一括生成・配置する。
- 公式ページとREADMEには、譜面単位のCLI、ヘッドレス実行、IPC、進捗・終了通知の仕様は記載されていない。「実装されていない」とまでは断定しない。
- READMEの対応OSはWindows 11。Windows用JRE・FFmpegを同梱する。macOS/Linux対応は確認できない。
- READMEに改変・逆コンパイル・逆アセンブル禁止の記載がある。内部クラスの呼び出しや改変を前提にしない。
- 現行版で保証できる連携は利用者によるGUI起動・操作と、生成後の再スキャンまで。個別生成を自動化するには作者が提供する入口が必要。

### beatoraja / BMSDripper

- `docs/song-downloader-protocol-ja.md`: stdio / UTF-8 NDJSON / JSON-RPC 2.0。
- `DownloaderManifest`: OS別の配列コマンド、任意のGUIコマンド、明示的な有効化。
- `DownloaderProcess`: 非同期通信、応答ID、1 MiB制限、stderrログ、タイムアウト、終了処理。
- `SongDownloadService`: キュー、重複抑止、同時実行制御、再起動、ダウンロード固有の検証とイベント。
- `library/added`: 要求外で追加された譜面を通知する。生成された音源の通知にそのまま流用しない。
- 楽曲DB更新では `preview*` / `_preview*` のwav/ogg/mp3/flacを検出し、既存譜面のpreview項目を更新する経路がある。
- `PreviewMusicProcessor` はSongDataのpreviewを楽曲リソースとして解決して再生する。

## 2. 方針

通信の共通基盤、用途別サービス、外部実装の3層にする。Javaクラスや内部DBスキーマを外部実装の契約にしない。

```text
選曲・設定UI
  ├─ SongDownloadService ─ ダウンロード用の検証・DB登録
  └─ PreviewGenerationService ─ 音源の検証・キャッシュ・再生通知
               ↓
  ExternalToolManager（ToolRegistry / ToolProcess）
               ↓ stdio JSON-RPC
  BMSDripper / 対応生成ツール / 既存CLIを包むアダプター
```

GUIだけのツールは別経路で起動する。RPCに対応していると装わない。

## 3. 共通化する範囲

| 共通基盤 | 用途別に残すもの |
| --- | --- |
| マニフェスト、OS別コマンド解決、GUI起動 | 要求・応答の内容、エラーの意味 |
| プロセス起動、JSONの送受信、応答ID、ログ | ダウンロードのハッシュ照合とDB登録 |
| 制御要求のタイムアウト、終了、キャンセル通知 | プレビューの入力鮮度・音源検証・キャッシュ |
| 有界キュー・実行枠の仕組み | 優先度、同じ仕事の識別、再試行の可否 |

再起動は共通化しても、処理途中のジョブを自動再送しない。ダウンロード・生成とも副作用と完了状況を用途側で判断する。
選曲の変更は「結果への関心がなくなった」ことであり、生成ジョブのキャンセルとは分ける。同じ仕事を複数画面・一括処理が共有できるようにする。

## 4. 登録と互換性

beatorajaのルートに各プラグインZIPを展開し、`tools/<id>/tool.json` を登録点とする。ツールごとのディレクトリを作業場所とし、起動元のカレントディレクトリには依存しない。両製品は独立して更新できる。

| フォルダー名とid | capabilities | lifecycle | 担当 |
| --- | --- | --- | --- |
| `bmsdripper` | `song.download` v1、`library.notify` v1 | `persistent` | 有効な間は常駐。取得、導入、楽曲追加通知 |
| `bmsbrewer` | `preview.generate` v1 | `on-demand` | 必要時に起動。生成終了後に終了 |

### 登録仕様

`manifestVersion` は1。新しい両製品の定義は `id`、`name`、`version`、`lifecycle`、`capabilities`、`rpc.protocol`、`rpc.command`、任意の `gui` を含む。idは [既存の識別子規則](song-downloader-protocol-ja.md) に従い、フォルダー名と一致させる。通信版と機能版は個別に判定する。次は構造例で、実配布では対象OSすべてのコマンドを含める。

```json
{
  "manifestVersion": 1,
  "id": "bmsdripper",
  "name": "BMSDripper",
  "version": "0.1.0",
  "lifecycle": "persistent",
  "capabilities": {"song.download": [1], "library.notify": [1]},
  "rpc": {
    "protocol": [1],
    "command": {"linux": ["${java}", "-cp", "lib/*", "io.github.exch.bmsdripper.Main", "--stdio"]}
  },
  "gui": {"linux": ["${java}", "--add-modules", "javafx.controls", "-cp", "lib/*", "io.github.exch.bmsdripper.Main"]}
}
```

ToolRegistryは起動時と再スキャン時に定義のみを読み、対応OS、バージョン、依存物を確認する。ToolProcessは先頭の `${java}` と既存の `java` をホストのJava実行ファイルに解決し、シェルを介さず引数配列で起動する。GUIとstdioは別プロセス。ツール間でクラスパスやプロセスを共有しない。プロセス分離はOSサンドボックスではない。

### BMSBrewerの依存物と編集画面

プラグイン版では任意の `hostLibraries` にホスト直下の `lib/` にあるJAR名とSHA-256の対応を宣言する。現在は `jbms-parser.jar` と `jflac-codec-1.5.3.jar` が対象。再スキャン時にホストが欠落・不一致を表示し、起動時には子プロセスが読み込み前に再検証する。ハッシュは対応版の判定に使い、配布元の認証は行わない。実行許可とAUTOまたはONを選択後、「設定画面を開く」でGUIを起動できる。選曲時のWAV生成ではFFmpegを起動しない。

### 設定画面と起動条件

ランチャーの「外部ツール」に名前、版、状態、利用できない理由を表示する。有効化、機能別の使用先選択、GUIを開く、設定、動作確認、再スキャン、toolsフォルダーを開く操作を提供する。検出だけでは起動せず、初回は利用者の明示的な有効化を必要とする。未承認の実行元に切り替える場合も確認する。

プレビューは新規設定で `AUTO`（承認済みで利用可能な場合に使用）、`ON`（利用不能なら警告）、`OFF`（無効）を選ぶ。旧 `bmsBrewerEnabled` のtrueとfalseはそれぞれONとOFFに引き継ぐ。旧設定がなければAUTO。いずれも `songPreview=NONE` なら再生しない。時間、品質、キャッシュ容量・削除、待機中の高品質化を設定できるようにする。同梱プレビューを優先する。

### Phase 3の保存仕様

- 「外部ツール連携」→「プラグイン」で設定する。`downloader` は選択ID、`downloaderApproval` は許可した登録元 `tools/<id>` を保持する。空欄や旧配置の許可は未承認として扱う。登録ディレクトリのシンボリックリンクは拒否する。許可は同じ配置の更新・再導入後も有効で、バイナリの署名や内容の同一性は検証しない。
- `previewProvider` は選択ID（空なら未選択）、`previewApprovals` はプレビュー生成を許可したIDの配列、`previewMode` はAUTO／ON／OFF。選択と許可を独立して保存し、別IDの許可を流用しない。未検出・非互換の場合は他のツールに切り替えない。
- 旧設定の `brewerApproved` は `bmsbrewer` 専用の許可へ移行する。さらに古い `bmsBrewerEnabled` だけの場合はtrueなら承認済み、falseなら未承認とする。他の生成器を選択中は旧版向けの両フラグをfalseで保存する。
- `brewerSeconds` は5〜30秒、`brewerQuality` は fast / standard / quality、`brewerCacheMiB` は32〜8192 MiB、`brewerUpgrade` は待機中の高品質化。初期値は30秒、fast、512 MiB、有効。各設定値は生成器間で共通。キャッシュは `cache/<id>/` 配下に分離し、容量制限と削除は選択中のIDにのみ適用する。生成時間ごとにキャッシュを分け、指定品質以上のキャッシュを優先する。上限は新規保存時に適用する。削除は確認後に生成済みのキャッシュだけを対象とする。

### 旧版との共存

- 登録対象は `tools/<id>/tool.json` に限定する。設定 `downloader` の選択IDと空文字による無効を保持する。ダウンロードのprotocol 1と `library/added` は変更しない。
- `downloader/` は走査しない。新配置が欠落・破損・非互換の場合は該当機能を停止し、設定は保持する。
- 既存の `tools/bmsbrewer/tool.json` はidとlifecycleが省略されている。従来の名前、配置、機能と通信版が一致するときだけ `bmsbrewer` と `on-demand` を補う。
- ホストはツールの設定、導入履歴、楽曲を移動・削除しない。BMSDripperのGUIにはホスト位置を明示できるようにし、BMSBrewerには互換性を確認できるパーサーの参照先を渡す。独立JARのない配布形態は別途検証する。

## 5. 新規RPCの契約

以下は将来の新規ツール向けの提案。既存2製品の初期化・通知・終了の契約は各アダプターで維持し、未対応メソッドを必須にしない。

- 本体だけが要求を送る。ツールは応答と通知を送る。
- `initialize` でhost・locale・通信バージョンと、必要な作業ディレクトリだけを渡す。
- 応答で実際に使えるcapabilityのバージョンと同時実行数を返す。マニフェストとの共通部分だけを使う。
- `shutdown`、`$/cancelRequest`、stdioのフレーミングは既存方式を踏襲する。
- 制御要求は10秒。生成要求は完了まで未応答にでき、別の運用上限を設ける。
- `tool/ping` で通信応答性を確認する。進捗が止まっただけでは異常終了にしない。
- `task/progress` はrequestId、phase、任意のcompleted/total、短いmessageを持つ。通知は100ms以上間隔を空ける。
- cancellationは協調的。キャンセル後の正常完了も受理して検証する。期限後も止まらない場合のプロセス終了は、そのプロセスが担当する他ジョブも失敗させる。
- 生音声はJSONに入れず、ファイルとして渡す。stdoutはプロトコル専用、ログはstderr。

## 6. preview.generate v1

任意のIDで登録できる。例として `tools/example/tool.json` を示す。対応OSの起動コマンドを定義する。GUIは任意。

```json
{
  "manifestVersion": 1, "id": "example", "name": "Example Preview", "version": "1.0.0",
  "lifecycle": "on-demand", "capabilities": {"preview.generate": [1]},
  "rpc": {"protocol": [1], "command": {"linux": ["./example", "--stdio"]}}
}
```

`initialize` の結果は `protocolVersion` が1、`maxConcurrent` が正数で、`capabilities["preview.generate"]` に1、`audioFormats` に `wav`、`generationModes` に選択した品質を含むこと。動作確認と生成で同じ判定を使用する。生成要求の例を示す。

```json
{
  "jsonrpc": "2.0", "id": 7, "method": "preview/generate",
  "params": {
    "chart": {"path": "D:/BMS/Song/main.bms", "sha256": "<64 hex>"},
    "outputDirectory": "D:/beatoraja/cache/example/job-<id>",
    "acceptedFormats": ["wav"], "type": "audio",
    "mode": "fast", "duration": 30, "preset": "auto"
  }
}
```

応答例:

```json
{
  "jsonrpc": "2.0", "id": 7,
  "result": {
    "file": "preview.wav",
    "generatorVersion": "1.0.0", "mode": "fast", "duration": 10.0,
    "dependencies": [
      {"path": "D:/BMS/Song/main.bms", "size": 1234, "mtimeMillis": 1000},
      {"path": "D:/BMS/Song/kick.wav", "size": 5678, "mtimeMillis": 2000}
    ]
  }
}
```

- `generatorVersion` は登録した版に一致させる。出力は48 kHz・16 bit・ステレオのPCM WAVで、`duration` は実際の秒数を返す。
- 外部側が譜面を解析し、区間選択・ミックス・フェード・音量調整を担当する。
- 生成器が `initialize` の `missingPolicies` に `skip` を含めた場合、ホストは要求に `"missing": "skip"` を加える。生成器は見つからない音源と長さ0の音源の発音だけを除いて生成し、探した未存在のパスを `absentDependencies` に返す。破損や不正パス、鳴らせる音が1つもない場合はエラーにする。宣言しない生成器には送らない。
- presetは生成ツールが管理する。詳細設定は外部GUIに置く。
- 作業ディレクトリは本体がジョブごとに作る。外部側はファイルを閉じてから応答する。
- 本体は相対パスの逸脱・シンボリックリンクを拒否し、通常ファイル、サイズ上限、実際のデコード、長さ上限を確認する。
- 入力の変更がないことを再確認してから、本体が管理する最終キャッシュへ移す。生成音源で配布元のpreviewを上書きしない。
- dependenciesは使用した入力ファイルの一覧。生成器は処理開始時に取得して完了時に変化を検出する。欠けると正確な再利用判断ができない。
- size/mtime方式は通常の変更検出用。厳密な一致が必要なら入力の内容ハッシュを追加する。
- キャッシュキーは譜面の識別情報、ツールID・バージョン、preset・設定の指紋を含め、dependenciesで鮮度を検証する。
- #RANDOMの選択条件もキャッシュ条件に含める。v1で非対応なら明示的なunsupportedを返す。
- zip/rar内の譜面は、ホストが `cache/<id>/source-*` に作業コピーを作り、その実パスを `chart.path` に渡す。生成器側の対応と通信仕様の変更は不要。
  - 展開するのは選択した譜面と、その譜面のフォルダー以下にあるWAV・Ogg Vorbis・MP3・FLACだけ。相対配置を保つ。動画、画像、他の譜面は渡さないため、生成器はそれらを前提にしない。
  - 展開後の合計は1 GiBまで。空き容量を256 MiB残せない場合も中止する。
  - 作業コピーは成功、失敗、選曲変更のいずれでも削除する。強制終了で残ったものは、1時間以上経過していれば次の展開時に削除する。
  - キャッシュはアーカイブの実パス、エントリー名、サイズ、更新日時で照合する。ヒット時は展開も生成器の起動も行わない。生成器が返すdependenciesは作業コピーに対して検証し、保存しない。
- 選曲時は同梱previewを優先し、次に有効な生成キャッシュを探す。どちらもなければ選曲BGMを流したまま背景生成する。
- 自動生成は任意設定、選曲の短い滞留後に開始、同時実行は初期値1。プレイ開始時は新規投入を停止する。
- 完成時は選択中の譜面・選曲画面・プレビュー設定を再確認してから再生へ反映する。

## 7. PREVIEW建設との段階的な連携

### 現行版

1. 利用者が登録したWindowsのexeを「外部ツールを開く」で起動する。
2. 生成操作はPREVIEW建設のGUIで行う。
3. 利用者がbeatorajaの「プレビューを再検出」を実行し、対象ルートを背景スキャンする。
4. preview項目を更新し、選曲画面のキャッシュを更新する。

GUIプロセスの終了を生成完了とは扱わない。部分書き込み中の音源を取り込まないよう、初期版は生成完了後の手動再検出にする。
beatorajaから設定ファイルを偽造したり、GUI操作を自動化したり、内部クラスを呼び出したりしない。

### 作者側に依頼する最小インターフェース

`--request <request.json> --result <result.json>` のような個別生成CLIがあればよい（名称は提案）。
譜面パス、出力先、presetを入力とし、生成ファイル、依存入力、成功/失敗を機械可読形式で返す。
非対話実行、終了コード、出力確定のタイミング、キャンセル方法を定義してもらう。
stdioアダプターがCLI起動・終了監視・結果検証を担当すれば、作者にJSON-RPCの実装まで求めずに済む。
GUIしかない段階では、このアダプターだけで自動生成を実現できるとはしない。

## 8. 実装順と確認事項

[開発ロードマップ](external-tool-roadmap-ja.md)に沿ってホストの共通基盤を先行する。PREVIEW建設のGUI登録、再検出、作者とのCLI・IPC調整は独立した後続項目とする。既存2製品の移行条件には含めない。

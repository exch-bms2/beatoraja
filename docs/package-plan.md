# パッケージ再編の移動先

手順4で動かすクラスの一覧です。AからEまで、すべて済んでいます。Eは手順5-7で動かしました。
パッケージ名は `bms.player.beatoraja` からの相対で、「（直下）」は `bms.player.beatoraja` そのものです。

## まとめ

| 組 | 内容 | クラス数 | 公開範囲を広げるメンバー | 逆向きの依存（今25件） |
|---|---|--:|--:|---|
| A | 共通の道具と診断 | 18 | 8 | - |
| B | スコア・難易度表・曲のプレビュー | 22 | 8 | 3件減る |
| C | スキンの文字とフォント | 18 | 11 | - |
| D | 画面ごとのスキン部品 | 44 | 9 | 3件減る |
| E | 判定とゲージ（手順5と一緒に行う） | 20 | 25 | - |

AからDの102クラスを、組ごとに1コミットで動かします。Eの20クラスは後に回し、[手順5-7](class-split-plan.md)で動かしました。

| パッケージ | 今のファイル数 | A〜Dの後 |
|---|--:|--:|
| （直下） | 60 | 29 |
| `play` | 60 | 42 |
| `skin` | 58 | 40 |
| `select` | 28 | 16 |
| `result` | 14 | 5 |
| `config` | 12 | 4 |
| `external` | 6 | 2 |

「公開範囲を広げるメンバー」は、同じパッケージ内だけで使えたメソッドやフィールドのうち、移動後に`public`が必要になる数です。
コンパイル済みのクラスから数えた試算で、テストだけが使うものは含みません。

## 移動先

### A. 共通の道具と診断

画面にもスコアにも関係しない部品です。依存がほぼ一方向で、最も安全に動かせます。

| 移動先 | 今の場所 | クラス |
|---|---|---|
| `util`（共通の道具） | （直下） | `SafeFiles`, `SQLiteDatabaseAccessor`, `PooledSQLiteDataSource`, `ResourcePool`, `DisposableObject`, `Validatable`, `GlfwWindowSupport`, `Resolution`, `ShaderManager`, `Lwjgl3GameApplication` |
| `util`（共通の道具） | `external` | `DesktopActions`, `AwtDesktopActions` |
| `diagnostics`（診断） | （直下） | `DrawDiagnostics`, `StartupDiagnostics`, `DistributionDiagnostics`, `FramePacingDiagnostics`, `MemoryDiagnostics`, `PackagedRuntimeProbe` |

### B. スコア・難易度表・曲のプレビュー

データの読み書きをまとめます。`select`と`external`に混ざっていた読み書き用のクラスも移します。

| 移動先 | 今の場所 | クラス |
|---|---|---|
| `score`（スコアとリプレイ） | （直下） | `PlayDataAccessor`, `RuleScoreStore`, `ScoreDatabaseAccessor`, `ScoreDataLogDatabaseAccessor`, `ScoreLogDatabaseAccessor`, `RivalDataAccessor`, `ScoreDataProperty`, `ScoreTrophies`, `PlayerData`, `PlayerInformation`, `ReplayData` |
| `score`（スコアとリプレイ） | `select` | `ScoreDataCache` |
| `score`（スコアとリプレイ） | `external` | `ScoreDataImporter` |
| `table`（難易度表とコース） | （直下） | `TableDataAccessor`, `LocalTableFile`, `CourseDataAccessor` |
| `table`（難易度表とコース） | `external` | `BMSSearchAccessor` |
| `song.preview`（曲のプレビュー再生） | `select` | `PreviewMusicProcessor`, `BrewerClient`, `BrewerCache`, `PreviewTiming` |
| `ir`（IR） | （直下） | `IRStartup` |

### C. スキンの文字とフォント

`skin`のうち、文字の描画とフォントの18クラスです。フォントだけを別にする案は、50件以上のメンバーの公開が必要になるため見送りました。

| 移動先 | 今の場所 | クラス |
|---|---|---|
| `skin.text`（文字とフォント） | `skin` | `BitmapFontCache`, `BitmapFontLoader`, `FallbackFontPolicy`, `FontCoverage`, `FontGeneratorPool`, `FontRenderRetirement`, `FontSession`, `GlyphProvider`, `MissingGlyphMapper`, `SkinFontSource`, `SystemFallbackGlyphs`, `SystemFontFactory`, `SkinText`, `SkinTextBitmap`, `SkinTextClipboard`, `SkinTextFont`, `SkinTextImage`, `SkinTextInput` |

### D. 画面ごとのスキン部品

各画面のパッケージから、スキンの読み込みと描画の部品を`<画面>.skin`へ分けます。打鍵の記録とお気に入りの画面も移します。

| 移動先 | 今の場所 | クラス |
|---|---|---|
| `play.skin`（プレイ画面のスキン） | `play` | `PlaySkin`, `PlaySkinLoaders`, `JsonPlaySkinObjectLoader`, `LR2PlaySkinLoader`, `PomyuCharaLoader`, `SkinBGA`, `SkinGauge`, `SkinHidden`, `SkinHitErrorVisualizer`, `SkinJudge`, `SkinNote`, `SkinNoteDistributionGraph`, `SkinOffsetSettings`, `SkinTimingVisualizer`, `SkinAdjustmentOverlay` |
| `select.skin`（選曲画面のスキン） | `select` | `MusicSelectSkin`, `SelectSkinLoaders`, `JsonSelectSkinObjectLoader`, `LR2SelectSkinLoader`, `BarListSource`, `SkinBar`, `SkinDistributionGraph` |
| `result.skin`（リザルト画面のスキン） | `result` | `MusicResultSkin`, `CourseResultSkin`, `ResultSkinLoaders`, `JsonResultSkinObjectLoader`, `JsonCourseResultSkinObjectLoader`, `LR2ResultSkinLoader`, `LR2CourseResultSkinLoader`, `RankingListSource`, `SkinGaugeGraphObject`, `SkinTimingDistributionGraph` |
| `config.skin`（設定画面のスキン） | `config` | `ConfigSkinLoaders`, `JsonKeyConfigurationSkinObjectLoader`, `JsonSkinConfigurationSkinObjectLoader`, `LR2KeyConfigSkinLoader`, `LR2SkinSelectSkinLoader`, `KeyConfigurationSkin`, `SkinConfigurationSkin`, `KeyListSource` |
| `result`（お気に入り画面） | `ir` | `FavoriteReviewOverlay` |
| `play.keylog`（打鍵の記録） | `play` | `KeyPressLog`, `KeyPressStats`, `KeyDensityRegistry` |

### E. 判定とゲージ（手順5と一緒に行う）

`BMSPlayer`と互いに呼び合っているため、先に動かすと内部用のメンバーを多く公開することになります。`BMSPlayer`を分けるときに一緒に動かしました。このとき加わったクラスは[class-split-plan.md](class-split-plan.md)の5-7にあります。

| 移動先 | 今の場所 | クラス |
|---|---|---|
| `play.judge`（判定とゲージ） | `play` | `AbstractGrooveGauge`, `GrooveGauge`, `GaugeProperty`, `GaugeConditions`, `LunaticRave2GrooveGauge`, `AngolmoisGrooveGauge`, `PulsusGrooveGauge`, `AbstractJudgeManager`, `JudgeManager`, `JudgeProperty`, `LunaticRave2JudgeManager`, `LunaticRave2NoteTimes`, `LunaticRave2Rules`, `AngolmoisJudgeManager`, `AngolmoisChart`, `AngolmoisEngine`, `AngolmoisSecondary`, `PulsusNoteRules`, `SecondaryJudging`, `SecondaryJudgingGroup` |

## 動かさないクラス

名前が外から使われているため、動かすと壊れるものです。

| クラス | 理由 |
|---|---|
| `TableData`, `CourseData`, `song.SongData` | 保存済みの難易度表（`table/*.bmt`）などに、クラス名がそのまま書かれている |
| `ClearType`, `ScoreData`, `MainLoader`, `input.BMSPlayerInputDevice`, `play.BMSPlayerRule`, `play.JudgeAlgorithm`, `ir.IR*` | 外部IRのjarが使う |
| `DesktopLauncher`, `MainLoader` | 起動スクリプトとランチャーが名前で起動する |
| `input.MacOsImeBridge`, `input.X11ImeNative` | ネイティブライブラリの関数名にクラス名が入っている |

次のものは動かせますが、手順5で中身を分けるときに一緒に決めます。先に動かすと、同じ箇所を2回直すことになるためです。

- 設定: `Config`, `PlayerConfig`, `PlayModeConfig`, `PlayConfig`, `SkinConfig`, `IRConfig`, `AudioConfig`
- 画面の土台: `MainState`, `PlayerResource`, `BMSResource`, `TimerManager`, `GameContext`, `MessageBoard`, `MainStateListener`, `MainStateType`, `SystemSoundManager`, `PixmapResourcePool`
- 本体: `MainController`, `MessageRenderer`, `WindowModeController`, `StartupMonitor`
- 小さな型: `BMSPlayerMode`, `PlaySide`

`decide`は5クラス、`audio`・`input`・`ir`・`pattern`・`launcher`は役割がそろっているので、そのままにします。

## 進め方

1. A、B、C、Dの順に、組ごとに動かす。変えるのは場所と公開範囲だけで、処理は変えない。
2. テストも、対象のクラスと同じパッケージへ移す。`build.gradle.kts`のテスト一覧、`META-INF/services`、`layers.txt`も合わせる。
3. 組ごとに、全回帰テスト、ビルド、スキンの比較を行ってコミットする。起動テストは最後に行う。
4. Bでは、手元の難易度表（`.bmt`）とリプレイ（`.brd`）が移動後も読めることを、複製したファイルで確かめる。

## 移動では解消しない依存

A〜Dの後に残る19件は、クラスを動かすだけではなくなりません。内訳は次のとおりです。このうち違反曲一覧の2件は、手順5-5で一覧を`song`へ移してなくしました。

- `MainState`・`TimerManager`からスキンやイベント定義への参照（7件）
- `PlayerResource`・`BMSResource`からプレイ画面のクラスへの参照（4件）
- スキン設定画面からスキンのプレビュー（`preview`）への参照（3件）。`preview`を画面の層に分類し直せばなくなるが、代わりに`preview`から`MainController`への参照が1件増える
- 設定から`ir.IRConnectionManager`への参照（2件）、`MainLoader`の違反曲一覧への参照（2件）、入力デバイスの基底クラス（1件）

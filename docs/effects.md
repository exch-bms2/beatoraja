# FX（エフェクト）

LR2 の fmod FX に相当する、3 スロット（FX#0 – FX#2）のエフェクト。スロットごとに種類・対象・パラメータ 2 つを設定する。

- 対応ドライバ: **PortAudio / AudioDevice**（ソフトウェアミキサーを持つもの）。OpenAL では設定は保存されるが音には反映されない。
- 処理順: KEY / BGM 対象の FX → 全バス合算 → MASTER 対象の FX → MASTER イコライザー → リミッター。同じ対象のスロットは番号順にかかる。
- すべてのスロットが OFF（または種類が「なし」）で EQ も無効なら、出力はビット単位で FX なしと同じ。
- ON/OFF・種類・対象の変更は 20ms のクロスフェードで切り替える（種類や対象を変えるときは一度フェードアウトしてから切り替える）。パラメータは 50ms の時定数で追従する。
- 各エフェクトのバッファは、その種類を最初に選んだときに確保する（ディレイで 1 秒分）。

## 対象

| 値 | 対象 | かかる音 |
|---|---|---|
| 0 | MASTER | すべて（システム音・プレビュー音楽を含む） |
| 1 | KEY | 鍵盤音・判定時の追加音 |
| 2 | BGM | BG レーン |

## 種類とパラメータ

パラメータは 0 – 100。

| 値 | 種類 | p0 | p1 |
|---|---|---|---|
| 0 | なし | – | – |
| 1 | REVERB（Freeverb） | Size: 残響の長さ | Wet: 残響の量（0 – 100%、原音はそのまま） |
| 2 | DELAY | Time: 10 – 1000ms | Feedback: 0 – 90%（エコーの音量は -6dB 固定） |
| 3 | LPF | Cutoff: 100Hz – 20kHz（対数） | Resonance: Q 0.71 – 7.1 |
| 4 | HPF | Cutoff: 20Hz – 10kHz（対数） | Resonance: Q 0.71 – 7.1 |
| 5 | FLANGER | Depth: 揺れ幅 0 – 5ms | Rate: 0.05 – 2Hz（対数） |
| 6 | CHORUS | Depth: 揺れ幅 0 – 10ms | Rate: 0.1 – 4Hz（対数） |
| 7 | DISTORTION（tanh） | Drive: 0 – 30dB | Mix: 0 – 100% |

## リミッター

EQ か FX が動いている間は、出力段のピークリミッター（上限 0.98、即時アタック、リリース 150ms）を通す。ブーストやフィードバックで ±1.0 を超えて音割れするのを防ぐ。EQ・FX をすべて止めるとゲインが 1 に戻った時点で外れる。

## 設定 (`config_sys.json` の `audio`)

| キー | 型 | 既定値 |
|---|---|---|
| `effectEnabled` | boolean[3] | すべて `false` |
| `effectType` | int[3]（上の「種類」の値） | すべて `0` |
| `effectTarget` | int[3]（上の「対象」の値） | すべて `0` |
| `effectParam` | int[6]（FX#0 p0, FX#0 p1, FX#1 p0, …） | すべて `50` |

ランチャーの「オーディオ」タブでも設定できる。

## スキン（LR2 互換 ID）

| 種類 | ID | 内容 |
|---|---|---|
| BUTTON（画像インデックス / クリックイベント） | 20 – 22 | FX#0 – FX#2 の種類（0 – 7）。クリックで次へ（スキンが左右・上下で増減するクリック方式なら逆側で前へ） |
| BUTTON | 23 – 25 | FX#0 – FX#2 の OFF/ON（0 = OFF, 1 = ON） |
| BUTTON | 26 – 28 | FX#0 – FX#2 の対象（0 – 2）。切り替え方は種類と同じ |
| SLIDER | 20 – 25 | FX#0 p0, FX#0 p1, FX#1 p0, …, FX#2 p1。位置 0.0 – 1.0 = 0 – 100 |
| NUMBER | 60 – 65 | 同じ順のパラメータ値（0 – 100） |

JSON スキンでは名前でも参照できる: ボタンは `effect0_type` / `effect0` / `effect0_target`（0 – 2）、スライダー・数値は `effect0_param0` – `effect2_param1`。

SLIDER 20 は全画面で FX#0 p0 専用。Practice設定項目のスクロールは SLIDER 27（名前 `practice_position`、定数 `SLIDER_PRACTICE_POSITION`）を使う。旧 ID 20 でPractice設定項目を操作していたスキンは ID 27 に変更する。名前参照 `practice_position` は継続して利用できる。

## Lua (`main_state`)

スロット番号は 0 始まり（LR2 の FX#0 – FX#2 と同じ）。種類・対象は上の表の値。

| 関数 | 戻り値 |
|---|---|
| `effect_supported()` | 現在のドライバが FX に対応しているか |
| `effect_slots()` | スロット数（3） |
| `effect_enabled(slot)` | ON か |
| `effect_type(slot)` / `effect_target(slot)` | 種類 / 対象。範囲外のスロットは `nil` |
| `effect_param(slot, p)` | パラメータ（0 – 100）。範囲外は `nil` |
| `set_effect_enabled(slot, bool)` | 成功時 `true` |
| `set_effect_type(slot, type)` / `set_effect_target(slot, target)` | 成功時 `true`。範囲外は `false` |
| `set_effect_param(slot, p, value)` | 成功時 `true`。値は 0 – 100 に丸める |

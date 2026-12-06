# MASTER イコライザー

LR2 の fmod EQ に相当する 7 バンドのグラフィックイコライザー。全バスを合算した後の出力にかかる。

- 対応ドライバ: **PortAudio / AudioDevice**（ソフトウェアミキサーを持つもの）。OpenAL では設定は保存されるが音には反映されない。
- バンド: 62 / 160 / 400 / 1k / 2.5k / 6.25k / 16kHz（ピーキング biquad, Q=1.05）
- ゲイン: -12 – +12dB、1dB 刻み。出力サンプルレートのナイキスト周波数の 45% を超えるバンドは無視する。
- EQ が OFF、または全バンド 0dB のときは処理をスキップし、出力はビット単位で EQ なしと同じ（FX も無効な場合）。
- 変更は再生中に即座に反映され、240dB/秒で追従する（クリックノイズ防止）。

## 設定 (`config_sys.json` の `audio`)

| キー | 型 | 既定値 |
|---|---|---|
| `equalizerEnabled` | boolean | `false` |
| `equalizer` | float[7]（dB） | すべて `0` |

ランチャーの「オーディオ」タブでも設定できる。

## スキン（LR2 互換 ID）

| 種類 | ID | 内容 |
|---|---|---|
| SLIDER | 10 – 16 | EQ#0 – EQ#6。位置 0.0 – 1.0 = -12 – +12dB |
| NUMBER | 50 – 56 | EQ#0 – EQ#6 のゲイン（dB、符号付き整数） |
| BUTTON（画像インデックス / クリックイベント） | 29 | EQ OFF/ON（0 = OFF, 1 = ON） |

JSON スキンでも同じ ID（`equalizer0` – `equalizer6`、ボタンは `equalizer`）で参照できる。

LR2 の FX（BUTTON 20 – 28, SLIDER 20 – 25, NUMBER 60 – 65）は [effects.md](effects.md) を参照。PITCH（BUTTON 32 – 33, SLIDER 26, NUMBER 66）は未対応。

## Lua (`main_state`)

バンド番号は 0 始まり（LR2 の EQ#0 – EQ#6 と同じ）。

| 関数 | 戻り値 |
|---|---|
| `equalizer_supported()` | 現在のドライバが EQ に対応しているか |
| `equalizer_enabled()` | EQ が ON か |
| `equalizer_bands()` | バンド数（7） |
| `equalizer_frequency(band)` | 中心周波数（Hz）。範囲外は `nil` |
| `equalizer_gain(band)` | ゲイン（dB） |
| `set_equalizer_enabled(bool)` | 成功時 `true` |
| `set_equalizer_gain(band, db)` | 成功時 `true`。1dB 刻みに丸める。範囲外のバンドは `false` |
| `reset_equalizer()` | 全バンドを 0dB に戻す（ON/OFF は変えない） |

## 音割れ対策

EQ が動いている間は出力段のピークリミッターを通す（詳細は [effects.md](effects.md#リミッター)）。

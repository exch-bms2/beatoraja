# ノーツ表示タイミング自動調整の速さ / Notes display timing auto adjust speed

自動調整は、打鍵のずれの逆向きにノーツ表示タイミング(NOTES DISPLAY TIMING)を動かします。判定そのものは変わりません。
The auto adjust moves the notes display timing against the player's timing. Judgment windows do not change.

[判定オフセット / Judgment offset](judgment-offset.md) is a separate, launcher-only setting.

| 設定 / Setting | 動き / Behavior |
|---|---|
| OFF | 動かさない / Off |
| 速い / Fast | 約 10 ノーツ分の統計で合わせる / Follows about 10 notes |
| 標準 / Standard | 約 30 ノーツ分。以前の自動調整と同じくらい / About 30 notes, close to the earlier auto adjust |
| ゆっくり / Slow | 約 100 ノーツ分 / About 100 notes |
| 曲の終わりにまとめて / Once per song | 1 曲分のずれの中央値で、曲の終わりに動かす(20 打鍵以上のとき) / By the median of the song, at its end (20 hits or more) |

- 速い・標準・ゆっくりは、ずれの 1/N を毎ノーツ足し込み、1ms たまるごとにすぐ反映します。小さなずれも少しずつ直ります。
  Fast, standard and slow add 1/N of each deviation and apply every whole millisecond, so small deviations are corrected too.
- 1 回に動かすのは、プレイ中は 5ms、曲の終わりは 10ms まで。値は -500 から 500ms に収めます。
  A single move is at most 5 ms while playing and 10 ms at the end of a song; the value stays within -500 to 500 ms.
- 数えるのは PG から GD の、押したときの判定だけです。LN の終端(BSS 終端を含む)、±150ms を超える打鍵、BATTLE の 2P、オートプレイとリプレイは数えません。
  Only PG to GD judgments of presses count: never LN ends (BSS ends included), hits beyond ±150 ms, BATTLE 2P, autoplay or replays.
- 以前の設定で ON だった人は「標準」になります。
  An earlier ON reads as standard.

## 設定する場所 / Where to set it

- 速さはランチャーの「ノーツ表示タイミング自動調整」で選びます。
  The speed is chosen in the launcher.
- スキンの ID 75(画像の番号・ボタン)は従来どおり ON/OFF だけを切り替えます(0 = OFF、1 = ON)。ON にすると、ランチャーで選んだ速さで動きます。
  Skin ID 75 (image index and button) only switches on and off as before (0 = off, 1 = on); on uses the speed chosen in the launcher.

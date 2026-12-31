# ゲージの進み具合の記録

次にクリアランプを更新できそうな譜面を探すための記録。どのゲージを選んでいても、全ゲージについて残す。

## 自己最高: `gauge_progress` 表

`score.db` と、判定方式ごとの DB(`score_lr2.db` など)に、1 譜面 1 行で持つ。主キーは `sha256` と `mode`(LN モード)。

| 列 | 内容 |
| --- | --- |
| `notes` | 総ノーツ数 |
| `assist_easy` `easy` `normal` | 最後まで判定したときの、ゲージの最終残量(%)の最高 |
| `hard` `exhard` | ゲージが尽きるまで、または途中でやめるまでに判定したノーツ数の最高。尽きた原因のノーツも数える |
| `possible_clear` | どのゲージを選んでいても取れていた、最上位のクリアタイプの ID(`ClearType`) |
| `date` | どれかの列が最後に伸びた日時(UNIX 秒) |

- 記録がない列は 0 ではなく NULL。途中で終わったプレイだけの譜面は、`assist_easy` `easy` `normal` `possible_clear` が NULL になる。
- 列ごとに良いほうを残すので、1 行の値が同じプレイのものとは限らない。
- 最後のノーツで尽きると `hard` は `notes` と同じになる。クリアできていたかは `possible_clear` で見る。
- LR2 には ASSIST EASY と EX HARD のゲージがないので、その列は常に NULL。
- `score` 表に列を足していないのは、行ごと置き換えて保存する表なので、列を知らない旧版で遊ぶと記録が消えるため。

## 1 プレイごと: `scoredatalog`

`scoredatalog.db`(と判定方式ごとの DB)の `scoredatalog` 表に、同じ名前の 6 列(`assist_easy` から `possible_clear` まで)で、そのプレイの値を残す。
記録しないプレイでは NULL。

## 記録しないプレイ

アシストを使ったプレイ、スコアを更新しない設定のプレイ、コース、BATTLE、プラクティス、リプレイ、オートプレイ、判定方式が Pulsus と Angolmois のもの。
IR には送らない。`scorehash` の計算にも含めない。

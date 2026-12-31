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

## 次に狙うランプ

記録から、譜面ごとに次に狙うランプを 1 つ決める(`NextClear`)。選曲、リザルト、並べ替え、フォルダ、RANDOM SELECT のどこでも同じ決まりを使う。

1. `possible_clear` が今のランプより上なら、そのランプ。ゲージを変えるだけで取れていたので、近さは 100%。
2. そうでなければ、今のランプの 1 つ上。ASSIST EASY、EASY、NORMAL、HARD、EX HARD の順で、LR2 では ASSIST EASY と EX HARD を飛ばす。
3. 未プレイの譜面と、EX HARD 以上で 1. に当たらない譜面には、狙うランプがない。

近さは、HARD と EX HARD では到達ノーツ数 ÷ 総ノーツ数、それ以外では最終残量 ÷ クリアに必要な残量。必要な残量は鍵盤数と判定方式で変わる。
1. でない限り 100% にはしない(上限 99.9%)。記録がない譜面では、ランプだけが決まり、近さは不明になる。

### フォルダ

`folder/*.json` の `sql` で、`score` 表の列として使える。使う判定方式の DB の値になる。

- `score.next_clear`: 狙うランプの ID。なければ NULL
- `score.next_clear_rate`: 近さ(0 から 1)。不明なら NULL
- `score.assist_easy` `score.easy` `score.normal` `score.hard` `score.exhard` `score.possible_clear`: 記録の値

```json
{"name": "HARD まであと少し", "sql": "score.next_clear = 6 AND score.next_clear_rate >= 0.9"}
```

`folder/default.json` の NEXT CLEAR に、そのまま取れる譜面(READY)と、ランプごとの 90% 以上の譜面を入れてある。

### RANDOM SELECT

`random/*.json` の `filter` で、`nextclear`(ランプの ID)と `nextclearrate`(0 から 100 の整数)を使える。値がない譜面は、どの条件にも当てはまらない。

```json
{"name": "NEXT CLEAR RANDOM SELECT", "filter": {"nextclearrate": ">=90"}}
```

### 並べ替え

`NEXTCLEAR` は近い順で、記録がない譜面は後に置く。既定の 8 種類には入っていない。使うには、プレイヤーの設定ファイルの `enabledBarSorters` に足す。

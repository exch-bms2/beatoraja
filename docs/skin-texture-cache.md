# スキン画像のテクスチャを使い回す

試作。既定では無効。`-Dbeatoraja.skinTextureCacheMB=N`（Gradleでは `-PskinTextureCacheMB=N`）で、使っていないテクスチャを最大N MBまで残す。0なら従来どおり。

## 背景

スキン画像のデコード結果（Pixmap）は `PixmapResourcePool` に残るが、テクスチャは画面に入るたびに作り直していた。
2026-11-30のJFRでは、2回目以降のスキン読み込みの約7割がこの転送だった（選曲 80〜81 ms、プレイ 71 ms、リザルト 60 ms）。転送は描画スレッドで行うため、その間は画面が止まる。

## 仕組み（`SkinTextureCache`）

- `Texture.dispose()` でGLのテクスチャを削除せず、キャッシュへ移す。次に同じ画像を使う `Texture` が、それを引き継ぐ。
- 1つのテクスチャを同時に使うのは1つの `Texture` だけで、共有はしない。解放する側のコードは変えていない。二重の `dispose()` も従来どおり無害である。
- 照合はパスではなくPixmapの同一性で行う。画像の寿命と、ファイルを更新したときの扱いは `PixmapResourcePool` のままである。
- 引き継ぐときに、フィルタとラップを既定値へ戻す。
- 上限を超えたら、解放が古いものから削除する。Pixmapが解放された画像のテクスチャは、スキンの読み込み後に削除する。
- 練習モードなどのプレビューの読み込み（`loadPracticePreview`）は対象外。

上限は使用中のテクスチャを含まない。一巡する画面の画像の合計より小さいと、使う前に追い出されて効果が落ちる。

## 前もって転送する（既定で有効）

使い回しとは別に、次の画面のスキンのテクスチャを、今の画面の間に転送しておく（`SkinPreloader`）。上限の設定に関係なく働く。

| 用意する時間 | 用意するスキン |
| --- | --- |
| 選曲 | 決定 |
| 決定画面 | プレイ |
| プレイの閉店・フェードアウト | リザルト（スコアが残らないときは選曲） |
| リザルト（コース以外）、コースリザルト | 選曲 |

- 前回の読み込みで使った画像とフォントを `cache/skin-files.txt` に記録しておき、作業スレッドが画像をデコードし、フォントを読む。
- デコードが済んだ画像を、描画スレッドが1 MBずつ、1フレームの約1割（0.5〜2 ms）の時間で転送する。
- 次のスキンの読み込みが引き継ぐ。途中のものは残りだけを転送し、使われなかったものは読み込み後に削除する。

フォントは中身が同じなら、ファイルの場所が違っても1つを共有する（`FontGeneratorPool`）。画面を切り替える間は前のスキンのフォントを残すので、次のスキンは同じ中身のフォントを読まずに引き継ぐ。先に読んだ内容を残すのは、今の画面が開いていないフォントだけである。

`-Dbeatoraja.skinPreload=false`（Gradleでは `-PskinPreload=false`）で無効になる。転送した分はJFRの `texture-prepare` に出る。

## 結果（Apple M4、`lwjgl3SkinTextureCacheTest`）

3つのフォルダーの画像を順に読み込み、描画して `glFinish` するまでの時間。3巡目以降10回の中央値で、2回の実行の範囲を示す。

| 画像 | 無効 | 512 MB |
| --- | ---: | ---: |
| ModernChic `Select/parts/jp`（6枚、137 MB） | 13.6〜13.9 ms | 0.9〜1.3 ms |
| ModernChic `Play/parts/sp_hw`（9枚、43 MB） | 11.1〜11.2 ms | 1.0〜1.1 ms |
| WMII_FHD `result/parts/system`（10枚、109 MB） | 12.1〜12.7 ms | 1.2〜1.3 ms |
| GPUメモリ（`footprint` のIOAccelerator） | 291 MB | 476 MB |

## 結果（ゲーム内、2026-12-23、`-PskinLoadJfr`、各1回）

ModernChicで「選曲 → 決定 → プレイ → リザルト」を2周し、選曲へ戻った。2回目以降のスキン読み込みの時間。

| 画面 | 無効 | 512 MB | 無効のうち転送 | 512 MBのうち再利用 |
| --- | ---: | ---: | ---: | ---: |
| 選曲（2回目） | 94.7 ms | 57.6 ms | 47.0 ms | 1.8 ms |
| 決定 | 11.9 ms | 8.1 ms | 4.1 ms | 0.0 ms |
| プレイ | 86.7 ms | 22.9 ms | 63.9 ms | 0.1 ms |
| リザルト | 96.3 ms | 26.4 ms | 70.5 ms | 0.1 ms |
| 選曲（3回目） | 90.4 ms | 37.8 ms | 55.1 ms | 0.0 ms |
| 合計 | 380.0 ms | 152.8 ms | 240.6 ms | 2.0 ms |

2回目以降の画像はすべて再利用された（転送0件）。この4画面の画像は合計450 MBで、512 MBの上限に収まる。初回の読み込みは変わらない。

## 確認方法

```sh
./gradlew regressionSkinTextureCacheTest lwjgl3SkinTextureCacheTest
./gradlew run -PskinTextureCacheMB=512 -PskinLoadJfr=luadiag/skinload
python3 scripts/skin-load-jfr.py luadiag/skinload/<記録>.jfr
```

再利用した分は `texture-reuse`、転送した分は `texture-upload` に出る。

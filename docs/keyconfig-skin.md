# キーコンフィグ画面のスキン

キーコンフィグ画面（skin type 8）は、スキンで描けます。数値 ID は LR2 のキーコンフィグスキンと同じ意味です。LR2 にない機能には、beatoraja 独自の ID（3100 番台）を使います。

既定スキン `skin/default/keyconfig/keyconfig.luaskin` は、スキン設定画面と同じ Mocha-Repository のダークテーマです。カスタムオプション「表示」で、コントローラーの絵のキーをクリックして割り当てる「コントローラー」（既定、op 901）と、行 × デバイスの「一覧」（op 900）を切り替えます。スキンに描画オブジェクトが 1 つもないときは、これまでどおり文字だけの画面を描きます。ショートカット編集画面（[0]）は、スキンを使わずに描きます。

## マルチキーバインドとスロット

LR2 では、1 つのキーに最大 8 個の入力を割り当てられます（スロット #0〜#7）。beatoraja は 1 つのキーに 1 つの入力だけです。実行時の `BMSPlayerInputProcessor.setPlayConfig()` も、キーボード > コントローラー > MIDI の順で 1 つだけを残します。

そこで、LR2 のスロットを入力デバイスとして読み替えます。

| スロット | デバイス |
|---|---|
| #0 | キーボード（マウス皿を含む） |
| #1 | コントローラー1 |
| #2 | コントローラー2（DP など、コントローラー枠が 2 つあるモードだけ） |
| #3 | MIDI |
| #4〜#7 | なし（常に空で、表示しない） |

- スロットをクリックすると、そのデバイスの入力だけを受け付ける入力待ちになります。Enter（または 3101 `keyconfig_assign`）で始めた入力待ちは、これまでどおりどのデバイスでも受け付けます。
- 割り当てると、同じキーのほかのデバイスへの割り当ては消えます（これまでと同じ動作です）。

## LR2 互換の ID

| 種別 | ID | 意味 |
|---|---|---|
| OPTION | 400 | 7KEY ページ（7 KEYS / 14 KEYS を編集中）。キーコンフィグ画面以外では従来の `constant` |
| OPTION | 401 | 9KEY ページ |
| OPTION | 402 | 5KEY ページ（5 KEYS / 10 KEYS を編集中） |
| BUTTON | 101〜109 | 1P の鍵盤 1〜9。画像は 0: 非選択、1: 選択中。今のモードで使わないものは表示しない。クリックすると選ぶ |
| BUTTON | 110 / 111 | 1P の皿 左 / 右（beatoraja の F-SCR / R-SCR） |
| BUTTON | 112 / 113 | 1P の START / SELECT |
| BUTTON | 121〜133 | 2P 側。並びは 101〜113 と同じ |
| BUTTON | 140 / 141 / 142 | 7KEY / 9KEY / 5KEY ページの選択中キー。コマは 0: NONE、続いて 1P 鍵盤、皿 左・右、START、SELECT、2P も同じ並び。クリックすると選択を前後に移動する |
| BUTTON | 143 | 今のページ（0: 7KEY, 1: 9KEY, 2: 5KEY）。クリックするとモードを切り替える |
| BUTTON | 150〜157 | スロット #0〜#7。画像は 0: 通常、1: このスロットで入力待ち中 |
| TEXT | 40〜47 | 選択中キーのスロット #0〜#7 の割り当て名。割り当てがなければ空文字 |

モードとボタンの対応:

- シングルプレイ（5 / 7 / 9 KEYS）では、1P 側のボタンだけを使います。独立した 2P 側の設定を編集しているときは、2P 側のボタン（121〜）だけを使います。
- 10 / 14 KEYS では、両側のボタンを使います。START / SELECT は 1 つしかないので、112 と 132、113 と 133 は同じ行を指します。
- 24 KEYS / 24 KEYS DOUBLE は LR2 に対応するページがありません。LR2 スキンで表示しているときは、モード切替でこの 2 つを飛ばします。

### パネルとテストプレイ

LR2 スキンでは、BUTTON 1〜7 でパネル 1〜7 を開けます（開いているパネルの番号なら閉じます。Esc でも閉じます）。RED_BELT の「TEST PLAY MODE」がこれを使います。

- 開いている間は、OPTION 21〜27 とタイマー 21〜27 が有効になります。閉じるとタイマー 31〜37 が動きます。
- 開いている間は、割り当て・選択・モードを変更できません。代わりに、今のモードの割り当てで押したキーに合わせて、キーオン・キーオフのタイマー（100〜、120〜）が動きます。
- `#SRC_BUTTON` / `#SRC_ONMOUSE` の panel 欄は、LR2 の仕様書どおり、-1 が「パネルが開いていないときだけ」、0 が「常に」、1〜7 が「そのパネルが開いているとき」です。**選曲画面とは -1 と 0 の扱いが逆です**（[lr2-select-panels.md](lr2-select-panels.md)）。
- 重なったボタンには、定義した順にすべてクリックが伝わります。
- `#SRC_BUTTON` の plus only 欄は、0 が「左半分で前、右半分で次」、1 が「次のみ」、2 が「前のみ」です（全画面の LR2 スキンに共通）。

LR2 スキンの説明にある F1 / F2 キーでの初期化と、右クリックで戻る操作には対応していません。

## beatoraja 独自の ID

### OPTION

| ID | 名前 | 意味 |
|---|---|---|
| 3100〜3106 | `keyconfig_mode_5keys` / `_7keys` / `_9keys` / `_10keys` / `_14keys` / `_24keys` / `_24keys_double` | 編集中のモード |
| 3107 | `keyconfig_2p_side` | 独立した 2P 側の設定を編集中 |
| 3108 | `keyconfig_waiting_input` | 入力待ち中 |
| 3109 | `keyconfig_device_selecting` | 押下でコントローラーを選択中 |
| 3110 | `keyconfig_controller2` | コントローラー2 を設定できるモード |
| 3111〜3114 | `keyconfig_waiting_slot1`〜`4` | キーボード / コントローラー1 / コントローラー2 / MIDI だけを受け付ける入力待ち中 |
| 3115 | `keyconfig_shortcut_editor` | ショートカット編集中 |
| 3116 | `keyconfig_shortcut_capturing` | ショートカット編集でキー入力待ち中 |
| 3120〜3135 | `keyconfig_row1`〜`16` | 一覧の表示行 1〜16 に行がある |
| 3140〜3155 | `keyconfig_row1_selected`〜`16` | 一覧の表示行 1〜16 が選択中 |
| 3160〜3169 | `keyconfig_shortcut1`〜`10` | ショートカット一覧の表示行 1〜10 に行がある |
| 3170〜3179 | `keyconfig_shortcut1_selected`〜`10` | ショートカット一覧の表示行 1〜10 が選択中 |
| 3300〜3363 | `keyconfig_key1`〜`64` | キー 1〜64 が今のモードにある |
| 3400〜3463 | `keyconfig_key1_selected`〜 | キー 1〜64 が選択中 |
| 3500〜3563 | `keyconfig_key1_waiting`〜 | キー 1〜64 が入力待ち中 |

### TEXT

| ID | 名前 | 意味 |
|---|---|---|
| 3100 | `keyconfig_mode` | モード名（例: `7 KEYS (2P)`） |
| 3101 | `keyconfig_target` | 選択中の対象（例: `1P-F-SCR`） |
| 3102 / 3103 | `keyconfig_controller1` / `keyconfig_controller2` | コントローラー1 / 2 の機器名 |
| 3104 | `keyconfig_input_device` | 直前に入力したデバイス名 |
| 3105 | `keyconfig_status` | 割り当て結果・入力待ちの案内 |
| 3106 | `keyconfig_musicselect_input` | 選曲画面で使う入力 |
| 3107 | `keyconfig_position` | 選択中の行の位置（例: `3 / 11`） |
| 3108 | `keyconfig_shortcut_status` | ショートカット編集の案内・結果 |
| 3109 | `keyconfig_shortcut_position` | 選択中のショートカットの位置 |
| 3110〜3125 | `keyconfig_row1_label`〜 | 一覧の表示行 1〜16 の対象名 |
| 3130〜3145 | `keyconfig_row1_keyboard`〜 | 一覧の表示行 1〜16 のキーボードの割り当て名 |
| 3150〜3165 | `keyconfig_row1_controller1`〜 | 同じくコントローラー1 |
| 3170〜3185 | `keyconfig_row1_controller2`〜 | 同じくコントローラー2 |
| 3190〜3205 | `keyconfig_row1_midi`〜 | 同じく MIDI |
| 3210〜3219 | `keyconfig_shortcut1_label`〜 | ショートカット一覧の表示行 1〜10 の操作名 |
| 3220〜3229 | `keyconfig_shortcut1_binding`〜 | 同じく割り当てたキー |
| 3230〜3239 | `keyconfig_shortcut1_scope`〜 | 同じく有効な画面 |
| 3300〜3363 | `keyconfig_key1_label`〜 | キー 1〜64 の名前 |
| 3400〜3463 | `keyconfig_key1_keyboard`〜 | キー 1〜64 のキーボードの割り当て名 |
| 3500〜3563 | `keyconfig_key1_controller1`〜 | 同じくコントローラー1 |
| 3600〜3663 | `keyconfig_key1_controller2`〜 | 同じくコントローラー2 |
| 3700〜3763 | `keyconfig_key1_midi`〜 | 同じく MIDI |
| なし | `key1`〜`key54` | 行 n の割り当て名（いずれかのデバイスのもの）。名前でだけ参照できる |
| なし | `keyconfig_slot1`〜`keyconfig_slot8` | TEXT 40〜47 と同じ |

### BUTTON（イベント）

| ID | 名前 | 意味 |
|---|---|---|
| 3100 | `keyconfig_cursor` | 選択を行の順に前後へ移動（arg1 が 0 以上で次） |
| 3101 | `keyconfig_assign` | どのデバイスでも受け付ける入力待ちにする |
| 3102 | `keyconfig_delete` | 選択中の対象の割り当てを削除 |
| 3103 | `keyconfig_cancel` | 入力待ち・コントローラー選択を取り消す |
| 3104 / 3105 | `keyconfig_controller1` / `keyconfig_controller2` | コントローラー1 / 2 を接続中の機器から順に切り替える |
| 3106 / 3107 | `keyconfig_select_controller1` / `keyconfig_select_controller2` | ボタンを押した機器をコントローラー1 / 2 にする |
| 3108 / 3109 / 3110 | `keyconfig_default_keyboard` / `_controller` / `_midi` | 既定値に戻す |
| 3111 | `keyconfig_musicselect_input` | 選曲画面で使う入力を切り替える |
| 3112 | `keyconfig_shortcuts` | ショートカット編集を開く |
| 3113 | `keyconfig_back` | 設定を保存して選曲画面へ戻る |
| 3114 | `keyconfig_shortcut_cursor` | ショートカットの選択を移動する（arg1 が 0 以上で次、負で前） |
| 3115 | `keyconfig_shortcut_assign` | 選択中のショートカットのキー入力待ちにする |
| 3116 | `keyconfig_shortcut_disable` | 選択中のショートカットを無効にする |
| 3117 | `keyconfig_shortcut_default` | 選択中のショートカットを既定に戻す |
| 3118 | `keyconfig_shortcut_reset_all` | すべてのショートカットを既定に戻す |
| 3119 | `keyconfig_shortcut_close` | 入力待ちを取り消す。入力待ちでなければキーコンフィグに戻る |
| 3120〜3135 | `keyconfig_row1`〜`16` | 一覧の表示行を選ぶ。選択中の行をもう一度選ぶと、どのデバイスでも受け付ける入力待ちにする |
| 3140〜3155 | `keyconfig_keyboard1`〜`16` | 一覧の表示行を選び、キーボードだけを受け付ける入力待ちにする |
| 3160〜3175 | `keyconfig_controller1_1`〜`16` | 同じくコントローラー1 |
| 3180〜3195 | `keyconfig_controller2_1`〜`16` | 同じくコントローラー2 |
| 3200〜3215 | `keyconfig_midi1`〜`16` | 同じく MIDI |
| 3220〜3229 | `keyconfig_shortcut1`〜`10` | ショートカット一覧の表示行を選ぶ。選択中の行をもう一度選ぶと、キー入力待ちにする |
| 3300〜3363 | `keyconfig_key1`〜`64` | キーを選ぶ。選択中のキーをもう一度選ぶと、どのデバイスでも受け付ける入力待ちにする |
| 3400〜3463 | `keyconfig_key1_keyboard`〜 | キーを選び、キーボードだけを受け付ける入力待ちにする |
| 3500〜3563 | `keyconfig_key1_controller1`〜 | 同じくコントローラー1 |
| 3600〜3663 | `keyconfig_key1_controller2`〜 | 同じくコントローラー2 |
| 3700〜3763 | `keyconfig_key1_midi`〜 | 同じく MIDI |
| なし | `keyassign1`〜`keyassign54` | 行 n をどのデバイスでも受け付ける入力待ちにする。名前でだけ参照できる |
| なし | `keyconfig_target1`〜`keyconfig_target26` | BUTTON 101〜113、121〜133 と同じ |
| なし | `keyconfig_slot1`〜`keyconfig_slot8` | BUTTON 150〜157 と同じ |

## 一覧表示

既定スキンは [動的リスト](skin-settings.md) で 12〜20 行を表示します（既定 16 行）。

従来の数値 ID による一覧は 16 行（`KeyConfiguration.LIST_ROWS`）です。選択中の行が一覧に入るように、Java 側が先頭行を動かします。モードの行数が 16 より少ないときは、行のない表示行の OPTION（3120〜）が false になります。

## キーごとの ID（グラフィカルなスキン向け）

コントローラーの絵の上に各キーを置くスキン向けに、キー（今のモードの行）ごとの ID があります。一覧の表示行（3110〜、3120〜）と違ってスクロールせず、キー n はいつも今のモードの n 行目を指します。モードごとの絵は、OPTION 3100〜3106 で切り替えてください。今のモードにないキーの OPTION 3300〜 は false、文字列は空になり、イベントは何もしません。

LR2 の 101〜113 / 121〜133 と違い、選択中のキーをもう一度クリックすると入力待ちになります。選択中のキーのデバイス別の割り当ては、LR2 と同じ 150〜153（スロット）と 40〜43（文字列）で扱えます。

| モード | キー番号 |
|---|---|
| 5 KEYS | 1〜5: 鍵盤、6: F-SCR、7: R-SCR、8: START、9: SELECT |
| 7 KEYS | 1〜7: 鍵盤、8: F-SCR、9: R-SCR、10: START、11: SELECT |
| 9 KEYS | 1〜9: ボタン、10: START、11: SELECT |
| 10 KEYS | 1P 1〜5: 鍵盤、6・7: F-SCR・R-SCR / 2P 8〜12: 鍵盤、13・14: F-SCR・R-SCR / 15: START、16: SELECT |
| 14 KEYS | 1P 1〜7: 鍵盤、8・9: F-SCR・R-SCR / 2P 10〜16: 鍵盤、17・18: F-SCR・R-SCR / 19: START、20: SELECT |
| 24 KEYS | 1〜24: C1〜B2、25: WHEEL-UP、26: WHEEL-DOWN、27: START、28: SELECT |
| 24 KEYS DOUBLE | 1P 1〜26（24 KEYS と同じ並び） / 2P 27〜52 / 53: START、54: SELECT |

## ショートカット編集

ショートカット編集画面（`keyconfig_shortcuts`、3112 で開く）は、OPTION 3115 を描画条件に使うオブジェクトがスキンにあるときだけスキンで描きます。そうでないスキン（LR2 スキンなど）では、編集中はスキンを描かず、これまでどおり Java が文字だけの画面を描きます。スキンで描く場合、キーコンフィグ側のオブジェクトには `-3115` を付けて、編集中に隠してください。

ショートカット編集中は、キーコンフィグ側のイベント（割り当て・モード切り替えなど）は何もしません。ショートカット一覧は 10 行（`KeyConfiguration.SHORTCUT_VISIBLE_ROWS`）です。

## 以前の ID からの変更

これまで、数値 ID は「行番号」の意味でした。

- TEXT 40〜49 / 240〜283: 行 n の割り当て名
- BUTTON 101〜139 / 150〜164: 行 n を入力待ちにする

これらを LR2 の意味に置き換えました。行の意味は、名前（`key1`〜`key54`、`keyassign1`〜`keyassign54`）として残しています。数値 ID で行を参照していたスキンは、名前に書き換えてください。

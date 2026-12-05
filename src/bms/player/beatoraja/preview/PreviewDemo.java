package bms.player.beatoraja.preview;

import java.util.List;

/**
 * デモ画面の操作。プレビューの操作(最初から・シーク・シナリオの切り替え)で {@link PreviewContext} から呼ぶ。
 */
interface PreviewDemo {

	/** 台本を最初に戻す。タイマーは {@link PreviewContext} が Timer=0 に戻してから呼ぶ */
	default void rewind() {
	}

	/** 選べるシナリオの名前。シナリオがなければ空 */
	default List<String> scenarios() {
		return List.of();
	}

	/** 表示しているシナリオ(0 から) */
	default int scenario() {
		return 0;
	}

	/** シナリオを切り替えて、表示するデータを作り直す。この後 {@link #rewind()} が呼ばれる */
	default void setScenario(int index) {
	}
}

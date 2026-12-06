package bms.player.beatoraja.audio;

/**
 * ミキサー内部の送り先(バス)。エフェクトはバス単位、またはバス合算後(MASTER)にかける。
 */
public enum AudioBus {
	/** システム音・プレビュー音楽など、パス指定で再生される音 */
	SYSTEM,
	/** プレイヤー操作による鍵盤音・判定追加音 */
	KEY,
	/** BGレーン(自動再生)の音 */
	BG;

	static final AudioBus[] VALUES = values();
}

package bms.player.beatoraja.ir;

import bms.player.beatoraja.IRConfig;

/**
 * ログイン済みのIR
 *
 * @author exch
 */
public final class IRStatus {

	public final IRConfig config;
	public final IRConnection connection;
	public final IRPlayerData player;

	public IRStatus(IRConfig config, IRConnection connection, IRPlayerData player) {
		this.config = config;
		this.connection = connection;
		this.player = player;
	}

	public void close() {
		IRConnectionManager.close(connection);
	}
}

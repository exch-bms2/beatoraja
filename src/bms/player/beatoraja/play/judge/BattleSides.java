package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.Mode;
import bms.model.Note;
import bms.model.NormalNote;
import bms.model.TimeLine;

/**
 * BATTLE(KEY MODE CONVERT)で 1P/2P を分けて数えるための補助。
 *
 * <p>
 * BATTLE の譜面は SP 譜面を左右に複製した DP 譜面なので、ノーツ数やゲージの増減は
 * 片側(SP 譜面 1 つ分)で計算する。
 * </p>
 */
public final class BattleSides {

	private BattleSides() {
	}

	/**
	 * 片側のノーツ数
	 *
	 * @param model BATTLE の譜面(左右に複製した DP 譜面)
	 * @param player 0:1P 1:2P
	 */
	public static int notes(BMSModel model, int player) {
		// 数え方は BMSModel#getTotalNotes (TimeLine#getTotalNotes) と同じ。レーンの割り当ては LaneProperty と同じ
		final Mode mode = model.getMode();
		final int lanes = mode.key / mode.player;
		int count = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = player * lanes; lane < (player + 1) * lanes; lane++) {
				if (countsNote(tl.getNote(lane), model.getLntype())) count++;
			}
		}
		return count;
	}

	static boolean countsNote(Note note, int lnType) {
		if (!(note instanceof LongNote ln)) return note instanceof NormalNote;
		return !ln.isEnd() || ln.getType() == LongNote.TYPE_CHARGENOTE
				|| ln.getType() == LongNote.TYPE_HELLCHARGENOTE
				|| (ln.getType() == LongNote.TYPE_UNDEFINED && lnType != BMSModel.LNTYPE_LONGNOTE);
	}

	/**
	 * 片側のゲージを作るための譜面。TOTAL は譜面のまま、ノーツ数は片側の数、モードは変換前の SP のモードにする
	 *
	 * @param model BATTLE の譜面
	 * @param player 0:1P 1:2P
	 * @param sourceMode 変換前のモード
	 */
	public static BMSModel gaugeModel(BMSModel model, int player, Mode sourceMode) {
		final int notes = notes(model, player);
		final BMSModel side = new BMSModel() {
			@Override
			public int getTotalNotes() {
				return notes;
			}
		};
		side.setMode(sourceMode != null ? sourceMode : model.getMode());
		side.setTotal(model.getTotal());
		return side;
	}
}

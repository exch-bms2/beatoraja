package bms.player.beatoraja.pattern;

import bms.model.*;

/**
 * プラクティス時に選択範囲以外の可視ノーツをBGノーツに移動するクラス
 *
 * @author exch
 */
public class PracticeModifier extends PatternModifier {

	/**
	 * 開始時間(ms)
	 */
	private final long start;
	/**
	 * 終了時間(ms)
	 */
	private final long end;

	private final int gaugetype;

	public PracticeModifier(long start, long end, int gaugetype) {
		super(AssistLevel.ASSIST);
		this.start = start;
		this.end = end;
		this.gaugetype = gaugetype;
	}

	@Override
	public void modify(BMSModel model) {
		int totalnotes = model.getTotalNotes();
		moveOutsideRangeToBackground(model, start, end);

		// NORMALゲージ以下の時にTOTAL補正をかける
		if(gaugetype < 3) {
			model.setTotal(model.getTotal() * model.getTotalNotes() / totalnotes);
		}
	}

	public static void moveOutsideRangeToBackground(BMSModel model, long start, long end) {
		final TimeLine[] tls = model.getAllTimeLines();
		for (TimeLine tl : tls) {
			if (tl.getTime() >= start && tl.getTime() < end) continue;
			for (int i = 0; i < model.getMode().key; i++) {
				moveToBackground(tls, tl, i);
			}
		}
	}

}

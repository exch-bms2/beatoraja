package bms.player.beatoraja.select;

import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.ir.RankingData;

/** Gives selectors made without their constructor the parts that the constructor creates. */
public final class MusicSelectorTestSupport {
	private MusicSelectorTestSupport() {
	}

	public static void createParts(MusicSelector selector) throws Exception {
		KeyboardQueueTestSupport.set(selector, MusicSelector.class, "ranking",
				new SelectedRanking(selector.main, null, selector.timer));
		KeyboardQueueTestSupport.set(selector, MusicSelector.class, "panels",
				new SelectPanels(selector.timer, selector::play));
	}

	/** Creates the parts and shows the ranking from its first player. */
	public static void showRanking(MusicSelector selector, RankingData ranking) throws Exception {
		createParts(selector);
		selector.showRanking(ranking);
	}
}

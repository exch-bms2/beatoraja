package bms.player.beatoraja.property;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.GaugeProgress;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.property.IntegerProperty;

import java.util.function.Function;

/** 次に狙うランプと、ゲージの進み具合。選曲画面では選択中の譜面の自己最高、リザルトでは今回のプレイを含めた値。 */
final class NextClearResolver {
	private NextClearResolver() {}

	/** @return 値がない画面や譜面では null / null on other screens and for charts without one */
	static NextClear get(MainState state) {
		if (state instanceof MusicResult result) return result.getDisplayNextClear();
		final ScoreData best = state instanceof MusicSelector ? state.getScoreDataProperty().getScoreData() : null;
		return best != null ? best.getNextClear() : null;
	}

	static IntegerProperty number(Function<NextClear, Integer> value) {
		return state -> {
			final NextClear next = get(state);
			final Integer number = next != null ? value.apply(next) : null;
			return number != null ? number : Integer.MIN_VALUE;
		};
	}

	/** 選曲画面では自己最高、リザルトでは今回のプレイの値 / the best on the selection screen, this play on the result screen */
	static IntegerProperty progress(Function<GaugeProgress, Integer> value) {
		return state -> {
			final ScoreData score = state instanceof MusicResult result ? result.getDisplayScore()
					: state instanceof MusicSelector ? state.getScoreDataProperty().getScoreData() : null;
			final Integer number = score != null && score.getGaugeProgress() != null ? value.apply(score.getGaugeProgress()) : null;
			return number != null ? number : Integer.MIN_VALUE;
		};
	}
}

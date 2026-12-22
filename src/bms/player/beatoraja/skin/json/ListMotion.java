package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.MainState;
import java.util.function.DoubleUnaryOperator;

/**
 * Scrolls a list to its new position instead of jumping there. The data moves first, as before; only the position
 * that is drawn follows. Positions count rows from the first item, so the fraction is how far a row has moved up.
 */
final class ListMotion {
	private final ListSource source;
	private final JsonSkin.SkinList list;
	private final DoubleUnaryOperator easing;
	private Object content;
	private int target;
	/** Rows between the drawn position and the target when the motion started. */
	private double from;
	private long start, last = Long.MIN_VALUE;

	ListMotion(ListSource source, JsonSkin.SkinList list, DoubleUnaryOperator easing) {
		this.source = source;
		this.list = list;
		this.easing = easing;
	}

	/** Drawn position. Every row asks for it, so it only changes with the time or the data. */
	double position(MainState state) {
		long now = state.timer.getNowTime();
		int first = source.first(state, list);
		Object content = source.content(state);
		if (last == Long.MIN_VALUE || now < last || content != this.content) {
			from = 0;
			target = first;
		} else if (first != target) {
			double distance = target + from * remaining(now) - first;
			int period = list.wrap ? source.count(state) : 0;
			// Around the end of a wrapped list the other end is next to it.
			if (period > 0) distance -= period * Math.rint(distance / period);
			// A long jump only shows its last page.
			from = Math.max(-list.visibleRows, Math.min(list.visibleRows, distance));
			target = first;
			start = now;
		}
		this.content = content;
		last = now;
		return target + from * remaining(now);
	}

	private double remaining(long now) {
		return from == 0 || now - start >= list.duration ? 0 : 1 - easing.applyAsDouble((double)(now - start) / list.duration);
	}

	/** First row to draw. */
	int first(MainState state) { return (int)Math.floor(position(state)); }

	/** How far the rows are above their places, from 0 to less than 1. */
	double shift(MainState state) {
		double position = position(state);
		return position - Math.floor(position);
	}
}

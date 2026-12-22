package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import com.badlogic.gdx.math.Rectangle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

/**
 * Lines up a group's children in a row or a column. It runs while the group is prepared: every child is measured
 * first, so that hidden ones leave no space and a group can grow with its content in the same frame.
 */
public final class SkinLayout {
	public enum Type { row, column }
	public enum Align { start, center, end, between }
	public enum Fit { none, width, height, both }

	private final boolean row, fitWidth, fitHeight;
	private final Align align, justify;
	private final float gap, left, bottom, right, top;
	private final List<Item> items = new ArrayList<>();
	private int pass;
	private boolean empty;
	/** A group that was not prepared for this long was hidden. */
	private static final long MAX_PAUSE = 250;
	/** Changes closer together than this are one movement. */
	private static final long MAX_STEP = 50;
	private int duration;
	private DoubleUnaryOperator easing;
	private long start, lastChange, last = Long.MIN_VALUE;
	private float width, height, shownWidth, shownHeight, shownRemaining, moveWidth, moveHeight;

	private static final class Item {
		final SkinObject object;
		final int order;
		final boolean fill, autoWidth;
		/** Content relative to the object's own position. */
		final Rectangle box = new Rectangle();
		boolean visible, appeared;
		/** Upper left corner as shown, measured from that of the group, and how far it was from its place at the start. */
		float x, y, moveX, moveY;
		float opacity = 1, fade;

		Item(SkinObject object, int order, boolean fill, boolean autoWidth) {
			this.object = object;
			this.order = order;
			this.fill = fill;
			this.autoWidth = autoWidth;
		}
	}

	/** Lengths are in the units of prepared regions. */
	public SkinLayout(Type type, float gap, float left, float bottom, float right, float top, Align align, Align justify, Fit fit) {
		row = type == Type.row;
		this.gap = gap;
		this.left = left;
		this.bottom = bottom;
		this.right = right;
		this.top = top;
		this.align = align;
		this.justify = justify;
		fitWidth = fit == Fit.width || fit == Fit.both;
		fitHeight = fit == Fit.height || fit == Fit.both;
	}

	/** Children are placed by order, and those of the same order as they were added. */
	public void add(SkinObject object, int order, boolean fill, boolean autoWidth) {
		int at = items.size();
		while (at > 0 && items.get(at - 1).order > order) at--;
		items.add(at, new Item(object, order, fill, autoWidth));
	}

	void removeAll(Collection<SkinObject> objects) { items.removeIf(item -> objects.contains(item.object)); }

	/** A group sized by its content has nothing to show without any. */
	boolean collapsed() { return empty && (fitWidth || fitHeight); }

	/** Number of the current measurement. A child measured in it does not evaluate its conditions again. */
	int pass() { return pass; }

	/** Slide to a new arrangement instead of jumping there. */
	public void setMotion(int duration, DoubleUnaryOperator easing) {
		this.duration = duration;
		this.easing = easing;
	}

	float targetWidth() { return width; }
	float targetHeight() { return height; }

	private float remaining(long time) {
		return time - start >= duration ? 0 : 1 - (float)easing.applyAsDouble((double)(time - start) / duration);
	}

	/**
	 * Measure the children, resize the group if it fits its content, and give every child its place in it.
	 * With a motion, a change of the content starts from what was shown last and the difference fades out. The child's
	 * upper left corner is followed relative to that of the group, so nested groups stay together while they move.
	 */
	void arrange(SkinGroup group, long time, MainState state, Rectangle original) {
		pass++;
		float sx = group.layoutX(), sy = group.layoutY();
		float main = 0, cross = 0;
		int count = 0;
		boolean changed = false;
		// Coming into view is not a change of the content.
		boolean fresh = duration == 0 || empty || last == Long.MIN_VALUE || time < last || time - last > MAX_PAUSE;
		for (Item item : items) {
			boolean visible = item.visible;
			float boxWidth = item.box.width, boxHeight = item.box.height;
			item.visible = item.object.measure(time, state, pass, item.autoWidth, item.box);
			item.appeared = item.visible && !visible;
			changed |= item.visible != visible;
			if (!item.visible || item.fill) continue;
			changed |= item.box.width != boxWidth || item.box.height != boxHeight;
			main += row ? item.box.width : item.box.height;
			cross = Math.max(cross, row ? item.box.height : item.box.width);
			count++;
		}
		empty = count == 0;
		last = time;
		float gap = this.gap * (row ? sx : sy);
		if (count > 1) main += gap * (count - 1);

		Rectangle r = group.region;
		float left = this.left * sx, right = this.right * sx, bottom = this.bottom * sy, top = this.top * sy;
		width = fitWidth ? Math.max(r.width, left + right + (row ? main : cross)) : r.width;
		height = fitHeight ? Math.max(r.height, bottom + top + (row ? cross : main)) : r.height;
		changed &= !fresh;
		float rest = 1;
		if (fresh) {
			start = time - duration;
			moveWidth = moveHeight = 0;
		} else if (changed) {
			// Starting over at every step of a content that changes all the time would never get anywhere.
			rest = shownRemaining;
			if (rest < .05f || time - lastChange > MAX_STEP) {
				start = time;
				rest = 1;
			}
			lastChange = time;
			moveWidth = fitWidth ? (shownWidth - width) / rest : 0;
			moveHeight = fitHeight ? (shownHeight - height) / rest : 0;
		}
		float remaining = shownRemaining = remaining(time);
		shownWidth = Math.max(0, width + moveWidth * remaining);
		shownHeight = Math.max(0, height + moveHeight * remaining);
		if (shownWidth != r.width || shownHeight != r.height) group.resize(original, shownWidth, shownHeight,
				ratio(row ? justify : align), ratio(row ? align : justify));

		float free = (row ? width - left - right : height - bottom - top) - main;
		if (justify == Align.between && count > 1) gap += Math.max(0, free) / (count - 1);
		// Distance from the start: the left edge of a row, the top edge of a column.
		float position = justify == Align.between ? 0 : free * ratio(justify);
		for (Item item : items) {
			if (!item.visible) continue;
			if (fresh) item.fade = 0;
			else if (changed) item.fade = (item.appeared ? 1 : 1 - item.opacity) / rest;
			item.opacity = Math.max(0, Math.min(1, 1 - item.fade * remaining));
			item.object.fade(item.opacity);
			if (item.fill) {
				item.object.fill(r.width, r.height);
				continue;
			}
			float x = left, y = top;
			if (row) {
				x += position;
				y += (height - bottom - top - item.box.height) * ratio(align);
				position += item.box.width + gap;
			} else {
				x += (width - left - right - item.box.width) * ratio(align);
				y += position;
				position += item.box.height + gap;
			}
			if (fresh || item.appeared) item.moveX = item.moveY = 0;
			else if (changed) {
				item.moveX = (item.x - x) / rest;
				item.moveY = (item.y - y) / rest;
			}
			item.x = x + item.moveX * remaining;
			item.y = y + item.moveY * remaining;
			float shown = item.object instanceof SkinGroup g ? g.region.height : item.box.height;
			item.object.place(item.x - item.box.x, shownHeight - item.y - shown - item.box.y);
		}
	}

	private static float ratio(Align align) {
		return align == Align.center ? .5f : align == Align.end ? 1 : 0;
	}
}

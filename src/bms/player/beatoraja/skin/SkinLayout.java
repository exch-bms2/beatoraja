package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import com.badlogic.gdx.math.Rectangle;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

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

	private static final class Item {
		final SkinObject object;
		final int order;
		final boolean fill, autoWidth;
		/** Content relative to the object's own position. */
		final Rectangle box = new Rectangle();
		boolean visible;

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

	/** Measure the children, resize the group if it fits its content, and give every child its place in it. */
	void arrange(SkinGroup group, long time, MainState state, Rectangle original) {
		pass++;
		float sx = group.layoutX(), sy = group.layoutY();
		float main = 0, cross = 0;
		int count = 0;
		for (Item item : items) {
			item.visible = item.object.measure(time, state, pass, item.autoWidth, item.box);
			if (!item.visible || item.fill) continue;
			main += row ? item.box.width : item.box.height;
			cross = Math.max(cross, row ? item.box.height : item.box.width);
			count++;
		}
		empty = count == 0;
		float gap = this.gap * (row ? sx : sy);
		if (count > 1) main += gap * (count - 1);

		Rectangle r = group.region;
		float left = this.left * sx, right = this.right * sx, bottom = this.bottom * sy, top = this.top * sy;
		float width = fitWidth ? Math.max(r.width, left + right + (row ? main : cross)) : r.width;
		float height = fitHeight ? Math.max(r.height, bottom + top + (row ? cross : main)) : r.height;
		if (width != r.width || height != r.height) group.resize(original, width, height,
				ratio(row ? justify : align), ratio(row ? align : justify));

		float free = (row ? r.width - left - right : r.height - bottom - top) - main;
		if (justify == Align.between && count > 1) gap += Math.max(0, free) / (count - 1);
		// Distance from the start: the left edge of a row, the top edge of a column.
		float position = justify == Align.between ? 0 : free * ratio(justify);
		for (Item item : items) {
			if (!item.visible) continue;
			if (item.fill) {
				item.object.fill(r.width, r.height);
				continue;
			}
			float x, y;
			if (row) {
				x = left + position;
				y = r.height - top - item.box.height
						- (r.height - bottom - top - item.box.height) * ratio(align);
				position += item.box.width + gap;
			} else {
				x = left + (r.width - left - right - item.box.width) * ratio(align);
				y = r.height - top - position - item.box.height;
				position += item.box.height + gap;
			}
			item.object.place(x - item.box.x, y - item.box.y);
		}
	}

	private static float ratio(Align align) {
		return align == Align.center ? .5f : align == Align.end ? 1 : 0;
	}
}

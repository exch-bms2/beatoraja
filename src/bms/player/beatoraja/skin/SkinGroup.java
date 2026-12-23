package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import com.badlogic.gdx.math.Affine2;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;

/**
 * An invisible parent. Children add its position while preparing; its scale and rotation are applied by the batch
 * transform while drawing, so every kind of object inherits them without knowing about groups.
 * Parents must be prepared before their children.
 */
public final class SkinGroup extends SkinObject {
	private final boolean clipToBounds;
	/** Scale of each destination frame, or null when the group never scales. */
	private float[] scaleX, scaleY;
	private final Affine2 matrix = new Affine2(), inverse = new Affine2();
	/** Transform from the children's coordinates to the skin's, or null while it is the identity. */
	private Affine2 world;
	private Affine2 worldInverse;

	public SkinGroup(boolean clipToBounds) {
		this.clipToBounds = clipToBounds;
	}

	/** Scales in destination order. The arrays must have one element per destination. */
	public void setScale(float[] x, float[] y) {
		scaleX = x;
		scaleY = y;
	}

	private SkinLayout layout;
	/** Region before it was anchored. */
	private final Rectangle original = new Rectangle();

	public void setLayout(SkinLayout layout) { this.layout = layout; }
	public SkinLayout getLayout() { return layout; }
	int layoutPass() { return layout == null ? 0 : layout.pass(); }

	@Override public void prepareRegion(long time, MainState state) {
		super.prepareRegion(time, state);
		if (layout != null) original.set(region);
	}

	@Override protected boolean measureContent(long time, MainState state, boolean autoWidth, Rectangle box) {
		if (layout == null) return super.measureContent(time, state, autoWidth, box);
		if (layout.collapsed()) return false;
		// The parent plans with the final size, so both arrive there together.
		box.set(0, 0, layout.targetWidth(), layout.targetHeight());
		return true;
	}

	@Override void arrange(long time, MainState state) {
		if (layout != null) layout.arrange(this, time, state, original);
	}

	/** Grow to a size, keeping the edges where the content starts; an anchor or a parent's layout decides otherwise. */
	void resize(Rectangle original, float width, float height, float fromLeft, float fromTop) {
		float x = region.x - (width - region.width) * fromLeft, y = region.y - (height - region.height) * (1 - fromTop);
		float sx = layoutX(), sy = layoutY();
		region.set(original.x, original.y, width / sx, height / sy);
		if (reanchor()) return;
		if (getGroup() != null && getGroup().layout != null) {
			x = original.x * sx;
			y = original.y * sy;
		}
		region.set(x, y, width, height);
	}

	Affine2 world() { return world; }

	/** The innermost group with an effect, starting from this one. Its children are drawn as one image. */
	SkinGroup layer() {
		for (SkinGroup g = this; g != null; g = g.getGroup()) if (g.getEffect() != null) return g;
		return null;
	}

	SkinGroup outerLayer() { return getGroup() == null ? null : getGroup().layer(); }

	/** The opacity of a group with an effect applies once to the finished image. */
	float childAlpha() { return getEffect() == null ? color.a : 1; }

	/** Whether the effects of this group and its parents leave a point of the skin visible. */
	boolean showsPoint(Vector2 point) {
		for (SkinGroup g = layer(); g != null; g = g.outerLayer()) {
			Vector2 local = new Vector2(point);
			g.toLocal(local);
			if (!g.region.contains(local) || !g.insideMask(local.x, local.y)) return false;
		}
		return true;
	}

	@Override SkinGroup space() { return this; }

	/** Map a point of the skin into the children's coordinates. */
	void toLocal(Vector2 point) {
		if (worldInverse != null) worldInverse.applyTo(point);
	}

	/** Replace a rectangle in the children's coordinates by its bounding box in the skin's coordinates. */
	public void toSkin(Rectangle r) {
		if (world != null) bounds(world, r);
	}

	static void bounds(Affine2 t, Rectangle r) {
		float x = t.m00 * r.x + t.m01 * r.y + t.m02, y = t.m10 * r.x + t.m11 * r.y + t.m12;
		float ax = t.m00 * r.width, bx = t.m01 * r.height, ay = t.m10 * r.width, by = t.m11 * r.height;
		r.set(x + Math.min(0, ax) + Math.min(0, bx), y + Math.min(0, ay) + Math.min(0, by),
				Math.abs(ax) + Math.abs(bx), Math.abs(ay) + Math.abs(by));
	}

	@Override void prepareSpace() {
		SkinGroup parent = getGroup();
		world = parent == null ? null : parent.world;
		worldInverse = parent == null ? null : parent.worldInverse;
		if (clipToBounds) setClip(region);

		float sx = scaleX == null ? 1 : frameValue(scaleX), sy = scaleY == null ? 1 : frameValue(scaleY);
		float degrees = frameAngle() % 360;
		if (sx == 1 && sy == 1 && degrees == 0) return;
		if (sx == 0 || sy == 0) {
			draw = false;
			return;
		}
		float px = region.x + pivotX() * region.width, py = region.y + pivotY() * region.height;
		// Exact quarter turns keep clips and pixel edges aligned.
		double radians = Math.toRadians(degrees);
		float cos = degrees % 180 == 0 ? (degrees == 0 ? 1 : -1) : degrees % 90 == 0 ? 0 : (float)Math.cos(radians);
		float sin = degrees % 180 == 0 ? 0 : (float)Math.sin(radians);
		// The skin's coordinates may be stretched on screen; an anchored group must rotate without shearing.
		float aspect = layoutAspect();
		matrix.m00 = cos * sx;
		matrix.m01 = -sin * aspect * sy;
		matrix.m10 = sin / aspect * sx;
		matrix.m11 = cos * sy;
		matrix.m02 = px - matrix.m00 * px - matrix.m01 * py;
		matrix.m12 = py - matrix.m10 * px - matrix.m11 * py;
		if (world != null) matrix.preMul(world);
		inverse.set(matrix).inv();
		world = matrix;
		worldInverse = inverse;
	}

	@Override public void draw(Skin.SkinObjectRenderer renderer) {}
	@Override public void dispose() { setDisposed(); }
}

package bms.player.beatoraja.skin;

import bms.player.beatoraja.skin.json.JsonSkin.Insets;
import bms.player.beatoraja.skin.text.SkinText;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.math.Rectangle;

/** Place a destination in the skin's logical coordinates, preserving its physical aspect ratio. */
public final class SkinAnchor {
	private final float ax, ay, left, bottom, right, top, width, height, sx, sy;
	private final boolean fit;
	private float fx = 1, fy = 1, aspect = 1;
	private float originX, originY;

	public static void validate(String anchor) {
		if (!anchor.matches("(top|bottom)(-left|-right)?|left|center|right"))
			throw new IllegalArgumentException("Unknown anchor " + anchor);
	}

	public SkinAnchor(Skin skin, String anchor, Insets margin, Insets safe, boolean fit) {
		validate(anchor);
		if (margin == null) margin = new Insets();
		if (safe == null) safe = new Insets();
		this.fit = fit;
		ax = anchor.endsWith("left") ? 0 : anchor.endsWith("right") ? 1 : .5f;
		ay = anchor.startsWith("bottom") ? 0 : anchor.startsWith("top") ? 1 : .5f;
		left = margin.left + safe.left;
		bottom = margin.bottom + safe.bottom;
		right = margin.right + safe.right;
		top = margin.top + safe.top;
		width = skin.getWidth();
		height = skin.getHeight();
		sx = (float)skin.getScaleX();
		sy = (float)skin.getScaleY();
	}

	void apply(SkinObject obj) {
		float w = width, h = height;
		if (fit) {
			var target = SkinRenderTarget.current();
			if (target != null) {
				w = target.width();
				h = target.height();
			} else if (Gdx.graphics != null) {
				w = Gdx.graphics.getBackBufferWidth();
				h = Gdx.graphics.getBackBufferHeight();
			}
		}
		float align = obj instanceof SkinText text ? text.getAlign() * .5f : 0;
		place(obj.region, w, h, align);
	}

	void place(Rectangle r, float w, float h, float align) {
		fx = fy = aspect = 1;
		if (fit && w > 0 && h > 0) {
			float xScale = w * sx / width, yScale = h * sy / height;
			float scale = Math.min(xScale, yScale);
			fx = scale / xScale;
			fy = scale / yScale;
			aspect = (width / w) / (height / h);
		}
		originX = width * ax + sx * (left * (1-ax) - right * ax) * fx - ax * r.width * fx;
		originY = height * ay + sy * (bottom * (1-ay) - top * ay) * fy - ay * r.height * fy;
		scale(r);
		r.x += originX + align * r.width;
		r.y += originY;
	}

	void scale(Rectangle r) {
		r.set(r.x * fx, r.y * fy, r.width * fx, r.height * fy);
	}

	void clip(Rectangle r) {
		scale(r);
		r.x += originX;
		r.y += originY;
	}

	/** Horizontal over vertical length, in the skin's coordinates, of a square on screen. */
	float aspect() { return aspect; }
	float scaleX() { return fx; }
	float scaleY() { return fy; }
}

package bms.player.beatoraja.skin;

import bms.player.beatoraja.util.ShaderManager;
import bms.player.beatoraja.skin.json.JsonSkin;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import static com.badlogic.gdx.graphics.GL20.*;

/** Single-pass image effects, for one image or for a layer holding text, a nine-slice image or a whole group. The skin loader owns source textures and ShaderManager owns the shared program. */
public final class SkinEffect {
	// Ordinals are shared with u_filter and u_mask in skin_effect.frag.
	private enum Filter { none, grayscale, invert, sepia, blur }
	private enum Blend { normal, add, multiply, screen }
	private enum Mask { none, circle, ellipse, roundrect, alpha }
	private final Filter filter;
	private final Blend blend;
	private final Mask mask;
	private final float strength, radius;
	private final boolean inverse;
	private final Texture alpha;

	public SkinEffect(JsonSkin.Destination d, Texture alpha) {
		filter = Filter.valueOf(d.shader == null ? "none" : d.shader);
		blend = Blend.valueOf(d.composite == null ? "normal" : d.composite);
		mask = Mask.valueOf(d.mask == null ? "none" : d.mask);
		inverse = d.invertMask;
		strength = d.strength;
		radius = d.maskRadius;
		this.alpha = alpha;
		if (!(strength >= 0 && strength <= 1 && radius >= 0 && radius <= .5f)
				|| d.blend != 0 || inverse && mask == Mask.none
				|| (mask == Mask.alpha) != (d.maskSource != null))
			throw new IllegalArgumentException("Invalid effect parameters for " + d.id);
	}

	boolean hasMask() { return mask != Mask.none; }

	boolean contains(Rectangle r, float x, float y) {
		if (mask == Mask.none || mask == Mask.alpha) return true;
		float w = r.width, h = r.height;
		if (w <= 0 || h <= 0 || !r.contains(x, y)) return false;
		float dx = Math.abs(x - r.x - w/2), dy = Math.abs(y - r.y - h/2);
		float rad = Math.min(w,h) * (mask == Mask.roundrect ? radius : .5f);
		if (mask == Mask.roundrect) {
			dx = Math.max(0, dx - w/2 + rad);
			dy = Math.max(0, dy - h/2 + rad);
		}
		boolean inside = mask == Mask.ellipse ? dx*dx/(w*w) + dy*dy/(h*h) <= .25f : dx*dx + dy*dy <= rad*rad;
		return inside != inverse;
	}

	public void draw(SpriteBatch batch, TextureRegion image, Rectangle r, Color tint, float cx, float cy, float angle) {
		if (r.width == 0 || r.height == 0) return;
		float u = image.getU(), v = image.getV(), u2 = image.getU2(), v2 = image.getV2();
		apply(batch, image.getTexture(), false, r, new float[] {u, v, u2, v2},
				new float[] {1/(u2-u), 0, -u/(u2-u)}, new float[] {0, 1/(v2-v), -v/(v2-v)}, () -> {
			batch.setColor(tint);
			batch.draw(image, r.x, r.y, cx*r.width, cy*r.height, r.width, r.height, 1, 1, angle);
		});
	}

	/**
	 * Draw the part of a screen-sized, premultiplied layer that lies under area.
	 * Both rectangles are in the batch's current coordinates; the mask is fitted to bounds.
	 */
	void drawLayer(SpriteBatch batch, Texture layer, Rectangle area, Rectangle bounds, Color tint) {
		if (bounds.width <= 0 || bounds.height <= 0) return;
		// Position to layer coordinates; both are affine because the skin's projection is orthographic.
		float[] m = new Matrix4(batch.getProjectionMatrix()).mul(batch.getTransformMatrix()).val;
		float a = m[Matrix4.M00]/2, b = m[Matrix4.M01]/2, c = (m[Matrix4.M03]+1)/2;
		float d = m[Matrix4.M10]/2, e = m[Matrix4.M11]/2, f = (m[Matrix4.M13]+1)/2;
		float det = a*e - b*d;
		if (det == 0) return;
		float x = bounds.x, y = bounds.y + bounds.height, w = det*bounds.width, h = -det*bounds.height;
		float[] maskX = {e/w, -b/w, (b*f - c*e - x*det)/w}, maskY = {-d/h, a/h, (c*d - a*f - y*det)/h};
		float color = tint.toFloatBits();
		float[] vertices = new float[20];
		for (int i = 0; i < 4; i++) {
			float px = area.x + (i == 2 || i == 3 ? area.width : 0), py = area.y + (i == 1 || i == 2 ? area.height : 0);
			vertices[i*5] = px;
			vertices[i*5+1] = py;
			vertices[i*5+2] = color;
			vertices[i*5+3] = a*px + b*py + c;
			vertices[i*5+4] = d*px + e*py + f;
		}
		apply(batch, layer, true, bounds, new float[] {0, 0, 1, 1}, maskX, maskY, () -> batch.draw(layer, vertices, 0, 20));
	}

	private void apply(SpriteBatch batch, Texture image, boolean premultiplied, Rectangle r, float[] uv,
			float[] maskX, float[] maskY, Runnable draw) {
		var shader = ShaderManager.getShader("skin_effect");
		if (shader == null) throw new IllegalStateException("Cannot compile skin_effect");
		var previous = batch.getShader();
		float color = batch.getPackedColor();
		int src = batch.getBlendSrcFunc(), dst = batch.getBlendDstFunc();
		int srcA = batch.getBlendSrcFuncAlpha(), dstA = batch.getBlendDstFuncAlpha();
		try {
			batch.setShader(shader);
			shader.setUniformi("u_filter", filter.ordinal());
			shader.setUniformi("u_mask", mask.ordinal());
			shader.setUniformi("u_maskTexture", alpha == null ? 0 : 1);
			shader.setUniformi("u_invert", inverse ? 1 : 0);
			shader.setUniformf("u_params", strength, radius, Math.abs(r.width), Math.abs(r.height));
			shader.setUniformi("u_premultiplied", premultiplied ? 1 : 0);
			shader.setUniformf("u_uv", uv[0], uv[1], uv[2], uv[3]);
			shader.setUniformf("u_maskX", maskX[0], maskX[1], maskX[2]);
			shader.setUniformf("u_maskY", maskY[0], maskY[1], maskY[2]);
			shader.setUniformf("u_pixel", 1f/image.getWidth(), 1f/image.getHeight());
			if (alpha != null) {
				try { alpha.bind(1); } finally { Gdx.gl.glActiveTexture(GL_TEXTURE0); }
			}
			int source = switch (blend) {
				case multiply -> GL_DST_COLOR;
				case screen -> GL_ONE_MINUS_DST_COLOR;
				default -> GL_ONE;
			};
			int destination = blend == Blend.add || blend == Blend.screen ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA;
			batch.setBlendFunctionSeparate(source, destination, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
			draw.run();
		} finally {
			batch.setShader(previous);
			batch.setPackedColor(color);
			batch.setBlendFunctionSeparate(src, dst, srcA, dstA);
		}
	}
}

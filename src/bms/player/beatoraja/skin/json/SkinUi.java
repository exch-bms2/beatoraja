package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.skin.*;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import java.util.*;

/** Per-definition UI resources. The owning Skin releases generated textures. */
final class SkinUi {
	private final Map<String, String> colors = new HashMap<>();
	private final Map<String, JsonSkin.Shape> shapes = new HashMap<>();
	private final Map<String, JsonSkin.Image> images = new HashMap<>();
	/** Group ID by child ID. */
	private final Map<String, String> parents = new HashMap<>();
	private final Map<String, SkinGroup> groups = new LinkedHashMap<>();
	private final List<JsonSkin.Destination> groupDestinations = new ArrayList<>();
	private final Map<Key, TextureRegion> textures = new HashMap<>();
	private record Key(String id, int width, int height) {}

	private final JsonSkin.Insets safeArea;

	SkinUi(JsonSkin.Skin skin) {
		safeArea = skin.safeArea;
		for (var c : skin.color) {
			if (colors.put(c.id, c.value) != null) throw new IllegalArgumentException("Duplicate color " + c.id);
			color(c.value);
		}
		for (var image : skin.image) {
			checkPointer(image, image.id);
			if (image.ninepatch != null) SkinImage.validatePatch(image.ninepatch, image.w, image.h);
			images.put(image.id, image);
		}
		for (var shape : skin.shape) {
			shapes.put(shape.id, shape);
			checkPointer(shape, shape.id);
			color(shape.color);
			color(shape.borderColor);
			if (shape.endColor != null) color(shape.endColor);
			if (shape.radius < 0 || shape.borderWidth < 0) throw new IllegalArgumentException("Invalid shape " + shape.id);
			switch (shape.type) {
				case "rect", "roundrect", "circle", "ellipse", "arc", "line", "gradient" -> {}
				case "polygon" -> {
					if (shape.points == null || shape.points.length < 6 || shape.points.length % 2 != 0)
						throw new IllegalArgumentException("Invalid polygon " + shape.id);
				}
				default -> throw new IllegalArgumentException("Unknown shape " + shape.type);
			}
		}
		for (var g : skin.group) {
			if (groups.put(g.id, new SkinGroup(g.clip)) != null) throw new IllegalArgumentException("Duplicate group " + g.id);
		}
		for (var g : skin.group) for (String child : g.children) {
			if (parents.put(child, g.id) != null)
				throw new IllegalArgumentException("Repeated group member " + child);
		}
		for (String id : groups.keySet()) depth(id);
		for (var d : skin.destination) if (groups.containsKey(d.id)) groupDestinations.add(d);
		groupDestinations.sort(Comparator.comparingInt(d -> depth(d.id)));
		checkGroupFrames(skin);
		checkLayouts(skin);
		for (var d : skin.destination) {
			checkPointer(d, d.id);
			if (d.anchor != null) {
				SkinAnchor.validate(d.anchor);
				if (parent(d) != null) throw new IllegalArgumentException("Anchor the group instead of " + d.id);
			} else if (d.margin != null) throw new IllegalArgumentException("Missing anchor for " + d.id);
			if (d.hasEffect()) {
				if (!shapes.containsKey(d.id) && !images.containsKey(d.id) && !groups.containsKey(d.id)
						&& Arrays.stream(skin.text).noneMatch(t -> d.id.equals(t.id))
						&& Arrays.stream(skin.imageset).noneMatch(s -> d.id.equals(s.id)))
					throw new IllegalArgumentException("Effects require a shape, image, imageset, text or group: " + d.id);
				if (groups.containsKey(d.id)) checkLayer(skin, d);
				if (d.maskSource != null && Arrays.stream(skin.source).noneMatch(s -> d.maskSource.equals(s.id)))
					throw new IllegalArgumentException("Unknown mask source " + d.maskSource);
				new SkinEffect(d, null);
			}
			if (d.dst == null) continue;
			for (var frame : d.dst) {
				if (frame.easing != null) SkinEasing.parse(frame.easing);
				if (frame.color == null) continue;
				int rgba = color(frame.color);
				frame.r = rgba >>> 24;
				frame.g = rgba >>> 16 & 255;
				frame.b = rgba >>> 8 & 255;
				if (frame.a == Integer.MIN_VALUE) frame.a = rgba & 255;
			}
		}
	}

	private void checkPointer(JsonSkin.Pointer p, String id) {
		if (p.hitRect != null && (p.hitRect.w <= 0 || p.hitRect.h <= 0))
			throw new IllegalArgumentException("Invalid hitRect " + id);
		if (p.hitShape != null && !Set.of("rect", "circle", "ellipse").contains(p.hitShape))
			throw new IllegalArgumentException("Invalid hitShape " + id);
	}

	private int color(String value) {
		String hex = colors.getOrDefault(value, value);
		if (hex == null || !hex.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"))
			throw new IllegalArgumentException("Invalid color " + value);
		return Integer.parseUnsignedInt(hex.substring(1) + (hex.length() == 7 ? "ff" : ""), 16);
	}

	SkinGroup group(String id) { return groups.get(id); }

	/** Parents first, so that they are prepared before their children. */
	List<JsonSkin.Destination> groupDestinations() { return groupDestinations; }

	/** Children are drawn as one image, so nothing else may be drawn between them. */
	private void checkLayer(JsonSkin.Skin skin, JsonSkin.Destination group) {
		if (!sized(group, true) || !sized(group, false))
			throw new IllegalArgumentException("Effects require the size of group " + group.id);
		boolean started = false, ended = false;
		for (var d : skin.destination) {
			if (groups.containsKey(d.id)) continue;
			boolean member = false;
			for (String p = parent(d); p != null; p = parents.get(p)) member |= p.equals(group.id);
			if (member && ended)
				throw new IllegalArgumentException("Draw the children of group " + group.id + " in succession: " + d.id);
			started |= member;
			ended |= started && !member;
		}
	}

	private record Flow(JsonSkin.Layout layout, List<String> children, SkinLayout.Fit fit) {
		boolean fits(boolean width) {
			return fit == SkinLayout.Fit.both || fit == (width ? SkinLayout.Fit.width : SkinLayout.Fit.height);
		}
	}
	/** Layouts by group ID. */
	private final Map<String, Flow> flows = new HashMap<>();

	private static <E extends Enum<E>> E option(Class<E> type, String name, String group) {
		try {
			return Enum.valueOf(type, name);
		} catch (IllegalArgumentException | NullPointerException e) {
			throw new IllegalArgumentException("Unknown layout " + type.getSimpleName().toLowerCase(Locale.ROOT)
					+ " " + name + " in group " + group);
		}
	}

	private void checkLayouts(JsonSkin.Skin skin) {
		for (var g : skin.group) {
			var l = g.layout;
			if (l == null) continue;
			option(SkinLayout.Type.class, l.type, g.id);
			option(SkinLayout.Align.class, l.justify, g.id);
			if (option(SkinLayout.Align.class, l.align, g.id) == SkinLayout.Align.between)
				throw new IllegalArgumentException("Use between for justify in group " + g.id);
			var p = l.padding;
			if (p == null || !Float.isFinite(l.gap + p.left + p.bottom + p.right + p.top))
				throw new IllegalArgumentException("Invalid layout of group " + g.id);
			if (l.duration < 0 || l.duration > ListRows.MAX_DURATION)
				throw new IllegalArgumentException("Invalid layout duration of group " + g.id);
			SkinEasing.parse(l.easing);
			flows.put(g.id, new Flow(l, List.of(g.children), option(SkinLayout.Fit.class, l.fit, g.id)));
		}
		Set<String> texts = new HashSet<>(), numbers = new HashSet<>();
		for (var t : skin.text) texts.add(t.id);
		for (var v : skin.value) numbers.add(v.id);
		for (var d : skin.destination) {
			var parent = flows.get(parent(d));
			if (parent == null) {
				if (d.fill || d.autoWidth) throw new IllegalArgumentException("fill and autoWidth need a layout: " + d.id);
				continue;
			}
			if (d.fill && (d.autoWidth || !shapes.containsKey(d.id) && !images.containsKey(d.id)))
				throw new IllegalArgumentException("fill requires a shape or image: " + d.id);
			if (d.autoWidth && !texts.contains(d.id) && !numbers.contains(d.id))
				throw new IllegalArgumentException("autoWidth requires a text or value: " + d.id);
			if (groups.containsKey(d.id) && !(sized(d, true) && sized(d, false)))
				throw new IllegalArgumentException("Layout requires the size of group " + d.id);
		}
	}

	/** Whether a group has a width or height, from its destination or its content. */
	private boolean sized(JsonSkin.Destination d, boolean width) {
		var flow = flows.get(d.id);
		return flow != null && flow.fits(width)
				|| d.dst != null && Arrays.stream(d.dst).anyMatch(f -> (width ? f.w : f.h) > 0);
	}

	/** Join the parent's layout, if it has one. */
	private void flow(SkinObject obj, JsonSkin.Destination d) {
		var flow = flows.get(parent(d));
		if (flow != null && groups.get(parent(d)).getLayout() != null) groups.get(parent(d)).getLayout().add(obj, flow.children.indexOf(d.id), d.fill, d.autoWidth);
	}

	private String parent(JsonSkin.Destination d) { return d.group != null ? d.group : parents.get(d.id); }

	private int depth(String id) {
		int depth = 0;
		for (String p = parents.get(id); p != null; p = parents.get(p))
			if (++depth > groups.size()) throw new IllegalArgumentException("Cyclic group " + id);
		return depth;
	}

	private void checkGroupFrames(JsonSkin.Skin skin) {
		Set<String> tilted = new HashSet<>(), clipped = new HashSet<>();
		// Clipped object and the innermost group whose rotation the clip has to follow; list rows repeat their IDs.
		List<Map.Entry<String,String>> clipGroups = new ArrayList<>();
		for (var g : skin.group) if (g.clip) {
			clipped.add(g.id);
			clipGroups.add(Map.entry(g.id, g.id));
		}
		for (var d : skin.destination) {
			if (d.dst == null) continue;
			boolean group = groups.containsKey(d.id), clip = false;
			int angle = 0;
			for (int i = 0; i < d.dst.length; i++) {
				var f = d.dst[i];
				clip |= f.clip_x != Integer.MIN_VALUE || f.clip_y != Integer.MIN_VALUE
						|| f.clip_w != Integer.MIN_VALUE || f.clip_h != Integer.MIN_VALUE;
				if (!group) {
					if (!Float.isNaN(f.scale) || !Float.isNaN(f.scaleX) || !Float.isNaN(f.scaleY))
						throw new IllegalArgumentException("Scale requires a group: " + d.id);
					continue;
				}
				if (Float.isInfinite(f.scale) || Float.isInfinite(f.scaleX) || Float.isInfinite(f.scaleY))
					throw new IllegalArgumentException("Invalid scale " + d.id);
				if (f.angle == Integer.MIN_VALUE) continue;
				if (f.angle % 90 != 0 || i > 0 && f.angle != angle) tilted.add(d.id);
				angle = f.angle;
			}
			if (!clip) continue;
			if (clipped.contains(d.id)) throw new IllegalArgumentException("Use either clip or clip_x/y/w/h: " + d.id);
			String inner = group ? d.id : parent(d);
			if (inner != null) clipGroups.add(Map.entry(d.id, inner));
		}
		// Clips are axis-aligned scissor rectangles, which cannot follow a tilted parent.
		for (var clip : clipGroups)
			for (String p = clip.getValue(); p != null; p = parents.get(p))
				if (tilted.contains(p))
					throw new IllegalArgumentException("Cannot clip " + clip.getKey() + " in rotated group " + p);
	}

	void bindGroup(Skin skin, SkinGroup group, JsonSkin.Destination d) {
		anchor(skin, group, d);
		group.setGroup(groups.get(parents.get(d.id)));
		var flow = flows.get(d.id);
		if (flow != null) {
			var l = flow.layout;
			float sx = (float)skin.getScaleX(), sy = (float)skin.getScaleY();
			group.setLayout(new SkinLayout(SkinLayout.Type.valueOf(l.type), l.gap * (l.type.equals("row") ? sx : sy),
					l.padding.left * sx, l.padding.bottom * sy, l.padding.right * sx, l.padding.top * sy,
					SkinLayout.Align.valueOf(l.align), SkinLayout.Align.valueOf(l.justify), flow.fit));
			group.getLayout().setMotion(l.duration, SkinEasing.parse(l.easing));
		}
		flow(group, d);
		float[] x = new float[d.dst.length], y = new float[d.dst.length];
		float lastX = 1, lastY = 1;
		boolean scaled = false;
		for (int i = 0; i < d.dst.length; i++) {
			var f = d.dst[i];
			x[i] = lastX = !Float.isNaN(f.scaleX) ? f.scaleX : !Float.isNaN(f.scale) ? f.scale : lastX;
			y[i] = lastY = !Float.isNaN(f.scaleY) ? f.scaleY : !Float.isNaN(f.scale) ? f.scale : lastY;
			scaled |= lastX != 1 || lastY != 1;
		}
		if (scaled) group.setScale(x, y);
	}

	void anchor(Skin skin, SkinObject obj, JsonSkin.Destination d) {
		if (d.anchor != null) obj.setAnchor(new SkinAnchor(skin, d.anchor, d.margin, safeArea, d.fit));
	}

	void bind(Skin skin, SkinObject obj, JsonSkin.Destination d) {
		anchor(skin, obj, d);
		obj.setGroup(groups.get(parent(d)));
		flow(obj, d);
		var image = images.get(d.id);
		if (image != null && image.ninepatch != null && obj instanceof SkinImage si)
			si.setNinePatch(image.ninepatch, (float)skin.getScaleX(), (float)skin.getScaleY());
		var shape = shapes.get(d.id);
		PointerBinding.bind(obj, skin, d, shape != null ? shape : image);
	}

	SkinObject shape(Skin skin, JsonSkin.Destination d) {
		var s = shapes.get(d.id);
		if (s == null) return null;
		int w = 1, h = 1;
		if (!s.type.equals("rect") || s.radius > 0 || s.borderWidth > 0) {
			for (var frame : d.dst) {
				w = Math.max(w, frame.w);
				h = Math.max(h, frame.h);
			}
		}
		Key key = new Key(s.id, Math.min(2048, w), Math.min(2048, h));
		var region = textures.computeIfAbsent(key, k -> {
			Pixmap pixmap = raster(s, k.width, k.height);
			try {
				Texture texture = new Texture(pixmap);
				skin.addResource(texture);
				texture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
				return new TextureRegion(texture);
			} finally {
				pixmap.dispose();
			}
		});
		var obj = new ShapeObject(region);
		if (s.act != null) {
			obj.setClickevent(s.act);
			obj.setClickeventType(s.click);
		}
		return obj;
	}

	Pixmap raster(JsonSkin.Shape s, int w, int h) {
		int fill = color(s.color), border = color(s.borderColor);
		int end = s.endColor == null ? fill : color(s.endColor);
		Pixmap map = new Pixmap(w, h, Pixmap.Format.RGBA8888);
		map.setBlending(Pixmap.Blending.None);
		float radius = Math.min(Math.min(w,h)/2f, s.type.equals("roundrect") && s.radius == 0 ? 8 : s.radius);
		Color top = new Color(end), bottom = new Color(fill), row = new Color();
		for (int y = 0; y < h; y++) {
			int rgba = end == fill ? fill : Color.rgba8888(row.set(bottom).lerp(top, y/(float)Math.max(1,h-1)));
			for (int x = 0; x < w; x++) {
				float u = x + .5f, v = y + .5f;
				float distance;
				switch (s.type) {
					case "circle", "ellipse", "arc" -> {
						float rx = w*.5f, ry = h*.5f;
						if (s.type.equals("circle")) rx = ry = Math.min(rx, ry);
						double dx = (u-w*.5)/rx, dy = (v-h*.5)/ry;
						distance = (float)((1-Math.sqrt(dx*dx + dy*dy))*Math.min(rx, ry));
						if (s.type.equals("arc") && !PointerBinding.inArc(dx, dy, s.startAngle, s.sweep)) continue;
					}
					case "polygon" -> {
						if (!PointerBinding.inPolygon(s.points, u/w, v/h)) continue;
						distance = Float.MAX_VALUE;
					}
					default -> {
						float dx = Math.min(u, w-u), dy = Math.min(v, h-v);
						distance = dx < radius && dy < radius
								? radius - (float)Math.hypot(radius-dx, radius-dy) : Math.min(dx,dy);
					}
				}
				if (distance <= -.5f) continue;
				int pixel = distance < s.borderWidth && s.borderWidth > 0 ? border : rgba;
				if (distance < .5f) pixel = (pixel & ~255) | Math.round((pixel & 255)*(distance+.5f));
				map.drawPixel(x, h-1-y, pixel);
			}
		}
		return map;
	}

	private static final class ShapeObject extends SkinObject {
		private final TextureRegion image;
		ShapeObject(TextureRegion image) { this.image = image; }
		@Override public void draw(Skin.SkinObjectRenderer renderer) { draw(renderer, image); }
		@Override public void dispose() { setDisposed(); }
	}
}

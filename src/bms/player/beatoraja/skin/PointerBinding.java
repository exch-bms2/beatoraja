package bms.player.beatoraja.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.property.Event;
import com.badlogic.gdx.math.Rectangle;

/** Mouse coordinates are in screen units, hitRect in local skin units. */
public final class PointerBinding {
	private final Event click, right, press, release, twice, enter, leave, wheel, drag, focus, blur;
	private final String shape;
	private final JsonSkin.Shape geometry;
	private final Rectangle rect;

	public static void bind(SkinObject obj, Skin skin, JsonSkin.Pointer dst, JsonSkin.Pointer source) {
		if (!specified(dst) && !specified(source) && !(source instanceof JsonSkin.Shape && obj.getClickevent() != null)) return;
		obj.setPointer(new PointerBinding(dst, source, (float)skin.getScaleX(), (float)skin.getScaleY()));
	}

	private static boolean specified(JsonSkin.Pointer p) {
		return p != null && (p.onClick != null || p.onRightClick != null || p.onPress != null || p.onRelease != null
				|| p.onDoubleClick != null || p.onMouseEnter != null || p.onMouseLeave != null || p.onWheel != null
				|| p.onDrag != null || p.onFocus != null || p.onBlur != null || p.hitRect != null || p.hitShape != null);
	}

	public PointerBinding(JsonSkin.Pointer d, JsonSkin.Pointer s, float sx, float sy) {
		if (s == null) s = new JsonSkin.Pointer();
		click = d.onClick != null ? d.onClick : s.onClick;
		right = d.onRightClick != null ? d.onRightClick : s.onRightClick;
		press = d.onPress != null ? d.onPress : s.onPress;
		release = d.onRelease != null ? d.onRelease : s.onRelease;
		twice = d.onDoubleClick != null ? d.onDoubleClick : s.onDoubleClick;
		enter = d.onMouseEnter != null ? d.onMouseEnter : s.onMouseEnter;
		leave = d.onMouseLeave != null ? d.onMouseLeave : s.onMouseLeave;
		wheel = d.onWheel != null ? d.onWheel : s.onWheel;
		drag = d.onDrag != null ? d.onDrag : s.onDrag;
		focus = d.onFocus != null ? d.onFocus : s.onFocus;
		blur = d.onBlur != null ? d.onBlur : s.onBlur;
		var r = d.hitRect != null ? d.hitRect : s.hitRect;
		rect = r == null ? null : new Rectangle(r.x*sx, r.y*sy, r.w*sx, r.h*sy);
		geometry = s instanceof JsonSkin.Shape g ? g : null;
		shape = d.hitShape != null ? d.hitShape : s.hitShape != null ? s.hitShape : geometry != null ? geometry.type : "rect";
	}

	public boolean contains(Rectangle region, int x, int y) {
		return contains(region, x, y, 1, 1);
	}

	/** x and y are in the skin's coordinates; groups may move, scale, rotate or clip the object. */
	boolean contains(SkinObject obj, int x, int y) {
		var point = obj.localPoint(x, y);
		return point != null && containsLocal(obj, point.x, point.y);
	}

	boolean containsLocal(SkinObject obj, float x, float y) {
		return obj.insideMask(x, y) && contains(obj.region, x, y, obj.layoutX(), obj.layoutY());
	}

	private boolean contains(Rectangle region, float x, float y, float sx, float sy) {
		float w = rect == null ? region.width : rect.width*sx, h = rect == null ? region.height : rect.height*sy;
		float u = x - region.x - (rect == null ? 0 : rect.x*sx), v = y - region.y - (rect == null ? 0 : rect.y*sy);
		if (w <= 0 || h <= 0 || u < 0 || v < 0 || u > w || v > h) return false;
		if ("polygon".equals(shape)) return geometry != null && inPolygon(geometry.points, u/w, v/h);
		float dx = (2*u-w)/("circle".equals(shape) ? Math.min(w,h) : w);
		float dy = (2*v-h)/("circle".equals(shape) ? Math.min(w,h) : h);
		return switch (shape) {
			case "circle", "ellipse" -> dx*dx + dy*dy <= 1;
			case "arc" -> geometry != null && dx*dx + dy*dy <= 1 && inArc(dx,dy,geometry.startAngle,geometry.sweep);
			default -> true;
		};
	}

	public static boolean inArc(double x, double y, int start, int sweep) {
		double angle = Math.toDegrees(Math.atan2(y,x)) - start % 360;
		return ((sweep < 0 ? -angle : angle) + 720) % 360 < Math.abs((double)sweep);
	}

	public static boolean inPolygon(float[] p, float x, float y) {
		boolean inside = false;
		for (int i = 0, j = p.length-2; i < p.length; j = i, i += 2) {
			if ((p[i+1] > y) != (p[j+1] > y) && x < (p[j]-p[i])*(y-p[i+1])/(p[j+1]-p[i+1])+p[i]) inside = !inside;
		}
		return inside;
	}

	static final class Input {
		private SkinObject hovered, focused, captured, lastClick;
		private long lastTime;
		private int button;

		private final Skin owner;
		Input(Skin owner) { this.owner = owner; }

		private void fire(MainState state, Event event, int x, int y) {
			if (event == null) return;
			try {
				event.exec(state, x, y);
			} catch (RuntimeException | StackOverflowError e) {
				owner.logObjectFailure(event,e);
			}
		}

		private static boolean active(SkinObject o, MainState state) {
			return o.draw && o.isPanelActive(state);
		}

		boolean move(SkinObject[] objects, MainState state, int x, int y, int scroll) {
			SkinObject next = null, target = null;
			for (int i = objects.length - 1; i >= 0; i--) {
				var o = objects[i];
				var p = o.pointer;
				if (p == null || (p.enter == null && p.leave == null && (scroll == 0 || p.wheel == null))
						|| !active(o,state) || !p.contains(o,x,y)) continue;
				if (next == null && (p.enter != null || p.leave != null)) next = o;
				if (target == null && p.wheel != null) target = o;
			}
			if (hovered != next) {
				if (hovered != null) fire(state, hovered.pointer.leave, x,y);
				hovered = next;
				if (next != null) fire(state, next.pointer.enter, x,y);
			}
			if (captured != null && !active(captured,state)) captured = null;
			if (focused != null && !active(focused,state)) focus(state,null,x,y);
			if (scroll == 0 || target == null) return false;
			fire(state,target.pointer.wheel,scroll,0);
			return true;
		}

		private void focus(MainState state, SkinObject next, int x, int y) {
			if (focused == next) return;
			if (focused != null) fire(state,focused.pointer.blur,x,y);
			focused = next;
			if (next != null) fire(state,next.pointer.focus,x,y);
		}

		boolean press(MainState state, SkinObject o, int b, int x, int y) {
			var p = o.pointer;
			if (p == null || !p.contains(o,x,y)) return false;
			if (p.press == null && p.release == null && p.drag == null && p.focus == null && p.blur == null
					&& !(b == 0 && (p.click != null || p.twice != null)) && !(b == 1 && p.right != null)) return false;
			captured = o;
			button = b;
			focus(state,o,x,y);
			fire(state,p.press,x,y);
			return true;
		}

		boolean drag(MainState state, int x, int y) {
			if (captured == null || !active(captured,state)) return false;
			fire(state,captured.pointer.drag,x,y);
			return true;
		}

		void release(MainState state, int b, int x, int y) {
			if (captured == null || button != b) return;
			var o = captured;
			captured = null;
			if (!active(o,state)) return;
			var p = o.pointer;
			fire(state,p.release,x,y);
			if (!p.contains(o,x,y)) return;
			if (b == 1) fire(state,p.right,-1,0);
			if (b != 0) return;
			long now = System.nanoTime();
			if (lastClick == o && p.twice != null && now-lastTime <= 350_000_000L) {
				lastClick = null;
				fire(state,p.twice,1,0);
			} else {
				lastClick = o;
				lastTime = now;
				fire(state,p.click,1,0);
			}
		}

		void outside(MainState state, int x, int y) { focus(state,null,x,y); }
	}
}

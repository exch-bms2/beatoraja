package bms.player.beatoraja.skin;

import bms.player.beatoraja.DisposableObject;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.property.*;

import com.badlogic.gdx.graphics.Color;

import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.*;

/**
 * スキンオブジェクト
 * 
 * @author exch
 */
public abstract class SkinObject extends DisposableObject {

	/**
	 * オフセットの参照ID
	 */
	private int[] offset = new int[0];

	private boolean relative;
	private int offsetcenter;

	/**
	 * 参照するタイマー定義
	 */
	private TimerProperty dsttimer;
	/**
	 * ループ開始タイマー
	 */
	private int dstloop = 0;
	/**
	 * ブレンド(2:加算, 9:反転)
	 */
	private int dstblend = 0;
    /**
     * 0 : Nearest neighbor
     * 1 : Linear filtering
     */
	private int dstfilter;
	
	private int imageType;
	
	/**
	 * 画像回転の中心
	 */
	private int dstcenter;

	private int acc;
	private java.util.function.DoubleUnaryOperator[] easing;

	public final void setEasing(String[] names) {
		easing = new java.util.function.DoubleUnaryOperator[names.length];
		for (int i = 0; i < names.length; i++)
			if (names[i] != null) easing[i] = SkinEasing.parse(names[i]);
	}
	private SkinGroup parent;
	private SkinEffect effect;
	private SkinAnchor anchor;

	public final void setEffect(SkinEffect effect) { this.effect = effect; }
	public final void setAnchor(SkinAnchor anchor) { this.anchor = anchor; }
	final SkinAnchor layout() { return parent == null ? anchor : parent.layout(); }
	final float layoutX() { return layout() == null ? 1 : layout().scaleX(); }
	final float layoutY() { return layout() == null ? 1 : layout().scaleY(); }
	/** Width over height that a glyph needs to keep its shape on screen. */
	final float glyphAspect() { return layoutX() / layoutY(); }
	final float layoutAspect() { return layout() == null ? 1 : layout().aspect(); }
	final boolean insideMask(float x, float y) { return effect == null || effect.contains(effectBounds(), x, y); }
	final SkinEffect getEffect() { return effect; }
	/** Whether the effect needs everything this object draws as a single image. */
	boolean needsLayer() { return false; }
	/** The rectangle an effect covers and its mask is fitted to. */
	Rectangle effectBounds() { return region; }
	/** The rectangle that may hold pixels when there is no mask. */
	Rectangle effectArea(float skinWidth, float skinHeight) { return effectBounds(); }
	PointerBinding pointer;

	public final void setGroup(SkinGroup group) { parent = group; }
	final SkinGroup getGroup() { return parent; }
	/** The group whose coordinates the prepared regions are in. */
	SkinGroup space() { return parent; }
	/** Called once the region and clip are known, before the group's transform and clip are inherited. */
	void prepareSpace() {}

	/** Moves this object up while its list scrolls. */
	public interface Scroll { float offset(MainState state); }
	private Scroll scroll;
	private float scrollBottom, scrollTop;
	private boolean scrollClipped;

	public final void setScroll(Scroll scroll) { this.scroll = scroll; }
	/** Hide what crosses these edges while scrolling. They are in the parent's coordinates. */
	public final void setScrollEdges(float bottom, float top) {
		scrollBottom = bottom;
		scrollTop = top;
	}

	private float opacity = 1;

	/** Place in the parent's layout, added to the own position. */
	private float slotX, slotY;
	private float fillWidth = -1, fillHeight;
	/** The parent's layout pass that measured this object. */
	private int measuredPass;

	/**
	 * Decide whether this object is shown and how large it is, ahead of being prepared in the same frame.
	 * box receives the content relative to the object's position.
	 */
	final boolean measure(long time, MainState state, int pass, boolean autoWidth, Rectangle box) {
		measuredPass = pass;
		slotX = slotY = 0;
		opacity = 1;
		fillWidth = -1;
		if (draw = begin(time, state) && draw && measureContent(time, state, autoWidth, box)) return true;
		return false;
	}

	/** Size of the content at the prepared region, or false when there is nothing to show. */
	boolean measureContent(long time, MainState state, boolean autoWidth, Rectangle box) {
		box.set(0, 0, region.width, region.height);
		return true;
	}

	final void place(float x, float y) {
		slotX = x;
		slotY = y;
	}

	/** Opacity while appearing in a layout. */
	final void fade(float value) { opacity = value; }

	/** Cover the parent instead of taking part in the flow. */
	final void fill(float width, float height) {
		fillWidth = width;
		fillHeight = height;
	}

	/** Place the current region by the anchor again, after its size changed. */
	final boolean reanchor() {
		if (anchor == null) return false;
		anchor.apply(this);
		return true;
	}

	/** Called once the region is known in the parent's coordinates. */
	void arrange(long time, MainState state) {}

	/** Map a point of the skin to the coordinates of the region, or null where an enclosing group clips it. */
	final Vector2 localPoint(float x, float y) {
		Vector2 point = new Vector2(x, y);
		if (scrollClipped && !clipRegion.contains(point)) return null;
		if (parent == null) return point;
		if (parent.hasClip() && !parent.getClip().contains(point)) return null;
		if (!parent.showsPoint(point)) return null;
		parent.toLocal(point);
		return point;
	}

	/** Combine this object's clip with those of the enclosing groups, in the skin's coordinates. */
	private void inheritClip() {
		SkinGroup space = space();
		if (space == null || !draw) return;
		if (clip) space.toSkin(clipRegion);
		if (parent != null && parent.hasClip()) {
			addClip(parent.getClip());
		}
		if (clip && (clipRegion.width <= 0 || clipRegion.height <= 0)) draw = false;
	}

	private void addClip(Rectangle outer) {
		if (!clip) clipRegion.set(outer);
		else {
			float left = Math.max(clipRegion.x, outer.x), bottom = Math.max(clipRegion.y, outer.y);
			clipRegion.set(left, bottom,
					Math.min(clipRegion.x + clipRegion.width, outer.x + outer.width) - left,
					Math.min(clipRegion.y + clipRegion.height, outer.y + outer.height) - bottom);
		}
		clip = true;
	}

	final void setClip(Rectangle bounds) {
		clipRegion.set(bounds);
		clip = true;
	}

	/** Interpolate one value per destination at the prepared time. */
	final float frameValue(float[] values) {
		getRate();
		return rate == 0 || acc == 3 ? values[index] : values[index] + (values[index + 1] - values[index]) * rate;
	}

	/** Rotation without rounding to whole degrees, which would be visible on a large group. */
	final float frameAngle() {
		getRate();
		float value = dst[index].angle;
		if (rate != 0 && acc != 3) value += (dst[index + 1].angle - value) * rate;
		for (SkinOffset off : this.off) if (off != null) value += off.r;
		return value;
	}

	final float pivotX() { return centerx; }
	final float pivotY() { return centery; }
	public final void setPointer(PointerBinding binding) { pointer = binding; }
	/**
	 * オブジェクトクリック時に実行するイベント
	 */
	private Event clickevent = null;
	/**
	 * オブジェクトクリック判定・イベント引数の種類
	 * 0: 通常(plus only)
	 * 1: 通常(minus only)
	 * 2: 左右分割(左=minus,右=plus)
	 * 3: 上下分割(下=minus,上=plus)
	 */
	private int clickeventType = 0;
	/**
	 * 描画条件となるオプション定義
	 */
	private int[] dstop = new int[0];
	private BooleanProperty[] dstdraw = new BooleanProperty[0];

	/**
	 * An object whose timer is definitely off is hidden whatever its draw conditions return,
	 * so side-effect free conditions are not evaluated then. This saves Lua calls for closed
	 * skin menus. Opt-in only: the bytecode heuristic cannot detect indirect side effects.
	 * Enable with {@code -Dbeatoraja.skin.skipDrawWhenTimerOff=true} after checking the skin.
	 */
	static final boolean SKIP_DRAW_WHEN_TIMER_OFF =
			Boolean.getBoolean("beatoraja.skin.skipDrawWhenTimerOff");
	private BooleanProperty[] skippableChecked;
	private boolean drawSkippable;
	/**
	 * 描画条件のマウス範囲
	 */
	private Rectangle mouseRect = null;
	/**
	 * クリック・マウスオーバーが有効なパネル(LR2の panel 欄)。{@link #PANEL_ANY} なら常に有効、
	 * 0 はパネルが開いていないときだけ、1以上はそのパネルが開いているときだけ有効
	 */
	private int panel = PANEL_ANY;
	public static final int PANEL_ANY = -1;
	/**
	 * 画像の伸縮方法の指定
	 */
	private StretchType stretch = StretchType.STRETCH;

	private static final float[] CENTERX = { 0.5f, 0, 0.5f, 1, 0, 0.5f, 1, 0, 0.5f, 1, };
	private static final float[] CENTERY = { 0.5f, 0, 0, 0, 0.5f, 0.5f, 0.5f, 1, 1, 1 };

	/**
	 * 回転中心のX座標(左端:0.0 - 右端:1.0)
	 */
	private float centerx;
	/**
	 * 回転中心のY座標(下端:0.0 - 上端:1.0)
	 */
	private float centery;
	/**
	 * 描画先
	 */
	private SkinObjectDestination[] dst = new SkinObjectDestination[0];
	
	// 以下、高速化用
	private long starttime;
	private long endtime;

	public boolean draw;
	public Rectangle region = new Rectangle();
	private boolean clip;
	private Rectangle clipRegion = new Rectangle();
	public Color color = new Color();
	public int angle;
	private SkinOffset[] off = new SkinOffset[0];

	private Rectangle fixr = null;
	private Rectangle fixclip = null;
	private Color fixc = null;
	private int fixa = Integer.MIN_VALUE;

	private long nowtime = 0;
	private float rate = 0;
	private int index = 0;

	private Rectangle tmpRect = new Rectangle();
	/** Lists are only clipped at their upper and lower edge. */
	private static final float SCROLL_WIDTH = 100000;
	private TextureRegion tmpImage = new TextureRegion();
	
	public SkinObjectDestination[] getAllDestination() {
		return dst;
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
	                           int blend, int filter, int angle, int center, int loop, int timer, int op1, int op2, int op3, int offset) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop,
				timer > 0 ? TimerPropertyFactory.getTimerProperty(timer) : null, new int[]{op1,op2,op3});
		setOffsetID(offset);
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
	                           int blend, int filter, int angle, int center, int loop, int timer, int op1, int op2, int op3, int[] offset) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop,
				timer > 0 ? TimerPropertyFactory.getTimerProperty(timer) : null, new int[]{op1,op2,op3});
		setOffsetID(offset);
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
	                           int blend, int filter, int angle, int center, int loop, int timer, int[] op) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop,
				timer > 0 ? TimerPropertyFactory.getTimerProperty(timer) : null);
		if (dstop.length == 0 && dstdraw.length == 0) {
			setDrawCondition(op);
		}
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
	                           int blend, int filter, int angle, int center, int loop, int timer, BooleanProperty draw) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop,
				timer > 0 ? TimerPropertyFactory.getTimerProperty(timer) : null);
		dstdraw = new BooleanProperty[] {draw};
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer, int op1, int op2, int op3, int offset) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop, timer, new int[]{op1,op2,op3});
		setOffsetID(offset);
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
							   int blend, int filter, int angle, int center, int loop, TimerProperty timer, int op1, int op2, int op3, int[] offset) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop, timer, new int[]{op1,op2,op3});
		setOffsetID(offset);
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer, int[] op) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop, timer);
		if (dstop.length == 0 && dstdraw.length == 0) {
			setDrawCondition(op);
		}
	}

	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer, int[] op,
			BooleanProperty[] draw) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop, timer);
		if (dstop.length == 0 && dstdraw.length == 0) {
			setDrawCondition(op);
			addDrawCondition(draw);
		}
	}
	
	public void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer, BooleanProperty draw) {
		setDestination(time, x, y, w, h, acc, a, r, g, b, blend, filter, angle, center, loop, timer);
		dstdraw = new BooleanProperty[] {draw};
	}
	
	private void setDestination(long time, float x, float y, float w, float h, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer) {
		setDestination(time, x, y, w, h, null, acc, a, r, g, b, blend, filter, angle, center, loop, timer);
	}

	private void setDestination(long time, float x, float y, float w, float h, Rectangle clip, int acc, int a, int r, int g, int b,
			int blend, int filter, int angle, int center, int loop, TimerProperty timer) {
		SkinObjectDestination obj = new SkinObjectDestination(time, new Rectangle(x, y, w, h), clip, new Color(r / 255.0f,
				g / 255.0f, b / 255.0f, a / 255.0f), angle, acc);
		if (dst.length == 0) {
			fixr = obj.region;
			fixclip = obj.clip;
			fixc = obj.color;
			fixa = obj.angle;
		} else {
			if (!obj.region.equals(fixr)) {
				fixr = null;
			}
			if (fixclip != obj.clip && (fixclip == null || obj.clip == null || !obj.clip.equals(fixclip))) {
				fixclip = null;
			}
			if (!obj.color.equals(fixc)) {
				fixc = null;
			}
			if (!(fixa == obj.angle)) {
				fixa = Integer.MIN_VALUE;
			}
		}
		if (this.acc == 0) {
			this.acc = acc;
		}
		if (dstblend == 0) {
			dstblend = blend;
		}
		
		if (dstfilter == 0) {
			dstfilter = filter;
		}
		
		if (dstcenter == 0 && center >= 0 && center < 10) {
			dstcenter = center;
			centerx = CENTERX[center];
			centery = CENTERY[center];
		}
		if (dsttimer == null) {
			dsttimer = timer;
		}
		if (dstloop == 0) {
			dstloop = loop;
		}
		for (int i = 0; i < dst.length; i++) {
			if (dst[i].time > time) {
				Array<SkinObjectDestination> l = new Array<SkinObjectDestination>(dst);
				l.insert(i, obj);
				dst = l.toArray(SkinObjectDestination.class);
				starttime = dst[0].time;
				endtime = dst[dst.length - 1].time;
				return;
			}
		}
		Array<SkinObjectDestination> l = new Array<SkinObjectDestination>(dst);
		l.add(obj);
		dst = l.toArray(SkinObjectDestination.class);
		starttime = dst[0].time;
		endtime = dst[dst.length - 1].time;		
	}

	public void setDestinationClip(long time, Rectangle clip) {
		for (SkinObjectDestination destination : dst) {
			if (destination.time == time) {
				destination.clip = clip;
				fixclip = dst.length == 1 ? clip : null;
				return;
			}
		}
	}

	public BooleanProperty[] getDrawCondition() {
		return dstdraw;
	}

	public int[] getOption() {
		return dstop;
	}

	public void setSkinScale(float scaleX, float scaleY) {
	}

	public void setOption(int[] dstop) {
		this.dstop = dstop;
	}

	public void setDrawCondition(int[] dstop) {
		IntSet l = new IntSet(dstop.length);
		IntArray op = new IntArray(dstop.length);
		Array<BooleanProperty> draw = new Array(dstop.length);
		for(int i : dstop) {
			if(i != 0 && !l.contains(i)) {
				BooleanProperty dc = BooleanPropertyFactory.getBooleanProperty(i);
				if(dc != null) {
					draw.add(dc);
				} else {
					op.add(i);
				}
				l.add(i);
			}
		}
		this.dstop = op.toArray();
		this.dstdraw = draw.toArray(BooleanProperty.class);
	}
	
	public void setDrawCondition(BooleanProperty[] dstdraw) {
		this.dstdraw = dstdraw;
	}

	private void addDrawCondition(BooleanProperty[] draw) {
		if (draw == null || draw.length == 0) {
			return;
		}
		Array<BooleanProperty> conditions = new Array<>(dstdraw);
		for (BooleanProperty condition : draw) {
			if (condition != null) {
				conditions.add(condition);
			}
		}
		dstdraw = conditions.toArray(BooleanProperty.class);
	}

	public final void setStretch(int stretch) {
		if (stretch < 0)
			return;
		for (StretchType type : StretchType.values()) {
			if (type.id == stretch) {
				this.stretch = type;
				return;
			}
		}
	}

	public final void setStretch(StretchType stretch) {
		this.stretch = stretch;
	}

	public final StretchType getStretch() {
		return stretch;
	}

	public final int getBlend() {
		return this.dstblend;
	}

	/**
	 * 指定して時間に応じた描画領域を返す
	 * 
	 * @param time
	 *            時間(ms)
	 * @return 描画領域
	 */
	public void prepareRegion(long time, MainState state) {
		clip = false;
		final TimerProperty timer = dsttimer;

		if (timer != null) {
			final long timerValue = timer.getOrOff(state);
			if (timerValue == Long.MIN_VALUE) {
				draw = false;
				return;
			}
			time -= timerValue;
		}

		final long lasttime = endtime;
		if( dstloop == -1) {
			if(time > endtime) {
				time = -1;
			}
		} else if (lasttime > 0 && time > dstloop) {
			if (lasttime == dstloop) {
				time = dstloop;
			} else {
				time = (time - dstloop) % (lasttime - dstloop) + dstloop;
			}
		}
		if (starttime > time) {
			draw = false;
			return;
		}
		nowtime = time;
		rate = -1;
		index = -1;
		for(int i = 0;i < off.length;i++) {
			off[i] = state != null ? state.getOffsetValue(offset[i]) : null;
		}

		if (fixr == null) {
			getRate();
			if(rate == 0) {
				region.set(dst[index].region);
			} else {
				if(acc == 3) {
					final Rectangle r1 = dst[index].region;
					region.x = r1.x;
					region.y = r1.y;
					region.width = r1.width;
					region.height = r1.height;
				} else {
					final Rectangle r1 = dst[index].region;
					final Rectangle r2 = dst[index + 1].region;
					region.x = r1.x + (r2.x - r1.x) * rate;
					region.y = r1.y + (r2.y - r1.y) * rate;
					region.width = r1.width + (r2.width - r1.width) * rate;
					region.height = r1.height + (r2.height - r1.height) * rate;
				}
			}

			applyOffsets(region);
			return;
		} else {
			if (offset.length == 0) {
				region.set(fixr);
				return;
			}
			region.set(fixr);
			applyOffsets(region);
			return;
		}
	}

	private void applyOffsets(Rectangle target) {
		for (SkinOffset off : this.off) {
			if (off == null) continue;
			if (!relative) {
				target.x += off.x - off.w * CENTERX[offsetcenter];
				target.y += off.y - off.h * CENTERY[offsetcenter];
			} else if (offsetcenter != 0) {
				// Relative children inherit translation, but can explicitly anchor their own size changes.
				target.x -= off.w * CENTERX[offsetcenter];
				target.y -= off.h * CENTERY[offsetcenter];
			}
			target.width += off.w;
			target.height += off.h;
		}
	}

	private void prepareClip(float offsetX, float offsetY) {
		if (fixclip != null) {
			clipRegion.set(fixclip);
		} else {
			getRate();
			Rectangle clip1 = dst[index].clip;
			if (clip1 == null) {
				clip = false;
				return;
			}
			if(rate == 0 || acc == 3) {
				clipRegion.set(clip1);
			} else {
				Rectangle clip2 = dst[index + 1].clip;
				if (clip2 == null) {
					clipRegion.set(clip1);
				} else {
					clipRegion.x = clip1.x + (clip2.x - clip1.x) * rate;
					clipRegion.y = clip1.y + (clip2.y - clip1.y) * rate;
					clipRegion.width = clip1.width + (clip2.width - clip1.width) * rate;
					clipRegion.height = clip1.height + (clip2.height - clip1.height) * rate;
				}
			}
		}

		applyOffsets(clipRegion);
		if (anchor != null) anchor.clip(clipRegion);
		else if (parent != null && layout() != null) layout().scale(clipRegion);
		clipRegion.x += offsetX;
		clipRegion.y += offsetY;
		clip = clipRegion.width > 0 && clipRegion.height > 0;
	}
	
	public Rectangle getDestination(long time, MainState state) {
		return draw ? region : null;
	}


	private void prepareColor() {
		if (fixc != null) {
			color.set(fixc);
			for(SkinOffset off :this.off) {
				if(off != null) {
					float a = color.a + (off.a / 255.0f);
					a = a > 1 ? 1 : (a < 0 ? 0 : a);
					color.a = a;
				}
			}
			return;
		}
		getRate();
		if(rate == 0) {
			color.set(dst[index].color);			
		} else {
			if(acc == 3) {
				final Color r1 = dst[index].color;
				color.r = r1.r;
				color.g = r1.g;
				color.b = r1.b;
				color.a = r1.a;
				return;
			} else {
				final Color r1 = dst[index].color;
				final Color r2 = dst[index + 1].color;
				color.r = r1.r + (r2.r - r1.r) * rate;
				color.g = r1.g + (r2.g - r1.g) * rate;
				color.b = r1.b + (r2.b - r1.b) * rate;
				color.a = r1.a + (r2.a - r1.a) * rate;
				return;
			}
		}
		for(SkinOffset off :this.off) {
			if(off != null) {
				float a = color.a + (off.a / 255.0f);
				a = a > 1 ? 1 : (a < 0 ? 0 : a);
				color.a = a;
			}
		}
	}
	
	public Color getColor() {
		return color;
	}
	
	private void prepareAngle() {
		if (fixa != Integer.MIN_VALUE) {
			angle = fixa;
			for(SkinOffset off :this.off) {
				if(off != null) {
					angle += off.r;
				}
			}
			return;
		}
		getRate();
		angle = (rate == 0 || acc == 3 ? dst[index].angle :  (int) (dst[index].angle + (dst[index + 1].angle - dst[index].angle) * rate));
		for(SkinOffset off :this.off) {
			if(off != null) {
				angle += off.r;
			}
		}
	}
	
	private void getRate() {
		if(rate != -1) {
			return;
		}
		long time2 = dst[dst.length - 1].time;
		if(nowtime == time2) {
			this.rate = 0;
			this.index = dst.length - 1;
			return;
		}
		for (int i = dst.length - 2; i >= 0; i--) {
			final long time1 = dst[i].time;
			if (time1 <= nowtime && time2 > nowtime) {
				float rate = (float) (nowtime - time1) / (time2 - time1);
				if (easing != null && i+1 < easing.length && easing[i+1] != null) {
					rate = (float)easing[i+1].applyAsDouble(rate);
				} else switch(acc) {
				case 1:
					rate = rate * rate;
					break;
				case 2:
					rate = 1 - (rate - 1) * (rate - 1);
					break;
				}
				this.rate = rate;
				this.index = i;
				return;
			}
			time2 = time1;
		}
		this.rate = 0;
		this.index = 0;
	}
	
	private boolean isDrawSkippable() {
		BooleanProperty[] conditions = dstdraw;
		if (skippableChecked != conditions) {
			boolean skippable = true;
			for (BooleanProperty c : conditions) skippable &= c.hasNoSideEffects();
			drawSkippable = skippable;
			skippableChecked = conditions;
		}
		return drawSkippable;
	}

	public boolean validate() {
		return getAllDestination().length > 0;
	}

	/**
	 * リソースをあらかじめロードしておく
	 */
	public void load() {
	}
	
	public void prepare(long time, MainState state) {
		prepare(time, state, 0, 0);
	}

	public void prepare(long time, MainState state, float offsetX, float offsetY) {
		if (parent != null) {
			if (!parent.draw) {
				draw = false;
				return;
			}
			offsetX += parent.region.x;
			offsetY += parent.region.y;
		}
		if (parent != null && parent.layoutPass() != 0 && measuredPass == parent.layoutPass()) {
			if (!draw) return;
			if (fillWidth >= 0) region.set(0, 0, fillWidth, fillHeight);
			offsetX += slotX;
			offsetY += slotY;
		} else if (!begin(time, state)) return;
		float shift = scroll == null || !draw ? 0 : scroll.offset(state) * layoutY(), origin = offsetY;
		offsetY += shift;
		region.x += offsetX;
		region.y += offsetY;
		if (draw) prepareClip(offsetX, offsetY);
		scrollClipped = draw && shift != 0 && scrollTop > scrollBottom;
		if (scrollClipped) addClip(tmpRect.set(offsetX - SCROLL_WIDTH, origin + scrollBottom * layoutY(),
				SCROLL_WIDTH * 2, (scrollTop - scrollBottom) * layoutY()));
		if (draw) prepareSpace();
		inheritClip();
		if (!draw) return;
		if (mouseRect != null && !isMouseOver(state)) {
			draw = false;
			return;
		}

		prepareColor();
		if (easing != null) color.clamp();
		if (parent != null) color.a *= parent.childAlpha();
		color.a *= opacity;
		prepareAngle();
	}

	/** Evaluate the conditions and the destination, without the parent's position. False when a condition hides it. */
	private boolean begin(long time, MainState state) {
		if (SKIP_DRAW_WHEN_TIMER_OFF && dstdraw.length > 0 && dsttimer != null && isDrawSkippable()
				&& dsttimer.isDefinitelyOff(state)) {
			// Same outcome as evaluating the conditions: prepareRegion would hide it for the off timer.
			this.draw = false;
			return false;
		}
		for (BooleanProperty draw : dstdraw) {
			if(!draw.get(state)) {
				this.draw = false;
				return false;
			}
		}
		draw = true;
		prepareRegion(time, state);
		if (anchor != null) anchor.apply(this);
		else if (parent != null && layout() != null) layout().scale(region);
		if (draw) arrange(time, state);
		return true;
	}

	private boolean isMouseOver(MainState state) {
		if (!isPanelActive(state)) return false;
		var input = state.getInputProcessor();
		Vector2 mouse = localPoint(input.getMouseX(), input.getMouseY());
		return mouse != null && mouseRect.contains((mouse.x - region.x) / layoutX(), (mouse.y - region.y) / layoutY());
	}

	/** ノーツ用の中心位置の設定に従うか */
	public boolean usesNotesOffsetCenter() {
		return false;
	}

	public abstract void draw(SkinObjectRenderer sprite);

	public boolean hasClip() {
		return clip;
	}

	public Rectangle getClip() {
		return clipRegion;
	}

	protected void draw(SkinObjectRenderer sprite, TextureRegion image) {
		draw(sprite, image, region.x, region.y, region.width, region.height, color, angle);
	}

	protected void draw(SkinObjectRenderer sprite, TextureRegion image, float x, float y, float width, float height) {
		draw(sprite, image, x, y, width, height, color, angle);
	}

	protected void draw(SkinObjectRenderer sprite, TextureRegion image, float x, float y, float width, float height,
			Color color, int angle) {
		if (color == null || color.a == 0f || image == null) {
			return;
		}
		tmpRect.set(x, y, width, height);
		if(stretch != null) {
			stretch.stretchRect(tmpRect, tmpImage, image);
		}
		if (effect != null && !needsLayer()) {
			effect.draw(sprite.getSpriteBatch(), tmpImage, tmpRect, color, centerx, centery, angle);
			return;
		}
		sprite.setColor(color);
		sprite.setBlend(dstblend);
		sprite.setType(dstfilter != 0 && imageType == SkinObjectRenderer.TYPE_NORMAL ? 
				(tmpRect.width == tmpImage.getRegionWidth() && tmpRect.height == tmpImage.getRegionHeight()
				&& (parent == null || parent.world() == null) ?
				SkinObjectRenderer.TYPE_NORMAL : SkinObjectRenderer.TYPE_BILINEAR) : imageType);
		
		if (angle != 0) {
			sprite.draw(tmpImage, tmpRect.x, tmpRect.y, tmpRect.width, tmpRect.height, centerx , centery, angle);
		} else {
			sprite.draw(tmpImage, tmpRect.x, tmpRect.y, tmpRect.width, tmpRect.height);
		}
	}

	/** x and y are in the coordinates of the region; see {@link #localPoint}. */
	protected boolean mousePressed(MainState state, int button, float x, float y) {
		if (clickevent == null) return false;
		if (pointer != null ? !pointer.containsLocal(this, x, y) : !region.contains(x, y) || !insideMask(x,y)) return false;
		int inc = switch (button) {
			case 0, 2, 3 -> 1;
			case 1, 4 -> -1;
			default -> 0;
		};
		switch (clickeventType) {
			case 0 -> clickevent.exec(state, inc);
			case 1 -> clickevent.exec(state, -inc);
			case 2 -> clickevent.exec(state, x >= region.x + region.width/2 ? 1 : -1);
			case 3 -> clickevent.exec(state, y >= region.y + region.height/2 ? 1 : -1);
			default -> { return false; }
		}
		return true;
	}

	public int getClickeventId() {
		return clickevent.getEventId();
	}

	public Event getClickevent() {
		return clickevent;
	}

	public void setClickevent(int clickevent) {
		this.clickevent = EventFactory.getEvent(clickevent);
	}

	public void setClickevent(Event clickevent) {
		this.clickevent = clickevent;
	}

	public int getClickeventType() {
		return clickeventType;
	}

	public void setClickeventType(int clickeventType) {
		this.clickeventType = clickeventType;
	}

	public boolean isRelative() {
		return relative;
	}

	public void setRelative(boolean relative) {
		this.relative = relative;
	}

	/** Offset-size anchor in keypad order; zero preserves the object's legacy behavior. */
	public final int getOffsetCenter() {
		return offsetcenter;
	}

	public final void setOffsetCenter(int center) {
		offsetcenter = center >= 1 && center <= 9 ? center : 0;
	}

	public static float getOffsetCenterX(int center) {
		return CENTERX[center >= 1 && center <= 9 ? center : 0];
	}

	public static float getOffsetCenterY(int center) {
		return CENTERY[center >= 1 && center <= 9 ? center : 0];
	}

	/**
	 * スキンオブジェクトの描画先を表現するクラス
	 * 
	 * @author exch
	 */
	public static class SkinObjectDestination {

		public final long time;
		/**
		 * 描画領域
		 */
		public final Rectangle region;
		public Rectangle clip;
		public final int acc;
		public final Color color;
		public final int angle;

		public SkinObjectDestination(long time, Rectangle region, Color color, int angle, int acc) {
			this(time, region, null, color, angle, acc);
		}

		public SkinObjectDestination(long time, Rectangle region, Rectangle clip, Color color, int angle, int acc) {
			this.time = time;
			this.region = region;
			this.clip = clip;
			this.color = color;
			this.angle = angle;
			this.acc = acc;
		}
	}
	
	/**
	 * オフセット
	 * 
	 * @author exch
	 */
	public static class SkinOffset {
		public float x;
		public float y;
		public float w;
		public float h;
		public float r;
		public float a;
	}

	/**
	 * IntegerPropertyからmin - max間の比率を表現するためのProperty
	 *
	 * @author exch
	 */
	public static class RateProperty implements FloatProperty {
		
		private final IntegerProperty ref;
		private final int min;
		private final int max;
		
		public RateProperty(int type, int min, int max) {
			this.ref = IntegerPropertyFactory.getIntegerProperty(type);
			this.min = min;
			this.max = max;
		}
		
		public float get(MainState state) {
			final int value = ref != null ? ref.get(state) : 0;
			if(min < max) {
				if(value > max) {
					return 1;
				} else if(value < min) {
					return 0;
				} else {
					return Math.abs( ((float) value - min) / (max - min) );
				}
			} else {
				if(value < max) {
					return 1;
				} else if(value > min) {
					return 0;
				} else {
					return Math.abs( ((float) value - min) / (max - min) );
				}
			}
		}
	}

	public abstract void dispose();

	public int[] getOffsetID() {
		return offset;
	}

	public void setOffsetID(int offset) {
		setOffsetID(new int[]{offset});
	}

	public void setOffsetID(int[] offset) {
		if(this.offset.length > 0) {
			return;
		}
		IntSet a = new IntSet(offset.length);
		for(int o : offset) {
			if(o > 0 && o < SkinProperty.OFFSET_MAX + 1) {
				a.add(o);
			}
		}
		if(a.size > 0) {
			this.offset = a.iterator().toArray().toArray();
			this.off = new SkinOffset[this.offset.length];
		}
	}
	
	public SkinOffset[] getOffsets() {
		return off;
	}

	public TimerProperty getDestinationTimer() {
		return dsttimer;
	}

	public int getPanel() {
		return panel;
	}

	public void setPanel(int panel) {
		this.panel = panel < 0 ? PANEL_ANY : panel;
	}

	/** 現在のパネルでクリック・マウスオーバーが有効か */
	public boolean isPanelActive(MainState state) {
		return panel == PANEL_ANY || panel == state.getPanelState();
	}
	
	public final int getImageType() {
		return imageType;
	}

	public final void setImageType(int imageType) {
		this.imageType = imageType;
	}
	
	public final int getFilter() {
		return dstfilter;
	}

	public final void setFilter(int filter) {
		dstfilter = filter;
	}

	public void setMouseRect(float x2, float y2, float w2, float h2) {
		this.mouseRect = new Rectangle(x2, y2, w2, h2);
	}
}

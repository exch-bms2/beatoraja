package bms.player.beatoraja.skin;

import bms.player.beatoraja.PlayerResource;
import bms.player.beatoraja.SkinConfig;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.util.ShaderManager;
import bms.player.beatoraja.SkinConfig.Offset;
import bms.player.beatoraja.skin.property.BooleanProperty;

import bms.player.beatoraja.skin.property.TimerProperty;
import bms.player.beatoraja.skin.property.TimerPropertyFactory;
import bms.player.beatoraja.skin.text.SkinText;
import bms.player.beatoraja.skin.text.SkinTextInput;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Camera;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Affine2;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.utils.ScissorStack;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.IntArray;
import com.badlogic.gdx.utils.IntIntMap;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.Disposable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;


/**
 * スキン
 * 
 * @author exch
 */
public class Skin {
	/** オブジェクトの種類ごとの処理時間を計測する(開発用) */
	public static final boolean PROFILE = false;
	
	public final SkinHeader header;
	/**
	 * 幅
	 */
	private final float width;
	/**
	 * 高さ
	 */
	private final float height;
	/**
	 * 元データからの幅比率
	 */
	private final float dw;
	/**
	 * 元データからの高さ比率
	 */
	private final float dh;

	/**
	 * 登録されているスキンオブジェクト
	 */
	private Array<SkinObject> objects = new Array<SkinObject>();
	private final PointerBinding.Input pointer = new PointerBinding.Input(this);
	private boolean hasPointer;
	private SkinObject[] objectarray = new SkinObject[0];
	private final Array<Disposable> resources = new Array<>();
	private SkinTextInput textInput;
	/**
	 * 除外されているスキンオブジェクト
	 */
	private Array<SkinObject> removes = new Array<SkinObject>();
	/**
	 * 入力受付開始時間(ms)
	 */
	private int input;
	/**
	 * シーンの時間(ms)
	 */
	private int scene = 3600000 * 24;
	/**
	 * シーン以降準備開始からシーン移行までの時間(ms)
	 */
	private int fadeout;

	private IntIntMap option = new IntIntMap();
	
	private IntMap<Offset> offset = new IntMap<Offset>();

	private final IntMap<CustomEvent> customEvents = new IntMap<CustomEvent>();
	private final IntMap<CustomTimer> customTimers = new IntMap<CustomTimer>();
	/** ID-ordered snapshots for per-frame updates; rebuilt only after the maps change (#540). */
	private CustomTimer[] orderedCustomTimers = new CustomTimer[0];
	private CustomEvent[] orderedCustomEvents = new CustomEvent[0];
	private boolean customObjectsChanged;

	/**
	 * デバッグ用
	 */
	public final Map<Class, long[]> tempmap;
	public final Map<Class, long[]> pcntmap;
	private final Map<Class, Queue<Long>> avemPrepare;
	private final Map<Class, Queue<Long>> avemDraw;
	public long pcntPrepare;
	public long pcntDraw;

	/** 設定を読み終えた後に、画面固有の設定を反映する */
	protected void applyConfig(SkinConfig config, PlayerResource resource) {
	}

	/** 保留中の設定を試せるスキンか */
	protected boolean acceptsPendingSettings() {
		return false;
	}

	public Skin(SkinHeader header) {
		this.header = header;
		Resolution org = header.getSourceResolution();
		Resolution dst = header.getDestinationResolution();
		width = dst.width;
		height = dst.height;
		dw = ((float)dst.width) / org.width;
		dh = ((float)dst.height) / org.height;

		if(PROFILE) {
			tempmap = new HashMap<>(32);
			pcntmap = new HashMap<>(32);
			avemPrepare = new HashMap<>(32);
			avemDraw = new HashMap<>(32);
		} else {
			tempmap = null;
			pcntmap = null;
			avemPrepare = null;
			avemDraw = null;
		}
	}

	public void add(SkinObject object) {
		object.setSkinScale(dw, dh);
		objects.add(object);
	}

	public void setDestination(SkinObject object, long time, float x, float y, float w, float h, int acc, int a,
			int r, int g, int b, int blend, int filter, int angle, int center, int loop, int timer, int op1, int op2,
			int op3, int[] offset) {
		object.setSkinScale(dw, dh);
		object.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center,
				loop, timer > 0 ? TimerPropertyFactory.getTimerProperty(timer) : null, op1, op2, op3, offset);
	}

	public void setDestination(SkinObject object, long time, float x, float y, float w, float h, int acc, int a,
	                           int r, int g, int b, int blend, int filter, int angle, int center, int loop, TimerProperty timer, int[] op) {
		object.setSkinScale(dw, dh);
		object.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center,
				loop, timer, op);
	}

	public void setDestination(SkinObject object, long time, float x, float y, float w, float h, int acc, int a,
						   int r, int g, int b, int blend, int filter, int angle, int center, int loop, TimerProperty timer,
						   int[] op, BooleanProperty[] draw) {
		object.setSkinScale(dw, dh);
		object.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center,
				loop, timer, op, draw);
	}

	public void setDestination(SkinObject object, long time, float x, float y, float w, float h, int acc, int a,
	                           int r, int g, int b, int blend, int filter, int angle, int center, int loop, TimerProperty timer, BooleanProperty draw) {
		object.setSkinScale(dw, dh);
		object.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center,
				loop, timer, draw);
	}

	public void addNumber(SkinNumber number, long time, float x, float y, float w, float h, int acc, int a, int r,
			int g, int b, int blend, int filter, int angle, int center, int loop, TimerProperty timer, int op1, int op2, int op3, int offset) {
		number.setSkinScale(dw, dh);
		number.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center,
				loop, timer, op1, op2, op3, offset);
		objects.add(number);
	}

	public SkinImage addImage(TextureRegion tr, long time, float x, float y, float w, float h, int acc, int a,
			int r, int g, int b, int blend, int filter, int angle, int center, int loop, TimerProperty timer, int op1, int op2,
			int op3, int offset) {
		SkinImage si = new SkinImage(tr);
		si.setDestination(time, x * dw, y * dh, w * dw, h * dh, acc, a, r, g, b, blend, filter, angle, center, loop,
				timer, op1, op2, op3, offset);
		objects.add(si);
		return si;
	}

	public void setMouseRect(SkinObject object, float x, float y, float w, float h) {
		object.setMouseRect(x * dw, y * dh, w * dw, h * dh);
	}

	public void setDestinationClip(SkinObject object, long time, float x, float y, float w, float h) {
		object.setDestinationClip(time, new Rectangle(x * dw, y * dh, w * dw, h * dh));
	}

	public SkinObject[] getAllSkinObjects() {
		return objects.toArray(SkinObject.class);
	}

	public void removeSkinObject(SkinObject obj) {
		objects.removeValue(obj, true);
	}
	
	public void prepare(MainState state) {
		for(SkinObject obj : objects) {
			if(!obj.validate()) {
				removes.add(obj);
			} else {
				Array<BooleanProperty> bp = new Array<BooleanProperty>();
				for(BooleanProperty op : obj.getDrawCondition()) {
					if(op.isStatic(state)) {
						if(!op.get(state)) {
							removes.add(obj);							
						}
					} else {
						bp.add(op);
					}
				}
				obj.setDrawCondition(bp.toArray(BooleanProperty.class));

				IntArray l = new IntArray();
				for(int op : obj.getOption()) {
					if(op > 0) {
						final int value = option.get(op, -1);
						if(value != 1) {
							removes.add(obj);						
						}				
					} else {
						final int value = option.get(-op, -1);
						if(value != 0) {
							removes.add(obj);						
						}
					}				
				}
				obj.setOption(l.toArray());
			}
			
 		}
		Logger.getGlobal().info("描画されないことが確定しているSkinObject削除 : " + removes.size + " / " + objects.size);
		objects.removeAll(removes, true);
		if (removes.size > 0) {
			Set<SkinObject> removed = Collections.newSetFromMap(new IdentityHashMap<>());
			for (SkinObject obj : removes) removed.add(obj);
			for (SkinObject obj : objects) if (obj instanceof SkinGroup group && group.getLayout() != null)
				group.getLayout().removeAll(removed);
		}
		objectarray = objects.toArray(SkinObject.class);
		for (var obj : objectarray) hasPointer |= obj.pointer != null;
		option.clear();

		for(SkinObject obj : objects) {
			obj.load();
		}

		if(PROFILE) {
			for (SkinObject obj : objects) {
				if (!tempmap.containsKey(obj.getClass())) {
					tempmap.put(obj.getClass(), new long[] { 1, 0, 0, 0, 0, 0, 0});
				} else {
					tempmap.get(obj.getClass())[0]++;
				}
			}
			tempmap.forEach((k,v)-> {
				pcntmap.put(k, Arrays.copyOf(v, 7));
				Queue<Long> q1 = new ArrayDeque<>(1010);
				Queue<Long> q2 = new ArrayDeque<>(1010);
				for (int i = 0; i < 1000; i++) {
					q1.add(0L);
					q2.add(0L);
				}
				avemDraw.put(k, q1);
				avemPrepare.put(k, q2);
			});

		}
		
		prepareduration = state.getConfig().getPrepareFramePerSecond() > 0 ? 1000000 / state.getConfig().getPrepareFramePerSecond() : 1;
		nextpreparetime = -1;
	}
	
	private SkinObjectRenderer renderer;
	private final Matrix4 transform = new Matrix4();
	private final OrthographicCamera scissorCamera = new OrthographicCamera();
	
	private long nextpreparetime;
	private long prepareduration;

	public void drawAllObjects(SpriteBatch sprite, MainState state) {
		ensureRenderer(sprite, state);
		try {
			drawAllObjectsInBatch(state);
		} finally {
			closeLayers(null);
			renderer.setGroupTransform(null);
			renderer.restoreNormalBlend();
		}
	}

	private void drawAllObjectsInBatch(MainState state) {
		final long microtime = state.timer.getNowMicroTime();

		if (PROFILE) {
			if (nextpreparetime <= microtime) {
				tempmap.forEach((c,l) -> Arrays.fill(l, 1, 6, 0L));
				final long time = state.timer.getNowTime();
				var startPrepare = System.nanoTime();
				for (SkinObject obj : objectarray) {
					var objPrepare = System.nanoTime();
					prepareObject(obj, time, state);
					tempmap.get(obj.getClass())[1] += (System.nanoTime() - objPrepare);
				}
				pcntPrepare = (System.nanoTime() - startPrepare) / 1000;
				nextpreparetime += ((microtime - nextpreparetime) / prepareduration + 1) * prepareduration;
			}
		
			var startDraw = System.nanoTime();
			for (SkinObject obj : objectarray) {
				if (obj.draw) {
					var objDraw = System.nanoTime();
					drawOrSkip(obj);
					tempmap.get(obj.getClass())[4] += (System.nanoTime() - objDraw);
				}
			}
			tempmap.forEach((k, v) -> {
				avemPrepare.get(k).add(v[1]);
				pcntmap.get(k)[1] = v[1];
				pcntmap.get(k)[2] += v[1] - avemPrepare.get(k).poll();
				pcntmap.get(k)[3] = Math.max(pcntmap.get(k)[3], v[1]);
				avemDraw.get(k).add(v[4]);
				pcntmap.get(k)[4] = v[4];
				pcntmap.get(k)[5] += v[4] - avemDraw.get(k).poll();
				pcntmap.get(k)[6] = Math.max(pcntmap.get(k)[6], v[4]);
			});
			pcntDraw = (System.nanoTime() - startDraw) / 1000;

		} else {
			if (nextpreparetime <= microtime) {
				final long time = state.timer.getNowTime();
				for (SkinObject obj : objectarray) {
					prepareObject(obj, time, state);
				}

				nextpreparetime += ((microtime - nextpreparetime) / prepareduration + 1) * prepareduration;
			}

			for (SkinObject obj : objectarray) {
				if (obj.draw) {
					drawOrSkip(obj);
				}
			}
		}
	}

	/** 例外をログに出したオブジェクト。毎フレーム出さないため / Objects whose failure is already logged */
	private final Set<Object> failedObjects = Collections.newSetFromMap(new IdentityHashMap<>());

	/** スキンの 1 つの部品の例外でゲームを落とさない / One failing skin object must not end the game */
	private void prepareObject(SkinObject obj, long time, MainState state) {
		try {
			obj.prepare(time, state);
		} catch (RuntimeException | StackOverflowError e) {
			obj.draw = false;
			logObjectFailure(obj, e);
		}
	}

	private void drawOrSkip(SkinObject obj) {
		try {
			drawObject(obj);
		} catch (RuntimeException | StackOverflowError e) {
			obj.draw = false;
			logObjectFailure(obj, e);
		}
	}

	/** 例外になった部品はクリックを受け取ったものとして扱う / An object that fails has taken the click */
	private boolean pressObject(SkinObject obj, MainState state, int button, int x, int y) {
		try {
			if (obj.pointer != null && pointer.press(state,obj,button,x,y)) return true;
			var point = obj.localPoint(x, y);
			boolean hit = point != null && obj.mousePressed(state, button, point.x, point.y);
			if (hit && hasPointer) pointer.outside(state,x,y);
			return hit;
		} catch (RuntimeException | StackOverflowError e) {
			logObjectFailure(obj, e);
			return true;
		}
	}

	void logObjectFailure(Object obj, Throwable e) {
		if (failedObjects.add(obj)) {
			Logger.getGlobal().log(Level.WARNING, "スキンオブジェクトの例外 : " + obj.getClass().getSimpleName(), e);
		}
	}

	public void drawAllObjectsSafely(SpriteBatch sprite, MainState state) {
		ensureRenderer(sprite, state);
		try {
			drawAllObjectsSafelyInBatch(state);
		} finally {
			closeLayers(null);
			renderer.setGroupTransform(null);
			renderer.restoreNormalBlend();
		}
	}

	private void drawAllObjectsSafelyInBatch(MainState state) {
		final long microtime = state.timer.getNowMicroTime();
		if (nextpreparetime <= microtime) {
			final long time = state.timer.getNowTime();
			for (SkinObject obj : objectarray) {
				try {
					obj.prepare(time, state);
				} catch (Throwable e) {
					obj.draw = false;
				}
			}

			nextpreparetime += ((microtime - nextpreparetime) / prepareduration + 1) * prepareduration;
		}

		for (SkinObject obj : objectarray) {
			if (obj.draw) {
				try {
					drawObject(obj);
				} catch (Throwable e) {
					obj.draw = false;
				}
			}
		}
	}

	private void drawObject(SkinObject obj) {
		// A group draws nothing; its clip and transform are already part of its children's.
		if (obj instanceof SkinGroup) return;
		var group = obj.getGroup();
		var layer = group == null ? null : group.layer();
		closeLayers(layer);
		if (!openLayers(layer)) return;
		drawClipped(obj, group == null ? null : group.world(), () -> {
			if (obj.getEffect() == null || !obj.needsLayer()) {
				obj.draw(renderer);
				return;
			}
			Texture image;
			renderer.beginLayer();
			try {
				obj.draw(renderer);
			} finally {
				image = renderer.endLayer();
			}
			drawLayer(obj, image, Color.WHITE);
		});
	}

	/** Groups with an effect whose children are being drawn, outermost first. */
	private final Array<SkinGroup> layers = new Array<>();

	/** Finish the layers that the next object, inside the given layer, is not part of. */
	private void closeLayers(SkinGroup next) {
		while (layers.size > 0) {
			SkinGroup top = layers.peek();
			for (SkinGroup g = next; g != null; g = g.outerLayer()) if (g == top) return;
			layers.pop();
			Texture image = renderer.endLayer();
			try {
				drawClipped(top, top.world(), () -> drawLayer(top, image, top.color));
			} catch (RuntimeException | StackOverflowError e) {
				logObjectFailure(top, e);
			}
		}
	}

	/** Returns false when the finished layer would be invisible. */
	private boolean openLayers(SkinGroup layer) {
		if (layer == null || layers.contains(layer, true)) return true;
		if (!openLayers(layer.outerLayer()) || layer.color.a <= 0
				|| layer.region.width <= 0 || layer.region.height <= 0) return false;
		renderer.beginLayer();
		layers.add(layer);
		return true;
	}

	private void drawLayer(SkinObject obj, Texture image, Color tint) {
		var effect = obj.getEffect();
		effect.drawLayer(renderer.getSpriteBatch(), image,
				effect.hasMask() ? obj.effectBounds() : obj.effectArea(width, height), obj.effectBounds(), tint);
	}

	private void drawClipped(SkinObject obj, Affine2 groupTransform, Runnable draw) {
		if (!obj.hasClip()) {
			renderer.setGroupTransform(groupTransform);
			draw.run();
			return;
		}

		// Prepared clips are in the skin's coordinates.
		renderer.setGroupTransform(null);
		Rectangle clip = obj.getClip();
		if (renderer.pushClip(clip.x, clip.y, clip.width, clip.height)) {
			try {
				renderer.setGroupTransform(groupTransform);
				draw.run();
			} finally {
				renderer.popClip();
			}
		}
	}

	private void ensureRenderer(SpriteBatch sprite, MainState state) {
		if(renderer != null) {
			return;
		}

		SkinOffset offsetAll = getOffsetAll(state);
		if(offsetAll != null) {
			transform.set(width * offsetAll.x /100, height * offsetAll.y / 100, 0, 0, 0, 0, 0,
					(offsetAll.w + 100) / 100, (offsetAll.h + 100) / 100, 1);
		} else {
			transform.set(0, 0, 0, 0, 0, 0, 0, 1, 1, 1);
		}
		sprite.setTransformMatrix(transform);
		scissorCamera.setToOrtho(false, width, height);
		renderer = new SkinObjectRenderer(sprite, scissorCamera);
	}

	public boolean isTextInputActive() {
		return textInput != null && textInput.isActive();
	}

	/** 重なったオブジェクトすべてに、定義順にクリックを伝えるか。false なら一番手前のものだけに伝える */
	protected boolean clicksOverlappingObjects() {
		return false;
	}

	public boolean pointerMoved(MainState state, int x, int y, int scroll) {
		return hasPointer && pointer.move(objectarray,state,x,y,scroll);
	}

	public void mouseReleased(MainState state, int button, int x, int y) {
		if (hasPointer) pointer.release(state,button,x,y);
	}

	public void mousePressed(MainState state, int button, int x, int y) {
		if (textInput != null) {
			textInput.commitIfOutside(x, y);
		}
		if (clicksOverlappingObjects()) {
			boolean hit = false;
			for (SkinObject obj : objectarray) {
				if (obj.draw && obj.isPanelActive(state)) hit |= pressObject(obj, state, button, x, y);
			}
			if (!hit) state.mousePressedOutside(button, x, y);
			return;
		}
		for (int i = objectarray.length - 1; i >= 0; i--) {
			final SkinObject obj = objectarray[i];
			if (obj instanceof SkinText text && text.isEditable() && text.draw && text.localPoint(x, y) != null
					&& text.getInputBounds().contains(x, y)) {
				if (textInput == null) {
					textInput = new SkinTextInput(state.getConfig().isImeBridgeEnabled());
				}
				if (textInput.focus(state, text)) return;
			}
			if (textInput != null && textInput.isFinishing()) return;
			if (obj.draw && obj.isPanelActive(state) && pressObject(obj, state, button, x, y)) {
				return;
			}
		}
		if (hasPointer) pointer.outside(state,x,y);
		state.mousePressedOutside(button, x, y);
	}

	/**
	 * 指定座標に、指定タイマーで描画されているオブジェクトがあるか(LR2パネルの範囲判定用)
	 */
	public boolean containsObjectWithTimer(int timerId, int x, int y) {
		for (SkinObject obj : objectarray) {
			final TimerProperty timer = obj.getDestinationTimer();
			if (obj.draw && timer != null && timer.getTimerId() == timerId && obj.region.contains(x, y)) {
				return true;
			}
		}
		return false;
	}

	public void mouseDragged(MainState state, int button, int x, int y) {
		if (hasPointer && pointer.drag(state,x,y)) return;
		if (textInput != null && textInput.isFinishing()) return;
		for (int i = objectarray.length - 1; i >= 0; i--) {
			final SkinObject obj = objectarray[i];
			if (obj instanceof SkinSlider && obj.draw && obj.isPanelActive(state) && pressObject(obj, state, button, x, y)) {
				break;
			}
		}
	}

	public void dispose() {
		if (textInput != null) {
			disposeResource(textInput::dispose);
			textInput = null;
		}
		for (SkinObject obj : objects) {
			if(!obj.isDisposed()) {
				disposeResource(obj);
			}
		}
		for (SkinObject obj : removes) {
			if(!obj.isDisposed()) {
				disposeResource(obj);
			}
		}
		if (renderer != null) disposeResource(renderer::disposeLayers);
		for (Disposable resource : resources) {
			disposeResource(resource);
		}
		resources.clear();
	}

	private static void disposeResource(Disposable resource) {
		try {
			resource.dispose();
		} catch (RuntimeException e) {
			Logger.getGlobal().log(java.util.logging.Level.WARNING, "Skin resource disposal failed", e);
		}
	}

	public void addResource(Disposable resource) {
		if (resource != null && !resources.contains(resource, true)) {
			resources.add(resource);
		}
	}

	/** Retains even unused loader textures; object disposal may already have deleted them. */
	public void addResource(Texture texture) {
		if (texture != null) {
			addResource((Disposable) () -> {
				if (texture.getTextureObjectHandle() != 0) {
					texture.dispose();
				}
			});
		}
	}

	public int getFadeout() {
		return fadeout;
	}

	public void setFadeout(int fadeout) {
		this.fadeout = fadeout;
	}

	public int getInput() {
		return input;
	}

	public void setInput(int input) {
		this.input = input;
	}

	public int getScene() {
		return scene;
	}

	public void setScene(int scene) {
		this.scene = scene;
	}

	public IntIntMap getOption() {
		return option;
	}

	public void setOption(IntIntMap option) {
		this.option = option;
	}

	public IntMap<Offset> getOffset() {
		return offset;
	}

	public void setOffset(IntMap<Offset> offset) {
		this.offset = offset;
	}
	
	public float getWidth() {
		return width;
	}

	public float getHeight() {
		return height;
	}

	public double getScaleX() {
		return dw;
	}

	public double getScaleY() {
		return dh;
	}
	
	public static final class SkinObjectRenderer {
		
		private final SpriteBatch sprite;
		private final Camera camera;
		
		private final ShaderProgram[] shaders = new ShaderProgram[6];
		
		private int current;
		
		private int blend;
		
		private int type;
		private int textureWidth, textureHeight;
		/**
		 * bilinear シェーダーに最後に渡したテクスチャ寸法。シェーダーは ShaderManager が全描画器で共有し、uniform の値は
		 * プログラムが持つので、描画器ごとではなくプログラムごとに覚える(描画スレッド専用)。
		 * Texture size last given to the bilinear shader. ShaderManager shares the program across renderers and uniform
		 * values belong to the program, so this is tracked per program, not per renderer (render thread only).
		 */
		private static ShaderProgram bilinearProgram;
		private static int bilinearWidth, bilinearHeight;
		
		public static final int TYPE_NORMAL = 0;
		public static final int TYPE_LINEAR = 1;
		public static final int TYPE_BILINEAR = 2;
		public static final int TYPE_FFMPEG = 3;
		public static final int TYPE_LAYER = 4;
		public static final int TYPE_DISTANCE_FIELD = 5;
		
		private final Color color = new Color(Color.WHITE);
		
		private final Color orgcolor = new Color();

		private final Rectangle clipBounds = new Rectangle();
		private final Array<Rectangle> scissors = new Array<>(false, 2);
		private int clipDepth;
		/** Clips below this depth belong to the target around the current layer. */
		private int clipBase;

		/** Offscreen images by nesting depth, reused every frame and created on first use. */
		private final Array<Layer> layers = new Array<>();
		private int layerDepth;

		private static final class Layer {
			final SkinRenderTarget target = new SkinRenderTarget();
			FrameBuffer buffer;
			int outerClipBase;
		}

		private Affine2 groupTransform;
		/** The batch transform outside groups; assigned only while a group transform is active. */
		private Matrix4 baseTransform, combinedTransform;
		
		public SkinObjectRenderer(SpriteBatch sprite, Camera camera) {
			this.sprite = sprite;
			this.camera = camera;
			shaders[TYPE_BILINEAR] = ShaderManager.getShader("bilinear");
			shaders[TYPE_FFMPEG] = ShaderManager.getShader("ffmpeg");
			shaders[TYPE_LAYER] = ShaderManager.getShader("layer");
			shaders[TYPE_DISTANCE_FIELD] = ShaderManager.getShader("distance_field");

			sprite.setShader(shaders[current]);
			sprite.setColor(Color.WHITE);
		}

		public SpriteBatch getSpriteBatch() {
			return sprite;
		}

		/** Draw in a group's coordinates, or the skin's own when null. Changing the group flushes the batch. */
		void setGroupTransform(Affine2 transform) {
			if (groupTransform == transform) return;
			if (baseTransform == null) {
				baseTransform = new Matrix4();
				combinedTransform = new Matrix4();
			}
			if (groupTransform == null) baseTransform.set(sprite.getTransformMatrix());
			groupTransform = transform;
			sprite.setTransformMatrix(transform == null ? baseTransform
					: combinedTransform.set(transform).mulLeft(baseTransform));
		}

		/** Redirect drawing to a transparent image that covers the same area at the same resolution. */
		void beginLayer() {
			sprite.flush();
			if (layers.size == layerDepth) layers.add(new Layer());
			Layer layer = layers.get(layerDepth);
			layer.target.begin();
			try {
				int width = Math.max(1, layer.target.outerWidth()), height = Math.max(1, layer.target.outerHeight());
				if (layer.buffer != null && (layer.buffer.getWidth() != width || layer.buffer.getHeight() != height)) {
					layer.buffer.dispose();
					layer.buffer = null;
				}
				if (layer.buffer == null) layer.buffer = new FrameBuffer(Pixmap.Format.RGBA8888, width, height, false);
				layer.target.bind(layer.buffer);
				Gdx.gl.glClearColor(0, 0, 0, 0);
				Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
			} catch (RuntimeException | Error e) {
				layer.target.close();
				throw e;
			}
			layer.outerClipBase = clipBase;
			clipBase = clipDepth;
			layerDepth++;
		}

		/** Return to the previous target. The image has premultiplied alpha and is valid until the next layer. */
		Texture endLayer() {
			Layer layer = layers.get(--layerDepth);
			try {
				sprite.flush();
			} finally {
				layer.target.close();
				clipBase = layer.outerClipBase;
			}
			return layer.buffer.getColorBufferTexture();
		}

		void disposeLayers() {
			for (Layer layer : layers) if (layer.buffer != null) layer.buffer.dispose();
			layers.clear();
		}

		/** Layers also need a correct alpha. Only normal blending covers what is behind it. */
		private void setBlendFunction(int source, int destination, boolean covers) {
			if (layerDepth == 0) sprite.setBlendFunction(source, destination);
			else sprite.setBlendFunctionSeparate(source, destination, covers ? GL20.GL_ONE : GL20.GL_ZERO,
					covers ? GL20.GL_ONE_MINUS_SRC_ALPHA : GL20.GL_ONE);
		}

		public boolean pushClip(float x, float y, float width, float height) {
			if (width <= 0 || height <= 0) {
				return false;
			}
			sprite.flush();
			clipBounds.set(x, y, width, height);
			Matrix4 clipTransform = sprite.getTransformMatrix();
			if (groupTransform != null) {
				SkinGroup.bounds(groupTransform, clipBounds);
				clipTransform = baseTransform;
			}
			// ScissorStack retains the rectangle reference until pop; nested clips need distinct instances.
			if (scissors.size == clipDepth) scissors.add(new Rectangle());
			Rectangle next = scissors.get(clipDepth);
			SkinRenderTarget target = SkinRenderTarget.current();
			if (target != null) {
				ScissorStack.calculateScissors(camera, 0, 0, target.width(), target.height(), clipTransform, clipBounds, next);
				if (next.width < 0) { next.x += next.width; next.width = -next.width; }
				if (next.height < 0) { next.y += next.height; next.height = -next.height; }
				float left = Math.max(0, Math.round(next.x)), bottom = Math.max(0, Math.round(next.y));
				float right = Math.min(target.width(), Math.round(next.x) + Math.round(next.width));
				float top = Math.min(target.height(), Math.round(next.y) + Math.round(next.height));
				if (clipDepth > clipBase) {
					Rectangle parent = scissors.get(clipDepth - 1);
					left = Math.max(left, parent.x); bottom = Math.max(bottom, parent.y);
					right = Math.min(right, parent.x + parent.width); top = Math.min(top, parent.y + parent.height);
				}
				if (right <= left || top <= bottom) return false;
				next.set(left, bottom, right - left, top - bottom);
				Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
				Gdx.gl.glScissor((int)left, (int)bottom, (int)next.width, (int)next.height);
				clipDepth++;
				return true;
			}
			ScissorStack.calculateScissors(camera, clipTransform, clipBounds, next);
			if (!ScissorStack.pushScissors(next)) return false;
			clipDepth++;
			return true;
		}

		public void popClip() {
			sprite.flush();
			if (SkinRenderTarget.current() != null) {
				if (--clipDepth == clipBase) Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
				else {
					Rectangle clip = scissors.get(clipDepth - 1);
					Gdx.gl.glScissor((int)clip.x, (int)clip.y, (int)clip.width, (int)clip.height);
				}
				return;
			}
			ScissorStack.popScissors();
			clipDepth--;
		}

		public void draw(BitmapFont font, String s, float x, float y, Color c) {
			for (TextureRegion region : font.getRegions()) {
				setFilter(region);
			}
			try {
				font.setColor(c);
				if (type == TYPE_BILINEAR) {
					var cache = font.getCache();
					cache.clear();
					drawFontPages(font, cache, cache.addText(s, x, y), null);
				} else {
					preDraw();
					font.draw(sprite, s, x, y);
				}
			} catch (RuntimeException | Error failure) {
				restoreAfterFailure(failure);
				throw failure;
			}
			postDraw();
		}

		public void draw(BitmapFont font, GlyphLayout layout, float x, float y) {
			draw(font, layout, x, y, null);
		}

		public void draw(BitmapFont font, GlyphLayout layout, float x, float y, Consumer<ShaderProgram> shaderVariableSetter) {
			for (TextureRegion region : font.getRegions()) {
				setFilter(region);
			}
			try {
				if (type == TYPE_BILINEAR) {
					var cache = font.getCache();
					cache.clear();
					cache.addText(layout, x, y);
					drawFontPages(font, cache, layout, shaderVariableSetter);
				} else {
					preDraw(shaderVariableSetter);
					font.draw(sprite, layout, x, y);
				}
			} catch (RuntimeException | Error failure) {
				restoreAfterFailure(failure);
				throw failure;
			}
			postDraw();
		}

		/**
		 * bilinear で文字を描く。ページ画像の寸法は揃っているとは限らない(追加文字だけの小さなページなど)ので、
		 * 描くページごとにその寸法をシェーダーへ渡す。寸法が同じページの間ではバッチを切らない。
		 * Draws text with the bilinear shader. Font pages may differ in size (such as a small page of added characters),
		 * so each drawn page gives the shader its own size; pages of the same size do not flush the batch.
		 */
		private void drawFontPages(BitmapFont font, com.badlogic.gdx.graphics.g2d.BitmapFontCache cache, GlyphLayout layout,
				Consumer<ShaderProgram> shaderVariableSetter) {
			// 空のレイアウトではキャッシュのページ数が更新されないので、ページを見ない。
			// An empty layout leaves the cache's page count stale, so its pages are not read.
			if (layout.runs.size == 0) {
				preDraw(shaderVariableSetter);
				return;
			}
			Array<TextureRegion> pages = font.getRegions();
			boolean prepared = false;
			for (int page = 0; page < pages.size; page++) {
				int count = cache.getVertexCount(page);
				if (count == 0) continue;
				Texture texture = pages.get(page).getTexture();
				textureWidth = texture.getWidth();
				textureHeight = texture.getHeight();
				if (prepared) {
					updateBilinearTextureSize();
				} else {
					preDraw(shaderVariableSetter);
					prepared = true;
				}
				sprite.draw(texture, cache.getVertices(page), 0, count);
			}
			if (!prepared) preDraw(shaderVariableSetter);
		}

		public void draw(Texture image, float x, float y, float w, float h) {
			setFilter(image);
			try {
				preDraw();
				sprite.draw(image, x, y, w, h);
			} catch (RuntimeException | Error failure) {
				restoreAfterFailure(failure);
				throw failure;
			}
			postDraw();
		}

		public void draw(TextureRegion image, float x, float y, float w, float h) {
			setFilter(image);
			try {
				preDraw();
				// x,yが*.5の際に(Windowsのみ)TextureRegionがずれるため、暫定対処
				sprite.draw(image,  x + 0.01f, y + 0.01f, w, h);
			} catch (RuntimeException | Error failure) {
				restoreAfterFailure(failure);
				throw failure;
			}
			postDraw();
		}

		public void draw(TextureRegion image, float x, float y, float w, float h, float cx, float cy, float angle) {
			setFilter(image);
			try {
				preDraw();
				// x,yが*.5の際に(Windowsのみ)TextureRegionがずれるため、暫定対処
				sprite.draw(image, x + 0.01f, y + 0.01f, cx * w, cy * h, w, h, 1, 1, angle);
			} catch (RuntimeException | Error failure) {
				restoreAfterFailure(failure);
				throw failure;
			}
			postDraw();
		}

		private void setFilter(TextureRegion image) {
			setFilter(image.getTexture());
		}

		private void setFilter(Texture image) {
			textureWidth = image.getWidth();
			textureHeight = image.getHeight();
			if(type == TYPE_LINEAR || type == TYPE_FFMPEG || type == TYPE_DISTANCE_FIELD) {
				image.setFilter(TextureFilter.Linear, TextureFilter.Linear);
			}
		}
		
		private void preDraw() {
			preDraw(null);
		}
		
		private void preDraw(Consumer<ShaderProgram> shaderVariableSetter) {
			// SpriteBatch は可変の Color を返すので、コールバック前に値を写し取る。 / SpriteBatch exposes a mutable Color; snapshot its value before callbacks.
			orgcolor.set(sprite.getColor());
			if(shaders[current] != shaders[type]) {
				sprite.setShader(shaders[type]);
				current = type;
			}

			updateBilinearTextureSize();

			if (shaders[type] != null && shaderVariableSetter != null) {
				// シェーダの変数を変更する場合はバッチを切る
				// （shader.begin() - end() で囲うのは正しく動作しないため不可）
				sprite.flush();
				shaderVariableSetter.accept(shaders[type]);
			}

			switch (blend) {
			case 2 -> setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE, false);
			case 3 -> {
				// TODO 減算描画は難しいか？
					Gdx.gl.glBlendEquation(GL20.GL_FUNC_SUBTRACT);
					setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE, false);
					Gdx.gl.glBlendEquation(GL20.GL_FUNC_ADD);
			}
			case 4 -> setBlendFunction(GL20.GL_ZERO, GL20.GL_SRC_COLOR, false);
			case 9 -> setBlendFunction(GL20.GL_ONE_MINUS_DST_COLOR, GL20.GL_ZERO, false);
			// 通常の合成も毎回指定する(同じ値なら SpriteBatch は何もしない)。描画後に戻さないので、ここで決める。
			// Normal blending is requested explicitly too (SpriteBatch ignores an unchanged value); it is no longer
			// restored after each draw, so it is decided here.
			default -> setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA, true);
			}

			if(color != null) {
				sprite.setColor(color);				
			}
		}
		
		private void updateBilinearTextureSize() {
			if (type == TYPE_BILINEAR && shaders[type] != null && (shaders[type] != bilinearProgram
					|| textureWidth != bilinearWidth || textureHeight != bilinearHeight)) {
				// GLSL 1.20 has no textureSize(); flush before changing per-texture uniforms.
				// 寸法が変わるときだけ切る。以前は毎回切っていて、WMII のリザルトで 1 フレーム約 160 回の描画命令になっていた。
				// Only when the size changes; flushing on every draw cost ~160 draw calls per frame on the WMII result screen.
				sprite.flush();
				shaders[type].setUniformf("u_textureSize", textureWidth, textureHeight);
				bilinearProgram = shaders[type];
				bilinearWidth = textureWidth;
				bilinearHeight = textureHeight;
			}
		}

		private void restoreAfterFailure(Throwable failure) {
			try {
				postDraw();
			} catch (RuntimeException | Error cleanupFailure) {
				if (cleanupFailure != failure) {
					failure.addSuppressed(cleanupFailure);
				}
			}
		}

		private void postDraw() {
			if(orgcolor != null) {
				sprite.setColor(orgcolor);				
			}

			// 合成方法は描画ごとには戻さない。加算などが続く部分で、戻すたびに起きていた描画命令をなくす(リザルトで 1 フレーム約 30 回)。
			// スキン全体を描き終えたら restoreNormalBlend で戻す。
			// Blending is not restored after each draw: runs of additive objects no longer flush on every restore
			// (~30 draw calls per frame on the result screen). restoreNormalBlend resets it after the whole skin.

			if (type == TYPE_DISTANCE_FIELD || type == TYPE_LINEAR) {
				sprite.setShader(null);
				current = TYPE_NORMAL;
				type = TYPE_NORMAL;
			}
		}

		/** スキンを描き終えたら通常の合成へ戻す(後続のメッセージ表示などのため)。 / Back to normal blending after the skin (for the message overlay and other later drawing). */
		void restoreNormalBlend() {
			sprite.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
		}

		public int getType() {
			return type;
		}

		public void setType(int type) {
			this.type = type;
		}

		public int getBlend() {
			return blend;
		}

		public void setBlend(int blend) {
			this.blend = blend;
		}
		
		public Color getColor() {
			return color;
		}

		public void setColor(Color color) {
			this.color.r = color.r;
			this.color.g = color.g;
			this.color.b = color.b;
			this.color.a = color.a;
		}
		
		public void setColor(float r, float g, float b, float a) {
			this.color.r = r;
			this.color.g = g;
			this.color.b = b;
			this.color.a = a;
		}
	}

	public SkinOffset getOffsetAll(MainState state) {
		return state != null ? state.getOffsetAll() : null;
	}

	public static boolean supportsAllOffset(SkinType type) {
		if (type == null) return false;
		return switch (type) {
			case PLAY_5KEYS, PLAY_7KEYS, PLAY_9KEYS, PLAY_10KEYS, PLAY_14KEYS, PLAY_24KEYS, PLAY_24KEYS_DOUBLE,
					PLAY_5KEYS_BATTLE, PLAY_7KEYS_BATTLE, PLAY_9KEYS_BATTLE, PLAY_24KEYS_BATTLE -> true;
			default -> false;
		};
	}

	public void addCustomEvent(CustomEvent event) {
		customEvents.put(event.getId(), event);
		customObjectsChanged = true;
	}

	public boolean hasCustomEvent(int id) {
		return customEvents.containsKey(id);
	}

	public boolean hasCustomTimer(int id) {
		return customTimers.containsKey(id);
	}

	public void executeCustomEvent(MainState state, int id, int arg1, int arg2) {
		if (customEvents.containsKey(id)) {
			customEvents.get(id).execute(state, arg1, arg2);
		}
	}

	public void addCustomTimer(CustomTimer timer) {
		customTimers.put(timer.getId(), timer);
		customObjectsChanged = true;
	}

	/**
	 * カスタムタイマーの値を設定する。
	 * 能動的・受動的にかかわらず、取得の度にタイマーの値を再計算しないため、
	 * 同一フレームでの値は一意であることが保証される。
	 * @param id カスタムタイマーID
	 * @return タイマーの値 (micro sec)
	 */
	public long getMicroCustomTimer(int id) {
		if (customTimers.containsKey(id)) {
			return customTimers.get(id).getMicroTimer();
		} else {
			return Long.MIN_VALUE;
		}
	}

	/**
	 * (受動的な)カスタムタイマーの値を設定する。
	 * タイマーが存在しない場合は追加する。
	 * @param id カスタムタイマーID
	 * @param time タイマーの値 (micro sec)
	 */
	public void setMicroCustomTimer(int id, long time) {
		if (customTimers.containsKey(id)) {
			customTimers.get(id).setMicroTimer(time);
		} else {
			CustomTimer timer = new CustomTimer(id, null);
			timer.setMicroTimer(time);
			customTimers.put(id, timer);
			customObjectsChanged = true;
		}
	}

	/**
	 * タイマーを最初からやり直す(スキンプレビューのループ用)。受動的なカスタムタイマーを止め、
	 * 次の描画で全オブジェクトを準備し直す。
	 */
	public void resetTimers() {
		for (IntMap.Entry<CustomTimer> timer : customTimers) {
			timer.value.setMicroTimer(Long.MIN_VALUE);
		}
		nextpreparetime = -1;
	}

	/**
	 * ユーザー定義のオブジェクトを1フレームに1回ずつ更新する。
	 * 更新順: タイマー -> イベント
	 * それぞれ ID が小さい順
	 * @param state MainState
	 */
	public void updateCustomObjects(MainState state) {
		// Timer functions and event actions may add timers through setMicroCustomTimer. Iterating the
		// IntMap while it grows corrupts the iteration, so walk ID-ordered snapshots instead; objects
		// added during this frame are updated from the next frame.
		if (customObjectsChanged) {
			customObjectsChanged = false;
			orderedCustomTimers = ordered(customTimers, CustomTimer[]::new);
			orderedCustomEvents = ordered(customEvents, CustomEvent[]::new);
		}
		for (CustomTimer timer : orderedCustomTimers) {
			try {
				timer.update(state);
			} catch (RuntimeException | StackOverflowError e) {
				logObjectFailure(timer, e);
			}
		}
		for (CustomEvent event : orderedCustomEvents) {
			try {
				event.update(state);
			} catch (RuntimeException | StackOverflowError e) {
				logObjectFailure(event, e);
			}
		}
	}

	private static <T> T[] ordered(IntMap<T> map, java.util.function.IntFunction<T[]> array) {
		int[] ids = new IntMap.Keys(map).toArray().toArray();
		Arrays.sort(ids);
		T[] result = array.apply(ids.length);
		for (int i = 0; i < ids.length; i++) {
			result[i] = map.get(ids[i]);
		}
		return result;
	}
}

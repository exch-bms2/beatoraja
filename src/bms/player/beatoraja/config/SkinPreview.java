package bms.player.beatoraja.config;

import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.input.keyboard.KeyboardShortcut;
import bms.player.beatoraja.skin.SystemFontFactory;
import bms.player.beatoraja.preview.PreviewContext;
import bms.player.beatoraja.skin.Skin;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.SkinRenderTarget;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.math.Matrix4;

/**
 * SkinConfiguration上で選択中スキンを縮小表示するプレビュー。
 *
 * <p>デモ画面で動かしているときは、左クリックで一時停止・再開、右クリックで次のシナリオに切り替える。
 * 一時停止中と操作した直後は、状態・時刻・シナリオ・操作キーを下端に表示する。</p>
 */
public class SkinPreview extends SkinObject {

	private SkinConfiguration configuration;
	private SpriteBatch previewBatch;
	private FrameBuffer frameBuffer;
	private TextureRegion frameRegion;
	private Skin lastSkin;
	private int bufferWidth;
	private int bufferHeight;
	private boolean disabled;
	private final SkinRenderTarget renderTarget = new SkinRenderTarget();
	private final Matrix4 savedProjection = new Matrix4(), savedTransform = new Matrix4();
	private final Matrix4 projection = new Matrix4(), identity = new Matrix4();
	/** 操作してから状態を表示しておく時間(ms) */
	static final long OVERLAY_MILLIS = 2500;
	private BitmapFont overlayFont;
	private int overlayFontSize;
	private Texture blank;

	@Override
	public void prepare(long time, MainState state) {
		if (configuration == null && state instanceof SkinConfiguration skinConfiguration) {
			configuration = skinConfiguration;
		}
		super.prepare(time, state);
	}

	@Override
	public void draw(SkinObjectRenderer renderer) {
		if (!draw || configuration == null) {
			return;
		}

		Skin previewSkin = configuration.getSelectedSkin();
		if (previewSkin == null) {
			return;
		}
		if (previewSkin != lastSkin) {
			lastSkin = previewSkin;
			disabled = false;
		}
		if (disabled) {
			return;
		}

		SpriteBatch currentBatch = renderer.getSpriteBatch();
		currentBatch.flush();
		currentBatch.end();
		try {
			renderPreview(previewSkin);
		} catch (Throwable e) {
			disabled = true;
			Logger.getGlobal().warning("スキンプレビュー描画に失敗しました : " + e.getMessage());
		} finally {
			currentBatch.begin();
		}

		if (!disabled && frameRegion != null) draw(renderer, frameRegion);
	}

	private void renderPreview(Skin previewSkin) {
		int width = Math.max(1, Math.round(previewSkin.getWidth()));
		int height = Math.max(1, Math.round(previewSkin.getHeight()));
		try (SkinRenderTarget ignored = renderTarget.begin()) {
			ensureFrameBuffer(width, height);
			savedProjection.set(previewBatch.getProjectionMatrix());
			savedTransform.set(previewBatch.getTransformMatrix());
			renderTarget.bind(frameBuffer);
			Gdx.gl.glClearColor(0f, 0f, 0f, 0f);
			Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
			previewBatch.setProjectionMatrix(projection.setToOrtho2D(0, 0, width, height));
			previewBatch.setTransformMatrix(identity);
			try {
				previewBatch.begin();
				final PreviewContext context = configuration.getPreviewContext();
				if (context != null && context.skin() == previewSkin) {
					// デモ画面の上で、専用のタイマーで動かす
					context.renderFrame(previewBatch);
					if (context.isPaused() || configuration.millisSincePreviewControl() < OVERLAY_MILLIS) {
						drawOverlay(context, width, height);
					}
				} else {
					configuration.withPreviewOffsets(previewSkin, () -> {
						previewSkin.updateCustomObjects(configuration);
						previewSkin.drawAllObjectsSafely(previewBatch, configuration);
					});
				}
			} finally {
				try { if (previewBatch.isDrawing()) previewBatch.end(); }
				finally {
					previewBatch.setProjectionMatrix(savedProjection);
					previewBatch.setTransformMatrix(savedTransform);
				}
			}
		}
	}

	@Override
	protected boolean mousePressed(MainState state, int button, int x, int y) {
		if (configuration == null || configuration.getPreviewContext() == null || region == null
				|| !region.contains(x, y)) {
			return super.mousePressed(state, button, x, y);
		}
		if (button == 0) {
			configuration.togglePreviewPause();
			return true;
		}
		if (button == 1) {
			configuration.nextPreviewScenario();
			return true;
		}
		return super.mousePressed(state, button, x, y);
	}

	/** 状態の表示(プレビューの座標で、下端に半透明の帯) */
	private void drawOverlay(PreviewContext context, int width, int height) {
		final int size = Math.max(10, height / 30);
		if (overlayFont == null || overlayFontSize != size) {
			if (overlayFont != null) {
				overlayFont.dispose();
			}
			overlayFontSize = size;
			overlayFont = createOverlayFont(size);
		}
		if (blank == null) {
			final Pixmap pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
			pixmap.setColor(Color.WHITE);
			pixmap.fill();
			blank = new Texture(pixmap);
			pixmap.dispose();
		}
		final float lineHeight = size * 1.4f;
		final float barHeight = lineHeight * 2 + size * 0.6f;
		final Color previous = previewBatch.getColor().cpy();
		previewBatch.setColor(0f, 0f, 0f, 0.65f);
		previewBatch.draw(blank, 0, 0, width, barHeight);
		previewBatch.setColor(previous);

		final float x = size * 0.6f;
		overlayFont.setColor(Color.WHITE);
		overlayFont.draw(previewBatch, overlayStatus(context), x, barHeight - size * 0.4f);
		overlayFont.setColor(0.75f, 0.75f, 0.75f, 1f);
		overlayFont.draw(previewBatch, overlayHints(), x, barHeight - size * 0.4f - lineHeight);
	}

	static String overlayStatus(PreviewContext context) {
		final long time = Math.max(0, context.time());
		final StringBuilder sb = new StringBuilder();
		sb.append(context.isPaused() ? "PAUSED" : "PLAYING");
		sb.append(String.format(Locale.ROOT, "   %d:%02d.%d", time / 60000, time / 1000 % 60, time / 100 % 10));
		final List<String> scenarios = context.scenarios();
		if (!scenarios.isEmpty()) {
			sb.append("   [").append(context.scenario() + 1).append('/').append(scenarios.size()).append("] ")
					.append(scenarios.get(context.scenario()));
		}
		return sb.toString();
	}

	private String overlayHints() {
		final PlayerConfig player = configuration.main.getPlayerConfig();
		return key(player, KeyboardShortcut.PREVIEW_RESTART) + " restart   "
				+ key(player, KeyboardShortcut.PREVIEW_PAUSE) + "/L-click pause   "
				+ key(player, KeyboardShortcut.PREVIEW_SEEK_BACK) + "/" + key(player, KeyboardShortcut.PREVIEW_SEEK_FORWARD)
				+ " -/+" + SkinConfiguration.PREVIEW_SEEK_MILLIS / 1000 + "s   "
				+ key(player, KeyboardShortcut.PREVIEW_SCENARIO) + "/R-click scenario";
	}

	private static String key(PlayerConfig player, KeyboardShortcut action) {
		return KeyConfiguration.formatShortcut(player.getShortcutBinding(action));
	}

	private BitmapFont createOverlayFont(int size) {
		try {
			final FreeTypeFontParameter parameter = new FreeTypeFontParameter();
			parameter.size = size;
			final BitmapFont font = SystemFontFactory.createFont(configuration.main.getConfig().getSystemfontpath(), parameter);
			if (font != null) {
				return font;
			}
		} catch (Throwable e) {
			Logger.getGlobal().warning("スキンプレビューのフォントを読み込めません : " + e.getMessage());
		}
		return new BitmapFont();
	}

	private void ensureFrameBuffer(int width, int height) {
		if (previewBatch == null) {
			previewBatch = new SpriteBatch();
		}
		if (frameBuffer != null && bufferWidth == width && bufferHeight == height) {
			return;
		}

		if (frameBuffer != null) {
			frameBuffer.dispose();
			frameBuffer = null;
			frameRegion = null;
		}
		frameBuffer = new FrameBuffer(Pixmap.Format.RGBA8888, width, height, false);
		bufferWidth = width;
		bufferHeight = height;
		Texture texture = frameBuffer.getColorBufferTexture();
		frameRegion = new TextureRegion(texture);
		frameRegion.flip(false, true);
	}

	@Override
	public void dispose() {
		if (frameBuffer != null) {
			frameBuffer.dispose();
			frameBuffer = null;
		}
		if (previewBatch != null) {
			previewBatch.dispose();
			previewBatch = null;
		}
		if (overlayFont != null) {
			overlayFont.dispose();
			overlayFont = null;
		}
		if (blank != null) {
			blank.dispose();
			blank = null;
		}
	}
}

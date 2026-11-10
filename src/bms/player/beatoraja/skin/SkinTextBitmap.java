package bms.player.beatoraja.skin;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Logger;

import bms.player.beatoraja.skin.property.StringProperty;
import bms.player.beatoraja.skin.property.StringPropertyFactory;
import bms.player.beatoraja.skin.BitmapFontCache.CacheableBitmapFont;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.BitmapFont.Glyph;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;

/**
 * ビットマップ(.fnt)スキン文字。元フォントと代替フォントを別々に描画し、計測済みの run 位置を共有する。
 * Bitmap (.fnt) skin text. Original and fallback glyphs are drawn by separate fonts that share measured run positions.
 */
public final class SkinTextBitmap extends SkinText {

	/**
	 * 欠落記号の候補 (□, ▢, ☐, ■, ?)。順序が優先順位。
	 * Missing-glyph marker candidates (□, ▢, ☐, ■, ?) in priority order.
	 */
	static final int[] MISSING_GLYPH_CANDIDATES = { 0x25a1, 0x25a2, 0x2610, 0x25a0, '?' };

	private final SkinTextBitmapSource source;
	private final BitmapFont.BitmapFontData fontData;
	private final Array<TextureRegion> regions;
	private final int basePageCount;
	private BitmapFont font;
	private final BitmapFont.BitmapFontData fallbackData = new BitmapFont.BitmapFontData();
	private final Array<TextureRegion> drawRegions = new Array<>();
	private BitmapFont fallbackFont;
	private BitmapFont measurementFont;
	/**
	 * 通常描画用の最新レイアウト。null は再構築が必要という意味。
	 * Latest layout for the normal draw path; null means it must be rebuilt.
	 */
	private BitmapTextLayout drawLayout;
	private final BitmapFont.BitmapFontData originalMetrics = new BitmapFont.BitmapFontData();
	private final BitmapFont.BitmapFontData fallbackMetrics = new BitmapFont.BitmapFontData();
	private final com.badlogic.gdx.utils.IntMap<Long> glyphVersions = new com.badlogic.gdx.utils.IntMap<>();
	private long fallbackGeneration;
	private final float size;
	private final int fontType;
	private final Vector2 shadowOffsetUniform = new Vector2();
	private final Color shadowDrawColor = new Color();
	private final Color previousSpriteColor = new Color();
	private final Consumer<ShaderProgram> distanceFieldUniformSetter = this::setDistanceFieldUniforms;
	private final java.util.function.Predicate<Glyph> fallbackRunSelector = this::isFallbackRunGlyph;

	private SkinFontSource fallbackSource;
	private boolean ownsFallbackSource;
	private GlyphProvider glyphProvider;
	private FreeTypeFontGenerator.FreeTypeFontParameter fallbackParameter;
	private final FreeTypeFontGenerator.FreeTypeFontParameter parameterProbe = new FreeTypeFontGenerator.FreeTypeFontParameter();
	private static final int[] BASELINE_REFERENCES = { 'H', 'E', 'T', 'M', 'N', 'P', 'R', 'A' };
	private final Map<FreeTypeFontGenerator, Integer> baselineOffsets = new IdentityHashMap<>();
	private FallbackAtlas fallbackAtlas;
	private FallbackAtlas excludedAtlas;
	private long atlasGeneration;
	private final Array<TextureRegion> fallbackRegions = new Array<>();
	private final Set<Integer> activeBmpFallbackGlyphs = new HashSet<>();
	private final Set<Integer> failedBmpFallbackGlyphs = new HashSet<>();
	private final List<Glyph> pendingFallbackGlyphs = new ArrayList<>();
	private boolean dirtyFallbackTexture;
	private final Set<Integer> activeFallbackPages = new HashSet<>();
	private final Set<Integer> reportedGlyphFailures = new HashSet<>();
	private final PuaSlotAllocator puaSlotAllocator = new PuaSlotAllocator();
	private long glyphRevision;

	public SkinTextBitmap(SkinTextBitmapSource source, float size) {
		this(source, size, StringPropertyFactory.getStringProperty(-1));
	}

	public SkinTextBitmap(SkinTextBitmapSource source, float size, StringProperty property) {
		this(source, null, size, property);
	}

	public SkinTextBitmap(SkinTextBitmapSource source, SkinFontSource fallbackSource, float size, StringProperty property) {
		super(property);
		this.source = source;
		this.size = size;
		if (getShadowOffset() == null) { setShadowOffset(new Vector2()); }

		if (source != null) {
			BitmapFont srcFont = source.getFont();
			BitmapFont.BitmapFontData srcData = source.getFontData() != null
					? source.getFontData()
					: (srcFont != null ? srcFont.getData() : null);
			this.fontData = BitmapFontDataCopy.copyFontData(srcData);
			this.regions = source.getRegions() != null
					? new Array<>(source.getRegions())
					: (srcFont != null && srcFont.getRegions() != null ? new Array<>(srcFont.getRegions()) : new Array<>());
			this.fontType = source.getType();
		} else {
			this.fontData = null;
			this.regions = new Array<>();
			this.fontType = SkinTextBitmapSource.TYPE_STANDARD;
		}
		this.basePageCount = this.regions.size;
		initializeFonts(fallbackSource);
	}

	public SkinTextBitmap(BitmapFont.BitmapFontData sharedData, Array<TextureRegion> sharedRegions, float size) {
		this(sharedData, sharedRegions, null, size, SkinTextBitmapSource.TYPE_STANDARD, StringPropertyFactory.getStringProperty(-1));
	}

	public SkinTextBitmap(BitmapFont.BitmapFontData sharedData, Array<TextureRegion> sharedRegions,
			SkinFontSource fallbackSource, float size, int type, StringProperty property) {
		super(property);
		this.source = null;
		this.size = size;
		this.fontType = type;
		if (getShadowOffset() == null) { setShadowOffset(new Vector2()); }
		this.fontData = BitmapFontDataCopy.copyFontData(sharedData);
		this.regions = sharedRegions != null ? new Array<>(sharedRegions) : new Array<>();
		this.basePageCount = this.regions.size;
		initializeFonts(fallbackSource);
	}

	void setFallbackFontSource(SkinFontSource fallbackSource) {
		setFallbackFontSource(fallbackSource, false);
	}

	/**
	 * 両コンストラクタ共通の後処理。元・代替・計測用フォントを作り、元グリフの PUA を予約する。
	 * Shared constructor tail: builds the original, fallback and measurement fonts and reserves native PUA glyphs.
	 */
	private void initializeFonts(SkinFontSource fallbackSource) {
		if (fontData != null) {
			font = new BitmapFont(fontData, regions, false);
			BitmapTextRuns.copyMetrics(fontData, fallbackData);
			drawRegions.addAll(regions);
			fallbackFont = new BitmapFont(fallbackData, drawRegions, false);
			measurementFont = BitmapTextRuns.measurementFont(fontData, fallbackData, fallbackRunSelector);
			if (source != null) activeFallbackPages.addAll(source.activeFallbackPages);
			puaSlotAllocator.reserveNativeGlyphs(fontData);
		}
		if (fallbackSource != null) {
			setFallbackFontSource(fallbackSource, false);
		}
	}

	void setFallbackFontSource(SkinFontSource fallbackSource, boolean owns) {
		if (this.fallbackSource != fallbackSource) {
			resetFallbackGlyphs();
			if (this.fallbackSource != null) {
				if (this.ownsFallbackSource) {
					this.fallbackSource.dispose();
				}
			}
		} else if (fallbackSource != null) {
			this.ownsFallbackSource = owns;
			updateFallbackFontParameters();
			return;
		}
		this.fallbackSource = fallbackSource;
		this.ownsFallbackSource = owns;
		if (fallbackSource != null) {
			this.fallbackParameter = createFallbackFontParameter();
			this.glyphProvider = new GlyphProvider(fallbackSource, this.fallbackParameter, this::reportGlyphFailure);
		} else {
			this.fallbackParameter = null;
			this.glyphProvider = null;
		}
	}

	FreeTypeFontGenerator.FreeTypeFontParameter createFallbackFontParameter() {
		FreeTypeFontGenerator.FreeTypeFontParameter param = new FreeTypeFontGenerator.FreeTypeFontParameter();
		fillFallbackFontParameter(param);
		param.borderColor = new Color(param.borderColor);
		param.shadowColor = new Color(param.shadowColor);
		return param;
	}

	private void fillFallbackFontParameter(FreeTypeFontGenerator.FreeTypeFontParameter param) {
		param.borderWidth = 0;
		param.borderColor = Color.BLACK;
		param.shadowOffsetX = param.shadowOffsetY = 0;
		param.shadowColor = Color.BLACK;
		param.size = (int) Math.max(1, getOriginalSize());

		// 1. 縁取りはスキン文字の outline 設定に従う / Outline follows the skin text's outline settings
		Color outlineC = getOutlineColor() != null ? getOutlineColor() : Color.BLACK;
		if (getOutlineWidth() > 0) {
			param.borderWidth = Math.max(1f, getOutlineWidth());
			param.borderColor = outlineC;
		} else if (isDistanceField()) {
			// SDF スキンでは代替グリフだけが RGBA で描かれるため、縁取りを焼き込んで暗い背景でも見えるようにする。
			// On SDF skins only fallback glyphs are drawn as RGBA, so bake an outline to keep them visible on dark backgrounds.
			param.borderWidth = Math.max(1f, Math.round(param.size * 0.05f));
			param.borderColor = outlineC;
		}

		// 2. 影はスキン文字の shadow 設定に従う / Shadow follows the skin text's shadow settings
		Vector2 shadowOff = getShadowOffset();
		if (shadowOff != null && !shadowOff.isZero()) {
			param.shadowOffsetX = (int) shadowOff.x;
			param.shadowOffsetY = (int) shadowOff.y;
			param.shadowColor = getShadowColor() != null ? getShadowColor() : Color.DARK_GRAY;
		}

		// 3. フィルタ / Filtering
		param.minFilter = Texture.TextureFilter.Linear;
		param.magFilter = Texture.TextureFilter.Linear;
	}

	/**
	 * 元フォントが距離場(SDF)形式か。 / Whether the original font uses a distance-field (SDF) type.
	 */
	private boolean isDistanceField() {
		int effectiveType = source != null ? source.getType() : fontType;
		return effectiveType == SkinTextBitmapSource.TYPE_DISTANCE_FIELD
				|| effectiveType == SkinTextBitmapSource.TYPE_COLORED_DISTANCE_FIELD;
	}

	void updateFallbackFontParameters() {
		ensureFallbackAtlasLive();
		if (this.fallbackSource != null) {
			fillFallbackFontParameter(parameterProbe);
			if (isParameterChanged(this.fallbackParameter, parameterProbe)) {
				resetFallbackGlyphs();
				this.fallbackParameter = createFallbackFontParameter();
				this.glyphProvider = new GlyphProvider(this.fallbackSource, this.fallbackParameter, this::reportGlyphFailure);
			}
		}
	}

	private void ensureFallbackAtlasLive() {
		if (fallbackAtlas != null && (!fallbackAtlas.isLive() || fallbackAtlas.generation != atlasGeneration)) {
			resetFallbackGlyphs();
		}
	}

	private boolean isParameterChanged(FreeTypeFontGenerator.FreeTypeFontParameter p1, FreeTypeFontGenerator.FreeTypeFontParameter p2) {
		if (p1 == null || p2 == null) {
			return p1 != p2;
		}
		if (p1.size != p2.size || p1.flip != p2.flip) return true;
		if (Float.compare(p1.borderWidth, p2.borderWidth) != 0) return true;
		if (p1.shadowOffsetX != p2.shadowOffsetX || p1.shadowOffsetY != p2.shadowOffsetY) return true;
		if (!java.util.Objects.equals(p1.borderColor, p2.borderColor)) return true;
		if (!java.util.Objects.equals(p1.shadowColor, p2.shadowColor)) return true;
		return false;
	}

	FreeTypeFontGenerator.FreeTypeFontParameter getFallbackParameter() {
		return fallbackParameter;
	}

	int getGlyphYOffset() {
		if (source != null) {
			return source.getGlyphYOffset();
		}
		if (fontData != null) {
			return SkinTextBitmapSource.getRepresentativeGlyphYOffset(fontData);
		}
		return 0;
	}

	public float getOriginalSize() {
		if (source != null) {
			return source.getOriginalSize();
		}
		return size > 0 ? size : (fontData != null ? fontData.lineHeight : 16f);
	}

	public BitmapFont getFont() {
		return font;
	}

	BitmapFont.BitmapFontData getFontData() {
		return fontData;
	}

	Array<TextureRegion> getRegions() {
		return regions;
	}

	int getBasePageCount() {
		return basePageCount;
	}

	PuaSlotAllocator getPuaSlotAllocator() {
		return puaSlotAllocator;
	}

	/**
	 * 編集欄が引き継ぐのは拡大縮小できる代替フォント列だけで、ビットマップ資産は渡さない。
	 * The editor inherits only the scalable fallback chain, never the bitmap asset.
	 */
	@Override
	SkinFontSource getFontSource() {
		getOrCreateGlyphProvider();
		return fallbackSource;
	}

	GlyphProvider getGlyphProvider() {
		return glyphProvider;
	}

	long getGlyphRevision() {
		return glyphRevision;
	}

	/**
	 * 指定されたテキストの描画幅を現在のフォントスケールで計算して返します。
	 * Computes and returns the layout advance width for the given text under the current scale.
	 */
	float getTextWidth(String text) {
		if (text == null || text.isEmpty() || font == null) return 0;
		String remapped = remapMissingGlyphs(normalizeDisplay(text));
		BitmapFont.BitmapFontData data = measurementFont.getData();
		BitmapTextRuns.copyMetrics(fontData, data);
		try {
			data.setScale(size / getOriginalSize());
			GlyphLayout measured = new GlyphLayout();
			setLayout(measured, measurementFont, remapped, region.width);
			return measured.width;
		} finally {
			BitmapTextRuns.copyMetrics(fontData, data);
		}
	}

	boolean isFallbackPage(int page) {
		return page >= basePageCount || activeFallbackPages.contains(page);
	}

	boolean isFallbackGlyph(Glyph glyph) {
		return glyph != null && isFallbackPage(glyph.page);
	}

	private boolean isFallbackRunGlyph(Glyph glyph) {
		return fontData.getGlyph((char) glyph.id) != glyph || isFallbackGlyph(glyph);
	}

	/**
	 * 所有する代替グリフを登録する。元グリフとページ表は変更しない。
	 * Registers an owned fallback glyph without replacing original glyphs or changing their page table.
	 */
	void registerFallbackGlyph(int codePoint, Glyph glyph) {
		if (fontData != null && glyph != null && !hasNativeGlyph(fontData, codePoint)) {
			fallbackData.setGlyph(codePoint, glyph);
			failedBmpFallbackGlyphs.remove(codePoint);
			activeBmpFallbackGlyphs.add(codePoint);
			glyphVersions.put(codePoint, glyphVersions.get(codePoint, 0L) + 1);
			if (isMissingGlyphCandidate(codePoint)) {
				// 失敗済みの文字は欠落記号の複製を持つだけなので、記号が変わったら捨てて再解決させる。
				// Failed entries only hold copies of the marker, so drop them when the marker changes.
				for (int missing : failedBmpFallbackGlyphs) {
					if (missing <= Character.MAX_VALUE) fallbackData.setGlyph(missing, null);
				}
				failedBmpFallbackGlyphs.clear();
			}
			if (isFallbackPage(glyph.page)) {
				activeFallbackPages.add(glyph.page);
			}
			glyphRevision++;
			invalidateLayout();
		}
	}

	private static boolean isMissingGlyphCandidate(int codePoint) {
		for (int candidate : MISSING_GLYPH_CANDIDATES) {
			if (candidate == codePoint) return true;
		}
		return false;
	}

	@Override
	public void load() {
	}

	@Override
	public void prepareFont(String text) {
		prepareText(normalizeDisplay(text));
	}

	@Override
	protected void prepareText(String text) {
		invalidateLayout();
		updateFallbackFontParameters();
		if (text != null && font != null) {
			remapMissingGlyphs(text);
		}
	}

	public void draw(SkinObjectRenderer sprite, float offsetX, float offsetY) {
		if (font == null) return;
		BitmapTextLayout layout = updateLayout(region);
		flushFallbackTextures();
		drawRunPlan(sprite, layout.runs, layout.scaleX, layout.scaleY, layout.hasShadow, offsetX, offsetY);
	}

	@Override
	public CachedTextLayout createCachedTextLayout(String text) {
		if (font == null || text == null) return null;
		return buildLayout(normalizeDisplay(text));
	}

	private BitmapTextLayout buildLayout(String text) {
		String remapped = remapMissingGlyphs(text);
		float scale = size / getOriginalSize();
		BitmapFont.BitmapFontData data = measurementFont.getData();
		BitmapTextRuns.copyMetrics(fontData, data);
		GlyphLayout measured = new GlyphLayout();
		float scaleX = scale;
		try {
			if (!isWrapping() && getOverflow() == OVERFLOW_SHRINK && region.width <= 0) {
				return new BitmapTextLayout(this, text, new BitmapTextRuns(measured, fallbackRunSelector),
						region.width, scale, scale, glyphRevision, getAlign(), getOverflow(), false,
						!getShadowOffset().isZero());
			}
			data.setScale(scaleX, scale);
			setLayout(measured, measurementFont, remapped, region.width);
			if (!isWrapping() && getOverflow() == OVERFLOW_SHRINK && measured.width > region.width) {
				scaleX *= region.width / measured.width;
				data.setScale(scaleX, scale);
				setLayout(measured, measurementFont, remapped, region.width);
			}
			return new BitmapTextLayout(this, text, new BitmapTextRuns(measured, fallbackRunSelector),
					region.width, scaleX, scale, glyphRevision, getAlign(), getOverflow(), isWrapping(),
					!getShadowOffset().isZero());
		} finally {
			BitmapTextRuns.copyMetrics(fontData, data);
		}
	}

	@Override
	public boolean isCachedTextLayoutValid(CachedTextLayout layout) {
		updateFallbackFontParameters();
		if (!(layout instanceof BitmapTextLayout cached) || font == null || isDisposed() || cached.owner != this) return false;
		float scale = size / getOriginalSize();
		return cached.width == region.width && cached.scaleY == scale && cached.dependenciesValid()
				&& cached.align == getAlign() && cached.overflow == getOverflow() && cached.wrapping == isWrapping()
				&& cached.hasShadow == !getShadowOffset().isZero();
	}

	@Override
	public boolean drawCachedTextLayout(SkinObjectRenderer sprite, CachedTextLayout layout, float offsetX, float offsetY) {
		if (!(layout instanceof BitmapTextLayout cached) || !isCachedTextLayoutValid(cached)) return false;
		flushFallbackTextures();
		drawRunPlan(sprite, cached.runs, cached.scaleX, cached.scaleY, cached.hasShadow, offsetX, offsetY);
		return true;
	}

	private void drawRunPlan(SkinObjectRenderer sprite, BitmapTextRuns plan, float scaleX, float scaleY,
			boolean hasShadow, float offsetX, float offsetY) {
		BitmapTextRuns.copyMetrics(fontData, originalMetrics);
		BitmapTextRuns.copyMetrics(fallbackData, fallbackMetrics);
		int previousType = sprite.getType();
		previousSpriteColor.set(sprite.getColor());
		float x = (getAlign() == 2 ? region.x - region.width : getAlign() == 1 ? region.x - region.width / 2 : region.x) + offsetX;
		float y = region.y + offsetY + region.height;
		boolean sdf = isDistanceField();
		try {
			fontData.setScale(scaleX, scaleY);
			fallbackData.setScale(scaleX, scaleY);
			if (hasShadow && !sdf) {
				shadowDrawColor.set(color.r / 2, color.g / 2, color.b / 2, color.a);
				drawRuns(sprite, plan, x + getShadowOffset().x, y - getShadowOffset().y, shadowDrawColor, false);
			}
			drawRuns(sprite, plan, x, y, color, sdf);
		} finally {
			BitmapTextRuns.copyMetrics(originalMetrics, fontData);
			BitmapTextRuns.copyMetrics(fallbackMetrics, fallbackData);
			sprite.setType(previousType);
			sprite.setColor(previousSpriteColor);
		}
	}

	private void drawRuns(SkinObjectRenderer sprite, BitmapTextRuns plan, float x, float y, Color tint, boolean sdf) {
		for (BitmapTextRuns.Run run : plan.runs) {
			boolean distanceField = sdf && (!run.fallback || !isFallbackGlyph(run.layout.runs.first().glyphs.first()));
			sprite.setType(distanceField ? SkinObjectRenderer.TYPE_DISTANCE_FIELD : SkinObjectRenderer.TYPE_BILINEAR);
			applyColor(run.layout, tint);
			sprite.draw(run.fallback ? fallbackFont : font, run.layout, x, y,
					distanceField ? distanceFieldUniformSetter : null);
		}
	}

	private void setDistanceFieldUniforms(ShaderProgram shader) {
		shader.setUniformf("u_outlineDistance", Math.max(0.1f, 0.5f - getOutlineWidth() / 2f));
		shader.setUniformf("u_outlineColor", getOutlineColor());
		shader.setUniformf("u_shadowColor", getShadowColor());
		shader.setUniformf("u_shadowSmoothing", getShadowSmoothness() / 2f);
		float pw = source != null ? source.getPageWidth() : (regions.size > 0 && regions.get(0) != null ? regions.get(0).getRegionWidth() : 512f);
		float ph = source != null ? source.getPageHeight() : (regions.size > 0 && regions.get(0) != null ? regions.get(0).getRegionHeight() : 512f);
		shadowOffsetUniform.set(getShadowOffset().x / Math.max(1f, pw), getShadowOffset().y / Math.max(1f, ph));
		shader.setUniformf("u_shadowOffset", shadowOffsetUniform);
	}

	/**
	 * 通常描画用レイアウトを返す。条件が前回と同じなら再利用し、違えば作り直す。
	 * Returns the normal-path layout, reusing the previous one when every layout input is unchanged.
	 */
	private BitmapTextLayout updateLayout(Rectangle r) {
		updateFallbackFontParameters();
		String text = getText() != null ? getText() : "";
		float scale = size / getOriginalSize();
		BitmapTextLayout current = drawLayout;
		if (current != null && current.text.equals(text) && current.width == r.width && current.scaleY == scale
				&& current.glyphRevision == glyphRevision && current.align == getAlign() && current.overflow == getOverflow()
				&& current.wrapping == isWrapping() && current.hasShadow == !getShadowOffset().isZero()) {
			return current;
		}
		drawLayout = buildLayout(text);
		return drawLayout;
	}

	private static void applyColor(GlyphLayout target, Color color) {
		int packedColor = color.toIntBits();
		for (int i = 1; i < target.colors.size; i += 2) {
			target.colors.set(i, packedColor);
		}
	}

	private void invalidateLayout() {
		drawLayout = null;
	}

	/**
	 * 元フォントにない文字の代替グリフを用意し、補助平面の文字を PUA スロットへ置き換えた文字列を返す。
	 * Prepares fallback glyphs for characters missing from the original font and returns the text
	 * with supplementary-plane characters replaced by their PUA slots.
	 */
	String remapMissingGlyphs(String text) {
		if (text == null || fontData == null || isDisposed()) {
			return text;
		}
		updateFallbackFontParameters();
		// PUA スロットの確保やグリフ収集の前に、遅延生成の代替フォント供給元を決めておく。
		// Resolve the lazy provider before allocating PUA slots or collecting this text's glyphs.
		if (glyphProvider == null) {
			for (int i = 0; i < text.length();) {
				int cp = text.codePointAt(i);
				if (cp != '\n' && cp != '\r' && !hasNativeGlyph(fontData, cp)
						&& !activeBmpFallbackGlyphs.contains(cp) && !failedBmpFallbackGlyphs.contains(cp)) {
					getOrCreateGlyphProvider();
					break;
				}
				i += Character.charCount(cp);
			}
		}
		puaSlotAllocator.reserveLiteralPua(text, (slot, codePoint) -> {
			fallbackData.setGlyph(slot, null);
			activeBmpFallbackGlyphs.remove((int) slot);
			failedBmpFallbackGlyphs.remove((int) slot);
			glyphVersions.put(codePoint, glyphVersions.get(codePoint, 0L) + 1);
			glyphRevision++;
		});

		boolean[] glyphAdded = new boolean[1];
		StringBuilder result = null;
		Set<Integer> requiredSupplementary = new HashSet<>();
		for (int index = 0; index < text.length(); ) {
			int codePoint = text.codePointAt(index);
			if (codePoint > Character.MAX_VALUE) {
				requiredSupplementary.add(codePoint);
			}
			index += Character.charCount(codePoint);
		}

		for (int index = 0; index < text.length(); ) {
			int codePoint = text.codePointAt(index);
			if (codePoint > Character.MAX_VALUE) {
				if (result == null) {
					result = new StringBuilder(text.length());
					result.append(text, 0, index);
				}
				Character mapped = ensureSupplementaryGlyphMapped(codePoint, requiredSupplementary, glyphAdded);
				if (mapped == null) {
					// PUA スロット枯渇や割り当て失敗でも文字を消さず、欠落記号(□ または ?)を出す。
					// On PUA exhaustion or mapping failure keep the character visible as a marker (□ or ?).
					ensureBmpFallbackGlyph('\u25A1', glyphAdded);
					char fallbackChar = (measurementFont.getData().getGlyph('\u25A1') != null || activeBmpFallbackGlyphs.contains((int)'\u25A1')) ? '\u25A1' : '?';
					if (fallbackChar == '?') {
						ensureBmpFallbackGlyph('?', glyphAdded);
					}
					result.append(fallbackChar);
					index += Character.charCount(codePoint);
					continue;
				}
				result.append(mapped.charValue());
			} else if (result != null) {
				ensureBmpFallbackGlyph(codePoint, glyphAdded);
				result.append((char) codePoint);
			} else {
				ensureBmpFallbackGlyph(codePoint, glyphAdded);
			}
			index += Character.charCount(codePoint);
		}

		flushFallbackTextures();
		if (glyphAdded[0]) {
			glyphRevision++;
		}
		return result != null ? result.toString() : text;
	}

	/**
	 * 元フォント自身がそのコードポイントのグリフを持つか。 / Whether the original font itself has a glyph for the code point.
	 */
	private static boolean hasNativeGlyph(BitmapFont.BitmapFontData data, int codePoint) {
		if (data == null || data.glyphs == null || codePoint < 0 || codePoint > Character.MAX_VALUE) {
			return false;
		}
		int pageIndex = codePoint / 512;
		if (pageIndex >= data.glyphs.length) {
			return false;
		}
		Glyph[] page = data.glyphs[pageIndex];
		return page != null && page[codePoint & 511] != null;
	}

	/**
	 * BMP 文字の代替グリフを用意する。探索順: スキン指定 .fnt → 同等文字 → FreeType → 欠落記号。
	 * Prepares a fallback glyph for a BMP character. Order: skin .fnt fallbacks → equivalent character → FreeType → marker.
	 */
	private void ensureBmpFallbackGlyph(int codePoint, boolean[] glyphAdded) {
		if (codePoint == '\n' || codePoint == '\r' || activeBmpFallbackGlyphs.contains(codePoint) || failedBmpFallbackGlyphs.contains(codePoint)
				|| hasNativeGlyph(fontData, codePoint)) {
			return;
		}

		Glyph glyph = null;
		if (source != null) {
			glyph = source.findFallbackGlyph(codePoint, codePoint, false);
			if (glyph == null) {
				glyph = source.findEquivalentBmpGlyph(codePoint, codePoint);
			}
		}
		if (glyph == null) {
			glyph = createFallbackGlyph(codePoint, codePoint, false);
		}
		if (glyph == null && source != null) {
			glyph = source.findMissingGlyph(codePoint);
		}

		if (glyph != null) {
			installFallbackGlyph(codePoint, glyph, glyphAdded);
			activeBmpFallbackGlyphs.add(codePoint);
			return;
		}
		// 解決できない文字は失敗として記録し、欠落記号の複製で表示する。
		// Record unresolved characters as failed and show them with a copy of the missing marker.
		failedBmpFallbackGlyphs.add(codePoint);
		glyph = copyMissingMarker(codePoint, glyphAdded);
		if (glyph != null) {
			fallbackData.setGlyph(codePoint, glyph);
			if (isFallbackPage(glyph.page)) {
				activeFallbackPages.add(glyph.page);
			}
			if (glyphAdded != null) {
				glyphAdded[0] = true;
			}
		}
	}

	/**
	 * 代替グリフを描画用データへ登録する。ページの領域があれば UV もここで結び付ける。
	 * Registers a fallback glyph in the draw data, binding its UV when the page region already exists.
	 */
	private void installFallbackGlyph(int key, Glyph glyph, boolean[] glyphAdded) {
		if (glyph.page >= 0 && glyph.page < drawRegions.size && drawRegions.get(glyph.page) != null) {
			fallbackData.setGlyphRegion(glyph, drawRegions.get(glyph.page));
		}
		fallbackData.setGlyph(key, glyph);
		if (isFallbackPage(glyph.page)) {
			activeFallbackPages.add(glyph.page);
		}
		if (glyphAdded != null) {
			glyphAdded[0] = true;
		}
	}

	/**
	 * 欠落記号 U+25A1、次に ? の順で用意し、その複製を codePoint 用に返す。
	 * Prepares the U+25A1 marker, then ?, and returns a copy re-targeted to codePoint.
	 */
	private Glyph copyMissingMarker(int codePoint, boolean[] glyphAdded) {
		for (char marker : new char[] { '\u25A1', '?' }) {
			if (codePoint == marker) continue;
			ensureBmpFallbackGlyph(marker, glyphAdded);
			Glyph g = measurementFont.getData().getGlyph(marker);
			if (g != null) {
				return retarget(g, codePoint);
			}
		}
		return fallbackData.missingGlyph != null ? retarget(fallbackData.missingGlyph, codePoint) : null;
	}

	private static Glyph retarget(Glyph glyph, int codePoint) {
		Glyph copy = BitmapFontDataCopy.copyGlyph(glyph);
		copy.id = codePoint;
		return copy;
	}

	/**
	 * 補助平面の文字に PUA スロットを割り当て、代替グリフをそのスロットに登録する。失敗時は null。
	 * Maps a supplementary-plane character to a PUA slot and registers its fallback glyph there; null on failure.
	 */
	private Character ensureSupplementaryGlyphMapped(int codePoint, Set<Integer> requiredCodePoints, boolean[] glyphAdded) {
		if (failedBmpFallbackGlyphs.contains(codePoint)) {
			return null;
		}
		Character existing = puaSlotAllocator.getMappedSlot(codePoint);
		if (existing != null) {
			return existing;
		}

		Character mapped = puaSlotAllocator.allocateSlot(codePoint, requiredCodePoints, (slot, evictedCp) -> {
			if (fontData != null) {
				fallbackData.setGlyph(slot, null);
			}
			glyphRevision++;
			glyphVersions.put(evictedCp, glyphVersions.get(evictedCp, 0L) + 1);
		});
		if (mapped == null) {
			return null;
		}

		// 探索順: スキン指定 .fnt の補助平面グリフ → FreeType → 欠落記号。
		// Order: supplementary glyphs of skin .fnt fallbacks → FreeType → marker.
		Glyph glyph = null;
		if (source != null) {
			glyph = source.findFallbackGlyph(codePoint, mapped.charValue(), true);
		}
		if (glyph == null) {
			glyph = createFallbackGlyph(codePoint, mapped.charValue(), false);
		}
		if (glyph == null && source != null) {
			glyph = source.findMissingGlyph(mapped.charValue());
		}

		if (glyph == null) {
			failedBmpFallbackGlyphs.add(codePoint);
			puaSlotAllocator.releaseSlot(codePoint);
			return null;
		}
		installFallbackGlyph(mapped.charValue(), glyph, glyphAdded);
		return mapped;
	}

	private GlyphProvider getOrCreateGlyphProvider() {
		if (glyphProvider == null) {
			String[] resolved = FallbackFontPolicy.resolve(new String[0]);
			if (resolved.length > 0) {
				SkinFontSource defaultFallbackSource = new SkinFontSource(resolved[0], java.util.Arrays.copyOfRange(resolved, 1, resolved.length));
				setFallbackFontSource(defaultFallbackSource, true);
			}
		}
		return glyphProvider;
	}

	private Glyph createFallbackGlyph(int codePoint, int mappedCodePoint, boolean fallbackOnly) {
		GlyphProvider provider = getOrCreateGlyphProvider();
		if (provider == null) {
			return null;
		}
		GlyphProvider.Result res = provider.resolvePrepared(codePoint, fallbackOnly, generator -> {
			int offset = baselineOffsets.computeIfAbsent(generator, this::measureBaselineOffset);
			return (raster, renderedCp) -> packFallbackRaster(raster, renderedCp, mappedCodePoint, offset);
		});
		return res != null ? res.glyph : null;
	}

	/**
	 * 元フォントと代替フォントで基準文字(H, E, T…)を比べ、代替グリフに加える縦ずれを求める。
	 * Compares reference letters (H, E, T…) in both fonts to find the vertical offset applied to fallback glyphs.
	 */
	private int measureBaselineOffset(FreeTypeFontGenerator generator) {
		if (fontData == null) {
			return 0;
		}
		float scaleY = fontData.scaleY != 0f ? fontData.scaleY : 1f;
		int padBottom = Math.round(fontData.padBottom / scaleY);
		for (int codePoint : BASELINE_REFERENCES) {
			Glyph nativeGlyph = fontData.getGlyph((char) codePoint);
			if (nativeGlyph == null || nativeGlyph.height <= 0 || activeBmpFallbackGlyphs.contains(codePoint)
					|| failedBmpFallbackGlyphs.contains(codePoint) || isFallbackGlyph(nativeGlyph)) {
				continue;
			}
			try {
				FreeTypeFontGenerator.GlyphAndBitmap reference = generator.generateGlyphAndBitmap(
						codePoint, fallbackParameter.size, fallbackParameter.flip);
				if (reference != null && reference.glyph != null && reference.glyph.height > 0) {
					return nativeGlyph.yoffset + padBottom - reference.glyph.yoffset;
				}
			} catch (RuntimeException ignored) {
				// 次の基準文字を試す。 / Try the next reference letter.
			}
		}
		return 0;
	}

	/**
	 * FreeType のラスタを代替アトラスに詰め、描画ページ番号を付けたグリフを返す。
	 * Packs a FreeType raster into the fallback atlas and returns a glyph addressed to its draw page.
	 */
	private Glyph packFallbackRaster(FreeTypeFontGenerator.GlyphAndBitmap raster, int renderedCodePoint,
			int mappedCodePoint, int baselineOffset) {

		if (raster.bitmap == null || raster.bitmap.getWidth() == 0 || raster.bitmap.getRows() == 0) {
			// 空白文字または不可視グリフ（全角スペース等）の処理 / Handle whitespace or zero-bitmap invisible glyphs
			Glyph glyph = new Glyph();
			glyph.id = mappedCodePoint;
			glyph.width = 0;
			glyph.height = 0;
			glyph.xoffset = raster.glyph != null ? raster.glyph.xoffset : 0;
			glyph.yoffset = (raster.glyph != null ? raster.glyph.yoffset : 0) + baselineOffset;
			glyph.xadvance = (raster.glyph != null ? raster.glyph.xadvance : (int) Math.round(size * 0.35f));
			glyph.page = 0;
			return glyph;
		}
		if (fallbackAtlas == null) {
			fallbackAtlas = FallbackAtlas.acquire(fallbackParameter, excludedAtlas);
			excludedAtlas = null;
			atlasGeneration = fallbackAtlas.generation;
		}

		int b = (fallbackParameter != null && fallbackParameter.borderWidth > 0)
				? Math.max(1, Math.round(fallbackParameter.borderWidth)) : 0;
		Pixmap srcPixmap = raster.bitmap.getPixmap(Pixmap.Format.RGBA8888, Color.WHITE, 1.0f);
		Pixmap pixmap;
		if (b > 0) {
			Color borderC = (fallbackParameter != null && fallbackParameter.borderColor != null)
					? fallbackParameter.borderColor : Color.BLACK;
			pixmap = createOutlineBakedPixmap(srcPixmap, b, borderC);
			srcPixmap.dispose();
		} else {
			pixmap = srcPixmap;
		}

		try {
			String glyphName = fallbackAtlas.nextName();
			var packed = fallbackAtlas.packer.pack(glyphName, pixmap);
			int packerPage = fallbackAtlas.packer.getPageIndex(glyphName);
			if (packerPage < 0) {
				return null;
			}
			int fontPage = basePageCount + packerPage;
			dirtyFallbackTexture = true;
			activeFallbackPages.add(fontPage);

			Glyph glyph = new Glyph();
			glyph.id = mappedCodePoint;
			glyph.srcX = packed.getX();
			glyph.srcY = packed.getY();
			glyph.width = packed.getWidth();
			glyph.height = packed.getHeight();
			glyph.xoffset = raster.glyph.xoffset - b;
			glyph.yoffset = raster.glyph.yoffset - b + baselineOffset;
			glyph.xadvance = raster.glyph.xadvance;
			glyph.page = fontPage;

			pendingFallbackGlyphs.add(glyph);
			return glyph;
		} finally {
			pixmap.dispose();
		}
	}

	/**
	 * 半径 b の円形で縁取りを焼き込んだ新しい Pixmap を返す。元の Pixmap は変更しない。
	 * Returns a new pixmap with a circular outline of radius b baked in; the source pixmap is unchanged.
	 */
	private static Pixmap createOutlineBakedPixmap(Pixmap srcPixmap, int b, Color borderC) {
		int srcWidth = srcPixmap.getWidth();
		int srcHeight = srcPixmap.getHeight();
		int dstWidth = srcWidth + 2 * b;
		int dstHeight = srcHeight + 2 * b;
		Pixmap baked = new Pixmap(dstWidth, dstHeight, Pixmap.Format.RGBA8888);

		int borderR = (int) (borderC.r * 255) & 0xff;
		int borderG = (int) (borderC.g * 255) & 0xff;
		int borderB = (int) (borderC.b * 255) & 0xff;
		float baseBorderA = borderC.a;

		int bSq = b * b;
		for (int y = 0; y < srcHeight; y++) {
			for (int x = 0; x < srcWidth; x++) {
				int pixel = srcPixmap.getPixel(x, y);
				int a = pixel & 0xff;
				if (a <= 0) {
					continue;
				}
				int targetA = Math.round(a * baseBorderA);
				int borderPixel = (borderR << 24) | (borderG << 16) | (borderB << 8) | targetA;

				for (int dy = -b; dy <= b; dy++) {
					for (int dx = -b; dx <= b; dx++) {
						if (dx * dx + dy * dy <= bSq) {
							int tx = x + b + dx;
							int ty = y + b + dy;
							int existing = baked.getPixel(tx, ty);
							if ((existing & 0xff) < targetA) {
								baked.drawPixel(tx, ty, borderPixel);
							}
						}
					}
				}
			}
		}

		baked.drawPixmap(srcPixmap, b, b);
		return baked;
	}

	/**
	 * 詰めたグリフをテクスチャへ反映し、新しいページの領域と UV を描画用データに結び付ける。GL がなければ何もしない。
	 * Uploads packed glyphs and binds new page regions and UVs to the draw data; no-op without a GL context.
	 */
	void flushFallbackTextures() {
		ensureFallbackAtlasLive();
		if (!dirtyFallbackTexture) {
			return;
		}
		if (fallbackAtlas == null || com.badlogic.gdx.Gdx.gl == null) {
			return;
		}
		fallbackAtlas.packer.updateTextureRegions(fallbackRegions, Texture.TextureFilter.Linear, Texture.TextureFilter.Linear, false);
		boolean pageAdded = false;
		for (int i = 0; i < fallbackRegions.size; i++) {
			int targetPage = basePageCount + i;
			while (drawRegions.size <= targetPage) {
				drawRegions.add(null);
				pageAdded = true;
			}
			drawRegions.set(targetPage, fallbackRegions.get(i));
		}
		if (pageAdded && fontData != null) {
			fallbackFont = new BitmapFont(fallbackData, drawRegions, false);
		}
		if (!pendingFallbackGlyphs.isEmpty()) {
			for (Glyph g : pendingFallbackGlyphs) {
				if (g.page >= 0 && g.page < drawRegions.size && drawRegions.get(g.page) != null) {
					fallbackData.setGlyphRegion(g, drawRegions.get(g.page));
				}
			}
			pendingFallbackGlyphs.clear();
		}
		dirtyFallbackTexture = false;
	}

	private void reportGlyphFailure(int codePoint, Exception cause) {
		if (reportedGlyphFailures.add(codePoint)) {
			Logger.getGlobal().warning(String.format("Bitmap fallback glyph generation failed: U+%04X (%s)",
					codePoint, cause.getClass().getSimpleName()));
		}
	}

	/**
	 * 計測済みレイアウトとその作成条件をまとめた値。通常描画とキャッシュ描画の両方が使う。
	 * dependencies/versions は使った文字ごとのグリフ版で、代替グリフが変わったときの無効化に使う。
	 * Measured layout plus the inputs it was built from, shared by the normal and cached draw paths.
	 * dependencies/versions record the glyph version of each used character to detect fallback changes.
	 */
	private static final class BitmapTextLayout implements CachedTextLayout {
		private final SkinTextBitmap owner;
		private final String text;
		private final BitmapTextRuns runs;
		private final float width, scaleX, scaleY;
		private final long glyphRevision;
		private final int align, overflow;
		private final boolean wrapping, hasShadow;
		private final int[] dependencies;
		private final long[] versions;
		private final long generation;
		private final boolean usesFallback;

		private BitmapTextLayout(SkinTextBitmap owner, String text, BitmapTextRuns runs,
				float width, float scaleX, float scaleY, long glyphRevision, int align, int overflow,
				boolean wrapping, boolean hasShadow) {
			this.owner = owner;
			this.text = text;
			this.runs = runs;
			this.width = width;
			this.scaleX = scaleX;
			this.scaleY = scaleY;
			this.glyphRevision = glyphRevision;
			this.align = align;
			this.overflow = overflow;
			this.wrapping = wrapping;
			this.hasShadow = hasShadow;
			boolean hasNegative = text.codePoints().anyMatch(owner.failedBmpFallbackGlyphs::contains);
			// 失敗した文字は欠落記号の複製で描くので、記号の版にも依存させる。
			// Failed characters are drawn with a marker copy, so they also depend on the marker versions.
			dependencies = (hasNegative ? java.util.stream.IntStream.concat(text.codePoints(),
					java.util.Arrays.stream(MISSING_GLYPH_CANDIDATES)) : text.codePoints())
					.distinct().toArray();
			versions = new long[dependencies.length];
			boolean missing = false;
			for (int i = 0; i < dependencies.length; i++) {
				versions[i] = owner.glyphVersions.get(dependencies[i], 0L);
				missing |= dependencies[i] != '\n' && dependencies[i] != '\r' && !hasNativeGlyph(owner.fontData, dependencies[i]);
			}
			usesFallback = missing;
			generation = owner.fallbackGeneration;
		}

		private boolean dependenciesValid() {
			if (usesFallback && generation != owner.fallbackGeneration) return false;
			for (int i = 0; i < dependencies.length; i++) {
				if (versions[i] != owner.glyphVersions.get(dependencies[i], 0L)) return false;
			}
			return true;
		}

		@Override
		public float getWidth() { return width; }
	}

	/**
	 * 自分のフォント包装とアトラス貸与を解放する。共有ページは最後の借り手が返したときだけ破棄される。
	 * Releases local font wrappers and the atlas lease; shared pages retire only after their last borrower.
	 */
	public void dispose() {
		if (isDisposed()) {
			return;
		}
		setDisposed();
		// 解放に失敗・再入しても二重解放しないよう、先に参照をすべて切り離す。
		// Detach every reference first so a failing or re-entrant cleanup never releases twice.
		BitmapFont ownedFont = font;
		SkinFontSource ownedSource = ownsFallbackSource ? fallbackSource : null;
		font = null;
		invalidateLayout();
		fallbackSource = null;
		glyphProvider = null;
		List<Disposable> resources = new ArrayList<>();
		if (ownedFont != null) {
			ownedFont.setOwnsTexture(false); // スキン共有ページは解放しない / never dispose shared skin pages
			resources.add(ownedFont);
		}
		if (fallbackFont != null) {
			fallbackFont.setOwnsTexture(false);
			resources.add(fallbackFont);
			fallbackFont = null;
		}
		if (measurementFont != null) {
			measurementFont.setOwnsTexture(false);
			resources.add(measurementFont);
			measurementFont = null;
		}
		resources.addAll(detachFallbackAtlas());
		excludedAtlas = null;
		if (ownedSource != null) {
			resources.add(ownedSource);
		}
		baselineOffsets.clear();
		activeBmpFallbackGlyphs.clear();
		failedBmpFallbackGlyphs.clear();
		puaSlotAllocator.reset();
		FontResourceDisposer.disposeAll(resources);
	}

	/**
	 * 供給元や方針の変更後に、成功・失敗両方の代替結果を無効にする。
	 * Invalidates both successful and failed fallback results after a source or policy change.
	 */
	void invalidateFallbackGlyphs() {
		resetFallbackGlyphs();
	}

	private void resetFallbackGlyphs() {
		fallbackGeneration++;
		baselineOffsets.clear();
		java.util.Arrays.fill(fallbackData.glyphs, null);
		activeBmpFallbackGlyphs.clear();
		failedBmpFallbackGlyphs.clear();
		puaSlotAllocator.reset();
		if (fontData != null) puaSlotAllocator.reserveNativeGlyphs(fontData);
		try {
			releaseFallbackAtlas();
		} finally {
			if (source != null) activeFallbackPages.addAll(source.activeFallbackPages);
			glyphRevision++;
			invalidateLayout();
		}
	}

	private void releaseFallbackAtlas() {
		FontResourceDisposer.disposeAll(detachFallbackAtlas());
	}

	/**
	 * 代替アトラスへの参照と描画ページを切り離し、後で返却すべき貸与を返す。
	 * Detaches the fallback atlas and its draw pages, returning the lease to release afterwards.
	 */
	private List<Disposable> detachFallbackAtlas() {
		FallbackAtlas ownedAtlas = fallbackAtlas;
		fallbackAtlas = null;
		atlasGeneration = 0;
		List<Disposable> resources = new ArrayList<>();
		if (ownedAtlas != null) {
			excludedAtlas = ownedAtlas;
			resources.add(ownedAtlas::release);
		}
		fallbackRegions.clear();
		pendingFallbackGlyphs.clear();
		dirtyFallbackTexture = false;
		activeFallbackPages.clear();
		drawRegions.truncate(basePageCount);
		return resources;
	}

	/**
	 * .fnt ファイル由来の元フォント。BitmapFontCache から借りたページに、スキン指定の .fnt 代替ページを後ろに連結する。
	 * Original font loaded from a .fnt file. Pages borrowed from BitmapFontCache are followed by the skin's .fnt fallback pages.
	 */
	public static final class SkinTextBitmapSource implements Disposable {

		public static final int TYPE_STANDARD = 0;
		public static final int TYPE_DISTANCE_FIELD = 1;
		public static final int TYPE_COLORED_DISTANCE_FIELD = 2;

		private boolean usecim;
		private boolean useMipMaps;
		private Path fontPath;
		private FallbackFont[] fallbackFonts = new FallbackFont[0];
		private BitmapFont.BitmapFontData fontData;
		private Array<TextureRegion> regions;
		private BitmapFont font;
		private float originalSize;
		private int type;
		private float pageWidth;
		private float pageHeight;
		private int glyphYOffset;
		private Map<Integer, BitmapFont.Glyph> supplementaryGlyphs = Collections.emptyMap();
		/** 代替 .fnt ごとの、連結後ページ番号の開始位置。 / First concatenated page index of each fallback .fnt. */
		private final Map<FallbackFont, Integer> fallbackPageOffsets = new HashMap<>();
		/** RGBA で描くべき(SDF でない)代替ページ。 / Fallback pages that must be drawn as RGBA (not SDF). */
		private final Set<Integer> activeFallbackPages = new HashSet<>();
		private final Set<FallbackFont> acquiredFallbackFonts = new HashSet<>();
		private boolean primaryFontAcquired;
		private boolean disposed;

		private static final int WAVE_DASH = 0x301c;
		private static final int FULLWIDTH_TILDE = 0xff5e;

		public SkinTextBitmapSource(Path fontPath, boolean usecim) {
			this(fontPath, usecim, true);
		}

		public SkinTextBitmapSource(Path fontPath, boolean usecim, boolean useMipMaps) {
			this(fontPath, new FallbackFont[0], usecim, useMipMaps);
		}

		public SkinTextBitmapSource(Path fontPath, Path[] fallbackFontPaths, boolean usecim) {
			this(fontPath, fallbackFontPaths, usecim, true);
		}

		public SkinTextBitmapSource(Path fontPath, Path[] fallbackFontPaths, boolean usecim, boolean useMipMaps) {
			this(fontPath, toFallbackFonts(fallbackFontPaths), usecim, useMipMaps);
		}

		public SkinTextBitmapSource(Path fontPath, FallbackFont[] fallbackFonts, boolean usecim) {
			this(fontPath, fallbackFonts, usecim, true);
		}

		public SkinTextBitmapSource(Path fontPath, FallbackFont[] fallbackFonts, boolean usecim, boolean useMipMaps) {
			this.usecim = usecim;
			this.useMipMaps = useMipMaps;
			this.fontPath = fontPath;
			this.fallbackFonts = fallbackFonts != null ? fallbackFonts : new FallbackFont[0];
		}

		public SkinTextBitmapSource(BitmapFont.BitmapFontData fontData, Array<TextureRegion> regions, float originalSize, int type) {
			this.fontData = BitmapFontDataCopy.copyFontData(fontData);
			this.regions = regions;
			this.originalSize = originalSize;
			this.type = type;
			this.font = this.fontData != null ? new BitmapFont(this.fontData, regions, false) : null;
			if (this.fontData != null) {
				this.glyphYOffset = getRepresentativeGlyphYOffset(this.fontData);
			}
		}

		public CacheableBitmapFont createCacheableFont(Path fontPath, int type) {
			return BitmapFontLoader.load(fontPath, type, usecim, useMipMaps);
		}

		/**
		 * 初回呼び出しでキャッシュから元フォントを借り、作業用に複製し、代替 .fnt のページを連結する。
		 * On first call borrows the original font from the cache, copies it for local use and appends fallback .fnt pages.
		 */
		public BitmapFont getFont() {
			if (disposed) {
				return null;
			}
			if (font != null) {
				return font;
			}
			if (fontPath == null) {
				return null;
			}
			CacheableBitmapFont cached = getPrimaryCacheableFont();

			fontData = cached != null ? BitmapFontDataCopy.copyFontData(cached.fontData) : null;
			regions = cached != null && cached.regions != null ? new Array<>(cached.regions) : new Array<>();
			originalSize = cached != null ? cached.originalSize : 0;
			type = cached != null ? cached.type : 0;
			pageWidth = cached != null ? cached.pageWidth : 0;
			pageHeight = cached != null ? cached.pageHeight : 0;
			glyphYOffset = cached != null ? cached.glyphYOffset : 0;
			supplementaryGlyphs = cached != null && cached.supplementaryGlyphs != null ? cached.supplementaryGlyphs : Collections.emptyMap();
			fallbackPageOffsets.clear();
			activeFallbackPages.clear();
			attachFallbackFonts();
			font = fontData != null ? new BitmapFont(fontData, regions, false) : null;

			return font;
		}

		BitmapFont.BitmapFontData getFontData() {
			if (fontData == null && !disposed) {
				getFont();
			}
			return fontData;
		}

		Array<TextureRegion> getRegions() {
			if (regions == null && !disposed) {
				getFont();
			}
			return regions;
		}

		private CacheableBitmapFont getPrimaryCacheableFont() {
			if (!primaryFontAcquired) {
				primaryFontAcquired = true;
				return BitmapFontCache.acquire(fontPath, type, () -> createCacheableFont(fontPath, type));
			}
			return BitmapFontCache.Get(fontPath, type);
		}

		private void attachFallbackFonts() {
			for (FallbackFont fallback : fallbackFonts) {
				if (fallback == null || fallback.path == null || fallbackPageOffsets.containsKey(fallback)) {
					continue;
				}
				CacheableBitmapFont fallbackFont = getFallbackCacheableFont(fallback);
				if (fallbackFont == null || fallbackFont.fontData == null || fallbackFont.regions == null) {
					continue;
				}
				int pageOffset = regions.size;
				int pageCount = 0;
				for (TextureRegion region : fallbackFont.regions) {
					regions.add(region);
					if (fallback.type == TYPE_STANDARD) {
						activeFallbackPages.add(pageOffset + pageCount);
					}
					pageCount++;
				}
				if (pageCount == 0) {
					continue;
				}
				fallbackPageOffsets.put(fallback, pageOffset);
			}
		}

		private CacheableBitmapFont getFallbackCacheableFont(FallbackFont fallback) {
			if (acquiredFallbackFonts.add(fallback)) {
				return BitmapFontCache.acquire(fallback.path, fallback.type,
						() -> createCacheableFont(fallback.path, fallback.type));
			}
			return BitmapFontCache.Get(fallback.path, fallback.type);
		}

		/**
		 * 欠落記号(□ など)を元フォント、次に代替 .fnt から探し、mappedCodePoint 用の複製を返す。
		 * Finds a missing-glyph marker (□ etc.) in the original font, then in fallback .fnt files, copied for mappedCodePoint.
		 */
		BitmapFont.Glyph findMissingGlyph(int mappedCodePoint) {
			for (int candidate : MISSING_GLYPH_CANDIDATES) {
				BitmapFont.Glyph glyph = fontData.getGlyph((char) candidate);
				if (glyph != null && hasRegion(glyph.page)) {
					return copyGlyph(glyph, mappedCodePoint, 0, 0);
				}
			}
			return findInFallbacks(MISSING_GLYPH_CANDIDATES, false, mappedCodePoint);
		}

		/**
		 * 波ダッシュ(U+301C)と全角チルダ(U+FF5E)のような同等文字を探す。
		 * Finds an equivalent character such as WAVE DASH (U+301C) for FULLWIDTH TILDE (U+FF5E) and vice versa.
		 */
		BitmapFont.Glyph findEquivalentBmpGlyph(int codePoint, int mappedCodePoint) {
			int equivalentCodePoint = getEquivalentBmpCodePoint(codePoint);
			if (equivalentCodePoint == -1) {
				return null;
			}
			BitmapFont.Glyph glyph = fontData.getGlyph((char) equivalentCodePoint);
			if (glyph != null && hasRegion(glyph.page)) {
				return copyGlyph(glyph, mappedCodePoint, 0, 0);
			}
			return findInFallbacks(new int[] { equivalentCodePoint }, false, mappedCodePoint);
		}

		private int getEquivalentBmpCodePoint(int codePoint) {
			if (codePoint == WAVE_DASH) {
				return FULLWIDTH_TILDE;
			}
			if (codePoint == FULLWIDTH_TILDE) {
				return WAVE_DASH;
			}
			return -1;
		}

		/**
		 * スキン指定の代替 .fnt から文字を探す。supplementary が真なら補助平面の表を使う。
		 * Finds a character in the skin's fallback .fnt files; uses the supplementary-plane table when supplementary is true.
		 */
		BitmapFont.Glyph findFallbackGlyph(int codePoint, int mappedCodePoint, boolean supplementary) {
			if (supplementary) {
				BitmapFont.Glyph glyph = supplementaryGlyphs.get(codePoint);
				if (glyph != null && hasRegion(glyph.page)) {
					return copyGlyph(glyph, mappedCodePoint, 0, 0);
				}
			}
			return findInFallbacks(new int[] { codePoint }, supplementary, mappedCodePoint);
		}

		/**
		 * 代替 .fnt を宣言順に調べ、候補のうち最初に描けるグリフを、連結後のページ番号と基準線補正付きで複製する。
		 * Scans fallback .fnt files in declaration order and copies the first drawable candidate,
		 * shifted to its concatenated page and adjusted to the original baseline.
		 */
		private BitmapFont.Glyph findInFallbacks(int[] candidates, boolean supplementary, int mappedCodePoint) {
			for (FallbackFont fallback : fallbackFonts) {
				if (fallback == null || fallback.path == null) {
					continue;
				}
				CacheableBitmapFont fallbackFont = BitmapFontCache.Get(fallback.path, fallback.type);
				Integer pageOffset = fallbackPageOffsets.get(fallback);
				if (fallbackFont == null || fallbackFont.fontData == null || fallbackFont.regions == null || pageOffset == null) {
					continue;
				}
				for (int candidate : candidates) {
					BitmapFont.Glyph glyph = supplementary
							? (fallbackFont.supplementaryGlyphs != null ? fallbackFont.supplementaryGlyphs.get(candidate) : null)
							: fallbackFont.fontData.getGlyph((char) candidate);
					if (glyph != null && glyph.page >= 0 && glyph.page < fallbackFont.regions.size
							&& hasRegion(glyph.page + pageOffset.intValue())) {
						return copyGlyph(glyph, mappedCodePoint, pageOffset.intValue(), fallbackFont.glyphYOffset - glyphYOffset);
					}
				}
			}
			return null;
		}

		private boolean hasRegion(int page) {
			return page >= 0 && page < regions.size && regions.get(page) != null;
		}

		/**
		 * 位置と送り幅だけを複製し、ページ番号と縦位置を補正する。UV は登録時に付け直す。
		 * Copies position and advance only, shifting the page and y offset; UVs are rebound on registration.
		 */
		private BitmapFont.Glyph copyGlyph(BitmapFont.Glyph source, int mappedCodePoint, int pageOffset, int yoffsetAdjust) {
			BitmapFont.Glyph glyph = new BitmapFont.Glyph();
			glyph.id = mappedCodePoint;
			glyph.srcX = source.srcX;
			glyph.srcY = source.srcY;
			glyph.width = source.width;
			glyph.height = source.height;
			glyph.xoffset = source.xoffset;
			glyph.yoffset = source.yoffset + yoffsetAdjust;
			glyph.xadvance = source.xadvance;
			glyph.page = source.page + pageOffset;
			return glyph;
		}

		static int getRepresentativeGlyphYOffset(BitmapFont.BitmapFontData fontData) {
			return BitmapFontLoader.getRepresentativeGlyphYOffset(fontData);
		}

		private static FallbackFont[] toFallbackFonts(Path[] fallbackFontPaths) {
			if (fallbackFontPaths == null) {
				return new FallbackFont[0];
			}
			FallbackFont[] fallbackFonts = new FallbackFont[fallbackFontPaths.length];
			for (int i = 0; i < fallbackFontPaths.length; i++) {
				fallbackFonts[i] = new FallbackFont(fallbackFontPaths[i], TYPE_STANDARD);
			}
			return fallbackFonts;
		}

		public float getOriginalSize() {
			return originalSize;
		}

		int getGlyphYOffset() {
			if (fontData == null && !disposed) {
				getFont();
			}
			return glyphYOffset;
		}

		public int getType() {
			return type;
		}

		public void setType(int type) {
			this.type = type;
		}

		public float getPageWidth() {
			return pageWidth;
		}

		public float getPageHeight() {
			return pageHeight;
		}

		@Override
		public void dispose() {
			if (disposed) {
				return;
			}
			disposed = true;
			font = null;
			if (primaryFontAcquired) {
				BitmapFontCache.release(fontPath, type);
			}
			for (FallbackFont fallback : acquiredFallbackFonts) {
				BitmapFontCache.release(fallback.path, fallback.type);
			}
			acquiredFallbackFonts.clear();
		}

		public static final class FallbackFont {
			private final Path path;
			private final int type;

			public FallbackFont(Path path, int type) {
				this.path = path;
				this.type = type;
			}

			@Override
			public boolean equals(Object obj) {
				if (this == obj) {
					return true;
				}
				if (!(obj instanceof FallbackFont)) {
					return false;
				}
				FallbackFont other = (FallbackFont) obj;
				return type == other.type && path.equals(other.path);
			}

			@Override
			public int hashCode() {
				return 31 * path.hashCode() + type;
			}
		}
	}
}

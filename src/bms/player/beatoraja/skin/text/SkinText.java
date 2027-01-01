package bms.player.beatoraja.skin.text;

import java.text.Normalizer;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.SkinObject;
import bms.player.beatoraja.skin.property.StringProperty;
import bms.player.beatoraja.skin.property.StringPropertyFactory;
import bms.player.beatoraja.skin.property.StringWriter;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Align;

/**
 * テキストオブジェクト
 *
 * @author exch
 */
public abstract class SkinText extends SkinObject {

    /** 準備済みのグリフをスキンの文字規則で配置する。 / Lays out prepared glyphs using the skin's text rules. */
    protected final void setLayout(GlyphLayout target, BitmapFont font, String text, float width) {
        if (isWrapping()) {
            target.setText(font, text, Color.WHITE, width, ALIGN[getAlign()], true);
        } else {
            switch (getOverflow()) {
                case OVERFLOW_OVERFLOW, OVERFLOW_SHRINK ->
                        target.setText(font, text, Color.WHITE, width, ALIGN[getAlign()], false);
                case OVERFLOW_TRUNCATE ->
                        target.setText(font, text, 0, text.length(), Color.WHITE, width, ALIGN[getAlign()], false, "");
            }
        }
    }

    public static final String PROPERTY_NORMALIZE_NFC = "beatoraja.text.normalize.nfc";
    public static final String PROPERTY_NORMALIZE_NFC_FALLBACK = "beatoraja.font.normalize.nfc";

    static boolean isNormalizeNfc() {
        String prop = System.getProperty(PROPERTY_NORMALIZE_NFC);
        if (prop == null) {
            prop = System.getProperty(PROPERTY_NORMALIZE_NFC_FALLBACK, "true");
        }
        return Boolean.parseBoolean(prop);
    }

    static String normalizeDisplay(String text) {
        if (text == null) {
            return null;
        }
        return isNormalizeNfc() ? Normalizer.normalize(text, Normalizer.Form.NFC) : text;
    }

    /**
     * A text layout prepared for callers that render many independent values with one SkinText.
     */
    public interface CachedTextLayout {
        default float getWidth() {
            return 0;
        }
    }

    SkinFontSource getFontSource() {
        return null;
    }

    private int align = ALIGN_LEFT;
	public static final int ALIGN_LEFT = 0;
    public static final int ALIGN_CENTER = 1;
    public static final int ALIGN_RIGHT = 2;

    public static final int OVERFLOW_OVERFLOW = 0;
    public static final int OVERFLOW_SHRINK = 1;
    public static final int OVERFLOW_TRUNCATE = 2;
    
    public static final int[] ALIGN = {Align.left, Align.center, Align.right};

    private final StringProperty ref;
    
    private String text = "";
    private String rawText = "";
    private String constantText;

    private boolean editable;
    private StringWriter writer;

    private boolean wrapping;
    private int overflow;
    private Color outlineColor;
    private float outlineWidth;
    private Color shadowColor;
    private Vector2 shadowOffset;
    private float shadowSmoothness;
    
    private String currentText;
    private final Rectangle inputBounds = new Rectangle();

    public SkinText(int id) {
    	ref = StringPropertyFactory.getStringProperty(id);
    }

    public SkinText(StringProperty property) {
        ref = property;
    }

    public final int getAlign() {
		return align;
	}

    public final void setAlign(int align) {
        this.align = align;
    }
    
    public String getText() {
    	return text;
    }

    public void setText(String text) {
        this.rawText = text;
        if(text == null) {
            text = " ";
        } else {
            text = normalizeDisplay(text);
        }
    	this.text = text;
        prepareText(text);
    }

    public void setConstantText(String constantText) {
        this.constantText = constantText;
    }

    public abstract void prepareFont(String text);

    /**
     * Returns whether this text implementation needs the complete character set before rendering dynamic text.
     */
    public boolean requiresFontPreparation() {
        return false;
    }

    /**
     * 足りない文字を描くときに足せるか。足せるなら、{@link #prepareFont} には今表示する文字だけを渡せばよい。
     * Whether missing characters are added when they are drawn. If so, {@link #prepareFont} only needs those shown now.
     */
    public boolean addsCharactersWhileDrawing() {
        return false;
    }

    protected abstract void prepareText(String text);
    
    public void prepare(long time, MainState state) {
    	super.prepare(time, state);
        readText(state);
        if(currentText.length() == 0 && !(editable && writer != null)) {
        	draw = false;
            return;
        }
    }

    private void readText(MainState state) {
        currentText = ref != null ? ref.get(state) : (constantText != null ? constantText : null);
        if(currentText == null) {
            currentText = "";
        }
    }

    /** Width of the text on one line at the prepared height, before any overflow handling. */
    float naturalWidth() { return 0; }

    /** Height that wrapped lines take below the destination. */
    float wrappedHeight() { return 0; }

    /** Font state that the measured width depends on. */
    long measureRevision() { return 0; }

    private String measuredText;
    private float measuredHeight, measuredWidth, measuredAspect;
    private long measuredRevision;

    @Override protected boolean measureContent(long time, MainState state, boolean autoWidth, Rectangle box) {
        readText(state);
        if (currentText.isEmpty() && !(editable && writer != null)) return false;
        updateText();
        if (autoWidth) {
            if (!getText().equals(measuredText) || measuredHeight != region.height
                    || measuredAspect != glyphAspect() || measuredRevision != measureRevision()) {
                measuredWidth = naturalWidth();
                measuredText = getText();
                measuredHeight = region.height;
                measuredAspect = glyphAspect();
                measuredRevision = measureRevision();
            }
            // A little slack keeps rounding from wrapping or cutting the last character.
            float width = (float)Math.ceil(measuredWidth) + 1;
            if (region.width <= 0 || width < region.width) region.width = width;
        }
        float below = isWrapping() ? Math.max(0, wrappedHeight()) : 0;
        box.set(-region.width * align * .5f, -below, region.width, region.height + below);
        return true;
    }

    private void updateText() {
        if(!currentText.equals(rawText) && !currentText.equals(text)) {
            setText(currentText);
        }
    }

    public void draw(SkinObjectRenderer sprite) {
        updateText();
        draw(sprite, 0,0);
    }

    public abstract void draw(SkinObjectRenderer sprite, float offsetX, float offsetY);

    /**
     * Creates a reusable layout for a caller-managed text cache, or {@code null} when unsupported.
     */
    public CachedTextLayout createCachedTextLayout(String text) {
        return null;
    }

    /**
     * Returns whether a caller-managed cached layout still matches this text object's destination and style.
     */
    public boolean isCachedTextLayoutValid(CachedTextLayout layout) {
        return false;
    }

    /**
     * Draws a caller-managed cached layout. Returns {@code false} when the layout type is unsupported.
     */
    public boolean drawCachedTextLayout(SkinObjectRenderer sprite, CachedTextLayout layout, float offsetX, float offsetY) {
        return false;
    }
    
    public final boolean isEditable() {
        return editable;
    }

    public final void setEditable(boolean editable) {
        this.editable = editable;
    }

    public final StringWriter getWriter() {
        return writer;
    }

    public final void setWriter(StringWriter writer) {
        this.writer = writer;
    }

    public final String getCurrentText() {
        return currentText != null ? currentText : text;
    }

    final String getInputText(MainState state) {
        String value = ref != null ? ref.get(state) : getCurrentText();
        return value != null ? value : "";
    }

    @Override protected boolean needsLayer() { return true; }

    @Override protected Rectangle effectBounds() { return localBounds(); }

    /** Outlines, shadows and overflowing or wrapped lines reach outside the destination. */
    @Override protected Rectangle effectArea(float skinWidth, float skinHeight) {
        Rectangle r = localBounds();
        float below = isWrapping() ? skinHeight : r.height;
        return new Rectangle(r.x - skinWidth, r.y - below, r.width + skinWidth * 2, r.height * 2 + below);
    }

    public final Rectangle getInputBounds() {
        localBounds();
        // The input field and its hit test work in the skin's coordinates.
        if (getGroup() != null) getGroup().toSkin(inputBounds);
        return inputBounds;
    }

    private Rectangle localBounds() {
        float x = switch (getAlign()) {
            case ALIGN_RIGHT -> region.x - region.width;
            case ALIGN_CENTER -> region.x - region.width / 2;
            default -> region.x;
        };
        return inputBounds.set(x, region.y, region.width, region.height);
    }

    public final boolean isWrapping() {
        return wrapping;
    }

    public final void setWrapping(boolean value) {
        wrapping = value;
    }

    public final int getOverflow() {
        return overflow;
    }

    public final void setOverflow(int value) {
        overflow = value;
    }

    public final Color getOutlineColor() {
        return outlineColor;
    }

    public final void setOutlineColor(Color color) {
        outlineColor = color;
    }

    public final float getOutlineWidth() {
        return outlineWidth;
    }

    public final void setOutlineWidth(float value) {
        outlineWidth = value;
    }

    public final Color getShadowColor() {
        return shadowColor;
    }

    public final void setShadowColor(Color color) {
        shadowColor = color;
    }

    public final Vector2 getShadowOffset() {
        return shadowOffset;
    }

    public final void setShadowOffset(Vector2 offset) {
        shadowOffset = offset;
    }

    public final float getShadowSmoothness() {
        return shadowSmoothness;
    }

    public final void setShadowSmoothness(float value) {
        shadowSmoothness = value;
    }
}

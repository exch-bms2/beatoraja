package bms.player.beatoraja.skin;

import java.util.Arrays;

import com.badlogic.gdx.*;
import com.badlogic.gdx.backends.lwjgl3.*;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.ScreenUtils;

/**
 * ページ画像の寸法が違うビットマップフォントを bilinear で描いても、寸法が揃ったフォントと同じ絵になること。
 * 以前は最後のページの寸法を全ページに使い、Luxe Flat のような小さな追加ページを持つフォントの文字が崩れていた。
 *
 * A bitmap font whose pages differ in size must draw the same with the bilinear shader as one with equal pages.
 * The last page's size used to be applied to every page, garbling fonts with a small extra page, such as Luxe Flat's.
 */
public final class Lwjgl3FontPageSizeTest {
    private static final int GLYPH = 16, WIDTH = 160, HEIGHT = 48;

    public static void main(String[] args) {
        var cfg = new Lwjgl3ApplicationConfiguration();
        cfg.setTitle("beatoraja font page size test"); cfg.setWindowedMode(WIDTH, HEIGHT);
        cfg.setInitialVisible(false); cfg.disableAudio(true);
        new Lwjgl3Application(bms.player.beatoraja.build.GlTestDiagnostics.wrap("font-page-size", new ApplicationAdapter() {
            boolean done;
            @Override public void render() {
                if (done) return;
                done = true;
                test();
                Gdx.app.exit();
            }
        }), cfg);
        System.out.println("Lwjgl3FontPageSizeTest passed (mixed and equal page sizes, layout and string drawing, flush count)");
    }

    private static void test() {
        var equal = font(256, 256);
        var smallLast = font(256, 32);
        var smallFirst = font(32, 256);
        var batch = new SpriteBatch();
        var fbo = new FrameBuffer(Pixmap.Format.RGBA8888, WIDTH, HEIGHT, false);
        try {
            for (boolean asString : new boolean[] {false, true}) {
                for (String text : new String[] {"A", "B", "ABBA"}) {
                    byte[] expected = draw(batch, fbo, equal, text, asString);
                    int calls = batch.renderCalls;
                    check(lit(expected) > 100, "The reference text is visible: " + text);
                    String c = text + (asString ? " (string)" : " (layout)");
                    check(Arrays.equals(expected, draw(batch, fbo, smallLast, text, asString)), "A small last page draws like equal pages: " + c);
                    check(Arrays.equals(expected, draw(batch, fbo, smallFirst, text, asString)), "A small first page draws like equal pages: " + c);
                    // 寸法が揃ったフォントでは、ページの切り替え以外で描画命令を増やさない / equal pages flush only on the page switch
                    check(calls <= (text.length() > 1 ? 2 : 1), "Equal pages add no flush: " + c + " " + calls);
                }
                check(lit(draw(batch, fbo, smallLast, "", asString)) == 0, "An empty text draws nothing");
            }
            check(Gdx.gl.glGetError() == GL20.GL_NO_ERROR, "No GL error");
        } finally {
            fbo.dispose(); batch.dispose(); equal.dispose(); smallLast.dispose(); smallFirst.dispose();
        }
    }

    private static byte[] draw(SpriteBatch batch, FrameBuffer fbo, BitmapFont font, String text, boolean asString) {
        var camera = new OrthographicCamera();
        camera.setToOrtho(false, WIDTH, HEIGHT);
        fbo.begin();
        try {
            Gdx.gl.glClearColor(0, 0, 0, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            batch.setProjectionMatrix(camera.combined);
            var renderer = new Skin.SkinObjectRenderer(batch, camera);
            batch.begin();
            // 前の描画の寸法に影響されないよう、寸法は一度渡しておく / start every case from the same uniform value
            renderer.setType(Skin.SkinObjectRenderer.TYPE_BILINEAR);
            renderer.setColor(0, 0, 0, 0);
            renderer.draw(font.getRegion(text.startsWith("B") ? 1 : 0), 0, 0, 1, 1);
            batch.flush();
            batch.renderCalls = 0;
            renderer.setColor(Color.WHITE);
            if (asString) renderer.draw(font, text, 8, 40, Color.WHITE);
            else renderer.draw(font, new GlyphLayout(font, text), 8, 40);
            batch.end();
            return ScreenUtils.getFrameBufferPixels(0, 0, WIDTH, HEIGHT, false);
        } finally {
            fbo.end();
        }
    }

    /** A を 0 ページ目、B を 1 ページ目に置いたフォント / A font with A on page 0 and B on page 1 */
    private static BitmapFont font(int firstPage, int secondPage) {
        var data = new BitmapFont.BitmapFontData();
        data.lineHeight = GLYPH; data.capHeight = GLYPH; data.ascent = 0; data.descent = 0; data.down = -GLYPH;
        var regions = new Array<TextureRegion>();
        int[] sizes = {firstPage, secondPage};
        for (int page = 0; page < 2; page++) {
            var pixmap = new Pixmap(sizes[page], sizes[page], Pixmap.Format.RGBA8888);
            pixmap.setBlending(Pixmap.Blending.None);
            // 隣のテクセルを読み違えると変わる細かい模様 / a fine pattern that changes if the wrong neighbours are read
            for (int y = 0; y < GLYPH; y++) for (int x = 0; x < GLYPH; x++) {
                pixmap.drawPixel(4 + x, 4 + y, ((x + (page + 1) * y) % 3 == 0) ? 0xffffffff : ((x * 12) << 24 | (y * 12) << 16 | 0x40ff));
            }
            regions.add(new TextureRegion(new Texture(pixmap)));
            pixmap.dispose();
            var glyph = new BitmapFont.Glyph();
            glyph.id = 'A' + page; glyph.page = page;
            glyph.srcX = 4; glyph.srcY = 4; glyph.width = GLYPH; glyph.height = GLYPH;
            glyph.xadvance = GLYPH + 2; glyph.yoffset = -GLYPH;
            data.setGlyph(glyph.id, glyph);
        }
        var font = new BitmapFont(data, regions, false);
        font.setOwnsTexture(true);
        font.getData().setScale(1.5f);
        return font;
    }

    private static int lit(byte[] pixels) {
        int n = 0;
        for (int i = 0; i < pixels.length; i += 4) if (pixels[i] != 0 || pixels[i + 1] != 0 || pixels[i + 2] != 0) n++;
        return n;
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}

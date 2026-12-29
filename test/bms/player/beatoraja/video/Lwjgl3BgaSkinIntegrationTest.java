package bms.player.beatoraja.video;

import java.lang.reflect.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import static org.bytedeco.ffmpeg.global.avcodec.*;
import static org.bytedeco.ffmpeg.global.avutil.*;
import com.badlogic.gdx.*;
import com.badlogic.gdx.backends.lwjgl3.*;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.graphics.g2d.*;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.utils.ScissorStack;
import com.badlogic.gdx.utils.BufferUtils;
import bms.model.*;
import bms.player.beatoraja.*;
import bms.player.beatoraja.play.skin.SkinBGA;
import bms.player.beatoraja.play.bga.BGAProcessor;
import bms.player.beatoraja.skin.*;
import bms.player.beatoraja.skin.Skin.SkinObjectRenderer;
import bms.player.beatoraja.skin.text.SkinFontSource;
import bms.player.beatoraja.skin.text.SkinText;
import bms.player.beatoraja.skin.text.SkinTextFont;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.song.archive.SongArchives;
import bms.player.beatoraja.util.Resolution;
import bms.player.beatoraja.util.ShaderManager;

/** Real FFmpeg/GL integration, isolated from MainController, player databases and external skins. */
public final class Lwjgl3BgaSkinIntegrationTest {
    private static final int WIDTH = 640, HEIGHT = 480;
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]).toAbsolutePath();
        Files.createDirectories(output);
        Path fixture = output.resolve("generated-colors.avi");
        generateMovie(fixture, false);
        Path compressed = output.resolve("generated-compressed.avi");
        generateMovie(compressed, true, 96);
        Path narrow = output.resolve("generated-narrow-compressed.avi");
        generateMovie(narrow, true, 66);
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("beatoraja BGA/skin resource integration test");
        config.setWindowedMode(WIDTH, HEIGHT); config.disableAudio(true); config.setForegroundFPS(120);
        Path archived = SongArchives.virtualPath(output.resolve("test movies.zip"), "set/" + narrow.getFileName());
        var test = new Harness(new Path[] {fixture, compressed, narrow, archived}, output, Integer.getInteger("beatoraja.glIntegration.cycles", 8));
        new Lwjgl3Application(bms.player.beatoraja.build.GlTestDiagnostics.wrap("bga-skin", test), config);
        if (test.failure != null) throw new AssertionError("GL integration failed", test.failure);
        check(test.completed, "Integration test must complete all phases");
        System.out.println("Lwjgl3BgaSkinIntegrationTest passed: " + test.cycles
                + " synthetic skin/BGA lifetimes; local and ZIP videos, packed and padded rows, real pixels,"
                + " restart/forward seek/loop, queued-upload disposal, GL ledger and native references");
    }

    static void generateMovie(Path path, boolean compressed) throws Exception {
        generateMovie(path, compressed, compressed ? 80 : 66);
    }

    private static void generateMovie(Path path, boolean compressed, int width) throws Exception {
        var recorder = new FFmpegFrameRecorder(path.toFile(), width, 48);
        recorder.setFormat("avi"); recorder.setVideoCodec(compressed ? AV_CODEC_ID_MPEG4 : AV_CODEC_ID_RAWVIDEO);
        recorder.setPixelFormat(compressed ? AV_PIX_FMT_YUV420P : AV_PIX_FMT_BGR24);
        recorder.setFrameRate(20); recorder.setVideoBitrate(compressed ? 400_000 : 2_000_000);
        try {
            recorder.start();
            var frame = new Frame(width, 48, Frame.DEPTH_UBYTE, 3);
            var pixels = (ByteBuffer) frame.image[0];
            for (int index = 0; index < 24; index++) {
                int channel = index < 8 ? 2 : index < 16 ? 1 : 0; // BGR red -> green -> blue.
                for (int y = 0; y < 48; y++) for (int x = 0; x < width; x++) {
                    int p = y * frame.imageStride + x * 3;
                    for (int c = 0; c < 3; c++) pixels.put(p + c, (byte) (c == channel ? 230 : 15));
                }
                recorder.record(frame);
            }
            recorder.stop();
        } finally { recorder.release(); }
    }


    private static final class Harness extends ApplicationAdapter {
        final Path[] fixtures;
        final Path output;
        final int cycles;
        final ConcurrentLinkedQueue<Runnable> held = new ConcurrentLinkedQueue<>();
        final AtomicBoolean holdUploads = new AtomicBoolean();
        SpriteBatch batch;
        SkinObjectRenderer renderer;
        Ledger ledger;
        Application app;
        Scene scene;
        int cycle, phase, baseline, inputStreamBaseline;
        long movieTime, deadline;
        boolean completed;
        boolean disposed;
        Throwable failure;

        Harness(Path[] fixtures, Path output, int cycles) {
            this.fixtures = fixtures; this.output = output; this.cycles = Math.max(fixtures.length, Math.min(100, cycles));
        }
        @Override public void create() {
            try { initialize(); }
            catch (Throwable e) { failure = e; dispose(); throw new AssertionError(e); }
        }
        private void initialize() throws IOException {
            app = Gdx.app;
            Gdx.app = (Application) Proxy.newProxyInstance(Application.class.getClassLoader(), new Class<?>[] {Application.class},
                    (proxy, method, values) -> {
                        if (method.getName().equals("postRunnable") && holdUploads.get()) { held.add((Runnable) values[0]); return null; }
                        return invoke(method, app, values);
                    });
            ledger = new Ledger();
            batch = new SpriteBatch();
            batch.setProjectionMatrix(new com.badlogic.gdx.math.Matrix4().setToOrtho2D(0, 0, WIDTH, HEIGHT));
            var camera = new OrthographicCamera(); camera.setToOrtho(false, WIDTH, HEIGHT);
            renderer = new SkinObjectRenderer(batch, camera);
            check(ShaderManager.getShader("bilinear") != null, "Bilinear shader compiles on the real GL backend");
            verifyEffects();
            try { verifyGroups(); verifyLayers(); verifyLayersInTarget(); } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            var transparent = new Pixmap(16, 16, Pixmap.Format.RGBA8888);
            Path stillImage = output.resolve("generated-transparent.png");
            try {
                transparent.setColor(0, 0, 0, 0); transparent.fill();
                PixmapIO.writePNG(new com.badlogic.gdx.files.FileHandle(stillImage.toFile()), transparent);
            } finally { transparent.dispose(); }
            writeZipFixture(SongArchives.archivePath(fixtures[3]), fixtures[2], stillImage);
            baseline = ledger.liveCount();
            inputStreamBaseline = inputStreamCount();
            newScene();
        }
        private void writeZipFixture(Path archive, Path movie, Path stillImage) throws IOException {
            try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
                for (Path file : List.of(movie, stillImage)) {
                    zip.putNextEntry(new ZipEntry("set/" + file.getFileName()));
                    Files.copy(file, zip);
                    zip.closeEntry();
                }
                zip.putNextEntry(new ZipEntry("set/synthetic.bms"));
                zip.write("#TITLE Archived BGA fixture\n".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        private void newScene() {
            scene = new Scene();
            try { scene.initialize(fixtures[cycle % fixtures.length], renderer); }
            catch (Exception e) { throw new AssertionError(e); }
            movieTime = 0; phase = 0; deadline = System.nanoTime() + 15_000_000_000L;
        }
        @Override public void render() {
            try { renderChecks(); }
            catch (Throwable e) {
                failure = e;
                try { capture("failure.png"); } catch (Throwable captureFailure) { e.addSuppressed(captureFailure); }
                try { dispose(); } catch (Throwable cleanup) { e.addSuppressed(cleanup); }
                app.exit();
            }
        }
        private void renderChecks() {
            check(System.nanoTime() < deadline, "Timed out: cycle=" + cycle + ", phase=" + phase + ", worker=" + scene.worker.getState());
            Gdx.gl.glClearColor(0, 0, 0, 1); Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            scene.draw(batch, renderer, movieTime);
            check(Gdx.gl.glGetError() == GL20.GL_NO_ERROR, "No GL upload/draw errors");
            check(ScissorStack.peekScissors() == null && !Gdx.gl.glIsEnabled(GL20.GL_SCISSOR_TEST), "Scissor state restored");
            int wanted = switch (phase) { case 0, 3, 5, 7 -> 0; case 1 -> 1; default -> 2; };
            if (phase == 4) {
                if (scene.movie.getFrame(movieTime) == null) {
                    scene.movie.play(0, true); movieTime = 0; next(5);
                }
                return;
            }
            if (phase == 8) {
                if (held.isEmpty()) { movieTime += 100; return; }
                cleanupScene();
                if (++cycle == cycles) { completed = true; Gdx.app.exit(); }
                else newScene();
                return;
            }
            if (!hasColor(80, 85, wanted) || !hasColor(260, 85, wanted)) return;
            check(hasColor(138, 45, wanted) && hasColor(138, 85, wanted) && hasColor(138, 124, wanted),
                    "Right edge has no RGB stride noise: cycle=" + cycle
                    + ", phase=" + phase + ", edge=" + Arrays.toString(pixel(138, 85))
                    + ", center=" + Arrays.toString(pixel(80, 85)));
            verifySkinPixels();
            Texture texture = scene.movie.getFrame(movieTime);
            check(texture != null && texture == scene.movie.getFrame(movieTime), "Multiple regions share the same decoded texture");
            var grabber = (org.bytedeco.javacv.FFmpegFrameGrabber)get(scene.worker, "grabber");
            check(texture.getWidth() == grabber.getImageWidth() && texture.getHeight() == grabber.getImageHeight(),
                    "Buffer alignment must not resize or pad the displayed texture");
            if (phase == 0) {
                verifyVideoSource(fixtures[cycle % fixtures.length]);
                if (cycle == 0 || cycle == cycles - 1) capture("scene-" + cycle + ".png");
            }
            switch (phase) {
                case 0 -> { movieTime = 550; next(1); }
                case 1 -> { movieTime = 950; next(2); }
                case 2 -> { verifyUploadRoute(); scene.bga.prepare(null); scene.bga.prepareBGA(-1); movieTime = 0; next(3); }
                case 3 -> { scene.bga.stop(); next(4); }
                case 5 -> { movieTime = 950; next(6); }
                case 6 -> { movieTime = 1600; next(7); }
                case 7 -> { holdUploads.set(true); movieTime += 550; next(8); }
            }
        }
        /** After the first frame, movies stream through the upload buffers, or keep the Pixmap when those are disabled. */
        private void verifyUploadRoute() {
            boolean buffers = Boolean.parseBoolean(System.getProperty("beatoraja.movieUploadBuffers", "true"));
            check(((Object[]) get(get(scene.movie, "uploadBuffers"), "slots")).length == (buffers ? 2 : 0), "Upload buffers: " + buffers);
            var pixmap = (Pixmap) get(scene.worker, "pixmap");
            check(buffers ? pixmap == null : pixmap.getPixels().isDirect(), "Frames keep to one route: buffers=" + buffers);
        }
        private void verifyVideoSource(Path fixture) {
            boolean archived = SongArchives.isVirtualPath(fixture);
            var converter = get(scene.worker, "converter");
            var converted = (Frame) get(converter, "result");
            // BGRA rows of 80 and 96 pixels fill the 32-byte alignment exactly; 66 pixels need padding.
            int rowBytes = converted.imageWidth * 4;
            check(converted.imageWidth == 66 ? converted.imageStride > rowBytes : converted.imageStride == rowBytes,
                    "Fixture exercises the expected packed or padded rows: " + fixture);
            check(((ByteBuffer) converted.image[0]).isDirect(), "Converted pixels use a direct buffer");
            verifyUploadRoute();
            check(inputStreamCount() == inputStreamBaseline + (archived ? 1 : 0),
                    "Only archived videos use JavaCV's InputStream route: " + fixture);
            long retained = scene.movie.getRetainedMovieBytes();
            try {
                check(retained == (archived ? SongResources.fromPath(fixture).size() : 0),
                        "Only archived videos retain compressed bytes: " + fixture);
            } catch (IOException e) { throw new AssertionError(e); }
            check(SongResources.getMaterializedStatistics().fileCount() == 0, "ZIP video plays without extraction");
        }
        private void next(int phase) { this.phase = phase; deadline = System.nanoTime() + 10_000_000_000L; }
        private void verifyEffects() {
            var pixels = new Pixmap(8, 4, Pixmap.Format.RGBA8888);
            pixels.setColor(Color.RED);
            pixels.fillRectangle(0, 0, 4, 4);
            var atlas = new Texture(pixels);
            pixels.dispose();
            try {
                Gdx.gl.glClearColor(0, 0, 0, 1);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                var source = new TextureRegion(atlas, 0, 0, 4, 4);
                var d = new bms.player.beatoraja.skin.json.JsonSkin.Destination();
                d.mask = "circle";
                d.shader = "invert";
                var normal = batch.getShader();
                batch.begin();
                new SkinEffect(d, null).draw(batch, source, new Rectangle(0,0,100,100), Color.WHITE,0,0,0);
                d.mask = "alpha";
                d.maskSource = "test";
                d.shader = "grayscale";
                new SkinEffect(d, atlas).draw(batch, source, new Rectangle(100,0,100,100), Color.WHITE,0,0,0);
                d.mask = d.maskSource = null;
                d.shader = "blur";
                new SkinEffect(d, null).draw(batch, source, new Rectangle(200,0,100,100), Color.WHITE,0,0,0);
                d.shader = "invert";
                d.composite = "screen";
                new SkinEffect(d, null).draw(batch, source, new Rectangle(200,0,50,100), Color.WHITE,0,0,0);
                check(batch.getShader() == normal && batch.getBlendSrcFunc() == GL20.GL_SRC_ALPHA
                        && batch.getBlendDstFunc() == GL20.GL_ONE_MINUS_SRC_ALPHA, "Effect state restored");
                batch.draw(source,300,0,100,100);
                batch.end();
                int[] center = pixel(50,50), gray = pixel(120,50);
                check(center[0] < 5 && center[1] > 245 && center[2] > 245 && pixel(4,4)[1] < 5, "Circle mask and invert");
                check(gray[0] > 70 && gray[0] < 85 && gray[0] == gray[1] && pixel(180,50)[0] < 5, "Alpha mask and grayscale");
                check(pixel(298,50)[0] > 245, "Blur stays within atlas region");
                check(pixel(225,50)[0] > 245 && pixel(225,50)[1] > 245, "Screen composite");
                check(hasColor(350,50,0), "Following draw uses normal shader");
            } finally {
                if (batch.isDrawing()) batch.end();
                atlas.dispose();
            }
        }
        private void verifyGroups() throws ReflectiveOperationException {
            var pixels = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            pixels.setColor(Color.RED);
            pixels.fill();
            var red = new Texture(pixels);
            pixels.dispose();
            var header = new SkinHeader();
            header.setSourceResolution(Resolution.SD);
            header.setDestinationResolution(Resolution.SD);
            var skin = new Skin(header);
            set(skin, "renderer", renderer);
            var drawObject = Skin.class.getDeclaredMethod("drawObject", SkinObject.class);
            drawObject.setAccessible(true);
            var turned = new SkinGroup(false);
            turned.setDestination(0, 100, 100, 100, 100, 0, 255, 255, 255, 255, 0, 0, 90, 0, 0, 0, new int[0]);
            turned.setScale(new float[] {2}, new float[] {2});
            var clipped = new SkinGroup(true);
            clipped.setDestination(0, 300, 100, 50, 50, 0, 255, 255, 255, 255, 0, 0, 0, 1, 0, 0, new int[0]);
            clipped.setScale(new float[] {2}, new float[] {2});
            var objects = new SkinObject[] {turned, clipped, new SkinImage(new TextureRegion(red)),
                    new SkinImage(new TextureRegion(red)), new SkinImage(new TextureRegion(red))};
            int[][] areas = {{0, 0, 50, 20}, {0, 0, 100, 20}, {500, 300, 20, 20}};
            objects[2].setGroup(turned);
            objects[3].setGroup(clipped);
            for (int i = 0; i < areas.length; i++)
                objects[i + 2].setDestination(0, areas[i][0], areas[i][1], areas[i][2], areas[i][3],
                        0, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, new int[0]);
            try {
                Gdx.gl.glClearColor(0, 0, 0, 1);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                var before = batch.getTransformMatrix().cpy();
                batch.begin();
                for (var object : objects) {
                    object.prepare(0, null);
                    invoke(drawObject, skin, new Object[] {object});
                }
                batch.end();
                check(hasColor(230, 60, 0) && hasColor(230, 140, 0), "Group turns and scales its child");
                check(pixel(110, 110)[0] < 5 && pixel(200, 100)[0] < 5 && pixel(230, 160)[0] < 5, "Only the turned area is drawn");
                check(hasColor(390, 130, 0) && pixel(410, 130)[0] < 5, "Scaled group clips its child");
                check(hasColor(510, 310, 0), "Following object ignores the group transform");
                check(Arrays.equals(before.val, batch.getTransformMatrix().val), "Batch transform restored");
            } finally {
                if (batch.isDrawing()) batch.end();
                for (var object : objects) object.dispose();
                if (red.getTextureObjectHandle() != 0) red.dispose();
            }
        }
        /** Effects on text, nine-slice images and groups, which are drawn through an offscreen image. */
        private void verifyLayers() throws ReflectiveOperationException {
            var pixels = new Pixmap(8, 4, Pixmap.Format.RGBA8888);
            pixels.setColor(Color.RED);
            pixels.fillRectangle(0, 0, 4, 4);
            var half = new Texture(pixels);
            pixels.setColor(Color.BLUE);
            pixels.fill();
            var blue = new Texture(pixels);
            pixels.dispose();
            var red = new TextureRegion(half, 0, 0, 4, 4);
            var header = new SkinHeader();
            header.setSourceResolution(Resolution.SD);
            header.setDestinationResolution(Resolution.SD);
            var skin = new Skin(header);
            set(skin, "renderer", renderer);
            var drawObject = Skin.class.getDeclaredMethod("drawObject", SkinObject.class);
            var closeLayers = Skin.class.getDeclaredMethod("closeLayers", SkinGroup.class);
            drawObject.setAccessible(true);
            closeLayers.setAccessible(true);
            var objects = new ArrayList<SkinObject>();
            var faded = layer(objects, null, 0, 0, 100, 100, 128, 0, "circle", null, "none");
            part(objects, new SkinImage(red), faded, 0, 0, 100, 100);
            part(objects, new SkinImage(new TextureRegion(blue)), faded, 40, 0, 100, 100);
            var turned = layer(objects, null, 100, 0, 100, 100, 255, 90, "alpha", half, "none");
            part(objects, new SkinImage(new TextureRegion(blue)), turned, 0, 0, 100, 100);
            var sliced = part(objects, new SkinImage(new TextureRegion(blue)), null, 200, 0, 100, 100);
            ((SkinImage)sliced).setNinePatch(new int[] {2, 1, 2, 1}, 1, 1);
            sliced.setEffect(effect("roundrect", null, "invert"));
            var outer = layer(objects, null, 300, 0, 100, 100, 255, 0, null, null, "grayscale");
            var inner = layer(objects, outer, 0, 0, 50, 100, 255, 0, null, null, "invert");
            part(objects, new SkinImage(red), inner, 0, 0, 100, 100);
            var clipped = part(objects, new SkinImage(red), outer, 50, 0, 50, 100);
            clipped.setDestinationClip(0, new Rectangle(50, 0, 50, 50));
            var text = new SkinText((bms.player.beatoraja.skin.property.StringProperty) state -> "x") {
                @Override public void prepareFont(String text) {}
                @Override protected void prepareText(String text) {}
                @Override public void draw(Skin.SkinObjectRenderer sprite, float x, float y) {
                    draw(sprite, red, region.x - region.width, region.y - 20, region.width, 40);
                }
                @Override public void dispose() {}
            };
            text.setAlign(2);
            part(objects, text, null, 500, 40, 50, 20);
            text.setEffect(effect(null, null, "invert"));
            part(objects, new SkinImage(red), null, 550, 0, 50, 100);
            try {
                Gdx.gl.glClearColor(0, 0, 0, 1);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                batch.begin();
                for (var object : objects) object.prepare(0, null);
                for (var object : objects) if (!(object instanceof SkinGroup))
                    invoke(drawObject, skin, new Object[] {object});
                invoke(closeLayers, skin, new Object[] {null});
                batch.end();
                int[] over = pixel(60, 50), left = pixel(20, 50);
                check(over[0] < 5 && over[2] > 120 && over[2] < 136, "Group opacity applies once to overlapping children");
                check(left[0] > 120 && left[0] < 136 && pixel(4, 4)[0] < 5 && pixel(96, 96)[2] < 5, "Group mask");
                check(hasColor(150, 25, 2) && pixel(150, 75)[2] < 5, "Mask turns with its group");
                int[] slice = pixel(250, 50);
                check(slice[0] > 245 && slice[1] > 245 && slice[2] < 5 && pixel(201, 1)[0] < 5, "Nine-slice effect");
                int[] nested = pixel(325, 50), plain = pixel(375, 25);
                check(nested[0] > 170 && nested[0] < 188 && nested[0] == nested[2], "Nested layers " + Arrays.toString(nested));
                check(plain[0] > 70 && plain[0] < 85 && pixel(375, 75)[0] < 5, "Clip inside a layer");
                int[] letters = pixel(475, 25);
                check(letters[0] < 5 && letters[1] > 245 && letters[2] > 245, "Text effect reaches outside its destination");
                check(hasColor(575, 50, 0), "Following object uses the screen again");
            } finally {
                if (batch.isDrawing()) batch.end();
                for (var object : objects) object.dispose();
                int live = ledger.liveCount();
                skin.dispose();
                check(ledger.liveCount() < live, "Offscreen images are released with the skin");
                if (half.getTextureObjectHandle() != 0) half.dispose();
                if (blue.getTextureObjectHandle() != 0) blue.dispose();
            }
        }
        /** The settings window previews skins inside a frame buffer. */
        private void verifyLayersInTarget() throws ReflectiveOperationException {
            var target = new SkinRenderTarget();
            var buffer = new com.badlogic.gdx.graphics.glutils.FrameBuffer(Pixmap.Format.RGBA8888,
                    Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight(), false);
            try (var ignored = target.begin()) {
                target.bind(buffer);
                verifyLayers();
            } finally {
                buffer.dispose();
            }
        }
        private static SkinEffect effect(String mask, Texture alpha, String shader) {
            var d = new bms.player.beatoraja.skin.json.JsonSkin.Destination();
            d.mask = mask;
            d.maskSource = alpha == null ? null : "test";
            d.shader = shader;
            return new SkinEffect(d, alpha);
        }
        private static SkinGroup layer(List<SkinObject> objects, SkinGroup parent, int x, int y, int w, int h, int a, int angle,
                String mask, Texture alpha, String shader) {
            var group = new SkinGroup(false);
            group.setDestination(0, x, y, w, h, 0, a, 255, 255, 255, 0, 0, angle, 0, 0, 0, new int[0]);
            group.setGroup(parent);
            group.setEffect(effect(mask, alpha, shader));
            objects.add(group);
            return group;
        }
        private static SkinObject part(List<SkinObject> objects, SkinObject object, SkinGroup group, int x, int y, int w, int h) {
            object.setDestination(0, x, y, w, h, 0, 255, 255, 255, 255, 0, 0, 0, 0, 0, 0, new int[0]);
            object.setGroup(group);
            objects.add(object);
            return object;
        }
        private void verifySkinPixels() {
            check(pixel(15, 290)[0] < 10, "Outside destination clip stays black");
            check(pixel(50, 290)[0] > 230, "Destination clip interior visible");
            check(pixel(145, 290)[0] < 10, "Destination clip right edge respected");
            check(pixel(190, 290)[0] > 230, "Pop restores unrestricted drawing");
            check(hasColor(325, 290, 0) && hasColor(375, 290, 2), "Bilinear shader receives texture dimensions");
            int[] movie = pixel(430, 300);
            check(movie[0] > 225 && Math.abs(movie[1] - 0x20) < 12 && Math.abs(movie[2] - 0x10) < 12,
                    "Movie shader swaps BGRA and ignores alpha: " + Arrays.toString(movie));
            check(nonBlack(20, 370, 180, 40) > 30, "Latin/Japanese/supplementary font pixels visible");
            check(nonBlack(300, 370, 180, 40) > 30, "Cached font layout pixels visible");
            int maxGreen = 0, maxRed = 0;
            for (int y = 370; y < 410; y += 2) for (int x = 300; x < 480; x += 2) {
                int[] p = pixel(x, y); maxRed = Math.max(maxRed, p[0]); maxGreen = Math.max(maxGreen, p[1]);
            }
            check(maxGreen > 90 && maxGreen < 170 && maxRed < 20, "Cached glyph tint/alpha reaches real framebuffer");
        }
        private void drainFontRetirement() {
            try {
                var drain = bms.player.beatoraja.skin.text.FontRenderRetirement.class.getDeclaredMethod("drain");
                drain.setAccessible(true);
                drain.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        private void cleanupScene() {
            int[] textures = ledger.textureNames();
            scene.skin.dispose(); scene.skin.dispose();
            scene.bga.dispose(); scene.bga.dispose();
            scene.movie.dispose();
            try { scene.worker.join(5000); } catch (InterruptedException e) { throw new AssertionError(e); }
            check(!scene.worker.isAlive(), "Movie worker exits on transition");
            check(get(scene.worker, "grabber") == null && get(scene.worker, "pixmap") == null
                    && get(scene.worker, "movieBytes") == null
                    && get(scene.worker, "converter") == null,
                    "Native grabber/Pixmap and compressed buffers released");
            // フォント資源は描画の区切りで解放される。その区切りを先に通してから確かめる(増分生成のページもここで解放される)。
            // Font resources retire at a renderer boundary; pass that boundary first (incremental pages are freed here too).
            drainFontRetirement();
            check(!scene.fontPixmaps.isEmpty(), "Incremental SkinTextFont exposes its atlas pages");
            for (Pixmap p : scene.fontPixmaps) check(p.isDisposed(), "Font atlas backing pixmap freed");
            check(scene.imagePixmap.isDisposed(), "BGA image-cache backing Pixmap freed");
            check(!scene.fontSource.isAvailable(), "Shared font source released by skin owner");
            check(scene.movie.getRetainedMovieBytes() == 0 && scene.movie.getFrame(0) == null, "Disposed movie is inactive");
            check(inputStreamCount() == inputStreamBaseline, "JavaCV's static input-stream registry returns to baseline");
            holdUploads.set(false);
            Runnable upload;
            while ((upload = held.poll()) != null) upload.run();
            for (int texture : textures) check(!Gdx.gl.glIsTexture(texture), "Deleted texture no longer exists in GL: " + texture);
            check(ledger.liveCount() == baseline, "Transition leaks GL objects: " + ledger.live);
            check(Gdx.gl.glGetError() == GL20.GL_NO_ERROR, "Queued upload after disposal is harmless");
            System.out.println("GL transition verified : cycle=" + cycle + ", liveObjects=" + ledger.liveCount());
        }
        private boolean hasColor(int x, int y, int channel) {
            int[] p = pixel(x, y);
            return p[channel] > 170 && p[(channel + 1) % 3] < 70 && p[(channel + 2) % 3] < 70;
        }
        private int[] pixel(int x, int y) {
            var p = BufferUtils.newByteBuffer(4);
            Gdx.gl.glReadPixels(x * Gdx.graphics.getBackBufferWidth() / WIDTH,
                    y * Gdx.graphics.getBackBufferHeight() / HEIGHT, 1, 1, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, p);
            return new int[] {p.get(0) & 255, p.get(1) & 255, p.get(2) & 255};
        }
        private int nonBlack(int x, int y, int width, int height) {
            int count = 0;
            for (int py = y; py < y + height; py += 2) for (int px = x; px < x + width; px += 2) {
                int[] p = pixel(px, py); if (p[0] + p[1] + p[2] > 100) count++;
            }
            return count;
        }
        private void capture(String name) {
            var p = Pixmap.createFromFrameBuffer(0, 0, Gdx.graphics.getBackBufferWidth(), Gdx.graphics.getBackBufferHeight());
            try { PixmapIO.writePNG(new com.badlogic.gdx.files.FileHandle(output.resolve(name).toFile()), p, -1, true); }
            finally { p.dispose(); }
        }
        @Override public void dispose() {
            if (disposed) return;
            disposed = true;
            try {
                if (scene != null) {
                    if (scene.skin != null) scene.skin.dispose();
                    if (scene.bga != null) scene.bga.dispose();
                    if (scene.worker != null) {
                        try { scene.worker.join(5000); } catch (InterruptedException e) { throw new AssertionError(e); }
                        check(!scene.worker.isAlive(), "Failure cleanup also stops movie worker");
                    }
                }
                holdUploads.set(false);
                Runnable runnable; while ((runnable = held.poll()) != null) runnable.run();
                if (batch != null) batch.dispose();
                ShaderManager.dispose();
                if (completed) check(ledger.liveCount() == 0, "Final test-owned GL objects all released: " + ledger.live);
            } finally { if (ledger != null) ledger.close(); Gdx.app = app; }
        }
    }

    static final class Scene {
        Skin skin;
        BGAProcessor bga;
        FFmpegProcessor movie;
        Thread worker;
        SkinFontSource fontSource;
        final List<Pixmap> fontPixmaps = new ArrayList<>();
        Pixmap imagePixmap;
        SkinTextFont text;
        SkinText.CachedTextLayout cached;
        final SkinBGA first = new SkinBGA(Config.BGAEXPAND_FULL), second = new SkinBGA(Config.BGAEXPAND_FULL);
        SkinImage clipped;
        Texture white;
        Texture bilinearPattern;
        Texture transparentMovieFrame;
        Method drawObject;
        void initialize(Path fixture, SkinObjectRenderer renderer) throws Exception {
            var config = new Config(); config.setFrameskip(1);
            bga = new BGAProcessor(config, new PlayerConfig());
            var model = new BMSModel(); model.setBgaList(new String[] {fixture.getFileName().toString(), "generated-transparent.png"});
            var line = new TimeLine(0, 0, Mode.BEAT_7K.key); line.setBGA(0); line.setLayer(1);
            model.setAllTimeLine(new TimeLine[] {line});
            bga.setModel(model, SongResources.fromPath(fixture.resolveSibling("synthetic.bms")));
            bga.prepare(null);
            bga.prepareBGA(-1);
            imagePixmap = ((Pixmap[]) get(get(bga, "cache"), "bgamap"))[1];
            check(imagePixmap != null && !imagePixmap.isDisposed(), "Production image cache owns a native Pixmap");
            movie = (FFmpegProcessor) ((VideoProcessor[]) get(bga, "movies"))[0];
            check(movie != null, "Fixture loaded by production BGA resource path");
            worker = (Thread) get(movie, "movieseek");
            var header = new SkinHeader(); header.setSourceResolution(Resolution.SD); header.setDestinationResolution(Resolution.SD);
            skin = new Skin(header);
            set(skin, "renderer", renderer);
            drawObject = Skin.class.getDeclaredMethod("drawObject", SkinObject.class); drawObject.setAccessible(true);
            fontSource = new SkinFontSource("font/VL-Gothic-Regular.ttf", new String[0]); skin.addResource(fontSource);
            text = new SkinTextFont(fontSource, 0, 28, 1, state -> "AB\u3042\uD83D\uDE00");
            text.setDestination(0, 20, 370, 200, 28, 0, 255, 255, 255, 255, 1, 0, 0, 0, 0, 0, new int[0]);
            text.prepareFont("AB\u3042\uD83D\uDE00"); skin.add(text); text.prepare(0, null);
            BitmapFont font = (BitmapFont) get(text, "font");
            Object packer = get(font.getData(), "packer");
            if (packer instanceof PixmapPacker p) for (var page : p.getPages()) fontPixmaps.add(page.getPixmap());
            text.setText("AB\u3042\uD83D\uDE00"); cached = text.createCachedTextLayout(text.getText());
            var pixmap = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            try { pixmap.setColor(Color.WHITE); pixmap.fill(); white = new Texture(pixmap); }
            finally { pixmap.dispose(); }
            var pattern = new Pixmap(4, 4, Pixmap.Format.RGBA8888);
            try {
                pattern.setColor(Color.RED); pattern.fill();
                pattern.setColor(Color.BLUE); pattern.fillRectangle(2, 0, 2, 4);
                bilinearPattern = new Texture(pattern); skin.addResource(bilinearPattern);
            } finally { pattern.dispose(); }
            // A decoded frame with an alpha channel: BGRA bytes for red, fully transparent.
            var movieFrame = new Pixmap(4, 4, Pixmap.Format.RGBA8888);
            try {
                var pixels = movieFrame.getPixels();
                for (int i = 0; i < 16; i++) pixels.putInt(i * 4, 0x1020F000);
                transparentMovieFrame = new Texture(movieFrame); skin.addResource(transparentMovieFrame);
            } finally { movieFrame.dispose(); }
            clipped = new SkinImage(new TextureRegion(white)); skin.add(clipped); skin.addResource(white);
            clipped.setDestination(0, 0, 270, 160, 60, 0, 255, 255, 255, 255, 1, 0, 0, 0, 0, 0, new int[0]);
            clipped.setDestinationClip(0, new Rectangle(30, 270, 100, 60)); clipped.prepare(0, null);
            first.color.set(Color.WHITE); first.region.set(20, 40, 120, 90);
            second.color.set(Color.WHITE); second.region.set(200, 40, 120, 90);
        }
        void draw(SpriteBatch batch, SkinObjectRenderer renderer, long time) {
            batch.begin();
            try {
                bga.prepareBGA(time); bga.drawBGA(first, renderer, first.region); bga.drawBGA(second, renderer, second.region);
                renderer.setType(SkinObjectRenderer.TYPE_NORMAL); renderer.setColor(Color.WHITE);
                invoke(drawObject, skin, new Object[] {clipped});
                check(renderer.pushClip(180, 270, 50, 60), "Outer nested scissor");
                check(renderer.pushClip(200, 280, 10, 10), "Inner nested scissor");
                renderer.popClip(); renderer.draw(white, 180, 270, 50, 60); renderer.popClip();
                renderer.setType(SkinObjectRenderer.TYPE_BILINEAR); renderer.draw(bilinearPattern, 320, 270, 60, 60);
                renderer.setType(SkinObjectRenderer.TYPE_FFMPEG); renderer.draw(transparentMovieFrame, 400, 270, 60, 60);
                text.draw(renderer);
                text.color.set(0, 1, 0, .5f);
                check(text.drawCachedTextLayout(renderer, cached, 280, 0), "Production cached layout still valid");
                text.color.set(Color.WHITE);
            } finally { batch.end(); }
        }
    }

    /** Forwarding real GL, not a mock. GL names can be reused, so track live ownership rather than historic IDs. */
    static final class Ledger implements AutoCloseable {
        final GL20 original = Gdx.gl, original20 = Gdx.gl20;
        final Set<String> live = new HashSet<>();
        Ledger() {
            GL20 forwarded = (GL20) Proxy.newProxyInstance(GL20.class.getClassLoader(), new Class<?>[] {GL20.class},
                    (proxy, method, args) -> {
                        String name = method.getName();
                        String kind = switch (name) {
                            case "glGenTexture", "glDeleteTexture" -> "texture";
                            case "glGenBuffer", "glDeleteBuffer" -> "buffer";
                            case "glCreateProgram", "glDeleteProgram" -> "program";
                            case "glCreateShader", "glDeleteShader" -> "shader";
                            case "glGenFramebuffer", "glDeleteFramebuffer" -> "framebuffer";
                            case "glGenRenderbuffer", "glDeleteRenderbuffer" -> "renderbuffer";
                            default -> null;
                        };
                        if (kind != null && name.startsWith("glDelete") && args.length == 1 && args[0] instanceof Integer id && id > 0)
                            check(live.remove(kind + id), "Duplicate/unowned GL delete: " + kind + id);
                        Object result = invoke(method, original, args);
                        if (kind != null && (name.startsWith("glGen") || name.startsWith("glCreate")) && result instanceof Integer id && id > 0)
                            check(live.add(kind + id), "Duplicate live GL name: " + kind + id);
                        return result;
                    });
            Gdx.gl = forwarded; Gdx.gl20 = forwarded;
        }
        int liveCount() { return live.size(); }
        int[] textureNames() {
            return live.stream().filter(s -> s.startsWith("texture")).mapToInt(s -> Integer.parseInt(s.substring(7))).toArray();
        }
        @Override public void close() { Gdx.gl = original; Gdx.gl20 = original20; }
    }
    static Object get(Object target, String name) {
        try { var f = target.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(target); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    static int inputStreamCount() {
        try {
            var f = org.bytedeco.javacv.FFmpegFrameGrabber.class.getDeclaredField("inputStreams");
            f.setAccessible(true);
            return ((Map<?, ?>) f.get(null)).size();
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void set(Object target, String name, Object value) throws ReflectiveOperationException {
        var f = target.getClass().getDeclaredField(name); f.setAccessible(true); f.set(target, value);
    }
    private static Object invoke(Method method, Object target, Object[] args) {
        try { return method.invoke(target, args); }
        catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            if (e.getCause() instanceof Error error) throw error;
            throw new AssertionError(e.getCause());
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

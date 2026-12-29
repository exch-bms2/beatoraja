package bms.player.beatoraja.video;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.utils.BufferUtils;
import org.bytedeco.javacv.Frame;

/**
 * Real GL: a second thread keeps writing frames while the render thread uploads, changes sizes and disposes at arbitrary
 * moments. Every uploaded frame must be complete, never older than the previous one, and leave no GL state behind.
 */
public final class Lwjgl3MovieUploadBuffersTest {

    public static void main(String[] args) {
        var config = new Lwjgl3ApplicationConfiguration();
        config.setInitialVisible(false); config.setWindowedMode(320, 240); config.disableAudio(true); config.useVsync(false);
        var failure = new Throwable[1];
        new Lwjgl3Application(new ApplicationAdapter() {
            @Override public void create() {
                try { run(); } catch (Throwable e) { failure[0] = e; } finally { Gdx.app.exit(); }
            }
        }, config);
        if (failure[0] != null) throw new AssertionError("Movie upload buffers", failure[0]);
        System.out.println("Lwjgl3MovieUploadBuffersTest passed (concurrent write/upload, order, resize, disposal while writing, GL state)");
    }

    private static void run() throws Exception {
        int framebuffer = Gdx.gl.glGenFramebuffer();
        var random = new Random(5);
        int uploads = 0, refused = 0;
        for (int round = 0; round < 60; round++) {
            var buffers = new MovieUploadBuffers();
            int[][] sizes = {{66 + random.nextInt(40), 48}, {640, 360}, {1280, 720}};
            for (int s = 0; s < 1 + round % 3; s++) {
                int width = sizes[(round + s) % 3][0], height = sizes[(round + s) % 3][1];
                check(buffers.prepare(width, height) && buffers.prepare(width, height), "Buffers are available and reused");
                var texture = new Texture(width, height, Pixmap.Format.RGBA8888);
                var stop = new AtomicBoolean(); var written = new AtomicInteger(); var error = new Throwable[1];
                boolean padded = round % 2 == 0;
                Thread writer = new Thread(() -> {
                    try {
                        var frame = frame(width, height, padded);
                        for (int value = 1; !stop.get() && value < 250; ) {
                            fill(frame, value);
                            if (buffers.write(frame)) written.set(value++);
                            else Thread.onSpinWait();
                        }
                    } catch (Throwable e) { error[0] = e; }
                });
                writer.start();
                int last = 0;
                long until = System.nanoTime() + 5_000_000L + random.nextInt(20_000_000);
                while (System.nanoTime() < until || last == 0) {
                    check(error[0] == null, "Writer: " + error[0]);
                    if (!buffers.upload(texture)) { refused++; continue; }
                    int value = uniformValue(framebuffer, texture, width, height);
                    check(value >= last && value > 0, "Frames never go back: " + last + " -> " + value);
                    last = value; uploads++;
                }
                // The writer is still running here: resizing or disposing must wait for the copy, then refuse later frames.
                if (s == round % 3) buffers.dispose(); else check(buffers.prepare(width + 2, height), "Resize while writing");
                stop.set(true); writer.join(5000);
                check(!writer.isAlive() && error[0] == null, "Writer ends normally: " + error[0]);
                check(!buffers.write(frame(width, height, false)), "Frames of the old size are refused");
                check(!buffers.upload(texture), "Nothing is left to upload");
                texture.dispose();
            }
            buffers.dispose();
            check(!buffers.prepare(64, 64), "Disposed buffers stay unusable");
        }
        // A leftover pixel buffer binding would make this ordinary upload read from the buffer instead of the Pixmap.
        var pixmap = new Pixmap(8, 8, Pixmap.Format.RGBA8888); pixmap.setColor(0x336699ff); pixmap.fill();
        var plain = new Texture(pixmap); pixmap.dispose();
        check(pixel(framebuffer, plain, 4, 4) == 0x336699ff, "Ordinary textures upload normally afterwards");
        plain.dispose();
        Gdx.gl.glDeleteFramebuffer(framebuffer);
        check(Gdx.gl.glGetError() == GL20.GL_NO_ERROR, "No GL errors");
        check(uploads > 200, "Enough uploads to be meaningful: " + uploads);
        System.out.println("uploads=" + uploads + ", polls without a new frame=" + refused);
    }

    private static Frame frame(int width, int height, boolean padded) {
        var frame = new Frame();
        frame.imageWidth = width; frame.imageHeight = height; frame.imageChannels = 4; frame.imageDepth = Frame.DEPTH_UBYTE;
        frame.imageStride = width * 4 + (padded ? 24 : 0);
        frame.image = new Buffer[] {ByteBuffer.allocateDirect(frame.imageStride * height).order(ByteOrder.nativeOrder())};
        return frame;
    }

    /** Every pixel holds the same value; the padding holds another one that must never reach the texture. */
    private static void fill(Frame frame, int value) {
        var bytes = (ByteBuffer) frame.image[0];
        int pixel = value * 0x01010101, row = frame.imageWidth * 4;
        for (int y = 0; y < frame.imageHeight; y++) {
            for (int x = 0; x < frame.imageStride; x += 4) bytes.putInt(y * frame.imageStride + x, x < row ? pixel : -1);
        }
    }

    private static int uniformValue(int framebuffer, Texture texture, int width, int height) {
        int first = pixel(framebuffer, texture, 0, 0);
        for (int[] p : new int[][] {{width - 1, 0}, {width / 2, height / 2}, {0, height - 1}, {width - 1, height - 1}, {width - 1, height / 3}}) {
            int other = pixel(framebuffer, texture, p[0], p[1]);
            check(other == first, "Mixed frames: " + Integer.toHexString(first) + " and " + Integer.toHexString(other));
        }
        check(first == (first & 255) * 0x01010101, "Whole pixels: " + Integer.toHexString(first));
        return first & 255;
    }

    private static int pixel(int framebuffer, Texture texture, int x, int y) {
        Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, framebuffer);
        Gdx.gl.glFramebufferTexture2D(GL20.GL_FRAMEBUFFER, GL20.GL_COLOR_ATTACHMENT0, GL20.GL_TEXTURE_2D, texture.getTextureObjectHandle(), 0);
        var p = BufferUtils.newByteBuffer(4);
        Gdx.gl.glReadPixels(x, y, 1, 1, GL20.GL_RGBA, GL20.GL_UNSIGNED_BYTE, p);
        Gdx.gl.glBindFramebuffer(GL20.GL_FRAMEBUFFER, 0);
        return p.order(ByteOrder.BIG_ENDIAN).getInt(0);
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

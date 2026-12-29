package bms.player.beatoraja.video;

import java.nio.Buffer;
import org.bytedeco.javacpp.DoublePointer;
import org.bytedeco.ffmpeg.avutil.AVFrame;
import org.bytedeco.ffmpeg.swscale.SwsContext;
import org.bytedeco.javacv.Frame;
import static org.bytedeco.ffmpeg.global.avutil.*;
import static org.bytedeco.ffmpeg.global.swscale.*;

/**
 * Worker-owned, aligned 32-bit BGRA conversion. Input AVFrames are borrowed until the next grab.
 *
 * <p>The colors are the same as with BGR24, but GL drivers keep textures in 32 bits and have to widen 24-bit uploads on
 * the render thread. The fourth byte is only meaningful for sources with alpha, which movies ignore: glsl/ffmpeg.frag
 * draws every pixel opaque.</p>
 */
final class BgrFrameConverter implements AutoCloseable {
    static final int BYTES_PER_PIXEL = 4;
    private AVFrame destination;
    private SwsContext context;
    private final Frame result = new Frame();
    private boolean closed;

    Frame convert(Frame source) {
        if (closed) throw new IllegalStateException("Converter closed");
        if (source == null || !(source.opaque instanceof AVFrame raw) || raw.isNull())
            throw new IllegalArgumentException("Decoded AVFrame required");
        int width = raw.width(), height = raw.height(), format = raw.format();
        if (width <= 0 || height <= 0 || format < 0 || (long)width * height > Integer.MAX_VALUE / BYTES_PER_PIXEL)
            throw new IllegalArgumentException("Invalid/oversized decoded image");
        if (destination == null || destination.width() != width || destination.height() != height) {
            freeImage();
            destination = av_frame_alloc();
            if (destination == null || destination.isNull()) throw new IllegalStateException("Cannot allocate output AVFrame");
            destination.width(width).height(height).format(AV_PIX_FMT_BGRA);
            if (av_frame_get_buffer(destination, 32) < 0) throw new IllegalStateException("Cannot allocate aligned output image");
            long capacity = (long)destination.linesize(0) * height;
            if (capacity <= 0 || capacity > Integer.MAX_VALUE) throw new IllegalArgumentException("Oversized output stride");
            result.image = new Buffer[] {destination.data(0).capacity(capacity).asByteBuffer()};
            result.imageWidth = width; result.imageHeight = height; result.imageDepth = Frame.DEPTH_UBYTE;
            result.imageChannels = BYTES_PER_PIXEL; result.imageStride = destination.linesize(0); result.opaque = destination;
        }
        // Preserve the existing SWS_BILINEAR policy without decoder scaling or CPU flag overrides.
        context = sws_getCachedContext(context, width, height, format, width, height, AV_PIX_FMT_BGRA,
                SWS_BILINEAR, null, null, (DoublePointer)null);
        if (context == null || context.isNull()) throw new IllegalStateException("Cannot create color conversion context");
        if (sws_scale(context, raw.data(), raw.linesize(), 0, height, destination.data(), destination.linesize()) != height)
            throw new IllegalStateException("Incomplete converted image");
        result.timestamp = source.timestamp; result.keyFrame = source.keyFrame;
        return result;
    }

    private void freeImage() {
        result.image = null; result.opaque = null;
        if (destination != null) { av_frame_free(destination); destination = null; }
    }
    @Override public void close() {
        if (closed) return; closed = true;
        try { if (context != null) { sws_freeContext(context); context = null; } }
        finally { freeImage(); }
    }
}

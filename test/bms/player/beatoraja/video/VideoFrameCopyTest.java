package bms.player.beatoraja.video;

import java.nio.file.Path;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.GdxNativesLoader;
import org.bytedeco.javacv.Frame;
import static org.bytedeco.ffmpeg.global.avutil.*;
import bms.player.beatoraja.song.SongResources;

/** Padded decoded frames pass through the production converter and copy without OpenGL. */
public final class VideoFrameCopyTest {
    public static void main(String[] args) throws Exception {
        GdxNativesLoader.load();
        var processor = new FFmpegProcessor(1);
        var worker = processor.new MovieSeekThread(SongResources.fromPath(Path.of("unused.avi")));
        var copy = worker.getClass().getDeclaredMethod("copyFrameToPixmap", Frame.class, Pixmap.class);
        copy.setAccessible(true);
        var prepare = worker.getClass().getDeclaredMethod("preparePixmapForDraw", Pixmap.class);
        prepare.setAccessible(true);
        try (var converter = new BgrFrameConverter()) {
            for (int channels : new int[] {3, 4}) {
                var raw = av_frame_alloc();
                check(raw != null && !raw.isNull(), "Allocate decoded frame");
                raw.width(66).height(7).format(channels == 3 ? AV_PIX_FMT_BGR24 : AV_PIX_FMT_BGRA);
                var pixmap = new Pixmap(66, 7, Pixmap.Format.RGB888);
                try {
                    check(av_frame_get_buffer(raw, 32) >= 0, "Allocate padded decoded image");
                    var frame = new Frame();
                    frame.opaque = raw;
                    var bytes = raw.data(0).capacity((long) raw.linesize(0) * raw.height()).asByteBuffer();
                    for (int i = 0; i < bytes.capacity(); i++) bytes.put(i, (byte) 0xee);
                    for (int y = 0; y < raw.height(); y++) for (int x = 0; x < raw.width(); x++) {
                        int p = y * raw.linesize(0) + x * channels;
                        bytes.put(p, (byte) x); bytes.put(p + 1, (byte) y); bytes.put(p + 2, (byte) 123);
                    }
                    for (int repeat = 0; repeat < 5; repeat++) {
                        // Production always converts decoded frames to aligned BGR24 before copying.
                        Frame converted = converter.convert(frame);
                        check(converted.imageChannels == 3 && converted.imageStride > 66 * 3, "Padded BGR24 output");
                        copy.invoke(worker, converted, pixmap);
                        pixmap.getPixels().position(13);
                        prepare.invoke(worker, pixmap);
                        var pixels = pixmap.getPixels();
                        check(pixels.position() == 0 && pixels.remaining() == 66 * 7 * 3, "Upload bounds reset on every copy");
                        for (int y = 0; y < 7; y++) for (int x = 0; x < 66; x++) {
                            int p = (y * 66 + x) * 3;
                            check((pixels.get(p) & 255) == x && (pixels.get(p + 1) & 255) == y
                                    && (pixels.get(p + 2) & 255) == 123, "No stride/padding bleed at " + x + "," + y);
                        }
                    }
                } finally { pixmap.dispose(); av_frame_free(raw); }
            }
        } finally { processor.dispose(); }
        System.out.println("VideoFrameCopyTest passed (padded BGR/BGRA conversion, repeated upload bounds)");
    }
    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}

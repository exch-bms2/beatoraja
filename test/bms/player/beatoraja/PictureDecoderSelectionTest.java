package bms.player.beatoraja;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.utils.GdxNativesLoader;

/**
 * 拡張子と中身が違う画像や壊れた画像で、ネイティブデコーダーがプロセスを落としたり止まったりしないことを確かめる。
 *
 * Pictures with a wrong extension or damaged data must not reach the native decoder, which can abort the process or
 * never return. A regression here kills this test's JVM or hits its time limit.
 */
public final class PictureDecoderSelectionTest {

	private static final int WIDTH = 300;
	private static final int HEIGHT = 80;
	private static final long TIME_LIMIT_MILLIS = 60_000;

	private PictureDecoderSelectionTest() {
	}

	public static void main(String[] args) throws Exception {
		Gdx.files = new Lwjgl3Files();
		GdxNativesLoader.load();
		Path dir = Files.createTempDirectory("picture-decoder");
		try {
			selection();
			intactPicturesLoad(dir);
			damagedPicturesReturn(dir);
		} finally {
			try (var files = Files.list(dir)) {
				for (Path file : files.toList()) Files.deleteIfExists(file);
			}
			Files.deleteIfExists(dir);
		}
		System.out.println("PictureDecoderSelectionTest passed");
	}

	private static void selection() throws Exception {
		byte[] png = encode("png");
		check(PixmapResourcePool.isSafeForNativeDecoder(png), "An intact PNG uses the native decoder");
		check(PixmapResourcePool.isSafeForNativeDecoder(Arrays.copyOf(png, png.length + 10)), "Data after IEND is ignored");
		check(PixmapResourcePool.isSafeForNativeDecoder(encode("bmp")), "A BMP uses the native decoder");
		check(PixmapResourcePool.isSafeForNativeDecoder(new byte[0]), "An empty file is no JPEG or PNG");
		for (int length : new int[] { 8, 20, 40, png.length / 2, png.length - 1 }) {
			check(!PixmapResourcePool.isSafeForNativeDecoder(Arrays.copyOf(png, length)), "A PNG cut to " + length + " bytes is damaged");
		}
		byte[] changed = png.clone();
		changed[png.length / 2] ^= 1;
		check(!PixmapResourcePool.isSafeForNativeDecoder(changed), "A PNG with one changed bit is damaged");
		byte[] badLength = png.clone();
		badLength[8] = (byte) 0xff;
		check(!PixmapResourcePool.isSafeForNativeDecoder(badLength), "A negative chunk length is damaged");

		byte[] jpeg = jpeg(false);
		check(!PixmapResourcePool.isSafeForNativeDecoder(jpeg), "A JPEG never uses the native decoder");
		byte[] filled = new byte[jpeg.length + 1];
		filled[0] = (byte) 0xff;
		System.arraycopy(jpeg, 0, filled, 1, jpeg.length);
		check(!PixmapResourcePool.isSafeForNativeDecoder(filled), "Fill bytes before SOI do not hide a JPEG");
	}

	private static void intactPicturesLoad(Path dir) throws Exception {
		loads(dir, "a.png", encode("png"));
		loads(dir, "a.bmp", encode("bmp"));
		loads(dir, "a.gif", encode("gif"));
		loads(dir, "a.jpg", jpeg(false));
		loads(dir, "jpeg-as.png", jpeg(false));
		loads(dir, "jpeg-as.BMP", jpeg(true));
		loads(dir, "png-as.bmp", encode("png"));
	}

	private static void loads(Path dir, String name, byte[] data) throws Exception {
		Pixmap pixmap = PixmapResourcePool.loadPicture(Files.write(dir.resolve(name), data).toString());
		check(pixmap != null && pixmap.getWidth() == WIDTH && pixmap.getHeight() == HEIGHT, name + " loads");
		pixmap.dispose();
	}

	/** 読めなくてもよいが、必ず戻ること / They may be unreadable, but loading must return */
	private static void damagedPicturesReturn(Path dir) throws Exception {
		Thread loader = new Thread(() -> {
			try {
				Random random = new Random(1);
				byte[][] sources = { jpeg(false), jpeg(true), encode("png") };
				Path file = dir.resolve("damaged.png");
				for (byte[] source : sources) {
					for (int i = 0; i < 100; i++) {
						byte[] data = source.clone();
						for (int j = 0; j <= i % 4; j++) data[40 + random.nextInt(data.length - 40)] = (byte) random.nextInt(256);
						Files.write(file, data);
						Pixmap pixmap = PixmapResourcePool.loadPicture(file.toString());
						if (pixmap != null) pixmap.dispose();
					}
				}
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		}, "damaged pictures");
		Throwable[] failure = new Throwable[1];
		loader.setUncaughtExceptionHandler((thread, e) -> failure[0] = e);
		loader.setDaemon(true);
		loader.start();
		loader.join(TIME_LIMIT_MILLIS);
		check(!loader.isAlive(), "Loading damaged pictures returns");
		if (failure[0] != null) throw new AssertionError("Loading damaged pictures failed", failure[0]);
	}

	private static BufferedImage picture() {
		BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		Random random = new Random(2);
		for (int i = 0; i < 60; i++) {
			graphics.setColor(new Color(random.nextInt(0xffffff)));
			graphics.fillOval(random.nextInt(WIDTH), random.nextInt(HEIGHT), 1 + random.nextInt(99), 1 + random.nextInt(50));
		}
		graphics.dispose();
		return image;
	}

	private static byte[] encode(String format) throws Exception {
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		check(ImageIO.write(picture(), format, output), format + " can be written");
		return output.toByteArray();
	}

	private static byte[] jpeg(boolean progressive) throws Exception {
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ImageWriteParam param = writer.getDefaultWriteParam();
		if (progressive) param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
		ByteArrayOutputStream output = new ByteArrayOutputStream();
		try (var stream = ImageIO.createImageOutputStream(output)) {
			writer.setOutput(stream);
			writer.write(null, new IIOImage(picture(), null, null), param);
		} finally {
			writer.dispose();
		}
		return output.toByteArray();
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

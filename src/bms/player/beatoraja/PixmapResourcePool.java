package bms.player.beatoraja;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.utils.BufferUtils;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Frame;
import org.bytedeco.javacv.Java2DFrameConverter;

import bms.player.beatoraja.song.SongResource;
import bms.player.beatoraja.song.SongResources;
import bms.player.beatoraja.util.ResourcePool;

/**
 * Pixmapリソースプール
 * 
 * @author exch
 */
public class PixmapResourcePool extends ResourcePool<String, PixmapResourcePool.PixmapResource> {

	private static final byte[] PNG_SIGNATURE = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n' };
	private static final int PNG_IEND = 0x49454e44;

	/** Point-in-time estimate for native Pixmap memory retained by this pool. */
	public record MemoryStatistics(int pixmapCount, long estimatedNativeBytes, int songResourceCount) {
	}

	public static final class PixmapResource {
		private final Pixmap pixmap;
		private final int frameCount;
		private final int frameWidth;
		private final int frameHeight;
		private final int columns;
		private final int rows;

		public PixmapResource(Pixmap pixmap) {
			this(pixmap, 1, pixmap.getWidth(), pixmap.getHeight(), 1, 1);
		}

		public PixmapResource(Pixmap pixmap, int frameCount, int frameWidth, int frameHeight, int columns, int rows) {
			this.pixmap = pixmap;
			this.frameCount = frameCount;
			this.frameWidth = frameWidth;
			this.frameHeight = frameHeight;
			this.columns = columns;
			this.rows = rows;
		}

		public Pixmap getPixmap() {
			return pixmap;
		}

		public int getFrameCount() {
			return frameCount;
		}

		public int getFrameWidth() {
			return frameWidth;
		}

		public int getFrameHeight() {
			return frameHeight;
		}

		public int getColumns() {
			return columns;
		}

		public int getRows() {
			return rows;
		}

		public void dispose() {
			pixmap.dispose();
		}
	}

	public PixmapResourcePool() {
		super(1);
	}
	
	public PixmapResourcePool(int maxgen) {
		super(maxgen);
	}
	
	@Override
	protected PixmapResource load(String path) {
		final PixmapResource resource = loadPictureResource(path);
		return resource != null ? convert(resource) : null;
	}

	public Pixmap getPixmap(String path) {
		PixmapResource resource = get(path);
		return resource != null ? resource.getPixmap() : null;
	}

	public PixmapResource getPixmapResource(String path) {
		return get(path);
	}

	public Pixmap getPixmap(SongResource resource) {
		PixmapResource picture = getPixmapResource(resource);
		return picture != null ? picture.getPixmap() : null;
	}

	public PixmapResource getPixmapResource(SongResource resource) {
		return get(resource.cacheKey(), () -> {
			PixmapResource picture = loadPictureResource(resource);
			return picture != null ? convert(picture) : null;
		});
	}

	public MemoryStatistics getMemoryStatistics() {
		Statistics statistics = getStatistics(resource -> estimatePixmapBytes(resource.getPixmap()));
		return new MemoryStatistics(statistics.resourceCount(), statistics.estimatedBytes(), 0);
	}

	private static long estimatePixmapBytes(Pixmap pixmap) {
		// Pixmap formats used by skin/BGA resources are at most RGBA8888. Keep this
		// deliberately conservative because libGDX does not expose native allocation size.
		return (long) pixmap.getWidth() * pixmap.getHeight() * Integer.BYTES;
	}

	/**
	 * Pixmapをload時に変換する。
	 *
	 * @param pixmap
	 * @return
	 */
	protected Pixmap convert(Pixmap pixmap) {
		return pixmap;
	}

	protected PixmapResource convert(PixmapResource resource) {
		Pixmap pixmap = convert(resource.getPixmap());
		if (pixmap == resource.getPixmap()) {
			return resource;
		}
		return new PixmapResource(pixmap);
	}

	@Override
	protected void dispose(PixmapResource resource) {
		resource.dispose();
	}

	/**
	 * 指定のパスで表現されるファイルを読み込む
	 * @param path イメージファイルのパス
	 * @return イメージ。読めなかった場合またはpathがファイルでない場合はnullを返す
	 */
	public static Pixmap loadPicture(String path) {
		PixmapResource resource = loadPictureResource(path);
		return resource != null ? resource.getPixmap() : null;
	}

	/**
	 * 指定のパスで表現されるファイルを読み込む
	 * @param path イメージファイルのパス
	 * @return イメージリソース。読めなかった場合またはpathがファイルでない場合はnullを返す
	 */
	public static PixmapResource loadPictureResource(String path) {
		try {
			return loadPictureResource(SongResources.fromPath(Path.of(path)));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Loads an image directly from a local, archive, or remote song resource. */
	public static PixmapResource loadPictureResource(SongResource resource) {
		if (resource.localPath().isPresent()) {
			return loadLocalPictureResource(resource.localPath().get().toString());
		}
		try {
			if (!resource.exists() || resource.isDirectory()) {
				return null;
			}
			String lower = resource.name().toLowerCase(Locale.ROOT);
			if (lower.endsWith(".webp")) {
				return loadWebpWithFFmpeg(resource);
			}
			// libGDX supplies the decoder for these formats; cache only this entry.
			if (lower.endsWith(".cim") || lower.endsWith(".tga")) {
				return loadLocalPictureResource(resource.materialize().toString());
			}
			try (InputStream input = resource.openStream()) {
				BufferedImage image = ImageIO.read(input);
				return image != null ? new PixmapResource(toPixmap(image)) : null;
			}
		} catch (Throwable e) {
			Logger.getGlobal().warning("BGAファイル読み込み失敗。" + resource.displayPath() + " : " + e.getMessage());
			return null;
		}
	}

	private static PixmapResource loadLocalPictureResource(String path) {
		PixmapResource resource = null;
		Pixmap tex = null;
		File f = new File(path);
		if(!f.isFile()) {
			return null;
		}

		// libGDXのネイティブデコーダーは、一部のJPEGでassert()が発動してプロセスごとクラッシュし、
		// 壊れたPNGで処理が戻らないことがある。拡張子は中身と違うことがあるので、中身を見て渡すかを決める。
		// The native decoder aborts the whole process on some JPEGs and never returns on some damaged PNGs.
		// Decide by content: the extension may not match it.
		String lower = path.toLowerCase(Locale.ROOT);
		boolean isWebp = lower.endsWith(".webp");

		if (!isWebp) {
			try {
				if(lower.endsWith(".cim")) {
					tex = PixmapIO.readCIM(Gdx.files.internal(path));
				} else if (!lower.endsWith(".jpg") && !lower.endsWith(".jpeg")) {
					byte[] data = Files.readAllBytes(f.toPath());
					if (isSafeForNativeDecoder(data)) {
						tex = new Pixmap(data, 0, data.length);
					}
				}
			} catch (Throwable e) {
				Logger.getGlobal().warning("BGAファイル読み込み失敗。" + e.getMessage());
				Logger.getGlobal().warning("BGAファイル読み込み再試行:" + path);
			}
		}
		if (tex == null) {
			try {
				// TODO 一部のbmsはImageIO.readで失敗する(e.g. past glow)。別の画像デコーダーが必要
				if (isWebp) {
					resource = loadWebpWithFFmpeg(path);
					if (resource == null) {
						BufferedImage bi = hasImageReader("webp") ? ImageIO.read(f) : null;
						if (bi != null) {
							tex = toPixmap(bi);
						} else {
							Logger.getGlobal().warning("WebPファイルを読み込めません : " + path);
						}
					}
				} else {
					BufferedImage bi = ImageIO.read(f);
					if (bi != null) {
						tex = toPixmap(bi);
					}
				}
			} catch (Throwable e) {
				Logger.getGlobal().warning("BGAファイル読み込み失敗。" + e.getMessage());
				e.printStackTrace();
			}
		}

		return resource != null ? resource : tex != null ? new PixmapResource(tex) : null;
	}

	/** JPEGと壊れたPNGはネイティブデコーダーに渡さない / Keeps JPEGs and damaged PNGs away from the native decoder */
	static boolean isSafeForNativeDecoder(byte[] data) {
		return !isJpeg(data) && (!isPng(data) || isIntactPng(data));
	}

	/** ネイティブデコーダーと同じく、SOIの前に続く0xFFを読み飛ばす / Skips fill bytes before SOI, as the native decoder does */
	private static boolean isJpeg(byte[] data) {
		int i = 0;
		while (i < data.length && data[i] == (byte) 0xff) {
			i++;
		}
		return i > 0 && i < data.length && data[i] == (byte) 0xd8;
	}

	private static boolean isPng(byte[] data) {
		return data.length >= PNG_SIGNATURE.length
				&& Arrays.equals(data, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
	}

	/** IENDまでのチャンクの長さとCRCがすべて正しいか / Whether every chunk up to IEND has a valid length and CRC */
	private static boolean isIntactPng(byte[] data) {
		final ByteBuffer buffer = ByteBuffer.wrap(data);
		final CRC32 crc = new CRC32();
		int offset = PNG_SIGNATURE.length;
		// チャンク: 長さ(4) 種類(4) データ CRC(4) / Chunk: length, type, data, CRC
		while (data.length - offset >= 12) {
			final int length = buffer.getInt(offset);
			if (length < 0 || length > data.length - offset - 12) {
				return false;
			}
			crc.reset();
			crc.update(data, offset + 4, length + 4);
			if ((int) crc.getValue() != buffer.getInt(offset + 8 + length)) {
				return false;
			}
			if (buffer.getInt(offset + 4) == PNG_IEND) {
				return true;
			}
			offset += 12 + length;
		}
		return false;
	}

	private static boolean hasImageReader(String formatName) {
		Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(formatName);
		return readers.hasNext();
	}

	private static PixmapResource loadWebpWithFFmpeg(String path) {
		List<Pixmap> frames = new ArrayList<>();
		try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(path)) {
			grabber.start();
			Java2DFrameConverter converter = new Java2DFrameConverter();
			Frame frame;
			while ((frame = grabber.grabImage()) != null) {
				BufferedImage image = converter.convert(frame);
				if (image != null) {
					frames.add(toPixmap(image));
				}
			}
			return toSpriteSheetPixmap(frames);
		} catch (Throwable e) {
			frames.forEach(Pixmap::dispose);
			Logger.getGlobal().warning("WebPファイル読み込み失敗。" + e.getMessage());
			return null;
		}
	}

	private static PixmapResource loadWebpWithFFmpeg(SongResource resource) {
		try (InputStream input = resource.openStream()) {
			return loadWebpWithFFmpeg(input.readAllBytes(), resource.displayPath());
		} catch (Throwable e) {
			Logger.getGlobal().warning("WebPファイル読み込み失敗。" + e.getMessage());
			return null;
		}
	}

	private static PixmapResource loadWebpWithFFmpeg(byte[] bytes, String name) {
		List<Pixmap> frames = new ArrayList<>();
		try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(new ByteArrayInputStream(bytes))) {
			grabber.start();
			Java2DFrameConverter converter = new Java2DFrameConverter();
			Frame frame;
			while ((frame = grabber.grabImage()) != null) {
				BufferedImage image = converter.convert(frame);
				if (image != null) {
					frames.add(toPixmap(image));
				}
			}
			return toSpriteSheetPixmap(frames);
		} catch (Throwable e) {
			frames.forEach(Pixmap::dispose);
			Logger.getGlobal().warning("WebPファイル読み込み失敗。" + name + " : " + e.getMessage());
			return null;
		}
	}

	private static PixmapResource toSpriteSheetPixmap(List<Pixmap> frames) {
		if (frames.isEmpty()) {
			return null;
		}

		int frameWidth = 0;
		int frameHeight = 0;
		for (Pixmap frame : frames) {
			frameWidth = Math.max(frameWidth, frame.getWidth());
			frameHeight = Math.max(frameHeight, frame.getHeight());
		}

		int maxTextureSize = getMaxTextureSize();
		int maxColumns = Math.max(1, maxTextureSize / Math.max(1, frameWidth));
		int maxRows = Math.max(1, maxTextureSize / Math.max(1, frameHeight));
		int[] grid = getSpriteSheetGrid(frames.size(), frameWidth, frameHeight, maxColumns, maxRows);
		int columns = grid[0];
		int rows = grid[1];

		int width = frameWidth * columns;
		int height = frameHeight * rows;
		if (width > maxTextureSize || height > maxTextureSize) {
			Logger.getGlobal().warning("WebPのスプライトシートサイズが最大テクスチャサイズを超えています : "
					+ width + "x" + height + " max=" + maxTextureSize);
		}
		if (frames.size() > 1) {
			Logger.getGlobal().info("WebPをスプライトシートとして読み込みました : frames=" + frames.size()
					+ " grid=" + columns + "x" + rows + " size=" + width + "x" + height);
		}

		Pixmap pixmap = new Pixmap(width, height, Pixmap.Format.RGBA8888);
		for (int i = 0; i < frames.size(); i++) {
			Pixmap frame = frames.get(i);
			int x = i % columns * frameWidth;
			int y = i / columns * frameHeight;
			pixmap.drawPixmap(frame, x, y);
		}
		frames.forEach(Pixmap::dispose);
		return new PixmapResource(pixmap, frames.size(), frameWidth, frameHeight, columns, rows);
	}

	private static int[] getSpriteSheetGrid(int frames, int frameWidth, int frameHeight, int maxColumns, int maxRows) {
		int bestColumns = 0;
		int bestRows = 0;
		long bestScore = Long.MAX_VALUE;
		for (int columns = 1; columns <= Math.min(frames, maxColumns); columns++) {
			if (frames % columns != 0) {
				continue;
			}
			int rows = frames / columns;
			if (rows > maxRows) {
				continue;
			}
			long width = (long) frameWidth * columns;
			long height = (long) frameHeight * rows;
			long score = Math.abs(width - height);
			if (score < bestScore) {
				bestColumns = columns;
				bestRows = rows;
				bestScore = score;
			}
		}
		if (bestColumns > 0) {
			return new int[] { bestColumns, bestRows };
		}

		int columns = Math.min(frames, maxColumns);
		int rows = (frames + columns - 1) / columns;
		while (rows > maxRows && columns < Math.min(frames, maxColumns)) {
			columns++;
			rows = (frames + columns - 1) / columns;
		}
		while (columns > 1 && (long) (columns - 1) * frameWidth >= (long) rows * frameHeight
				&& (frames + columns - 2) / (columns - 1) <= maxRows) {
			columns--;
			rows = (frames + columns - 1) / columns;
		}
		return new int[] { columns, rows };
	}

	private static int getMaxTextureSize() {
		try {
			IntBuffer buffer = BufferUtils.newIntBuffer(1);
			Gdx.gl.glGetIntegerv(GL20.GL_MAX_TEXTURE_SIZE, buffer);
			int size = buffer.get(0);
			if (size > 0) {
				return size;
			}
		} catch (Throwable e) {
			Logger.getGlobal().warning("最大テクスチャサイズを取得できません。" + e.getMessage());
		}
		return 4096;
	}

	private static Pixmap toPixmap(BufferedImage image) {
		Pixmap pixmap = new Pixmap(image.getWidth(), image.getHeight(), Pixmap.Format.RGBA8888);
		for(int x = 0;x < image.getWidth();x++) {
			for(int y = 0;y < image.getHeight();y++) {
				int argb = image.getRGB(x, y);
				pixmap.drawPixel(x, y, argb << 8 | (argb >>> 24 & 0x000000ff));
			}
		}
		return pixmap;
	}
}

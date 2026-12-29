package bms.player.beatoraja.skin;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.glutils.PixmapTextureData;

/**
 * 使い終わったスキン画像の GL テクスチャを残し、同じ Pixmap から作るときに転送せず使い回す。描画スレッド専用。
 * テクスチャは共有しない。Texture.dispose() で GL ハンドルがここへ移り、次の利用者の新しい Texture が 1 つだけ受け取る。
 * そのため、解放する側は従来どおり dispose() を呼べばよく、二重の dispose() も無害である。
 * 照合は Pixmap の同一性で行う。画像の寿命と更新の扱いは PixmapResourcePool のままになる。
 *
 * Keeps the GL textures of released skin images and hands them to the next texture made from the same Pixmap,
 * skipping the upload. Render thread only. Textures are never shared: Texture.dispose() moves the GL handle here,
 * and exactly one later Texture takes it over. Owners keep calling dispose() as before, and calling it twice is
 * harmless. Entries match by Pixmap identity, so PixmapResourcePool still decides how long an image lives.
 *
 * 次のスキンのテクスチャを前もって少しずつ転送しておくこともできる({@link #prepare})。これは上限に関係なく使え、
 * 次のスキンの読み込みで使われなければ {@link #discardPrepared()} で捨てる。
 *
 * Textures of the next skin can also be uploaded ahead in small parts ({@link #prepare}). That works whatever the limit
 * is; what the next skin load did not take is dropped by {@link #discardPrepared()}.
 */
public final class SkinTextureCache {

	/** -Dbeatoraja.skinTextureCacheMB=N keeps up to N MB of textures not in use; 0 (default) disables the cache. */
	public static final String LIMIT_PROPERTY = "beatoraja.skinTextureCacheMB";

	static final SkinTextureCache INSTANCE = new SkinTextureCache(
			Math.max(0L, Long.getLong(LIMIT_PROPERTY, 0L)) * 1024 * 1024);

	/** Point-in-time estimate of the textures kept without an owner. */
	public record Statistics(int idleCount, long idleBytes) {
	}

	private record Idle(Pixmap pixmap, boolean mipMaps, int handle, long bytes) {
	}

	/** 1 回に転送する量。Apple M4 で 0.3 ms 程度。 / Uploaded at once; about 0.3 ms on an Apple M4. */
	private static final int PART_BYTES = 1024 * 1024;

	/** A texture whose first rows are uploaded. */
	private static final class Prepared {
		final Pixmap pixmap;
		final int handle;
		int rows;

		Prepared(Pixmap pixmap, int handle) {
			this.pixmap = pixmap;
			this.handle = handle;
		}

		void upload(int maxRows) {
			final int count = Math.min(maxRows, pixmap.getHeight() - rows);
			if (count <= 0) return;
			final ByteBuffer pixels = pixmap.getPixels().duplicate();
			final int stride = pixels.capacity() / pixmap.getHeight();
			pixels.limit((rows + count) * stride).position(rows * stride);
			Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, handle);
			Gdx.gl.glPixelStorei(GL20.GL_UNPACK_ALIGNMENT, 1);
			Gdx.gl.glTexSubImage2D(GL20.GL_TEXTURE_2D, 0, 0, rows, pixmap.getWidth(), count, pixmap.getGLFormat(),
					pixmap.getGLType(), pixels.slice());
			Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
			rows += count;
		}
	}

	private final List<Prepared> prepared = new ArrayList<>();
	private final long limitBytes;
	/** 解放が古い順。 / Oldest release first. */
	private final ArrayDeque<Idle> idle = new ArrayDeque<>();
	private long idleBytes;

	SkinTextureCache(long limitBytes) {
		this.limitBytes = limitBytes;
	}

	boolean isEnabled() {
		return limitBytes > 0;
	}

	/**
	 * Uploads one more part of this Pixmap ahead of its use. Returns true once there is nothing left to do for it.
	 */
	boolean prepare(Pixmap pixmap) {
		if (pixmap.isDisposed()) return true;
		for (Idle entry : idle) {
			if (entry.pixmap == pixmap && !entry.mipMaps) return true;
		}
		Prepared entry = null;
		for (Prepared candidate : prepared) {
			if (candidate.pixmap == pixmap) entry = candidate;
		}
		if (entry == null) {
			entry = new Prepared(pixmap, Gdx.gl.glGenTexture());
			prepared.add(entry);
			Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, entry.handle);
			Gdx.gl.glTexImage2D(GL20.GL_TEXTURE_2D, 0, pixmap.getGLInternalFormat(), pixmap.getWidth(), pixmap.getHeight(),
					0, pixmap.getGLFormat(), pixmap.getGLType(), null);
			Gdx.gl.glBindTexture(GL20.GL_TEXTURE_2D, 0);
		}
		entry.upload(Math.max(1, PART_BYTES / Math.max(1, pixmap.getPixels().capacity() / pixmap.getHeight())));
		return entry.rows >= pixmap.getHeight();
	}

	/** 用意したが使われなかったテクスチャを捨てる。 / Deletes the prepared textures that nothing took. */
	void discardPrepared() {
		for (Prepared entry : prepared) Gdx.gl.glDeleteTexture(entry.handle);
		prepared.clear();
	}

	int preparedCount() {
		return prepared.size();
	}

	private Texture takePrepared(Pixmap pixmap) {
		for (Iterator<Prepared> iterator = prepared.iterator(); iterator.hasNext();) {
			Prepared entry = iterator.next();
			if (entry.pixmap == pixmap) {
				iterator.remove();
				entry.upload(pixmap.getHeight());
				final var data = new UploadedData(pixmap, false);
				return isEnabled() ? new PooledTexture(entry.handle, data, pixmap, false)
						: new UploadedTexture(entry.handle, data);
			}
		}
		return null;
	}

	/** Returns a texture that reuses a kept or prepared upload of this Pixmap, or null if there is none. */
	Texture reuse(Pixmap pixmap, boolean mipMaps) {
		if (!mipMaps) {
			final Texture taken = takePrepared(pixmap);
			if (taken != null) return taken;
		}
		for (Iterator<Idle> iterator = idle.iterator(); iterator.hasNext();) {
			Idle entry = iterator.next();
			if (entry.pixmap == pixmap && entry.mipMaps == mipMaps) {
				iterator.remove();
				idleBytes -= entry.bytes;
				return new PooledTexture(entry.handle, new UploadedData(pixmap, mipMaps), pixmap, mipMaps);
			}
		}
		return null;
	}

	/** Uploads the Pixmap to a new texture that returns here when it is disposed. */
	Texture upload(Pixmap pixmap, boolean mipMaps) {
		return new PooledTexture(Gdx.gl.glGenTexture(), new PixmapTextureData(pixmap, null, mipMaps, false),
				pixmap, mipMaps);
	}

	/** スキンの読み込み後に呼ぶ。Pixmap が解放済みのものは二度と一致しないので捨てる。 / Drops entries whose Pixmap is gone. */
	void trim() {
		for (Iterator<Idle> iterator = idle.iterator(); iterator.hasNext();) {
			Idle entry = iterator.next();
			if (entry.pixmap.isDisposed()) {
				iterator.remove();
				delete(entry);
			}
		}
	}

	void clear() {
		discardPrepared();
		while (!idle.isEmpty()) {
			delete(idle.removeFirst());
		}
	}

	Statistics statistics() {
		return new Statistics(idle.size(), idleBytes);
	}

	/** Releases the kept textures. Call while the GL context is still current. */
	public static void disposeIdle() {
		INSTANCE.clear();
	}

	public static Statistics getStatistics() {
		return INSTANCE.statistics();
	}

	private void delete(Idle entry) {
		idleBytes -= entry.bytes;
		Gdx.gl.glDeleteTexture(entry.handle);
	}

	/** Takes over the handle, or returns false if the texture should be deleted as usual. */
	private boolean keep(Pixmap pixmap, boolean mipMaps, int handle, long bytes) {
		if (bytes > limitBytes || pixmap.isDisposed()) {
			return false;
		}
		while (idleBytes + bytes > limitBytes) {
			delete(idle.removeFirst());
		}
		idle.addLast(new Idle(pixmap, mipMaps, handle, bytes));
		idleBytes += bytes;
		return true;
	}

	/** An ordinary texture whose contents are already in GL. */
	private static final class UploadedTexture extends Texture {
		UploadedTexture(int handle, UploadedData data) {
			super(GL20.GL_TEXTURE_2D, handle, data);
		}
	}

	private final class PooledTexture extends Texture {
		private final Pixmap pixmap;
		private final boolean mipMaps;

		PooledTexture(int handle, PixmapTextureData data, Pixmap pixmap, boolean mipMaps) {
			// load() はフィルタとラップも既定値へ戻す / load() also resets the filter and wrap to their defaults
			super(GL20.GL_TEXTURE_2D, handle, data);
			this.pixmap = pixmap;
			this.mipMaps = mipMaps;
		}

		@Override
		public void dispose() {
			if (glHandle == 0) {
				return;
			}
			long bytes = (long) getWidth() * getHeight() * Integer.BYTES;
			if (keep(pixmap, mipMaps, glHandle, mipMaps ? bytes * 4 / 3 : bytes)) {
				glHandle = 0;
			} else {
				super.dispose();
			}
		}

		/** 中身を書き換えたテクスチャは Pixmap と一致しなくなるため、許可しない。 / Would no longer match its Pixmap. */
		@Override
		public void draw(Pixmap source, int x, int y) {
			throw new UnsupportedOperationException("Skin image textures are read-only while the texture cache is on");
		}
	}

	/** Describes the Pixmap already held by the GL texture; loading it uploads nothing. */
	private static final class UploadedData extends PixmapTextureData {
		UploadedData(Pixmap pixmap, boolean mipMaps) {
			super(pixmap, null, mipMaps, false);
		}

		@Override
		public TextureDataType getType() {
			return TextureDataType.Custom;
		}

		@Override
		public void consumeCustomData(int target) {
		}
	}
}

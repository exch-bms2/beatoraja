package bms.player.beatoraja.video;

import java.nio.ByteBuffer;
import java.util.logging.Logger;

import org.bytedeco.javacv.Frame;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;

/**
 * 動画スレッドが描画ドライバーのメモリ(pixel buffer object)へフレームを直接書き、描画スレッドは転送の指示だけを出すための
 * バッファー。Pixmap から送ると、描画スレッドがフレーム全体のコピーを待つ(1080p で約 2ms。これなら約 0.1ms)。
 *
 * <p>GL の呼び出しと {@link #dispose()} は描画スレッド専用、{@link #write} は動画スレッド専用。バッファーは 2 枚で、
 * 片方の転送を待つ間も、もう片方へ次のフレームを書ける。使えない環境では何もせず、呼び出し側が Pixmap を使い続ける。
 * -Dbeatoraja.movieUploadBuffers=false で無効。</p>
 *
 * Buffers that let the movie thread write frames straight into driver memory (pixel buffer objects), so the render thread
 * only issues the upload. Uploading from a Pixmap makes it wait for a copy of the whole frame (about 2 ms at 1080p, about
 * 0.1 ms here). GL calls and {@link #dispose()} belong to the render thread, {@link #write} to the movie thread. With two
 * buffers the next frame can be written while the other one waits for its upload. Where they are unavailable nothing
 * happens and the caller keeps using its Pixmap. Disable with -Dbeatoraja.movieUploadBuffers=false.
 */
final class MovieUploadBuffers {

	static final String PROPERTY = "beatoraja.movieUploadBuffers";
	private static final int COUNT = 2;
	private static final int TARGET = GL21.GL_PIXEL_UNPACK_BUFFER;

	private enum State {
		/** マップ済みで、書き込める。 / Mapped and writable. */
		FREE,
		/** 動画スレッドが書いている。解放してはいけない。 / Being written by the movie thread; must not be freed. */
		WRITING,
		/** 転送待ち。 / Waiting for its upload. */
		READY,
		/** 描画スレッドが転送中、またはマップできなかった。 / Being uploaded, or could not be mapped. */
		UNAVAILABLE,
	}

	private static final class Slot {
		int id;
		ByteBuffer memory;
		State state = State.UNAVAILABLE;
	}

	/** this のロックで守る。GL の呼び出しやフレームのコピーの間はロックを持たない。 / Guarded by this; never held during GL calls or frame copies. */
	private Slot[] slots = {};
	private int width, height;
	private boolean unsupported = !Boolean.parseBoolean(System.getProperty(PROPERTY, "true"));
	private boolean disposed;

	/**
	 * フレームを空いているバッファーへ書く。まだ転送していない古いフレームは捨てる。
	 *
	 * @return この大きさのバッファーに空きがなければ false
	 */
	boolean write(Frame frame) {
		final Slot slot;
		synchronized (this) {
			slot = frame.imageWidth == width && frame.imageHeight == height ? find(State.FREE) : null;
			if (slot == null) return false;
			slot.state = State.WRITING;
		}
		boolean written = false;
		try {
			copyRows(frame, slot.memory);
			written = true;
		} finally {
			synchronized (this) {
				if (written) discardReady();
				slot.state = written ? State.READY : State.FREE;
				notifyAll();
			}
		}
		return true;
	}

	/** Pixmap 側に新しいフレームが入ったので、転送待ちの古いフレームを捨てる。 / A newer frame went to the Pixmap; drop the waiting one. */
	synchronized void discardReady() {
		final Slot ready = find(State.READY);
		if (ready != null) ready.state = State.FREE;
	}

	private Slot find(State state) {
		for (Slot slot : slots) {
			if (slot.state == state) return slot;
		}
		return null;
	}

	/** 行の余白を除いて詰める。 / Copies the rows without their padding. */
	static void copyRows(Frame frame, ByteBuffer pixels) {
		final ByteBuffer source = (ByteBuffer) frame.image[0];
		final int rowBytes = frame.imageWidth * BgrFrameConverter.BYTES_PER_PIXEL;
		if (frame.imageStride == rowBytes) {
			pixels.put(0, source, 0, rowBytes * frame.imageHeight);
		} else {
			for (int y = 0; y < frame.imageHeight; y++) {
				pixels.put(y * rowBytes, source, y * frame.imageStride, rowBytes);
			}
		}
	}

	/**
	 * この大きさのバッファーを用意する。すでにあれば何もしない。
	 *
	 * @return 使えるなら true。使えない環境では以後も false
	 */
	boolean prepare(int width, int height) {
		synchronized (this) {
			if (disposed || unsupported) return false;
			if (slots.length > 0 && this.width == width && this.height == height) return true;
		}
		release();
		final Slot[] created = new Slot[COUNT];
		boolean ready = false;
		try {
			if (!isSupported()) return false;
			ready = true;
			for (int i = 0; i < COUNT; i++) {
				created[i] = new Slot();
				created[i].id = Gdx.gl.glGenBuffer();
				map(created[i], width * height * BgrFrameConverter.BYTES_PER_PIXEL);
				ready &= created[i].memory != null;
			}
			return ready;
		} catch (RuntimeException | LinkageError e) {
			ready = false;
			Logger.getGlobal().warning("Movie upload buffers are unavailable: " + e);
			return false;
		} finally {
			synchronized (this) {
				if (ready) {
					for (Slot slot : created) slot.state = State.FREE;
					slots = created;
					this.width = width;
					this.height = height;
				} else {
					unsupported = true;
				}
			}
			if (!ready) {
				for (Slot slot : created) {
					if (slot != null && slot.id != 0) Gdx.gl.glDeleteBuffer(slot.id);
				}
				// 確保の失敗で残ったエラーを、後の描画の確認に持ち越さない。 / Do not leave the allocation error for later GL checks.
				for (int i = 0; i < COUNT && Gdx.gl.glGetError() != GL20.GL_NO_ERROR; i++);
			}
		}
	}

	private static boolean isSupported() {
		try {
			final var capabilities = GL.getCapabilities();
			return capabilities.OpenGL21 || capabilities.GL_ARB_pixel_buffer_object;
		} catch (IllegalStateException | LinkageError e) {
			// LWJGL の GL コンテキストがない(GL を差し替えたテストなど)。 / No LWJGL context, as in tests with a mock GL.
			return false;
		}
	}

	/** 中身を捨てて確保し直すので、GPU が前のフレームを読み終えるのを待たない。 / Reallocates, so it never waits for the GPU to finish reading the previous frame. */
	private static void map(Slot slot, int size) {
		Gdx.gl.glBindBuffer(TARGET, slot.id);
		try {
			Gdx.gl.glBufferData(TARGET, size, null, GL20.GL_STREAM_DRAW);
			slot.memory = GL15.glMapBuffer(TARGET, GL15.GL_WRITE_ONLY, size, slot.memory);
		} finally {
			// 束縛したままだと、ほかのテクスチャの転送がこのバッファーから読んでしまう。 / While bound, every other texture upload would read from it.
			Gdx.gl.glBindBuffer(TARGET, 0);
		}
	}

	/**
	 * 転送待ちのフレームを、同じ大きさのテクスチャへ送る。
	 *
	 * @return 送ったら true。転送待ちがなければ false
	 */
	boolean upload(Texture texture) {
		final Slot slot;
		synchronized (this) {
			slot = texture.getWidth() == width && texture.getHeight() == height ? find(State.READY) : null;
			if (slot == null) return false;
			slot.state = State.UNAVAILABLE;
		}
		final boolean intact;
		Gdx.gl.glBindBuffer(TARGET, slot.id);
		try {
			// false は、表示モードの切り替えなどで中身が失われたとき。次のフレームを待つ。 / false: contents were lost, e.g. by a display mode change.
			intact = GL15.glUnmapBuffer(TARGET);
			if (intact) {
				texture.bind();
				GL11.glTexSubImage2D(texture.glTarget, 0, 0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
			}
		} finally {
			Gdx.gl.glBindBuffer(TARGET, 0);
		}
		map(slot, width * height * BgrFrameConverter.BYTES_PER_PIXEL);
		synchronized (this) {
			// マップできなければ、このバッファーは以後使わない。 / If it cannot be mapped again, it is not used any more.
			if (slot.memory != null) slot.state = State.FREE;
		}
		return intact;
	}

	void dispose() {
		synchronized (this) {
			disposed = true;
		}
		release();
	}

	/** 書き込み中のメモリを解放すると JVM ごと落ちるので、1 フレーム分のコピーが終わるのを待つ。 / Freeing memory while it is written would crash the JVM, so wait for that one frame copy. */
	private void release() {
		final Slot[] released;
		boolean interrupted = false;
		synchronized (this) {
			while (find(State.WRITING) != null) {
				try {
					wait();
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
			released = slots;
			slots = new Slot[0];
			width = height = 0;
		}
		for (Slot slot : released) Gdx.gl.glDeleteBuffer(slot.id);
		if (interrupted) Thread.currentThread().interrupt();
	}
}

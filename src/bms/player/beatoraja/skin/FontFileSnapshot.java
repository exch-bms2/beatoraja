package bms.player.beatoraja.skin;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel.MapMode;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.GdxRuntimeException;

/** ネイティブ書体と CPU 側の判定に、同じ不変のファイル内容を渡す。 / Feeds the native face and its CPU coverage filter the same immutable file contents. */
final class FontFileSnapshot {
    private static final int MAX_BYTES = 128 * 1024 * 1024;
    private final FileHandle file;
    private final byte[] bytes;
    private final String fingerprint;
    private FontCoverage coverage;

    private FontFileSnapshot(FileHandle file, byte[] bytes) {
        this.file = file;
        this.bytes = bytes;
        this.fingerprint = bytes == null ? "unknown" : FontCoverage.fingerprint(bytes, 0);
    }

    static FontFileSnapshot capture(FileHandle original) {
        // 大きい・未対応のファイルは従来のローダーを使い、「含まれない」の目安は出さない。 / Large/unsupported files keep their existing loader and never supply negative hints.
        if (original.length() > MAX_BYTES) return new FontFileSnapshot(original, null);
        try (InputStream input = original.read()) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) return new FontFileSnapshot(original, null);
            FileHandle snapshot = new FileHandle(original.path()) {
                @Override public InputStream read() { return new ByteArrayInputStream(bytes); }
                @Override public byte[] readBytes() { return bytes.clone(); }
                @Override public long length() { return bytes.length; }
                // FreeType 1.14 は read() より先に map() を試す。実ファイルのパスを map するとこのスナップショットを迂回し、
                // Windows では差し替え可能なファイルをロックしてしまう。
                // FreeType 1.14 tries map() before read(). Mapping the live path would
                // bypass this snapshot and lock replaceable files on Windows.
                @Override public ByteBuffer map() { throw new GdxRuntimeException("In-memory font snapshot cannot be file-mapped"); }
                @Override public ByteBuffer map(MapMode mode) { return map(); }
            };
            return new FontFileSnapshot(snapshot, bytes);
        } catch (Exception e) {
            return new FontFileSnapshot(original, null);
        }
    }

    FileHandle file() { return file; }
    String fingerprint() { return fingerprint; }
    FontCoverage coverage() {
        if (coverage == null) coverage = bytes == null ? FontCoverage.UNKNOWN : FontCoverage.read(bytes, 0);
        return coverage;
    }
}

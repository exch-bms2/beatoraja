package bms.player.beatoraja.skin.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import com.badlogic.gdx.files.FileHandle;

import bms.player.beatoraja.skin.text.FontGeneratorPool.FontFileSnapshot;

/**
 * A font is hashed once per snapshot and its fingerprint/coverage are reused while its stamp
 * (type, path, face, size, modified time) is unchanged. No native library or GL is needed.
 */
public final class FontSnapshotIdentityTest {

	private FontSnapshotIdentityTest() {
	}

	public static void main(String[] args) throws Exception {
		FontFileSnapshot.clearIdentities();
		Path dir = Files.createTempDirectory("font-snapshot-identity");
		Path font = dir.resolve("font.ttf");
		byte[] original = Files.readAllBytes(Path.of("font", "VL-Gothic-Regular.ttf"));
		try {
			Files.write(font, original);
			FileHandle handle = new FileHandle(font.toFile());

			FontFileSnapshot first = FontFileSnapshot.capture(handle);
			FontCoverage firstCoverage = first.coverage();
			check(first.fingerprint().equals(FontCoverage.fingerprint(original, 0)), "fingerprint depends on the contents only");
			check(firstCoverage.fingerprint().equals(first.fingerprint()), "coverage carries the snapshot fingerprint");
			FontCoverage fresh = FontCoverage.read(original, 0);
			check(firstCoverage.mayContain('A') == fresh.mayContain('A')
					&& firstCoverage.mayContain(0x3042) == fresh.mayContain(0x3042)
					&& firstCoverage.mayContain(0x10FFFD) == fresh.mayContain(0x10FFFD),
					"coverage with a known fingerprint matches a full read");

			FontFileSnapshot second = FontFileSnapshot.capture(handle);
			check(second.coverage() == firstCoverage, "unchanged stamp reuses coverage");
			check(second.fingerprint().equals(first.fingerprint()), "unchanged stamp reuses fingerprint");
			check(second.file().length() == original.length, "bytes are still read for FreeType");

			FontFileSnapshot otherFace = FontFileSnapshot.capture(handle, 1);
			check(otherFace.coverage() != firstCoverage, "face index is part of the stamp");

			byte[] sameSize = original.clone();
			sameSize[original.length / 2] ^= 1;
			Files.write(font, sameSize);
			font.toFile().setLastModified(font.toFile().lastModified() + 5000);
			check(!FontFileSnapshot.capture(handle).fingerprint().equals(first.fingerprint()), "one changed bit gets a new fingerprint");

			String recorded = handle.type() + ":" + handle.path();
			com.badlogic.gdx.Gdx.files = new com.badlogic.gdx.backends.lwjgl3.Lwjgl3Files();
			check(FontGeneratorPool.prepare(recorded), "read ahead");
			FontFileSnapshot ahead = FontFileSnapshot.capture(handle);
			check(ahead == FontFileSnapshot.capture(handle), "a font read ahead is not read again");
			check(Arrays.equals(ahead.file().readBytes(), Files.readAllBytes(font)), "with the same contents");
			check(FontFileSnapshot.capture(handle, 1) != ahead, "another face is separate");
			font.toFile().setLastModified(font.toFile().lastModified() + 5000);
			check(FontFileSnapshot.capture(handle) != ahead, "a font replaced since then is read");
			FontGeneratorPool.dropPrepared();
			check(FontFileSnapshot.capture(handle) != ahead, "dropped");

			byte[] changed = Arrays.copyOf(original, original.length + 1);
			Files.write(font, changed);
			FontFileSnapshot replaced = FontFileSnapshot.capture(handle);
			check(!replaced.fingerprint().equals(first.fingerprint()), "changed size gets a new fingerprint");
			check(replaced.coverage() != firstCoverage, "changed size gets new coverage");

			Files.write(font, original);
			font.toFile().setLastModified(font.toFile().lastModified() + 5000);
			FontFileSnapshot restored = FontFileSnapshot.capture(handle);
			check(restored.fingerprint().equals(first.fingerprint()), "restored bytes hash to the original fingerprint");

			FontFileSnapshot.clearIdentities();
			check(FontFileSnapshot.capture(handle).coverage() != restored.coverage(), "clearing forgets identities");
		} finally {
			Files.deleteIfExists(font);
			Files.deleteIfExists(dir);
		}
		System.out.println("FontSnapshotIdentityTest passed");
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}

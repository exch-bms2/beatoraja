package bms.player.beatoraja.score;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;

/** Regression test for malformed replay files. */
public final class ReplayFileTest {

	private ReplayFileTest() {
	}

	public static void main(String[] args) throws Exception {
		Path replay = Files.createTempFile("malformed-replay", ".brd");
		try (OutputStream output = new GZIPOutputStream(Files.newOutputStream(replay))) {
			output.write("{invalid".getBytes());
		}
		try {
			if (PlayDataAccessor.readReplayFile(replay, ReplayData.class) != null) {
				throw new AssertionError("Malformed replay must be ignored");
			}
		} finally {
			Files.deleteIfExists(replay);
		}
	}
}

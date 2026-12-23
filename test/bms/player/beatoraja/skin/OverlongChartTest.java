package bms.player.beatoraja.skin;

import bms.player.beatoraja.play.skin.SkinNoteDistributionGraph;
import java.nio.file.Files;
import java.nio.file.Path;

import bms.model.BMSModel;
import bms.player.beatoraja.*;
import bms.player.beatoraja.input.KeyboardQueueTestSupport;
import bms.player.beatoraja.song.SongData;
import bms.player.beatoraja.song.SongInformation;

import com.badlogic.gdx.utils.GdxNativesLoader;

/** A chart too long for per-second analysis must stay selectable, and its graphs must not allocate huge images. */
public final class OverlongChartTest {
	private OverlongChartTest() {
	}

	public static void main(String[] args) throws Exception {
		GdxNativesLoader.load();
		Path root = Files.createTempDirectory("beatoraja-overlong-");
		try (var gl = new MockTextureEnvironment()) {
			verify(root, "120", true);
			// About 7 hours, and about 20 days.
			verify(root, "0.009", false);
			verify(root, "0.00014", false);
		} finally {
			TestFiles.deleteTree(root);
		}
		System.out.println("OverlongChartTest passed");
	}

	private static void verify(Path root, String bpm, boolean analyzable) throws Exception {
		Path chart = root.resolve("chart.bms");
		Files.writeString(chart, "#PLAYER 1\n#TITLE t\n#BPM 120\n#TOTAL 200\n#BPM01 " + bpm
				+ "\n#WAV01 a.wav\n#00111:01\n#00208:01\n#00311:01\n");
		var resource = new PlayerResource(null, new Config(), new PlayerConfig());
		BMSModel model = resource.loadBMSModel(chart, 0);
		check(SongInformation.isAnalyzable(model) == analyzable, "Length of the chart: " + model.getLastTime());

		// Choosing a song that is already in the database, a new one, and a course.
		var registered = new SongData();
		registered.setBMSModel(model);
		for (SongData song : new SongData[] { registered, new SongData(model, false) }) {
			check(song.getNotes() == 2 && song.getLength() == model.getLastTime(), "The chart itself is read");
			check((song.getInformation() != null) == analyzable, "Only the derived information is left out");
		}
		var course = new CourseData();
		course.setSong(new BMSModel[] { model, model });
		check(course.getSong().length == 2, "A course accepts the chart");

		KeyboardQueueTestSupport.set(resource, PlayerResource.class, "songdata", registered);
		var state = KeyboardQueueTestSupport.allocate(State.class);
		KeyboardQueueTestSupport.set(state, MainState.class, "resource", resource);
		for (int type = SkinNoteDistributionGraph.TYPE_NORMAL; type <= SkinNoteDistributionGraph.TYPE_EARLYLATE; type++) {
			var graph = new SkinNoteDistributionGraph(type, 0, 0, 0, 0, 0);
			KeyboardQueueTestSupport.set(graph, SkinNoteDistributionGraph.class, "state", state);
			graph.draw(null); // Builds the images; a transparent object then draws nothing.
			var field = SkinNoteDistributionGraph.class.getDeclaredField("data");
			field.setAccessible(true);
			int seconds = ((int[][]) field.get(graph)).length;
			check(analyzable ? seconds > 0 : seconds == 0, "Columns of graph " + type + ": " + seconds);
			graph.dispose();
		}
	}

	private static final class State extends MainState {
		private State() { super(null, null); }
		@Override public void create() { }
		@Override public void render() { }
	}

	private static void check(boolean condition, String message) {
		if (!condition) throw new AssertionError(message);
	}
}

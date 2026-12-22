package bms.player.beatoraja.song;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import bms.model.BMSModel;
import bms.model.Layer;
import bms.model.Note;
import bms.model.TimeLine;
import bms.player.beatoraja.song.ResourceCheck.Missing;
import bms.player.beatoraja.song.ResourceCheck.Type;

/**
 * Checks whether the files a decoded chart refers to exist.
 *
 * <p>Only referenced definitions count: #WAV used by a note (including hidden,
 * layered and BG notes) and #BMP used by the BGA, layer or POOR layer. Charts
 * with #RANDOM count every definition, because the branch chosen while decoding
 * varies between decodes.</p>
 */
public final class ResourceChecker {

	private ResourceChecker() {
	}

	public static ResourceCheck check(BMSModel model, ResourceResolver.Lookup lookup) throws IOException {
		final String[] wavs = model.getWavList();
		final String[] bgas = model.getBgaList();
		final boolean random = model.getRandom() != null && model.getRandom().length > 0;
		final int keys = model.getMode() != null ? model.getMode().key : 0;

		final int[] wavEvents = new int[wavs.length];
		final boolean[] bgaUsed = new boolean[bgas.length];
		int soundEvents = 0;
		for (TimeLine tl : model.getAllTimeLines()) {
			for (int lane = 0; lane < keys; lane++) {
				soundEvents += countNote(tl.getNote(lane), wavEvents);
				soundEvents += countNote(tl.getHiddenNote(lane), wavEvents);
			}
			for (Note bg : tl.getBackGroundNotes()) {
				soundEvents += countNote(bg, wavEvents);
			}
			markBga(tl.getBGA(), bgaUsed);
			markBga(tl.getLayer(), bgaUsed);
			for (Layer layer : tl.getEventlayer()) {
				for (Layer.Sequence[] sequences : layer.sequence) {
					for (Layer.Sequence sequence : sequences) {
						if (!sequence.isEnd()) {
							markBga(sequence.id, bgaUsed);
						}
					}
				}
			}
		}

		List<Missing> missing = new ArrayList<>();
		int soundMissingEvents = 0;
		for (int id = 0; id < wavs.length; id++) {
			final String name = wavs[id];
			if (name == null || name.isEmpty() || (!random && wavEvents[id] == 0)) {
				continue;
			}
			if (ResourceResolver.resolveSound(name, lookup) == null) {
				soundMissingEvents += wavEvents[id];
				add(missing, new Missing(Type.WAV, id, name, wavEvents[id], caseOnly(name, lookup)));
			}
		}

		int bgaRefs = 0;
		int bgaMissing = 0;
		for (int id = 0; id < bgas.length; id++) {
			final String name = bgas[id];
			if (name == null || name.isEmpty() || (!random && !bgaUsed[id])) {
				continue;
			}
			bgaRefs++;
			if (ResourceResolver.resolveBga(name, lookup) == null) {
				bgaMissing++;
				add(missing, new Missing(Type.BMP, id, name, 0, caseOnly(name, lookup)));
			}
		}

		checkImage(missing, Type.STAGEFILE, model.getStagefile(), lookup);
		checkImage(missing, Type.BANNER, model.getBanner(), lookup);
		checkImage(missing, Type.BACKBMP, model.getBackbmp(), lookup);

		return new ResourceCheck(soundEvents, soundMissingEvents, bgaRefs, bgaMissing, missing);
	}

	private static int countNote(Note note, int[] wavEvents) {
		if (note == null) {
			return 0;
		}
		int count = countWav(note.getWav(), wavEvents);
		for (Note layered : note.getLayeredNotes()) {
			count += countWav(layered.getWav(), wavEvents);
		}
		return count;
	}

	private static int countWav(int wav, int[] wavEvents) {
		if (wav < 0 || wav >= wavEvents.length) {
			return 0;
		}
		wavEvents[wav]++;
		return 1;
	}

	private static void markBga(int id, boolean[] used) {
		if (id >= 0 && id < used.length) {
			used[id] = true;
		}
	}

	/**
	 * Re-resolves only the files recorded as missing. Used for charts that were
	 * not reparsed, so that files added later clear the warning.
	 */
	public static ResourceCheck recheck(ResourceCheck stored, ResourceResolver.Lookup lookup) throws IOException {
		List<Missing> still = new ArrayList<>();
		int soundMissing = 0;
		int bga = 0;
		int storedSound = 0;
		int storedBga = 0;
		for (Missing entry : stored.getMissing()) {
			final boolean found = switch (entry.type()) {
			case WAV -> ResourceResolver.resolveSound(entry.name(), lookup) != null;
			case BMP -> ResourceResolver.resolveBga(entry.name(), lookup) != null;
			default -> lookup.find(entry.name()) != null;
			};
			if (entry.type() == Type.WAV) {
				storedSound += entry.events();
			} else if (entry.type() == Type.BMP) {
				storedBga++;
			}
			if (!found) {
				still.add(entry);
				if (entry.type() == Type.WAV) {
					soundMissing += entry.events();
				} else if (entry.type() == Type.BMP) {
					bga++;
				}
			}
		}
		// Entries beyond MAX_ENTRIES were not stored; keep their share of the counts.
		final int unstoredSound = Math.max(0, stored.getSoundMissingEvents() - storedSound);
		final int unstoredBga = Math.max(0, stored.getBgaMissing() - storedBga);
		return new ResourceCheck(stored.getSoundEvents(), soundMissing + unstoredSound, stored.getBgaRefs(),
				bga + unstoredBga, still);
	}

	private static void checkImage(List<Missing> missing, Type type, String name, ResourceResolver.Lookup lookup)
			throws IOException {
		if (name != null && !name.isEmpty() && lookup.find(name) == null) {
			add(missing, new Missing(type, -1, name, 0, caseOnly(name, lookup)));
		}
	}

	private static boolean caseOnly(String name, ResourceResolver.Lookup lookup) throws IOException {
		return lookup instanceof FolderLookup folder && folder.existsIgnoringCase(name);
	}

	private static void add(List<Missing> missing, Missing entry) {
		if (missing.size() < ResourceCheck.MAX_ENTRIES) {
			missing.add(entry);
		}
	}
}

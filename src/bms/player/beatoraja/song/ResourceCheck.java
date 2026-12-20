package bms.player.beatoraja.song;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

/**
 * Result of checking whether the files a chart refers to exist. Stored per
 * chart path in songdata.db (table song_resource) when anything is missing.
 */
public final class ResourceCheck {

	/**
	 * Version of the checking rules, stored with each details row. A rule change
	 * that must re-examine existing charts should also clear
	 * {@link SongData#CONTENT_RESOURCE_CHECKED} so that the background backfill
	 * checks them again.
	 */
	public static final int VERSION = 1;
	/** Upper bound of entries kept in {@link #getMissing()} / the files column. */
	public static final int MAX_ENTRIES = 500;

	public enum Type {
		WAV("wav"), BMP("bmp"), STAGEFILE("stagefile"), BANNER("banner"), BACKBMP("backbmp");

		public final String key;

		Type(String key) {
			this.key = key;
		}

		static Type of(String key) {
			for (Type type : values()) {
				if (type.key.equals(key)) {
					return type;
				}
			}
			return null;
		}
	}

	/**
	 * One missing file.
	 *
	 * @param id     #WAV / #BMP index, or -1 for header images
	 * @param events sound events referring to this #WAV (0 for other types)
	 * @param caseOnly a file differing only in letter case exists
	 */
	public record Missing(Type type, int id, String name, int events, boolean caseOnly) {
	}

	private final int soundEvents;
	private final int soundMissingEvents;
	private final int bgaRefs;
	private final int bgaMissing;
	private final List<Missing> missing;

	public ResourceCheck(int soundEvents, int soundMissingEvents, int bgaRefs, int bgaMissing, List<Missing> missing) {
		this.soundEvents = soundEvents;
		this.soundMissingEvents = soundMissingEvents;
		this.bgaRefs = bgaRefs;
		this.bgaMissing = bgaMissing;
		this.missing = Collections.unmodifiableList(new ArrayList<>(missing));
	}

	/** Sound events (notes, hidden notes, layered notes, BG notes) with a #WAV. */
	public int getSoundEvents() {
		return soundEvents;
	}

	/** Sound events whose #WAV file is missing. */
	public int getSoundMissingEvents() {
		return soundMissingEvents;
	}

	/** Referenced #BMP definitions. */
	public int getBgaRefs() {
		return bgaRefs;
	}

	/** Referenced #BMP definitions whose file is missing. */
	public int getBgaMissing() {
		return bgaMissing;
	}

	public List<Missing> getMissing() {
		return missing;
	}

	public boolean hasMissingSound() {
		return missing.stream().anyMatch(m -> m.type() == Type.WAV);
	}

	public boolean hasMissingBga() {
		return bgaMissing > 0;
	}

	public boolean hasMissingImage() {
		return missing.stream().anyMatch(m -> m.type() == Type.STAGEFILE || m.type() == Type.BANNER
				|| m.type() == Type.BACKBMP);
	}

	public boolean isComplete() {
		return missing.isEmpty();
	}

	/** Sound availability in per mille of sound events (1000 when there are none). */
	public int getSoundRatePermille() {
		return ratePermille(soundEvents, soundMissingEvents);
	}

	/** BGA availability in per mille of referenced definitions (1000 when there are none). */
	public int getBgaRatePermille() {
		return ratePermille(bgaRefs, bgaMissing);
	}

	private static int ratePermille(int total, int missing) {
		if (total <= 0) {
			return 1000;
		}
		final int rate = (int) ((long) (total - missing) * 1000 / total);
		// Do not round a chart with any missing event up to 100.0%.
		return missing > 0 ? Math.min(rate, 999) : rate;
	}

	/** Applies this result to song.content flags. */
	public int applyContent(int content) {
		content &= ~(SongData.CONTENT_MISSING_SOUND | SongData.CONTENT_MISSING_BGA | SongData.CONTENT_MISSING_IMAGE);
		content |= SongData.CONTENT_RESOURCE_CHECKED;
		if (hasMissingSound()) {
			content |= SongData.CONTENT_MISSING_SOUND;
		}
		if (hasMissingBga()) {
			content |= SongData.CONTENT_MISSING_BGA;
		}
		if (hasMissingImage()) {
			content |= SongData.CONTENT_MISSING_IMAGE;
		}
		return content;
	}

	/**
	 * Re-resolves only the files recorded as missing. Used for charts that were
	 * not reparsed, so that files added later clear the warning.
	 */
	public ResourceCheck recheck(ResourceResolver.Lookup lookup) throws IOException {
		List<Missing> still = new ArrayList<>();
		int soundMissing = 0;
		int bga = 0;
		for (Missing entry : missing) {
			final boolean found = switch (entry.type()) {
			case WAV -> ResourceResolver.resolveSound(entry.name(), lookup) != null;
			case BMP -> ResourceResolver.resolveBga(entry.name(), lookup) != null;
			default -> lookup.find(entry.name()) != null;
			};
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
		final int unstoredSound = Math.max(0, soundMissingEvents - storedSoundEvents());
		final int unstoredBga = Math.max(0, bgaMissing - (int) missing.stream().filter(m -> m.type() == Type.BMP).count());
		return new ResourceCheck(soundEvents, soundMissing + unstoredSound, bgaRefs, bga + unstoredBga, still);
	}

	private int storedSoundEvents() {
		return missing.stream().filter(m -> m.type() == Type.WAV).mapToInt(Missing::events).sum();
	}

	/** JSON for the files column. */
	public String toJson() {
		StringBuilder sb = new StringBuilder("{\"v\":").append(VERSION).append(",\"missing\":[");
		for (int i = 0; i < missing.size(); i++) {
			final Missing m = missing.get(i);
			if (i > 0) {
				sb.append(',');
			}
			sb.append("{\"t\":\"").append(m.type().key).append("\",\"id\":").append(m.id()).append(",\"name\":");
			appendString(sb, m.name());
			if (m.events() > 0) {
				sb.append(",\"n\":").append(m.events());
			}
			if (m.caseOnly()) {
				sb.append(",\"case\":true");
			}
			sb.append('}');
		}
		return sb.append("]}").toString();
	}

	public static List<Missing> parseMissing(String json) {
		List<Missing> result = new ArrayList<>();
		if (json == null || json.isEmpty()) {
			return result;
		}
		try {
			JsonValue root = new JsonReader().parse(json);
			JsonValue list = root.get("missing");
			for (JsonValue entry = list != null ? list.child : null; entry != null; entry = entry.next) {
				Type type = Type.of(entry.getString("t", ""));
				if (type != null) {
					result.add(new Missing(type, entry.getInt("id", -1), entry.getString("name", ""),
							entry.getInt("n", 0), entry.getBoolean("case", false)));
				}
			}
		} catch (RuntimeException e) {
			// A damaged column only loses the details; counts and flags stay usable.
		}
		return result;
	}

	private static void appendString(StringBuilder sb, String value) {
		sb.append('"');
		for (int i = 0; i < value.length(); i++) {
			final char c = value.charAt(i);
			switch (c) {
			case '"' -> sb.append("\\\"");
			case '\\' -> sb.append("\\\\");
			case '\n' -> sb.append("\\n");
			case '\r' -> sb.append("\\r");
			case '\t' -> sb.append("\\t");
			default -> {
				if (c < 0x20) {
					sb.append(String.format("\\u%04x", (int) c));
				} else {
					sb.append(c);
				}
			}
			}
		}
		sb.append('"');
	}
}

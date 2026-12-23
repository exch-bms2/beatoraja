package bms.player.beatoraja.select.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.select.BarRenderer;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.DirectoryBar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.json.ListSource;
import java.util.Set;

/** 選曲バーの一覧。The wheel already moves the selection anywhere on the screen, so rows do not handle it. */
final class BarListSource extends ListSource {
	BarListSource() {
		super(Set.of(SkinType.MUSIC_SELECT),
				Set.of("title", "artist", "genre"),
				Set.of("kind", "level", "difficulty", "mode", "notes", "min_bpm", "max_bpm",
						"clear", "exscore", "max_combo", "min_bp", "rival_clear", "rival_exscore"),
				Set.of("selected", "song", "folder", "course", "missing", "played"), Set.of("select", "open", "back"));
	}

	private static Bar bar(MainState state, int index) {
		return state instanceof MusicSelector s && s.getBarManager() != null ? s.getBarManager().getBarAt(index) : null;
	}

	@Override protected boolean hasCursorRow() { return true; }

	@Override protected int count(MainState state) {
		return state instanceof MusicSelector s && s.getBarManager() != null ? s.getBarManager().getBarCount() : 0;
	}

	@Override protected Object content(MainState state) {
		return state instanceof MusicSelector s && s.getBarManager() != null ? s.getBarManager().getBars() : null;
	}

	@Override protected int first(MainState state, JsonSkin.SkinList list) {
		int count = count(state);
		if (count == 0) return 0;
		int selected = ((MusicSelector)state).getBarManager().getSelectedIndex();
		if (list.cursorRow > 0) return selected + 1 - list.cursorRow;
		return keepVisible(list, selected, count);
	}

	@Override protected String text(MainState state, int index, String field) {
		var bar = bar(state, index);
		if (bar == null) return "";
		if (field.equals("title")) return bar.getTitle();
		if (!(bar instanceof SongBar song) || song.getSongData() == null) return "";
		return field.equals("artist") ? song.getSongData().getFullArtist() : song.getSongData().getGenre();
	}

	@Override protected int number(MainState state, int index, String field) {
		var bar = bar(state, index);
		if (bar == null) return Integer.MIN_VALUE;
		switch (field) {
			case "kind": return BarRenderer.kind(bar);
			case "clear": return bar.getLamp(true);
			case "rival_clear": return hasRival(state, bar) ? bar.getLamp(false) : Integer.MIN_VALUE;
			case "exscore", "max_combo", "min_bp": return score(bar.getScore(), field);
			case "rival_exscore": return hasRival(state, bar) ? score(bar.getRivalScore(), "exscore") : Integer.MIN_VALUE;
		}
		if (!(bar instanceof SongBar song) || song.getSongData() == null) return Integer.MIN_VALUE;
		var data = song.getSongData();
		return switch (field) {
			case "level" -> data.getLevel();
			case "difficulty" -> data.getDifficulty();
			case "mode" -> data.getMode();
			case "notes" -> data.getNotes();
			case "min_bpm" -> data.getMinbpm();
			default -> data.getMaxbpm();
		};
	}

	private static boolean hasRival(MainState state, Bar bar) {
		var s = (MusicSelector)state;
		return s.getRival() != null && s.canCompareRival(bar);
	}

	private static int score(ScoreData score, String field) {
		if (score == null) return Integer.MIN_VALUE;
		return switch (field) {
			case "max_combo" -> score.getCombo();
			case "min_bp" -> score.getMinbp();
			default -> score.getExscore();
		};
	}

	@Override protected boolean condition(MainState state, int index, String name) {
		var bar = bar(state, index);
		if (bar == null) return false;
		int kind = BarRenderer.kind(bar);
		return switch (name) {
			case "selected" -> index == ((MusicSelector)state).getBarManager().getSelectedIndex();
			case "song" -> kind == 0;
			case "course" -> kind == 3;
			case "missing" -> kind == 4;
			case "played" -> bar.getScore() != null;
			default -> bar instanceof DirectoryBar;
		};
	}

	@Override protected void act(MainState state, int index, String action) {
		var bar = bar(state, index);
		if (bar == null) return;
		var selector = (MusicSelector)state;
		if (action.equals("back")) {
			selector.getBarManager().close();
			return;
		}
		boolean selected = selector.getBarManager().getSelectedIndex() == index;
		// Opening starts the selected chart, so the cursor has to be on the row first.
		if (!selected) selector.moveSelection(index);
		if (selected || action.equals("open")) selector.select(bar);
	}
}

package bms.player.beatoraja.skin.json;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.config.KeyConfiguration;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.select.BarRenderer;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.Bar;
import bms.player.beatoraja.select.bar.SongBar;
import bms.player.beatoraja.skin.SkinType;
import java.util.Set;

/** The data behind a list. Items are addressed by their zero-based index; every read uses data already in memory. */
abstract class ListSource {
	private final Set<SkinType> types;
	private final Set<String> texts, numbers, conditions, actions;

	private ListSource(Set<SkinType> types, Set<String> texts, Set<String> numbers, Set<String> conditions, Set<String> actions) {
		this.types = types;
		this.texts = texts;
		this.numbers = numbers;
		this.conditions = conditions;
		this.actions = actions;
	}

	static ListSource of(String name) {
		if (name != null) switch (name) {
			case "keyconfig.keys": return KEYS;
			case "select.bars": return BARS;
			case "ranking": return RANKING;
		}
		throw new IllegalArgumentException("Unknown list source " + name);
	}

	/** The item shown on a visible line, or -1 for an empty line. */
	abstract int index(MainState state, JsonSkin.SkinList list, int line);
	String text(MainState state, int index, String field) { return ""; }
	/** Integer.MIN_VALUE when the item has no such value. */
	int number(MainState state, int index, String field) { return Integer.MIN_VALUE; }
	abstract boolean condition(MainState state, int index, String name);
	void act(MainState state, int index, String action) {}
	void wheel(MainState state, JsonSkin.SkinList list, int delta) {}
	boolean hasWheel() { return false; }
	boolean hasCursorRow() { return false; }

	final boolean supports(SkinType type) { return types.contains(type); }

	final int value(MainState state, int index, String field) {
		return field.equals("index") ? index + 1 : number(state, index, field);
	}

	final String display(MainState state, int index, String field) {
		if (texts.contains(field)) {
			String text = text(state, index, field);
			return text == null ? "" : text;
		}
		int value = value(state, index, field);
		return value == Integer.MIN_VALUE ? "" : Integer.toString(value);
	}

	final boolean matches(MainState state, int index, String name) {
		return switch (name) {
			case "even" -> index % 2 == 1;
			case "odd" -> index % 2 == 0;
			default -> condition(state, index, name);
		};
	}

	final void checkText(String field) {
		if (!texts.contains(field)) checkNumber(field);
	}

	final void checkNumber(String field) {
		if (!field.equals("index")) check(numbers, field, "field $item.");
	}

	final void checkCondition(String name) {
		if (!name.equals("even") && !name.equals("odd")) check(conditions, name, "row condition ");
	}

	final void checkAction(String name) { check(actions, name, "row action "); }

	private static void check(Set<String> names, String name, String kind) {
		if (!names.contains(name)) throw new IllegalArgumentException("Unknown " + kind + name);
	}

	private static final ListSource KEYS = new ListSource(Set.of(SkinType.KEY_CONFIG),
			Set.of("name", "keyboard", "controller1", "controller2", "midi"), Set.of(),
			Set.of("selected", "waiting"), Set.of("select", "keyboard", "controller1", "controller2", "midi")) {
		private static int slot(String device) {
			return switch (device) {
				case "keyboard" -> KeyConfiguration.SLOT_KEYBOARD;
				case "controller1" -> KeyConfiguration.SLOT_CONTROLLER1;
				case "controller2" -> KeyConfiguration.SLOT_CONTROLLER2;
				default -> KeyConfiguration.SLOT_MIDI;
			};
		}

		@Override int index(MainState state, JsonSkin.SkinList list, int line) {
			return state instanceof KeyConfiguration k ? k.dynamicRow(line, list.visibleRows, list.scroll) : -1;
		}

		@Override String text(MainState state, int index, String field) {
			var k = (KeyConfiguration)state;
			return field.equals("name") ? k.getKeyLabel(index) : k.getKeyText(index, slot(field));
		}

		@Override boolean condition(MainState state, int index, String name) {
			var k = (KeyConfiguration)state;
			return name.equals("waiting") ? k.isKeyWaiting(index) : k.isKeySelected(index);
		}

		@Override void act(MainState state, int index, String action) {
			var k = (KeyConfiguration)state;
			if (action.equals("select")) k.selectKey(index);
			else k.startKeyAssign(index, slot(action));
		}

		@Override boolean hasWheel() { return true; }
		@Override void wheel(MainState state, JsonSkin.SkinList list, int delta) {
			if (state instanceof KeyConfiguration k) k.scrollKeys(delta);
		}
	};

	/** The wheel already moves the selection anywhere on the screen, so rows do not handle it. */
	private static final ListSource BARS = new ListSource(Set.of(SkinType.MUSIC_SELECT),
			Set.of("title", "artist", "genre"),
			Set.of("kind", "level", "difficulty", "mode", "notes", "min_bpm", "max_bpm",
					"clear", "exscore", "max_combo", "min_bp", "rival_clear", "rival_exscore"),
			Set.of("selected", "song", "folder", "course", "missing", "played"), Set.of("select", "open", "back")) {
		private static Bar bar(MainState state, int index) {
			return state instanceof MusicSelector s && s.getBarManager() != null ? s.getBarManager().getBarAt(index) : null;
		}

		@Override boolean hasCursorRow() { return true; }

		@Override int index(MainState state, JsonSkin.SkinList list, int line) {
			if (!(state instanceof MusicSelector s) || s.getBarManager() == null) return -1;
			int count = s.getBarManager().getBarCount(), selected = s.getBarManager().getSelectedIndex();
			if (count == 0) return -1;
			int index;
			if (list.cursorRow > 0) {
				index = selected + line + 1 - list.cursorRow;
				if (list.wrap) index = Math.floorMod(index, count);
			} else {
				if (list.scroll) list.first = Math.max(selected - list.visibleRows + 1, Math.min(selected, list.first));
				list.first = Math.max(0, Math.min(list.first, count - list.visibleRows));
				index = list.first + line;
			}
			return index >= 0 && index < count ? index : -1;
		}

		@Override String text(MainState state, int index, String field) {
			var bar = bar(state, index);
			if (bar == null) return "";
			if (field.equals("title")) return bar.getTitle();
			if (!(bar instanceof SongBar song) || song.getSongData() == null) return "";
			return field.equals("artist") ? song.getSongData().getFullArtist() : song.getSongData().getGenre();
		}

		@Override int number(MainState state, int index, String field) {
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

		@Override boolean condition(MainState state, int index, String name) {
			var bar = bar(state, index);
			if (bar == null) return false;
			int kind = BarRenderer.kind(bar);
			return switch (name) {
				case "selected" -> index == ((MusicSelector)state).getBarManager().getSelectedIndex();
				case "song" -> kind == 0;
				case "course" -> kind == 3;
				case "missing" -> kind == 4;
				case "played" -> bar.getScore() != null;
				default -> bar instanceof bms.player.beatoraja.select.bar.DirectoryBar;
			};
		}

		@Override void act(MainState state, int index, String action) {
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
	};

	private static final ListSource RANKING = new ListSource(
			Set.of(SkinType.MUSIC_SELECT, SkinType.RESULT, SkinType.COURSE_RESULT), Set.of("name"),
			Set.of("rank", "exscore", "clear", "player_type", "notes", "max_combo", "min_bp"),
			Set.of("you", "rival"), Set.of()) {
		private static RankingData data(MainState state) {
			return state instanceof MusicSelector s ? s.getCurrentRankingData()
					: state instanceof AbstractResult r ? r.getRankingData() : null;
		}

		private static int first(MainState state, RankingData data, JsonSkin.SkinList list) {
			if (!list.scroll) return 0;
			int offset;
			if (state instanceof AbstractResult r) {
				// The wheel also scrolls outside the list there, and has to stop where the list does.
				r.setRankingRows(list.visibleRows);
				offset = r.getRankingOffset();
			} else offset = ((MusicSelector)state).getRankingOffset();
			return Math.max(0, Math.min(offset, data.getTotalPlayer() - list.visibleRows));
		}

		@Override int index(MainState state, JsonSkin.SkinList list, int line) {
			var data = data(state);
			if (data == null) return -1;
			int index = first(state, data, list) + line;
			return data.getScore(index) != null ? index : -1;
		}

		@Override String text(MainState state, int index, String field) {
			var data = data(state);
			var score = data == null ? null : data.getScore(index);
			return score == null ? "" : score.player;
		}

		@Override int number(MainState state, int index, String field) {
			var data = data(state);
			var score = data == null ? null : data.getScore(index);
			if (score == null) return Integer.MIN_VALUE;
			return switch (field) {
				case "rank" -> data.getScoreRanking(index);
				case "exscore" -> score.getExscore();
				case "clear" -> score.clear.id;
				case "player_type" -> data.getPlayerType(index);
				case "notes" -> score.notes;
				case "max_combo" -> score.maxcombo;
				default -> score.minbp;
			};
		}

		@Override boolean condition(MainState state, int index, String name) {
			var data = data(state);
			return data != null && data.getPlayerType(index)
					== (name.equals("you") ? RankingData.PLAYER_YOU : RankingData.PLAYER_RIVAL);
		}

		@Override boolean hasWheel() { return true; }
		@Override void wheel(MainState state, JsonSkin.SkinList list, int delta) {
			var data = data(state);
			if (data == null) return;
			int first = Math.max(0, Math.min(first(state, data, list) - delta, data.getTotalPlayer() - list.visibleRows));
			if (state instanceof MusicSelector s) s.setRankingOffset(first);
			else ((AbstractResult)state).setRankingOffset(first);
		}
	};
}

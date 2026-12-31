package bms.player.beatoraja.property.lua;

import bms.player.beatoraja.skin.lua.LuaApiExporter;
import bms.player.beatoraja.MainState;
import bms.player.beatoraja.PlaySide;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.*;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.result.MusicResult;
import bms.player.beatoraja.score.NextClear;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.select.bar.*;
import org.luaj.vm2.LuaTable;
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.lib.OneArgFunction;

import java.util.function.Function;
import static org.luaj.vm2.LuaValue.*;

/** Read-only snapshots. Resolve state on demand, including after a practice restart. */
public final class GameStateLuaApi implements LuaApiExporter {
	private final MainState state;

	public GameStateLuaApi(MainState state) { this.state = state; }

	@Override public void export(LuaTable table) {
		add(table, "play_context", a -> play());
		add(table, "lane", a -> lane(a.optint(0) - 1));
		add(table, "judge_history", a -> history(a.optint(16)));
		add(table, "gauge_info", a -> gauge(a.optint(1) - 1));
		add(table, "select_context", a -> selection());
		add(table, "select_bar", a -> bar(a.optint(0) - 1));
		add(table, "result_context", a -> result(a.optint(1) - 1));
	}

	private static void add(LuaTable table, String name, Function<LuaValue, LuaValue> fn) {
		table.set(name, new OneArgFunction() {
			@Override public LuaValue call(LuaValue arg) { return fn.apply(arg); }
		});
	}

	private LuaValue play() {
		if (!(state instanceof BMSPlayer p) || p.resource == null || p.getLaneModeIfReady() == null) return NIL;
		var mode = p.getLaneModeIfReady();
		var original = p.resource.getOriginalMode();
		var config = p.resource.getPlayerConfig();
		var replay = p.getOptionInformation();
		var convert = replay == null ? KeyModeConvert.OFF
				: KeyModeConvert.Setting.fromReplay(replay, KeyModeConvert.Setting.NONE).convert();
		var t = new LuaTable();
		t.set("mode", original == null ? mode.id : original.id);
		t.set("lane_mode", mode.id);
		t.set("lane_count", mode.key);
		t.set("side_count", mode.player);
		t.set("player_count", p.isBattle() ? 2 : 1);
		t.set("side", config != null && p.resource.getPlaySide() == PlaySide.P2 ? 2 : 1);
		t.set("battle", valueOf(p.isBattle()));
		t.set("independent_sides", valueOf(config != null && config.isIndependentPlaySides()));
		t.set("key_mode_convert", convert.name());
		var pm = p.resource.getPlayMode();
		if (pm != null && pm.mode != null) t.set("play_mode", pm.mode.name());
		var sides = new LuaTable();
		for (int i = 0; i < mode.player; i++) {
			var renderer = p.getLanerender(i);
			if (i == 1 && !p.isBattle()) renderer = p.getLanerender(0);
			if (renderer == null) continue;
			var side = new LuaTable();
			side.set("hispeed", renderer.getHispeed());
			side.set("lane_cover", renderer.getLanecover());
			side.set("bpm", renderer.getNowBPM());
			sides.set(i + 1, side);
		}
		t.set("sides", sides);
		var judge = p.getJudgeManager();
		var scores = new LuaTable();
		if (judge != null && judge.getSkinJudgments() != null) {
			for (int i = 0; i < (p.isBattle() ? 2 : 1); i++) {
				var data = judge.getScoreData(i);
				if (data == null || (i == 1 && data == judge.getScoreData(0))) continue;
				var summary = new LuaTable();
				summary.set("combo", judge.getCombo(i));
				summary.set("exscore", data.getExscore());
				summary.set("past_notes", data.getPassnotes());
				summary.set("notes", data.getNotes());
				scores.set(i + 1, summary);
			}
		}
		t.set("scores", scores);
		return t;
	}

	private LuaValue lane(int index) {
		if (!(state instanceof BMSPlayer p)) return NIL;
		var layout = p.getLaneProperty();
		if (layout == null || index < 0 || index >= layout.getLaneKeyAssign().length) return NIL;
		var judge = p.getJudgeManager();
		var history = judge == null ? null : judge.getSkinJudgments();
		var stats = history == null ? null : history.lane(index);
		if (stats == null) return NIL;
		var t = new LuaTable();
		t.set("side", layout.getLanePlayer()[index] + 1);
		t.set("offset", layout.getLaneSkinOffset()[index]);
		boolean scratch = layout.getLaneScratchAssign()[index] >= 0;
		t.set("scratch", valueOf(scratch));
		var input = p.getInputProcessor();
		var auto = judge.getAutoPresstime();
		var keys = layout.getLaneKeyAssign()[index];
		boolean pressed = false, analog = false;
		int direction = 0;
		for (int i = 0; i < keys.length; i++) {
			int key = keys[i];
			analog |= input != null && input.isAnalogInput(key);
			if ((input != null && input.getKeyState(key)) || (auto != null && auto[key] != Long.MIN_VALUE)) {
				pressed = true;
				if (scratch) direction += i == 0 ? 1 : -1;
			}
		}
		t.set("pressed", valueOf(pressed));
		t.set("analog", valueOf(analog));
		t.set("scratch_direction", direction);
		t.set("holding", valueOf(judge.getProcessingLongNote(index) != null));
		t.set("note_count", stats.notes());
		t.set("hit_count", stats.hits());
		t.set("miss_count", stats.misses());
		t.set("fast", stats.fast());
		t.set("slow", stats.slow());
		t.set("mean", stats.mean() / 1000);
		t.set("stddev", stats.deviation() / 1000);
		if (stats.last() != null) {
			t.set("judge", stats.last().judge());
			t.set("last_judge_time", stats.last().time() / 1000.0);
			t.set("last_timing", stats.last().timing() / 1000.0);
		}
		return t;
	}

	private LuaValue history(int limit) {
		if (!(state instanceof BMSPlayer p) || p.getJudgeManager() == null) return NIL;
		var log = p.getJudgeManager().getSkinJudgments();
		if (log == null) return NIL;
		var rows = new LuaTable();
		int i = 0;
		for (var event : log.recent(limit)) {
			var row = new LuaTable();
			row.set("lane", event.lane() + 1);
			row.set("side", event.side() + 1);
			row.set("judge", event.judge());
			row.set("time", event.time() / 1000.0);
			row.set("timing", event.timing() / 1000.0);
			rows.set(++i, row);
		}
		return rows;
	}

	private LuaValue gauge(int side) {
		AbstractGrooveGauge gauge;
		com.badlogic.gdx.utils.FloatArray[] samples;
		int type;
		if (state instanceof BMSPlayer p) {
			if (side != 0 && !(side == 1 && p.isBattle())) return NIL;
			gauge = p.getGauge(side);
			if (gauge == null) return NIL;
			type = gauge.getType();
			samples = p.getGaugeSamples(side);
		} else if (state instanceof AbstractResult r && side == 0) {
			gauge = r.getDisplayGauge();
			if (gauge == null) return NIL;
			type = r.getGaugeType();
			samples = r.getDisplayGaugeSamples();
		} else if (state instanceof MusicResult r && side == 1 && r.isBattleResult()) {
			gauge = r.resource.getBattleGrooveGauge();
			if (gauge == null) return NIL;
			type = gauge.getType();
			samples = r.resource.getBattleGauge();
		} else return NIL;
		if (type < 0 || type >= gauge.getGaugeTypeLength()) return NIL;
		var t = new LuaTable();
		var prop = gauge.getGauge(type).getProperty();
		t.set("type", type);
		t.set("value", side == 0 && state instanceof AbstractResult r ? r.getDisplayGaugeValue() : gauge.getValue(type));
		t.set("max", prop.max);
		t.set("border", prop.border);
		var history = new LuaTable();
		if (samples != null && type < samples.length && samples[type] != null) {
			var values = samples[type];
			for (int i = Math.max(0, values.size - 256), j = 1; i < values.size; i++)
				history.set(j++, valueOf(values.get(i)));
		}
		t.set("history", history);
		return t;
	}

	private LuaValue selection() {
		if (!(state instanceof MusicSelector s) || s.getBarManager() == null) return NIL;
		var manager = s.getBarManager();
		var t = new LuaTable();
		t.set("count", manager.getBarCount());
		t.set("position", manager.getSelectedPosition());
		t.set("sort", s.getSort());
		if (manager.getDirectoryString() != null) t.set("directory", manager.getDirectoryString());
		if (manager.getSelected() != null) {
			t.set("index", manager.getSelectedIndex() + 1);
			t.set("selected", bar(manager.getSelectedIndex()));
		}
		return t;
	}

	private LuaValue bar(int index) {
		if (!(state instanceof MusicSelector s) || s.getBarManager() == null) return NIL;
		var bar = s.getBarManager().getBarAt(index);
		if (bar == null) return NIL;
		var t = new LuaTable();
		if (bar.getTitle() != null) t.set("title", bar.getTitle());
		t.set("type", bar.getClass().getSimpleName());
		t.set("score", score(bar.getScore()));
		t.set("rival", score(bar.getRivalScore()));
		if (bar instanceof SelectableBar selectable) {
			var replay = new LuaTable();
			for (int i = 0; i < MusicSelector.REPLAY; i++) replay.set(i + 1, valueOf(selectable.existsReplay(i)));
			t.set("replay", replay);
		}
		if (bar instanceof SongBar song && song.getSongData() != null) {
			var data = song.getSongData();
			if (data.getFullArtist() != null) t.set("artist", data.getFullArtist());
			if (data.getGenre() != null) t.set("genre", data.getGenre());
			t.set("level", data.getLevel());
			t.set("difficulty", data.getDifficulty());
			t.set("mode", data.getMode());
			t.set("notes", data.getNotes());
			t.set("min_bpm", data.getMinbpm());
			t.set("max_bpm", data.getMaxbpm());
			if (data.getSha256() != null) t.set("sha256", data.getSha256());
		}
		return t;
	}

	private static LuaValue score(ScoreData score) {
		if (score == null) return NIL;
		var t = new LuaTable();
		t.set("exscore", score.getExscore());
		t.set("score", score.getRuleScore());
		t.set("max_score", score.getRuleMaxScore());
		t.set("clear", score.getClear());
		t.set("notes", score.getNotes());
		t.set("max_combo", score.getCombo());
		t.set("min_bp", score.getMinbp());
		var counts = new LuaTable();
		for (int i = 0; i < 6; i++) {
			var count = new LuaTable();
			count.set("fast", score.getJudgeCount(i, true));
			count.set("slow", score.getJudgeCount(i, false));
			counts.set(i, count);
		}
		t.set("judges", counts);
		t.set("gauge_progress", progress(score));
		t.set("next_clear", nextClear(score.getNextClear()));
		return t;
	}

	/** Absent items stay nil: an unfinished play has no final gauge values, and LR2 has fewer gauges. */
	private static LuaValue progress(ScoreData score) {
		var progress = score.getGaugeProgress();
		if (progress == null) return NIL;
		var t = new LuaTable();
		t.set("notes", progress.notes());
		if (progress.assistEasy() != null) t.set("assist_easy", progress.assistEasy());
		if (progress.easy() != null) t.set("easy", progress.easy());
		if (progress.normal() != null) t.set("normal", progress.normal());
		if (progress.hard() != null) t.set("hard", progress.hard());
		if (progress.exhard() != null) t.set("exhard", progress.exhard());
		// An assisted play could not have given these lamps.
		if (progress.possibleClear() != null && score.getAssist() == 0) t.set("possible_clear", progress.possibleClear());
		return t;
	}

	private static LuaValue nextClear(NextClear next) {
		if (next == null) return NIL;
		var t = new LuaTable();
		t.set("clear", next.clear().id);
		t.set("ready", valueOf(next.ready()));
		t.set("unit", next.countsNotes() ? "notes" : "percent");
		t.set("goal", next.goal());
		if (next.value() != null) t.set("value", next.value());
		if (next.rest() != null) t.set("rest", next.rest());
		if (next.rate() != null) t.set("rate", next.rate());
		return t;
	}

	private LuaValue result(int side) {
		if (!(state instanceof AbstractResult r)) return NIL;
		var battle = r instanceof MusicResult music && music.isBattleResult() ? music : null;
		if (side != 0 && !(side == 1 && battle != null)) return NIL;
		var current = side == 0 ? r.getDisplayScore() : battle.getBattleScore();
		if (current == null) return NIL;
		var previous = side == 0 ? r.getDisplayOldScore() : null;
		var t = new LuaTable();
		t.set("battle", valueOf(battle != null));
		t.set("player_count", battle != null ? 2 : 1);
		t.set("current", score(current));
		t.set("previous", score(previous));
		if (side == 0 && r instanceof MusicResult music) t.set("next_clear", nextClear(music.getDisplayNextClear()));
		if (previous != null) t.set("exscore_diff", current.getExscore() - previous.getExscore());
		var timing = side == 0 ? r.getTimingDistribution() : battle.getBattleTimingDistribution();
		if (timing != null && timing.getStdDev() >= 0) {
			t.set("mean", timing.getAverage());
			t.set("stddev", timing.getStdDev());
			var bins = new LuaTable();
			var counts = timing.getTimingDistribution();
			for (int i = 0; i < counts.length; i++)
				bins.set(i - timing.getArrayCenter(), valueOf(counts[i]));
			t.set("timing_distribution", bins);
		}
		return t;
	}
}

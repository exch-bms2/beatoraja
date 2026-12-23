package bms.player.beatoraja.result.skin;

import bms.player.beatoraja.MainState;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.ir.RankingData;
import bms.player.beatoraja.result.AbstractResult;
import bms.player.beatoraja.select.MusicSelector;
import bms.player.beatoraja.skin.SkinType;
import bms.player.beatoraja.skin.json.JsonSkin;
import bms.player.beatoraja.skin.json.ListSource;
import java.util.Set;

/** IRランキングの一覧。選曲画面とリザルト画面で使う */
final class RankingListSource extends ListSource {
	RankingListSource() {
		super(Set.of(SkinType.MUSIC_SELECT, SkinType.RESULT, SkinType.COURSE_RESULT), Set.of("name"),
				Set.of("rank", "exscore", "diff_exscore", "clear", "player_type", "notes", "max_combo", "min_bp"),
				Set.of("you", "rival", "other"), Set.of());
	}

	private static RankingData data(MainState state) {
		return state instanceof MusicSelector s ? s.getCurrentRankingData()
				: state instanceof AbstractResult r ? r.getRankingData() : null;
	}

	@Override protected int first(MainState state, JsonSkin.SkinList list) {
		var data = data(state);
		if (data == null || !list.scroll) return 0;
		int offset;
		// Sliders, and the wheel outside the list on the result screens, have to stop where the list does.
		if (state instanceof AbstractResult r) {
			r.setRankingRows(list.visibleRows);
			offset = r.getRankingOffset();
		} else {
			var s = (MusicSelector)state;
			s.setRankingRows(list.visibleRows);
			offset = s.getRankingOffset();
		}
		return Math.max(0, Math.min(offset, data.getTotalPlayer() - list.visibleRows));
	}

	@Override protected int count(MainState state) {
		var data = data(state);
		return data == null || data.getScore(0) == null ? 0 : data.getTotalPlayer();
	}

	@Override protected Object content(MainState state) {
		var data = data(state);
		return data == null ? null : data.getScore(0);
	}

	@Override protected String text(MainState state, int index, String field) {
		var data = data(state);
		var score = data == null ? null : data.getScore(index);
		return score == null ? "" : score.player;
	}

	@Override protected int number(MainState state, int index, String field) {
		var data = data(state);
		var score = data == null ? null : data.getScore(index);
		if (score == null) return Integer.MIN_VALUE;
		return switch (field) {
			case "rank" -> data.getScoreRanking(index);
			case "exscore" -> score.getExscore();
			case "diff_exscore" -> {
				int best = best(state);
				yield best < 0 ? Integer.MIN_VALUE : score.getExscore() - best;
			}
			case "clear" -> score.clear.id;
			case "player_type" -> data.getPlayerType(index);
			case "notes" -> score.notes;
			case "max_combo" -> score.maxcombo;
			default -> score.minbp;
		};
	}

	@Override protected boolean condition(MainState state, int index, String name) {
		var data = data(state);
		if (data == null) return false;
		int type = data.getPlayerType(index);
		return switch (name) {
			case "you" -> type == RankingData.PLAYER_YOU;
			case "rival" -> type == RankingData.PLAYER_RIVAL;
			default -> type != RankingData.PLAYER_YOU;
		};
	}

	/** Own best EX score including the result on screen, or -1 without a record. */
	private static int best(MainState state) {
		if (state instanceof AbstractResult r) return Math.max(exscore(r.getDisplayScore()), exscore(r.getDisplayOldScore()));
		return exscore(state.getScoreDataProperty().getScoreData());
	}

	private static int exscore(ScoreData score) { return score == null ? -1 : score.getExscore(); }

	@Override protected boolean hasWheel() { return true; }
	@Override protected void wheel(MainState state, JsonSkin.SkinList list, int delta) {
		var data = data(state);
		if (data == null) return;
		int first = Math.max(0, Math.min(first(state, list) - delta, data.getTotalPlayer() - list.visibleRows));
		if (state instanceof MusicSelector s) s.setRankingOffset(first);
		else ((AbstractResult)state).setRankingOffset(first);
	}
}

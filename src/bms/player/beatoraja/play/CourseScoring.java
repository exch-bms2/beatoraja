package bms.player.beatoraja.play;

import java.util.Arrays;
import java.util.Collection;

import bms.model.BMSModel;
import bms.model.Mode;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.PlayerConfig;
import bms.player.beatoraja.pattern.KeyModeConvert;
import bms.player.beatoraja.play.judge.AbstractGrooveGauge;

/**
 * 段位・コースの判定方式。1曲でも LR2 の条件に合わなければ、コース全体を beatoraja の判定方式にする。
 * LR2 の判定方式では LN は LN に固定し、ゲージの指定は使わない。段位は正規の配置だけになる。
 *
 * The scoring rule of a course. It is decided once for all songs: one unsuitable chart makes the whole course use beatoraja's rule.
 */
public final class CourseScoring {

	private CourseScoring() {
	}

	/** LR2 で実際に使うゲージ。LR2 の段位に EASY は無く、GROOVE になる。 / The gauge LR2 uses: a dan has no EASY, only GROOVE. */
	public static int lr2Gauge(CourseDataConstraint[] constraints, int gauge) {
		return CourseDataConstraint.isClassCourse(constraints) && (gauge == AbstractGrooveGauge.ASSISTEASY || gauge == AbstractGrooveGauge.EASY)
				? AbstractGrooveGauge.NORMAL : gauge;
	}

	/** 全曲のキーモードで LR2 が選ばれているか。 / Whether LR2 is the primary rule for every key mode in the course. */
	public static boolean isLr2Requested(PlayerConfig config, Collection<Mode> modes) {
		return !modes.isEmpty() && modes.stream().allMatch(mode -> mode != null
				&& config.getPrimaryScoringRule(mode) == SecondaryScoringRule.LR2);
	}

	/**
	 * 譜面を見ずに分かる条件を調べる。 / Checks the conditions that do not depend on the notes.
	 *
	 * @return LR2 を使えない理由。使えるなら空 / why LR2 cannot be used, or empty
	 */
	public static String unsupportedReason(PlayerConfig config, CourseDataConstraint[] constraints, Collection<Mode> modes) {
		for (var constraint : constraints) {
			switch (constraint) {
				case CN, HCN -> { return "Course requires CN or HCN"; }
				case NO_GOOD, NO_GREAT -> { return "Course restricts judgments"; }
				default -> {}
			}
		}
		if (config.getLongnoteMode() > 0) return "LN modifier";
		final KeyModeConvert.Setting convert = config.getKeyModeConvertSetting();
		if (modes.stream().anyMatch(mode -> convert.target(mode) != null)) return "Converted key mode";
		return "";
	}

	/**
	 * コース全体の判定方式を決める。 / Decides the rule of the whole course.
	 *
	 * @param models コースの全曲 / every chart of the course
	 * @return LR2 が主の判定方式でなければ null / null unless LR2 is the primary rule
	 */
	public static PrimaryScoringSelection resolve(PlayerConfig config, BMSModel[] models, CourseDataConstraint[] constraints) {
		final var modes = Arrays.stream(models).map(BMSModel::getMode).toList();
		if (!isLr2Requested(config, modes)) return null;
		String reason = unsupportedReason(config, constraints, modes);
		final int gauge = lr2Gauge(constraints, config.getGauge());
		for (int i = 0; reason.isEmpty() && i < models.length; i++) {
			if (!PrimaryScoringSelection.supportsLr2Course(models[i], gauge)) {
				reason = "Unsupported gauge, chart or LN format in song " + (i + 1);
			}
		}
		return new PrimaryScoringSelection(SecondaryScoringRule.LR2,
				reason.isEmpty() ? SecondaryScoringRule.LR2 : SecondaryScoringRule.BEATORAJA, reason);
	}
}

package bms.player.beatoraja.score;

import bms.model.Mode;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.ScoreData;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.SecondaryScoringRule;
import bms.player.beatoraja.play.judge.GaugeProperty;

import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.ASSISTEASY;
import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.EXHARD;
import static bms.player.beatoraja.play.judge.AbstractGrooveGauge.HARD;

/**
 * 次に更新を狙うクリアランプと、そこまでの近さ。
 *
 * <p>ゲージの選び方しだいで既に取れていたランプ({@link GaugeProgress#possibleClear})が今のランプより上なら、それを狙う。
 * なければ、今のランプの 1 つ上を狙う。EX HARD より上のランプはゲージでは決まらないので、前者のときだけ対象になる。
 *
 * <p>The clear lamp to aim for next and how close it is: a lamp that another gauge would already have given, or else the
 * one above the current lamp. Lamps above EX HARD do not depend on a gauge, so only the former can name them.
 *
 * @param clear 狙うランプ / the lamp to aim for
 * @param ready 対応するゲージを選んでいれば取れていたか / whether choosing its gauge would already have given it
 * @param value これまでの最高。HARD 系は到達ノーツ数、それ以外はゲージの残量(%)。記録がなければ null / best notes reached, or best final gauge value
 * @param goal  value の目標。HARD 系は総ノーツ数、それ以外はクリアに必要な残量(%)。なければ 0 / what value has to reach, or 0
 * @param rate  近さ(0 から 1)。1 は ready のときだけ。記録がなければ null / closeness, 1 only when ready, null without a record
 */
public record NextClear(ClearType clear, boolean ready, Double value, double goal, Double rate) {

	/** ready でない譜面の近さの上限。残量などは譜面を通して足りていても、クリアになっていない。 / A lamp not ready is never shown as reached. */
	static final double MAX_UNREADY_RATE = 0.999;

	/**
	 * @param best 自己最高。{@link ScoreData#getGaugeProgress} も見る / the personal best with its gauge progress
	 * @param mode 譜面のモード。クリアに必要な残量が変わる / chart mode, which decides the clear border
	 * @param rule スコアの判定方式 / scoring rule of the score
	 * @return 未プレイ、狙うランプがない、またはゲージを記録しない判定方式なら null / null if unplayed, or without a lamp or gauge to aim for
	 */
	public static NextClear of(ScoreData best, Mode mode, SecondaryScoringRule rule) {
		if (best == null || !supports(rule) || best.getClear() <= ClearType.NoPlay.id) return null;
		final GaugeProgress progress = best.getGaugeProgress();
		final int current = best.getClear();
		final boolean ready = progress != null && progress.possibleClear() != null && progress.possibleClear() > current;
		final int gauge = ready ? gaugeOf(progress.possibleClear()) : nextGauge(current, rule);
		if (!ready && gauge < 0) return null;
		final ClearType clear = ClearType.getClearTypeByID(ready ? progress.possibleClear() : clearOf(gauge));
		final Number value = progress != null ? valueOf(progress, gauge) : null;
		final double goal = gauge < 0 ? 0 : gauge >= HARD ? progress != null ? progress.notes() : best.getNotes() : border(rule, mode, gauge);
		final Double rate = ready ? Double.valueOf(1) : value == null || goal <= 0 ? null
				: Double.valueOf(Math.min(value.doubleValue() / goal, MAX_UNREADY_RATE));
		return new NextClear(clear, ready, value != null ? value.doubleValue() : null, goal, rate);
	}

	/** value と goal がノーツ数か。false なら % / Whether value and goal are notes rather than percent. */
	public boolean countsNotes() {
		return clear == ClearType.Hard || clear == ClearType.ExHard;
	}

	/** @return 目標までの残り(ノーツ数か %、切り上げ)。記録がなければ null / rest up to the goal, rounded up, or null without a record */
	public Integer rest() {
		if (ready) return 0;
		return value == null ? null : Math.max(1, (int) Math.ceil(goal - value));
	}

	/** @return 近さ(0 から 100、切り捨て)。記録がなければ null / closeness in percent, rounded down, or null without a record */
	public Integer percent() {
		return rate == null ? null : (int) (rate * 100);
	}

	/** ゲージの進み具合を記録する判定方式か / Whether gauge progress is recorded for the rule. */
	static boolean supports(SecondaryScoringRule rule) {
		return rule != null && rule != SecondaryScoringRule.PULSUS && rule != SecondaryScoringRule.ANGOLMOIS;
	}

	/** LR2 には ASSIST EASY と EX HARD のゲージがない。 / LR2 has no ASSIST EASY or EX HARD gauge. */
	static boolean hasGauge(SecondaryScoringRule rule, int gauge) {
		return rule != SecondaryScoringRule.LR2 || gauge != ASSISTEASY && gauge != EXHARD;
	}

	static int clearOf(int gauge) {
		return ClearType.LightAssistEasy.id + gauge;
	}

	/** クリアに必要な最終残量(%) / final gauge value needed to clear */
	static double border(SecondaryScoringRule rule, Mode mode, int gauge) {
		final BMSPlayerRule player = rule == SecondaryScoringRule.BEATORAJA ? BMSPlayerRule.getBMSPlayerRule(mode) : rule.scoreRule();
		final GaugeProperty property = player.gauge;
		return property.values[gauge].border;
	}

	private static int gaugeOf(int clear) {
		final int gauge = clear - ClearType.LightAssistEasy.id;
		return gauge >= ASSISTEASY && gauge <= EXHARD ? gauge : -1;
	}

	private static int nextGauge(int clear, SecondaryScoringRule rule) {
		for (int gauge = ASSISTEASY; gauge <= EXHARD; gauge++) {
			if (clearOf(gauge) > clear && hasGauge(rule, gauge)) return gauge;
		}
		return -1;
	}

	private static Number valueOf(GaugeProgress progress, int gauge) {
		return switch (gauge) {
			case 0 -> progress.assistEasy();
			case 1 -> progress.easy();
			case 2 -> progress.normal();
			case 3 -> progress.hard();
			case 4 -> progress.exhard();
			default -> null;
		};
	}
}

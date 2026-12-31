package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.GaugeProperty.GaugeElementProperty;
import bms.player.beatoraja.score.GaugeProgress;
import com.badlogic.gdx.math.MathUtils;

import java.util.Arrays;
import java.util.function.IntSupplier;

/** Common gauge bank and read API for play, skins and results. */
public abstract class AbstractGrooveGauge {

	public static final int ASSISTEASY = 0;
	public static final int EASY = 1;
	public static final int NORMAL = 2;
	public static final int HARD = 3;
	public static final int EXHARD = 4;
	public static final int HAZARD = 5;
	public static final int CLASS = 6;
	public static final int EXCLASS = 7;
	public static final int EXHARDCLASS = 8;

	private final int typeorg;
	private volatile int type;
	private final Gauge[] gauges;
	/** 各ゲージが尽きたときに判定済みだったノーツ数。尽きていなければ -1 / Notes judged when each gauge ran out, or -1 */
	private final int[] depletedAt;
	private IntSupplier judgedNotes = () -> 0;

	AbstractGrooveGauge(int type, Gauge[] gauges) {
		this.typeorg = this.type = type;
		this.gauges = gauges;
		depletedAt = new int[gauges.length];
		Arrays.fill(depletedAt, -1);
	}

	public static AbstractGrooveGauge create(BMSModel model, int type, GaugeConditions conditions, BMSPlayerRule rule) {
		if (rule == BMSPlayerRule.Pulsus) return new PulsusGrooveGauge(model, type, conditions.parameters(), true);
		if (rule == BMSPlayerRule.Angolmois) return new AngolmoisGrooveGauge();
		return rule == BMSPlayerRule.LunaticRave2
				? LunaticRave2GrooveGauge.create(model, type, conditions)
				: GrooveGauge.create(model, type, conditions);
	}

	/**
	 * 判定に応じてゲージを更新する
	 *
	 * @param judge
	 */
	public void update(int judge) {
		this.update(judge, 1);
	}

	public void updateJudgment(int judge, long noteMinusInputUs) {
		update(judge);
	}

	/**
	 * 判定に応じてゲージを更新する
	 *
	 * @param judge
	 */
	public void update(int judge, float rate) {
		for(Gauge gauge : gauges) {
			gauge.update(judge, rate);
		}
		recordDepletion();
	}

	public void addValue(float value) {
		for(Gauge gauge : gauges) {
			gauge.setValue(gauge.getValue() + value);
		}
		recordDepletion();
	}

	final void applyMine(double damage) {
		for (Gauge gauge : gauges) gauge.applyMine(damage);
		recordDepletion();
	}

	/** @param judgedNotes 判定済みのノーツ数。ゲージが尽きた地点として残す / notes judged so far, kept as the point where a gauge ran out */
	public final void trackDepletion(IntSupplier judgedNotes) {
		this.judgedNotes = judgedNotes;
	}

	private void recordDepletion() {
		for (int i = 0; i < gauges.length; i++) {
			if (depletedAt[i] < 0 && gauges[i].isFailed()) depletedAt[i] = judgedNotes.getAsInt();
		}
	}

	/**
	 * 進み具合を記録するゲージか。どのランプにも対応しないゲージや、増減の仕組みが違うゲージは記録しない。
	 * Whether progress is recorded for this gauge: not for gauges without a lamp or with a different mechanism.
	 */
	boolean recordsProgress(int type) {
		return false;
	}

	/**
	 * このプレイで各ゲージがどこまで進んだか。選んだゲージだけでなく、全ゲージについて求める。
	 * How far every gauge got in this play, not only the selected one.
	 *
	 * @param passed 判定済みのノーツ数 / notes judged
	 * @param notes  総ノーツ数 / total notes
	 * @param clear  このプレイのクリアタイプ / clear type of this play
	 * @return コースのゲージや、記録しない判定方式では null / null for course gauges and rules without records
	 */
	public final GaugeProgress getProgress(int passed, int notes, ClearType clear) {
		if (isCourseGauge() || notes <= 0) return null;
		boolean recorded = false;
		// 途中で終わると、NORMAL 系の最終残量も、取れていたランプも決まらない。 / Neither is known unless every note was judged.
		ClearType possible = passed >= notes ? clear : null;
		for (int i = ASSISTEASY; i <= HAZARD && i < gauges.length; i++) {
			if (!recordsProgress(i)) continue;
			recorded = true;
			if (possible != null && isAutoShiftCandidate(i) && gauges[i].cleartype.id > possible.id) possible = gauges[i].cleartype;
		}
		if (!recorded) return null;
		return new GaugeProgress(notes, finalValue(ASSISTEASY, passed, notes), finalValue(EASY, passed, notes),
				finalValue(NORMAL, passed, notes), reachedNotes(HARD, passed), reachedNotes(EXHARD, passed),
				possible != null ? possible.id : null);
	}

	private Float finalValue(int type, int passed, int notes) {
		return recordsProgress(type) && passed >= notes ? getValue(type) : null;
	}

	private Integer reachedNotes(int type, int passed) {
		if (!recordsProgress(type)) return null;
		return depletedAt[type] >= 0 ? depletedAt[type] : passed;
	}

	public float getValue() {
		return gauges[type].getValue();
	}

	public float getValue(int type) {
		return gauges[type].getValue();
	}

	public void setValue(float value) {
		for(Gauge gauge : gauges) {
			gauge.setValue(value);
		}
	}

	public void setValue(int type, float value) {
		gauges[type].setValue(value);
	}

	public boolean isQualified() {
		return gauges[type].isQualified();
	}

	public boolean isFailed() {
		return gauges[type].isFailed();
	}

	public int getType() {
		return  type;
	}

	public void setType(int type) {
		this.type = type;
	}

	/**
	 * @param gauge     プレイヤーが選んだゲージ。bestClear でなければこれより上へは移らない
	 * @param bottom    移れる下限のゲージ
	 * @param bestClear 選んだゲージより上へも移るか
	 */
	void selectAutoShiftGauge(int gauge, int bottom, boolean bestClear) {
		final boolean course = isCourseGauge();
		final int limit = bestClear ? (course ? EXHARDCLASS : HAZARD)
				: (course ? Math.min(Math.max(gauge, NORMAL) + CLASS - NORMAL, EXHARDCLASS)
						: gauge);
		int selected = course ? CLASS : Math.min(getType(), bottom);
		for (int i = selected; i <= limit; i++) {
			if (isAutoShiftCandidate(i)) selected = i;
		}
		setType(selected);
	}

	final boolean isAutoShiftCandidate(int type) {
		var candidate = getGauge(type);
		return candidate.getValue() > 0f && candidate.isQualified();
	}

	public boolean isTypeChanged() {
		return typeorg != type;
	}

	public boolean isCourseGauge() {
		return type >= CLASS && type <= EXHARDCLASS;
	}

	public int getGaugeTypeLength() {
		return gauges.length;
	}

	public ClearType getClearType() {
		return gauges[type].cleartype;
	}

	public Gauge getGauge() {
		return gauges[type];
	}

	public Gauge getGauge(int type) {
		return gauges[type];
	}

	public abstract static class Gauge {
		volatile double value;
		final GaugeElementProperty element;
		private final ClearType cleartype;

		Gauge(GaugeElementProperty element, ClearType cleartype) {
			this.element = element;
			this.value = element.init;
			this.cleartype = cleartype;
		}

		public final float getValue() {
			return (float) value;
		}

		public final void setValue(float value) {
			if (this.value > 0f) setClampedValue(value);
		}

		final void setClampedValue(double value) {
			this.value = MathUtils.clamp(value, element.min, element.max);
		}

		public abstract void update(int judge, float rate);

		void applyMine(double damage) {
			setValue(getValue() - (float) damage);
		}

		public final GaugeElementProperty getProperty() {
			return element;
		}

		public final boolean isQualified() {
			return !isFailed() && value >= element.border;
		}

		boolean isFailed() {
			return value == 0;
		}

		public final boolean isMax() {
			return value == element.max;
		}
	}
}

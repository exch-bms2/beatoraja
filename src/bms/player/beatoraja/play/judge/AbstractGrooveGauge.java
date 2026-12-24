package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.GaugeProperty.GaugeElementProperty;
import com.badlogic.gdx.math.MathUtils;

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

	AbstractGrooveGauge(int type, Gauge[] gauges) {
		this.typeorg = this.type = type;
		this.gauges = gauges;
	}

	public static AbstractGrooveGauge create(BMSModel model, int type, GaugeConditions conditions, BMSPlayerRule rule) {
		if (rule == BMSPlayerRule.Pulsus) return new PulsusGrooveGauge(model, type, conditions.parameters(), true);
		if (rule == BMSPlayerRule.Angolmois) return new AngolmoisGrooveGauge();
		return rule == BMSPlayerRule.LunaticRave2
				? new LunaticRave2GrooveGauge(model, type, conditions.parameters())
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
	}

	public void addValue(float value) {
		for(Gauge gauge : gauges) {
			gauge.setValue(gauge.getValue() + value);
		}
	}

	final void applyMine(double damage) {
		for (Gauge gauge : gauges) gauge.applyMine(damage);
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

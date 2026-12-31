package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.CourseData.CourseDataConstraint;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.GaugeProperty.GaugeElementProperty;

/**
 * LunaticRave2 gauge rules. Unsupported gauges retain their standard calculation.
 * In a course, CLASS holds GROOVE or EASY, EXCLASS holds HARD and EXHARDCLASS holds DEATH.
 */
public final class LunaticRave2GrooveGauge extends AbstractGrooveGauge {

	private static final int[] AUTO_SHIFT_ORDER = {HAZARD, HARD, NORMAL, EASY};

	LunaticRave2GrooveGauge(BMSModel model, int type, BMSPlayerRule.ChartParameters parameters) {
		super(type, createGauges(model, parameters));
	}

	private LunaticRave2GrooveGauge(int type, Gauge[] gauges) {
		super(type, gauges);
	}

	static LunaticRave2GrooveGauge create(BMSModel model, int type, GaugeConditions conditions) {
		if (conditions.courseConstraints() == null) return new LunaticRave2GrooveGauge(model, type, conditions.parameters());
		var gauges = createGauges(model, conditions.parameters());
		var rules = new LunaticRave2Rules(conditions.parameters(), model.getTotalNotes());
		boolean grade = CourseDataConstraint.isClassCourse(conditions.courseConstraints());
		int selected = mapBeatorajaGauge(type);
		int groove = !grade && selected == EASY ? EASY : NORMAL;
		int[] sources = {groove, HARD, HAZARD};
		for (int i = 0; i < sources.length; i++) {
			gauges[CLASS + i] = new CourseGauge(BMSPlayerRule.LunaticRave2.gauge.values[CLASS + i],
					ClearType.getClearTypeByGauge(sources[i]),
					rules.courseGaugeChanges(sources[i], model.getTotalNotes(), grade), sources[i] == groove);
		}
		var gauge = new LunaticRave2GrooveGauge(
				selected == HARD ? EXCLASS : selected == HAZARD ? EXHARDCLASS : CLASS, gauges);
		var previous = conditions.previous();
		if (previous != null) {
			for (int i = 0; i < previous.length; i++) {
				if (previous[i].size > 0) gauge.setValue(i, previous[i].peek());
			}
		}
		return gauge;
	}

	static int mapBeatorajaGauge(int type) {
		return switch (type) {
			case ASSISTEASY -> EASY;
			case EXHARD -> HARD;
			default -> type;
		};
	}

	@Override
	void selectAutoShiftGauge(int gauge, int bottomGauge, boolean bestClear) {
		if (isCourseGauge()) {
			super.selectAutoShiftGauge(mapBeatorajaGauge(gauge), bottomGauge, bestClear);
			return;
		}
		int bottom = Math.min(getType(), mapBeatorajaGauge(bottomGauge));
		int limit = bestClear ? HAZARD : mapBeatorajaGauge(gauge);
		for (int candidate : AUTO_SHIFT_ORDER) {
			if (candidate <= limit && candidate >= bottom && isAutoShiftCandidate(candidate)) {
				setType(candidate);
				return;
			}
		}
		setType(bottom);
	}

	/** LR2 has no ASSIST EASY or EX HARD gauge. */
	@Override
	boolean recordsProgress(int type) {
		return type == EASY || type == NORMAL || type == HARD || type == HAZARD;
	}

	private static Gauge[] createGauges(BMSModel model, BMSPlayerRule.ChartParameters parameters) {
		var rules = new LunaticRave2Rules(parameters, model.getTotalNotes());
		var properties = BMSPlayerRule.LunaticRave2.gauge.values;
		var gauges = new Gauge[properties.length];
		for (int i = 0; i < gauges.length; i++) {
			var clearType = ClearType.getClearTypeByGauge(i);
			double[] changes = rules.gaugeChanges(i, model.getTotalNotes());
			gauges[i] = changes != null
					? new LunaticRave2Gauge(properties[i], clearType, changes, i == HARD || i == HAZARD)
					: GrooveGauge.standardGauge(model, properties[i], clearType);
		}
		return gauges;
	}

	/** Starts full, is carried over to the next song and ends the course below 2%. */
	private static final class CourseGauge extends Gauge {
		private final double[] changes;
		/** LR2 keeps GROOVE and EASY at 2% after a mine even in a course. */
		private final boolean mineFloor;

		CourseGauge(GaugeElementProperty element, ClearType clearType, double[] changes, boolean mineFloor) {
			super(element, clearType);
			this.changes = changes;
			this.mineFloor = mineFloor;
		}

		@Override
		public void update(int judge, float rate) {
			if (value < 2) return;
			double change = changes[judge] * rate;
			// Unlike a single song, every gauge has the low-health correction.
			if (change < 0 && value < 32) change *= 0.6;
			change(change);
		}

		@Override
		void applyMine(double damage) {
			if (value < 2) return;
			if (mineFloor) setClampedValue(Math.max(value - damage, 2));
			else change(-damage);
		}

		/** The result screens read an ended gauge as exactly 0. */
		private void change(double change) {
			setClampedValue(value + change);
			if (value < 2) value = 0;
		}
	}

	private static final class LunaticRave2Gauge extends Gauge {
		private final double[] changes;
		private final boolean survival;

		LunaticRave2Gauge(GaugeElementProperty element, ClearType clearType, double[] changes, boolean survival) {
			super(element, clearType);
			this.changes = changes;
			this.survival = survival;
		}

		@Override
		public void update(int judge, float rate) {
			double hp = value;
			if (hp < 2) {
				value = 0;
				return;
			}
			double change = changes[judge] * rate;
			// The survival gauges' low-health correction uses the lower 2% step.
			if (survival && change < 0 && hp < 32) change *= 0.6;
			setClampedValue(hp + change);
		}

		@Override
		void applyMine(double damage) {
			// Mine damage bypasses the low-health correction.
			setClampedValue(value - damage);
		}

		@Override
		boolean isFailed() {
			return survival ? value < 2 : super.isFailed();
		}
	}
}

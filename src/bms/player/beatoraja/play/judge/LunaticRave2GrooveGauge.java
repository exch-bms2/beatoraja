package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.player.beatoraja.ClearType;
import bms.player.beatoraja.play.BMSPlayerRule;
import bms.player.beatoraja.play.judge.GaugeProperty.GaugeElementProperty;

/** LunaticRave2 single-song gauge rules. Unsupported gauges retain their standard calculation. */
public final class LunaticRave2GrooveGauge extends AbstractGrooveGauge {

	private static final int[] AUTO_SHIFT_ORDER = {HAZARD, HARD, NORMAL, EASY};

	LunaticRave2GrooveGauge(BMSModel model, int type, BMSPlayerRule.ChartParameters parameters) {
		super(type, createGauges(model, parameters));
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

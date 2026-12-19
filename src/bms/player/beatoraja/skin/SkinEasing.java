package bms.player.beatoraja.skin;

import java.util.function.DoubleUnaryOperator;

/** A curve attached to the arriving keyframe. Parsed once, never during playback. */
public final class SkinEasing {
	private SkinEasing() {}

	public static DoubleUnaryOperator parse(String name) {
		if (name.equals("linear")) return t -> t;
		if (name.startsWith("cubicBezier(") && name.endsWith(")")) {
			String[] args = name.substring(12, name.length()-1).split(",", -1);
			if (args.length != 4) throw new IllegalArgumentException(name);
			double x1 = Double.parseDouble(args[0]), y1 = Double.parseDouble(args[1]);
			double x2 = Double.parseDouble(args[2]), y2 = Double.parseDouble(args[3]);
			if (!(x1 >= 0 && x1 <= 1 && x2 >= 0 && x2 <= 1 && Double.isFinite(y1) && Double.isFinite(y2)))
				throw new IllegalArgumentException(name);
			return t -> {
				if (t == 0 || t == 1) return t;
				double lo = 0, hi = 1;
				for (int i = 0; i < 20; i++) {
					double u = (lo+hi)/2;
					if (bezier(u,x1,x2) < t) lo = u;
					else hi = u;
				}
				return bezier((lo+hi)/2,y1,y2);
			};
		}
		String prefix = name.startsWith("easeInOut") ? "easeInOut" : name.startsWith("easeOut") ? "easeOut" : "easeIn";
		if (!name.startsWith(prefix)) throw new IllegalArgumentException("Unknown easing: " + name);
		DoubleUnaryOperator in = switch (name.substring(prefix.length())) {
			case "", "Quad" -> t -> t*t;
			case "Cubic" -> t -> t*t*t;
			case "Quart" -> t -> t*t*t*t;
			case "Sine" -> t -> 1-Math.cos(t*Math.PI/2);
			case "Expo", "Exponential" -> t -> t == 0 ? 0 : Math.pow(2,10*t-10);
			case "Back" -> t -> t*t*(2.70158*t-1.70158);
			case "Elastic" -> t -> t == 0 || t == 1 ? t :
					-Math.pow(2,10*t-10)*Math.sin((10*t-10.75)*2*Math.PI/3);
			case "Bounce" -> t -> 1-bounce(1-t);
			default -> throw new IllegalArgumentException("Unknown easing: " + name);
		};
		return switch (prefix) {
			case "easeIn" -> in;
			case "easeOut" -> t -> 1-in.applyAsDouble(1-t);
			default -> t -> t < .5 ? in.applyAsDouble(2*t)/2 : 1-in.applyAsDouble(2-2*t)/2;
		};
	}

	private static double bezier(double u, double a, double b) {
		return 3*u*(1-u)*((1-u)*a+u*b)+u*u*u;
	}

	private static double bounce(double t) {
		if (t < 1/2.75) return 7.5625*t*t;
		if (t < 2/2.75) { t -= 1.5/2.75; return 7.5625*t*t+.75; }
		if (t < 2.5/2.75) { t -= 2.25/2.75; return 7.5625*t*t+.9375; }
		t -= 2.625/2.75;
		return 7.5625*t*t+.984375;
	}
}

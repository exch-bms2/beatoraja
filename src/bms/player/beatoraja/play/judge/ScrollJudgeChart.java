package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;
import bms.model.NormalNote;
import bms.model.TimeLine;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Profile;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.RankChange;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.ScrollClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/** Sets up {@link ScrollJudgeEngine} from a decoded chart, including the judge rank changes (#EXRANK, channel A0). */
final class ScrollJudgeChart {
    private ScrollJudgeChart() {}

    record Ranks(double initial, List<RankChange> changes) {}

    static ScrollJudgeEngine create(BMSModel model, Profile profile, ScrollJudgeEngine.Listener listener)
            throws IOException {
        var timelines = model.getAllTimeLines();
        var lanes = new double[model.getMode().key][];
        for (int lane = 0; lane < lanes.length; lane++) {
            int index = lane;
            lanes[lane] = Arrays.stream(timelines).filter(line -> line.getNote(index) != null).mapToDouble(line -> {
                if (!(line.getNote(index) instanceof NormalNote)) {
                    throw new IllegalArgumentException("Only taps are supported");
                }
                return line.getSection();
            }).toArray();
        }
        var ranks = ranks(model, profile.rankPercent());
        return new ScrollJudgeEngine(clock(timelines), lanes, ranks.initial, ranks.changes, profile, listener);
    }

    static ScrollClock clock(TimeLine[] timelines) {
        return new ScrollClock(Arrays.stream(timelines).mapToLong(TimeLine::getMicroTime).toArray(),
                Arrays.stream(timelines).mapToLong(TimeLine::getMicroStop).toArray(),
                Arrays.stream(timelines).mapToDouble(TimeLine::getSection).toArray(),
                Arrays.stream(timelines).mapToDouble(TimeLine::getBPM).toArray());
    }

    /** #RANK and #DEFEXRANK override each other in file order. Anything undefined or out of range means 100%. */
    static Ranks ranks(BMSModel model, double[] rankPercent) throws IOException {
        var boundaries = Arrays.stream(model.getAllTimeLines()).filter(TimeLine::getSectionLine)
                .mapToDouble(TimeLine::getSection).toArray();
        var definitions = new HashMap<String, Double>();
        var lines = BmsSourceLines.read(model);
        double initial = 100;
        for (String line : lines) {
            String[] command = line.split("\\s+", 2);
            if (command.length != 2) continue;
            if (command[0].equals("#RANK")) {
                double rank = number(command[1]);
                initial = rank == Math.rint(rank) && rank >= 0 && rank < rankPercent.length
                        ? rankPercent[(int) rank] : 100;
            } else if (command[0].equals("#DEFEXRANK")) {
                initial = number(command[1]) > 0 ? number(command[1]) : 100;
            } else if (command[0].matches("#EXRANK[0-9A-Z]{2}") && number(command[1]) > 0) {
                definitions.put(command[0].substring(7), number(command[1]));
            }
        }
        var changes = new ArrayList<RankChange>();
        for (String line : lines) {
            if (!line.matches("#[0-9]{3}A0:.*")) continue;
            int measure = Integer.parseInt(line.substring(1, 4));
            if (measure >= boundaries.length) continue;
            double start = boundaries[measure];
            double length = measure + 1 < boundaries.length ? boundaries[measure + 1] - start : lastLength(lines, measure);
            String data = line.substring(7).strip().split("\\s+", 2)[0];
            int count = data.length() / 2;
            for (int i = 0; i < count; i++) {
                var percent = definitions.get(data.substring(i * 2, i * 2 + 2));
                if (percent != null) changes.add(new RankChange(start + length * i / count, percent));
            }
        }
        changes.sort(Comparator.comparingDouble(RankChange::position));
        return new Ranks(initial, List.copyOf(changes));
    }

    /** No boundary follows the last measure, so its length is only in the text. */
    private static double lastLength(List<String> lines, int measure) {
        String command = String.format("#%03d02:", measure);
        double length = 1;
        for (String line : lines) if (line.startsWith(command)) length = number(line.substring(7));
        return length > 0 ? length : 1;
    }

    private static double number(String value) {
        try {
            return Double.parseDouble(value.strip());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }
}

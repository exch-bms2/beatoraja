package bms.player.beatoraja.play;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.model.LongNote;
import bms.model.MineNote;
import bms.model.Mode;
import bms.model.Note;
import bms.player.beatoraja.BMSPlayerMode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;

import static bms.player.beatoraja.play.AbstractGrooveGauge.*;

/**
 * Plays random inputs through the LunaticRave2 rule and through OpenLR2's own code, and compares every result.
 * Opt-in: see scripts/openlr2-compare/README.md.
 */
public final class OpenLr2Comparison {
    /** Our gauge types in the order of OpenLR2's gauge numbers. */
    private static final int[] GAUGES = {NORMAL, HARD, HAZARD, EASY};
    /** beatoraja adds up whole microseconds; OpenLR2 keeps a double. */
    private static final int ROUNDING_US = 20;
    private static final Mode[] MODES = {Mode.BEAT_7K, Mode.BEAT_5K, Mode.BEAT_14K, Mode.BEAT_10K, Mode.POPN_9K};

    private record Edge(int ms, int lane, boolean down) {}

    private record ChartNote(int lane, long us, long endUs, int mine) {
        static final Comparator<ChartNote> ORDER = Comparator.comparingInt(ChartNote::lane).thenComparingLong(ChartNote::us);

        boolean isSame(ChartNote other) {
            return lane == other.lane && mine == other.mine && near(us, other.us) && near(endUs, other.endUs);
        }
        /** Judging truncates to milliseconds, so a rounding difference matters only across a millisecond. */
        boolean isSameMs(ChartNote other) { return us / 1_000 == other.us / 1_000 && endUs / 1_000 == other.endUs / 1_000; }
        private static boolean near(long a, long b) { return Math.abs(a - b) <= ROUNDING_US; }
    }

    /** Everything that a poll can change, after the poll. */
    private record State(int ms, String counts, int combo, int maxCombo, double[] gauges) {
        boolean matches(State other) {
            return ms == other.ms && sameResult(other);
        }
        boolean sameResult(State other) {
            return counts.equals(other.counts) && combo == other.combo && maxCombo == other.maxCombo
                    && Arrays.equals(gauges, other.gauges);
        }
        @Override public String toString() {
            return ms + " ms " + counts + " combo " + combo + "/" + maxCombo + " gauges " + Arrays.toString(gauges);
        }
    }

    private record Play(List<State> states, int endMs, boolean closed) {}
    private record Reference(List<ChartNote> notes, Play play) {}

    /**
     * MATCH: every poll agrees. ORDER: some polls differ, but the final judgments, combo and gauges agree.
     * ROUNDING: the result differs and a note time falls in another millisecond. CHART: notes differ.
     * JUDGE: the result differs. FRAME: uneven frames change the judgments or the maximum combo.
     */
    private enum Outcome { MATCH, ORDER, ROUNDING, CHART, JUDGE, FRAME, SKIPPED }
    private record Result(Outcome outcome, String detail) {}

    private final Path oracle;
    private final Path output;

    private OpenLr2Comparison(Path oracle, Path output) {
        this.oracle = oracle;
        this.output = output;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            throw new IllegalArgumentException("ORACLE OUTPUT_DIRECTORY SEED COUNT [CHART_OR_DIRECTORY...]");
        }
        var comparison = new OpenLr2Comparison(Path.of(args[0]).toAbsolutePath(), Path.of(args[1]).toAbsolutePath());
        Files.createDirectories(comparison.output);
        long seed = Long.parseLong(args[2]);
        int count = Integer.parseInt(args[3]);
        boolean passed = args.length == 4 ? comparison.generated(seed, count)
                : comparison.existing(seed, count, Arrays.asList(args).subList(4, args.length));
        if (!passed) throw new AssertionError("Differences found; cases saved in " + comparison.output);
    }

    private boolean generated(long seed, int count) throws Exception {
        var tally = new Tally("generated charts");
        for (int i = 0; i < count; i++) {
            var random = new Random(seed * 1_000_003 + i);
            var mode = MODES[i % MODES.length];
            String name = "seed" + seed + "-" + i;
            var chart = output.resolve(name + (mode == Mode.POPN_9K ? ".pms" : ".bms"));
            Files.writeString(chart, chart(mode, random), StandardCharsets.US_ASCII);
            var result = compare(chart, name, i / MODES.length % GAUGES.length, random);
            tally.add(name + " " + mode, result);
            if (result.outcome() == Outcome.MATCH) Files.delete(chart);
        }
        return tally.report(true);
    }

    /** Checks charts already on disk, which also covers timing and layouts that the generator does not produce. */
    private boolean existing(long seed, int limit, List<String> roots) throws Exception {
        var charts = new ArrayList<Path>();
        for (String root : roots) {
            try (var files = Files.walk(Path.of(root))) {
                files.filter(file -> file.toString().toLowerCase().matches(".*\\.(bms|bme|bml|pms)")).forEach(charts::add);
            }
        }
        Collections.sort(charts);
        Collections.shuffle(charts, new Random(seed));
        var tally = new Tally("existing charts");
        for (int i = 0; i < Math.min(limit, charts.size()); i++) {
            var random = new Random(seed * 1_000_003 + i);
            tally.add(charts.get(i).toString(), compare(charts.get(i), "seed" + seed + "-" + i, i % GAUGES.length, random));
        }
        return tally.report(false);
    }

    private static final class Tally {
        private final String title;
        private final TreeMap<Outcome, Integer> counts = new TreeMap<>();
        private final TreeMap<String, Integer> skipped = new TreeMap<>();
        Tally(String title) { this.title = title; }

        void add(String name, Result result) {
            counts.merge(result.outcome(), 1, Integer::sum);
            if (result.outcome() == Outcome.SKIPPED) skipped.merge(result.detail(), 1, Integer::sum);
            else if (result.outcome() != Outcome.MATCH && counts.get(result.outcome()) <= 10) {
                System.out.println(result.outcome() + " " + name + "\n  " + result.detail().replace("\n", "\n  "));
            }
        }

        boolean report(boolean sameCharts) {
            System.out.println("OpenLR2 comparison, " + title + ": " + counts + (skipped.isEmpty() ? "" : " skipped: " + skipped));
            return counts.getOrDefault(Outcome.JUDGE, 0) == 0 && counts.getOrDefault(Outcome.FRAME, 0) == 0
                    && (!sameCharts || counts.getOrDefault(Outcome.CHART, 0) == 0) && counts.getOrDefault(Outcome.MATCH, 0) > 0;
        }
    }

    private Result compare(Path chart, String name, int lr2Gauge, Random random) throws Exception {
        byte[] data = Files.readAllBytes(chart);
        if (new String(data, StandardCharsets.ISO_8859_1).toUpperCase().contains("#RANDOM")) {
            return new Result(Outcome.SKIPPED, "#RANDOM");
        }
        var model = decode(chart, data);
        if (model == null) return new Result(Outcome.SKIPPED, "not decoded");
        if (model.getTotalNotes() == 0) return new Result(Outcome.SKIPPED, "no notes");
        if (model.getLastNoteTime() > 600_000) return new Result(Outcome.SKIPPED, "over 10 minutes");
        var mode = model.getMode();
        var parameters = BMSPlayerRule.ChartParameters.fromBms(model);
        if (BMSPlayerRule.select(BMSPlayerRule.LunaticRave2, model, mode, BMSPlayerMode.PLAY, false, GAUGES[lr2Gauge],
                parameters) != BMSPlayerRule.LunaticRave2) return new Result(Outcome.SKIPPED, "not eligible");
        if (hasMineOnlyLane(model)) return new Result(Outcome.SKIPPED, "lane with mines only");

        int endMs = model.getLastNoteTime() + 2_000;
        var edges = edges(model, random);
        var reference = runOracle(chart, name, mode, lr2Gauge, endMs, edges);
        if (reference == null) return new Result(Outcome.SKIPPED, "not loaded by OpenLR2");
        if (startsWithNote(model) && isShifted(reference.notes(), notes(model))) {
            return new Result(Outcome.SKIPPED, "OpenLR2 adds a measure before a note at the very start");
        }
        String chartDifference = firstDifference(reference.notes(), notes(model));
        if (chartDifference != null) return new Result(Outcome.CHART, chartDifference);

        // One update per millisecond, as the oracle polls.
        var play = play(decode(chart, data), parameters, lr2Gauge, endMs, edges, null);
        String difference = difference(reference.play(), play);
        if (difference != null && reference.play().closed() == play.closed()
                && last(reference.play()).sameResult(last(play))) return new Result(Outcome.ORDER, difference);
        if (difference != null && crossesMillisecond(reference.notes(), notes(model))) {
            return new Result(Outcome.ROUNDING, difference);
        }
        if (difference != null) return new Result(Outcome.JUDGE, difference + "\n" + "edges: " + output.resolve(name + ".edges"));
        // Uneven frames, as in the game. The order within a frame may differ, so compare what is saved.
        if (!reference.play().closed()) {
            var framed = play(decode(chart, data), parameters, lr2Gauge, endMs, edges, random);
            var expected = last(play);
            var actual = last(framed);
            if (framed.closed() || !expected.counts().equals(actual.counts()) || expected.maxCombo() != actual.maxCombo()) {
                return new Result(Outcome.FRAME, "1 ms updates: " + expected + "\nframes:       " + actual);
            }
        }
        Files.deleteIfExists(output.resolve(name + ".edges"));
        return new Result(Outcome.MATCH, "");
    }

    private static State last(Play play) {
        return play.states().isEmpty() ? new State(0, "", 0, 0, new double[0]) : play.states().get(play.states().size() - 1);
    }

    private static BMSModel decode(Path chart, byte[] data) {
        return new BMSDecoder().decode(data, chart.getFileName().toString(),
                chart.toString().toLowerCase().endsWith(".pms"), new int[0]);
    }

    /** OpenLR2 judges unused array slots as notes after a lane that never had a playable note. */
    private static boolean hasMineOnlyLane(BMSModel model) {
        for (var lane : model.getLanes()) {
            var notes = lane.getNotes();
            if (notes.length > 0 && Arrays.stream(notes).allMatch(MineNote.class::isInstance)) return true;
        }
        return false;
    }

    private static int lr2Lane(Mode mode, int lane) {
        if (mode == Mode.POPN_9K) return lane + 1;
        int lanes = mode.key / mode.player;
        return lane / lanes * 10 + (lane % lanes + 1) % lanes;
    }

    private static List<ChartNote> notes(BMSModel model) {
        var result = new ArrayList<ChartNote>();
        for (int lane = 0; lane < model.getMode().key; lane++) {
            for (Note note : model.getLanes()[lane].getNotes()) {
                if (note instanceof LongNote ln && ln.isEnd()) continue;
                result.add(new ChartNote(lr2Lane(model.getMode(), lane), note.getMicroTime(),
                        note instanceof LongNote ln ? ln.getPair().getMicroTime() : -1,
                        note instanceof MineNote mine ? (int) mine.getDamage() : -1));
            }
        }
        result.sort(ChartNote.ORDER);
        return result;
    }

    private static boolean crossesMillisecond(List<ChartNote> expected, List<ChartNote> actual) {
        for (int i = 0; i < expected.size(); i++) if (!expected.get(i).isSameMs(actual.get(i))) return true;
        return false;
    }

    /** Invisible notes count too. */
    private static boolean startsWithNote(BMSModel model) {
        for (var timeline : model.getAllTimeLines()) {
            if (timeline.getMicroTime() != 0) continue;
            for (int lane = 0; lane < model.getMode().key; lane++) {
                if (timeline.getNote(lane) != null || timeline.getHiddenNote(lane) != null) return true;
            }
        }
        return false;
    }

    private static boolean isShifted(List<ChartNote> expected, List<ChartNote> actual) {
        if (expected.size() != actual.size()) return false;
        long shift = expected.get(0).us() - actual.get(0).us();
        for (int i = 0; i < expected.size(); i++) {
            if (!ChartNote.near(expected.get(i).us(), actual.get(i).us() + shift)) return false;
        }
        return shift > ROUNDING_US;
    }

    private static String firstDifference(List<ChartNote> expected, List<ChartNote> actual) {
        for (int i = 0; i < Math.max(expected.size(), actual.size()); i++) {
            var left = i < expected.size() ? expected.get(i) : null;
            var right = i < actual.size() ? actual.get(i) : null;
            if (left == null || right == null || !left.isSame(right)) {
                return "notes " + expected.size() + "/" + actual.size() + "\nOpenLR2:   " + left + "\nbeatoraja: " + right;
            }
        }
        return null;
    }

    private static String difference(Play expected, Play actual) {
        for (int i = 0; i < Math.max(expected.states().size(), actual.states().size()); i++) {
            var left = i < expected.states().size() ? expected.states().get(i) : null;
            var right = i < actual.states().size() ? actual.states().get(i) : null;
            if (left == null || right == null || !left.matches(right)) {
                return "after:     " + (i == 0 ? "start" : expected.states().get(i - 1)) + "\nOpenLR2:   " + left
                        + "\nbeatoraja: " + right;
            }
        }
        return expected.closed() == actual.closed() && expected.endMs() == actual.endMs() ? null
                : "end: OpenLR2 " + expected.endMs() + " " + expected.closed() + ", beatoraja " + actual.endMs() + " " + actual.closed();
    }

    private Reference runOracle(Path chart, String name, Mode mode, int gauge, int endMs, List<Edge> edges) throws Exception {
        var input = output.resolve(name + ".edges");
        var text = new StringBuilder();
        for (var edge : edges) {
            text.append(edge.ms()).append(' ').append(lr2Lane(mode, edge.lane())).append(' ').append(edge.down() ? 1 : 0).append('\n');
        }
        Files.writeString(input, text);
        int keys = mode == Mode.BEAT_5K ? 5 : mode == Mode.BEAT_7K ? 7 : mode == Mode.POPN_9K ? 9 : mode == Mode.BEAT_10K ? 10 : 14;
        var process = new ProcessBuilder(oracle.toString(), chart.toString(), String.valueOf(keys), String.valueOf(gauge),
                String.valueOf(endMs)).redirectInput(input.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        var notes = new ArrayList<ChartNote>();
        var states = new ArrayList<State>();
        int[] counts = new int[6];
        int end = -1;
        boolean closed = false;
        try (var lines = process.inputReader(StandardCharsets.US_ASCII)) {
            for (String line; (line = lines.readLine()) != null;) {
                var field = line.split(" ");
                switch (field[0]) {
                    case "N" -> notes.add(new ChartNote(Integer.parseInt(field[1]), micros(field[2]),
                            field[3].equals("-1") ? -1 : micros(field[3]), Integer.parseInt(field[4])));
                    case "J" -> counts[5 - Integer.parseInt(field[3])]++;
                    case "M" -> counts[5]++;
                    case "S" -> states.add(new State(Integer.parseInt(field[1]), Arrays.toString(counts), Integer.parseInt(field[2]),
                            Integer.parseInt(field[3]), Arrays.stream(field, 4, 8).mapToDouble(Double::parseDouble).toArray()));
                    case "E" -> {
                        end = Integer.parseInt(field[1]);
                        closed = field[2].equals("closed");
                    }
                    default -> { }
                }
            }
        }
        int exit = process.waitFor();
        if (exit == 3) return null;
        if (exit != 0 || end < 0) throw new IOException("oracle exit code " + exit + " for " + chart);
        notes.sort(ChartNote.ORDER);
        return new Reference(notes, new Play(states, end, closed));
    }

    private static long micros(String ms) {
        // beatoraja keeps whole microseconds.
        return (long) (Double.parseDouble(ms) * 1_000);
    }

    private static Play play(BMSModel model, BMSPlayerRule.ChartParameters parameters, int lr2Gauge, int endMs,
                             List<Edge> edges, Random frames) throws Exception {
        BMSPlayerRule.validate(model);
        var fixture = new KeyboardJudgeCompatibilityTest.Fixture(model, true, BMSPlayerRule.LunaticRave2, parameters,
                GAUGES[lr2Gauge]);
        int[][] keys = new LaneProperty(model.getMode()).getLaneKeyAssign();
        var judge = fixture.judge;
        var states = new ArrayList<State>();
        String previous = counts(judge);
        int next = 0;
        for (int ms = 0; ms <= endMs; ms = ms == endMs ? ms + 1 : Math.min(endMs, ms + (frames == null ? 1 : 1 + frames.nextInt(34)))) {
            if (fixture.gauge.isFailed()) return new Play(states, ms, true);
            for (; next < edges.size() && edges.get(next).ms() <= ms; next++) {
                var edge = edges.get(next);
                fixture.input.setKeyState(keys[edge.lane()][0], edge.down(), edge.ms() * 1_000L);
            }
            judge.update(ms * 1_000L);
            String counts = counts(judge);
            if (counts.equals(previous)) continue;
            previous = counts;
            states.add(new State(ms, counts, judge.getCombo(), judge.getScoreData().getCombo(),
                    Arrays.stream(GAUGES).mapToDouble(type -> fixture.gauge.getGauge(type).value).toArray()));
        }
        return new Play(states, endMs + 1, false);
    }

    private static String counts(AbstractJudgeManager judge) {
        int[] counts = new int[6];
        for (int i = 0; i < counts.length; i++) counts[i] = judge.getJudgeCount(i);
        return Arrays.toString(counts);
    }

    /** Presses near most notes, with misses, early empty presses, early LN releases and holds through mines. */
    private static List<Edge> edges(BMSModel model, Random random) {
        var edges = new ArrayList<Edge>();
        double spread = new double[]{8, 20, 60}[random.nextInt(3)];
        double error = new double[]{0.02, 0.2, 0.6}[random.nextInt(3)];
        for (int lane = 0; lane < model.getMode().key; lane++) {
            long free = 1;
            for (Note note : model.getLanes()[lane].getNotes()) {
                if (note instanceof LongNote ln && ln.isEnd()) continue;
                boolean mine = note instanceof MineNote;
                if (mine && random.nextInt(3) != 0) continue;
                long offset = Math.round(random.nextGaussian() * spread);
                if (random.nextDouble() < error) {
                    switch (random.nextInt(4)) {
                        case 0 -> offset = random.nextInt(441) - 220;
                        case 1 -> offset = -random.nextInt(1_100);
                        case 2 -> offset = boundary(random);
                        default -> { continue; }
                    }
                }
                long press = note.getMicroTime() / 1_000 + offset;
                if (press < free) continue;
                long release = press + 1 + random.nextInt(120);
                if (note instanceof LongNote ln && random.nextDouble() >= error) {
                    release = ln.getPair().getMicroTime() / 1_000 + Math.round(random.nextGaussian() * 70);
                } else if (random.nextInt(20) == 0) {
                    release += random.nextInt(1_500);
                }
                release = Math.max(release, press + 1);
                edges.add(new Edge((int) press, lane, true));
                edges.add(new Edge((int) release, lane, false));
                free = release + 1;
            }
        }
        edges.sort(Comparator.comparingInt(Edge::ms).thenComparingInt(Edge::lane));
        return edges;
    }

    private static int boundary(Random random) {
        int[] windows = {8, 15, 18, 21, 24, 30, 40, 60, 100, 120, 200};
        int offset = windows[random.nextInt(windows.length)] + random.nextInt(3) - 1;
        return random.nextBoolean() ? offset : -offset;
    }

    private static String chart(Mode mode, Random random) {
        var bms = new StringBuilder("#PLAYER ").append(mode.player == 2 ? 3 : 1).append("\n#WAV01 silent.wav\n");
        boolean timing = random.nextInt(3) == 0;
        bms.append("#BPM ").append(timing ? 60 + random.nextInt(240) : 120).append('\n');
        if (random.nextInt(6) != 0) bms.append("#RANK ").append(random.nextInt(5)).append('\n');
        if (random.nextInt(4) != 0) bms.append("#TOTAL ").append(60 + random.nextInt(500)).append(random.nextInt(4) == 0 ? ".7" : "").append('\n');
        if (timing) bms.append("#BPM01 ").append(50 + random.nextInt(4_000) / 10.0).append("\n#STOP01 ").append(1 + random.nextInt(96)).append('\n');
        int measures = 2 + random.nextInt(12);
        int step = new int[]{1, 2, 4, 8, 12}[random.nextInt(5)];
        double density = 0.1 + random.nextDouble() * 0.6;
        double longNotes = random.nextInt(3) == 0 ? 0 : random.nextDouble() * 0.4;
        double mines = random.nextInt(2) == 0 ? 0 : random.nextDouble() * 0.2;
        for (int measure = 1; timing && measure <= measures; measure++) {
            if (random.nextInt(4) == 0) bms.append(line(measure, 8, slots(random.nextInt(192), "01")));
            if (random.nextInt(4) == 0) bms.append(line(measure, 9, slots(random.nextInt(192), "01")));
            if (random.nextInt(4) == 0) bms.append(String.format("#%03d02:%s%n", measure, new String[]{"0.5", "0.75", "1.25", "1.1"}[random.nextInt(4)]));
        }
        for (int channel : channels(mode)) {
            var normal = new String[measures][192];
            var hold = new String[measures][192];
            var mine = new String[measures][192];
            for (int at = random.nextInt(step * 4); at < measures * 192; at += step * (1 + random.nextInt(8))) {
                double kind = random.nextDouble();
                if (random.nextDouble() > density) continue;
                if (kind < longNotes) {
                    int end = at + step * (1 + random.nextInt(24));
                    if (end >= measures * 192) break;
                    hold[at / 192][at % 192] = hold[end / 192][end % 192] = "01";
                    at = end;
                } else if (kind < longNotes + mines) {
                    mine[at / 192][at % 192] = random.nextInt(8) == 0 ? "ZZ" : String.format("%02d", 1 + random.nextInt(20));
                } else {
                    normal[at / 192][at % 192] = "01";
                }
            }
            for (int measure = 0; measure < measures; measure++) {
                bms.append(line(measure + 1, channel, normal[measure]));
                bms.append(line(measure + 1, channel + 40, hold[measure]));
                // Mine channels are D1-D9 and E1-E9.
                String data = line(measure + 1, channel, mine[measure]);
                if (!data.isEmpty()) bms.append(data, 0, 4).append(channel < 20 ? 'D' : 'E').append(channel % 10).append(data.substring(6));
            }
            // Ends every lane with a playable note and fixes the key mode.
            bms.append(line(measures + 1 + random.nextInt(2), channel, slots(random.nextInt(192), "01")));
        }
        return bms.toString();
    }

    private static int[] channels(Mode mode) {
        return switch (mode) {
            case BEAT_5K -> new int[]{11, 12, 13, 14, 15, 16};
            case BEAT_7K -> new int[]{11, 12, 13, 14, 15, 16, 18, 19};
            case BEAT_10K -> new int[]{11, 12, 13, 14, 15, 16, 21, 22, 23, 24, 25, 26};
            case BEAT_14K -> new int[]{11, 12, 13, 14, 15, 16, 18, 19, 21, 22, 23, 24, 25, 26, 28, 29};
            default -> new int[]{11, 12, 13, 14, 15, 22, 23, 24, 25};
        };
    }

    private static String[] slots(int position, String value) {
        var slots = new String[192];
        slots[position] = value;
        return slots;
    }

    private static String line(int measure, int channel, String[] slots) {
        if (Arrays.stream(slots).allMatch(java.util.Objects::isNull)) return "";
        var line = new StringBuilder(String.format("#%03d%02d:", measure, channel));
        for (String slot : slots) line.append(slot == null ? "00" : slot);
        return line.append('\n').toString();
    }
}

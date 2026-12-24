package bms.player.beatoraja.play.judge;

import bms.model.BMSDecoder;
import bms.model.BMSModel;
import bms.model.Mode;
import bms.model.NormalNote;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Pick;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Profile;
import bms.player.beatoraja.play.judge.ScrollJudgeEngine.Scroll;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Charts that measure the judge windows of other players, and the evaluation of the results.
 *
 * <p>Notes are slightly further apart than the presses (604 and 600 ms), so every note is hit 4 ms earlier than the one
 * before. After two whole cycles each timing has occurred equally often, whatever the delay between the chart and the
 * input is. The number of judgments on the result screen is therefore proportional to the width of the window.
 */
public final class JudgeSweepTest {
    static final int PRESS_MS = 600;
    private static final int LANE = 6, LEAD_IN = 6, CYCLES = 2;
    private static final String COLUMNS = "case\ttrial\ttotals\truns\tremarks";
    private static final double[] RANK_PERCENT = {48, 64, 100, 120, 160};

    enum Shape { PLAIN, BPM_CHANGE, STOP }

    record Sweep(String id, int bpm, int stepMs, String rank, Shape shape) {
        int notes() { return CYCLES * PRESS_MS / stepMs; }
        int noteMs() { return PRESS_MS + stepMs; }
    }

    static final List<Sweep> SWEEPS = List.of(
            new Sweep("sweep-120", 120, 4, "#RANK 2", Shape.PLAIN),
            new Sweep("sweep-120-fine", 120, 2, "#RANK 2", Shape.PLAIN),
            new Sweep("sweep-60", 60, 4, "#RANK 2", Shape.PLAIN),
            new Sweep("sweep-240", 240, 4, "#RANK 2", Shape.PLAIN),
            new Sweep("sweep-rank0", 120, 4, "#RANK 0", Shape.PLAIN),
            new Sweep("sweep-rank1", 120, 4, "#RANK 1", Shape.PLAIN),
            new Sweep("sweep-rank3", 120, 4, "#RANK 3", Shape.PLAIN),
            new Sweep("sweep-rank4", 120, 4, "#RANK 4", Shape.PLAIN),
            new Sweep("sweep-defexrank50", 120, 4, "#DEFEXRANK 50", Shape.PLAIN),
            new Sweep("sweep-bpmchange", 120, 4, "#RANK 2", Shape.BPM_CHANGE),
            new Sweep("sweep-stop", 120, 4, "#RANK 2", Shape.STOP));

    /** Gauge charts are played once by autoplay (recovery) and once without input (damage). */
    record GaugeChart(int notes, Integer total) {
        String id() { return "gauge-n" + notes + "-total" + (total == null ? "none" : total); }
    }

    static final List<GaugeChart> GAUGES = List.of(new GaugeChart(160, 200), new GaugeChart(160, 400),
            new GaugeChart(400, 200), new GaugeChart(400, 400), new GaugeChart(800, 200), new GaugeChart(800, 400),
            new GaugeChart(400, null));

    /** Window limits in ms; the best grade is assumed to be centered because the input delay is unknown. */
    record Windows(double cycleMs, double stepMs, double[] earlyMs, double[] lateMs) {}

    public static void main(String[] args) throws Exception {
        charts();
        roundTrip();
        rejectsBadInput();
        if (args.length == 2 && args[0].equals("--export")) {
            export(Path.of(args[1]));
        } else if (args.length == 2 && args[0].equals("--observations")) {
            evaluate(Files.readAllLines(Path.of(args[1]), StandardCharsets.UTF_8)).forEach(System.out::println);
        } else if (args.length != 0) {
            throw new IllegalArgumentException("Use --export DIR or --observations FILE");
        }
        System.out.println("JudgeSweepTest passed (" + SWEEPS.size() + " sweeps and " + GAUGES.size() + " gauge charts)");
    }

    // ---- Charts

    private static String header(String title, int bpm, String rank, Integer total) {
        return "#PLAYER 1\n#TITLE " + title + "\n#ARTIST beatoraja test\n#BPM " + bpm + "\n#PLAYLEVEL 1\n" + rank + "\n"
                + (total == null ? "" : "#TOTAL " + total + "\n")
                + "#OPTION 774:EXTRA_OFF\n#OPTION 774:GAMELEVEL_NORMAL\n#WAV01 note-a.wav\n\n";
    }

    /** Puts every note at the start of a measure, so that players which round positions within a measure do not matter. */
    static String sweepChart(Sweep sweep) {
        var text = new StringBuilder(header("Judge " + sweep.id, sweep.bpm, sweep.rank, 400));
        if (sweep.shape == Shape.STOP) text.append("#STOP01 12\n");
        // The last 100 ms before a note run at twice the BPM, or a 125 ms #STOP ends 75 ms before the note.
        double[] measures = switch (sweep.shape) {
            case PLAIN -> new double[]{length(sweep.noteMs(), sweep.bpm)};
            case BPM_CHANGE -> new double[]{length(sweep.noteMs() - 100, sweep.bpm), length(100, sweep.bpm * 2)};
            case STOP -> new double[]{length(sweep.noteMs() - 200, sweep.bpm), length(75, sweep.bpm)};
        };
        int measure = LEAD_IN;
        for (int note = 0; note < sweep.notes(); note++) {
            line(text, measure, "19", "01");
            for (int part = 0; part < measures.length; part++, measure++) {
                line(text, measure, "02", String.format(Locale.ROOT, "%.6f", measures[part]).replaceAll("0+$", ""));
                if (sweep.shape == Shape.BPM_CHANGE) {
                    line(text, measure, "03", String.format("%02X", part == 0 ? sweep.bpm : sweep.bpm * 2));
                } else if (sweep.shape == Shape.STOP && part == 1) {
                    line(text, measure, "09", "01");
                }
            }
        }
        check(measure < 999, sweep.id + ": too many measures");
        return text.toString();
    }

    private static double length(double ms, int bpm) { return ms * bpm / 240_000; }

    private static void line(StringBuilder text, int measure, String channel, String data) {
        text.append(String.format("#%03d%s:%s\n", measure, channel, data));
    }

    private static String gaugeChart(GaugeChart chart) {
        var text = new StringBuilder(header("Judge " + chart.id(), 120, "#RANK 2", chart.total));
        for (int i = 0; i < chart.notes / 16; i++) line(text, 2 + i, "19", "01".repeat(16));
        return text.toString();
    }

    private static BMSModel decode(String name, String text) {
        var model = new BMSDecoder().decode(text.getBytes(StandardCharsets.US_ASCII), name + ".bme", false, new int[0]);
        check(model != null && model.getMode() == Mode.BEAT_7K, name + ": not a 7KEY chart");
        return model;
    }

    private static List<Long> noteTimes(BMSModel model) {
        return Arrays.stream(model.getAllTimeLines()).filter(line -> line.getNote(LANE) instanceof NormalNote)
                .map(line -> line.getMicroTime()).toList();
    }

    private static void charts() {
        for (var sweep : SWEEPS) {
            var times = noteTimes(decode(sweep.id, sweepChart(sweep)));
            check(times.size() == sweep.notes(), sweep.id + ": notes " + times.size());
            for (int i = 1; i < times.size(); i++) {
                long expected = times.get(0) + i * sweep.noteMs() * 1_000L;
                check(Math.abs(times.get(i) - expected) <= 50, sweep.id + ": note " + i + " at " + times.get(i)
                        + " instead of " + expected);
            }
        }
        for (var gauge : GAUGES) {
            check(decode(gauge.id(), gaugeChart(gauge)).getTotalNotes() == gauge.notes, gauge.id() + ": notes");
        }
    }

    // ---- Evaluation

    /** @param grades judgments of all notes in order, 0 being the best and {@code windows} a miss */
    static Windows windows(int[] grades, int windows, int stepMs) {
        int cycle = grades.length / CYCLES;
        var centers = new ArrayList<Double>();
        // A pass ends where the best grade did not occur for a quarter of a cycle.
        int first = -1, last = -1;
        for (int i = 0; i <= grades.length; i++) {
            boolean end = i == grades.length;
            if (last >= 0 && (end || i - last > cycle / 4)) {
                centers.add((first + last) / 2.0);
                first = last = -1;
            }
            if (!end && grades[i] == 0) {
                if (first < 0) first = i;
                last = i;
            }
        }
        if (centers.isEmpty()) throw new IllegalArgumentException("The best grade never occurred");
        // Three passes mean that the first and the last one are cut off by the ends of the chart.
        if (centers.size() == 3) centers = new ArrayList<>(centers.subList(1, 2));
        // Two complete passes show how far apart the clocks of the input and the player are.
        double distance = centers.size() == 2 ? centers.get(1) - centers.get(0) : cycle;
        double cycleMs = distance * stepMs, unit = PRESS_MS / distance;

        double[] early = new double[windows], late = new double[windows];
        int[] earlyCount = new int[windows], lateCount = new int[windows];
        int earlySides = 0, lateSides = 0;
        double half = distance / 2;
        for (double center : centers) {
            boolean hasLate = center - half >= -.5, hasEarly = center + half <= grades.length - .5;
            if (hasLate) lateSides++;
            if (hasEarly) earlySides++;
            for (int i = 0; i < grades.length; i++) {
                if (grades[i] >= windows || Math.abs(i - center) > half) continue;
                if (i < center && hasLate) lateCount[grades[i]]++;
                if (i > center && hasEarly) earlyCount[grades[i]]++;
            }
        }
        if (earlySides == 0 || lateSides == 0) throw new IllegalArgumentException("No complete pass");
        int best = 0;
        for (int grade : grades) if (grade == 0) best++;
        double earlyLimit = best * unit / grades.length * distance / 2, lateLimit = earlyLimit;
        early[0] = late[0] = earlyLimit;
        for (int i = 1; i < windows; i++) {
            early[i] = earlyLimit += earlyCount[i] * unit / earlySides;
            late[i] = lateLimit += lateCount[i] * unit / lateSides;
        }
        return new Windows(cycleMs, unit, early, late);
    }

    /** One result line per observation. The first line of the file names the grades from best to worst. */
    static List<String> evaluate(List<String> rows) {
        rows = rows.stream().map(row -> row.replace("\uFEFF", "")).filter(row -> !row.isBlank()).toList();
        if (rows.size() < 2 || !rows.get(0).startsWith("# grades:") || !rows.get(1).equals(COLUMNS)) {
            throw new IllegalArgumentException("Expected '# grades: BEST ... WORST' and the header " + COLUMNS);
        }
        var names = List.of(rows.get(0).substring("# grades:".length()).strip().split("\\s+"));
        var results = new ArrayList<String>();
        for (int line = 2; line < rows.size(); line++) {
            var row = rows.get(line).split("\t", -1);
            var sweep = row.length == 5 ? SWEEPS.stream().filter(s -> s.id.equals(row[0])).findFirst().orElse(null) : null;
            if (sweep == null) throw new IllegalArgumentException("Invalid observation: " + rows.get(line));
            String prefix = sweep.id + " trial " + row[1];
            if (!row[2].equals("-")) {
                var counts = new int[names.size()];
                for (String item : row[2].strip().split("\\s+")) {
                    var parts = item.split("=");
                    counts[grade(names, parts[0])] += Integer.parseInt(parts[1]);
                }
                // Presses that hit nothing may add to the worst grade, so only that one can exceed the notes.
                int hits = Arrays.stream(counts, 0, counts.length - 1).sum();
                if (hits > sweep.notes()) throw new IllegalArgumentException(prefix + ": more judgments than notes");
                var text = new StringBuilder(prefix + " total width [ms]:");
                double width = 0;
                for (int i = 0; i + 1 < counts.length; i++) {
                    width += (double) counts[i] * PRESS_MS / sweep.notes();
                    text.append(String.format(Locale.ROOT, " %s %.1f", names.get(i), width));
                }
                results.add(text.append(String.format(Locale.ROOT, " (+-%.1f)", (double) sweep.stepMs)).toString());
            }
            if (!row[3].equals("-")) {
                var grades = new ArrayList<Integer>();
                for (String item : row[3].strip().split("\\s+")) {
                    var parts = item.split("\\*");
                    int grade = grade(names, parts[0]);
                    for (int i = parts.length == 1 ? 1 : Integer.parseInt(parts[1]); i > 0; i--) grades.add(grade);
                }
                if (grades.size() != sweep.notes()) {
                    throw new IllegalArgumentException(prefix + ": " + grades.size() + " notes instead of " + sweep.notes());
                }
                var windows = windows(grades.stream().mapToInt(i -> i).toArray(), names.size() - 1, sweep.stepMs);
                var text = new StringBuilder(prefix + " late/early limit [ms]:");
                for (int i = 0; i + 1 < names.size(); i++) {
                    text.append(String.format(Locale.ROOT, " %s -%.1f/+%.1f", names.get(i), windows.lateMs[i], windows.earlyMs[i]));
                }
                results.add(text.append(String.format(Locale.ROOT, " (+-%.1f, cycle %.1f ms)", windows.stepMs, windows.cycleMs))
                        .toString());
            }
        }
        return results;
    }

    private static int grade(List<String> names, String name) {
        int grade = names.indexOf(name);
        if (grade < 0) throw new IllegalArgumentException("Unknown grade " + name);
        return grade;
    }

    // ---- Simulated measurements

    /** Plays a sweep on the engine. The presses have an unknown delay, a clock that runs off, and optional jitter. */
    private static int[] play(Sweep sweep, Profile profile, long delayUs, double clockRate, int jitterUs) throws IOException {
        var path = Files.createTempDirectory("judge-sweep-").resolve(sweep.id + ".bme");
        try {
            Files.writeString(path, sweepChart(sweep));
            var model = new BMSDecoder().decode(path.toFile());
            var grades = new int[sweep.notes()];
            Arrays.fill(grades, -1);
            var engine = ScrollJudgeChart.create(model, profile, (lane, index, grade, distance, us) -> {
                check(lane == LANE && grades[index] == -1, "A note was judged twice");
                grades[index] = grade;
            });
            long end = noteTimes(model).get(sweep.notes() - 1) + 1_000_000;
            var random = new Random(1);
            for (int i = 0; ; i++) {
                long us = delayUs + Math.round(i * PRESS_MS * 1_000L * clockRate)
                        + (jitterUs == 0 ? 0 : random.nextInt(jitterUs * 2) - jitterUs);
                if (us > end) break;
                if (us >= 0) engine.press(LANE, us);
            }
            engine.advance(end);
            return grades;
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(path.getParent());
        }
    }

    private static Sweep sweep(String id) {
        return SWEEPS.stream().filter(s -> s.id.equals(id)).findFirst().orElseThrow();
    }

    /** Arbitrary windows, not those of any player: the evaluation has to find whatever was put in. */
    private static void roundTrip() throws IOException {
        double[] early = {20, 45, 90, 170}, late = {20, 50, 110, 150};
        var linked = new Profile(Scroll.BPM_LINKED, 0, early, late, RANK_PERCENT, Pick.NEAREST);
        var fixed = new Profile(Scroll.FIXED, 120, early, late, RANK_PERCENT, Pick.NEAREST);
        for (long delay : new long[]{0, 37_000, 151_300, 299_000, 300_500, 444_000, 599_000}) {
            for (double rate : new double[]{1, 1.0001, .9999}) {
                expect(sweep("sweep-120"), linked, delay, rate, 0, 1, 1);
            }
            expect(sweep("sweep-120"), linked, delay, 1, 8_000, 1, 1);
            expect(sweep("sweep-120-fine"), linked, delay, 1, 0, 1, 1);
            for (String id : List.of("sweep-60", "sweep-240")) {
                expect(sweep(id), linked, delay, 1, 0, 1, 1);
                expect(sweep(id), fixed, delay, 1, 0, 120.0 / sweep(id).bpm, 1);
            }
            for (int rank = 0; rank < 4; rank++) {
                if (rank != 2) expect(sweep("sweep-rank" + rank), linked, delay, 1, 0, 1, RANK_PERCENT[rank] / 100);
            }
            expect(sweep("sweep-defexrank50"), linked, delay, 1, 0, 1, .5);
        }
        // 170 ms early is 90 ms before the BPM doubles at 100 ms: the distance at the old BPM is 2 * 100 + 70 = 270 ms.
        var change = windows(play(sweep("sweep-bpmchange"), linked, 20_000, 1, 0), 4, 4);
        check(Math.abs(change.earlyMs[3] - 100) <= 8, "A BPM change has to shorten the early window: " + change.earlyMs[3]);
        // The #STOP lasts from 200 to 75 ms before the note, and the distance stays 75 ms meanwhile.
        var stop = windows(play(sweep("sweep-stop"), linked, 20_000, 1, 0), 4, 4);
        check(Math.abs(stop.earlyMs[2] - 215) <= 8, "A #STOP has to extend the early window: " + stop.earlyMs[2]);
    }

    private static void expect(Sweep sweep, Profile profile, long delay, double rate, int jitter, double bpmScale,
                               double rankScale) throws IOException {
        // Wider windows would reach the next press, and the sweep could not tell them apart.
        if ((profile.earlyMs()[3] + profile.lateMs()[3]) * bpmScale * rankScale >= PRESS_MS) return;
        var grades = play(sweep, profile, delay, rate, jitter);
        String name = sweep.id + " " + profile.scroll() + " delay " + delay + " rate " + rate + " jitter " + jitter;
        var found = windows(grades, 4, sweep.stepMs);
        double tolerance = 2 * sweep.stepMs + (jitter > 0 ? 4 : 0);
        var counts = new int[5];
        for (int grade : grades) counts[grade]++;
        // Totals cannot be corrected for clocks that run apart: the sweep then covers slightly more or less than its cycles.
        double drift = Math.abs(rate - 1) * sweep.notes() * sweep.noteMs() / CYCLES;
        double width = 0;
        for (int i = 0; i < 4; i++) {
            double scale = bpmScale * rankScale;
            close(found.earlyMs[i], profile.earlyMs()[i] * scale, tolerance, name + " early " + i);
            close(found.lateMs[i], profile.lateMs()[i] * scale, tolerance, name + " late " + i);
            width += (double) counts[i] * PRESS_MS / sweep.notes();
            close(width, (profile.earlyMs()[i] + profile.lateMs()[i]) * scale, tolerance + drift, name + " width " + i);
        }
    }

    private static void close(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message + ": " + actual + " instead of " + expected);
    }

    private static void rejectsBadInput() {
        String head = "# grades: COOL GREAT GOOD BAD POOR";
        var lines = evaluate(List.of(head, COLUMNS,
                "sweep-120\t1\tCOOL=20 GREAT=30 GOOD=50 BAD=60 POOR=140\t-\t-",
                "sweep-120\t2\t-\tPOOR*30 BAD*10 GREAT*20 COOL*10 GREAT*20 BAD*10 POOR*100 BAD GREAT*20 COOL*10 GREAT*20 BAD POOR*48\t-"));
        check(lines.size() == 2 && lines.get(0).contains("COOL 40.0 GREAT 100.0 GOOD 200.0 BAD 320.0")
                && lines.get(1).contains("COOL -"), "Evaluation output: " + lines);
        for (String row : List.of("sweep-120\t1\tCOOL=301\t-\t-", "sweep-120\t1\t-\tCOOL*299\t-", "sweep-120\t1\tJUST=1\t-\t-",
                "unknown\t1\t-\t-\t-")) {
            try {
                evaluate(List.of(head, COLUMNS, row));
            } catch (IllegalArgumentException expected) {
                continue;
            }
            throw new AssertionError("Accepted an invalid observation: " + row);
        }
    }

    private static void export(Path directory) throws IOException {
        Files.createDirectories(directory);
        var cases = new ArrayList<String>();
        cases.add("case\tnotes\tplay\tseconds");
        for (var sweep : SWEEPS) {
            Files.writeString(directory.resolve(sweep.id + ".bme"), sweepChart(sweep), StandardCharsets.US_ASCII);
            cases.add(sweep.id + "\t" + sweep.notes() + "\tmetronome " + PRESS_MS + " ms\t"
                    + Math.round(sweep.notes() * sweep.noteMs() / 1_000.0 + LEAD_IN * 240.0 / sweep.bpm));
        }
        for (var gauge : GAUGES) {
            Files.writeString(directory.resolve(gauge.id() + ".bme"), gaugeChart(gauge), StandardCharsets.US_ASCII);
            cases.add(gauge.id() + "\t" + gauge.notes + "\tautoplay, then no input\t" + (4 + gauge.notes / 8));
        }
        Files.write(directory.resolve("cases.tsv"), cases, StandardCharsets.UTF_8);
        Files.write(directory.resolve("note-a.wav"), Nanasi1552ComparisonTest.tone(440, 22));
        Files.copy(Path.of("scripts/judge-sweep/metronome.ps1"), directory.resolve("metronome.ps1"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        // Never overwrite measurement data when regenerating the charts.
        var observations = directory.resolve("observations-template.tsv");
        if (Files.notExists(observations)) {
            Files.writeString(observations, "# grades: COOL GREAT GOOD BAD POOR\n" + COLUMNS + "\n");
        }
        System.out.println("Exported judge sweep charts: " + directory.toAbsolutePath());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

package bms.player.beatoraja.pattern;

import bms.model.*;
import bms.player.beatoraja.PlaySide;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.stream.IntStream;

/** 7KEY・9KEY RANDOM の配置の採点と、LUCK の範囲に入るシードの抽選を確認する。 */
public final class LaneLuckTest {
    public static void main(String[] args) throws Exception {
        var trill = decode("#00111:0100010001000100\n#00112:0001000100010001\n#00211:0100010001000100\n#00212:0001000100010001\n");
        ranks(trill);
        draws(trill);
        separatesTrill(trill);
        separatesScratch();
        sidesAreMirrored();
        unchangedChart();
        nineKeyChords();
        nineKeyStream();
        nineKeyHold();
        nineKeyDraws();
        check(LaneLuck.supports(Mode.POPN_9K, 2) && !LaneLuck.supports(Mode.POPN_9K, 8) && !LaneLuck.supports(Mode.POPN_5K, 2)
                && LaneLuck.supports(Mode.BEAT_7K, 2) && !LaneLuck.supports(Mode.BEAT_7K, 1) && !LaneLuck.supports(Mode.BEAT_7K, 8)
                && !LaneLuck.supports(Mode.BEAT_14K, 2) && !LaneLuck.supports(Mode.BEAT_5K, 2) && !LaneLuck.supports(null, 2),
                "LUCK applies to 7KEY and 9KEY RANDOM only");
        System.out.println("LaneLuckTest passed");
    }

    private static void ranks(BMSModel model) {
        var luck = LaneLuck.create(model, PlaySide.P1);
        var seen = new HashSet<Integer>();
        double sum = 0;
        for (long seed = 0; seen.size() < 5040; seed++) {
            int[] lanes = LaneLuck.shuffle(7, seed);
            if (!seen.add(code(lanes))) continue;
            check(luck.cost(lanes) > 0, "Every arrangement is scored");
            check(luck.percent(lanes) >= 1 && luck.percent(lanes) <= 100, "Percent range");
            sum += luck.rank(lanes);
        }
        check(Math.abs(sum / 5040 - 0.5) < 1e-9, "Ranks, ties included, average to the middle");
    }

    private static void draws(BMSModel model) {
        var luck = LaneLuck.create(model, PlaySide.P1);
        var random = new java.util.Random(1);
        double[] cost = new double[5];
        for (var tier : RandomLuck.values()) {
            for (int i = 0; i < 200; i++) {
                long seed = luck.draw(tier, () -> random.nextInt(1 << 24));
                check(seed >= 0 && seed < 1 << 24, "Seeds stay in the range IR and replays store");
                // The seed alone must reproduce the arrangement through the ordinary RANDOM option.
                var modifier = new LaneShuffleModifier.LaneRandomShuffleModifier(0, false);
                modifier.setSeed(seed);
                int[] played = modifier.makeRandom(new int[]{0, 1, 2, 3, 4, 5, 6}, model);
                check(played.length == 8 && played[7] == 7, "Scratch stays");
                int[] drawn = LaneLuck.shuffle(7, seed);
                check(IntStream.range(0, 7).allMatch(k -> played[k] == drawn[k]), "RANDOM reproduces the drawn arrangement");
                cost[tier.id()] += luck.cost(drawn);
            }
        }
        check(cost[0] <= cost[1] && cost[1] < cost[2] && cost[2] < cost[3] && cost[3] <= cost[4], "Tiers are ordered");
        check(luck.draw(RandomLuck.NORMAL, () -> 1234) == 1234, "NORMAL keeps the first seed");
        check(RandomLuck.get(-1) == RandomLuck.NORMAL && RandomLuck.get(5) == RandomLuck.NORMAL
                && RandomLuck.get(4) == RandomLuck.GREAT_LOSE, "Unknown settings fall back to NORMAL");
        for (var tier : RandomLuck.values()) check(tier.label(100).contains(tier.label()) && tier.label(100).contains("100%"), "Labels");
    }

    /** 1 鍵と 2 鍵のトリルは、当たりでは両手に分かれ、外れでは片手に固まる */
    private static void separatesTrill(BMSModel model) {
        for (var side : PlaySide.values()) {
            var luck = LaneLuck.create(model, side);
            int split = side == PlaySide.P1 ? 3 : 4;
            for (int i = 0; i < 100; i++) {
                int[] win = LaneLuck.shuffle(7, luck.draw(RandomLuck.GREAT_WIN, PatternModifier::newSeed));
                int[] lose = LaneLuck.shuffle(7, luck.draw(RandomLuck.GREAT_LOSE, PatternModifier::newSeed));
                check(position(win, 0) < split != position(win, 1) < split, "A win splits the trill between hands");
                check(position(lose, 0) < split == position(lose, 1) < split, "A loss keeps the trill in one hand");
            }
        }
    }

    /** 皿と同時に来る鍵盤は、当たりでは皿の反対の手に来る */
    private static void separatesScratch() throws Exception {
        var model = decode("#00116:0100010001000100\n#00111:0100010001000100\n#00216:0100010001000100\n#00211:0100010001000100\n");
        for (var side : PlaySide.values()) {
            var luck = LaneLuck.create(model, side);
            int split = side == PlaySide.P1 ? 3 : 4;
            for (int i = 0; i < 100; i++) {
                int[] win = LaneLuck.shuffle(7, luck.draw(RandomLuck.GREAT_WIN, PatternModifier::newSeed));
                int[] lose = LaneLuck.shuffle(7, luck.draw(RandomLuck.GREAT_LOSE, PatternModifier::newSeed));
                check(position(win, 0) < split == (side == PlaySide.P2), "A win keeps keys away from the scratch hand");
                check(position(lose, 0) < split == (side == PlaySide.P1), "A loss puts keys on the scratch hand");
            }
        }
    }

    /** 2P の採点は、1P の採点の左右を逆にしたものになる */
    private static void sidesAreMirrored() throws Exception {
        var text = new StringBuilder();
        var random = new java.util.Random(5);
        for (int measure = 1; measure < 9; measure++) for (String lane : new String[]{"11", "12", "13", "14", "15", "18", "19", "16"}) {
            text.append(String.format("#%03d%s:", measure, lane));
            for (int i = 0; i < 16; i++) text.append(random.nextInt(4) == 0 ? "01" : "00");
            text.append('\n');
        }
        for (String lane : new String[]{"51", "55", "59"}) text.append("#009" + lane + ":0100000100010001\n");
        text.append("#00912:0101010101010101\n#00914:0001000100010001\n");
        var model = decode(text.toString());
        var first = LaneLuck.create(model, PlaySide.P1);
        var second = LaneLuck.create(model, PlaySide.P2);
        for (long seed = 0; seed < 5000; seed++) {
            int[] lanes = LaneLuck.shuffle(7, seed);
            int[] mirrored = IntStream.range(0, 8).map(i -> i < 7 ? lanes[6 - i] : 7).toArray();
            double a = first.cost(lanes), b = second.cost(mirrored);
            check(Math.abs(a - b) < 1e-6 * a, "Mirrored sides score alike");
        }
        check(first.spread() > 1.05, "Arrangements differ");
    }

    private static void unchangedChart() throws Exception {
        var luck = LaneLuck.create(decode("#00116:01\n"), PlaySide.P1);
        check(luck.percent(LaneLuck.shuffle(7, 1)) == 50 && luck.spread() == 1, "A chart without keys ranks everything in the middle");
        check(luck.draw(RandomLuck.GREAT_WIN, () -> 77) == 77, "A chart without keys accepts any seed");
    }

    /** 9KEY の同時押しは、隣り合えば当たり、両手で届かなければ外れになる */
    private static void nineKeyChords() throws Exception {
        var luck = LaneLuck.create(nineKeys("#00111:01010101\n#00112:01010101\n#00113:01010101\n"), PlaySide.P1);
        check(luck.cost(buttons(0, 1, 2)) < luck.cost(buttons(0, 1, 8)), "One hand is lighter than two far hands");
        check(luck.cost(buttons(0, 1, 8)) < luck.cost(buttons(0, 3, 8)), "Two hands are lighter than a stretch");
        check(luck.cost(buttons(0, 3, 6)) < luck.cost(buttons(0, 4, 8)), "A stretch is lighter than an impossible chord");
        check(Math.abs(luck.cost(buttons(0, 1, 5)) - luck.cost(buttons(8, 7, 3))) < 1e-9, "Mirrored chords score alike");
        for (int i = 0; i < 100; i++) {
            check(!impossible(luck.shuffle(luck.draw(RandomLuck.GREAT_WIN, PatternModifier::newSeed))), "A win has no impossible chord");
            check(impossible(luck.shuffle(luck.draw(RandomLuck.GREAT_LOSE, PatternModifier::newSeed))), "A loss has impossible chords");
        }
    }

    /** 単発の高速な連なりは、隣接より左右の手に分かれる方が当たりになる */
    private static void nineKeyStream() throws Exception {
        var luck = LaneLuck.create(nineKeys("#00111:0100010001000100\n#00112:0001000100010001\n"), PlaySide.P1);
        check(luck.cost(buttons(2, 6, 4)) < luck.cost(buttons(2, 3, 4)), "Alternating hands beat neighbouring buttons in a fast stream");
    }

    /** LN を押さえている間は、残りの手だけで届くかを見る */
    private static void nineKeyHold() throws Exception {
        var luck = LaneLuck.create(nineKeys("#00151:01000001\n#00112:00010100\n#00113:00010100\n"), PlaySide.P1);
        check(luck.cost(buttons(0, 6, 7)) < luck.cost(buttons(4, 0, 8)), "Chords on both sides of a held note are out of reach");
    }

    private static void nineKeyDraws() throws Exception {
        var text = new StringBuilder();
        var random = new java.util.Random(7);
        for (int measure = 1; measure < 9; measure++) for (String lane : new String[]{"11", "12", "13", "14", "15", "22", "23", "24", "25"}) {
            text.append(String.format("#%03d%s:", measure, lane));
            for (int i = 0; i < 16; i++) text.append(random.nextInt(5) == 0 ? "01" : "00");
            text.append('\n');
        }
        var model = nineKeys(text.toString());
        var luck = LaneLuck.create(model, PlaySide.P1);
        var again = LaneLuck.create(model, PlaySide.P2);
        double[] rank = new double[5];
        for (var tier : RandomLuck.values()) for (int i = 0; i < 100; i++) {
            long seed = luck.draw(tier, () -> random.nextInt(1 << 24));
            check(seed >= 0 && seed < 1 << 24, "Seeds stay in the range IR and replays store");
            var modifier = new LaneShuffleModifier.LaneRandomShuffleModifier(0, false);
            modifier.setSeed(seed);
            check(java.util.Arrays.equals(modifier.makeRandom(IntStream.range(0, 9).toArray(), model), luck.shuffle(seed)),
                    "RANDOM reproduces the drawn arrangement");
            check(luck.percent(luck.shuffle(seed)) == again.percent(again.shuffle(seed)), "An arrangement keeps its rank between plays");
            rank[tier.id()] += luck.rank(luck.shuffle(seed)) / 100;
        }
        check(rank[0] <= 0.05 && rank[1] <= 0.25 && rank[2] > 0.3 && rank[2] < 0.7 && rank[3] >= 0.75 && rank[4] >= 0.95,
                "Tiers draw from their ranges " + java.util.Arrays.toString(rank));
    }

    /** 元の 1〜3 番ボタンを指定した位置に置く 9KEY の配置 */
    private static int[] buttons(int... places) {
        int[] lanes = new int[9];
        java.util.Arrays.fill(lanes, -1);
        for (int i = 0; i < places.length; i++) lanes[places[i]] = i;
        for (int i = 0, source = places.length; i < 9; i++) if (lanes[i] < 0) lanes[i] = source++;
        return lanes;
    }

    /** 元の 1〜3 番ボタンが、片手 3 ボタンの両手では届かないか */
    private static boolean impossible(int[] lanes) {
        int[] places = IntStream.range(0, 9).filter(i -> lanes[i] < 3).toArray();
        return places[1] - places[0] > 2 && places[2] - places[1] > 2;
    }

    private static BMSModel nineKeys(String notes) throws Exception {
        var file = Files.createTempFile("lane-luck-", ".pms");
        try {
            Files.writeString(file, "#PLAYER 3\n#BPM 150\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n" + notes);
            var model = ChartDecoder.getDecoder(file).decode(file);
            check(model.getMode() == Mode.POPN_9K, "9KEY fixture");
            return model;
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static int position(int[] lanes, int source) {
        for (int i = 0; i < 7; i++) if (lanes[i] == source) return i;
        throw new AssertionError("Missing lane");
    }

    private static int code(int[] lanes) {
        int result = 0;
        for (int i = 0; i < 7; i++) result = result * 7 + lanes[i];
        return result;
    }

    private static BMSModel decode(String notes) throws Exception {
        var file = Files.createTempFile("lane-luck-", ".bme");
        try {
            Files.writeString(file, "#PLAYER 1\n#BPM 150\n#RANK 2\n#TOTAL 400\n#WAV01 a.wav\n#009D9:01\n" + notes);
            var model = ChartDecoder.getDecoder(file).decode(file);
            check(model.getMode() == Mode.BEAT_7K, "The mine makes the fixture a 7KEY chart");
            return model;
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

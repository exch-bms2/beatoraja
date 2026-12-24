package bms.player.beatoraja.play.judge;

import bms.model.BMSModel;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Re-reads the BMS text of a decoded chart for commands that the shared decoder does not keep. */
final class BmsSourceLines {
    private BmsSourceLines() {}

    /** The stripped, upper-case command lines on the #RANDOM branches selected when the chart was decoded. */
    static List<String> read(BMSModel model) throws IOException {
        var info = model.getChartInformation();
        if (info == null || info.source == null || info.source.location().toLowerCase(Locale.ROOT).endsWith(".bmson")) {
            throw new IllegalArgumentException("A BMS source is required");
        }
        String text;
        try (var stream = info.source.openStream()) {
            // All metadata read here is ASCII, irrespective of the title/artist encoding.
            text = new String(stream.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
        int randomIndex = 0;
        var active = new ArrayList<String>();
        var random = new ArrayDeque<Integer>();
        var skip = new ArrayDeque<Boolean>();
        for (String raw : text.split("\\R")) {
            String line = raw.strip().toUpperCase(Locale.ROOT);
            if (!line.startsWith("#")) continue;
            String[] command = line.split("\\s+", 2);
            if (command[0].equals("#RANDOM")) {
                if (info.selectedRandoms == null || randomIndex >= info.selectedRandoms.length) {
                    throw new IllegalArgumentException("Missing selected BMS random branch");
                }
                random.push(info.selectedRandoms[randomIndex++]);
            } else if (command[0].equals("#IF")) {
                skip.push(random.isEmpty() || random.peek() != Integer.parseInt(command[1]));
            } else if (command[0].equals("#ENDIF")) {
                if (!skip.isEmpty()) skip.pop();
            } else if (command[0].equals("#ENDRANDOM")) {
                if (!random.isEmpty()) random.pop();
            } else if (command[0].equals("#ELSE") || command[0].equals("#ELSEIF")
                    || command[0].equals("#SETRANDOM")) {
                // The shared decoder does not implement these branches, so its notes may differ from other players.
                throw new IllegalArgumentException("Unsupported BMS branch: " + command[0]);
            } else if (skip.isEmpty() || !skip.peek()) {
                active.add(line);
            }
        }
        return active;
    }
}

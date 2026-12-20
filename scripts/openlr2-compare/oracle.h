// The part shared by both oracles: reads the arguments and key edges, polls once per millisecond and prints.
//
// Usage: openlr2-oracle CHART KEYMODE GAUGE END_MS < edges
//   KEYMODE 5, 7, 9, 10 or 14; GAUGE 0 GROOVE, 1 HARD, 2 DEATH, 3 EASY
//   edges: "<ms> <lane> <1 press | 0 release>", sorted by ms, at most one per lane and ms
// Output:
//   T <total notes>
//   N <lane> <time ms> <LN end ms, or -1> <mine damage, or -1>
//   J <ms> <lane> <0 empty POOR, 1 POOR, 2 BAD, 3 GOOD, 4 GREAT, 5 PGREAT>
//   M <ms> <lane> <damage>
//   S <ms> <combo> <max combo> <GROOVE> <HARD> <DEATH> <EASY>    after each poll with a J or M
//   E <ms> <closed | end>
#pragma once
#include <cstdio>
#include <cstdlib>
#include <iostream>

static int pollMs, pollLane;
static bool changed;

// Implemented by each oracle.
static bool load(const char* chart, int keymode, int gauge);
static int totalNotes();
static void printNotes();
static void poll(const int (&key)[20]);  // 0 up, 1 pressed now, 2 held, 3 released now
static double hp(int gauge);
static void printCombo();

// LR2 records every judgment and mine hit as replay data, in the order it applies them.
static void printReplayData(int op, int value) {
    if (op == 210 || op == 211) std::printf("J %d %d %d\n", pollMs, pollLane, value);
    else if (op == 214 || op == 215) std::printf("M %d %d %d\n", pollMs, pollLane, value);
    else return;
    changed = true;
}

template<class Lane> void printLane(int lane, const Lane& column) {
    for (int i = 0; i < column.count; i++) {
        const auto& note = column.notes[i];
        std::printf("N %d %.17g %.17g %d\n", lane, note.realTiming,
                note.realTiming < note.realTiming_ln ? note.realTiming_ln : -1.0, note.mine > 0 ? note.mine : -1);
    }
}

int main(int argc, char** argv) {
    if (argc != 5) {
        std::fprintf(stderr, "usage: openlr2-oracle CHART KEYMODE GAUGE END_MS < edges\n");
        return 2;
    }
    const int gauge = std::atoi(argv[3]), endMs = std::atoi(argv[4]);
    if (!load(argv[1], std::atoi(argv[2]), gauge) || totalNotes() <= 0) {
        std::fprintf(stderr, "openlr2-oracle: cannot load %s\n", argv[1]);
        return 3;
    }
    std::printf("T %d\n", totalNotes());
    printNotes();

    bool held[20]{};
    int nextMs, nextLane, nextPress;
    const auto read = [&] { return static_cast<bool>(std::cin >> nextMs >> nextLane >> nextPress); };
    bool more = read();
    const char* reason = "end";
    for (pollMs = 0; pollMs <= endMs; pollMs++) {
        // ProcGame checks the gauge before each pass over the lanes.
        if (hp(gauge) < 2.0) {
            reason = "closed";
            break;
        }
        int key[20];
        for (int lane = 0; lane < 20; lane++) key[lane] = held[lane] ? 2 : 0;
        for (; more && nextMs <= pollMs; more = read()) {
            if (nextMs != pollMs || nextLane < 0 || nextLane >= 20 || held[nextLane] == (nextPress != 0)
                    || key[nextLane] % 2 == 1) {
                std::fprintf(stderr, "openlr2-oracle: bad edge %d %d %d\n", nextMs, nextLane, nextPress);
                return 4;
            }
            held[nextLane] = nextPress != 0;
            key[nextLane] = nextPress ? 1 : 3;
        }
        changed = false;
        poll(key);
        if (changed) {
            std::printf("S %d ", pollMs);
            printCombo();
            std::printf(" %.17g %.17g %.17g %.17g\n", hp(0), hp(1), hp(2), hp(3));
        }
    }
    std::printf("E %d %s\n", pollMs, reason);
    std::fflush(stdout);
    std::_Exit(0);  // skip the destructors of game: they release resources that were never loaded
}

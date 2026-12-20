// Runs OpenLR2's own chart loader, judging and gauges without a window, audio or database.
// The OpenLR2 sources are compiled unmodified from a checkout supplied by the user.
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
#include "En_audio.h"
#include "En_fileutil.h"
#include "En_timer.h"
#include "LR2_bmsload.h"
#include "LR2_replay.h"
#include "Scene04_Play.h"

#include <iostream>
#include <memory>

// Functions of OpenLR2 files that are not compiled, reachable only through audio, ghosts and IR.
int ApplySoundFX(AUDIO*, int, bool) { return 0; }
int PlaySound(AUDIO*, SOUNDDATA*, FMOD_CHANNELGROUP*, int) { return 0; }
int StopSound(AUDIO*, SOUNDDATA*) { return 0; }
int ReleaseSound(AUDIO*, SOUNDDATA*) { return 0; }
int LoadSound(AUDIO*, SOUNDDATA*, CSTR, bool) { return 0; }
CUSTOMIR_MANAGER::~CUSTOMIR_MANAGER() = default;
RANKING::RANKING() {}
NETWORK::NETWORK() {}
int PLAYSCORE::InitJudgeQueue() { return 0; }
int PLAYSCORE::ResetJudgeQueue(int) { return 0; }
int PLAYSCORE::AddJudgeQueue(char) { return 0; }
int PLAYSCORE::DealJudgeFromQueue() { return 1; }  // non-zero: the caller polls until the queue is empty
int PLAYSCORE::SetScore(PLAYERSTATUS*, char) { return 0; }

namespace {
int pollMs, pollLane;
bool changed;
}

// OpenLR2 records every judgment and mine hit here, in the order it applies them.
int AddReplayData(REPLAY*, int, uchar op, short value) {
    if (op == 210 || op == 211) std::printf("J %d %d %d\n", pollMs, pollLane, value);
    else if (op == 214 || op == 215) std::printf("M %d %d %d\n", pollMs, pollLane, value);
    else return 0;
    changed = true;
    return 0;
}

int main(int argc, char** argv) {
    if (argc != 5) {
        std::fprintf(stderr, "usage: openlr2-oracle CHART KEYMODE GAUGE END_MS < edges\n");
        return 2;
    }
    const int keymode = std::atoi(argv[2]), gauge = std::atoi(argv[3]), endMs = std::atoi(argv[4]);

    auto g = std::make_unique<game>();
    auto& play = g->gameplay;
    auto& player = play.player[PLAYER_1];
    play.courseType = -1;
    g->config.play.gaugeType[PLAYER_1] = g->config.play.gaugeType[PLAYER_2] = gauge;
    InitGameplay(&play, &g->config.play);
    play.randomseed = 1;
    auto meta = std::make_unique<BMSMETA>();
    meta->keymode = keymode;
    if (ParseBmsFile(&play, CSTR(argv[1]), &g->audio, &g->config, meta.get(), 0, 0) < 0 || player.totalnotes <= 0) {
        std::fprintf(stderr, "openlr2-oracle: cannot load %s\n", argv[1]);
        return 3;
    }
    play.replay.status = 1;
    SetManualTimerFlag(&g->timer1, 1);
    InitTimer(&g->timer1);
    SetTimeLapse(41, &g->timer1);

    std::printf("T %d\n", player.totalnotes);
    for (int lane = 0; lane < 20; lane++) {
        const auto& column = play.bmsobj_note[lane];
        for (int i = 0; i < column.count; i++) {
            const auto& note = column.notes[i];
            std::printf("N %d %.17g %.17g %d\n", lane, note.realTiming,
                    note.realTiming < note.realTiming_ln ? note.realTiming_ln : -1.0, note.mine > 0 ? note.mine : -1);
        }
    }

    bool held[20]{};
    int nextMs, nextLane, nextPress;
    const auto read = [&] { return static_cast<bool>(std::cin >> nextMs >> nextLane >> nextPress); };
    bool more = read();
    const char* reason = "end";
    for (pollMs = 0; pollMs <= endMs; pollMs++) {
        // ProcGame checks the gauge before each pass over the lanes.
        if (player.HP[player.gaugeType] < 2.0) {
            reason = "closed";
            break;
        }
        SetManualTimer(&g->timer1, pollMs);
        int key[20];  // 0 up, 1 pressed now, 2 held, 3 released now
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
        for (pollLane = 0; pollLane < 20; pollLane++) ProcNoteOnTiming(g.get(), pollLane, key[pollLane], pollMs, PLAYER_1);
        if (changed) {
            std::printf("S %d %d %d %.17g %.17g %.17g %.17g\n", pollMs, player.now_combo, player.max_combo,
                    player.HP[0], player.HP[1], player.HP[2], player.HP[3]);
        }
    }
    std::printf("E %d %s\n", pollMs, reason);
    std::fflush(stdout);
    std::_Exit(0);  // skip the destructors of game: they release resources that were never loaded
}

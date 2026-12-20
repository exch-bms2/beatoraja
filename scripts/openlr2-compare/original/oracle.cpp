// Runs the chart loader, judging and gauges of the LR2 beta3 100201 reconstruction (branch LR2Beta3-v100201 of
// OpenLR2). extract.py copies the functions from a checkout supplied by the user. See ../oracle.h.
#include <windows.h>
#include "strclass.h"
#include "structure.h"
#include "LR2f.h"
#include "../oracle.h"

#include <memory>

double manualTimer;
bool flagManualTimer;
bool flagHighPerformanceTimer;

// Functions that extract.py leaves out, reachable only through audio, files, ghosts and IR.
int ApplySoundFX(AUDIO*, int, char) { return 0; }
int PlaySound(AUDIO*, SOUNDDATA*, FMOD_CHANNELGROUP*, int) { return 0; }
int StopSound(AUDIO*, SOUNDDATA*) { return 0; }
int ReleaseSound(AUDIO*, SOUNDDATA*) { return 0; }
int LoadSound(AUDIO*, SOUNDDATA*, CSTR, int, int, int) { return 0; }
int LoadBmsResource(gameplay*, CSTR, AUDIO*, ConfigStruct*, BMSMETA*, char, char, char) { return 0; }
int FindAltImage(CSTR, CSTR, CSTR*) { return 0; }
int FindAltSound(CSTR, CSTR, CSTR*) { return 0; }
CSTR GetRandomFile(CSTR, char) { return CSTR("ERROR"); }
RANKING::RANKING() {}
NETWORK::NETWORK() {}
RAWSOUND::RAWSOUND() {}
RECORDING::RECORDING() {}
PLAYSCORE::PLAYSCORE() {}
int PLAYSCORE::InitJudgeQueue() { return 0; }
int PLAYSCORE::ResetJudgeQueue(int) { return 0; }
int PLAYSCORE::AddJudgeQueue(char) { return 0; }
int PLAYSCORE::DealJudgeFromQueue() { return 1; }  // non-zero: the caller polls until the queue is empty
int PLAYSCORE::SetScore(PLAYERSTATUS*, char) { return 0; }

// LR2 calculates only the selected gauge, so the same play runs once for each gauge.
static std::unique_ptr<game> games[4];
static int selected, current;

int AddReplayData(REPLAY*, int, char op, short value) {
    if (current == selected) printReplayData(static_cast<unsigned char>(op), value);
    return 0;
}

#include "functions.inc"

static bool load(const char* chart, int keymode, int gauge) {
    if (gauge < 0 || gauge > 3) return false;
    selected = gauge;
    for (int i = 0; i < 4; i++) {
        games[i].reset(new game());
        auto& g = *games[i];
        g.gameplay.courseType = -1;
        g.config.play.gaugeOption[0] = g.config.play.gaugeOption[1] = i;
        InitGameplay(&g.gameplay, &g.config.play);
        g.gameplay.randomseed = 1;
        std::unique_ptr<BMSMETA> meta(new BMSMETA());
        meta->keymode = keymode;
        if (ParseBmsFile(&g.gameplay, CSTR(chart), &g.audio, &g.config, meta.get(), 0, 0) < 0) return false;
        g.gameplay.replay.status = 1;
        SetManualTimerFlag(&g.timer1, 1);
        InitTimer(&g.timer1);
        SetTimeLapse(41, &g.timer1);
    }
    return true;
}

static const PLAYERSTATUS& player(int gauge) { return games[gauge]->gameplay.player[0]; }
static int totalNotes() { return player(selected).totalnotes; }
static void printNotes() {
    for (int lane = 0; lane < 20; lane++) printLane(lane, games[selected]->gameplay.bmsobj_note[lane]);
}
static double hp(int gauge) { return player(gauge).HP; }
static void printCombo() { std::printf("%d %d", player(selected).now_combo, player(selected).max_combo); }

static void poll(const int (&key)[20]) {
    for (current = 0; current < 4; current++) {
        SetManualTimer(&games[current]->timer1, pollMs);
        for (pollLane = 0; pollLane < 20; pollLane++) {
            ProcNoteOnTiming(games[current].get(), pollLane, key[pollLane], pollMs, 0);
        }
    }
}

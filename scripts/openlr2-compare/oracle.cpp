// Runs the chart loader, judging and gauges of an OpenLR2 release without a window, audio or database.
// The OpenLR2 sources are compiled unmodified from a checkout supplied by the user. See oracle.h.
#include "En_audio.h"
#include "En_fileutil.h"
#include "En_timer.h"
#include "LR2_bmsload.h"
#include "LR2_replay.h"
#include "Scene04_Play.h"

#include "oracle.h"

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

int AddReplayData(REPLAY*, int, uchar op, short value) {
    printReplayData(op, value);
    return 0;
}

static auto g = std::make_unique<game>();
static auto& play = g->gameplay;
static auto& player = play.player[PLAYER_1];

static bool load(const char* chart, int keymode, int gauge) {
    play.courseType = -1;
    g->config.play.gaugeType[PLAYER_1] = g->config.play.gaugeType[PLAYER_2] = gauge;
    InitGameplay(&play, &g->config.play);
    play.randomseed = 1;
    auto meta = std::make_unique<BMSMETA>();
    meta->keymode = keymode;
    if (ParseBmsFile(&play, CSTR(chart), &g->audio, &g->config, meta.get(), 0, 0) < 0) return false;
    play.replay.status = 1;
    SetManualTimerFlag(&g->timer1, 1);
    InitTimer(&g->timer1);
    SetTimeLapse(41, &g->timer1);
    return true;
}

static int totalNotes() { return player.totalnotes; }
static void printNotes() { for (int lane = 0; lane < 20; lane++) printLane(lane, play.bmsobj_note[lane]); }
static double hp(int gauge) { return player.HP[gauge]; }
static void printCombo() { std::printf("%d %d", player.now_combo, player.max_combo); }

static void poll(const int (&key)[20]) {
    SetManualTimer(&g->timer1, pollMs);
    for (pollLane = 0; pollLane < 20; pollLane++) ProcNoteOnTiming(g.get(), pollLane, key[pollLane], pollMs, PLAYER_1);
}

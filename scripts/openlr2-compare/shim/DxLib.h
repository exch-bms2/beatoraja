// Inert stand-ins for the DxLib calls named by the OpenLR2 sources that the oracle compiles.
// None of them affects chart loading without #RANDOM, judging or gauges. Force-included by build.sh.
#pragma once
#include <algorithm>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <ranges>
#include <thread>
#include <tuple>
#include <vector>
#include <sys/stat.h>

#ifdef __APPLE__
#define st_mtim st_mtimespec
#endif

// Library features missing from older standard libraries.
#ifndef __cpp_lib_jthread
namespace std {
class jthread : public thread {
public:
    using thread::thread;
    jthread() = default;
    jthread(jthread&&) = default;
    jthread& operator=(jthread&&) = default;
    ~jthread() { if (joinable()) join(); }
};
}
#endif
#ifndef __cpp_lib_ranges_zip
namespace std::ranges::views {
template<class A, class B> auto zip(A& a, B& b) {
    vector<tuple<decltype(*begin(a)), decltype(*begin(b))>> pairs;
    auto y = begin(b);
    for (auto x = begin(a); x != end(a) && y != end(b); ++x, ++y) pairs.emplace_back(*x, *y);
    return pairs;
}
}
#endif

#define STUB(name) template<class... A> inline int name(A&&...) { return 0; }
STUB(ErrorLogAdd) STUB(ErrorLogFmtAdd) STUB(GetRand) STUB(SRand)
STUB(CheckHandleASyncLoad) STUB(SetASyncLoadFinishDeleteFlag) STUB(SetUseASyncLoadFlag)
STUB(DeleteGraph) STUB(GetTransColor) STUB(LoadGraph) STUB(SetTransColor) STUB(VectorRotationZ)
STUB(PauseMovieToGraph) STUB(PlayMovieToGraph) STUB(SeekMovieToGraph)
STUB(SetMovieVolumeToGraph) STUB(SetPlaySpeedRateMovieToGraph)
#undef STUB

#define TRUE 1
#define FALSE 0
#define KEY_INPUT_ESCAPE 1
struct VECTOR { float x, y, z; };

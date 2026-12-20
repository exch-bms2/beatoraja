// Inert stand-ins for the Windows, DxLib and Visual C++ names used by the extracted LR2 functions and its headers.
// None of them affects chart loading without #RANDOM, judging or gauges.
#pragma once
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <malloc.h>
#include <strings.h>
using std::abs;
using std::max;
using std::min;

typedef unsigned long DWORD;
typedef void *HANDLE, *HWND, *HDC, *HMIDIIN, *HGDIOBJ, *HBITMAP, *PAVISTREAM, *PAVIFILE;
typedef const char* LPCSTR;
typedef unsigned char byte;
typedef struct WSAData {} WSADATA;
typedef struct tagBITMAPINFOHEADER {} BITMAPINFOHEADER;
struct CRITICAL_SECTION {};
struct COMPVARS {};
struct FILETIME {};
union LARGE_INTEGER { long long QuadPart; };
struct sqlite3;
struct sqlite3_stmt;
class TiXmlDocument;
#define CALLBACK

#define _msize malloc_usable_size
#define _vsnprintf vsnprintf
#define _stricmp strcasecmp
inline char* _strupr(char* s) { for (char* p = s; *p; p++) *p = std::toupper(static_cast<unsigned char>(*p)); return s; }
inline char* _strlwr(char* s) { for (char* p = s; *p; p++) *p = std::tolower(static_cast<unsigned char>(*p)); return s; }

#define STUB(name) template<class... A> inline int name(A&&...) { return 0; }
STUB(ErrorLogAdd) STUB(ErrorLogFmtAdd) STUB(GetRand) STUB(SRand) STUB(LoadGraph) STUB(DeleteGraph)
STUB(QueryPerformanceFrequency) STUB(QueryPerformanceCounter) STUB(timeGetTime) STUB(timeBeginPeriod) STUB(timeEndPeriod)
#undef STUB

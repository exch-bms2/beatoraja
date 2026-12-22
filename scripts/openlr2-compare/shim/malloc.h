#pragma once
#ifdef __APPLE__
#include <stdlib.h>
#include <malloc/malloc.h>
#define malloc_usable_size malloc_size
#else
#include_next <malloc.h>
#endif

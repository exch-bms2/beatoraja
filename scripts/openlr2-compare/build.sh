#!/bin/sh
# Builds the oracle: build.sh OPENLR2_CHECKOUT OUTPUT_DIRECTORY
# The checkout is either the branch LR2Beta3-v100201 (the original LR2) or an OpenLR2 release.
# Needs Clang with C++20 (CXX, default c++) on macOS or Linux, and Python 3 for the original.
# Writes nothing to the checkout.
set -eu
[ $# -eq 2 ] || { echo "usage: $0 OPENLR2_CHECKOUT OUTPUT_DIRECTORY" >&2; exit 2; }
here=$(cd "$(dirname "$0")" && pwd)
source=$(cd "$1" && pwd)
mkdir -p "$2"
out=$(cd "$2" && pwd)
case $(uname) in
    Darwin) libraries="-Wl,-dead_strip -liconv" ;;
    *) libraries="-Wl,--gc-sections -pthread" ;;
esac
# LR2 was a 32-bit program: float expressions were calculated in double precision and rounded when stored.
compile() { ${CXX:-c++} -O1 -ffp-eval-method=double -ffp-contract=off -ffunction-sections -w "$@"; }

if [ -f "$source/LR2f.cpp" ]; then
    work=$out/original
    rm -rf "$work"
    mkdir -p "$work/FMODex" "$work/sqlite" "$work/tinyxml"
    cp "$source/structure.h" "$source/strclass.h" "$source/strclass.cpp" "$source/LR2f.h" "$work"
    for name in windows.h Windows.h; do cp "$here/original/shim/windows.h" "$work/$name"; done
    for name in vfw.h md5.h FMODex/fmod.h sqlite/sqlite3.h tinyxml/tinyxml.h; do : > "$work/$name"; done
    python3 "$here/original/extract.py" "$source/LR2f.cpp" > "$work/functions.inc"
    # strclass.cpp subtracts pointers cast to int, which -fms-extensions accepts on 64-bit systems.
    set -- -std=c++14 -fms-extensions -I"$work" -I"$here/shim"
    compile "$@" -c "$work/strclass.cpp" -o "$work/strclass.o"
    compile "$@" -c "$here/original/oracle.cpp" -o "$work/oracle.o"
    cd "$work"
    objects="strclass.o oracle.o"
elif [ -f "$source/LR2/Scene04_Play.cpp" ]; then
    set -- -std=c++20 -include DxLib.h -I"$here/shim"
    objects=
    for unit in LR2_bmsload Scene04_Play En_fileutil En_timer En_value strclass; do
        compile "$@" -c "$source/LR2/$unit.cpp" -o "$out/$unit.o"
        objects="$objects $unit.o"
    done
    compile "$@" -I"$source/LR2" -c "$here/oracle.cpp" -o "$out/oracle.o"
    cd "$out"
    objects="$objects oracle.o"
else
    echo "$source is not an OpenLR2 checkout" >&2
    exit 2
fi
# shellcheck disable=SC2086
${CXX:-c++} $objects $libraries -o "$out/openlr2-oracle"
echo "$out/openlr2-oracle"

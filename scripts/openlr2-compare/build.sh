#!/bin/sh
# Builds the OpenLR2 oracle: build.sh OPENLR2_CHECKOUT OUTPUT_DIRECTORY
# Needs a C++20 compiler (CXX, default c++) on macOS or Linux. Writes nothing to the checkout.
set -eu
[ $# -eq 2 ] || { echo "usage: $0 OPENLR2_CHECKOUT OUTPUT_DIRECTORY" >&2; exit 2; }
here=$(cd "$(dirname "$0")" && pwd)
source=$(cd "$1" && pwd)/LR2
[ -f "$source/Scene04_Play.cpp" ] || { echo "$1 is not an OpenLR2 checkout" >&2; exit 2; }
mkdir -p "$2"
out=$(cd "$2" && pwd)
case $(uname) in
    Darwin) libraries="-Wl,-dead_strip -liconv" ;;
    *) libraries="-Wl,--gc-sections -pthread" ;;
esac
objects=
for unit in LR2_bmsload Scene04_Play En_fileutil En_timer En_value strclass; do
    ${CXX:-c++} -std=c++20 -O1 -ffp-contract=off -ffunction-sections -w -include DxLib.h -I"$here/shim" \
        -c "$source/$unit.cpp" -o "$out/$unit.o"
    objects="$objects $unit.o"
done
${CXX:-c++} -std=c++20 -O1 -w -include DxLib.h -I"$here/shim" -I"$source" -c "$here/oracle.cpp" -o "$out/oracle.o"
cd "$out"
# shellcheck disable=SC2086
${CXX:-c++} $objects oracle.o $libraries -o openlr2-oracle
echo "$out/openlr2-oracle"

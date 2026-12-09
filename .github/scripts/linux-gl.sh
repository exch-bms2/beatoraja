#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/../.."
mkdir -p build-gradle/ci/gl
if [[ "$(uname -s)" != Linux || -z "${DISPLAY:-}" ]]; then
    echo 'Linux GL CI requires Linux and an Xvfb DISPLAY; this is a failure, not a skip.' >&2
    exit 1
fi
if [[ "${LIBGL_ALWAYS_SOFTWARE:-}" != true || "${GALLIUM_DRIVER:-}" != llvmpipe ]]; then
    echo 'Linux GL CI requires LIBGL_ALWAYS_SOFTWARE=true and GALLIUM_DRIVER=llvmpipe.' >&2
    exit 1
fi
# This machine-readable runtime check is repeated inside every test's actual GLFW context.
glxinfo -B 2>&1 | tee build-gradle/ci/glxinfo.log
ulimit -c 0
bash ./gradlew --no-daemon --stacktrace --console=plain --continue --no-parallel --max-workers=2 \
    linuxGlIntegrationTest -PglTestRequireMesa=true -PglTestOutput=build-gradle/ci/gl \
    -PglIntegrationCycles=3 -PenduranceCycles=6 -PenduranceSeconds=0 \
    -PenduranceSettleFrames=4 -PenduranceTimeoutMinutes=3 \
    2>&1 | tee build-gradle/ci/gl-tests.log

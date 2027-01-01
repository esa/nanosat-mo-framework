#!/bin/sh
#
# Runs Celestia in a container. See README.md.
#
# Usage: run.sh [--rebuild] [--fullscreen] [options of Celestia]
#
# CELESTIA_PORT: the port that Celestia listens on (default: 5909)
#
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
IMAGE=nmf/celestia
PORT=${CELESTIA_PORT:-5909}

REBUILD=0
CELESTIA_ARGS="--nosplash"
while [ $# -gt 0 ]; do
    case "$1" in
        --rebuild)
            REBUILD=1
            shift
            ;;
        --fullscreen)
            CELESTIA_ARGS="$CELESTIA_ARGS --fullscreen"
            shift
            ;;
        *)
            break
            ;;
    esac
done

if [ "$REBUILD" = "1" ] || ! docker image inspect "$IMAGE" > /dev/null 2>&1; then
    echo "Building $IMAGE ..."
    docker build -t "$IMAGE" "$HERE"
fi

if [ -z "${DISPLAY:-}" ]; then
    echo "DISPLAY is not set. Celestia needs an X display." >&2
    exit 1
fi

# Gives the current user access to the X display. The program in the container has the
# same user ID, and no other local user gets access.
if command -v xhost > /dev/null 2>&1; then
    xhost "+SI:localuser:$(id -un)" > /dev/null 2>&1 || true
else
    echo "xhost was not found. If Celestia cannot open the display, install the" >&2
    echo "x11-xserver-utils package." >&2
fi

# Without a graphics card, Celestia renders in software.
GPU_ARGS=""
if [ -d /dev/dri ]; then
    GPU_ARGS="--device=/dev/dri"
else
    echo "/dev/dri does not exist: Celestia renders in software."
    GPU_ARGS="-e LIBGL_ALWAYS_SOFTWARE=1"
fi

# The file with the cookie of the X display, at the same path as on the host
XAUTH_ARGS=""
if [ -n "${XAUTHORITY:-}" ] && [ -f "${XAUTHORITY}" ]; then
    XAUTH_ARGS="-v ${XAUTHORITY}:${XAUTHORITY}:ro"
fi

# The home directory of Celestia, which contains its settings. The directory for the
# add-on is mounted into it. Docker would create missing directories as root.
STATE_DIR="${XDG_DATA_HOME:-$HOME/.local/share}/nmf-celestia"
mkdir -p "$STATE_DIR/.local/share/celestia"

# "docker run -t" fails without a terminal.
TTY_ARGS=
if [ -t 0 ]; then
    TTY_ARGS="-it"
fi

echo "Celestia listens on port $PORT, and the simulator connects to it."

# The scripts are mounted, so changes to them do not need a new image.
#
# With the network of the host, the simulators reach Celestia on the same port.

# shellcheck disable=SC2086
exec docker run --rm $TTY_ARGS \
    --name nmf-celestia \
    --network host \
    --user "$(id -u):$(id -g)" \
    -e DISPLAY \
    -e XAUTHORITY \
    -e HOME=/home/celestia \
    -e CELESTIA_PORT="$PORT" \
    -v /tmp/.X11-unix:/tmp/.X11-unix:ro \
    -v "$STATE_DIR:/home/celestia" \
    -v "$HERE/extras:/home/celestia/.local/share/celestia/extras:ro" \
    -v "$HERE/startup.celx:/opt/nmf/startup.celx:ro" \
    -v "$HERE/luahook.lua:/opt/nmf/luahook.lua:ro" \
    -v "$HERE/module-shim.lua:/usr/share/celestia/celxx/orbitattitude-realtime.lua:ro" \
    -v "$HERE/module-shim.lua:/usr/share/celestia/orbitattitude-realtime.lua:ro" \
    $XAUTH_ARGS \
    $GPU_ARGS \
    "$IMAGE" \
    $CELESTIA_ARGS \
    --extrasdir=/home/celestia/.local/share/celestia/extras \
    "$@"

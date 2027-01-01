#!/bin/sh
#
# Starts Celestia, which shows the spacecraft of the Supervisor Simulator.
# Start the Supervisor Simulator with ./run_Supervisor.sh, before or after this script.
#
# The options are the ones of celestia/run.sh. See also celestia/README.md.
#
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
CELESTIA_DIR=$(cd "$HERE/../../celestia" 2>/dev/null && pwd || true)
PORT=${CELESTIA_PORT:-5909}

if [ -z "$CELESTIA_DIR" ] || [ ! -x "$CELESTIA_DIR/run.sh" ]; then
    echo "celestia/run.sh was not found from $HERE." >&2
    echo "This script only works inside the source tree of the NMF." >&2
    exit 1
fi

if ! command -v docker > /dev/null 2>&1; then
    echo "Docker is not installed. Celestia runs in a container, see celestia/README.md." >&2
    exit 1
fi

# Celestia starts in any case, and tries again until the port is free.
if command -v ss > /dev/null 2>&1; then
    if ss -ltn 2>/dev/null | grep -q ":${PORT}[[:space:]]"; then
        echo "Another program listens on port ${PORT}, for example another Celestia or"
        echo "tap-simulator.py. The simulator cannot connect to Celestia until it ends."
        echo
    fi
fi

exec "$CELESTIA_DIR/run.sh" "$@"

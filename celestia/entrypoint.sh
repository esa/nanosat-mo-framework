#!/bin/sh
#
# Creates the configuration of Celestia, and starts Celestia. Runs in the container.
set -eu

if [ -z "${DISPLAY:-}" ]; then
    echo "celestia: DISPLAY is not set. Start the container with run.sh, which" >&2
    echo "gives it access to the X display of the host." >&2
    exit 1
fi

# The directory for the configuration
if [ -z "${XDG_RUNTIME_DIR:-}" ]; then
    XDG_RUNTIME_DIR=/tmp/runtime-$(id -u)
    export XDG_RUNTIME_DIR
fi
mkdir -p "${XDG_RUNTIME_DIR}" 2>/dev/null || true
chmod 700 "${XDG_RUNTIME_DIR}" 2>/dev/null || true

# The configuration is the one of the Celestia package, with these changes:
#   ExtrasDirectories          contains the add-on that run.sh mounts
#   ScriptSystemAccessPolicy   lets the Lua script load LuaSocket
#   InitScript                 startup.celx
#   LuaHook                    luahook.lua
EXTRAS_DIR="${CELESTIA_EXTRAS_DIR:-${HOME}/.local/share/celestia/extras}"
PACKAGED_CONFIG=/usr/share/celestia/celestia.cfg
CONFIG="${XDG_RUNTIME_DIR}/celestia.cfg"

CONFIG_ARGS=""
if [ -f "${PACKAGED_CONFIG}" ]; then
    # Celestia runs this file before it loads the add-ons.
    HOOK="${CELESTIA_LUA_HOOK:-/opt/nmf/luahook.lua}"
    HOOK_LINE=""
    if [ -f "${HOOK}" ]; then
        HOOK_LINE="  LuaHook \"${HOOK}\""
    fi

    # Celestia runs this script when all its data is loaded.
    STARTUP="${CELESTIA_STARTUP_SCRIPT:-/opt/nmf/startup.celx}"
    INIT_SED="s|^\([[:space:]]*\)InitScript.*|\1InitScript \"${STARTUP}\"|"
    if [ ! -f "${STARTUP}" ]; then
        INIT_SED="s|^\([[:space:]]*\)InitScript.*|\1InitScript \"start.cel\"|"
    fi

    sed -e "s|^\([[:space:]]*\)ExtrasDirectories.*|\1ExtrasDirectories [ \"extras-standard\" \"extras\" \"${EXTRAS_DIR}\" ]|" \
        -e "s|^\([[:space:]]*\)ScriptSystemAccessPolicy.*|\1ScriptSystemAccessPolicy \"allow\"|" \
        -e "${INIT_SED}" \
        -e "0,/^{/s|^{|{\n${HOOK_LINE}|" \
        "${PACKAGED_CONFIG}" > "${CONFIG}"
    CONFIG_ARGS="--conf ${CONFIG}"
else
    echo "celestia: ${PACKAGED_CONFIG} does not exist, so the add-on cannot be" >&2
    echo "loaded, and the spacecraft is not shown." >&2
fi

# The name of the program depends on the version of Celestia
for binary in celestia celestia-qt6 celestia-sdl; do
    if command -v "$binary" > /dev/null 2>&1; then
        # shellcheck disable=SC2086
        exec "$binary" $CONFIG_ARGS "$@"
    fi
done

echo "celestia: no Celestia binary found in the image. Tried: celestia," >&2
echo "celestia-qt6, celestia-sdl." >&2
exit 1

-- ---------------------------------------------------------------------------
-- Copyright (C) 2026      European Space Agency
--                         European Space Operations Centre
--                         Darmstadt
--                         Germany
-- ---------------------------------------------------------------------------
-- System                : ESA NanoSat MO Framework
-- ---------------------------------------------------------------------------
-- Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
-- ---------------------------------------------------------------------------
--
-- Adds the directory of the add-on, and the one of LuaSocket, to the search path for
-- Lua modules.
--
-- Celestia runs this file when it starts, because the LuaHook entry of its
-- configuration contains the path (see entrypoint.sh).
-- ---------------------------------------------------------------------------

local home = os.getenv("HOME") or "/home/celestia"
local celxx = home .. "/.local/share/celestia/extras/cubesat/celxx"

package.path = package.path
    .. ";" .. celxx .. "/?.lua"
    .. ";" .. home .. "/.local/share/celestia/extras/?.lua"

-- LuaSocket
package.path = package.path
    .. ";/usr/share/lua/5.1/?.lua;/usr/share/lua/5.1/?/init.lua"
package.cpath = package.cpath
    .. ";/usr/lib/x86_64-linux-gnu/lua/5.1/?.so"

-- Loads the module now, before cubesat.ssc needs it.
pcall(require, "orbitattitude-realtime")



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
-- Loads the module orbitattitude-realtime from the directory of the add-on.
--
-- Celestia looks for the modules of a .ssc file only in its data directory, as
-- ?.lua and celxx/?.lua. This file is installed there under both names.
-- ---------------------------------------------------------------------------

local home = os.getenv("HOME") or "/home/celestia"
local module = home .. "/.local/share/celestia/extras/cubesat/celxx/orbitattitude-realtime.lua"

local chunk, err = loadfile(module)
if chunk == nil then
    io.write("orbitattitude-realtime: could not read ", module, ": ",
             tostring(err), "\n")
    -- With an empty table, Celestia still loads the spacecraft, but it does not move.
    return {}
end

return chunk()

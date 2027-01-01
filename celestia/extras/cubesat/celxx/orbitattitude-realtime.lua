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
-- Shows the spacecraft at the positions that the simulators send.
--
-- The ScriptedOrbit and ScriptedRotation entries of cubesat.ssc use this module.
-- Celestia calls it for each frame, to get the position and the attitude of each
-- spacecraft.
--
-- This module is a TCP server, and the simulators are its clients. The protocol is
-- described in the README.md of the Celestia project.
--
-- Celestia cannot draw while a function of this module runs, so no function waits
-- for data. Only the greeting of a new simulator can take up to 0.25 seconds.
-- ---------------------------------------------------------------------------

-- LuaSocket is not in the search path of Celestia. If it cannot be loaded, the
-- spacecraft are shown, but they do not move.
package.path = package.path
    .. ";/usr/share/lua/5.1/?.lua;/usr/share/lua/5.1/?/init.lua"
package.cpath = package.cpath
    .. ";/usr/lib/x86_64-linux-gnu/lua/5.1/?.so"

local loaded, socket = pcall(require, "socket")
if not loaded then
    io.write("orbitattitude-realtime: LuaSocket could not be loaded (",
             tostring(socket), "). The spacecraft will not move.\n")
    socket = nil
end

-- All network interfaces, so that simulators on other machines can connect.
-- run.sh passes CELESTIA_PORT on to the container.
local HOST = "*"
local PORT = tonumber(os.getenv("CELESTIA_PORT")) or 5909

-- Time between two attempts to open the port, in seconds. An attempt fails if
-- another program uses the port, for example another Celestia.
local RECONNECT_INTERVAL = 3

local ACK = "connection_alive"
local HANDSHAKE = "connection_successful"
local STOP = "connection_stop"

-- The listening socket. It stays open until Celestia ends.
local server = {
    socket = nil,
    nextAttempt = 0
}

-- Limits for the delay between the newest sample and the drawn position, in
-- seconds. The delay is calculated in between().
local MIN_LAG = 0.05
local MAX_LAG = 3.0

-- How fast the allowance for late samples (jitter) decreases, as a fraction of the
-- difference per sample. It increases at once.
local PACE_RELEASE = 0.05

-- Maximum correction of the drawn time, as a fraction of the elapsed time. A larger
-- correction would be visible as a jump of the spacecraft.
local SLEW = 0.1

-- How fast the measured clock rate of a simulator changes, as a fraction of the
-- difference per sample.
local RATE_SETTLE = 0.02

-- The status text in the window: the attitude mode of each spacecraft, and the time
-- of the newest sample. It is written again before the time in STATUS_SHOWN_FOR
-- (in seconds) is over, so that it does not flicker.
local SHOW_STATUS = true
local STATUS_SHOWN_FOR = 0.2

-- Position of the status text: its distance from the lower left corner of the
-- window, in characters. Celestia shows the speed below it.
local STATUS_LEFT = -1
local STATUS_BOTTOM = -1
local STATUS_FROM_LEFT = 2
local STATUS_FROM_BOTTOM = 9

-- The maximum number of simulators. cubesat.ssc defines one spacecraft for each.
local MAX_SLOTS = 4

--- Creates the data of one spacecraft.
---
--- @param number The number of the slot, from 1 to MAX_SLOTS.
local function newSlot(number)
    return {
        number = number,
        -- The name that the simulator sends when it connects, or nil. A
        -- simulator that connects again gets the slot with its name.
        name = nil,
        socket = nil,
        connected = false,
        -- For the status text: the attitude mode, and the time of the newest
        -- sample as the simulator sends it.
        mode = nil,
        shownStamp = nil,
        -- The latest samples, the oldest one first.
        buffer = {},
        -- How late the samples arrive, in seconds; the clock rate of the
        -- simulator, which is 1 for real time; and the delay of the drawn
        -- time, in seconds.
        jitter = nil,
        rate = nil,
        lag = nil,
        -- The drawn time, and when it was calculated.
        moment = nil,
        momentAt = nil,

        -- The position before the first sample arrives. The first spacecraft
        -- is above the equator, because startup.celx needs the direction from
        -- the Earth to the spacecraft. The others are at the centre of the
        -- Earth, where they are not visible.
        position = (number == 1) and {x = 7000, y = 0, z = 0} or {x = 0, y = 0, z = 0},
        orientation = {w = 1, x = 0, y = 0, z = 0},
        received = 0
    }
end

local slots = {}

for i = 1, MAX_SLOTS do
    slots[i] = newSlot(i)
end

--- Returns the current time in seconds, with fractions, or nil without LuaSocket.
local function now()
    if socket ~= nil then
        return socket.gettime()
    end
    return nil
end

-- The minimum time between two samples that are used, in seconds of the clock of the
-- simulator. The samples arrive more often, but not at regular times. The movement
-- is smoother with fewer samples at regular intervals.
local SAMPLE_EVERY = 0.5

-- The spacecraft is drawn BEHIND intervals behind the newest sample. With two
-- intervals, the next sample is there in time, even if it arrives late.
-- KEPT is the number of samples that are kept.
local BEHIND = 2
local KEPT = 6

--- Converts the time of a sample to seconds. Only the difference between two times
--- is used, so the time zone has no effect.
---
--- @param text The time in ISO 8601, for example 2027-01-01T11:56:15.671Z.
--- @return The time in seconds, or nil if the text has another format.
local function stampOf(text)
    if text == nil then
        return nil
    end

    local year, month, day, hour, minute, second, fraction =
        string.match(text, "(%d+)-(%d+)-(%d+)T(%d+):(%d+):(%d+)%.?(%d*)")

    if year == nil then
        return nil
    end

    local seconds = os.time({
        year = tonumber(year), month = tonumber(month), day = tonumber(day),
        hour = tonumber(hour), min = tonumber(minute), sec = tonumber(second),
        isdst = false
    })

    if seconds == nil then
        return nil
    end

    if fraction ~= nil and fraction ~= "" then
        seconds = seconds + tonumber("0." .. fraction)
    end
    return seconds
end

-- ---------------------------------------------------------------------------
-- Connection to the simulators
-- ---------------------------------------------------------------------------

local function disconnect(slot)
    if slot.socket ~= nil then
        slot.socket:close()
        slot.socket = nil
    end
    slot.connected = false
    -- The next simulator in this slot can have another clock rate.
    slot.buffer = {}
    slot.jitter = nil
    slot.rate = nil
    slot.lag = nil
    slot.moment = nil
    slot.momentAt = nil
end

-- The names of the simulators that were refused, so that each one is reported once.
local refused = {}

--- Returns the slot for a simulator: the one that it had before, or a free one.
---
--- @param name The name of the simulator, or nil.
--- @return The slot, or nil if all slots are in use.
local function slotFor(name)
    if name ~= nil then
        for _, slot in ipairs(slots) do
            if not slot.connected and slot.name == name then
                return slot
            end
        end
    end

    for _, slot in ipairs(slots) do
        if not slot.connected and slot.name == nil then
            return slot
        end
    end

    -- All free slots were used by other simulators before: take the first one.
    for _, slot in ipairs(slots) do
        if not slot.connected then
            return slot
        end
    end
    return nil
end

--- Opens the port, if it is not open yet.
---
--- @return Whether the port is open.
local function listen()
    if server.socket ~= nil then
        return true
    end
    if os.time() < server.nextAttempt then
        return false
    end

    local sock, err = socket.bind(HOST, PORT)
    if sock == nil then
        -- Another program uses the port, for example another Celestia.
        io.write("orbitattitude-realtime: cannot listen on ", tostring(PORT),
                 " (", tostring(err), "). Retrying.\n")
        server.nextAttempt = os.time() + RECONNECT_INTERVAL
        return false
    end

    -- accept() must not wait.
    sock:settimeout(0)
    server.socket = sock
    return true
end

--- Accepts the connection of a simulator, if one is waiting, and reads its greeting.
---
--- @return Whether a simulator is connected now.
local function acceptOne()
    local sock = server.socket:accept()
    if sock == nil then
        return false
    end

    -- The greeting arrives right after the connection.
    sock:settimeout(0.25)

    local greeting = sock:receive("*l")
    if greeting == nil or greeting:find(HANDSHAKE, 1, true) == nil then
        sock:close()
        return false
    end

    -- The name is optional.
    local name = string.match(greeting, HANDSHAKE .. "%s+(%S+)")
    local slot = slotFor(name)

    if slot == nil then
        -- The connection is closed, and the simulator tries again later.
        local who = tostring(name or "an unnamed simulator")

        if not refused[who] then
            io.write("orbitattitude-realtime: no free slot for ", who,
                     ": Celestia shows at most ", tostring(MAX_SLOTS),
                     " spacecraft, and all slots are in use.\n")
            io.flush()
            refused[who] = true
        end
        sock:close()
        return false
    end

    -- The simulator waits for this answer before it sends the first sample.
    sock:send(ACK .. "\n")

    -- From now on, receive() must not wait.
    sock:settimeout(0)

    slot.socket = sock
    slot.connected = true

    if name ~= nil then
        slot.name = name
        refused[name] = nil
    end

    io.write("orbitattitude-realtime: slot ", tostring(slot.number), " is ",
             tostring(slot.name or "an unnamed simulator"), "\n")
    io.flush()
    return true
end

-- ---------------------------------------------------------------------------
-- Messages of the simulators
-- ---------------------------------------------------------------------------

--- Reads a sample, which has four lists: ids, names, values and units.
---
--- @return A table with the value for each name, or nil if the message is no sample.
local function parseMessage(message)
    if message:find("$DATA_START$", 1, true) == nil then
        return nil
    end

    local sections = {}
    for section in (message .. " //"):gmatch("(.-) //") do
        sections[#sections + 1] = section
    end
    -- The units are not used.
    if #sections < 3 then
        return nil
    end

    local names = {}
    for name in sections[2]:gmatch("%S+") do
        names[#names + 1] = name
    end

    local values = {}
    for value in sections[3]:gmatch("%S+") do
        values[#values + 1] = value
    end

    local parameters = {}
    for i = 1, #names do
        parameters[names[i]] = values[i]
    end
    return parameters
end

--- Stores the position, the attitude and the status of a sample. Values that the
--- sample does not contain are not changed.
local function apply(slot, parameters)
    local x = tonumber(parameters["X_ICF"])
    local y = tonumber(parameters["Y_ICF"])
    local z = tonumber(parameters["Z_ICF"])
    if x ~= nil and y ~= nil and z ~= nil then
        slot.position.x = x
        slot.position.y = y
        slot.position.z = z
    end

    local qs = tonumber(parameters["QS_ICF"])
    local qx = tonumber(parameters["QX_ICF"])
    local qy = tonumber(parameters["QY_ICF"])
    local qz = tonumber(parameters["QZ_ICF"])
    if qs ~= nil and qx ~= nil and qy ~= nil and qz ~= nil then
        slot.orientation.w = qs
        slot.orientation.x = qx
        slot.orientation.y = qy
        slot.orientation.z = qz
    end

    -- The velocity is needed for the positions between two samples.
    local vx = tonumber(parameters["VX_ICF"]) or 0
    local vy = tonumber(parameters["VY_ICF"]) or 0
    local vz = tonumber(parameters["VZ_ICF"]) or 0

    local at = now()
    local stamp = stampOf(parameters["SIM_EPOCH_TIME"]) or at

    -- Skip the sample if it is too close to the previous one.
    local newest = slot.buffer[#slot.buffer]

    if stamp ~= nil and newest ~= nil and stamp - newest.stamp < SAMPLE_EVERY then
        stamp = nil
    end

    if stamp ~= nil then
        local older = newest

        if older ~= nil and at ~= nil and older.at ~= nil then
            -- The time between the two samples: when they arrived, and on the
            -- clock of the simulator.
            local framed = at - older.at
            local covered = stamp - older.stamp

            -- The clock rate of the simulator. It is averaged, because the
            -- samples do not arrive at regular times.
            if framed > 0 and covered > 0 then
                local r = covered / framed

                if r > 0.001 and r < 1000 then
                    if slot.rate == nil then
                        slot.rate = r
                    else
                        slot.rate = slot.rate + (r - slot.rate) * RATE_SETTLE
                    end
                end
            end

            -- How late the sample is. The allowance increases at once, and
            -- decreases slowly.
            local late = framed * (slot.rate or 1) - covered

            if late < 0 then
                late = 0
            end

            if slot.jitter == nil or late > slot.jitter then
                slot.jitter = late
            else
                slot.jitter = slot.jitter + (late - slot.jitter) * PACE_RELEASE
            end
        end

        slot.buffer[#slot.buffer + 1] = {
            at = at,
            stamp = stamp,
            x = slot.position.x, y = slot.position.y, z = slot.position.z,
            vx = vx, vy = vy, vz = vz,
            qw = slot.orientation.w, qx = slot.orientation.x,
            qy = slot.orientation.y, qz = slot.orientation.z
        }

        while #slot.buffer > KEPT do
            table.remove(slot.buffer, 1)
        end
    end

    -- For example "Time|x1|Kepler|NADIR_POINTING": the last part is the attitude mode.
    local info = parameters["INFO"]

    if info ~= nil then
        local mode = string.match(info, "([^|]+)$")

        if mode ~= nil then
            slot.mode = mode
        end
    end

    -- For the status text.
    slot.shownStamp = parameters["SIM_EPOCH_TIME"] or slot.shownStamp

    slot.received = slot.received + 1
end

-- ---------------------------------------------------------------------------
-- Position and attitude between two samples
-- ---------------------------------------------------------------------------

--- Finds the two samples around the drawn time.
---
--- @return Where the drawn time is between the two samples, from 0 (older) to 1 (newer),
--- the time between them in seconds, the older sample and the newer sample; or nil if
--- there are not enough samples.
local function between(slot)
    local buffer = slot.buffer
    local newest = buffer[#buffer]

    if newest == nil or #buffer < 2 then
        return nil
    end

    local span = newest.stamp - buffer[#buffer - 1].stamp

    if span <= 0 then
        return nil
    end

    local rate = slot.rate or 1
    local wall = now()

    if wall == nil then
        return nil
    end

    -- The delay: a fixed number of intervals, and the allowance for late samples.
    slot.lag = BEHIND * span + (slot.jitter or 0)

    if slot.lag < MIN_LAG then
        slot.lag = MIN_LAG
    elseif slot.lag > MAX_LAG then
        slot.lag = MAX_LAG
    end

    -- The drawn time advances with the clock of this machine, and is corrected in
    -- small steps. Without this, the spacecraft would jump after a late sample.
    local target = newest.stamp + (wall - newest.at) * rate - slot.lag

    if slot.moment == nil then
        slot.moment = target
    else
        local elapsed = (wall - slot.momentAt) * rate

        slot.moment = slot.moment + elapsed

        local drift = target - slot.moment
        local most = elapsed * SLEW

        if drift > most then
            drift = most
        elseif drift < -most then
            drift = -most
        end

        slot.moment = slot.moment + drift
    end

    slot.momentAt = wall

    -- The samples before and after the drawn time.
    local older, newer = buffer[1], buffer[2]

    for i = 1, #buffer - 1 do
        if buffer[i].stamp <= slot.moment and slot.moment <= buffer[i + 1].stamp then
            older, newer = buffer[i], buffer[i + 1]
            break
        elseif slot.moment > buffer[i + 1].stamp then
            older, newer = buffer[i], buffer[i + 1]
        end
    end

    local reach = newer.stamp - older.stamp

    if reach <= 0 then
        return nil
    end

    local fraction = (slot.moment - older.stamp) / reach

    -- If the next sample is too late, the spacecraft stays at the newest one.
    if fraction < 0 then
        fraction = 0
    elseif fraction > 1 then
        fraction = 1
    end
    return fraction, reach, older, newer
end

--- Calculates the current position, with a cubic Hermite spline: the curve has the
--- positions and the velocities of the two samples.
---
--- @return The position (x, y, z) in km, in the frame that cubesat.ssc defines.
local function positionNow(slot)
    local fraction, span, older, newer = between(slot)

    if fraction == nil then
        return slot.position.x, slot.position.y, slot.position.z
    end

    local s = fraction
    local s2 = s * s
    local s3 = s2 * s

    -- The weights of the two positions and of the two velocities.
    local wOlder = 2 * s3 - 3 * s2 + 1
    local wNewer = -2 * s3 + 3 * s2
    local wOlderV = (s3 - 2 * s2 + s) * span
    local wNewerV = (s3 - s2) * span

    return older.x * wOlder + newer.x * wNewer + older.vx * wOlderV + newer.vx * wNewerV,
           older.y * wOlder + newer.y * wNewer + older.vy * wOlderV + newer.vy * wNewerV,
           older.z * wOlder + newer.z * wNewer + older.vz * wOlderV + newer.vz * wNewerV
end

--- Calculates the current attitude, with a spherical linear interpolation (slerp)
--- between the two samples.
---
--- @return The quaternion, as a table with w, x, y and z.
local function orientationNow(slot)
    local fraction, _, older, newer = between(slot)

    if fraction == nil then
        return slot.orientation
    end

    local dot = older.qw * newer.qw + older.qx * newer.qx
              + older.qy * newer.qy + older.qz * newer.qz

    -- A quaternion and its negative are the same attitude: use the closer one, so
    -- that the spacecraft takes the shorter way.
    local sign = 1

    if dot < 0 then
        dot = -dot
        sign = -1
    end

    local a, b

    if dot > 0.9995 then
        -- For a small angle, a linear interpolation is accurate enough, and there is
        -- no division by a number close to 0.
        a = 1 - fraction
        b = fraction * sign
    else
        local angle = math.acos(dot)
        local sine = math.sin(angle)
        a = math.sin((1 - fraction) * angle) / sine
        b = math.sin(fraction * angle) / sine * sign
    end

    local w = older.qw * a + newer.qw * b
    local x = older.qx * a + newer.qx * b
    local y = older.qy * a + newer.qy * b
    local z = older.qz * a + newer.qz * b
    local norm = math.sqrt(w * w + x * x + y * y + z * z)

    if norm == 0 then
        return slot.orientation
    end
    return {w = w / norm, x = x / norm, y = y / norm, z = z / norm}
end

--- Reads and answers all messages that a simulator has sent since the last call.
local function readFrom(slot)
    while true do
        local line, err = slot.socket:receive("*l")

        if line == nil then
            if err == "timeout" then
                -- There are no more messages.
                return
            end
            -- The simulator has closed the connection.
            disconnect(slot)
            return
        end

        if line:find(STOP, 1, true) ~= nil then
            disconnect(slot)
            return
        end

        local parameters = parseMessage(line)
        if parameters ~= nil then
            apply(slot, parameters)
            -- The simulator waits for this answer before it sends the next sample.
            if slot.socket:send(ACK .. "\n") == nil then
                disconnect(slot)
                return
            end
        end
    end
end

local function poll()
    if socket == nil then
        return
    end

    if not listen() then
        return
    end

    -- Connect all simulators that are waiting.
    while acceptOne() do
    end

    for _, slot in ipairs(slots) do
        if slot.connected then
            readFrom(slot)
        end
    end
end

-- ---------------------------------------------------------------------------
-- Attitude frames
-- ---------------------------------------------------------------------------

-- The axes of Celestia are not the axes of the simulator. The conversion is a
-- rotation of 90 degrees about the X axis, and a change of the order and the signs
-- of the components.
local HALF_ROOT_TWO = math.sqrt(2) / 2

--- Converts an attitude of the simulator to the frame of Celestia.
---
--- @return The quaternion as four numbers, with the scalar part first.
local function toCelestiaFrame(q)
    local w = -q.w * HALF_ROOT_TWO - q.x * HALF_ROOT_TWO
    local x = -q.w * HALF_ROOT_TWO + q.x * HALF_ROOT_TWO
    local y =  q.z * HALF_ROOT_TWO + q.y * HALF_ROOT_TWO
    local z =  q.z * HALF_ROOT_TWO - q.y * HALF_ROOT_TWO

    local norm = math.sqrt(w * w + x * x + y * y + z * z)
    if norm == 0 then
        return 1, 0, 0, 0
    end
    return w / norm, x / norm, y / norm, z / norm
end

-- ---------------------------------------------------------------------------
-- Functions for Celestia
-- ---------------------------------------------------------------------------

-- The names of the spacecraft in cubesat.ssc. Celestia reads them when it starts, so
-- they cannot be changed to the names of the simulators. The status text has both.
local SLOT_OBJECTS = {"cubesat-1", "cubesat-2", "cubesat-3", "cubesat-4"}

--- Shows the name and the attitude mode of each spacecraft in the window, and the time
--- of the newest sample.
local function showStatus()
    if not SHOW_STATUS or celestia == nil then
        return
    end

    local lines = {}

    for _, slot in ipairs(slots) do
        if slot.connected or slot.received > 0 then
            -- The name in Celestia, and the name of the simulator.
            local line = (SLOT_OBJECTS[slot.number] or slot.number) .. " = "
                    .. tostring(slot.name or "an unnamed simulator")

            if slot.mode ~= nil then
                line = line .. "  " .. slot.mode
            end

            if not slot.connected then
                line = line .. "  (gone)"
            end
            lines[#lines + 1] = line
        end
    end

    if #lines == 0 then
        return
    end

    -- The time of the newest sample of all simulators.
    local newest = nil

    for _, slot in ipairs(slots) do
        if slot.shownStamp ~= nil and (newest == nil or slot.shownStamp > newest) then
            newest = slot.shownStamp
        end
    end

    if newest ~= nil then
        -- 2027-01-01T11:56:15.671Z is shown as 2027-01-01 11:56:15.671
        local when = string.gsub(newest, "T", " ")
        when = string.gsub(when, "Z$", "")
        lines[#lines + 1] = when
    end

    local text = table.concat(lines, "\n")

    pcall(function()
        celestia:print(text, STATUS_SHOWN_FOR, STATUS_LEFT, STATUS_BOTTOM,
                       STATUS_FROM_LEFT, STATUS_FROM_BOTTOM)
    end)
end

-- The minimum time between two calls of poll(), in seconds. Celestia calls this
-- module more often than that.
local POLL_EVERY = 0.01

local lastPolled = 0

--- Reads the messages and shows the status, at most 100 times per second.
---
--- All spacecraft call this function, so that it does not depend on one of them being
--- drawn.
local function pollOnce()
    local t = now()

    if t ~= nil and t - lastPolled < POLL_EVERY then
        return
    end

    lastPolled = t or 0
    poll()
    showStatus()
end

--- Returns the slot of a spacecraft: the Slot parameter in cubesat.ssc, or 1.
local function slotOf(parameters)
    local number = 1

    if type(parameters) == "table" and tonumber(parameters.Slot) ~= nil then
        number = tonumber(parameters.Slot)
    end

    if number < 1 or number > MAX_SLOTS then
        number = 1
    end
    return slots[number]
end

--- Creates the orbit of a spacecraft, for the ScriptedOrbit entry of cubesat.ssc.
function RealTimeOrbit(parameters)
    local orbit = {}
    local slot = slotOf(parameters)

    -- In km, and larger than any orbit of the simulators. Celestia uses it to decide
    -- whether the spacecraft has to be drawn.
    orbit.boundingRadius = 50000

    -- Celestia calls the method with this name. If it does not exist, there is no
    -- error message, and the spacecraft stays at the centre of the Earth.
    -- The position is in km, in the frame that cubesat.ssc defines.
    function orbit:position(tjd)
        pollOnce()
        return positionNow(slot)
    end

    return orbit
end

--- Creates the orbit of an invisible object ahead of a spacecraft, for the ScriptedOrbit
--- entry of cubesat.ssc. The arrow of the velocity points to this object.
-- luacheck: globals RealTimePropOrbit
function RealTimePropOrbit(parameters)
    local orbit = {}
    local slot = slotOf(parameters)

    orbit.boundingRadius = 50000

    -- Celestia calls the method with this name, see RealTimeOrbit().
    function orbit:position(tjd)
        pollOnce()
        local x, y, z = positionNow(slot)
        local newest = slot.buffer[#slot.buffer]

        -- Without a velocity, any place will do, except the one of the spacecraft.
        if newest == nil or (newest.vx == 0 and newest.vy == 0 and newest.vz == 0) then
            return x, y, z + 100
        end
        return x + newest.vx * 100, y + newest.vy * 100, z + newest.vz * 100
    end

    return orbit
end

--- Creates the attitude of a spacecraft, for the ScriptedRotation entry of cubesat.ssc.
-- luacheck: globals RealTimeRotation
function RealTimeRotation(parameters)
    local rotation = {}
    local slot = slotOf(parameters)

    -- The attitude is not periodic.
    rotation.period = 0

    -- Celestia calls the method with this name, see orbit:position().
    function rotation:orientation(tjd)
        pollOnce()
        return toCelestiaFrame(orientationNow(slot))
    end

    return rotation
end

-- Celestia looks for the functions in the table that the module returns.
return {
    RealTimeOrbit = RealTimeOrbit,
    RealTimePropOrbit = RealTimePropOrbit,
    RealTimeRotation = RealTimeRotation
}

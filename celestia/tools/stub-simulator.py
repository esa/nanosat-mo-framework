#!/usr/bin/env python3
# ---------------------------------------------------------------------------
# Copyright (C) 2026      European Space Agency
#                         European Space Operations Centre
#                         Darmstadt
#                         Germany
# ---------------------------------------------------------------------------
# System                : ESA NanoSat MO Framework
# ---------------------------------------------------------------------------
# Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
# ---------------------------------------------------------------------------
"""Replaces the simulator in tests of Celestia.

Connects to Celestia, like the CelestiaIf class of the Orekit simulator, and sends the
positions of a circular orbit. After each message, it waits for the answer of Celestia.
"""

import argparse
import math
import socket
import sys
import time

HANDSHAKE = "connection_successful"
RECONNECT_INTERVAL = 3
STOP = "connection_stop"
PROTOCOL_VERSION = "1.1"

SPACECRAFT = "cubesat"
ALTITUDE_KM = 6871.0  # From the centre of the Earth, so about 500 km above the surface


def sample(elapsed, period_s):
    """Returns the position (km), the velocity (km/s) and the attitude (a quaternion)."""
    angle = 2.0 * math.pi * (elapsed % period_s) / period_s

    # A circular orbit
    inclination = math.radians(97.5)
    x = ALTITUDE_KM * math.cos(angle)
    y = ALTITUDE_KM * math.sin(angle) * math.cos(inclination)
    z = ALTITUDE_KM * math.sin(angle) * math.sin(inclination)

    speed = 2.0 * math.pi * ALTITUDE_KM / period_s
    vx = -speed * math.sin(angle)
    vy = speed * math.cos(angle) * math.cos(inclination)
    vz = speed * math.cos(angle) * math.sin(inclination)

    # One rotation about the Z axis in each orbit
    half = angle / 2.0
    q = (math.cos(half), 0.0, 0.0, math.sin(half))

    return (x, y, z), (vx, vy, vz), q


def build_message(now, position, velocity, q):
    """Returns a message in the format of CelestiaIf.buildMessage()."""
    names, values, units = [], [], []

    def add(name, value, unit):
        names.append(name)
        values.append(str(value))
        units.append(unit)

    stamp = time.gmtime(now)
    add("SIM_EPOCH_TIME",
        "%d/%d/%d-%d:%d:%d" % (stamp.tm_year, stamp.tm_mon, stamp.tm_mday,
                               stamp.tm_hour, stamp.tm_min, stamp.tm_sec),
        "UTC")

    for name, value, unit in zip(("X_ICF", "Y_ICF", "Z_ICF"), position,
                                 ("km", "km", "km")):
        add(name, value, unit)
    for name, value, unit in zip(("VX_ICF", "VY_ICF", "VZ_ICF"), velocity,
                                 ("km/s", "km/s", "km/s")):
        add(name, value, unit)
    for name, value in zip(("QS_ICF", "QX_ICF", "QY_ICF", "QZ_ICF"), q):
        add(name, value, "-")

    for name in ("INFO", "ANX", "DNX", "AOS_ESOC", "LOS_ESOC"):
        add(name, "stub", "UTC")

    ids = " ".join(SPACECRAFT for _ in names)
    return ("$DATA_START$ $PROTOCOL_VERSION_%s$ %s // %s // %s // %s $DATA_END$"
            % (PROTOCOL_VERSION, ids, " ".join(names), " ".join(values),
               " ".join(units)))


def serve(host, port, period_s, interval_s):
    while True:
        # Celestia may not run yet.
        try:
            connection = socket.create_connection((host, port), timeout=2)
        except OSError as err:
            print("Cannot connect to Celestia at %s:%d (%s). Retrying."
                  % (host, port, err), flush=True)
            time.sleep(RECONNECT_INTERVAL)
            continue

        connection.settimeout(None)
        connection.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        print("Connected to Celestia at %s:%d" % (host, port), flush=True)
        reader = connection.makefile("r")

        try:
            connection.sendall((HANDSHAKE + "\n").encode())
            reply = reader.readline().strip()
            if not reply:
                print("Celestia did not answer the greeting.", flush=True)
                connection.close()
                continue
            print("Celestia answered the greeting with '%s'" % reply, flush=True)

            started = time.time()
            sent = 0
            while True:
                now = time.time()
                position, velocity, q = sample(now - started, period_s)
                connection.sendall((build_message(now, position, velocity, q)
                                    + "\n").encode())
                sent += 1

                reply = reader.readline().strip()
                if not reply:
                    print("Celestia closed the connection after %d messages." % sent,
                          flush=True)
                    break
                if STOP in reply:
                    print("Celestia ended the connection after %d messages." % sent,
                          flush=True)
                    break
                if sent % 10 == 0:
                    print("%d messages sent, last answer: '%s'"
                          % (sent, reply), flush=True)

                time.sleep(interval_s)
        except (BrokenPipeError, ConnectionResetError):
            print("The connection was lost.", flush=True)
        finally:
            connection.close()
            time.sleep(RECONNECT_INTERVAL)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1",
                        help="machine that Celestia runs on (default: %(default)s)")
    parser.add_argument("--port", type=int, default=5909,
                        help="port that Celestia listens on (default: %(default)s)")
    parser.add_argument("--period", type=float, default=90.0,
                        help="duration of one orbit in seconds (default: %(default)s)")
    parser.add_argument("--interval", type=float, default=0.5,
                        help="seconds between two messages (default: %(default)s)")
    args = parser.parse_args()

    try:
        serve(args.host, args.port, args.period, args.interval)
    except KeyboardInterrupt:
        print("\nStopped.", flush=True)
        return 0
    return 0


if __name__ == "__main__":
    sys.exit(main())

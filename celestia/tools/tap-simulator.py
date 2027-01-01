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
"""Replaces Celestia in tests of a simulator.

Waits for the connection of the simulator, answers its messages, and prints the attitude
each time it changes. Celestia must not run at the same time, because both use the same
port.
"""

import argparse
import socket
import sys
import time

ACK = "connection_alive"
HANDSHAKE = "connection_successful"


def parse(message):
    """Returns the parameters of a message, or None if the message is no sample."""
    if "$DATA_START$" not in message:
        return None
    sections = message.split(" //")
    if len(sections) < 3:
        return None
    names = sections[1].split()
    values = sections[2].split()
    return dict(zip(names, values))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="127.0.0.1",
                        help="address to listen on (default: %(default)s)")
    parser.add_argument("--port", type=int, default=5909,
                        help="port to listen on (default: %(default)s)")
    parser.add_argument("--quiet-after", type=float, default=5.0,
                        help="seconds without a change of the attitude, after which a "
                             "message is printed (default: %(default)s)")
    args = parser.parse_args()

    listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    listener.bind((args.host, args.port))
    listener.listen(1)
    print("Waiting for the simulator on %s:%d ..." % (args.host, args.port), flush=True)

    connection, address = listener.accept()
    connection.settimeout(20)
    print("The simulator has connected from %s:%d" % address, flush=True)
    reader = connection.makefile("r")

    greeting = reader.readline().strip()
    if HANDSHAKE not in greeting:
        print("Unexpected greeting: %r" % greeting)
        return 1
    print("Greeting: %s" % greeting, flush=True)
    connection.sendall((ACK + "\n").encode())

    previous = None
    last_change = time.time()
    reported_stuck = False
    count = 0

    while True:
        line = reader.readline()
        if not line:
            print("The simulator closed the connection after %d messages." % count, flush=True)
            return 0
        count += 1
        connection.sendall((ACK + "\n").encode())

        parameters = parse(line.strip())
        if parameters is None:
            continue

        attitude = tuple(parameters.get(name) for name in
                         ("QS_ICF", "QX_ICF", "QY_ICF", "QZ_ICF"))
        if any(value is None for value in attitude):
            print("[%5d] the message contains no attitude" % count, flush=True)
            continue

        unparsable = [value for value in attitude
                      if value.lower() in ("nan", "-nan", "inf", "-inf")]
        if unparsable:
            print("[%5d] attitude is not a number: %s   <-- Celestia does not show the spacecraft"
                  % (count, " ".join(attitude)), flush=True)
            continue

        if attitude != previous:
            print("[%5d] %s  q = %s" % (count, parameters.get("SIM_EPOCH_TIME", "?"),
                                        " ".join(attitude)), flush=True)
            previous = attitude
            last_change = time.time()
            reported_stuck = False
        elif not reported_stuck and time.time() - last_change > args.quiet_after:
            print("[%5d] the attitude has not changed for %.0f s"
                  % (count, args.quiet_after), flush=True)
            reported_stuck = True


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print("\nStopped.")
    except OSError as err:
        print("Cannot listen on the port (%s). Does Celestia run?" % err)
        sys.exit(1)

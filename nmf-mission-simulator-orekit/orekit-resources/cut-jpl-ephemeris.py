#!/usr/bin/env python3
# ----------------------------------------------------------------------------
# Copyright (C) 2026      European Space Agency
#                         European Space Operations Centre
#                         Darmstadt
#                         Germany
# ----------------------------------------------------------------------------
# System                : ESA NanoSat MO Framework
# ----------------------------------------------------------------------------
# Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft - v2.4
# You may not use this file except in compliance with the License.
#
# Except as expressly set forth in this License, the Software is provided to
# You on an "as is" basis and without warranties of any kind, including without
# limitation merchantability, fitness for a particular purpose, absence of
# defects or errors, accuracy or non-infringement of intellectual property rights.
#
# See the License for the specific language governing permissions and
# limitations under the License.
# ----------------------------------------------------------------------------
"""Cuts the JPL ephemeris in an Orekit data zip to a range of years.

The JPL binary ephemeris (the DE-4xx file of the Orekit data) is two header
records followed by data records of the same size, each holding the
coefficients of every body for a fixed interval of days. This keeps the data
records that overlap the range, unchanged, and sets the range in the header.
The other files of the zip are copied as they are.

Usage: cut-jpl-ephemeris.py ZIP FIRST_YEAR LAST_YEAR
    keeps 1 January of FIRST_YEAR to 1 January of LAST_YEAR, and writes the
    zip in place. Run OrekitDataCoverageTest afterwards: it compares the Sun's
    position with the one of the full file.
"""

import datetime
import os
import re
import struct
import sys
import tempfile
import zipfile

# Offset of the start date, end date and interval (3 doubles) in the header
RANGE_OFFSET = 2652
EPHEMERIS = re.compile(r"(.*/)?([lu]nx)[mp](\d{4})\.(4\d\d)$")


def julian_day(year):
    """The Julian day of 1 January of a year, at 0h."""
    return 2451544.5 + (datetime.date(year, 1, 1) - datetime.date(2000, 1, 1)).days


def cut(data, first_jd, last_jd):
    start, end, step = struct.unpack("<3d", data[RANGE_OFFSET:RANGE_OFFSET + 24])
    if not 0 < step < 1000:
        sys.exit("Not a little-endian JPL ephemeris")
    # The first data record, after the two header records, starts with the
    # start date and the end date of its interval
    offset = data.find(struct.pack("<2d", start, start + step), RANGE_OFFSET + 24)
    if offset < 0 or offset % 2 != 0:
        sys.exit("The first data record was not found")
    size = offset // 2
    if len(data) % size != 0:
        sys.exit("The file is not a whole number of records")

    records = [data[i:i + size] for i in range(offset, len(data), size)]
    kept = [r for r in records
            if struct.unpack("<d", r[8:16])[0] > first_jd and struct.unpack("<d", r[0:8])[0] < last_jd]
    if not kept or struct.unpack("<d", kept[0][0:8])[0] > first_jd \
            or struct.unpack("<d", kept[-1][8:16])[0] < last_jd:
        sys.exit("The ephemeris does not cover the range")

    new_start = struct.unpack("<d", kept[0][0:8])[0]
    new_end = struct.unpack("<d", kept[-1][8:16])[0]
    header = bytearray(data[:offset])
    header[RANGE_OFFSET:RANGE_OFFSET + 16] = struct.pack("<2d", new_start, new_end)
    return bytes(header) + b"".join(kept), new_start, new_end, len(records), len(kept)


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    path, first_year, last_year = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])

    with zipfile.ZipFile(path) as source:
        entries = [(info, source.read(info.filename)) for info in source.infolist()]
    matches = [i for i, (info, _) in enumerate(entries) if EPHEMERIS.match(info.filename)]
    if len(matches) != 1:
        sys.exit("Expected one JPL ephemeris in the zip, found %d" % len(matches))

    info, data = entries[matches[0]]
    data, start, end, before, after = cut(data, julian_day(first_year), julian_day(last_year))
    folder, prefix, _, version = EPHEMERIS.match(info.filename).groups()
    name = "%s%sp%d.%s" % (folder or "", prefix, first_year, version)
    renamed = zipfile.ZipInfo(name, info.date_time)
    renamed.compress_type = info.compress_type
    renamed.external_attr = info.external_attr
    entries[matches[0]] = (renamed, data)

    handle, temporary = tempfile.mkstemp(dir=os.path.dirname(os.path.abspath(path)), suffix=".zip")
    os.close(handle)
    with zipfile.ZipFile(temporary, "w") as target:
        for entry, content in entries:
            target.writestr(entry, content)
    os.replace(temporary, path)
    print("%s -> %s: %d of %d records, JD %.1f to %.1f"
          % (info.filename, name, after, before, start, end))


if __name__ == "__main__":
    main()

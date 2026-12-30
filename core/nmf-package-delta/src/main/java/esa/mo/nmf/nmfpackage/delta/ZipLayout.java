/* ----------------------------------------------------------------------------
 * Copyright (C) 2026      European Space Agency
 *                         European Space Operations Centre
 *                         Darmstadt
 *                         Germany
 * ----------------------------------------------------------------------------
 * System                : ESA NanoSat MO Framework
 * ----------------------------------------------------------------------------
 * Licensed under European Space Agency Public License (ESA-PL) Weak Copyleft – v2.4
 * You may not use this file except in compliance with the License.
 *
 * Except as expressly set forth in this License, the Software is provided to
 * You on an "as is" basis and without warranties of any kind, including without
 * limitation merchantability, fitness for a particular purpose, absence of
 * defects or errors, accuracy or non-infringement of intellectual property rights.
 *
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ----------------------------------------------------------------------------
 */
package esa.mo.nmf.nmfpackage.delta;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where the data of each file is inside a zip file, such as an NMF Package or a
 * JAR.
 */
final class ZipLayout {

    static final int STORED = 0;
    static final int DEFLATED = 8;

    private static final int LOCAL_HEADER = 0x04034b50;
    private static final int DATA_DESCRIPTOR = 0x08074b50;
    private static final int CENTRAL_HEADER = 0x02014b50;
    private static final int END_RECORD = 0x06054b50;
    private static final int LOCAL_HEADER_SIZE = 30;
    private static final int DATA_DESCRIPTOR_SIZE = 16;
    private static final int CENTRAL_HEADER_SIZE = 46;
    private static final int END_RECORD_SIZE = 22;
    private static final int LONGEST_COMMENT = 65535;
    private static final int LARGEST_DIRECTORY = 1 << 26;
    private static final int FLAG_ENCRYPTED = 1;
    private static final int FLAG_DATA_DESCRIPTOR = 1 << 3;

    /**
     * A file of the zip file.
     *
     * @param name its name
     * @param method how it is compressed
     * @param start where its data starts in the zip file
     * @param storedLength the length of its data in the zip file
     * @param length its length, decompressed
     */
    record Entry(String name, int method, long start, long storedLength, long length) {

        long end() {
            return start + storedLength;
        }
    }

    private final List<Entry> entries;

    private ZipLayout(List<Entry> entries) {
        this.entries = entries;
    }

    /** Returns the files that have any data, in the order of their data. */
    List<Entry> entries() {
        return entries;
    }

    /**
     * Reads the layout of a zip file.
     *
     * @param content the bytes of a file
     * @return the layout, or null if the file is not a zip file, or is one that
     * cannot be handled entry by entry, such as one larger than 4 GB
     * @throws IOException if the file cannot be read
     */
    static ZipLayout of(Content content) throws IOException {
        if (content.length() < END_RECORD_SIZE) {
            return null;
        }
        int tailLength = (int) Math.min(content.length(), END_RECORD_SIZE + LONGEST_COMMENT);
        byte[] tail = new byte[tailLength];
        long tailStart = content.length() - tailLength;
        content.read(tailStart, tail, 0, tailLength);

        int end = tailLength - END_RECORD_SIZE;
        while (end >= 0 && !(getInt(tail, end) == END_RECORD
                && end + END_RECORD_SIZE + getShort(tail, end + 20) == tailLength)) {
            end--;
        }
        if (end < 0) {
            return null;
        }

        int count = getShort(tail, end + 10);
        long directoryLength = getInt(tail, end + 12) & 0xFFFFFFFFL;
        long directoryStart = getInt(tail, end + 16) & 0xFFFFFFFFL;
        if (count == 0xFFFF || directoryLength > LARGEST_DIRECTORY
                || directoryStart + directoryLength > tailStart + end) {
            return null;
        }
        byte[] directory = new byte[(int) directoryLength];
        content.read(directoryStart, directory, 0, directory.length);
        return readDirectory(content, directory, directoryStart, count);
    }

    private static ZipLayout readDirectory(Content content, byte[] directory, long directoryStart, int count)
            throws IOException {
        List<Entry> entries = new ArrayList<>();
        byte[] local = new byte[LOCAL_HEADER_SIZE];
        int at = 0;
        for (int n = 0; n < count; n++) {
            if (at + CENTRAL_HEADER_SIZE > directory.length || getInt(directory, at) != CENTRAL_HEADER) {
                return null;
            }
            int method = getShort(directory, at + 10);
            long storedLength = getInt(directory, at + 20) & 0xFFFFFFFFL;
            long length = getInt(directory, at + 24) & 0xFFFFFFFFL;
            int nameLength = getShort(directory, at + 28);
            int next = at + CENTRAL_HEADER_SIZE + nameLength + getShort(directory, at + 30)
                    + getShort(directory, at + 32);
            long header = getInt(directory, at + 42) & 0xFFFFFFFFL;
            if (next > directory.length || header + LOCAL_HEADER_SIZE > directoryStart
                    || (method != STORED && method != DEFLATED)
                    || (getShort(directory, at + 8) & FLAG_ENCRYPTED) != 0) {
                return null;
            }
            content.read(header, local, 0, LOCAL_HEADER_SIZE);
            long start = header + LOCAL_HEADER_SIZE + getShort(local, 26) + getShort(local, 28);
            if (getInt(local, 0) != LOCAL_HEADER || start + storedLength > directoryStart
                    || (method == STORED && storedLength != length)) {
                return null;
            }
            if (storedLength > 0) {
                String name = new String(directory, at + CENTRAL_HEADER_SIZE, nameLength, StandardCharsets.UTF_8);
                entries.add(new Entry(name, method, start, storedLength, length));
            }
            at = next;
        }

        entries.sort(Comparator.comparingLong(Entry::start));
        for (int n = 1; n < entries.size(); n++) {
            if (entries.get(n).start() < entries.get(n - 1).end()) {
                return null;
            }
        }
        return new ZipLayout(entries);
    }

    /**
     * Guesses how long the headers are before the data of the next file, from
     * the headers themselves. It is only a guess, so a delta says how far it is
     * off, which is nearly always zero.
     *
     * @param headers the headers of the zip file, without the data between them
     * @param position where the last header ends
     * @return the length of the headers up to the data of the next file
     */
    static int guessHeaderLength(byte[] headers, int position) {
        int at = position;
        while (at + LOCAL_HEADER_SIZE <= headers.length) {
            int signature = getInt(headers, at);
            if (signature == DATA_DESCRIPTOR) {
                at += DATA_DESCRIPTOR_SIZE;
                continue;
            }
            if (signature != LOCAL_HEADER) {
                break;
            }
            boolean isEmpty = getInt(headers, at + 18) == 0
                    && (getShort(headers, at + 6) & FLAG_DATA_DESCRIPTOR) == 0;
            at += LOCAL_HEADER_SIZE + getShort(headers, at + 26) + getShort(headers, at + 28);
            if (!isEmpty) {
                break;
            }
        }
        return at - position;
    }

    private static int getShort(byte[] data, int at) {
        return data[at] & 0xFF | (data[at + 1] & 0xFF) << 8;
    }

    private static int getInt(byte[] data, int at) {
        return getShort(data, at) | getShort(data, at + 2) << 16;
    }
}

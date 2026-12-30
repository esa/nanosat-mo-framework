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

import java.util.Arrays;
import java.util.List;

/**
 * Writes a new content as a VCDIFF delta (RFC 3284) of an old one, with the
 * default code table and without secondary compression. The copies are all from
 * the old content.
 */
final class VCDIFFEncoder {

    /** The largest window, which the decoder has to hold in memory. */
    private static final int LARGEST_WINDOW = 1 << 22;

    private VCDIFFEncoder() {
    }

    /**
     * Encodes a new content.
     *
     * @param old the old content
     * @param data the new content
     * @param copies what is copied from the old content
     * @param out where the delta is written
     */
    static void encode(byte[] old, byte[] data, List<Copy> copies, DeltaStreams out) {
        DeltaOutput delta = out.get(DeltaStreams.VCDIFF);
        delta.writeBytes(VCDIFFFormat.MAGIC, 0, VCDIFFFormat.MAGIC.length);
        delta.write(0); // No secondary compression, and the default code table

        int next = 0;
        int done = 0; // How much of the next copy is in the last window already
        for (int start = 0; start < data.length; start += LARGEST_WINDOW) {
            int end = Math.min(data.length, start + LARGEST_WINDOW);
            Window window = new Window(old.length);
            int position = start;
            while (next < copies.size() && copies.get(next).newStart() < end) {
                Copy copy = copies.get(next);
                int from = copy.newStart() + done;
                int length = Math.min(copy.length() - done, end - from);
                if (length < VCDIFFFormat.SHORTEST_COPY) {
                    // What is left of a copy that two windows share is too short
                    length = 0;
                } else {
                    window.add(data, position, from - position);
                    window.copy(copy.oldStart() + done, from - start, length);
                    position = from + length;
                }
                if (copy.newStart() + copy.length() > end) {
                    done = end - copy.newStart();
                    break;
                }
                next++;
                done = 0;
            }
            window.add(data, position, end - position);
            window.writeTo(delta, end - start);
        }
    }

    /** Writes a number as VCDIFF does: 7 bits in each byte, the highest first. */
    static void writeInteger(DeltaOutput out, long value) {
        int shift = 0;
        while (value >>> shift > 0x7F) {
            shift += 7;
        }
        for (; shift > 0; shift -= 7) {
            out.write((int) (value >>> shift) & 0x7F | 0x80);
        }
        out.write((int) value & 0x7F);
    }

    /** One window of the delta: its three sections, while they are written. */
    private static final class Window {

        private static final int NONE = -1;
        /** The code of two instructions: by the size of the add and of the copy, and the mode of the copy. */
        private static final int[] ADD_THEN_COPY = new int[5 * 8 * VCDIFFFormat.MODES];
        /** The code of two instructions: a copy of 4 bytes, by its mode, then an add of 1 byte. */
        private static final int[] COPY_THEN_ADD = new int[VCDIFFFormat.MODES];

        static {
            Arrays.fill(ADD_THEN_COPY, NONE);
            for (int n = 0; n < VCDIFFFormat.CODES.length; n++) {
                VCDIFFFormat.Code code = VCDIFFFormat.CODES[n];
                if (code.type() == VCDIFFFormat.ADD && code.secondType() == VCDIFFFormat.COPY) {
                    ADD_THEN_COPY[pair(code.size(), code.secondSize(), code.secondMode())] = n;
                } else if (code.type() == VCDIFFFormat.COPY && code.secondType() == VCDIFFFormat.ADD) {
                    COPY_THEN_ADD[code.mode()] = n;
                }
            }
        }

        private final long sourceLength;
        private final DeltaOutput data = new DeltaOutput();
        private final DeltaOutput instructions = new DeltaOutput();
        private final DeltaOutput addresses = new DeltaOutput();
        private final VCDIFFFormat.AddressCache cache = new VCDIFFFormat.AddressCache();
        private boolean hasCopies;

        /** The last instruction, which may share its code with the next one. */
        private int waitingType = VCDIFFFormat.NOOP;
        private int waitingSize;
        private int waitingMode;

        Window(long sourceLength) {
            this.sourceLength = sourceLength;
        }

        private static int pair(int add, int copy, int mode) {
            return (add * 8 + copy) * VCDIFFFormat.MODES + mode;
        }

        void add(byte[] from, int offset, int length) {
            if (length == 0) {
                return;
            }
            data.writeBytes(from, offset, length);
            if (waitingType == VCDIFFFormat.COPY && waitingSize == VCDIFFFormat.SHORTEST_COPY && length == 1) {
                instructions.write(COPY_THEN_ADD[waitingMode]);
                waitingType = VCDIFFFormat.NOOP;
                return;
            }
            writeWaiting();
            waitingType = VCDIFFFormat.ADD;
            waitingSize = length;
            waitingMode = 0;
        }

        void copy(long address, long position, int length) {
            hasCopies = true;
            int mode = writeAddress(address, sourceLength + position);
            if (waitingType == VCDIFFFormat.ADD && waitingSize <= 4 && length <= 6) {
                int code = ADD_THEN_COPY[pair(waitingSize, length, mode)];
                if (code != NONE) {
                    instructions.write(code);
                    waitingType = VCDIFFFormat.NOOP;
                    return;
                }
            }
            writeWaiting();
            waitingType = VCDIFFFormat.COPY;
            waitingSize = length;
            waitingMode = mode;
        }

        /** Writes the address of a copy in its shortest form, and returns the mode of it. */
        private int writeAddress(long address, long here) {
            long value = address;
            int mode = VCDIFFFormat.MODE_SELF;
            if (here - address < value) {
                value = here - address;
                mode = VCDIFFFormat.MODE_HERE;
            }
            for (int n = 0; n < VCDIFFFormat.NEAR; n++) {
                long distance = address - cache.near[n];
                if (distance >= 0 && distance < value) {
                    value = distance;
                    mode = VCDIFFFormat.FIRST_NEAR_MODE + n;
                }
            }
            int slot = (int) (address % cache.same.length);
            if (value > 0x7F && cache.same[slot] == address) {
                mode = VCDIFFFormat.FIRST_SAME_MODE + slot / 256;
                addresses.write(slot % 256);
            } else {
                writeInteger(addresses, value);
            }
            cache.add(address);
            return mode;
        }

        private void writeWaiting() {
            if (waitingType == VCDIFFFormat.ADD) {
                writeSingle(1, waitingSize, waitingSize <= VCDIFFFormat.LARGEST_ADD_CODE ? waitingSize : 0);
            } else if (waitingType == VCDIFFFormat.COPY) {
                int largest = VCDIFFFormat.LARGEST_COPY_CODE;
                int perMode = largest - VCDIFFFormat.SHORTEST_COPY + 2;
                writeSingle(2 + VCDIFFFormat.LARGEST_ADD_CODE + waitingMode * perMode, waitingSize,
                        waitingSize <= largest ? waitingSize - VCDIFFFormat.SHORTEST_COPY + 1 : 0);
            }
            waitingType = VCDIFFFormat.NOOP;
        }

        private void writeSingle(int firstCode, int size, int offset) {
            instructions.write(firstCode + offset);
            if (offset == 0) {
                writeInteger(instructions, size);
            }
        }

        void writeTo(DeltaOutput out, int targetLength) {
            writeWaiting();
            out.write(hasCopies ? VCDIFFFormat.WINDOW_HAS_SOURCE : 0);
            if (hasCopies) {
                writeInteger(out, sourceLength);
                writeInteger(out, 0);
            }
            DeltaOutput head = new DeltaOutput();
            writeInteger(head, targetLength);
            head.write(0); // The sections are not compressed
            writeInteger(head, data.size());
            writeInteger(head, instructions.size());
            writeInteger(head, addresses.size());
            writeInteger(out, head.size() + data.size() + instructions.size() + addresses.size());
            for (DeltaOutput section : new DeltaOutput[]{head, data, instructions, addresses}) {
                byte[] bytes = section.toByteArray();
                out.writeBytes(bytes, 0, bytes.length);
            }
        }
    }
}

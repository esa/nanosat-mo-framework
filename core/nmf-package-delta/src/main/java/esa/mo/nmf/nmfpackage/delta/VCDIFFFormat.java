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

/**
 * The parts of VCDIFF (RFC 3284) that the encoder and the decoder share: the
 * default code table (section 5.6) and the cache of addresses (section 5.1).
 */
final class VCDIFFFormat {

    static final byte[] MAGIC = {(byte) 0xD6, (byte) 0xC3, (byte) 0xC4, 0};

    /** The window has a source segment, from the old content. */
    static final int WINDOW_HAS_SOURCE = 1;

    static final int NOOP = 0;
    static final int ADD = 1;
    static final int RUN = 2;
    static final int COPY = 3;

    static final int MODE_SELF = 0;
    static final int MODE_HERE = 1;
    static final int FIRST_NEAR_MODE = 2;
    static final int NEAR = 4;
    static final int FIRST_SAME_MODE = FIRST_NEAR_MODE + NEAR;
    static final int SAME = 3;
    static final int MODES = FIRST_SAME_MODE + SAME;

    /** The largest sizes that have a code of their own. */
    static final int LARGEST_ADD_CODE = 17;
    static final int SHORTEST_COPY = 4;
    static final int LARGEST_COPY_CODE = 18;

    /**
     * One or two instructions, which one code stands for. A size of zero says
     * that the size is written after the code.
     */
    record Code(int type, int size, int mode, int secondType, int secondSize, int secondMode) {
    }

    static final Code[] CODES = createCodes();

    private VCDIFFFormat() {
    }

    private static Code[] createCodes() {
        Code[] codes = new Code[256];
        int index = 0;
        codes[index++] = new Code(RUN, 0, 0, NOOP, 0, 0);
        for (int size = 0; size <= LARGEST_ADD_CODE; size++) {
            codes[index++] = new Code(ADD, size, 0, NOOP, 0, 0);
        }
        for (int mode = 0; mode < MODES; mode++) {
            codes[index++] = new Code(COPY, 0, mode, NOOP, 0, 0);
            for (int size = SHORTEST_COPY; size <= LARGEST_COPY_CODE; size++) {
                codes[index++] = new Code(COPY, size, mode, NOOP, 0, 0);
            }
        }
        for (int mode = 0; mode < MODES; mode++) {
            int largestCopy = (mode < FIRST_SAME_MODE) ? 6 : 4;
            for (int add = 1; add <= 4; add++) {
                for (int copy = SHORTEST_COPY; copy <= largestCopy; copy++) {
                    codes[index++] = new Code(ADD, add, 0, COPY, copy, mode);
                }
            }
        }
        for (int mode = 0; mode < MODES; mode++) {
            codes[index++] = new Code(COPY, SHORTEST_COPY, mode, ADD, 1, 0);
        }
        return codes;
    }

    /** The addresses of the last copies, which the address of the next one can be written against. */
    static final class AddressCache {

        final long[] near = new long[NEAR];
        final long[] same = new long[SAME * 256];
        private int next;

        void add(long address) {
            near[next] = address;
            next = (next + 1) % NEAR;
            same[(int) (address % same.length)] = address;
        }
    }
}

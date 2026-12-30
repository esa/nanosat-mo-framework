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

/**
 * Writes or reads bits with arithmetic coding: a bit that was predicted well
 * takes only a small part of a bit in the delta. The same calls write a delta
 * and read it, so that what predicts the bits is written only once.
 */
abstract class BitCoder {

    /** What a probability of 1 is written as. */
    static final int ONE = 1 << 16;
    /** How many bytes the range is kept in. */
    private static final int BYTES = 4;
    private static final long MASK = 0xFFFFFFFFL;

    private long low;
    private long high = MASK;

    /**
     * Writes a bit, or reads it.
     *
     * @param bit the bit to write; it is not used when reading
     * @param probability how probable it is that the bit is 1, more than 0 and
     * less than {@link #ONE}
     * @return the bit
     * @throws IOException if the delta cannot be read
     */
    final int code(int bit, int probability) throws IOException {
        long range = high - low;
        long middle = low + (range >>> 16) * probability + ((range & 0xFFFF) * probability >>> 16);
        int coded = choose(bit, middle);
        if (coded == 1) {
            high = middle;
        } else {
            low = middle + 1;
        }
        while (((low ^ high) & 0xFF000000L) == 0) {
            shift((int) (high >>> 24));
            low = low << 8 & MASK;
            high = high << 8 & MASK | 0xFF;
        }
        return coded;
    }

    /** Returns the bit: 1 is below or at the middle of the range, and 0 is above it. */
    abstract int choose(int bit, long middle);

    /** Writes or reads the next byte, once it is known. */
    abstract void shift(int value) throws IOException;

    /** Writes bits. */
    static final class Writer extends BitCoder {

        private final DeltaOutput out;

        Writer(DeltaOutput out) {
            this.out = out;
        }

        @Override
        int choose(int bit, long middle) {
            return bit;
        }

        @Override
        void shift(int value) {
            out.write(value);
        }

        /** Writes what is left, once all the bits were given. */
        void finish() {
            for (int n = BYTES - 1; n >= 0; n--) {
                out.write((int) (super.low >>> 8 * n));
            }
        }
    }

    /** Reads bits. */
    static final class Reader extends BitCoder {

        private final DeltaInput in;
        private long value;

        Reader(DeltaInput in) throws IOException {
            this.in = in;
            for (int n = 0; n < BYTES; n++) {
                value = value << 8 | in.readByte();
            }
        }

        @Override
        int choose(int bit, long middle) {
            return (value <= middle) ? 1 : 0;
        }

        @Override
        void shift(int known) throws IOException {
            value = value << 8 & MASK | in.readByte();
        }
    }
}

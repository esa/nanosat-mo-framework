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

import java.io.ByteArrayOutputStream;

/**
 * One stream of a delta while it is generated, with the numbers of the delta
 * format: 7 bits in each byte, the lowest first, and the highest bit set in
 * every byte but the last one.
 */
final class DeltaOutput extends ByteArrayOutputStream {

    void writeNumber(long value) {
        long left = value;
        while ((left & ~0x7FL) != 0) {
            write((int) (left & 0x7F) | 0x80);
            left >>>= 7;
        }
        write((int) left);
    }

    /**
     * Writes a number that can be negative, so that a number close to zero is
     * short: 0, -1, 1, -2, 2 are written as 0, 1, 2, 3, 4.
     */
    void writeSigned(long value) {
        writeNumber(value << 1 ^ value >> 63);
    }

    void writeBytes(byte[] data, int offset, int length) {
        write(data, offset, length);
    }
}

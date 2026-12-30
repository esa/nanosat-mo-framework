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

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * One stream of a delta while a package is generated from it. A delta is not to
 * be trusted, so each number is checked where it is read.
 */
final class DeltaInput implements Closeable {

    private final InputStream in;
    private final String name;
    private final byte[] buffer = new byte[8192];

    DeltaInput(InputStream in, String name) {
        this.in = new BufferedInputStream(in, 16384);
        this.name = name;
    }

    int readByte() throws IOException {
        int value = in.read();
        if (value < 0) {
            throw new EOFException("The delta is not complete: its '" + name + "' ends too early");
        }
        return value;
    }

    long readNumber() throws IOException {
        long value = 0;
        for (int shift = 0; shift < 63; shift += 7) {
            int next = readByte();
            value |= (long) (next & 0x7F) << shift;
            if ((next & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("The delta has a number that is too long, in its '" + name + "'");
    }

    long readSigned() throws IOException {
        long value = readNumber();
        return value >>> 1 ^ -(value & 1);
    }

    /**
     * Reads a number that cannot be larger than a limit.
     *
     * @param limit the largest value
     * @param what what the number is, for the error message
     * @return the number
     * @throws IOException if the number is larger or cannot be read
     */
    long readNumber(long limit, String what) throws IOException {
        long value = readNumber();
        if (value < 0 || value > limit) {
            throw new IOException("The delta is not valid: " + what + " is " + value
                    + ", but it can be at most " + limit);
        }
        return value;
    }

    byte[] readBytes(int length) throws IOException {
        byte[] data = in.readNBytes(length);
        if (data.length != length) {
            throw new EOFException("The delta is not complete: its '" + name + "' ends too early");
        }
        return data;
    }

    void copyTo(OutputStream out, long length) throws IOException {
        long left = length;
        while (left > 0) {
            int count = in.read(buffer, 0, (int) Math.min(buffer.length, left));
            if (count < 0) {
                throw new EOFException("The delta is not complete: its '" + name + "' ends too early");
            }
            out.write(buffer, 0, count);
            left -= count;
        }
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}

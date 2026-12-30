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
import java.io.OutputStream;

/**
 * Builds a new content from an old one and the steps that the
 * {@link NMFEncoder} wrote. Neither content has to fit in memory.
 */
final class NMFDecoder implements ContentDecoder {

    private final DeltaInput steps;
    private final DeltaInput newBytes;
    private final DeltaInput gaps;
    private final DeltaInput values;
    private final byte[] piece = new byte[Content.PIECE];

    NMFDecoder(DeltaSource delta) throws IOException {
        this.steps = new DeltaInput(delta.open(DeltaStreams.STEPS), DeltaStreams.STEPS);
        this.newBytes = new DeltaInput(delta.open(DeltaStreams.NEW_BYTES), DeltaStreams.NEW_BYTES);
        this.gaps = new DeltaInput(delta.open(DeltaStreams.CORRECTION_GAPS), DeltaStreams.CORRECTION_GAPS);
        this.values = new DeltaInput(delta.open(DeltaStreams.CORRECTION_VALUES), DeltaStreams.CORRECTION_VALUES);
    }

    @Override
    public void decode(Content old, long newLength, OutputStream out) throws IOException {
        long written = 0;
        long oldPosition = 0;
        boolean copied = false;
        long gap = 0; // The number of copied bytes up to the next correction and with it, or 0 for none

        while (written < newLength) {
            long added = steps.readNumber(newLength - written, "the number of new bytes");
            newBytes.copyTo(out, added);
            written += added;
            if (written == newLength) {
                break;
            }

            long length = steps.readNumber(newLength - written, "the number of copied bytes");
            oldPosition += steps.readSigned();
            if (oldPosition < 0 || oldPosition > old.length() - length) {
                throw new IOException("The delta is not valid: it copies " + length + " bytes at "
                        + oldPosition + " of an old content of " + old.length());
            }
            if (!copied) {
                copied = true;
                gap = gaps.readNumber();
            }
            for (long left = length; left > 0;) {
                int count = (int) Math.min(piece.length, left);
                old.read(oldPosition, piece, 0, count);
                int done = 0;
                while (gap != 0 && gap <= count - done) {
                    done += (int) gap;
                    piece[done - 1] += (byte) values.readByte();
                    gap = gaps.readNumber();
                }
                if (gap != 0) {
                    gap -= count - done;
                }
                out.write(piece, 0, count);
                oldPosition += count;
                left -= count;
            }
            written += length;
        }
        if (gap != 0) {
            throw new IOException("The delta is not valid: it corrects more bytes than it copies");
        }
    }

    @Override
    public void close() throws IOException {
        steps.close();
        newBytes.close();
        gaps.close();
        values.close();
    }
}

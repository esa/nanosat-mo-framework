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
 * {@link PredictedEncoder} wrote. Neither content has to fit in memory.
 */
final class PredictedDecoder implements ContentDecoder {

    private final DeltaInput in;
    private final PredictionModel model;
    private final byte[] piece = new byte[Content.PIECE];

    PredictedDecoder(DeltaSource delta) throws IOException {
        this.in = new DeltaInput(delta.open(DeltaStreams.PREDICTED), DeltaStreams.PREDICTED);
        this.model = new PredictionModel(new BitCoder.Reader(in));
    }

    @Override
    public void decode(Content old, long newLength, OutputStream out) throws IOException {
        long written = 0;
        long oldPosition = 0;
        while (written < newLength) {
            long added = model.codeNumber(PredictionModel.NEW_BYTES, 0);
            check(added >= 0 && added <= newLength - written);
            for (long left = added; left > 0; left -= piece.length) {
                int count = (int) Math.min(piece.length, left);
                model.codeNewBytes(piece, 0, count);
                out.write(piece, 0, count);
            }
            written += added;
            if (written == newLength) {
                break;
            }

            long length = model.codeNumber(PredictionModel.COPIED_BYTES, 0);
            check(length > 0 && length <= newLength - written);
            long distance = model.codeNumber(PredictionModel.PLACE, 0);
            oldPosition += distance >>> 1 ^ -(distance & 1);
            check(oldPosition >= 0 && oldPosition <= old.length() - length);
            for (long left = length; left > 0; left -= piece.length) {
                int count = (int) Math.min(piece.length, left);
                model.codeCopy(old, oldPosition, piece, 0, count);
                out.write(piece, 0, count);
                oldPosition += count;
            }
            written += length;
        }
    }

    private static void check(boolean isValid) throws IOException {
        if (!isValid) {
            throw new IOException("The delta is not valid: it adds or copies bytes outside a content");
        }
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}

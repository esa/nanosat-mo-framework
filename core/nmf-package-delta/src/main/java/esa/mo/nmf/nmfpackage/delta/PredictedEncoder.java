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
import java.util.List;

/**
 * Writes the same steps as the {@link NMFEncoder}, with a model that predicts
 * them. It goes on learning from one content to the next, so the contents have
 * to be decoded in the same order.
 */
final class PredictedEncoder {

    private final BitCoder.Writer writer;
    private final PredictionModel model;

    PredictedEncoder(DeltaOutput out) {
        this.writer = new BitCoder.Writer(out);
        this.model = new PredictionModel(writer);
    }

    /**
     * Encodes a new content.
     *
     * @param old the old content
     * @param data the new content
     * @param copies what is copied from the old content
     * @throws IOException never, since everything is in memory
     */
    void encode(byte[] old, byte[] data, List<Copy> copies) throws IOException {
        Content oldContent = Content.of(old);
        int position = 0;
        long oldEnd = 0;
        for (Copy copy : copies) {
            addNewBytes(data, position, copy.newStart() - position);
            model.codeNumber(PredictionModel.COPIED_BYTES, copy.length());
            long distance = copy.oldStart() - oldEnd;
            model.codeNumber(PredictionModel.PLACE, distance << 1 ^ distance >> 63);
            // The model writes the bytes that it codes back to the array: they stay the same
            model.codeCopy(oldContent, copy.oldStart(), data, copy.newStart(), copy.length());
            position = copy.newStart() + copy.length();
            oldEnd = (long) copy.oldStart() + copy.length();
        }
        if (position < data.length) {
            addNewBytes(data, position, data.length - position);
        }
    }

    private void addNewBytes(byte[] data, int position, int count) throws IOException {
        model.codeNumber(PredictionModel.NEW_BYTES, count);
        model.codeNewBytes(data, position, count);
    }

    /** Has to be called after the last content. */
    void finish() {
        writer.finish();
    }
}

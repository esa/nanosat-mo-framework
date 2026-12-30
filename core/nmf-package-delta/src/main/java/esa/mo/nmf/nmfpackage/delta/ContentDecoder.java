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

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Builds the contents of a new package, one after the other, in the order in
 * which they were encoded.
 */
interface ContentDecoder extends Closeable {

    /**
     * Builds the next content.
     *
     * @param old the old content that it was encoded from
     * @param newLength the length of the new content
     * @param out where the new content is written
     * @throws IOException if the delta is not valid, or on a problem with a file
     */
    void decode(Content old, long newLength, OutputStream out) throws IOException;

    /**
     * Opens the decoder of an encoding.
     *
     * @param encoding the encoding
     * @param delta the streams of the delta
     * @return the decoder
     * @throws IOException if the delta cannot be read
     */
    static ContentDecoder open(Encoding encoding, DeltaSource delta) throws IOException {
        switch (encoding) {
            case NMF:
                return new NMFDecoder(delta);
            case PREDICTED:
                return new PredictedDecoder(delta);
            case VCDIFF:
                return new VCDIFFDecoder(delta);
            default:
                throw new IOException("Unknown encoding: " + encoding);
        }
    }
}

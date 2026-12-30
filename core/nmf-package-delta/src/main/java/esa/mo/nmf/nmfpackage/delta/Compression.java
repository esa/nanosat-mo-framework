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
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * The implementations that can compress the content of a package.
 */
public enum Compression {

    /**
     * The pure-Java implementation of the NMF, which gives the same bytes on
     * every machine.
     */
    NMF {
        @Override
        OutputStream compress(OutputStream out, int level) {
            final DeflateEncoder encoder = new DeflateEncoder(out, level);
            return new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    encoder.write(new byte[]{(byte) b}, 0, 1);
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    encoder.write(b, off, len);
                }

                @Override
                public void close() throws IOException {
                    encoder.finish();
                }
            };
        }
    },
    /**
     * The implementation of the JDK, {@code java.util.zip}. It is faster, but
     * its bytes depend on the zlib that the JDK was built with, so a package
     * that is generated with it can be refused. It is here to be compared.
     */
    JAVA {
        @Override
        OutputStream compress(OutputStream out, int level) {
            final Deflater deflater = new Deflater(level, true);
            return new DeflaterOutputStream(out, deflater, 8192) {
                @Override
                public void close() throws IOException {
                    try {
                        finish();
                    } finally {
                        deflater.end();
                    }
                }
            };
        }
    };

    /**
     * Returns a stream that compresses what is written to it, in the deflate
     * format without a header. Closing it ends the compressed data, and leaves
     * the stream below it open.
     *
     * @param out where the compressed data is written
     * @param level the compression level, from 1 (fastest) to 9 (smallest)
     * @return the stream to write the data to
     */
    abstract OutputStream compress(OutputStream out, int level);
}

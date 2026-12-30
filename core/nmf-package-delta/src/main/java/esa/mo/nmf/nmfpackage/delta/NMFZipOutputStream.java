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
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.zip.Deflater;
import java.util.zip.ZipOutputStream;

/**
 * Writes a zip file whose files are compressed with the pure-Java
 * implementation of the NMF, so that the same files give the same bytes on
 * every machine.
 */
public final class NMFZipOutputStream extends ZipOutputStream {

    /**
     * Constructor.
     *
     * @param out where the zip file is written
     */
    public NMFZipOutputStream(OutputStream out) {
        super(out);
        def.end();
        def = new PureJavaDeflater();
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            def.end();
        }
    }

    /**
     * Gives {@link ZipOutputStream} the implementation of the NMF, in the form
     * that it expects.
     */
    private static final class PureJavaDeflater extends Deflater {

        private static final int DEFAULT_LEVEL = 6;

        private final CompressedData compressed = new CompressedData();
        private int level = DEFAULT_LEVEL;
        private DeflateEncoder encoder = new DeflateEncoder(compressed, level);
        private boolean finishing;
        private long bytesRead;
        private long bytesWritten;

        PureJavaDeflater() {
            super(DEFAULT_COMPRESSION, true);
        }

        @Override
        public void setLevel(int newLevel) {
            level = (newLevel == DEFAULT_COMPRESSION) ? DEFAULT_LEVEL : newLevel;
            if (bytesRead == 0) {
                encoder = new DeflateEncoder(compressed, level);
            }
        }

        @Override
        public void setInput(byte[] input, int off, int len) {
            try {
                encoder.write(input, off, len);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex); // It writes to memory
            }
            bytesRead += len;
        }

        @Override
        public boolean needsInput() {
            return compressed.isEmpty();
        }

        @Override
        public void finish() {
            if (finishing) {
                return;
            }
            finishing = true;
            try {
                encoder.finish();
            } catch (IOException ex) {
                throw new UncheckedIOException(ex); // It writes to memory
            }
        }

        @Override
        public boolean finished() {
            return finishing && compressed.isEmpty();
        }

        @Override
        public int deflate(byte[] output, int off, int len) {
            int count = compressed.take(output, off, len);
            bytesWritten += count;
            return count;
        }

        @Override
        public long getBytesRead() {
            return bytesRead;
        }

        @Override
        public long getBytesWritten() {
            return bytesWritten;
        }

        @Override
        public void reset() {
            encoder = new DeflateEncoder(compressed, level);
            finishing = false;
            bytesRead = 0;
            bytesWritten = 0;
        }
    }

    /** The compressed data that has not been written to the zip file yet. */
    private static final class CompressedData extends ByteArrayOutputStream {

        private int taken;

        boolean isEmpty() {
            return taken == count;
        }

        int take(byte[] output, int off, int len) {
            int size = Math.min(len, count - taken);
            System.arraycopy(buf, taken, output, off, size);
            taken += size;
            if (taken == count) {
                reset();
                taken = 0;
            }
            return size;
        }
    }
}

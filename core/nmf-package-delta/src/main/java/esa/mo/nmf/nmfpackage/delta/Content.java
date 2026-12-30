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

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;

/**
 * Some bytes that can be read at any position, from memory or from a file.
 */
abstract class Content {

    /** The size of the pieces that a content is copied in. */
    static final int PIECE = 8192;

    abstract long length();

    /**
     * Reads some bytes. The caller checks that they are inside the content.
     *
     * @param position where the bytes start in the content
     * @param target where they are put
     * @param offset where they start in the target
     * @param count the number of bytes
     * @throws IOException if they cannot be read
     */
    abstract void read(long position, byte[] target, int offset, int count) throws IOException;

    /** Returns a part of this content, which is checked to be inside it. */
    final Content part(long start, long length) throws IOException {
        if (start < 0 || length < 0 || start > length() - length) {
            throw new IOException("A part of the old package is outside it: " + length + " bytes at "
                    + start + " of " + length());
        }
        final Content whole = this;
        return new Content() {
            @Override
            long length() {
                return length;
            }

            @Override
            void read(long position, byte[] target, int offset, int count) throws IOException {
                whole.read(start + position, target, offset, count);
            }
        };
    }

    final byte[] readAll() throws IOException {
        if (length() > Integer.MAX_VALUE - 8) {
            throw new IOException("A content of " + length() + " bytes does not fit in memory");
        }
        byte[] data = new byte[(int) length()];
        read(0, data, 0, data.length);
        return data;
    }

    final void copyTo(OutputStream out) throws IOException {
        byte[] piece = new byte[PIECE];
        for (long position = 0; position < length();) {
            int count = (int) Math.min(piece.length, length() - position);
            read(position, piece, 0, count);
            out.write(piece, 0, count);
            position += count;
        }
    }

    static Content of(byte[] data) {
        return new Content() {
            @Override
            long length() {
                return data.length;
            }

            @Override
            void read(long position, byte[] target, int offset, int count) {
                System.arraycopy(data, (int) position, target, offset, count);
            }
        };
    }

    /** Returns bytes of a file, read from it when they are needed. */
    static Content ofFile(FileChannel file, long start, long length) {
        return new Content() {
            // Most reads go on where the last one ended, so the file is read in larger pieces
            private final byte[] ahead = new byte[65536];
            private long aheadStart;
            private int aheadLength;

            @Override
            long length() {
                return length;
            }

            @Override
            void read(long position, byte[] target, int offset, int count) throws IOException {
                if (count > ahead.length) {
                    readFile(file, start + position, ByteBuffer.wrap(target, offset, count));
                    return;
                }
                if (position < aheadStart || position + count > aheadStart + aheadLength) {
                    int size = (int) Math.min(ahead.length, length - position);
                    aheadLength = 0;
                    readFile(file, start + position, ByteBuffer.wrap(ahead, 0, size));
                    aheadStart = position;
                    aheadLength = size;
                }
                System.arraycopy(ahead, (int) (position - aheadStart), target, offset, count);
            }
        };
    }

    /** Returns bytes of a file, which is mapped into memory; a map holds at most 2 GB. */
    static Content ofMappedFile(FileChannel file, long start, long length) throws IOException {
        final int mapSize = 1 << 30;
        final MappedByteBuffer[] maps = new MappedByteBuffer[(int) ((length + mapSize - 1) / mapSize)];
        for (int n = 0; n < maps.length; n++) {
            long from = (long) n * mapSize;
            maps[n] = file.map(FileChannel.MapMode.READ_ONLY, start + from, Math.min(mapSize, length - from));
        }
        return new Content() {
            @Override
            long length() {
                return length;
            }

            @Override
            void read(long position, byte[] target, int offset, int count) {
                int done = 0;
                while (done < count) {
                    MappedByteBuffer map = maps[(int) ((position + done) / mapSize)];
                    int at = (int) ((position + done) % mapSize);
                    int size = Math.min(count - done, map.capacity() - at);
                    map.get(at, target, offset + done, size);
                    done += size;
                }
            }
        };
    }

    private static void readFile(FileChannel file, long position, ByteBuffer target) throws IOException {
        long at = position;
        while (target.hasRemaining()) {
            int count = file.read(target, at);
            if (count < 0) {
                throw new EOFException("The old package ends too early");
            }
            at += count;
        }
    }
}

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
package esa.mo.com.impl.sync;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.Assert;
import org.junit.Test;

/**
 * Holds that the objects ArchiveSync sends come back as they were sent.
 *
 * The objects are compressed and sent in chunks. Data that compresses little,
 * or not at all, such as a picture, is larger compressed than it was before:
 * a single read of the inflated stream then returns before the end of it, and
 * the bytes it did not reach were left as zeros.
 */
public class CompressionTest {

    private static final int[] SIZES = {1, 10, 100, 1000, 100000};
    private static final int[] CHUNK_SIZES = {5, 64, 4096};
    private static final byte[] DATA = "the objects of the Archive".getBytes();

    @Test
    public void dataThatDoesNotCompressComesBackWhole() throws IOException {
        Random random = new Random(42);
        for (int size : SIZES) {
            byte[] data = new byte[size];
            random.nextBytes(data);
            assertRoundTrip(data);
        }
    }

    @Test
    public void dataThatCompressesComesBackWhole() throws IOException {
        for (int size : SIZES) {
            byte[] data = new byte[size];
            for (int i = 0; i < size; i++) {
                data[i] = (byte) (i % 7);
            }
            assertRoundTrip(data);
        }
    }

    @Test
    public void chunksOfDifferentSizesAreJoined() throws IOException {
        byte[] compressed = EncodeDecode.compress(DATA);
        List<byte[]> chunks = new ArrayList<>();
        chunks.add(Arrays.copyOfRange(compressed, 0, 3));
        chunks.add(Arrays.copyOfRange(compressed, 3, 10));
        chunks.add(Arrays.copyOfRange(compressed, 10, compressed.length));

        Assert.assertArrayEquals(DATA, EncodeDecode.decompress(chunks));
    }

    /**
     * The uncompressed size is part of the data, and 27 bytes that declare
     * 2 GB used to reserve 4 GB: twice the declared size.
     */
    @Test
    public void theMemoryForADeclaredSizeIsNotReserved() throws IOException {
        long before = allocatedBytes();

        Assert.assertNull(decompress(100_000_000, EncodeDecode.compress(DATA)));
        Assert.assertTrue("The declared size was reserved", allocatedBytes() - before < 1_000_000);
    }

    @Test
    public void dataOfAnotherSizeIsRefused() throws IOException {
        for (int size : new int[]{0, DATA.length - 1, DATA.length + 1, -1, Integer.MIN_VALUE}) {
            Assert.assertNull("size " + size, decompress(size, EncodeDecode.compress(DATA)));
        }
    }

    @Test
    public void dataThatIsTooShortIsRefused() {
        for (int length = 0; length < 10; length++) {
            Assert.assertNull("length " + length, EncodeDecode.decompress(Collections.singletonList(new byte[length])));
        }
    }

    /**
     * The checksum comes after the data: a decoder that stops once it has the
     * size that it expects never gets to it.
     */
    @Test
    public void damagedDataIsNoticed() throws IOException {
        byte[] compressed = EncodeDecode.compress(DATA);
        compressed[compressed.length - 8] ^= 1; // The first byte of the checksum

        Assert.assertNull(EncodeDecode.decompress(Collections.singletonList(compressed)));
    }

    private static byte[] decompress(int declaredSize, byte[] compressed) {
        ByteBuffer.wrap(compressed).putInt(declaredSize);
        return EncodeDecode.decompress(Collections.singletonList(compressed));
    }

    private static long allocatedBytes() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    private static void assertRoundTrip(byte[] data) throws IOException {
        byte[] compressed = EncodeDecode.compress(data);
        for (int chunkSize : CHUNK_SIZES) {
            byte[] decompressed = EncodeDecode.decompress(split(compressed, chunkSize));
            Assert.assertArrayEquals("size " + data.length + ", chunks of " + chunkSize, data, decompressed);
        }
    }

    private static List<byte[]> split(byte[] bytes, int chunkSize) {
        List<byte[]> chunks = new ArrayList<>();
        for (int from = 0; from < bytes.length; from += chunkSize) {
            chunks.add(Arrays.copyOfRange(bytes, from, Math.min(from + chunkSize, bytes.length)));
        }
        return chunks;
    }
}

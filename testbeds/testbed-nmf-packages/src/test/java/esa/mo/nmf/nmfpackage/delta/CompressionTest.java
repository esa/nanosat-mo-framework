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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Random;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests the compression of the NMF. The test that what it writes never changes
 * is with the compression itself, in nmf-package-delta.
 */
public class CompressionTest {

    private static byte[] fixedContent() throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.write(TestContents.text(1, 150_000));
        content.write(TestContents.noise(2, 70_000));
        content.write(new byte[90_000]);
        content.write(TestContents.edit(TestContents.text(1, 50_000), 3, 200));
        return content.toByteArray();
    }

    private static byte[] compress(byte[] content, int level, Random pieces) throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (OutputStream out = Compression.NMF.compress(compressed, level)) {
            int position = 0;
            while (position < content.length) {
                int count = (pieces == null) ? content.length
                        : Math.min(content.length - position, 1 + pieces.nextInt(20_000));
                out.write(content, position, count);
                position += count;
            }
        }
        return compressed.toByteArray();
    }

    private static byte[] decompress(byte[] compressed) throws IOException {
        return new InflaterInputStream(new ByteArrayInputStream(compressed), new Inflater(true)).readAllBytes();
    }

    @Test
    public void theCompressedBytesDoNotDependOnHowTheContentIsWritten() throws Exception {
        byte[] content = fixedContent();
        for (int level = 1; level <= 9; level++) {
            Assert.assertArrayEquals("Level " + level,
                    compress(content, level, null), compress(content, level, new Random(level)));
        }
    }

    @Test
    public void anyContentCanBeDecompressed() throws Exception {
        for (int level = 1; level <= 9; level++) {
            for (int length : new int[]{0, 1, 2, 3, 257, 258, 259, 32_767, 32_768, 65_535, 65_537}) {
                Assert.assertArrayEquals(TestContents.text(length, length),
                        decompress(compress(TestContents.text(length, length), level, null)));
                Assert.assertArrayEquals(TestContents.noise(length, length),
                        decompress(compress(TestContents.noise(length, length), level, null)));
            }
            Assert.assertArrayEquals(fixedContent(), decompress(compress(fixedContent(), level, null)));
        }
    }

    @Test
    public void aZipFileOfTheNMFCanBeRead() throws Exception {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        byte[] content = fixedContent();
        try (NMFZipOutputStream out = new NMFZipOutputStream(file)) {
            for (int level = 1; level <= 9; level++) {
                out.setLevel(level);
                out.putNextEntry(new ZipEntry("level-" + level));
                out.write(content);
                out.closeEntry();
            }
        }
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file.toByteArray()))) {
            for (int level = 1; level <= 9; level++) {
                Assert.assertEquals("level-" + level, in.getNextEntry().getName());
                Assert.assertArrayEquals(content, in.readAllBytes()); // It also checks the CRC-32
            }
            Assert.assertNull(in.getNextEntry());
        }
    }
}

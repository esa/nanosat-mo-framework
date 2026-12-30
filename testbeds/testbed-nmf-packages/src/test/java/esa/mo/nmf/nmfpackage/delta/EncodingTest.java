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
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests the encodings: what is decoded must be what was encoded.
 */
public class EncodingTest {

    private static final byte[] NOTHING = new byte[0];

    private static DeltaSource sourceOf(DeltaStreams streams) {
        Map<String, DeltaOutput> all = streams.all();
        return name -> all.containsKey(name) ? new ByteArrayInputStream(all.get(name).toByteArray())
                : InputStream.nullInputStream();
    }

    private static DeltaStreams encode(Encoding encoding, boolean corrections, int shortestCopy, byte[]... contents)
            throws IOException {
        DeltaStreams streams = new DeltaStreams();
        PredictedEncoder predicted = (encoding == Encoding.PREDICTED)
                ? new PredictedEncoder(streams.get(DeltaStreams.PREDICTED)) : null;
        for (int n = 0; n < contents.length; n += 2) {
            CopyFinder finder = new CopyFinder(contents[n], shortestCopy);
            List<Copy> copies = (corrections && encoding != Encoding.VCDIFF)
                    ? finder.findCopies(contents[n + 1]) : finder.findExactCopies(contents[n + 1]);
            if (encoding == Encoding.VCDIFF) {
                VCDIFFEncoder.encode(contents[n], contents[n + 1], copies, streams);
            } else if (encoding == Encoding.PREDICTED) {
                predicted.encode(contents[n], contents[n + 1], copies);
            } else {
                NMFEncoder.encode(contents[n], contents[n + 1], copies, streams);
            }
        }
        if (predicted != null) {
            predicted.finish();
        }
        return streams;
    }

    /** Encodes pairs of an old and a new content in one delta, and checks that all are decoded. */
    private static void check(byte[]... contents) throws IOException {
        for (Encoding encoding : Encoding.values()) {
            for (int shortestCopy : new int[]{4, 8, 16, 32}) {
                for (boolean corrections : new boolean[]{true, false}) {
                    DeltaSource source = sourceOf(encode(encoding, corrections, shortestCopy, contents));
                    try (ContentDecoder decoder = ContentDecoder.open(encoding, source)) {
                        for (int n = 0; n < contents.length; n += 2) {
                            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
                            decoder.decode(Content.of(contents[n]), contents[n + 1].length, decoded);
                            Assert.assertArrayEquals(encoding + ", corrections " + corrections + ", shortest copy "
                                    + shortestCopy, contents[n + 1], decoded.toByteArray());
                        }
                    }
                }
            }
        }
    }

    @Test
    public void smallAndEmptyContents() throws Exception {
        byte[] small = "NMF".getBytes(StandardCharsets.US_ASCII);
        check(NOTHING, NOTHING, NOTHING, small, small, NOTHING, small, small,
                small, "NanoSat MO Framework".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    public void editedContents() throws Exception {
        for (int seed = 0; seed < 8; seed++) {
            byte[] text = TestContents.text(seed, 20_000);
            byte[] noise = TestContents.noise(seed, 20_000);
            check(text, TestContents.edit(text, seed, 1 + 5 * seed), noise, TestContents.edit(noise, seed, 1 + 5 * seed),
                    text, noise, noise, text);
        }
    }

    @Test
    public void contentsWithManyRepetitions() throws Exception {
        byte[] zeros = new byte[100_000];
        byte[] mostlyZeros = zeros.clone();
        for (int n = 0; n < zeros.length; n += 997) {
            mostlyZeros[n] = (byte) n;
        }
        check(zeros, mostlyZeros, mostlyZeros, zeros, zeros, new byte[70_000], new byte[10], zeros);
    }

    @Test
    public void aContentLargerThanAWindowOfVCDIFF() throws Exception {
        byte[] old = TestContents.noise(5, 9_000_000);
        byte[] changed = TestContents.edit(old, 6, 300);
        for (Encoding encoding : Encoding.values()) {
            DeltaSource source = sourceOf(encode(encoding, true, 16, old, changed));
            try (ContentDecoder decoder = ContentDecoder.open(encoding, source)) {
                ByteArrayOutputStream decoded = new ByteArrayOutputStream();
                decoder.decode(Content.of(old), changed.length, decoded);
                Assert.assertArrayEquals(changed, decoded.toByteArray());
            }
        }
    }

    @Test
    public void correctionsMakeADeltaSmallerWhenManySingleBytesChange() throws Exception {
        byte[] old = TestContents.noise(7, 200_000);
        byte[] changed = old.clone();
        for (int n = 0; n < changed.length; n += 20) {
            changed[n] += 8;
        }
        long withCorrections = encode(Encoding.NMF, true, 8, old, changed).compressedSize();
        long withoutCorrections = encode(Encoding.NMF, false, 8, old, changed).compressedSize();
        Assert.assertTrue(withCorrections + " bytes instead of " + withoutCorrections,
                withCorrections * 4 < withoutCorrections);
    }
}

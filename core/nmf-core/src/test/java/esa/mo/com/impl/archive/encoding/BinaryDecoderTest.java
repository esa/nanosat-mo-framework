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
package esa.mo.com.impl.archive.encoding;

import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import org.ccsds.moims.mo.mal.MALException;
import org.ccsds.moims.mo.mal.structures.Blob;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that the decoder of the Archive reads no more than the data it holds.
 */
public class BinaryDecoderTest {

    private static final int LONGER_THAN_THE_DATA = 100_000_000;

    /**
     * The length of a Blob is part of the data, and the data can be damaged:
     * the memory for it was reserved before looking at how much data is left,
     * and the bytes that are not there were filled with zeros.
     */
    @Test
    public void aBlobLongerThanTheDataIsRefused() throws MALException {
        BinaryDecoder decoder = new BinaryDecoder(lengthWithoutItsData());
        long before = allocatedBytes();

        try {
            decoder.decodeNullableBlob();
            Assert.fail("The Blob was accepted");
        } catch (MALException ex) {
            Assert.assertTrue("The declared length was reserved", allocatedBytes() - before < 1_000_000);
        }
    }

    @Test(expected = MALException.class)
    public void aStringLongerThanTheDataIsRefused() throws MALException {
        new BinaryDecoder(lengthWithoutItsData()).decodeNullableString();
    }

    @Test(expected = MALException.class)
    public void nothingIsReadAfterTheEndOfTheData() throws MALException {
        new BinaryDecoder(new byte[0]).decodeNullableLong();
    }

    @Test
    public void aBlobThatIsThereIsRead() throws MALException {
        byte[] content = {1, 2, 3};
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryEncoder(bytes).encodeNullableBlob(new Blob(content));

        Assert.assertArrayEquals(content, new BinaryDecoder(bytes.toByteArray()).decodeNullableBlob().getValue());
    }

    private static byte[] lengthWithoutItsData() throws MALException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new BinaryEncoder(bytes).encodeInteger(LONGER_THAN_THE_DATA);
        return bytes.toByteArray();
    }

    private static long allocatedBytes() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }
}

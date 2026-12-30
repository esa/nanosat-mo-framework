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
import java.nio.charset.StandardCharsets;
import org.junit.Assert;
import org.junit.Test;

/**
 * Tests that the decoder of the VCDIFF encoding follows the standard.
 */
public class VCDIFFDecoderTest {

    /**
     * Decodes the example of the standard (RFC 3284, section 3), written by
     * hand. It has the two things that the encoder of the NMF does not write: a
     * run, and a copy of bytes that the copy itself writes.
     */
    @Test
    public void theExampleOfTheStandard() throws Exception {
        byte[] old = "abcdefghijklmnop".getBytes(StandardCharsets.US_ASCII);
        byte[] delta = {
            (byte) 0xD6, (byte) 0xC3, (byte) 0xC4, 0, 0, // the header
            1, 16, 0, // the source: 16 old bytes, from position 0 on
            19, // the length of what follows
            28, 0, // 28 new bytes, and no compressed sections
            5, 6, 3, // the lengths of the new bytes, of the instructions and of the addresses
            'w', 'x', 'y', 'z', 'z',
            20, 5, 20, 28, 0, 4, // copy 4, add 4, copy 4, copy 12, and a run of 4
            0, 4, 24 // the last copy starts in the new bytes, and goes on over what it writes itself
        };
        DeltaSource source = name -> new ByteArrayInputStream(delta);
        try (ContentDecoder decoder = new VCDIFFDecoder(source)) {
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            decoder.decode(Content.of(old), 28, decoded);
            Assert.assertEquals("abcdwxyzefghefghefghefghzzzz", decoded.toString(StandardCharsets.US_ASCII));
        }
    }
}

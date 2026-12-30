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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;
import org.junit.Assert;
import org.junit.Test;

/**
 * Holds that the compression of the NMF never changes once it is released: a
 * spacecraft with an earlier version of the NMF generates its packages with the
 * compression that it has. The other tests of the compression are in
 * testbed-nmf-packages, since they take longer.
 */
public class CompressionTest {

    private static final String[] WORDS = {"parameter", "action", "alert", "archive", "the", "=", ";\n", "{", "42"};

    /** The SHA-256 of what each level writes for the content of {@link #fixedContent()}. */
    private static final String[] EXPECTED = {
        "0193e052ae7f74a5f487e75df7655e4e381cc4d0c662ff380a55ccaabfe0141c",
        "a09e941b2232d28a2cf9efb7b9bf64be106064857a5249b0cd1900b7e6a6aa8a",
        "21b657c22102af032fba03ffa00f2832724b8e943225dbf83501fe2a8d98c01b",
        "89114e4e1ebdce38f2260af03b4479aba509adb3e2f602b4c85158ea0402ec8e",
        "86fece5845fec5c1c07b9daac55196fb3e657163150b083cd46e354cec3c508b",
        "4d48e87cf9574bad73183a4dad4649509115e8945c278954cbdac5601cce9bbc",
        "a00f5b060a97886e1fefdc63c5a4abe562b220ce756d65611e95379644c5a450",
        "36ed2a17a7e35655945792abd3fb2ee3531f33a3d6ad5160a4f12bc32166ce9e",
        "48a1a1dd44989aa3e1cb90c569338a012a0038fe2521b0e81c4f1b93b8e9378a"
    };

    /** Text, bytes that do not compress, zeros, and a part of the text again, with some changes. */
    private static byte[] fixedContent() throws IOException {
        Random random = new Random(1);
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        while (content.size() < 150_000) {
            content.write((WORDS[random.nextInt(WORDS.length)] + " ").getBytes(StandardCharsets.US_ASCII));
        }
        byte[] text = content.toByteArray();
        byte[] noise = new byte[70_000];
        random.nextBytes(noise);
        content.write(noise);
        content.write(new byte[90_000]);
        for (int n = 0; n < text.length; n += 250) {
            text[n]++;
        }
        content.write(text, 0, 50_000);
        return content.toByteArray();
    }

    @Test
    public void theCompressedBytesNeverChange() throws Exception {
        byte[] content = fixedContent();
        for (int level = 1; level <= 9; level++) {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (OutputStream out = Compression.NMF.compress(compressed, level)) {
                out.write(content);
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(compressed.toByteArray());
            Assert.assertEquals("Level " + level, EXPECTED[level - 1], HexFormat.of().formatHex(digest));
        }
    }
}

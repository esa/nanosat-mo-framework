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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;

/**
 * Contents that are the same on every computer.
 */
final class TestContents {

    private static final String[] WORDS = {"parameter", "action", "alert", "aggregation", "archive", "supervisor",
        "the", "of", "a", "to", "=", ";\n", "{", "}", "0x", "42", "int", "public", "static", "return"};

    private TestContents() {
    }

    /** Text that compresses well. */
    static byte[] text(long seed, int length) {
        Random random = new Random(seed);
        StringBuilder text = new StringBuilder(length + 16);
        while (text.length() < length) {
            text.append(WORDS[random.nextInt(WORDS.length)]).append(' ');
        }
        text.setLength(length);
        return text.toString().getBytes(StandardCharsets.US_ASCII);
    }

    /** Bytes that do not compress. */
    static byte[] noise(long seed, int length) {
        byte[] noise = new byte[length];
        new Random(seed).nextBytes(noise);
        return noise;
    }

    /**
     * Changes a content as a new version of it could: some bytes differ, and
     * some parts are added, removed or moved.
     */
    static byte[] edit(byte[] content, long seed, int edits) {
        Random random = new Random(seed);
        byte[] edited = content.clone();
        for (int n = 0; n < edits; n++) {
            int position = random.nextInt(edited.length + 1);
            int length = random.nextInt(Math.min(200, edited.length - position) + 1);
            byte[] piece = noise(random.nextLong(), random.nextInt(60));
            switch (random.nextInt(4)) {
                case 0:
                    for (int at = position; at < position + length; at += 1 + random.nextInt(9)) {
                        edited[at] += 4;
                    }
                    break;
                case 1:
                    edited = join(edited, 0, position, piece, edited, position);
                    break;
                case 2:
                    edited = join(edited, 0, position, new byte[0], edited, position + length);
                    break;
                default:
                    byte[] moved = Arrays.copyOfRange(edited, position, position + length);
                    edited = join(edited, 0, position, new byte[0], edited, position + length);
                    int target = random.nextInt(edited.length + 1);
                    edited = join(edited, 0, target, moved, edited, target);
                    break;
            }
        }
        return edited;
    }

    private static byte[] join(byte[] first, int from, int to, byte[] middle, byte[] last, int start) {
        byte[] joined = new byte[to - from + middle.length + last.length - start];
        System.arraycopy(first, from, joined, 0, to - from);
        System.arraycopy(middle, 0, joined, to - from, middle.length);
        System.arraycopy(last, start, joined, to - from + middle.length, last.length - start);
        return joined;
    }
}

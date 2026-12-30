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
import java.util.Arrays;

/**
 * Predicts everything that the encoding of the NMF writes. Most of it is about
 * which of the copied bytes are corrected, and that depends on the old bytes:
 * in a program, the address after the same instruction changes again and again.
 * <p>
 * Each method writes a value or reads it, depending on the {@link BitCoder}.
 */
final class PredictionModel {

    /** A number of new bytes, a number of copied bytes, or the place of a copy. */
    static final int NEW_BYTES = 0;
    static final int COPIED_BYTES = 1;
    static final int PLACE = 2;

    private static final int TABLE_BITS = 18;
    /** How many old bytes before a copied byte, and after it, are used to predict its correction. */
    private static final int BEFORE = 4;
    private static final int AFTER = 1;

    private final BitCoder coder;
    private final BitPredictor numbers = new BitPredictor(4, 16, 256);
    private final BitPredictor newBytes = new BitPredictor(5, TABLE_BITS, 256);
    private final BitPredictor isCorrected = new BitPredictor(7, TABLE_BITS - 1, 64);
    private final BitPredictor corrections = new BitPredictor(6, TABLE_BITS, 256);
    private final RareCorrections rareCorrections = new RareCorrections();

    private final byte[] oldBytes = new byte[BEFORE + Content.PIECE + AFTER];
    /** The last number of each kind. */
    private final long[] lastNumbers = new long[3];
    /** The last new bytes, the last one in the lowest 8 bits. */
    private long lastNewBytes;
    private long countOfNewBytes;
    /** Which of the last copied bytes were corrected, the last one in the lowest bit. */
    private int history;
    private int lastCorrection;
    private int correctionBefore;
    /** The last correction of each pair of old bytes. */
    private final byte[] lastCorrectionOf = new byte[1 << 16];

    PredictionModel(BitCoder coder) {
        this.coder = coder;
    }

    /** Writes or reads a number that is not negative: 7 bits in each byte, as in the rest of the delta. */
    long codeNumber(int kind, long value) throws IOException {
        long left = value;
        long result = 0;
        int before = 0;
        for (int shift = 0; shift < 63; shift += 7) {
            int next = (int) (left & 0x7F) | ((left >>> 7 == 0) ? 0 : 0x80);
            int coded = 1;
            for (int bit = 7; bit >= 0; bit--) {
                if (isStartOfHalfByte(bit)) {
                    long place = coded | (long) kind << 8 | (long) shift << 10;
                    numbers.setContextOfHalfByte(0, place);
                    numbers.setContextOfHalfByte(1, place | (long) before << 16);
                    numbers.setContextOfHalfByte(2, place | (lastNumbers[kind] & 0xFFFF) << 16);
                    numbers.setContextOfHalfByte(3, place | (lastNumbers[(kind + 2) % 3] & 0xFFFF) << 16
                            | (long) before << 32);
                }
                coded = coded << 1 | code(numbers, coded, slotOf(coded, bit), next >> bit & 1);
            }
            before = coded & 0xFF;
            result |= (long) (before & 0x7F) << shift;
            left >>>= 7;
            if ((before & 0x80) == 0) {
                lastNumbers[kind] = result;
                return result;
            }
        }
        throw new IOException("The delta has a number that is too long");
    }

    /** Writes new bytes from an array, or reads them into it. */
    void codeNewBytes(byte[] data, int offset, int count) throws IOException {
        for (int n = offset; n < offset + count; n++) {
            long last = lastNewBytes;
            int coded = 1;
            for (int bit = 7; bit >= 0; bit--) {
                if (isStartOfHalfByte(bit)) {
                    newBytes.setContextOfHalfByte(0, coded);
                    newBytes.setContextOfHalfByte(1, coded | (last & 0xFF) << 8);
                    newBytes.setContextOfHalfByte(2, coded | (last & 0xFFFF) << 8);
                    newBytes.setContextOfHalfByte(3, coded | (last & 0xFFFFFF) << 8);
                    newBytes.setContextOfHalfByte(4, coded | (last & 0xFF0000FFL) << 8 | (countOfNewBytes & 3) << 40);
                }
                coded = coded << 1 | code(newBytes, coded, slotOf(coded, bit), data[n] >> bit & 1);
            }
            data[n] = (byte) coded;
            lastNewBytes = last << 8 | coded & 0xFF;
            countOfNewBytes++;
        }
    }

    /**
     * Writes how some new bytes differ from the old bytes that they are copied
     * from, or reads them.
     *
     * @param old the old content
     * @param position where the old bytes start in it
     * @param data the new bytes, which are changed when reading
     * @param offset where the new bytes start
     * @param count the number of bytes
     * @throws IOException if the old content or the delta cannot be read
     */
    void codeCopy(Content old, long position, byte[] data, int offset, int count) throws IOException {
        for (int done = 0; done < count; done += Content.PIECE) {
            int size = Math.min(Content.PIECE, count - done);
            readOldBytes(old, position + done, size);
            for (int n = 0; n < size; n++) {
                int at = offset + done + n;
                int oldByte = oldBytes[BEFORE + n];
                data[at] = (byte) (oldByte + codeCorrection(BEFORE + n, (int) (position + done + n) & 3,
                        data[at] - oldByte & 0xFF));
            }
        }
    }

    /** Reads old bytes with the ones around them, which are zeros before the start and after the end. */
    private void readOldBytes(Content old, long position, int size) throws IOException {
        Arrays.fill(oldBytes, 0, BEFORE + size + AFTER, (byte) 0);
        int before = (int) Math.min(BEFORE, position);
        int after = (int) Math.min(AFTER, old.length() - position - size);
        old.read(position - before, oldBytes, BEFORE - before, before + size + after);
    }

    /** Writes or reads how a copied byte differs from the old byte: 0 if it is the same. */
    private int codeCorrection(int at, int alignment, int correction) throws IOException {
        int corrected = codeIsCorrected(at, alignment, correction == 0 ? 0 : 1);
        history = history << 1 | corrected;
        if (corrected == 0) {
            return 0;
        }

        long byte0 = oldBytes[at] & 0xFF;
        long byte1 = oldBytes[at - 1] & 0xFF;
        int pair = (int) (byte0 | byte1 << 8);
        long lastOfPair = lastCorrectionOf[pair] & 0xFF;
        long place = (long) alignment << 60;
        int coded = 1;
        for (int bit = 7; bit >= 0; bit--) {
            if (isStartOfHalfByte(bit)) {
                corrections.setContextOfHalfByte(0, coded | (long) lastCorrection << 8);
                corrections.setContextOfHalfByte(1, coded | (long) lastCorrection << 8 | (long) correctionBefore << 16);
                corrections.setContextOfHalfByte(2, coded | byte0 << 8 | (long) lastCorrection << 16);
                corrections.setContextOfHalfByte(3, coded | lastOfPair << 8 | (history & 7L) << 16);
                corrections.setContextOfHalfByte(4, coded | (history & 63L) << 8 | place);
                corrections.setContextOfHalfByte(5, coded | byte0 << 8 | byte1 << 16 | (history & 3L) << 24);
            }
            coded = coded << 1 | code(corrections, coded, slotOf(coded, bit), correction >> bit & 1);
        }
        correctionBefore = lastCorrection;
        lastCorrection = coded & 0xFF;
        lastCorrectionOf[pair] = (byte) lastCorrection;
        return lastCorrection;
    }

    /** Writes or reads whether a copied byte is corrected. */
    private int codeIsCorrected(int at, int alignment, int isIt) throws IOException {
        long byte1 = oldBytes[at - 1] & 0xFF;
        int probability = rareCorrections.predict((int) byte1, history, alignment);
        int corrected;
        if (RareCorrections.isCertain(probability)) {
            corrected = coder.code(isIt, probability);
        } else {
            long byte0 = oldBytes[at] & 0xFF;
            long byte2 = oldBytes[at - 2] & 0xFF;
            long byte3 = oldBytes[at - 3] & 0xFF;
            long byte4 = oldBytes[at - 4] & 0xFF;
            long next = oldBytes[at + 1] & 0xFF;
            long place = (long) alignment << 60;
            isCorrected.setContext(0, history & 0xFFFF | place);
            isCorrected.setContext(1, byte0 | byte1 << 8 | (history & 3L) << 16 | place);
            isCorrected.setContext(2, byte1 | byte2 << 8 | (history & 7L) << 16 | place);
            isCorrected.setContext(3, byte1 | byte2 << 8 | byte3 << 16 | (history & 15L) << 24);
            isCorrected.setContext(4, byte0 | byte1 << 8 | byte2 << 16 | byte3 << 24 | (history & 15L) << 32);
            isCorrected.setContext(5, next | byte0 << 8 | byte1 << 16 | (history & 3L) << 24 | place);
            isCorrected.setContext(6, byte4 | byte3 << 8 | (history & 31L) << 16 | place);
            corrected = code(isCorrected, history & 15 | alignment << 4, 0, isIt);
        }
        rareCorrections.update(corrected);
        return corrected;
    }

    private static boolean isStartOfHalfByte(int bit) {
        return bit == 7 || bit == 3;
    }

    /** Returns the slot of a bit: the bits before it in its half byte, with a 1 in front of them. */
    private static int slotOf(int coded, int bit) {
        int before = (bit >= 4) ? 7 - bit : 3 - bit;
        return coded & (1 << before) - 1 | 1 << before;
    }

    private int code(BitPredictor predictor, int weightSet, int slot, int bit) throws IOException {
        int coded = coder.code(bit, predictor.predict(weightSet, slot));
        predictor.update(coded);
        return coded;
    }
}

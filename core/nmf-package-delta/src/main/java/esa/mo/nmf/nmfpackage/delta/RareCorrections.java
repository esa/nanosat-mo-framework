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

import java.util.Arrays;

/**
 * Predicts whether a copied byte is corrected, from the byte before it and from
 * whether the last bytes were corrected. Most of the bytes are at places where
 * almost nothing is ever corrected. This prediction is good enough for them, and
 * saves the time that the large tables of the {@link BitPredictor} take.
 */
final class RareCorrections {

    /** A probability is a part of this. */
    private static final int ONE = 1 << 22;
    /** How far a probability moves to the last bit: by one part in 2 to the power of this. */
    private static final int RATE = 6;
    /** Below this probability of a correction, the prediction is certain enough. */
    private static final int CERTAIN = BitCoder.ONE / 64;
    /** The smallest probability, as a part of {@link BitCoder#ONE}. */
    private static final int SMALLEST = 4;

    private final int[] probabilities = new int[1 << 14];
    private int place;

    RareCorrections() {
        Arrays.fill(probabilities, ONE / 2);
    }

    /**
     * Predicts a correction.
     *
     * @param before the old byte before the copied one
     * @param history which of the last bytes were corrected
     * @param alignment the place of the byte in the old content, modulo 4
     * @return the probability of a correction, as a part of {@link BitCoder#ONE}
     */
    int predict(int before, int history, int alignment) {
        place = before | (history & 15) << 8 | alignment << 12;
        return Math.max(SMALLEST, probabilities[place] / (ONE / BitCoder.ONE));
    }

    /** Returns whether a prediction is certain enough to be used. */
    static boolean isCertain(int probability) {
        return probability < CERTAIN;
    }

    /** Learns whether the byte was corrected. */
    void update(int corrected) {
        probabilities[place] += (corrected * (ONE - 1) - probabilities[place]) >> RATE;
    }
}

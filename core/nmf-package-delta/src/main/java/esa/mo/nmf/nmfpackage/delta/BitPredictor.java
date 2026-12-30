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
 * Predicts bits from what was there before. Each prediction has several
 * contexts, such as the bytes around the bit. For each of them, a table has how
 * often the bit was 1, and the result is a weighted mean, where the weights are
 * learned: the contexts that predicted well in the past count more. This way to
 * compress was introduced by the PAQ compressors of Matt Mahoney.
 * <p>
 * Ground and board have to calculate exactly the same. Java defines every
 * result of its floating-point arithmetic, and of the functions of
 * {@link StrictMath}, so they are the same on every computer.
 * <p>
 * The tables do not fit in the cache of a small processor, where reading memory
 * at a random place takes longer than calculating the prediction. So the slots
 * of a context for the four bits of a half byte are next to each other.
 */
final class BitPredictor {

    /** How many slots a context of a half byte has: one for each value of the bits before a bit. */
    private static final int SLOTS = 16;

    private static final int STEPS = 4096;
    /** The logistic function is tabulated from minus this value up to it. */
    private static final float LARGEST = 12f;
    private static final float[] LOGIT = new float[STEPS];
    private static final float[] LOGISTIC = new float[STEPS];
    /** How far a probability moves to the last bit, by how many bits the slot has had. */
    private static final float[] RATES = new float[128];
    private static final float SLOWEST_RATE = 1f / 90;
    private static final float LEARNING_RATE = 0.015f;
    /** A constant input, which corrects what all contexts get wrong in the same way. */
    private static final float BIAS = 0.3f;
    /** The most certain that a prediction can be, as a part of {@link BitCoder#ONE}. */
    private static final int MARGIN = 13;

    static {
        for (int n = 0; n < STEPS; n++) {
            double probability = (n + 0.5) / STEPS;
            LOGIT[n] = (float) StrictMath.log(probability / (1 - probability));
            double x = (2 * (n + 0.5) / STEPS - 1) * LARGEST;
            LOGISTIC[n] = (float) (1 / (1 + StrictMath.exp(-x)));
        }
        for (int n = 0; n < RATES.length; n++) {
            RATES[n] = Math.max(1 / (n + 1.6f), SLOWEST_RATE);
        }
    }

    private final int contexts;
    private final int tableBits;
    /** For each slot, the probability of a 1, and in the lowest 8 bits how many bits it has had. */
    private final int[] slots;
    /** The first slot of each context. */
    private final int[] starts;
    /** The slot of each context that the last prediction used, and what was in it. */
    private final int[] places;
    private final int[] used;
    private final float[] weights;
    private final float[] inputs;
    private int weightsStart;
    private float probability;

    /**
     * Constructor.
     *
     * @param contexts the number of contexts
     * @param tableBits the size of the table of each context, as a power of two
     * @param weightSets the number of sets of weights
     */
    BitPredictor(int contexts, int tableBits, int weightSets) {
        this.contexts = contexts;
        this.tableBits = tableBits;
        this.slots = new int[contexts << tableBits];
        this.starts = new int[contexts];
        this.places = new int[contexts];
        this.used = new int[contexts];
        this.weights = new float[weightSets * (contexts + 1)];
        this.inputs = new float[contexts + 1];
        Arrays.fill(slots, BitCoder.ONE / 2 << 8);
        Arrays.fill(weights, 1.2f / contexts);
        inputs[contexts] = BIAS;
    }

    /** Sets one of the contexts of the next bit. */
    void setContext(int number, long context) {
        starts[number] = (number << tableBits) + hash(number, context);
    }

    /** Sets one of the contexts of the next four bits. */
    void setContextOfHalfByte(int number, long context) {
        starts[number] = (number << tableBits) + (hash(number, context) & -SLOTS);
    }

    private int hash(int number, long context) {
        long hash = (context + number * 0x1234567L + 1) * 0x9E3779B97F4A7C15L;
        return (int) (hash >>> 64 - tableBits);
    }

    /**
     * Predicts the next bit.
     *
     * @param weightSet the set of weights to use
     * @param slot which slot of the contexts to use: 0 for a context of one bit,
     * and 1 to 15 for a context of a half byte
     * @return the probability that it is 1
     */
    int predict(int weightSet, int slot) {
        weightsStart = weightSet * (contexts + 1);
        float sum = weights[weightsStart + contexts] * BIAS;
        for (int n = 0; n < contexts; n++) {
            int place = starts[n] + slot;
            int state = slots[place];
            places[n] = place;
            used[n] = state;
            // A context that was never there before has nothing to say
            inputs[n] = ((state & 0xFF) == 0) ? 0 : LOGIT[state >>> 12];
            sum += weights[weightsStart + n] * inputs[n];
        }
        int step = (int) ((sum + LARGEST) * (STEPS / (2 * LARGEST)));
        probability = LOGISTIC[Math.max(0, Math.min(STEPS - 1, step))];
        return Math.max(MARGIN, Math.min(BitCoder.ONE - MARGIN, (int) (probability * BitCoder.ONE)));
    }

    /** Learns from the bit that was predicted. */
    void update(int bit) {
        float error = LEARNING_RATE * (bit - probability);
        for (int n = 0; n <= contexts; n++) {
            weights[weightsStart + n] += error * inputs[n];
        }
        int target = bit * (BitCoder.ONE - 1);
        for (int n = 0; n < contexts; n++) {
            int count = used[n] & 0xFF;
            int old = used[n] >>> 8;
            int moved = old + (int) ((target - old) * RATES[count]);
            slots[places[n]] = moved << 8 | Math.min(count + 1, RATES.length - 1);
        }
    }
}

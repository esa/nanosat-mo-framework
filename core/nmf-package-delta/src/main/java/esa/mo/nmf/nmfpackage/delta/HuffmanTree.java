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
 * One Huffman tree of the deflate format (RFC 1951), built from how often each
 * symbol of a block occurs.
 * <p>
 * It makes the same choices as zlib (trees.c, by Jean-loup Gailly and Mark
 * Adler), down to how two symbols that occur equally often are ordered, because
 * another order would give other bytes.
 */
final class HuffmanTree {

    /** The most bits that a code can have. */
    private static final int MAX_BITS = 15;

    /** How often each symbol occurs in the block; the nodes of the tree come after the symbols. */
    final int[] frequency;
    /** The number of bits of the code of each symbol. */
    final int[] length;
    /** The code of each symbol, with its bits in the order they are written. */
    final int[] code;
    /** The last symbol that has a code. */
    int lastSymbol;
    /** The number of bits that the symbols of the block take with this tree. */
    int bits;
    /** The number of bits that they take with the fixed tree of the format. */
    int fixedBits;

    private final int symbols;
    private final int maxLength;
    private final int[] extraBits;
    private final int extraFrom;
    private final int[] fixedLength;

    private final int[] parent;
    private final int[] depth;
    private final int[] heap;
    private int heapSize;
    private final int[] codesOfLength = new int[MAX_BITS + 1];

    /**
     * Constructor.
     *
     * @param symbols the number of symbols
     * @param maxLength the most bits that a code of this tree can have
     * @param extraBits the bits that follow each code, from {@code extraFrom}
     * @param extraFrom the first symbol that extra bits can follow
     * @param fixedLength the lengths of the codes of the fixed tree, or null
     */
    HuffmanTree(int symbols, int maxLength, int[] extraBits, int extraFrom, int[] fixedLength) {
        this.symbols = symbols;
        this.maxLength = maxLength;
        this.extraBits = extraBits;
        this.extraFrom = extraFrom;
        this.fixedLength = fixedLength;
        int nodes = 2 * symbols + 1;
        this.frequency = new int[nodes];
        this.length = new int[nodes];
        this.code = new int[nodes];
        this.parent = new int[nodes];
        this.depth = new int[nodes];
        this.heap = new int[nodes];
    }

    /** Builds the tree from the frequencies, and gives each symbol its code. */
    void build() {
        int sorted = heap.length;
        heapSize = 0;
        lastSymbol = -1;
        bits = 0;
        fixedBits = 0;

        for (int n = 0; n < symbols; n++) {
            if (frequency[n] != 0) {
                heap[++heapSize] = n;
                lastSymbol = n;
                depth[n] = 0;
            } else {
                length[n] = 0;
            }
        }

        // The format needs at least two codes, even when they are not used
        while (heapSize < 2) {
            int node = (lastSymbol < 2) ? ++lastSymbol : 0;
            heap[++heapSize] = node;
            frequency[node] = 1;
            depth[node] = 0;
            bits--;
            if (fixedLength != null) {
                fixedBits -= fixedLength[node];
            }
        }

        for (int n = heapSize / 2; n >= 1; n--) {
            siftDown(n);
        }

        // Joins the two rarest nodes into a new one, until one is left
        int node = symbols;
        do {
            int first = heap[1];
            heap[1] = heap[heapSize--];
            siftDown(1);
            int second = heap[1];

            heap[--sorted] = first;
            heap[--sorted] = second;

            frequency[node] = frequency[first] + frequency[second];
            depth[node] = Math.max(depth[first], depth[second]) + 1;
            parent[first] = node;
            parent[second] = node;
            heap[1] = node++;
            siftDown(1);
        } while (heapSize >= 2);
        heap[--sorted] = heap[1];

        setLengths(sorted);
        setCodes(code, length, lastSymbol, codesOfLength);
    }

    private boolean isRarer(int n, int m) {
        return frequency[n] < frequency[m]
                || (frequency[n] == frequency[m] && depth[n] <= depth[m]);
    }

    private void siftDown(int from) {
        int k = from;
        int moved = heap[k];
        int child = k << 1;
        while (child <= heapSize) {
            if (child < heapSize && isRarer(heap[child + 1], heap[child])) {
                child++;
            }
            if (isRarer(moved, heap[child])) {
                break;
            }
            heap[k] = heap[child];
            k = child;
            child <<= 1;
        }
        heap[k] = moved;
    }

    /** Sets the length of each code from its depth in the tree, within the limit of the format. */
    private void setLengths(int sorted) {
        Arrays.fill(codesOfLength, 0);
        int tooLong = 0;
        length[heap[sorted]] = 0; // The root

        for (int h = sorted + 1; h < heap.length; h++) {
            int n = heap[h];
            int len = length[parent[n]] + 1;
            if (len > maxLength) {
                len = maxLength;
                tooLong++;
            }
            length[n] = len;
            if (n > lastSymbol) {
                continue; // A node, not a symbol
            }
            codesOfLength[len]++;
            int extra = (n >= extraFrom) ? extraBits[n - extraFrom] : 0;
            bits += frequency[n] * (len + extra);
            if (fixedLength != null) {
                fixedBits += frequency[n] * (fixedLength[n] + extra);
            }
        }

        if (tooLong == 0) {
            return;
        }

        // Moves codes from a shorter length down, to make room for the ones that were too long
        do {
            int len = maxLength - 1;
            while (codesOfLength[len] == 0) {
                len--;
            }
            codesOfLength[len]--;
            codesOfLength[len + 1] += 2;
            codesOfLength[maxLength]--;
            tooLong -= 2;
        } while (tooLong > 0);

        int h = heap.length;
        for (int len = maxLength; len != 0; len--) {
            int n = codesOfLength[len];
            while (n != 0) {
                int m = heap[--h];
                if (m > lastSymbol) {
                    continue;
                }
                if (length[m] != len) {
                    bits += (len - length[m]) * frequency[m];
                    length[m] = len;
                }
                n--;
            }
        }
    }

    /**
     * Gives each symbol its code, from the lengths of the codes.
     *
     * @param code the codes to set
     * @param length the lengths of the codes
     * @param lastSymbol the last symbol that has a code
     * @param codesOfLength how many codes there are of each length
     */
    static void setCodes(int[] code, int[] length, int lastSymbol, int[] codesOfLength) {
        int[] next = new int[MAX_BITS + 1];
        int value = 0;
        for (int len = 1; len <= MAX_BITS; len++) {
            value = (value + codesOfLength[len - 1]) << 1;
            next[len] = value;
        }
        for (int n = 0; n <= lastSymbol; n++) {
            int len = length[n];
            if (len != 0) {
                code[n] = Integer.reverse(next[len]++) >>> (32 - len);
            }
        }
    }
}

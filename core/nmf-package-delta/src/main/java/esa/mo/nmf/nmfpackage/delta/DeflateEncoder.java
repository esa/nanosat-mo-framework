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
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Compresses data in the deflate format (RFC 1951), in pure Java.
 * <p>
 * {@code java.util.zip} uses the zlib that the JDK was built with, and two
 * versions of zlib can give different bytes for the same data. This class gives
 * the same bytes on every machine, so that ground and board generate the same
 * package.
 * <p>
 * It is written anew after the algorithm of zlib (deflate.c and trees.c, by
 * Jean-loup Gailly and Mark Adler) and makes the same choices, with a window of
 * 32 KB and the default memory level. It therefore also reproduces the entries
 * of the JAR files that Maven and the JDK build.
 * <p>
 * <b>The output must not change once it is released</b>: a Supervisor in flight
 * could not generate a package for a delta made with another output.
 */
final class DeflateEncoder {

    private static final int MIN_MATCH = 3;
    private static final int MAX_MATCH = 258;
    private static final int WINDOW = 32768;
    private static final int WINDOW_MASK = WINDOW - 1;
    private static final int HASH_SIZE = 32768;
    private static final int HASH_MASK = HASH_SIZE - 1;
    private static final int MIN_LOOKAHEAD = MAX_MATCH + MIN_MATCH + 1;
    private static final int MAX_DISTANCE = WINDOW - MIN_LOOKAHEAD;
    /** A match of three bytes is not worth it when it is farther than this. */
    private static final int TOO_FAR = 4096;
    /** The number of literals and matches after which a block ends, plus one. */
    private static final int BLOCK_SYMBOLS = 16384;

    /** For each level: the good match, the lazy match, the nice match and the longest chain. */
    private static final int[][] LEVELS = {
        null, {4, 4, 8, 4}, {4, 5, 16, 8}, {4, 6, 32, 32}, {4, 4, 16, 16}, {8, 16, 32, 32},
        {8, 16, 128, 128}, {8, 32, 128, 256}, {32, 128, 258, 1024}, {32, 258, 258, 4096}
    };
    /** The first level that looks for a better match at the next byte before taking one. */
    private static final int FIRST_LAZY_LEVEL = 4;

    private static final int END_OF_BLOCK = 256;
    private static final int LENGTH_SYMBOLS = 29;
    private static final int LITERAL_SYMBOLS = END_OF_BLOCK + 1 + LENGTH_SYMBOLS;
    private static final int DISTANCE_SYMBOLS = 30;
    private static final int CODE_SYMBOLS = 19;
    private static final int REPEAT_LAST = 16;
    private static final int REPEAT_ZERO_SHORT = 17;
    private static final int REPEAT_ZERO_LONG = 18;

    private static final int[] LENGTH_EXTRA_BITS = {
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0
    };
    private static final int[] DISTANCE_EXTRA_BITS = {
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13
    };
    private static final int[] CODE_EXTRA_BITS = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 3, 7};
    private static final int[] CODE_ORDER = {16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15};

    private static final int[] LENGTH_SYMBOL = new int[MAX_MATCH - MIN_MATCH + 1];
    private static final int[] LENGTH_BASE = new int[LENGTH_SYMBOLS];
    private static final int[] DISTANCE_SYMBOL = new int[512];
    private static final int[] DISTANCE_BASE = new int[DISTANCE_SYMBOLS];
    private static final int[] FIXED_LITERAL_LENGTH = new int[LITERAL_SYMBOLS + 2];
    private static final int[] FIXED_LITERAL_CODE = new int[LITERAL_SYMBOLS + 2];
    private static final int[] FIXED_DISTANCE_LENGTH = new int[DISTANCE_SYMBOLS];
    private static final int[] FIXED_DISTANCE_CODE = new int[DISTANCE_SYMBOLS];

    static {
        int length = 0;
        for (int symbol = 0; symbol < LENGTH_SYMBOLS - 1; symbol++) {
            LENGTH_BASE[symbol] = length;
            for (int n = 0; n < (1 << LENGTH_EXTRA_BITS[symbol]); n++) {
                LENGTH_SYMBOL[length++] = symbol;
            }
        }
        // The longest match has a symbol of its own
        LENGTH_SYMBOL[length - 1] = LENGTH_SYMBOLS - 1;

        int distance = 0;
        for (int symbol = 0; symbol < DISTANCE_SYMBOLS; symbol++) {
            DISTANCE_BASE[symbol] = distance;
            for (int n = 0; n < (1 << DISTANCE_EXTRA_BITS[symbol]); n++, distance++) {
                // Distances of up to 256 have one element each, and longer ones share one for each 128
                DISTANCE_SYMBOL[distance < 256 ? distance : 256 + (distance >> 7)] = symbol;
            }
        }

        int[] codesOfLength = new int[16];
        for (int n = 0; n < FIXED_LITERAL_LENGTH.length; n++) {
            FIXED_LITERAL_LENGTH[n] = (n <= 143) ? 8 : (n <= 255) ? 9 : (n <= 279) ? 7 : 8;
            codesOfLength[FIXED_LITERAL_LENGTH[n]]++;
        }
        HuffmanTree.setCodes(FIXED_LITERAL_CODE, FIXED_LITERAL_LENGTH,
                FIXED_LITERAL_LENGTH.length - 1, codesOfLength);
        for (int n = 0; n < DISTANCE_SYMBOLS; n++) {
            FIXED_DISTANCE_LENGTH[n] = 5;
            FIXED_DISTANCE_CODE[n] = Integer.reverse(n) >>> (32 - 5);
        }
    }

    private final OutputStream out;
    private final boolean lazy;
    private final int goodMatch;
    private final int lazyMatch;
    private final int niceMatch;
    private final int longestChain;

    /** The data: the last 32 KB that were compressed, and what comes next. */
    private final byte[] window = new byte[2 * WINDOW];
    /** The last position of each hash, and the position before each one with the same hash; 0 is none. */
    private final char[] head = new char[HASH_SIZE];
    private final char[] previous = new char[WINDOW];
    private int position;
    private int lookahead;
    private int blockStart;

    private int matchLength = MIN_MATCH - 1;
    private int matchStart;
    private int lastLength = MIN_MATCH - 1;
    private int lastStart;
    private boolean literalWaits;

    /** The literals and matches of the block: the distance, 0 for a literal, and the byte or the length. */
    private final char[] distances = new char[BLOCK_SYMBOLS];
    private final byte[] values = new byte[BLOCK_SYMBOLS];
    private int symbols;
    private final HuffmanTree literalTree
            = new HuffmanTree(LITERAL_SYMBOLS, 15, LENGTH_EXTRA_BITS, END_OF_BLOCK + 1, FIXED_LITERAL_LENGTH);
    private final HuffmanTree distanceTree
            = new HuffmanTree(DISTANCE_SYMBOLS, 15, DISTANCE_EXTRA_BITS, 0, FIXED_DISTANCE_LENGTH);
    private final HuffmanTree codeTree = new HuffmanTree(CODE_SYMBOLS, 7, CODE_EXTRA_BITS, 0, null);

    private final byte[] pending = new byte[8192];
    private int pendingSize;
    private int bitBuffer;
    private int bitCount;

    /**
     * Constructor.
     *
     * @param out where the compressed data is written
     * @param level the compression level, from 1 (fastest) to 9 (smallest)
     */
    DeflateEncoder(OutputStream out, int level) {
        if (level < 1 || level > 9) {
            throw new IllegalArgumentException("The compression level must be from 1 to 9: " + level);
        }
        this.out = out;
        this.lazy = level >= FIRST_LAZY_LEVEL;
        this.goodMatch = LEVELS[level][0];
        this.lazyMatch = LEVELS[level][1];
        this.niceMatch = LEVELS[level][2];
        this.longestChain = LEVELS[level][3];
        startBlock();
    }

    /**
     * Compresses some data. How the data is split over the calls does not
     * change the output.
     *
     * @param data the data
     * @param offset where it starts in the array
     * @param length the number of bytes
     * @throws IOException if the output cannot be written
     */
    void write(byte[] data, int offset, int length) throws IOException {
        int from = offset;
        int left = length;
        while (left > 0) {
            int space = window.length - position - lookahead;
            if (space == 0) {
                compress(false);
                continue;
            }
            int count = Math.min(space, left);
            System.arraycopy(data, from, window, position + lookahead, count);
            lookahead += count;
            from += count;
            left -= count;
        }
    }

    /**
     * Compresses what is left and ends the compressed data.
     *
     * @throws IOException if the output cannot be written
     */
    void finish() throws IOException {
        compress(true);
        flushPending();
    }

    private void compress(boolean end) throws IOException {
        while (true) {
            if (lookahead < MIN_LOOKAHEAD) {
                if (position >= WINDOW + MAX_DISTANCE) {
                    slideWindow();
                }
                if (!end) {
                    return;
                }
                if (lookahead == 0) {
                    break;
                }
            }
            if (lazy) {
                compressLazy();
            } else {
                compressFast();
            }
        }
        if (literalWaits) {
            addLiteral(window[position - 1]);
            literalWaits = false;
        }
        writeBlock(true);
    }

    /** Takes the longest match at the current byte, for the fast levels. */
    private void compressFast() throws IOException {
        int candidate = (lookahead >= MIN_MATCH) ? insert(position) : 0;
        matchLength = MIN_MATCH - 1;
        if (candidate != 0 && position - candidate <= MAX_DISTANCE) {
            matchLength = findLongestMatch(candidate);
        }
        boolean full;
        if (matchLength < MIN_MATCH) {
            full = addLiteral(window[position]);
            lookahead--;
            position++;
        } else {
            full = addMatch(position - matchStart, matchLength);
            lookahead -= matchLength;
            if (matchLength <= lazyMatch && lookahead >= MIN_MATCH) {
                for (int n = 1; n < matchLength; n++) {
                    insert(++position);
                }
                position++;
            } else {
                position += matchLength;
            }
        }
        if (full) {
            writeBlock(false);
        }
    }

    /** Takes the match of the last byte, unless the one at the current byte is longer. */
    private void compressLazy() throws IOException {
        int candidate = (lookahead >= MIN_MATCH) ? insert(position) : 0;
        lastLength = matchLength;
        lastStart = matchStart;
        matchLength = MIN_MATCH - 1;

        if (candidate != 0 && lastLength < lazyMatch && position - candidate <= MAX_DISTANCE) {
            matchLength = findLongestMatch(candidate);
            if (matchLength == MIN_MATCH && position - matchStart > TOO_FAR) {
                matchLength = MIN_MATCH - 1;
            }
        }

        if (lastLength >= MIN_MATCH && matchLength <= lastLength) {
            int lastInsert = position + lookahead - MIN_MATCH;
            boolean full = addMatch(position - 1 - lastStart, lastLength);
            lookahead -= lastLength - 1;
            for (int n = lastLength - 2; n > 0; n--) {
                if (++position <= lastInsert) {
                    insert(position);
                }
            }
            position++;
            literalWaits = false;
            matchLength = MIN_MATCH - 1;
            if (full) {
                writeBlock(false);
            }
            return;
        }

        // The current byte is not in the block yet, so a full block ends before it
        if (literalWaits && addLiteral(window[position - 1])) {
            writeBlock(false);
        }
        literalWaits = true;
        position++;
        lookahead--;
    }

    /** Adds the string at a position to the hash table, and returns the last position with the same hash. */
    private int insert(int at) {
        int hash = ((window[at] & 0xff) << 10 ^ (window[at + 1] & 0xff) << 5 ^ window[at + 2] & 0xff) & HASH_MASK;
        char last = head[hash];
        previous[at & WINDOW_MASK] = last;
        head[hash] = (char) at;
        return last;
    }

    private int findLongestMatch(int first) {
        final byte[] data = window;
        final int scan = position;
        final int limit = Math.max(scan - MAX_DISTANCE, 0);
        final int nice = Math.min(niceMatch, lookahead);
        int chain = (lastLength >= goodMatch && lazy) ? longestChain >> 2 : longestChain;
        int best = lazy ? lastLength : MIN_MATCH - 1;
        byte endBefore = data[scan + best - 1];
        byte end = data[scan + best];
        int candidate = first;

        do {
            if (data[candidate + best] == end && data[candidate + best - 1] == endBefore
                    && data[candidate] == data[scan] && data[candidate + 1] == data[scan + 1]) {
                int length = 2;
                while (length < MAX_MATCH && data[candidate + length] == data[scan + length]) {
                    length++;
                }
                if (length > best) {
                    matchStart = candidate;
                    best = length;
                    if (length >= nice) {
                        break;
                    }
                    endBefore = data[scan + best - 1];
                    end = data[scan + best];
                }
            }
            candidate = previous[candidate & WINDOW_MASK];
        } while (candidate > limit && --chain != 0);

        return Math.min(best, lookahead);
    }

    private void slideWindow() {
        System.arraycopy(window, WINDOW, window, 0, WINDOW);
        position -= WINDOW;
        matchStart -= WINDOW;
        blockStart -= WINDOW;
        for (int n = 0; n < HASH_SIZE; n++) {
            head[n] = (char) Math.max(head[n] - WINDOW, 0);
        }
        for (int n = 0; n < WINDOW; n++) {
            previous[n] = (char) Math.max(previous[n] - WINDOW, 0);
        }
    }

    private boolean addLiteral(byte value) {
        distances[symbols] = 0;
        values[symbols++] = value;
        literalTree.frequency[value & 0xff]++;
        return symbols == BLOCK_SYMBOLS - 1;
    }

    private boolean addMatch(int distance, int length) {
        distances[symbols] = (char) distance;
        values[symbols++] = (byte) (length - MIN_MATCH);
        literalTree.frequency[END_OF_BLOCK + 1 + LENGTH_SYMBOL[length - MIN_MATCH]]++;
        distanceTree.frequency[distanceSymbol(distance - 1)]++;
        return symbols == BLOCK_SYMBOLS - 1;
    }

    private static int distanceSymbol(int distance) {
        return DISTANCE_SYMBOL[distance < 256 ? distance : 256 + (distance >> 7)];
    }

    private void startBlock() {
        Arrays.fill(literalTree.frequency, 0, LITERAL_SYMBOLS, 0);
        Arrays.fill(distanceTree.frequency, 0, DISTANCE_SYMBOLS, 0);
        Arrays.fill(codeTree.frequency, 0, CODE_SYMBOLS, 0);
        literalTree.frequency[END_OF_BLOCK] = 1;
        symbols = 0;
    }

    /** Writes the block in the smallest of its three forms: stored, with the fixed trees or with its own. */
    private void writeBlock(boolean last) throws IOException {
        int stored = position - blockStart;
        literalTree.build();
        distanceTree.build();
        scanLengths(literalTree);
        scanLengths(distanceTree);
        codeTree.build();
        int lastCode = CODE_SYMBOLS - 1;
        while (lastCode >= 3 && codeTree.length[CODE_ORDER[lastCode]] == 0) {
            lastCode--;
        }
        int ownBits = literalTree.bits + distanceTree.bits + codeTree.bits + 3 * (lastCode + 1) + 5 + 5 + 4;
        int fixedBits = literalTree.fixedBits + distanceTree.fixedBits;
        int fixedBytes = (fixedBits + 3 + 7) >>> 3;
        int bytes = Math.min((ownBits + 3 + 7) >>> 3, fixedBytes);
        int lastBit = last ? 1 : 0;

        if (stored + 4 <= bytes && blockStart >= 0) {
            writeBits(lastBit, 3);
            alignToByte();
            writeByte(stored);
            writeByte(stored >> 8);
            writeByte(~stored);
            writeByte(~stored >> 8);
            for (int n = 0; n < stored; n++) {
                writeByte(window[blockStart + n]);
            }
        } else if (fixedBytes == bytes) {
            writeBits((1 << 1) + lastBit, 3);
            writeSymbols(FIXED_LITERAL_CODE, FIXED_LITERAL_LENGTH, FIXED_DISTANCE_CODE, FIXED_DISTANCE_LENGTH);
        } else {
            writeBits((2 << 1) + lastBit, 3);
            writeBits(literalTree.lastSymbol + 1 - 257, 5);
            writeBits(distanceTree.lastSymbol, 5);
            writeBits(lastCode + 1 - 4, 4);
            for (int n = 0; n <= lastCode; n++) {
                writeBits(codeTree.length[CODE_ORDER[n]], 3);
            }
            writeLengths(literalTree);
            writeLengths(distanceTree);
            writeSymbols(literalTree.code, literalTree.length, distanceTree.code, distanceTree.length);
        }

        startBlock();
        if (last) {
            alignToByte();
        }
        blockStart = position;
    }

    /** Counts the codes that the lengths of a tree are written with. */
    private void scanLengths(HuffmanTree tree) throws IOException {
        forEachRun(tree, false);
    }

    private void writeLengths(HuffmanTree tree) throws IOException {
        forEachRun(tree, true);
    }

    /** Goes through the lengths of the codes of a tree, where runs of the same length are written as one code. */
    private void forEachRun(HuffmanTree tree, boolean write) throws IOException {
        int[] count = codeTree.frequency;
        int before = -1;
        int next = tree.length[0];
        int run = 0;
        int longest = (next == 0) ? 138 : 7;
        int shortest = (next == 0) ? 3 : 4;

        for (int n = 0; n <= tree.lastSymbol; n++) {
            int length = next;
            next = (n == tree.lastSymbol) ? -1 : tree.length[n + 1];
            if (++run < longest && length == next) {
                continue;
            }
            if (run < shortest) {
                if (write) {
                    for (int i = 0; i < run; i++) {
                        writeCode(length);
                    }
                } else {
                    count[length] += run;
                }
            } else if (length != 0) {
                if (length != before) {
                    if (write) {
                        writeCode(length);
                        run--;
                    } else {
                        count[length]++;
                    }
                }
                if (write) {
                    writeCode(REPEAT_LAST);
                    writeBits(run - 3, 2);
                } else {
                    count[REPEAT_LAST]++;
                }
            } else if (run <= 10) {
                if (write) {
                    writeCode(REPEAT_ZERO_SHORT);
                    writeBits(run - 3, 3);
                } else {
                    count[REPEAT_ZERO_SHORT]++;
                }
            } else {
                if (write) {
                    writeCode(REPEAT_ZERO_LONG);
                    writeBits(run - 11, 7);
                } else {
                    count[REPEAT_ZERO_LONG]++;
                }
            }
            run = 0;
            before = length;
            if (next == 0) {
                longest = 138;
                shortest = 3;
            } else if (length == next) {
                longest = 6;
                shortest = 3;
            } else {
                longest = 7;
                shortest = 4;
            }
        }
    }

    private void writeCode(int symbol) throws IOException {
        writeBits(codeTree.code[symbol], codeTree.length[symbol]);
    }

    private void writeSymbols(int[] code, int[] length, int[] distanceCode, int[] distanceLength)
            throws IOException {
        for (int n = 0; n < symbols; n++) {
            int value = values[n] & 0xff;
            int distance = distances[n];
            if (distance == 0) {
                writeBits(code[value], length[value]);
                continue;
            }
            int symbol = LENGTH_SYMBOL[value];
            writeBits(code[END_OF_BLOCK + 1 + symbol], length[END_OF_BLOCK + 1 + symbol]);
            if (LENGTH_EXTRA_BITS[symbol] != 0) {
                writeBits(value - LENGTH_BASE[symbol], LENGTH_EXTRA_BITS[symbol]);
            }
            distance--;
            symbol = distanceSymbol(distance);
            writeBits(distanceCode[symbol], distanceLength[symbol]);
            if (DISTANCE_EXTRA_BITS[symbol] != 0) {
                writeBits(distance - DISTANCE_BASE[symbol], DISTANCE_EXTRA_BITS[symbol]);
            }
        }
        writeBits(code[END_OF_BLOCK], length[END_OF_BLOCK]);
    }

    private void writeBits(int value, int count) throws IOException {
        bitBuffer |= value << bitCount;
        bitCount += count;
        while (bitCount >= 8) {
            writeByte(bitBuffer);
            bitBuffer >>>= 8;
            bitCount -= 8;
        }
    }

    private void alignToByte() throws IOException {
        if (bitCount > 0) {
            writeByte(bitBuffer);
        }
        bitBuffer = 0;
        bitCount = 0;
    }

    private void writeByte(int value) throws IOException {
        if (pendingSize == pending.length) {
            flushPending();
        }
        pending[pendingSize++] = (byte) value;
    }

    private void flushPending() throws IOException {
        out.write(pending, 0, pendingSize);
        pendingSize = 0;
    }
}

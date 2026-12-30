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

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Finds what a new content has in common with an old one. Used on ground only.
 */
final class CopyFinder {

    /**
     * What a byte that is the same is worth, and what a byte that differs
     * costs. These gave the smallest deltas for the native libraries of
     * sqlite-jdbc.
     */
    private static final int SAME = 3;
    private static final int DIFFERENT = 2;
    private static final VarHandle LONGS
            = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INTS
            = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);

    /** How many old positions are tried for each new one. */
    private static final int CANDIDATES = 64;
    /** A content larger than this is indexed every 16 bytes only, to limit the memory and the time. */
    private static final int LARGE = 1 << 26;
    /** A copy of this length is taken without looking for a longer one. */
    private static final int LONG_COPY = 128;
    /** How many more bytes a new copy must have in common than the last one, if that one just went on. */
    private static final int MARGIN = 8;

    private final byte[] old;
    private final int shortestCopy;
    private final int keySize;
    private final int step;
    private final int bits;
    private final int[] first;
    private final int[] next;
    private int foundAt;

    /**
     * Constructor.
     *
     * @param old the old content
     * @param shortestCopy the length of the shortest copy to look for, at least 4
     */
    CopyFinder(byte[] old, int shortestCopy) {
        this.old = old;
        this.shortestCopy = Math.max(shortestCopy, 4);
        this.keySize = (this.shortestCopy >= 8) ? 8 : 4;
        this.step = (old.length > LARGE) ? 16 : 1;
        int count = Math.max(old.length - keySize + step, 0) / step;
        this.bits = Math.max(8, 33 - Integer.numberOfLeadingZeros(count));
        this.first = new int[1 << bits];
        this.next = new int[count];
        Arrays.fill(first, -1);
        for (int n = count - 1; n >= 0; n--) {
            int hash = hash(old, n * step);
            next[n] = first[hash];
            first[hash] = n;
        }
    }

    private int hash(byte[] data, int position) {
        long key = (keySize == 8) ? (long) LONGS.get(data, position) : (int) INTS.get(data, position) & 0xFFFFFFFFL;
        return (int) (key * 0x9E3779B97F4A7C15L >>> (64 - bits));
    }

    /** Returns how many bytes are the same from an old and a new position on. */
    private int countSame(byte[] data, int position, int oldPosition) {
        if (oldPosition < 0 || oldPosition >= old.length) {
            return 0;
        }
        int same = Arrays.mismatch(old, oldPosition, old.length, data, position, data.length);
        return (same < 0) ? Math.min(old.length - oldPosition, data.length - position) : same;
    }

    /** Looks for the most bytes that are the same from a new position on, and sets foundAt. */
    private int find(byte[] data, int position) {
        if (position + keySize > data.length || next.length == 0) {
            return 0;
        }
        int best = 0;
        int candidate = first[hash(data, position)];
        for (int n = 0; candidate >= 0 && n < CANDIDATES; n++) {
            int at = candidate * step;
            if (best == 0 || (at + best < old.length && position + best < data.length
                    && old[at + best] == data[position + best])) {
                int same = countSame(data, position, at);
                if (same > best) {
                    best = same;
                    foundAt = at;
                }
            }
            candidate = next[candidate];
        }
        return (best >= keySize) ? best : 0;
    }

    /**
     * Finds copies whose bytes are all the same as the old ones.
     *
     * @param data the new content
     * @return the copies, in the order of the new content
     */
    List<Copy> findExactCopies(byte[] data) {
        List<Copy> copies = new ArrayList<>();
        int position = 0;
        int end = 0;
        int shift = 0;
        while (position + keySize <= data.length) {
            // Going on after the last copy is cheaper than jumping to another place
            int from = position + shift;
            int length = countSame(data, position, from);
            if (length < LONG_COPY) {
                int other = find(data, position);
                if (other > length + 3) {
                    length = other;
                    from = foundAt;
                }
            }
            boolean later = length < LONG_COPY && find(data, position + 1) > length + 1;
            if (length < shortestCopy || later) {
                position++;
                continue;
            }
            int back = 0;
            while (position - back > end && from - back > 0 && old[from - back - 1] == data[position - back - 1]) {
                back++;
            }
            copies.add(new Copy(position - back, from - back, length + back));
            shift = from - position;
            position += length;
            end = position;
        }
        return copies;
    }

    /**
     * Finds copies in which some bytes can differ from the old ones, as long as
     * enough of them are the same. In a program, a small change moves the
     * addresses all over the file, so that few bytes change in long runs that
     * otherwise stay the same.
     * <p>
     * The way to find them is the one of bsdiff (Colin Percival, "Naive
     * Differences of Executable Code", 2003).
     *
     * @param data the new content
     * @return the copies, in the order of the new content
     */
    List<Copy> findCopies(byte[] data) {
        List<Copy> copies = new ArrayList<>();
        int newStart = 0;
        int oldStart = 0;
        int shift = 0;
        int position = 0;
        int length = 0;
        int found = 0;

        while (position < data.length) {
            // Looks for a place that has more in common than the last copy would have if it went on
            position += length;
            int compared = position;
            int same = 0;
            length = 0;
            for (; position < data.length; position++) {
                length = find(data, position);
                found = foundAt;
                for (; compared < position + length; compared++) {
                    if (isSame(data, compared, compared + shift)) {
                        same++;
                    }
                }
                if ((length != 0 && length == same) || length > same + MARGIN) {
                    break;
                }
                if (isSame(data, position, position + shift)) {
                    same--;
                }
            }
            if (length == same && position < data.length) {
                continue; // The last copy goes on
            }

            // The last copy goes on for as long as it is worth it, and so does the new one, backwards
            int forward = extend(data, newStart, oldStart, 1, position - newStart);
            int backward = 0;
            if (position < data.length) {
                backward = extend(data, position - 1, found - 1, -1, position - newStart);
            }
            int overlap = newStart + forward - (position - backward);
            if (overlap > 0) {
                int score = 0;
                int best = 0;
                int kept = 0;
                for (int n = 0; n < overlap; n++) {
                    int at = position - backward + n;
                    score += isSame(data, at, at - newStart + oldStart) ? 1 : 0;
                    score -= isSame(data, at, at - position + found) ? 1 : 0;
                    if (score > best) {
                        best = score;
                        kept = n + 1;
                    }
                }
                forward += kept - overlap;
                backward -= kept;
            }
            if (forward > 0) {
                copies.add(new Copy(newStart, oldStart, forward));
            }
            newStart = position - backward;
            oldStart = found - backward;
            shift = found - position;
        }
        return copies;
    }

    private boolean isSame(byte[] data, int position, int oldPosition) {
        return oldPosition >= 0 && oldPosition < old.length && old[oldPosition] == data[position];
    }

    /** Returns how far a copy is worth extending, in one of the two directions. */
    private int extend(byte[] data, int start, int oldStart, int direction, int limit) {
        int score = 0;
        int best = 0;
        int length = 0;
        for (int n = 0; n < limit; n++) {
            int oldPosition = oldStart + n * direction;
            if (oldPosition < 0 || oldPosition >= old.length) {
                break;
            }
            score += (old[oldPosition] == data[start + n * direction]) ? SAME : -DIFFERENT;
            if (score > best) {
                best = score;
                length = n + 1;
            }
        }
        return length;
    }
}

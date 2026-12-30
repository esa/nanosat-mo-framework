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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the old parts that have the most in common with a new content, by the
 * blocks of bytes that they share. Used on ground only.
 */
final class SimilarityIndex {

    private static final int BLOCK = 16;
    /** A large part is represented by this many of its blocks. */
    private static final int MOST_BLOCKS = 4096;
    /** A block that more parts than this have says nothing about any of them. */
    private static final int MOST_PARTS = 8;
    private static final long FACTOR = 0x100000001B3L;
    private static final long FACTOR_OF_FIRST_BYTE = power(FACTOR, BLOCK - 1);
    private static final int[] NONE = {};

    private final Map<Long, int[]> partsOfBlock = new HashMap<>();
    private final Set<Long> contents = new HashSet<>();
    private final List<OldPart> parts = new ArrayList<>();
    private final Map<Integer, List<OldPart>> partsOfLength = new HashMap<>();

    /**
     * A part of a file of the old package.
     *
     * @param file the number of the file
     * @param part the number of the part in the file
     */
    record OldPart(int file, int part) {
    }

    void add(OldPart part, byte[] content) {
        if (!contents.add(hash(content, 0, content.length))) {
            return; // Another part has the same content
        }
        int number = parts.size();
        parts.add(part);
        partsOfLength.computeIfAbsent(content.length, key -> new ArrayList<>()).add(part);
        int step = Math.max(BLOCK, (content.length / MOST_BLOCKS + BLOCK - 1) / BLOCK * BLOCK);
        for (int position = 0; position + BLOCK <= content.length; position += step) {
            partsOfBlock.merge(hash(content, position, BLOCK), new int[]{number}, SimilarityIndex::addPart);
        }
    }

    /** Adds a part to the ones that have a block, or returns none if there are too many. */
    private static int[] addPart(int[] others, int[] part) {
        if (others.length == 0 || others[others.length - 1] == part[0]) {
            return others;
        }
        if (others.length == MOST_PARTS) {
            return NONE;
        }
        int[] all = Arrays.copyOf(others, others.length + 1);
        all[others.length] = part[0];
        return all;
    }

    /**
     * Finds the old parts that may have the most in common with a content: the
     * one with the most blocks that no other part has, and the one with the
     * most blocks of any kind. The first one is usually the better one, but old
     * parts that are nearly the same have few blocks of their own.
     *
     * @param content the new content
     * @return none, one or two old parts
     */
    List<OldPart> findSimilar(byte[] content) {
        if (content.length < BLOCK) {
            return List.of();
        }
        int[] ownBlocks = new int[parts.size()];
        int[] blocks = new int[parts.size()];
        int mostOwn = -1;
        int most = -1;
        long hash = hash(content, 0, BLOCK);
        for (int position = 0;; position++) {
            int[] having = partsOfBlock.getOrDefault(hash, NONE);
            for (int part : having) {
                blocks[part]++;
                most = (most == -1 || blocks[part] > blocks[most]) ? part : most;
            }
            if (having.length == 1) {
                int part = having[0];
                ownBlocks[part]++;
                mostOwn = (mostOwn == -1 || ownBlocks[part] > ownBlocks[mostOwn]) ? part : mostOwn;
            }
            if (position + BLOCK >= content.length) {
                break;
            }
            hash = (hash - content[position] * FACTOR_OF_FIRST_BYTE) * FACTOR + content[position + BLOCK];
        }
        List<OldPart> similar = new ArrayList<>();
        if (mostOwn != -1) {
            similar.add(parts.get(mostOwn));
        }
        if (most != -1 && most != mostOwn) {
            similar.add(parts.get(most));
        }
        return similar;
    }

    /**
     * Finds the old parts with a given length. This is for a content that has no
     * block in common with the old one because it changed everywhere, such as
     * the weights of an AI model that was trained further.
     *
     * @param length the length of the new content
     * @return the old parts, not more than a few
     */
    List<OldPart> findSameLength(int length) {
        List<OldPart> same = partsOfLength.getOrDefault(length, List.of());
        return same.subList(0, Math.min(MOST_PARTS, same.size()));
    }

    private static long hash(byte[] content, int position, int length) {
        long hash = 0;
        for (int n = 0; n < length; n++) {
            hash = hash * FACTOR + content[position + n];
        }
        return hash;
    }

    private static long power(long base, int exponent) {
        long result = 1;
        for (int n = 0; n < exponent; n++) {
            result *= base;
        }
        return result;
    }
}

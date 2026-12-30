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
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * How much effort goes into making a delta small. A higher effort gives a
 * smaller delta, which takes more time and memory on ground and on board.
 *
 * <p>
 * Each level has one encoding, which must never change: a spacecraft that can
 * read the deltas of a level can then also read the ones of a later version of
 * the NMF. A new encoding needs a new level.
 *
 * <p>
 * Only the encodings of the levels are supported on board: the Supervisor
 * refuses a delta with any other one.
 */
public enum Effort {

    /**
     * The encoding {@link Encoding#NMF}. The board needs version 6.1 of the NMF
     * or a later one.
     */
    NORMAL(Encoding.NMF),
    /**
     * The encoding {@link Encoding#PREDICTED}. The board needs version 6.1 of
     * the NMF or a later one.
     */
    HIGH(Encoding.PREDICTED);

    private final Encoding encoding;

    Effort(Encoding encoding) {
        this.encoding = encoding;
    }

    /**
     * Returns the encoding of the deltas of this level.
     *
     * @return the encoding
     */
    public Encoding encoding() {
        return encoding;
    }

    /**
     * Tells whether one of the levels has an encoding, so that it is supported on
     * board.
     *
     * @param encoding the encoding
     * @return true if a level has it
     */
    public static boolean hasEncoding(Encoding encoding) {
        return Arrays.stream(values()).anyMatch(effort -> effort.encoding == encoding);
    }

    /**
     * Returns the names of all levels, as {@link #parse(String)} reads them.
     *
     * @return the names, separated by commas
     */
    public static String names() {
        return Arrays.stream(values()).map(effort -> effort.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
    }

    /**
     * Returns the level with a name, in lower or upper case.
     *
     * @param name the name, for example "high"
     * @return the level
     * @throws IllegalArgumentException if no level has this name
     */
    public static Effort parse(String name) {
        for (Effort effort : values()) {
            if (effort.name().equalsIgnoreCase(name.trim())) {
                return effort;
            }
        }
        throw new IllegalArgumentException("The effort is not known: " + name + " (known: " + names() + ")");
    }
}

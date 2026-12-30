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

/**
 * How a delta is generated. The options do not have to be known on board. Only
 * the encoding matters there: it must be the one of an {@link Effort}.
 *
 * @param encoding how the differences are written
 * @param method how the data of a file that changed in part is generated on
 * board
 * @param corrections whether a copy can have bytes that differ from the old
 * ones; it does not apply to the VCDIFF encoding, which cannot do it
 * @param shortestCopy the length of the shortest copy to look for, at least 4
 * bytes
 */
public record DeltaOptions(Encoding encoding, GenerationMethod method, boolean corrections, int shortestCopy) {

    /** The options that are used when none are chosen. */
    public static final DeltaOptions DEFAULT
            = new DeltaOptions(Encoding.NMF, GenerationMethod.SMALLEST, true, 8);

    /**
     * Constructor.
     *
     * @throws IllegalArgumentException if the shortest copy is less than 4 bytes
     */
    public DeltaOptions {
        if (shortestCopy < 4) {
            throw new IllegalArgumentException("The shortest copy must have at least 4 bytes: " + shortestCopy);
        }
    }
}

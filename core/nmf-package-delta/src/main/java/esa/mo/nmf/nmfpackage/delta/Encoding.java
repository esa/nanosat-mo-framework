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
 * How the differences between an old and a new content are written.
 */
public enum Encoding {

    /**
     * The encoding of the NMF: copies bytes of the old content, corrects some
     * of them, and adds new bytes.
     */
    NMF,
    /**
     * Writes the same as {@link #NMF}, but predicts each value from the ones
     * before it and from the old content. This makes the smallest delta, and
     * takes the most time and memory on board.
     */
    PREDICTED,
    /**
     * VCDIFF (RFC 3284): copies bytes of the old content and adds new bytes. It
     * is there to compare other encodings with it. No level of {@link Effort}
     * has it, so it is not supported on board.
     */
    VCDIFF
}

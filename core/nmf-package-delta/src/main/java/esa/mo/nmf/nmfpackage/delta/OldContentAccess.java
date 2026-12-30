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
 * How the old content is kept while a package is generated. The delta reads the
 * old content at any position, so it has to stay reachable.
 */
public enum OldContentAccess {

    /** The old content is held in memory. */
    MEMORY,
    /**
     * The old content is read through a memory-mapped file. A large content
     * that is compressed in the old package is decompressed to a temporary file.
     */
    MAPPED_FILE,
    /**
     * The old content is read from a file. A large content that is compressed
     * in the old package is decompressed to a temporary file.
     */
    FILE
}

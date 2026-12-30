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
 * How the data of a file that changed in part is generated on board. An
 * unchanged file or JAR entry is always copied from the old package.
 */
public enum GenerationMethod {

    /**
     * Method A: the bytes as stored in the package are built from the bytes of
     * the old package and new bytes, so the board only copies.
     */
    COPY,
    /**
     * Method B: the decompressed content is built from the decompressed old
     * content and new bytes, then the board compresses it. Method A is used
     * where the NMF compression does not give the same bytes as the package.
     */
    REBUILD,
    /**
     * Methods A and B: the one that gives the smaller delta, for each file.
     */
    SMALLEST
}

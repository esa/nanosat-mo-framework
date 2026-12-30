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
 * How a package is generated from an old package and a delta. The generated
 * package is the same with every option; they differ in speed and in memory.
 *
 * @param compression what compresses the content that was rebuilt
 * @param oldContent how the old content is kept
 */
public record PackageGenerationOptions(Compression compression, OldContentAccess oldContent) {

    /** The options that are used when none are chosen. */
    public static final PackageGenerationOptions DEFAULT
            = new PackageGenerationOptions(Compression.NMF, OldContentAccess.FILE);
}

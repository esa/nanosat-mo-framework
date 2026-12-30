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
 * What a delta was made of.
 *
 * @param sameFiles the files of the new package that are in the old package
 * @param sameEntries the JAR entries that are in the old package, in the other
 * files
 * @param copied the files and entries that changed and are generated with
 * method A, by copying bytes as they are stored
 * @param rebuilt the files and entries that changed and are generated with
 * method B, by rebuilding their content
 * @param added the files and entries that have nothing in common with the old
 * package
 * @param needsOldPackage whether the old package itself must be on board: the
 * files that were installed from it are not enough
 */
public record DeltaSummary(int sameFiles, int sameEntries, int copied, int rebuilt, int added,
        boolean needsOldPackage) {

    @Override
    public String toString() {
        return sameFiles + " files and " + sameEntries + " JAR entries are in the old package, "
                + rebuilt + " are rebuilt, " + copied + " are copied in part, " + added + " are new; it needs "
                + (needsOldPackage ? "the old package itself" : "the old package or its installed files");
    }
}

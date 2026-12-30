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

import java.util.List;

/**
 * The numbers that the structure of a delta uses, which say what each file of
 * the new package is generated from. The README of the module describes the
 * format.
 */
final class DeltaFormat {

    /** The version of the format, which changes when a Supervisor of an earlier version cannot read it. */
    static final int VERSION = 1;

    /** The encodings, by their number in the delta. */
    static final List<Encoding> ENCODINGS = List.of(Encoding.NMF, Encoding.VCDIFF, Encoding.PREDICTED);

    /** The file is in the old package. */
    static final int FILE_SAME = 0;
    /** The file is a JAR, and each of its entries is generated on its own. */
    static final int FILE_ENTRIES = 1;
    /** The content of the file is rebuilt. */
    static final int FILE_CONTENT = 2;
    /** The bytes of the file, as they are in the package, are rebuilt. */
    static final int FILE_STORED = 3;
    static final int LAST_FILE_KIND = FILE_STORED;

    /** The entry is in the old package. */
    static final int ENTRY_SAME = 0;
    /** The content of the entry is rebuilt, and compressed. */
    static final int ENTRY_CONTENT = 1;
    /** The bytes of the entry, as they are in the JAR, are rebuilt. */
    static final int ENTRY_STORED = 2;
    /** The source is written together with what is done with it: kind + source * SOURCES. */
    static final int ENTRY_KINDS = 3;

    /** There is no old part. */
    static final int SOURCE_NONE = 0;
    /** The old part is the one after the last one that was used. */
    static final int SOURCE_NEXT = 1;
    /** The old part is in the same file as the last one that was used. */
    static final int SOURCE_SAME_FILE = 2;
    /** The old part is in another file. */
    static final int SOURCE_OTHER_FILE = 3;
    static final int SOURCES = 4;

    /** The largest amount of headers that is held in memory. */
    static final int LARGEST_HEADERS = 1 << 26;
    /** The deflate format cannot make a content smaller than one part in this many. */
    static final int LARGEST_RATIO = 1032;

    private DeltaFormat() {
    }
}

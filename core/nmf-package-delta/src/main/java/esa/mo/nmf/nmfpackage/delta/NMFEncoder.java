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
 * Writes a new content in the encoding of the NMF, from an old one. The new
 * content is built in steps, and each step does three things:
 * <ul>
 * <li>adds a number of new bytes;
 * <li>copies a number of bytes of the old content. The place is written as how
 * far it is from the end of the last copy;
 * <li>corrects some of the copied bytes. A correction is the number of copied
 * bytes since the last one, plus one, and the value to add to the old byte. A
 * zero says that the content has no more corrections.
 * </ul>
 */
final class NMFEncoder {

    private NMFEncoder() {
    }

    /**
     * Encodes a new content.
     *
     * @param old the old content
     * @param data the new content
     * @param copies what is copied from the old content
     * @param out where the steps are written
     */
    static void encode(byte[] old, byte[] data, List<Copy> copies, DeltaStreams out) {
        DeltaOutput steps = out.get(DeltaStreams.STEPS);
        DeltaOutput newBytes = out.get(DeltaStreams.NEW_BYTES);
        DeltaOutput gaps = out.get(DeltaStreams.CORRECTION_GAPS);
        DeltaOutput values = out.get(DeltaStreams.CORRECTION_VALUES);
        int position = 0;
        int oldEnd = 0;
        int gap = 0;

        for (Copy copy : copies) {
            steps.writeNumber(copy.newStart() - position);
            newBytes.writeBytes(data, position, copy.newStart() - position);
            steps.writeNumber(copy.length());
            steps.writeSigned(copy.oldStart() - oldEnd);
            for (int n = 0; n < copy.length(); n++) {
                int correction = data[copy.newStart() + n] - old[copy.oldStart() + n];
                if (correction == 0) {
                    gap++;
                    continue;
                }
                gaps.writeNumber(gap + 1);
                values.write(correction);
                gap = 0;
            }
            position = copy.newStart() + copy.length();
            oldEnd = copy.oldStart() + copy.length();
        }
        if (position < data.length) {
            steps.writeNumber(data.length - position);
            newBytes.writeBytes(data, position, data.length - position);
        }
        if (!copies.isEmpty()) {
            gaps.writeNumber(0);
        }
    }
}
